// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Which apps are on Quiet, and until when. It never changes: a change makes a new one. Where it is kept is up to
 * {@link QuietBook}.
 *
 * <p>Quiet must end, whatever happens to the clock or the phone. If in doubt it is over, because a sound too many is
 * better than a message that nobody hears of. Plain Java, so all of it is tested on a computer.
 */
final class QuietTimes {
    static final QuietTimes NONE = new QuietTimes(new TreeMap<>());
    static final int MOST_HOURS = 8;
    static final long HOUR_MS = 60 * 60 * 1000L;
    /** The network puts the clock right by a little now and then. */
    static final long CLOCK_MOVES_MS = 5 * 60 * 1000L;
    private static final int FORMAT = 1;
    private static final int MOST_APPS = 2000;

    /** One app's time. */
    private static final class Spell {
        final Moment since;
        final long until;

        Spell(Moment since, long until) {
            this.since = since;
            this.until = until;
        }

        boolean isOver(Moment now) {
            return now.wall >= until
                    || now.wall < since.wall - CLOCK_MOVES_MS
                    || now.started() < since.started() - CLOCK_MOVES_MS // The clock was put back meanwhile.
                    || now.up >= since.up + (until - since.wall) // On for that long, whatever the clock says.
                    || now.up < since.up && now.up >= until - since.wall; // The same since a restart.
        }
    }

    private final TreeMap<String, Spell> spells;

    private QuietTimes(TreeMap<String, Spell> spells) {
        this.spells = spells;
    }

    boolean isEmpty() {
        return spells.isEmpty();
    }

    Set<String> apps() {
        return spells.keySet();
    }

    boolean has(String app) {
        return spells.containsKey(app);
    }

    /** By the time of day, or 0 if it is not on Quiet. */
    long until(String app) {
        Spell spell = spells.get(app);
        return spell == null ? 0 : spell.until;
    }

    /** The app that ends first, or null. */
    String first() {
        String first = null;
        for (String app : spells.keySet()) {
            first = first == null || until(app) < until(first) ? app : first;
        }
        return first;
    }

    /** When the last of them ends, or 0. */
    long lastEnd() {
        return spells.values().stream().mapToLong(each -> each.until).max().orElse(0);
    }

    // ---- Changes --------------------------------------------------------------------------

    /** Until when it would be, if the owner chose so many hours now. They come on top of what is left. */
    long untilWith(String app, int hours, Moment now) {
        long from = has(app) ? Math.max(now.wall, until(app)) : now.wall;
        return Math.min(from + hours * HOUR_MS, now.wall + MOST_HOURS * HOUR_MS);
    }

    QuietTimes with(String app, int hours, Moment now) {
        TreeMap<String, Spell> next = new TreeMap<>(spells);
        next.put(app, new Spell(now, untilWith(app, hours, now)));
        return new QuietTimes(next);
    }

    QuietTimes without(String app) {
        TreeMap<String, Spell> next = new TreeMap<>(spells);
        next.remove(app);
        return new QuietTimes(next);
    }

    /** Those that are not over. The same one if that is all of them. */
    QuietTimes still(Moment now) {
        TreeMap<String, Spell> next = new TreeMap<>(spells);
        next.values().removeIf(each -> each.isOver(now));
        return next.size() == spells.size() ? this : new QuietTimes(next);
    }

    // ---- How it is saved ------------------------------------------------------------------

    byte[] bytes() throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeInt(spells.size());
            for (Map.Entry<String, Spell> each : spells.entrySet()) {
                out.writeUTF(each.getKey());
                out.writeLong(each.getValue().since.wall);
                out.writeLong(each.getValue().since.up);
                out.writeLong(each.getValue().until);
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write which apps are on Quiet", failed);
        }
        return bytes.toByteArray();
    }

    static QuietTimes read(byte[] saved) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            if (in.readUnsignedByte() != FORMAT) {
                throw new IOException("Damaged, or from a newer OwnBridge");
            }
            int many = in.readInt();
            if (many < 0 || many > MOST_APPS) {
                throw new IOException("So many apps make no sense");
            }
            TreeMap<String, Spell> found = new TreeMap<>();
            for (int i = 0; i < many; i++) {
                String app = in.readUTF();
                Moment since = new Moment(in.readLong(), in.readLong());
                long until = in.readLong();
                if (since.wall < 0 || since.up < 0 || until < since.wall
                        || until - since.wall > MOST_HOURS * HOUR_MS) {
                    throw new IOException("This time makes no sense");
                }
                found.put(app, new Spell(since, until));
            }
            if (in.read() != -1) {
                throw new IOException("There is more in it than there should be");
            }
            return new QuietTimes(found);
        }
    }
}
