// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.List;

/**
 * An {@link UpCounter} in Android's key store. The key store has no place for a number, so the number
 * is in the name of a key ("ownbridge.working.count.17"). The key itself is never used.
 *
 * Why there: the key store's files are not among the app's own, so a copy of the app's files put back
 * from a backup leaves this as it was. What it cannot stop is someone with full control of the phone
 * (root), who can put the key store back too.
 */
final class KeyStoreCounter implements UpCounter {
    private final String prefix;

    KeyStoreCounter(String prefix) {
        this.prefix = prefix;
    }

    @Override
    public synchronized long read() throws StoreException {
        long highest = 0;
        for (String alias : LockedKeys.namesStartingWith(prefix)) {
            highest = Math.max(highest, numberIn(alias));
        }
        return highest;
    }

    /** The new key is made before the old one goes, so stopping in between leaves the higher number. */
    @Override
    public synchronized void raise(long to) throws StoreException {
        List<String> old = new ArrayList<>(LockedKeys.namesStartingWith(prefix));
        if (to <= read()) {
            throw new StoreException("The counter can only go up");
        }
        LockedKeys.makeMarker(prefix + to);
        for (String alias : old) {
            LockedKeys.delete(alias);
        }
    }

    @Override
    public synchronized void clear() throws StoreException {
        for (String alias : LockedKeys.namesStartingWith(prefix)) {
            LockedKeys.delete(alias);
        }
    }

    private long numberIn(String alias) {
        try {
            return Long.parseLong(alias.substring(prefix.length()));
        } catch (NumberFormatException notOurs) {
            return 0;
        }
    }
}
