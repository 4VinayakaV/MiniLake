package com.minilake.timeline;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minilake.storage.StorageClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The append-only commit log for one table. Every write to this class only ever adds a
 * new object to storage — nothing is ever edited or deleted — which is exactly why the
 * timeline works on top of immutable object storage in the first place.
 *
 * <p>Read carefully: {@link #listCompletedCommitTimes} and {@link #readCommitMetadata}
 * are the only two methods a reader should ever call. They're also the ones the
 * REQUESTED/INFLIGHT-only test in the test suite deliberately bypasses, by calling
 * {@link #createRequested} and {@link #transitionToInflight} directly and never calling
 * {@link #completeCommit}.
 */
public class Timeline {

    private final StorageClient storage;
    private final String tableName;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public Timeline(StorageClient storage, String tableName) {
        this.storage = storage;
        this.tableName = tableName;
    }

    /** Records intent to commit: "a writer is about to start commitTime." */
    public void createRequested(String commitTime) {
        Instant instant = new Instant(commitTime, InstantState.REQUESTED);
        storage.put(instant.key(tableName), new byte[0]);
    }

    /** Records that the writer has started actively writing base files for commitTime. */
    public void transitionToInflight(String commitTime) {
        Instant instant = new Instant(commitTime, InstantState.INFLIGHT);
        storage.put(instant.key(tableName), new byte[0]);
    }

    /**
     * Publishes the commit: writes the {@code COMPLETED} instant carrying
     * {@code metadata} as JSON. This is the single moment a commit becomes visible to
     * readers — everything before this call (REQUESTED, INFLIGHT, the base file itself)
     * is invisible to {@link #listCompletedCommitTimes}.
     */
    public void completeCommit(String commitTime, CommitMetadata metadata) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(metadata);
            Instant instant = new Instant(commitTime, InstantState.COMPLETED);
            storage.put(instant.key(tableName), json);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize commit metadata for commit " + commitTime, e);
        }
    }

    /**
     * Lists the commit times of every {@code COMPLETED} commit, oldest first. This is
     * the entry point for a replay-based read: a reader starts here rather than by
     * listing base files directly, so REQUESTED and INFLIGHT commits (and any base
     * files they wrote) are never visible.
     */
    public List<String> listCompletedCommitTimes() {
        String timelineDir = Instant.timelineDir(tableName);
        List<String> completedCommitTimes = new ArrayList<>();
        for (String key : storage.list(timelineDir)) {
            String fileName = key.substring(timelineDir.length());
            // Only the COMPLETED suffix is exactly ".commit" — REQUESTED and INFLIGHT
            // instants end in ".commit.requested" / ".commit.inflight" respectively, so
            // this check alone is enough to tell them apart without a regex.
            String suffix = "." + InstantState.COMPLETED.fileSuffix();
            if (fileName.endsWith(suffix)) {
                completedCommitTimes.add(fileName.substring(0, fileName.length() - suffix.length()));
            }
        }
        Collections.sort(completedCommitTimes);
        return completedCommitTimes;
    }

    /** Reads and parses the JSON metadata for a {@code COMPLETED} commit. */
    public CommitMetadata readCommitMetadata(String commitTime) {
        Instant instant = new Instant(commitTime, InstantState.COMPLETED);
        byte[] json = storage.get(instant.key(tableName));
        try {
            return objectMapper.readValue(json, CommitMetadata.class);
        } catch (IOException e) {
            throw new RuntimeException("Failed to parse commit metadata for commit " + commitTime, e);
        }
    }
}
