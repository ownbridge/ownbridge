// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;

/**
 * Settings that must not be turned back behind the owner's back, such as the Guardian's rules. The
 * encryption of {@link RecordFiles} notices a changed record, but not an old one put back whole: that
 * was a good record once. So all of these settings are in one record with a number that goes up with
 * every change, and the same number is kept in an {@link UpCounter}, out of reach of whoever copies
 * the app's files.
 *
 * If the two do not agree, nothing is given out or changed until the owner has said yes
 * ({@link #accept}). A backup the owner puts back on purpose looks the same as an attack, so only the
 * owner can tell them apart. The caller must check that it is the owner who says so.
 *
 * One record, not one for each setting, because a file is replaced whole or not at all. Then a
 * setting cannot be deleted or turned back on its own. It is meant for a few small settings that
 * change now and then, not for messages: each change makes a new key.
 *
 * Limit: a change that was cut short between the record and the counter can leave a second record
 * with the same number, if the one before it is put back first. Then either passes as the latest.
 *
 * Plain Java, so all of it is tested on a computer.
 */
final class GuardedRecords {
    /** Whether what is stored can be trusted. */
    enum State {
        /** Nothing was ever stored. */
        EMPTY,
        /** The latest version is there. */
        GOOD,
        /** An older version than the last one is there. */
        OLDER,
        /** The record is gone, although there was one. */
        MISSING,
        /** The record will not open. */
        DAMAGED,
        /** The counter is behind by more than one change, or gone. The record may well be good. */
        COUNTER_LOST
    }

    private static final int FORMAT = 1;

    private final Records records;
    private final UpCounter counter;
    private final String recordName;

    /** What was read: whether to trust it, its number, and the settings in it. */
    private static final class Found {
        final State state;
        final long number;
        final Map<String, byte[]> settings;

        Found(State state, long number, Map<String, byte[]> settings) {
            this.state = state;
            this.number = number;
            this.settings = settings;
        }

        boolean trusted() {
            return state == State.EMPTY || state == State.GOOD;
        }
    }

    GuardedRecords(Records records, UpCounter counter, String recordName) {
        this.records = records;
        this.counter = counter;
        this.recordName = recordName;
    }

    synchronized State state() throws StoreException {
        return find().state;
    }

    /** The setting, or null if there is none of that name. Throws if what is stored is not trusted. */
    synchronized byte[] get(String name) throws StoreException {
        byte[] value = trusted().settings.get(name);
        return value == null ? null : value.clone();
    }

    synchronized void put(String name, byte[] value) throws StoreException {
        Found found = trusted();
        found.settings.put(name, value.clone());
        save(found.settings, found.number);
    }

    synchronized void remove(String name) throws StoreException {
        Found found = trusted();
        if (found.settings.remove(name) != null) {
            save(found.settings, found.number);
        }
    }

    /**
     * The owner says that what is there now is right, such as after putting a backup back. It becomes
     * the latest version, with a number above both. If the record is gone or will not open there is
     * nothing to accept, so it starts again with none. Does nothing if all was well.
     */
    synchronized void accept() throws StoreException {
        Found found = find();
        if (!found.trusted()) {
            save(found.settings, Math.max(found.number, counter.read()));
        }
    }

    /** The owner does not want what is there now, and starts again with no settings. */
    synchronized void startAgain() throws StoreException {
        save(new TreeMap<>(), Math.max(find().number, counter.read()));
    }

    // ---- Inside ---------------------------------------------------------------------------

    private Found trusted() throws StoreException {
        Found found = find();
        if (!found.trusted()) {
            throw new StoreException("The safety settings are not the latest ones. "
                    + "Open Settings, Storage to look at them");
        }
        return found;
    }

    private Found find() throws StoreException {
        long count = counter.read();
        byte[] saved;
        try {
            saved = records.get(recordName);
            if (saved == null) {
                return new Found(count == 0 ? State.EMPTY : State.MISSING, count, new TreeMap<>());
            }
        } catch (StoreException damaged) {
            return new Found(State.DAMAGED, count, new TreeMap<>());
        }
        Found read = parse(saved, count);
        if (read.state == State.DAMAGED || read.number == count) {
            return read;
        }
        if (read.number < count) {
            return new Found(State.OLDER, read.number, read.settings);
        }
        if (read.number - 1 == count) {
            // The app stopped between saving the record and raising the counter. Nobody but us can
            // write a record that opens, so this is our own last change. Finish it.
            counter.raise(read.number);
            return read;
        }
        return new Found(State.COUNTER_LOST, read.number, read.settings);
    }

    /**
     * The record first, then the counter. Stopping in between leaves a record one ahead, which
     * {@link #find} repairs. The other way round would leave a good record that looks old.
     */
    private void save(Map<String, byte[]> settings, long after) throws StoreException {
        if (after == Long.MAX_VALUE) {
            // Not reachable by changing settings. Refused, because going round would end the guard.
            throw new StoreException("The counter of the safety settings is full");
        }
        long number = after + 1;
        records.put(recordName, format(settings, number));
        counter.raise(number);
    }

    private static byte[] format(Map<String, byte[]> settings, long number) throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeLong(number);
            out.writeInt(settings.size());
            for (Map.Entry<String, byte[]> each : settings.entrySet()) {
                out.writeUTF(each.getKey());
                out.writeInt(each.getValue().length);
                out.write(each.getValue());
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write the safety settings", failed);
        }
        return bytes.toByteArray();
    }

    /** Reads what {@link #format} wrote. Anything else is damaged, never a crash. */
    private static Found parse(byte[] saved, long count) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            if (in.readByte() != FORMAT) {
                throw new IOException("From a newer OwnBridge");
            }
            long number = in.readLong();
            int size = in.readInt();
            if (number < 1 || size < 0) {
                throw new IOException("Numbers that cannot be");
            }
            Map<String, byte[]> settings = new TreeMap<>();
            for (int i = 0; i < size; i++) {
                String name = in.readUTF();
                int length = in.readInt();
                if (length < 0 || length > in.available()) {
                    throw new IOException("A length that cannot be");
                }
                byte[] value = new byte[length];
                in.readFully(value);
                settings.put(name, value);
            }
            return new Found(State.GOOD, number, settings);
        } catch (IOException damaged) {
            return new Found(State.DAMAGED, count, new TreeMap<>());
        }
    }
}
