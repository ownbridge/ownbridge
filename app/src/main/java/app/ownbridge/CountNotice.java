// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * Whether our own silent notification must be on the screen: one line that says how much waits in the Summary. If the
 * owner swiped it away, it stays away until something newer comes in. Plain Java. {@link OwnNotices} does it.
 */
final class CountNotice {
    enum Do { SHOW, REMOVE, LEAVE }

    private CountNotice() {
    }

    /**
     * @param on the owner switched it on
     * @param swiped the {@link SummaryCount#newest} that it showed when the owner swiped it away, or 0
     * @param lastNumber of all that came in. If it is lower than what was swiped away, the numbers began again
     */
    static Do what(SummaryCount count, boolean on, long swiped, long lastNumber) {
        if (!on) {
            return Do.REMOVE;
        }
        if (!count.known) {
            return Do.LEAVE; // Nothing would be a claim that nobody can make now.
        }
        if (count.waiting == 0) {
            return Do.REMOVE;
        }
        return count.newest <= swiped && swiped <= lastNumber ? Do.LEAVE : Do.SHOW;
    }
}
