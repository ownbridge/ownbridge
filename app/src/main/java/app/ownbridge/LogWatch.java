// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * Whether the Guardian's log still works, for the home screen. Without this the log could stop without a word:
 * if the counter in the key store fails, if the phone is too full to save, or if the key store does not answer
 * at all. One bad moment is no reason for a warning, so a failure only counts if a second look finds it too.
 *
 * <p>Plain Java. {@link #state}, {@link #timeToAsk} and {@link #answered} are for any thread, the rest only for
 * the log's own.
 */
final class LogWatch {
    enum State {
        /** Nobody can tell right now, or there is no log yet. That is no trouble, but it is not all well either. */
        NOT_KNOWN,
        WORKS,
        /** Lines are not kept, or not saved. */
        STOPPED
    }

    private static final long ASK_AGAIN_AFTER_MS = 60_000;
    /**
     * This many looks at the screen without an answer, and the log hangs. Looks are counted and not time,
     * because time also goes by while the phone sleeps or Android has paused the app.
     */
    static final int LOOKS_WITHOUT_ANSWER = 30;
    /** After this many, what it said before no longer counts. */
    static final int LOOKS_BEFORE_DOUBT = 3;
    static final long LOOKS_APART_MS = 900;

    private volatile State found = State.NOT_KNOWN;
    /** Something went wrong, but it was seen only once. */
    private volatile boolean doubted;
    /** Lines that are too old could not be removed. The log works, but not all is well. */
    private volatile boolean oldLinesStay;

    // These five are only touched while holding the lock.
    private boolean asking;
    private boolean askedBefore;
    private long askedAt;
    private int looksWithoutAnswer;
    private long lookedAt;

    // Only the log's own thread touches this one.
    /** What is going on now is a new look, after the one that gave the doubt. */
    private boolean secondLook;

    /** What the owner should know. If the log does not answer, that counts more than what it said before. */
    synchronized State state() {
        if (looksWithoutAnswer >= LOOKS_WITHOUT_ANSWER) {
            return State.STOPPED;
        }
        boolean unsure = doubted || oldLinesStay || looksWithoutAnswer >= LOOKS_BEFORE_DOUBT;
        return found == State.WORKS && unsure ? State.NOT_KNOWN : found;
    }

    /**
     * For the home screen, each time it looks. Says whether to have the log looked at now, once a minute at
     * most. After a yes, the caller must have it done and then call {@link #answered}.
     *
     * @param now by a clock that only goes up
     */
    synchronized boolean timeToAsk(long now) {
        if (asking) {
            if (now - lookedAt >= LOOKS_APART_MS) {
                lookedAt = now;
                looksWithoutAnswer++;
            }
            return false;
        }
        if (askedBefore && now - askedAt < ASK_AGAIN_AFTER_MS) {
            return false;
        }
        asking = true;
        askedBefore = true;
        askedAt = now;
        lookedAt = now;
        return true;
    }

    synchronized void answered() {
        asking = false;
        looksWithoutAnswer = 0;
    }

    /** Something changed, so the next one to look need not wait. */
    synchronized void askSoon() {
        askedBefore = false;
    }

    /** There is no log, so nobody can say that it works. */
    void noLogYet() {
        found = State.NOT_KNOWN;
        doubted = false;
    }

    void oldLinesStay(boolean stay) {
        oldLinesStay = stay;
    }

    /** What is seen until {@link #lookEnds} counts as a second look, if there was a doubt. */
    void lookBegins() {
        secondLook = doubted;
    }

    void lookEnds() {
        secondLook = false;
    }

    /** @return whether this gives a doubt, so that somebody has to look a second time soon */
    boolean saw(boolean works) {
        if (works) {
            doubted = false;
            found = State.WORKS;
        } else if (secondLook) {
            found = State.STOPPED;
        } else if (!doubted) {
            doubted = true;
            return true;
        }
        return false;
    }
}
