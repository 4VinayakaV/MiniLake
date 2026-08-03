package com.minilake.table;

import java.util.UUID;

/**
 * A file group is the unit of storage MiniLake writes records into — conceptually,
 * "the set of files that together hold one shard of the table's records." Day 1 only
 * ever creates one file group per commit and writes a single base file into it (no
 * updates, so no delta/log files yet, no compaction, no reuse of an existing group
 * across commits). The type exists now anyway because the base-file naming scheme
 * (`<fileGroupId>_<commitTime>.parquet`) is part of the on-disk layout from day one,
 * and because upserts later will need to resolve a record key to an *existing* file
 * group rather than always minting a new one.
 */
public final class FileGroup {

    private final String fileGroupId;

    public FileGroup(String fileGroupId) {
        this.fileGroupId = fileGroupId;
    }

    public static FileGroup newFileGroup() {
        return new FileGroup(UUID.randomUUID().toString());
    }

    public String getFileGroupId() {
        return fileGroupId;
    }

    /** The storage key for this file group's base file under a given table and commit. */
    public String baseFileKey(String tableName, String commitTime) {
        return tableName + "/" + fileGroupId + "_" + commitTime + ".parquet";
    }
}
