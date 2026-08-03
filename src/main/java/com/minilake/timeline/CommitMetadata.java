package com.minilake.timeline;

import java.util.ArrayList;
import java.util.List;

/**
 * The JSON payload stored in a {@code COMPLETED} instant file
 * ({@code <commitTime>.commit}). This is the only place a reader learns which base
 * files are actually part of the table — see {@link Timeline#readCommitMetadata}.
 *
 * <p>Plain mutable POJO with a no-arg constructor and getters/setters, which is what
 * Jackson needs to serialize/deserialize without extra configuration.
 */
public class CommitMetadata {

    private String commitTime;
    private List<WrittenFile> writtenFiles = new ArrayList<>();
    private long totalRecordCount;

    public String getCommitTime() {
        return commitTime;
    }

    public void setCommitTime(String commitTime) {
        this.commitTime = commitTime;
    }

    public List<WrittenFile> getWrittenFiles() {
        return writtenFiles;
    }

    public void setWrittenFiles(List<WrittenFile> writtenFiles) {
        this.writtenFiles = writtenFiles;
    }

    public long getTotalRecordCount() {
        return totalRecordCount;
    }

    public void setTotalRecordCount(long totalRecordCount) {
        this.totalRecordCount = totalRecordCount;
    }

    /** One base file written as part of this commit, and the file group it belongs to. */
    public static class WrittenFile {
        private String fileGroupId;
        private String path;
        private long recordCount;

        public String getFileGroupId() {
            return fileGroupId;
        }

        public void setFileGroupId(String fileGroupId) {
            this.fileGroupId = fileGroupId;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public long getRecordCount() {
            return recordCount;
        }

        public void setRecordCount(long recordCount) {
            this.recordCount = recordCount;
        }
    }
}
