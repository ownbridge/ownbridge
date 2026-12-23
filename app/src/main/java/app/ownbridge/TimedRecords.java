// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.File;
import java.util.Arrays;
import java.util.function.LongSupplier;

/**
 * The private store's records. It keeps no key. Every call asks the {@link SessionKey} for the key
 * at that moment, uses it for that one call and wipes its copy. So once the owner's minute is up,
 * or the store is locked, every call fails, whoever still holds this object.
 *
 * Plain Java, with the clock passed in so the timing is tested without waiting.
 *
 * Limit: the minute is checked when a call starts. A call that began just before the minute ended
 * runs to its end (a few milliseconds for one small record). It is not checked in the middle.
 */
final class TimedRecords implements Records {
    /** The message when the store is shut. The Storage page and tests look for the word "locked". */
    static final String LOCKED = "The private store is locked";

    private final File folder;
    private final String level;
    private final SessionKey session;
    private final LongSupplier clock;

    TimedRecords(File folder, String level, SessionKey session, LongSupplier clock) {
        this.folder = folder;
        this.level = level;
        this.session = session;
        this.clock = clock;
    }

    @Override
    public void put(String name, byte[] value) throws StoreException {
        open().put(name, value);
    }

    @Override
    public byte[] get(String name) throws StoreException {
        return open().get(name);
    }

    @Override
    public void remove(String name) throws StoreException {
        open().remove(name);
    }

    @Override
    public RecordFiles.Listing list() throws StoreException {
        return open().list();
    }

    // ---- Inside ---------------------------------------------------------------------------

    /** Records over the key as it is right now. Used for one call, never kept. */
    private RecordFiles open() throws StoreException {
        byte[] key = session.get(clock.getAsLong());
        if (key == null) {
            throw new StoreException(LOCKED);
        }
        try {
            return new RecordFiles(folder, level, key);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }
}
