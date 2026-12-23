// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;

/**
 * The way in to locked storage. One working store and one private store for the whole app, so
 * every screen and service sees the same open keys and the same timer.
 *
 * Stage 2 and later put their things here: login codes and passwords in the private store,
 * what the Guard has sorted in the working store. Build 4 only makes the places, and nothing
 * else in OwnBridge uses them yet.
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

    static synchronized PrivateStore owner(Context context) {
        if (owner == null) {
            owner = new PrivateStore(context.getApplicationContext(), PrivateStore.LEVEL);
        }
        return owner;
    }
}
