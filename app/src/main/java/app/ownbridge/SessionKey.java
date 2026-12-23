// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.Arrays;

/**
 * Holds the private store's data key in memory for a short while after the owner unlocks it, then
 * forgets it. Plain Java, with the clock passed in so the timing is tested without waiting.
 *
 * Memory cannot be promised clean: the key is overwritten here, but copies the Java runtime made
 * on the way may linger until it reuses that memory.
 */
final class SessionKey {
    private final long openForMillis;
    private byte[] key;
    private long closesAt;

    SessionKey(long openForMillis) {
        this.openForMillis = openForMillis;
    }

    /** Keeps the key from {@code now} for the allowed time. Replaces and wipes any earlier key. */
    synchronized void open(byte[] dataKey, long now) {
        close();
        key = Arrays.copyOf(dataKey, dataKey.length);
        closesAt = now + openForMillis;
    }

    /** The key, or null if it was never opened, has run out, or was closed. */
    synchronized byte[] get(long now) {
        if (key != null && now >= closesAt) {
            close();
        }
        return key == null ? null : Arrays.copyOf(key, key.length);
    }

    /** Whether the key is there at {@code now}, without handing out a copy of it. */
    synchronized boolean isOpen(long now) {
        if (key != null && now >= closesAt) {
            close();
        }
        return key != null;
    }

    synchronized void close() {
        if (key != null) {
            Arrays.fill(key, (byte) 0);
            key = null;
        }
    }
}
