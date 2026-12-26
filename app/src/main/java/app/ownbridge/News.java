// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * What OwnBridge has to tell the owner in the box above the pinned apps. One thing at a time, the worst
 * first. Always in our own words, never in those of a message, because a stranger could write something that
 * looks like us, and anyone who holds the phone can read it. Plain Java, so the order is tested on a computer.
 */
enum News {
    NONE,
    /** New messages are not seen at all. */
    ASLEEP,
    /** Nothing is logged, and no rule can be read. */
    STORE_TROUBLE,
    RULES_LOST,
    RULES_NOT_TRUSTED;

    /** @param rules how the Guardian's rules stand. If nobody could look yet, there is nothing to tell */
    static News of(GuardianState.Status guardian, StoreTrouble store, RuleBook.State rules) {
        if (guardian == GuardianState.Status.ASLEEP) {
            return ASLEEP;
        }
        if (store != StoreTrouble.NONE) {
            return STORE_TROUBLE;
        }
        if (guardian != GuardianState.Status.AWAKE) {
            return NONE; // Without access there is no log, so its rules can wait.
        }
        return rules == RuleBook.State.LOST ? RULES_LOST
                : rules == RuleBook.State.NOT_TRUSTED ? RULES_NOT_TRUSTED : NONE;
    }

    /** Whether the Guardian's place must say that it needs the owner. Asleep says so by itself. */
    boolean needsOwner() {
        return this != NONE && this != ASLEEP;
    }
}
