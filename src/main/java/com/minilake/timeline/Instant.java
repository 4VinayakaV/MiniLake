package com.minilake.timeline;

/**
 * One instant on the timeline: a commit time paired with a state. Maps 1:1 to a single
 * object under {@code <table>/.minilake/timeline/}, e.g.
 * {@code 20260730120000000.commit.inflight}.
 */
public final class Instant {

    private final String commitTime;
    private final InstantState state;

    public Instant(String commitTime, InstantState state) {
        this.commitTime = commitTime;
        this.state = state;
    }

    public String getCommitTime() {
        return commitTime;
    }

    public InstantState getState() {
        return state;
    }

    /** The storage key this instant is (or will be) written to. */
    public String key(String tableName) {
        return timelineDir(tableName) + commitTime + "." + state.fileSuffix();
    }

    /** The prefix under which every instant for a table lives, regardless of state. */
    public static String timelineDir(String tableName) {
        return tableName + "/.minilake/timeline/";
    }
}
