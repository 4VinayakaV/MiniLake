# Day 1: Storage foundation + commit timeline

This document explains the design decisions behind Day 1 of MiniLake in plain
language — the "why," not just the "what." The code itself has comments for the
"what."

## Why object storage forces an append-only timeline

A normal database can update a row in place: find the row, lock it, overwrite the
bytes, unlock it. S3 (and MinIO, which speaks the same API) doesn't let you do that.
An object in S3 is either fully there or not there — there's no "open this file and
change bytes 40-52." The only operations are "write this whole object" and "delete
this whole object." Every "update" is actually a brand new object.

That one constraint cascades into most of the rest of this design:

- **You can't keep a single mutable "current state" file.** If two writers, or even
  one writer that crashes and retries, both tried to overwrite a `_metadata.json`
  object describing "what's live right now," you'd have no way to tell which write
  actually landed, or to recover if a write died halfway through. Object storage
  gives you no partial-write protection and no locking to fall back on.
- **So state has to be built by replaying a log of immutable events, not by reading
  a mutable pointer.** That log is the timeline: a directory of small, immutable
  files, each one either the record of one step in a commit, or (once complete) the
  metadata for that whole commit. Nothing already written is ever edited or deleted.
  "The table's current state" isn't stored anywhere directly — it's *computed* by
  scanning the timeline.
- **This is also why commits need three states instead of one.** A single
  `commitTime.commit` file that just *appears* when a write finishes would work for
  the happy path, but a writer can crash mid-write. Without `REQUESTED` and
  `INFLIGHT` markers, there'd be no on-disk evidence that anything was ever
  attempted, and a half-written base file could easily be mistaken for a stray file
  safe to clean up (or, worse, for live data). `REQUESTED → INFLIGHT → COMPLETED`
  turns "did this commit finish?" into a question you can answer just by checking
  which files exist, without needing any external coordinator.

Concretely, the timeline for a table lives at `<table>/.minilake/timeline/` and each
commit shows up (in order) as:

```
20260730120000000.commit.requested   <- "a writer intends to commit"
20260730120000000.commit.inflight    <- "the writer is actively writing base files"
20260730120000000.commit              <- "done — here's the JSON metadata"
```

Each of those is a `put()` of a brand-new key. `completeCommit()` is the only one of
the three that carries a payload — the others are empty marker files. Nothing here
is ever overwritten.

## How a reader replays the timeline for a consistent snapshot

This is the part of Day 1 I most wanted to get right, because it's the core idea
Hudi (and MiniLake) is built around: **a reader never lists Parquet files directly.**
It always goes through the timeline first. Concretely (`MiniLakeTable.read()`):

1. List `<table>/.minilake/timeline/` and keep only the keys ending in `.commit` —
   i.e., only `COMPLETED` instants. A commit stuck at `.commit.requested` or
   `.commit.inflight` is silently skipped.
2. For each completed commit (oldest first), read its JSON metadata. That JSON is
   the *only* place a reader learns which base file(s) belong to the table — the
   list of Parquet file paths that commit wrote.
3. Only now does anything touch a `.parquet` file: read each base file listed in the
   metadata and concatenate the records.

The base file for an inflight commit is sitting right there in the bucket the whole
time — `BaseFileWriter` uploaded it in step 3 of the write path, before the commit
ever reaches `COMPLETED`. A reader that just listed `*.parquet` under the table
prefix would happily pick it up. Routing every read through
`listCompletedCommitTimes()` first is what makes that impossible: the base file
exists on disk, but there's no path from "list the timeline" to "read that file"
until its commit's metadata is published. That's exactly what
`recordsFromAnInflightOnlyCommit_areNotVisibleToTheReader` in the test suite checks —
it drives a commit through REQUESTED and INFLIGHT, writes real records to a real base
file, and never calls `completeCommit()`. The reader still comes back empty.

"Consistent snapshot" here just means: whatever set of commits happened to be
COMPLETED at the moment `read()` started listing the timeline, that's the exact set
it reads — no commit that completes microseconds later sneaks in mid-read, and no
half-finished commit ever leaks through. Day 1 is single-writer, so there's no
concurrent-commit race to worry about yet, but the replay pattern itself is what will
make that safe once there's more than one writer.

## File groups and base files

A **base file** is a Parquet file holding a batch of records — the actual columnar
data. A **file group** is the logical container a base file belongs to: think of it
as "one shard of the table's data," identified by a UUID. Right now, on Day 1, that
distinction is invisible in practice — every commit creates exactly one new file
group and writes exactly one base file into it (`<fileGroupId>_<commitTime>.parquet`).
So why bother with the concept at all yet?

Because the file group, not the base file, is the unit that later features hang off
of. When upserts show up, a new version of a record can't just get appended as a new
file group — it has to resolve to the *same* file group the record already lives in,
so a reader merging that group's files gets one current value per key instead of
duplicates. File-group-scoped concurrency control (a later day) also needs writers to
be able to claim a file group, not a whole table, so two writers touching different
shards never conflict. Baking the file group into the storage layout now, even though
it's 1:1 with a base file today, means the storage layout doesn't have to change
shape later — only what gets written into a group does.

## What's deliberately not here yet, and why

Day 1 is intentionally narrow: storage abstraction, Parquet base files, and a
replay-based timeline, exercised by one write and one read. Everything below is a
later day's problem, left out on purpose rather than by oversight:

- **Record-level index / bloom filters** — Day 1 always writes a brand-new file
  group and never needs to find an *existing* one, so there's nothing yet for an
  index to look up.
- **Upserts, updates, deletes** — all three need the index above (to find the record)
  and a strategy for merging an old value with a new one. Neither exists yet.
- **Concurrency control / multiple writers** — Day 1 is single-writer. The
  `InstantTimeGenerator` only guarantees strictly increasing commit times within one
  JVM; nothing here detects or resolves two writers racing to commit.
- **Compaction, delta/log files** — these exist to make upserts cheap (append a small
  delta instead of rewriting a whole base file, then periodically merge). With no
  upserts, there's nothing to compact.
- **Snapshot vs. incremental query modes** — `read()` today is really "snapshot read
  of everything." Incremental ("what changed since commit X") needs the timeline
  ordering this design already provides, but the query API to express it doesn't
  exist yet.
- **Kubernetes / Prometheus / Grafana** — operational concerns for running this at a
  scale where a laptop and `docker-compose` stop being enough. Not relevant to
  proving the core storage model works.

## Things deliberately simplified for Day 1

A few pragmatic shortcuts, called out explicitly rather than left implicit:

- **Parquet never talks to S3 directly.** parquet-hadoop's writer/reader only know
  how to target a Hadoop `FileSystem`, and getting S3AFileSystem configured
  correctly is its own project. Instead, `BaseFileWriter`/`BaseFileReader` write to
  (and read from) a local temp file using Hadoop's plain local filesystem, and
  `StorageClient` handles the actual upload/download as a `byte[]`. Every layer above
  `StorageClient` still never imports an S3 SDK class directly.
- **One hard-coded record type.** `Event` is the only schema Day 1 understands. A
  real system would let callers define their own; that's schema-registry territory,
  out of scope for proving the storage/timeline mechanics.
- **The Avro schema's namespace intentionally isn't `com.minilake.model`... actually
  it is, and that caused a real bug worth knowing about:** parquet-avro's reader
  defaults to Avro's "specific" data model, which — given a schema named
  `com.minilake.model.Event` — tries to instantiate the real Java class of that name
  it finds on the classpath (our own `Event` POJO) instead of a generic Avro record.
  `Event` isn't Avro-generated code, so that instantiation fails. The fix
  (`BaseFileReader` forces `.withDataModel(GenericData.get())`) is one line, but the
  failure mode is confusing enough that it's worth documenting rather than just
  silently patching.
- **JDK compatibility ceiling: this project needs JDK 17–23, not JDK 24+.** Hadoop
  3.3.x's `UserGroupInformation` still calls the deprecated
  `Subject.getSubject(AccessControlContext)`. Since JDK 24 permanently removed the
  Security Manager (JEP 486), that call fails unconditionally on JDK 24+, no matter
  what JVM flags you pass — `-Djava.security.manager=allow` itself became an invalid
  option. On JDK 17–23, that flag is exactly what's needed (default behavior changed
  to "disallow" starting JDK 18, per JEP 411). If your machine's default `java` is
  24+, point `JAVA_HOME` at an older JDK before building — see README.
