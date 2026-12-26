// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * How the Guardian's rules stood when somebody last looked, for the home screen. One failed read of a file is
 * no reason for a warning, so trouble only counts if a second look finds it too.
 *
 * <p>Plain Java. {@link #state} is for any thread, the rest only for the log's own. {@link LogWatch} says when to
 * look again.
 */
final class RulesSeen {
    /** {@code LOOK_AGAIN}: nobody has been able to look yet. */
    private volatile RuleBook.State state = RuleBook.State.LOOK_AGAIN;
    /** Something seems wrong with the rules, but it was seen only once. */
    private boolean doubted;
    /** What is going on now is a new look, after the one that gave the doubt. */
    private boolean secondLook;

    RuleBook.State state() {
        return state;
    }

    /** What is seen until {@link #lookEnds} counts as a second look, if there was a doubt. */
    void lookBegins() {
        secondLook = doubted;
    }

    void lookEnds() {
        secondLook = false;
    }

    /** @return whether this gives a doubt, so that somebody has to look a second time soon */
    boolean saw(RuleBook.State found) {
        boolean toldAlready = state == RuleBook.State.LOST || state == RuleBook.State.NOT_TRUSTED;
        if (found == RuleBook.State.KNOWN) {
            doubted = false;
            state = found;
        } else if (secondLook || toldAlready) {
            state = found;
        } else if (!doubted) {
            doubted = true;
            return true;
        }
        return false;
    }

    /** There is no log, so there are no rules to look at. */
    void noLogYet(boolean rulesWereLost) {
        doubted = false;
        state = rulesWereLost ? RuleBook.State.LOST : RuleBook.State.KNOWN;
    }

    /** Something else changed them, so what was seen no longer counts. */
    void forget() {
        state = RuleBook.State.LOOK_AGAIN;
        doubted = false;
    }
}
