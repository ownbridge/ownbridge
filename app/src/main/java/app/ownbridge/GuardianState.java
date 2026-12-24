// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * Whether the Guardian is listening, worked out from what happened and when. Plain Java, so all of it
 * is tested on a computer. {@link Guardian} feeds it what Android says.
 *
 * <p>The times are of a clock that stands still while the phone sleeps. Otherwise a phone that was
 * asleep for an hour would look like a Guardian that did not answer for an hour.
 */
final class GuardianState {
    /** What the owner is told. */
    enum Status {
        /** The owner never gave it access to the notifications. */
        NOT_SET_UP,
        /** It had access once, and now it has not. */
        SWITCHED_OFF,
        /** It has access, and Android is expected to connect it any moment. */
        WAKING,
        AWAKE,
        /** It has access, but it is not listening, so messages may be missed. */
        ASLEEP
    }

    /** How long Android may take to connect it before it counts as asleep. */
    static final long PATIENCE_MS = 15_000;
    /** How long Android may take to answer it. */
    static final long ANSWER_MS = 5_000;
    /** After this many faults it stops, because it runs inside the home screen. */
    static final int MOST_FAULTS = 5;
    private static final long NOT_NOW = -1;

    /** The one Android has connected, or null. Kept here, so it cannot disagree with the rest. */
    private Object listener;
    private long waitingSince = NOT_NOW;
    private long askedAt = NOT_NOW;
    private int faults;
    private int seen;

    synchronized Status status(boolean hasAccess, boolean hadAccess, long now) {
        if (!hasAccess) {
            waitingSince = NOT_NOW; // The next time it gets access, the wait starts anew.
            return hadAccess ? Status.SWITCHED_OFF : Status.NOT_SET_UP;
        }
        if (hasGivenUp()) {
            return Status.ASLEEP;
        }
        if (listener != null) {
            return askedAt != NOT_NOW && now - askedAt >= ANSWER_MS ? Status.ASLEEP : Status.AWAKE;
        }
        return waitingSince != NOT_NOW && now - waitingSince >= PATIENCE_MS
                ? Status.ASLEEP : Status.WAKING;
    }

    synchronized void connected(Object who) {
        listener = who;
        waitingSince = NOT_NOW;
        askedAt = NOT_NOW;
    }

    /**
     * Android let go of this one. Not a reason to wait for it if the owner took the access away.
     *
     * @return false if another one took its place or it was let go before. Then nothing changes
     */
    synchronized boolean disconnected(Object who, boolean hasAccess, long now) {
        if (listener == null || listener != who) {
            return false;
        }
        listener = null;
        askedAt = NOT_NOW;
        waitingSince = hasAccess ? now : NOT_NOW;
        return true;
    }

    synchronized Object listener() {
        return listener;
    }

    /**
     * Someone looks at the Guardian and it is not connected, so Android is asked to connect it.
     * The wait counts from the first time.
     *
     * @return whether to ask Android
     */
    synchronized boolean wake(long now) {
        if (listener != null || hasGivenUp()) {
            return false;
        }
        if (waitingSince == NOT_NOW) {
            waitingSince = now;
        }
        return true;
    }

    /**
     * It is connected as far as we know. Time to ask Android something small, to see if it answers.
     *
     * @return whether to ask. Not while the last question is still open
     */
    synchronized boolean ask(long now) {
        if (listener == null || hasGivenUp() || askedAt != NOT_NOW) {
            return false;
        }
        askedAt = now;
        return true;
    }

    synchronized void answered() {
        askedAt = NOT_NOW;
    }

    /** Something went wrong in our own code while Android called it. */
    synchronized void fault() {
        faults++;
    }

    /** It went wrong too often. It stays asleep until the owner wakes it, or the app starts again. */
    synchronized boolean hasGivenUp() {
        return faults >= MOST_FAULTS;
    }

    /** The owner wants it to try again. A question that is still open stays open, or it would look awake. */
    synchronized void startOver(long now) {
        faults = 0;
        waitingSince = listener != null ? NOT_NOW : now;
    }

    synchronized void saw() {
        if (seen < Integer.MAX_VALUE) {
            seen++;
        }
    }

    /** How many notifications it saw since the app started. */
    synchronized int seen() {
        return seen;
    }
}
