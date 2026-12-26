// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.os.SystemClock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Looks whether the working store still opens, and remembers the answer for the home screen. Android can
 * lose the key, for example with an update. The Guardian then goes on listening but can keep nothing, and
 * without this it would say that all is well.
 */
final class StoreWatch {
    /** A phone that has only just started can be busy for a moment. That is no reason for a warning. */
    private static final long LOOK_TWICE_AFTER_MS = 2_000;
    private static final long LOOK_AGAIN_AFTER_MS = 30_000;
    // The key store can hang, and must never hold up the home screen.
    private static final ExecutorService LOOKING = Executors.newSingleThreadExecutor();

    private static volatile StoreTrouble last = StoreTrouble.NONE;
    /** Whether anyone has looked yet. Until then, no trouble only means that nobody knows. */
    private static volatile boolean looked;
    /** Looks asked for and not finished, and when the last one was asked for. */
    private static final AtomicInteger WAITING = new AtomicInteger();
    private static volatile long asked;

    private StoreWatch() {
    }

    /** What was found the last time. Quick, so the home screen can ask as often as it likes. */
    static StoreTrouble last() {
        return last;
    }

    /** Whether anyone has looked yet. */
    static boolean looked() {
        return looked;
    }

    /** Whether the store was looked at, and nothing was wrong. */
    static boolean allWell() {
        return looked && last == StoreTrouble.NONE;
    }

    /** For the home screen, while the owner can see it: trouble that may pass is looked at now and then. */
    static void follow(Context context) {
        if (last == StoreTrouble.NOT_SURE && WAITING.get() == 0
                && SystemClock.elapsedRealtime() - asked >= LOOK_AGAIN_AFTER_MS) {
            look(context);
        }
    }

    /** Looks again, on a thread of its own. Makes no store if there is none. */
    static void look(Context context) {
        Context app = context.getApplicationContext();
        asked = SystemClock.elapsedRealtime();
        WAITING.incrementAndGet();
        LOOKING.execute(() -> {
            try {
                StoreTrouble found = LockedStorage.working(app).trouble();
                if (found == StoreTrouble.NOT_SURE && last == StoreTrouble.NONE) {
                    SystemClock.sleep(LOOK_TWICE_AFTER_MS);
                    found = LockedStorage.working(app).trouble();
                }
                last = found;
                looked = true;
            } finally {
                WAITING.decrementAndGet();
            }
        });
    }
}
