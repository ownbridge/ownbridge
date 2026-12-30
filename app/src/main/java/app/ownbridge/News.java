// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * What OwnBridge has to tell the owner in the box above the pinned apps. One thing at a time, the worst
 * first. Always in our own words, never in those of a message, because a stranger could write something that
 * looks like us, and anyone who holds the phone can read it. Plain Java, so the order is tested on a computer.
 */
enum News {
    /** Nothing to tell, but not all of it is known to be well. */
    NONE,
    /** Nothing to tell, and everything that can be looked at is well. */
    ALL_QUIET,
    /** New messages are not seen at all. */
    ASLEEP,
    /** Nothing is logged, and no rule can be read. */
    STORE_TROUBLE,
    /** The storage opens, but lines are not kept or not saved. */
    LOG_STOPPED,
    RULES_LOST,
    RULES_NOT_TRUSTED,
    /** All is kept, but nobody can tell what is important to the owner. */
    LISTS_LOST,
    /** The owner has clearing on, and it cannot work for a reason of its own. The others say so by themselves. */
    CLEARING_PAUSED,
    /** The owner has clearing on, and the Guardian does not have its access any more. */
    CLEARING_WITHOUT_ACCESS;

    /**
     * What nobody could look at yet is no news, but it is not quiet either.
     *
     * @param storeLooked whether anybody has looked at the store. Until then no trouble means nothing
     * @param allRead nothing came in too fast to be read. It only matters while something is cleared
     */
    static News of(GuardianState.Status guardian, StoreTrouble store, boolean storeLooked, LogWatch.State log,
            RuleBook.State rules, ClearingState clearing, boolean allRead) {
        if (guardian == GuardianState.Status.ASLEEP) {
            return ASLEEP;
        }
        if (store != StoreTrouble.NONE) {
            return STORE_TROUBLE;
        }
        if (clearing != ClearingState.OFF && (guardian == GuardianState.Status.SWITCHED_OFF
                || guardian == GuardianState.Status.NOT_SET_UP)) {
            return CLEARING_WITHOUT_ACCESS;
        }
        if (guardian != GuardianState.Status.AWAKE) {
            return NONE; // Without access there is no log, so that and its rules can wait.
        }
        if (log == LogWatch.State.STOPPED) {
            return LOG_STOPPED;
        }
        if (rules == RuleBook.State.LOST) {
            return RULES_LOST;
        }
        if (rules == RuleBook.State.NOT_TRUSTED) {
            return RULES_NOT_TRUSTED;
        }
        if (rules == RuleBook.State.LISTS_LOST) {
            return LISTS_LOST;
        }
        if (clearing == ClearingState.PAUSED) {
            return CLEARING_PAUSED;
        }
        boolean clearingIsWell = clearing == ClearingState.OFF || clearing == ClearingState.ON && allRead;
        return clearingIsWell && storeLooked && log == LogWatch.State.WORKS && rules == RuleBook.State.KNOWN ? ALL_QUIET : NONE;
    }

    /** Whether there is something that the owner can tap. */
    boolean isTrouble() {
        return this != NONE && this != ALL_QUIET;
    }

    /** Whether the Guardian's place must say that it needs the owner. Asleep says so by itself. */
    boolean needsOwner() {
        return isTrouble() && this != ASLEEP;
    }
}
