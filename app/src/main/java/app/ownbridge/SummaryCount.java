// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * How much waits in the Summary, for the word under its icon above the pinned apps and for our own notification, and what
 * comes back first of what is in Later, for the sign on the home screen. The log's own thread makes a new one after each
 * change, and the home screen only reads the last one, so it never waits for the store. Plain Java.
 */
final class SummaryCount {
    enum Says { FOR_YOU, NEW, NOTHING_NEW, NOTHING_YET, NOT_KNOWN }

    /** Nobody has been able to look. */
    static final SummaryCount NOT_KNOWN = new SummaryCount(false, false, SummaryLines.none(), false);
    /** Nothing was ever kept, or all of it was erased with its store. */
    static final SummaryCount NOTHING_KEPT = new SummaryCount(true, true, SummaryLines.none(), false);

    final boolean known;
    private final boolean nothingKept;
    /** Lines at the top: the reminders that came, and what is important by the lists. */
    final int forYou;
    /** All lines with something new on them. */
    final int waiting;
    /** Parts of it will not open, so there may be more. */
    final boolean mayBeMore;
    /** The number of the newest message that waits, or 0. A higher one means that something came in. */
    final long newest;
    /** How many reminders are still to come. All messages that come back at the same time are one. */
    final int reminders;
    /** When the first of those is due, or 0. It can be late, so this can be over. */
    final long remindAt;
    /** The app of the newest message that comes back then, or empty. */
    final String remindApp;

    private SummaryCount(boolean known, boolean nothingKept, SummaryLines lines, boolean mayBeMore) {
        this.known = known;
        this.nothingKept = nothingKept;
        this.mayBeMore = mayBeMore;
        forYou = lines.forTheOwner();
        waiting = lines.waiting();
        List<SummaryItem> all = lines.all().stream().flatMap(List::stream).flatMap(line -> line.messages.stream())
                .collect(Collectors.toList());
        newest = all.stream().filter(SummaryItem::waits).mapToLong(each -> each.number).max().orElse(0);
        List<SummaryItem> later = all.stream().filter(SummaryItem::isLater).collect(Collectors.toList());
        reminders = (int) later.stream().mapToLong(each -> each.remindAt).distinct().count();
        SummaryItem first = later.stream().min(Comparator.comparingLong((SummaryItem each) -> each.remindAt)
                .thenComparing(SummaryItem.NEWEST_FIRST)).orElse(null);
        remindAt = first == null ? 0 : first.remindAt;
        remindApp = first == null ? "" : first.app;
    }

    static SummaryCount of(SummaryLines lines, boolean mayBeMore) {
        return new SummaryCount(true, false, lines, mayBeMore);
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
