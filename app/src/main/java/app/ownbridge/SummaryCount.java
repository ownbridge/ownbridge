// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * How much waits in the Summary, for the word under its icon above the pinned apps and for our own notification. The log's own thread makes a new
 * one after each change, and the home screen only reads the last one, so it never waits for the store. Plain Java.
 */
final class SummaryCount {
    enum Says { FOR_YOU, NEW, NOTHING_NEW, NOTHING_YET, NOT_KNOWN }

    /** Nobody has been able to look. */
    static final SummaryCount NOT_KNOWN = new SummaryCount(false, false, 0, 0, false, 0);
    /** Nothing was ever kept, or all of it was erased with its store. */
    static final SummaryCount NOTHING_KEPT = new SummaryCount(true, true, 0, 0, false, 0);

    final boolean known;
    private final boolean nothingKept;
    /** Lines at the top, for what is important. */
    final int forYou;
    /** All lines with something new on them. */
    final int waiting;
    /** Parts of it will not open, so there may be more. */
    final boolean mayBeMore;
    /** The number of the newest message that waits, or 0. A higher one means that something came in. */
    final long newest;

    private SummaryCount(boolean known, boolean nothingKept, int forYou, int waiting, boolean mayBeMore,
            long newest) {
        this.known = known;
        this.nothingKept = nothingKept;
        this.forYou = forYou;
        this.waiting = waiting;
        this.mayBeMore = mayBeMore;
        this.newest = newest;
    }

    static SummaryCount of(SummaryLines lines, boolean mayBeMore) {
        long newest = lines.all().stream().flatMap(group -> group.stream()).flatMap(line -> line.messages.stream())
                .filter(SummaryItem::waits).mapToLong(each -> each.number).max().orElse(0);
        return new SummaryCount(true, false, lines.forYou.size(), lines.waiting(), mayBeMore, newest);
    }

    /**
     * What to say. "Nothing new" is good news, so only if everything is known to be well.
     *
     * @param allWell the Guardian is awake, and there is no trouble with its store, its log or its rules
     */
    Says says(GuardianState.Status guardian, boolean allWell) {
        if (waiting > 0) {
            return forYou > 0 ? Says.FOR_YOU : Says.NEW;
        }
        if (known && allWell && !nothingKept && !mayBeMore) {
            return Says.NOTHING_NEW;
        }
        boolean mayStillBegin = guardian == GuardianState.Status.AWAKE || guardian == GuardianState.Status.WAKING;
        return guardian == GuardianState.Status.NOT_SET_UP || nothingKept && mayStillBegin
                ? Says.NOTHING_YET : Says.NOT_KNOWN;
    }
}
