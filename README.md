# MiniLake

A transactional upsert engine for object storage — built to understand the core architectural problems that Apache Hudi was invented to solve at Uber.

Cloud object stores (S3, GCS, Azure Blob) are immutable. They don't support in-place updates. But real data pipelines need row-level upserts and deletes — CDC from databases, IoT sensor corrections, GDPR delete requests. MiniLake gives you a database-like mutation layer directly over plain Parquet files in S3-compatible storage, without locking you into a managed database.

---

## The Problem

When you ingest change data into a data lake, you face three hard problems simultaneously:

1. **Immutability** — you can't update a Parquet file in S3. Every "update" is actually a new file, which means without careful bookkeeping you end up with duplicates and no way to know which version of a record is current.

2. **Concurrent writers** — real pipelines have multiple processes writing to the same table. Without concurrency control, two writers touching the same records produce silent data corruption.

3. **Query isolation** — readers should never see partially-written or partially-compacted state. A query that starts at T=0 should see a consistent snapshot even if five writers commit between T=0 and T=10.

MiniLake solves all three.

---

## Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                        MiniLake Engine                          │
│                                                                 │
│  ┌──────────────┐    ┌──────────────┐    ┌──────────────────┐  │
│  │   Timeline   │    │  Concurrency │    │   Index Layer    │  │
│  │  Commit Log  │───▶│   Control    │───▶│  Bloom Filter +  │  │
│  │ (LSM-based)  │    │  (Optimistic)│    │  Record Index    │  │
│  └──────────────┘    └──────────────┘    └──────────────────┘  │
│          │                   │                    │             │
│          ▼                   ▼                    ▼             │
│  ┌──────────────────────────────────────────────────────────┐  │
│  │                    Storage Layer                          │  │
│  │         Parquet Base Files + Delta Log Files              │  │
│  │              (S3-compatible object store)                 │  │
│  └──────────────────────────────────────────────────────────┘  │
│          │                                        │             │
│          ▼                                        ▼             │
│  ┌──────────────┐                    ┌──────────────────────┐  │
│  │   Async      │                    │    Query Engine      │  │
│  │  Compaction  │                    │  Snapshot + Incremental│ │
│  │   Service    │                    │      Read Modes      │  │
│  └──────────────┘                    └──────────────────────┘  │
└─────────────────────────────────────────────────────────────────┘
```

---

## Core Components

### 1. Timeline / Commit Log
An append-only, LSM-tree-structured metadata log that records every commit through three states: `REQUESTED → INFLIGHT → COMPLETED`. Any writer or reader can reconstruct exact table state at any point in time by replaying the timeline. This is what makes MiniLake a proper transactional system rather than just a collection of files.

### 2. File-Group-Scoped Concurrency Control
Multiple concurrent writers (3-5 threads/processes) writing to the same table simultaneously, using optimistic concurrency control with conflict detection scoped to the **file group level** — not the whole table. Two writers touching different partitions never block each other. Conflicts are detected at commit time, not at write time, maximizing throughput.

### 3. Multi-Modal Index
- **Bloom Filter Index** — probabilistic existence check before any file I/O. Eliminates unnecessary reads when a record key is not present.
- **Record-Level Index** — hashmap/LSM-based mapping of record keys → file group location. Upserts resolve to the correct file group in O(1) without scanning the entire table.

### 4. Async Compaction Service
Background job that merges delta/log files into base Parquet files. Critically, uses the same **progress vs. publication separation** principle that Hudi uses: readers never see partially-compacted state. Compaction is scheduled, executed, and published atomically from the reader's perspective.

### 5. Snapshot + Incremental Query Modes
- **Snapshot mode** — "give me the table as it looks right now" — merges base files with any uncompacted delta logs on the fly
- **Incremental mode** — "give me only records that changed since commit X" — the feature that makes this architecture genuinely useful for CDC pipelines and avoids full table scans downstream

### 6. Observability
Kubernetes deployment with Prometheus metrics and Grafana dashboards tracking:
- Commit latency (p50, p95, p99)
- Conflict rate per partition
- Compaction lag (bytes behind, time behind)
- Index hit/miss rate

---

## Tech Stack

| Layer | Technology |
|---|---|
| Core engine | Java 17 |
| Storage format | Apache Parquet |
| Object storage | MinIO (S3-compatible, local dev) / AWS S3 |
| Index | Custom bloom filter + RocksDB-backed record index |
| Compaction | Java concurrent executor + Parquet merge |
| Query layer | Python (reads via PyArrow) |
| Orchestration | Docker Compose (local) / Kubernetes (production) |
| Observability | Prometheus + Grafana |
| Build | Maven |

---

## Why Build This?

Apache Hudi was created at Uber in 2016 to solve exactly this problem at petabyte scale. Understanding Hudi deeply means understanding why each of its design decisions exists — the timeline, the file group model, the two-phase compaction, the dual index strategy. MiniLake is a from-scratch implementation of these ideas at a scale you can run on a laptop, built to develop genuine intuition for the distributed systems problems behind modern data lakehouses.

---

## Project Status

| Component | Status |
|---|---|
| Timeline / Commit Log | 🔨 In Progress |
| Concurrency Control | 🔨 In Progress |
| Bloom Filter Index | 🔨 In Progress |
| Record-Level Index | 🔨 In Progress |
| Async Compaction | 📋 Planned |
| Snapshot Query Mode | 📋 Planned |
| Incremental Query Mode | 📋 Planned |
| Kubernetes Deployment | 📋 Planned |
| Prometheus / Grafana | 📋 Planned |

---

## Getting Started

```bash
# Clone the repo
git clone https://github.com/4VinayakaV/MiniLake.git
cd MiniLake

# Start local object storage (MinIO)
docker-compose up -d minio

# Build
mvn clean install

# Run the demo — 5 concurrent writers, conflict detection, snapshot query
mvn exec:java -Dexec.mainClass="com.minilake.demo.ConcurrentWriteDemo"
```

---

## Inspiration

- [Apache Hudi](https://hudi.apache.org/) — the open-source transactional data lake platform that inspired this project
- [Hudi Architecture Deep Dive](https://hudi.apache.org/docs/next/timeline) — the timeline design
- [Uber Engineering Blog: Hudi](https://www.uber.com/blog/hoodie/) — the original problem statement
- Onehouse — building the world's most interoperable data lakehouse on top of Hudi

---

## Author

Vinayaka Viswanatha  
MS Software Engineering, Rochester Institute of Technology  
[LinkedIn](https://www.linkedin.com/in/vinayaka-viswanatha04) | [GitHub](https://github.com/4VinayakaV)