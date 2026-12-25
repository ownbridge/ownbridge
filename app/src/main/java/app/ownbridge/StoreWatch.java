// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.os.SystemClock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Looks whether the working store still opens, and remembers the answer for the home screen. Android can
 * lose the key, for example with an update. The Guardian then goes on listening but can keep nothing, and
 * without this it would say that all is well.
 */
final class StoreWatch {
    /** A phone that has only just started can be busy for a moment. That is no reason for a warning. */
    private static final long LOOK_TWICE_AFTER_MS = 2_000;
    // The key store can hang, and must never hold up the home screen.
    private static final ExecutorService LOOKING = Executors.newSingleThreadExecutor();

    private static volatile StoreTrouble last = StoreTrouble.NONE;

    private StoreWatch() {
    }

    /** What was found the last time. Quick, so the home screen can ask as often as it likes. */
    static StoreTrouble last() {
        return last;
    }

    /** Looks again, on a thread of its own. Makes no store if there is none. */
    static void look(Context context) {
        Context app = context.getApplicationContext();
        LOOKING.execute(() -> {
            StoreTrouble found = LockedStorage.working(app).trouble();
            if (found == StoreTrouble.NOT_SURE && last == StoreTrouble.NONE) {
                SystemClock.sleep(LOOK_TWICE_AFTER_MS);
                found = LockedStorage.working(app).trouble();
            }
            last = found;
        });
    }
}
