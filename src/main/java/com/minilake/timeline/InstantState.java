package com.minilake.timeline;

/**
 * The three states a commit instant moves through, always in this order and never
 * backwards: {@code REQUESTED} (a writer intends to commit) → {@code INFLIGHT} (the
 * writer is actively writing base files) → {@code COMPLETED} (the commit is durable
 * and visible to readers).
 *
 * <p>Each state is represented by a separate, immutable file on object storage rather
 * than one file whose contents get mutated in place — because object storage doesn't
 * support in-place mutation. "Transitioning" a commit means writing a new file, not
 * editing an existing one. See {@code docs/DAY1.md} for the full reasoning.
 */
public enum InstantState {
    REQUESTED("commit.requested"),
    INFLIGHT("commit.inflight"),
    COMPLETED("commit");

    private final String fileSuffix;

    InstantState(String fileSuffix) {
        this.fileSuffix = fileSuffix;
    }

    /** The suffix appended after the commit time in this state's instant file name. */
    public String fileSuffix() {
        return fileSuffix;
    }
}
