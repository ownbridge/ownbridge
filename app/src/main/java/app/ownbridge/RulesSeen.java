// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * How the Guardian's rules stood when somebody last looked, for the home screen. One failed read of a file is
 * no reason for a warning, so trouble only counts if a second look finds it too.
 *
 * <p>Plain Java. {@link #state}, {@link #timeToAsk} and {@link #answered} are for any thread, the rest only for
 * the log's own.
 */
final class RulesSeen {
    private static final long ASK_AGAIN_AFTER_MS = 60_000;

    /** {@code LOOK_AGAIN}: nobody has been able to look yet. */
    private volatile RuleBook.State state = RuleBook.State.LOOK_AGAIN;
    private volatile long askedAt = -ASK_AGAIN_AFTER_MS;
    /** Whether such a look still waits for its turn. If the key store hangs, no more are added. */
    private final AtomicBoolean asking = new AtomicBoolean();
    /** Something seems wrong with the rules, but it was seen only once. */
    private boolean doubted;
    /** What is going on now is a new look, after the one that gave the doubt. */
    private boolean secondLook;

    RuleBook.State state() {
        return state;
    }

    /**
     * Whether to have the rules looked at now: if nobody has yet, or something was wrong, and not too often.
     * After a yes, the caller must have it done and then call {@link #answered}.
     *
     * @param now by a clock that only goes up
     */
    boolean timeToAsk(long now) {
        if (state != RuleBook.State.KNOWN && now - askedAt >= ASK_AGAIN_AFTER_MS
                && asking.compareAndSet(false, true)) {
            askedAt = now;
            return true;
        }
        return false;
    }

    void answered() {
        asking.set(false);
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

    /** Something else changed them, so what was seen no longer counts, and the next one to ask is not too early. */
    void forget() {
        state = RuleBook.State.LOOK_AGAIN;
        doubted = false;
        askedAt = -ASK_AGAIN_AFTER_MS;
    }
}
