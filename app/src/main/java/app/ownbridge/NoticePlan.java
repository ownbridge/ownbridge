// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.stream.Collectors;

/**
 * Decides about our own notifications: whether the silent one must show, change or go, and which reminders are on the
 * screen. Plain Java, so all of it is tested on a computer. {@link OwnNotices} does what it says. For one thread.
 */
final class NoticePlan {
    enum Do { SHOW, REMOVE, LEAVE }

    private static final long TRY_AGAIN_AFTER_MS = 15 * 60_000;
    private static final int MOST_TRIES = 4;

    /** The words that are on the screen, or null if they are not or if nobody knows. */
    private String shown;
    /** The newest message when that was drawn. Android tells us this number when it is swiped away. */
    private long drawnFor;
    /** The newest that those words stand for now. They can stay the same while messages come and go. */
    private long standsFor;
    /** What it stood for when the owner swiped it away, or 0. It stays away until something newer comes in. */
    private long swiped;

    /** The reminders on the screen: the messages of each, by when it was due. */
    private final Map<Long, List<Long>> rung = new TreeMap<>();
    private int tries;

    /** @param swiped as it was before a restart, see {@link #swiped} */
    NoticePlan(long swiped) {
        this.swiped = swiped;
    }

    // ---- How much waits -------------------------------------------------------------------

    /**
     * @param on the owner switched it on
     * @param words what it would say
     * @param lastNumber of all that came in. If it is lower than what was swiped away, the numbers began again
     */
    Do count(SummaryCount count, boolean on, String words, long lastNumber) {
        if (!on) {
            return Do.REMOVE;
        }
        if (!count.known) {
            return Do.LEAVE; // Nothing would be a claim that nobody can make now.
        }
        if (count.waiting == 0) {
            return Do.REMOVE;
        }
        if (swiped != 0 && count.newest <= swiped && swiped <= lastNumber) {
            return Do.LEAVE;
        }
        swiped = 0; // It is back, and from now on it follows every change again.
        standsFor = count.newest;
        return words.equals(shown) ? Do.LEAVE : Do.SHOW;
    }

    /** It is on the screen now. */
    void isShown(String words, long newest) {
        shown = words;
        drawnFor = newest;
        standsFor = newest;
    }

    /** It is not, or nobody knows. */
    void isNotShown() {
        shown = null;
    }

    /**
     * @param newest what the one that was swiped away was drawn for
     * @return false if another one was drawn since, and that is on the screen
     */
    boolean isSwiped(long newest) {
        if (shown != null && newest != drawnFor) {
            return false;
        }
        swiped = shown == null ? newest : standsFor; // Null from before a restart, say.
        shown = null;
        return true;
    }

    /** For after a restart. */
    long swiped() {
        return swiped;
    }

    void forgetSwipe() {
        swiped = 0;
        shown = null;
    }

    // ---- Reminders ------------------------------------------------------------------------

    /** These are due, each with its messages. */
    void ring(Map<Long, List<Long>> due) {
        rung.putAll(due);
    }

    /**
     * Takes away the reminders of which nothing is new any more.
     *
     * @return whether there were any
     */
    boolean dropHandled(LongPredicate waits) {
        return rung.values().removeIf(marks -> marks.stream().noneMatch(waits::test));
    }

    /** The apps of what is still new of them, each once, and what was due first in front. */
    List<String> apps(LongPredicate waits, LongFunction<String> appOf) {
        return rung.values().stream().flatMap(List::stream).filter(waits::test).map(appOf::apply)
                .filter(each -> !each.isEmpty()).distinct().collect(Collectors.toList());
    }

    int reminders() {
        return rung.size();
    }

    void noReminders() {
        rung.clear();
    }

    // ---- Trying again ---------------------------------------------------------------------

    /**
     * A reminder may be due and the store does not open.
     *
     * @return how long to wait, each time twice as long, or 0 to stop. Then something else has to open the store
     */
    long tryAgainAfter() {
        return tries >= MOST_TRIES ? 0 : TRY_AGAIN_AFTER_MS << tries++;
    }

    void storeOpens() {
        tries = 0;
    }
}
