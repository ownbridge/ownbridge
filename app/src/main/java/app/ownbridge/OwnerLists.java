// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * The owner's two lists: what is important, the white list, and what is not, the black list. On them stand whole
 * apps, single kinds of notification of an app, and chats. A chat can only be on the white list. Nothing is on both,
 * because putting it on the one takes it off the other. It never changes: a change makes a new one. Where it is kept
 * is up to {@link RuleBook}.
 *
 * <p>The order in {@link #say} decides what the owner gets to see first. If it changes, the help page must too (see
 * {@link HelpActivity.Subject#LISTS}).
 *
 * <p>Plain Java, so all of it is tested on a computer.
 */
final class OwnerLists {
    static final OwnerLists NONE = new OwnerLists(new TreeMap<>(), false, false);
    static final int MOST = 300;
    /** They are in one record with the {@link GuardianRules}, and that holds a megabyte. */
    private static final int MOST_BYTES = 100_000;
    private static final int FORMAT = 1;

    /** What can stand on a list. It is saved as its place here, so only add at the end. */
    enum What { APP, KIND, CHAT }

    enum Verdict { WHITE, BLACK, NEITHER }

    /** One thing on a list, or one that could be. */
    static final class Entry {
        final What what;
        final String app;
        /**
         * See {@link Notice#kindId} and {@link Notice#chatId}, or 0 for an app. The name proves nothing, because
         * anyone can take any name.
         */
        final long id;
        /** What it was called when the owner chose. Only to show, and a stranger's words. Empty for an app. */
        final String name;
        final boolean group;

        private Entry(What what, String app, long id, String name, boolean group) {
            this.what = what;
            this.app = OneLine.fromFile(app, LogEntry.LONGEST_APP);
            this.id = id;
            this.name = OneLine.fromFile(name, LogEntry.LONGEST_NAME);
            this.group = group;
        }

        static Entry app(String app) {
            return new Entry(What.APP, app, 0, "", false);
        }

        static Entry kind(String app, long id, String name) {
            return new Entry(What.KIND, app, id, name, false);
        }

        static Entry chat(String app, long id, String name, boolean group) {
            return new Entry(What.CHAT, app, id, name, group);
        }

        /** The same thing always has the same key, whatever it is called now. */
        String key() {
            return OwnerLists.key(what, app, id);
        }

        boolean mayBeBlack() {
            return what != What.CHAT;
        }

        private boolean makesSense() {
            return !app.isEmpty() && (what == What.APP) == (id == 0);
        }
    }

    private static final class Listed {
        final Entry entry;
        final boolean white;

        Listed(Entry entry, boolean white) {
            this.entry = entry;
            this.white = white;
        }

        boolean makesSense() {
            return entry.makesSense() && (white || entry.mayBeBlack());
        }
    }

    private final TreeMap<String, Listed> listed;
    /** The owner put something on a list once. Empty lists are then empty on purpose. */
    private final boolean chosen;
    /** The owner said what to do with the choices from before there were lists. */
    private final boolean offerAnswered;

    private OwnerLists(TreeMap<String, Listed> listed, boolean chosen, boolean offerAnswered) {
        this.listed = listed;
        this.chosen = chosen;
        this.offerAnswered = offerAnswered;
    }

    private static String key(What what, String app, long id) {
        return what.ordinal() + " " + app + " " + id;
    }

    // ---- What they say --------------------------------------------------------------------

    /**
     * What the lists say about one message. A chat on the white list goes before everything, then what the owner
     * said about this kind of notification, and then about the app.
     *
     * @param chat the id of its chat, or any other number if it is in none
     * @param kind the id of its kind, or 0
     */
    Verdict say(String app, long kind, long chat) {
        if (listed.isEmpty()) {
            return Verdict.NEITHER; // This is asked for every message, each time one comes in.
        }
        Verdict verdict = of(key(What.CHAT, app, chat));
        if (verdict == Verdict.NEITHER) {
            verdict = of(key(What.KIND, app, kind));
        }
        return verdict == Verdict.NEITHER ? of(key(What.APP, app, 0)) : verdict;
    }

    /** On which list exactly this stands, whatever is said about its app. */
    Verdict of(Entry entry) {
        return of(entry.key());
    }

    private Verdict of(String key) {
        Listed found = listed.get(key);
        return found == null ? Verdict.NEITHER : found.white ? Verdict.WHITE : Verdict.BLACK;
    }

    /** A chat of this app is on the white list. */
    boolean hasChatOf(String app) {
        for (Listed each : listed.values()) {
            if (each.entry.what == What.CHAT && each.entry.app.equals(app)) {
                return true;
            }
        }
        return false;
    }

    List<Entry> white() {
        return those(true);
    }

    List<Entry> black() {
        return those(false);
    }

    private List<Entry> those(boolean white) {
        List<Entry> found = new ArrayList<>();
        for (Listed each : listed.values()) {
            if (each.white == white) {
                found.add(each.entry);
            }
        }
        return found;
    }

    boolean chosen() {
        return chosen;
    }

    boolean offerAnswered() {
        return offerAnswered;
    }

    // ---- Changing them --------------------------------------------------------------------

    OwnerLists with(Entry entry, boolean white) throws StoreException {
        Listed next = new Listed(entry, white);
        if (!next.makesSense()) {
            throw new StoreException("This cannot be on that list");
        }
        TreeMap<String, Listed> all = new TreeMap<>(listed);
        all.put(entry.key(), next);
        return new OwnerLists(all, true, offerAnswered).checked();
    }

    /** It is on neither list any more. */
    OwnerLists without(Entry entry) {
        TreeMap<String, Listed> all = new TreeMap<>(listed);
        all.remove(entry.key());
        return new OwnerLists(all, chosen, offerAnswered);
    }

    /**
     * Nothing of this app is on a list any more, because the owner left it out. The same lists if nothing was. If
     * nothing is left, the owner did not empty them on purpose.
     */
    OwnerLists withoutApp(String app) {
        String cut = Entry.app(app).app;
        TreeMap<String, Listed> all = new TreeMap<>(listed);
        if (!all.values().removeIf(each -> each.entry.app.equals(cut))) {
            return this;
        }
        return new OwnerLists(all, chosen && !all.isEmpty(), offerAnswered);
    }

    OwnerLists withOfferAnswered() {
        return new OwnerLists(listed, chosen, true);
    }

    private OwnerLists checked() throws StoreException {
        if (listed.size() > MOST || bytes().length > MOST_BYTES) {
            throw new StoreException("There is too much on the lists. Take something off first");
        }
        return this;
    }

    // ---- How they are saved ---------------------------------------------------------------

    /** The same lists always give the same bytes. */
    byte[] bytes() throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeBoolean(chosen);
            out.writeBoolean(offerAnswered);
            out.writeInt(listed.size());
            for (Listed each : listed.values()) {
                out.writeByte(each.entry.what.ordinal());
                out.writeUTF(each.entry.app);
                out.writeLong(each.entry.id);
                out.writeUTF(each.entry.name);
                out.writeBoolean(each.entry.group);
                out.writeBoolean(each.white);
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write the lists", failed);
        }
        return bytes.toByteArray();
    }

    /** Reads what {@link #bytes} wrote, and refuses what makes no sense. */
    static OwnerLists read(byte[] saved) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            if (in.readUnsignedByte() != FORMAT) {
                throw new IOException("Damaged, or from a newer OwnBridge");
            }
            boolean chosen = in.readBoolean();
            boolean offerAnswered = in.readBoolean();
            int many = in.readInt();
            if (many < 0 || many > MOST) {
                throw new IOException("A number of things on a list that cannot be");
            }
            TreeMap<String, Listed> listed = new TreeMap<>();
            for (int i = 0; i < many; i++) {
                Listed each = new Listed(new Entry(LogEntry.oneOf(What.values(), in.readUnsignedByte()),
                        in.readUTF(), in.readLong(), in.readUTF(), in.readBoolean()), in.readBoolean());
                if (!each.makesSense() || listed.put(each.entry.key(), each) != null) {
                    throw new IOException("Something that cannot be on that list, or is there twice");
                }
            }
            if (in.read() != -1) {
                throw new IOException("There is more in it than there should be");
            }
            return new OwnerLists(listed, chosen, offerAnswered);
        }
    }
}
