package com.minilake.table;

import com.minilake.model.Event;
import com.minilake.storage.StorageClient;
import com.minilake.timeline.CommitMetadata;
import com.minilake.timeline.InstantTimeGenerator;
import com.minilake.timeline.Timeline;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The high-level entry point for one MiniLake table: composes the timeline, storage,
 * and Parquet layers into a transactional {@link #write} and a replay-based
 * {@link #read}. Everything below this class is a building block; this is the class a
 * caller (the demo, or a future query layer) actually talks to.
 */
public class MiniLakeTable {

    private final StorageClient storage;
    private final String tableName;
    private final Timeline timeline;

    public MiniLakeTable(StorageClient storage, String tableName) {
        this.storage = storage;
        this.tableName = tableName;
        this.timeline = new Timeline(storage, tableName);
    }

    /**
     * Writes {@code records} as a single new commit, walking the timeline through all
     * three states in order:
     * <ol>
     *   <li>REQUESTED — announce intent to commit</li>
     *   <li>INFLIGHT — actively write the Parquet base file</li>
     *   <li>COMPLETED — publish metadata pointing at the file(s) just written</li>
     * </ol>
     * Only after step 3 returns are these records visible to {@link #read}. Day 1 has
     * exactly one file group per commit; there's no existing table state to merge
     * into, so there's nothing yet to decide about reusing an existing file group.
     *
     * @return the commitTime of the new commit
     */
    public String write(List<Event> records) throws IOException {
        String commitTime = InstantTimeGenerator.next();
        timeline.createRequested(commitTime);
        timeline.transitionToInflight(commitTime);

        FileGroup fileGroup = FileGroup.newFileGroup();
        String baseFileKey = BaseFileWriter.write(records, storage, tableName, fileGroup, commitTime);

        CommitMetadata.WrittenFile writtenFile = new CommitMetadata.WrittenFile();
        writtenFile.setFileGroupId(fileGroup.getFileGroupId());
        writtenFile.setPath(baseFileKey);
        writtenFile.setRecordCount(records.size());

        CommitMetadata metadata = new CommitMetadata();
        metadata.setCommitTime(commitTime);
        metadata.setTotalRecordCount(records.size());
        metadata.setWrittenFiles(List.of(writtenFile));

        timeline.completeCommit(commitTime, metadata);
        return commitTime;
    }

    /**
     * The read path, and the central idea of Day 1: rather than listing whatever
     * Parquet files happen to sit under the table's prefix, this replays the timeline —
     * it lists only {@code COMPLETED} commits, reads each one's metadata to learn which
     * base files are actually live, and only then reads those files. A commit stuck at
     * REQUESTED or INFLIGHT (writer crashed mid-write, say) leaves orphaned files on
     * disk, but {@link Timeline#listCompletedCommitTimes} never surfaces it, so those
     * files are simply never read.
     */
    public List<Event> read() throws IOException {
        List<Event> allRecords = new ArrayList<>();
        for (String commitTime : timeline.listCompletedCommitTimes()) {
            CommitMetadata metadata = timeline.readCommitMetadata(commitTime);
            for (CommitMetadata.WrittenFile writtenFile : metadata.getWrittenFiles()) {
                allRecords.addAll(BaseFileReader.read(writtenFile.getPath(), storage));
            }
        }
        return allRecords;
    }
}
