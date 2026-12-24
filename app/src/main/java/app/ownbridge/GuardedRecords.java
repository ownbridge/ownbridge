// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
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
 * Limit: a change of the owner's that was cut short can be held back by someone who can reach the files,
 * and put in place later, until the next change that is completed. It is never an older setting.
 *
 * Limit: if the counter is gone, a record from the very first change passes, and a missing record looks
 * like none was ever there. Only full control of the phone, or erasing, takes the counter away.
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
        /** The record does not follow from the counter. That is likely lost, and the record may be good. */
        COUNTER_LOST
    }

    private static final int FORMAT = 1;
    // One at a time in the whole app, as two objects over one record would lose each other's changes.
    private static final Object LOCK = new Object();

    private final Records records;
    private final UpCounter counter;
    private final String recordName;

    /** How things stand: whether to trust what is stored, and which version it is. */
    static final class Standing {
        final State state;
        private final UpCounter.Mark mark;
        private final Map<String, byte[]> settings;

        private Standing(State state, UpCounter.Mark mark, Map<String, byte[]> settings) {
            this.state = state;
            this.mark = mark;
            this.settings = settings;
        }

        boolean trusted() {
            return state == State.EMPTY || state == State.GOOD;
        }

        private boolean same(Standing other) {
            return state == other.state && mark.same(other.mark);
        }
    }

    /** What a record says: its own mark, the tag of the version before it, and the settings. */
    private static final class Saved {
        final UpCounter.Mark mark;
        final String tagBefore;
        final Map<String, byte[]> settings;

        Saved(UpCounter.Mark mark, String tagBefore, Map<String, byte[]> settings) {
            this.mark = mark;
            this.tagBefore = tagBefore;
            this.settings = settings;
        }
    }

    GuardedRecords(Records records, UpCounter counter, String recordName) {
        this.records = records;
        this.counter = counter;
        this.recordName = recordName;
    }

    Standing standing() throws StoreException {
        synchronized (LOCK) {
            return find();
        }
    }

    /** The setting, or null if there is none of that name. Throws if what is stored is not trusted. */
    byte[] get(String name) throws StoreException {
        synchronized (LOCK) {
            byte[] value = trusted().settings.get(name);
            return value == null ? null : value.clone();
        }
    }

    /**
     * Saves a setting. If this throws, the change may still be there the next time: the record can be
     * saved while the counter could not be raised. So read the setting again and do not assume.
     */
    void put(String name, byte[] value) throws StoreException {
        synchronized (LOCK) {
            Standing now = trusted();
            now.settings.put(name, value.clone());
            save(now.settings, now.mark.number);
        }
    }

    /** Removes a setting. What {@link #put} says about a failure goes for this too. */
    void remove(String name) throws StoreException {
        synchronized (LOCK) {
            Standing now = trusted();
            if (now.settings.remove(name) != null) {
                save(now.settings, now.mark.number);
            }
        }
    }

    /**
     * The owner says that what was shown is right, such as after putting a backup back. It becomes the
     * latest version, with a number above both. If the record is gone or will not open there is
     * nothing to accept, so it starts again with none.
     *
     * @param shown what the owner was shown. If something else is there by now, nothing happens
     * @return whether it was done
     */
    boolean accept(Standing shown) throws StoreException {
        return settle(shown, true);
    }

    /** The owner does not want what was shown, and starts again with no settings. */
    boolean startAgain(Standing shown) throws StoreException {
        return settle(shown, false);
    }

    // ---- Inside ---------------------------------------------------------------------------

    private boolean settle(Standing shown, boolean use) throws StoreException {
        synchronized (LOCK) {
            Standing now = find();
            if (now.trusted() || !now.same(shown)) {
                return false;
            }
            save(use ? now.settings : new TreeMap<>(),
                    Math.max(now.mark.number, counter.read().number));
            return true;
        }
    }

    private Standing trusted() throws StoreException {
        Standing now = find();
        if (!now.trusted()) {
            throw new StoreException("The safety settings are not the latest ones. "
                    + "Open Settings, Storage to look at them");
        }
        return now;
    }

    private Standing find() throws StoreException {
        UpCounter.Mark count = counter.read();
        byte[] bytes;
        try {
            bytes = records.get(recordName);
        } catch (StoreException damaged) {
            return new Standing(State.DAMAGED, count, new TreeMap<>());
        }
        if (bytes == null) {
            return new Standing(count.number == 0 ? State.EMPTY : State.MISSING, count,
                    new TreeMap<>());
        }
        Saved saved = parse(bytes);
        if (saved == null) {
            return new Standing(State.DAMAGED, count, new TreeMap<>());
        }
        State state;
        if (saved.mark.same(count)) {
            state = State.GOOD;
        } else if (saved.mark.number <= count.number) {
            state = State.OLDER; // The same number with another tag is a change that was cut short.
        } else if (saved.mark.number - 1 == count.number && saved.tagBefore.equals(count.tag)) {
            // The app stopped between saving the record and raising the counter. Nobody but us can
            // write a record that opens, and it follows the last one, so finish what we began.
            counter.raise(saved.mark);
            state = State.GOOD;
        } else {
            state = State.COUNTER_LOST;
        }
        return new Standing(state, saved.mark, saved.settings);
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
        UpCounter.Mark mark = new UpCounter.Mark(after + 1, newTag());
        records.put(recordName, format(new Saved(mark, counter.read().tag, settings)));
        counter.raise(mark);
    }

    private static String newTag() {
        return String.format("%016x", new SecureRandom().nextLong());
    }

    private static byte[] format(Saved saved) throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeLong(saved.mark.number);
            out.writeUTF(saved.mark.tag);
            out.writeUTF(saved.tagBefore);
            out.writeInt(saved.settings.size());
            for (Map.Entry<String, byte[]> each : saved.settings.entrySet()) {
                out.writeUTF(each.getKey());
                out.writeInt(each.getValue().length);
                out.write(each.getValue());
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write the safety settings", failed);
        }
        return bytes.toByteArray();
    }

    /** Reads what {@link #format} wrote. Anything else gives null, never a crash. */
    private static Saved parse(byte[] bytes) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readByte() != FORMAT) {
                throw new IOException("From a newer OwnBridge");
            }
            long number = in.readLong();
            String tag = in.readUTF();
            String tagBefore = in.readUTF();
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
            return new Saved(new UpCounter.Mark(number, tag), tagBefore, settings);
        } catch (IOException damaged) {
            return null;
        }
    }
}
