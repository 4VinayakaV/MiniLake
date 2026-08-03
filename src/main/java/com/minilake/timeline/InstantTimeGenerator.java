package com.minilake.timeline;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Generates commit times: 17-digit strings ({@code yyyyMMddHHmmssSSS}) that are both
 * human-readable and strictly increasing across successive calls.
 *
 * <p>Plain wall-clock formatting isn't quite enough on its own — two commits requested
 * within the same millisecond (easily possible; this is well within what a single JVM
 * can do) would otherwise get the same commitTime, and the timeline relies on distinct,
 * ordered commit times to know which commit happened before which. So this tracks the
 * last value handed out and, if the clock hasn't strictly advanced past it, bumps it by
 * one instead of reusing it.
 *
 * <p>Single-writer only: Day 1 has no concurrency control, so this class doesn't need
 * to coordinate across processes or threads beyond its own synchronization.
 */
public final class InstantTimeGenerator {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private static String lastIssued = "";

    private InstantTimeGenerator() {
    }

    public static synchronized String next() {
        String candidate = LocalDateTime.now().format(FORMAT);
        if (candidate.compareTo(lastIssued) <= 0) {
            candidate = bump(lastIssued);
        }
        lastIssued = candidate;
        return candidate;
    }

    private static String bump(String commitTime) {
        long asNumber = Long.parseLong(commitTime) + 1;
        return String.valueOf(asNumber);
    }
}
