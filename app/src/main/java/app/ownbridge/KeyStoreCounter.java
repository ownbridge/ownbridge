// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.List;

/**
 * An {@link UpCounter} in Android's key store. The key store has no place for a number, so the number
 * and its tag are in the name of a key ("ownbridge.working.count.17.9f3a…"). The key itself is never used.
 *
 * Why there: the key store's files are not among the app's own, so a copy of the app's files put back
 * from a backup leaves this as it was. What it cannot stop is someone with full control of the phone
 * (root), who can put the key store back too.
 *
 * A key store in trouble makes every call here fail. It must not read as zero: good settings would then look
 * as if the counter had been lost.
 */
final class KeyStoreCounter implements UpCounter {
    private final String prefix;
    private final SureKeys keys;

    KeyStoreCounter(String prefix) {
        this(prefix, LockedKeys.sure());
    }

    KeyStoreCounter(String prefix, SureKeys keys) {
        this.prefix = prefix;
        this.keys = keys;
    }

    @Override
    public synchronized Mark read() throws StoreException {
        return highestOf(keys.startingWith(prefix));
    }

    private Mark highestOf(List<String> aliases) {
        Mark highest = Mark.NONE;
        for (String alias : aliases) {
            Mark each = markIn(alias);
            if (each.number > highest.number) {
                highest = each;
            }
        }
        return highest;
    }

    /** The new key is made before the old one goes, so stopping in between leaves the higher number. */
    @Override
    public synchronized void raise(Mark to) throws StoreException {
        List<String> old = keys.startingWith(prefix);
        if (to.number <= highestOf(old).number) {
            throw new StoreException("The counter can only go up");
        }
        keys.makeMarker(prefix + to.number + "." + to.tag);
        for (String alias : old) {
            keys.delete(alias);
        }
    }

    @Override
    public synchronized void clear() throws StoreException {
        for (String alias : keys.startingWith(prefix)) {
            keys.delete(alias);
        }
    }

    private Mark markIn(String alias) {
        String[] parts = alias.substring(prefix.length()).split("\\.", 2);
        try {
            return parts.length == 2 ? new Mark(Long.parseLong(parts[0]), parts[1]) : Mark.NONE;
        } catch (NumberFormatException notOurs) {
            return Mark.NONE;
        }
    }
}
