// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;

/**
 * The way in to locked storage. One working store and one private store for the whole app, so
 * every screen and service sees the same open keys and the same timer.
 *
 * The Guardian's log is in the working store (see {@link GuardianLog}). Later the owner's own things,
 * such as passwords, go in the private store, which is still empty.
 */
final class LockedStorage {
    private static WorkingStore working;
    private static PrivateStore owner;

    private LockedStorage() {
    }

    static synchronized WorkingStore working(Context context) {
        if (working == null) {
            working = new WorkingStore(context.getApplicationContext(), WorkingStore.LEVEL);
        }
        return working;
    }

    /** For tests: what the app starting again does to the working store. The files and keys stay. */
    static synchronized void restart() {
        working = null;
    }

    /** For tests: the same, with a store that the test made. */
    static synchronized void restartWith(WorkingStore made) {
        working = made;
    }

    static synchronized PrivateStore owner(Context context) {
        if (owner == null) {
            owner = new PrivateStore(context.getApplicationContext(), PrivateStore.LEVEL);
        }
        return owner;
    }
}
