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
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the owner decided for the Guardian: which apps stay out of its log, in which apps it may hide
 * something, and which chats get another level than usual. It never changes: a change makes a new one, so
 * a change that could not be saved leaves nothing half done. Where it is kept is up to {@link RuleBook}.
 *
 * <p>An app with nothing said about it is logged, and nothing of it may be hidden.
 *
 * <p>Plain Java, so all of it is tested on a computer.
 */
final class GuardianRules {
    static final GuardianRules NONE = new GuardianRules(new TreeMap<>(), new TreeSet<>(), new TreeMap<>());
    static final int MOST_APPS = 2000;
    static final int MOST_CHATS = 500;
    /** A saved record holds a megabyte, and there is a little more in it than the rules. */
    private static final int MOST_BYTES = 900_000;
    private static final int FORMAT = 1;
    /** The list of apps to leave out, as it was kept up to 0.3.96. */
    private static final int OLD_LIST_FORMAT = 1;
    /** The app is left out. Any other number is since when it is logged again. */
    private static final long LEFT_OUT = Long.MAX_VALUE;

    /** A chat for which the owner chose a level. */
    static final class Chat {
        final String app;
        /** See {@link Notice#chatId}. The name proves nothing, because anyone can take any name. */
        final long id;
        /** What it was called when the owner chose. Only to show, and a stranger's words. */
        final String name;
        final boolean group;
        final LogEntry.Level level;

        Chat(String app, long id, String name, boolean group, LogEntry.Level level) {
            this.app = app;
            this.id = id;
            this.name = OneLine.fromFile(name, LogEntry.LONGEST_NAME);
            this.group = group;
            this.level = level;
        }
    }

    private final TreeMap<String, Long> logged;
    private final TreeSet<String> mayHide;
    private final TreeMap<Long, Chat> chats;

    private GuardianRules(TreeMap<String, Long> logged, TreeSet<String> mayHide, TreeMap<Long, Chat> chats) {
        this.logged = logged;
        this.mayHide = mayHide;
        this.chats = chats;
    }

    // ---- What they say --------------------------------------------------------------------

    boolean leavesOut(String app) {
        return loggedSince(app) == LEFT_OUT;
    }

    /** What was sent before this stays out, because the app was left out then. 0 if it never was. */
    long loggedSince(String app) {
        return logged.getOrDefault(app, 0L);
    }

    List<String> leftOutApps() {
        List<String> apps = new ArrayList<>();
        logged.forEach((app, since) -> {
            if (since == LEFT_OUT) {
                apps.add(app);
            }
        });
        return apps;
    }

    boolean mayHide(String app) {
        return mayHide.contains(app) && !leavesOut(app);
    }

    List<String> appsThatMayHide() {
        return new ArrayList<>(mayHide);
    }

    List<Chat> chats() {
        return new ArrayList<>(chats.values());
    }

    /** What the owner chose for this chat, or null. */
    Chat chat(long id) {
        return id == 0 ? null : chats.get(id);
    }

    /**
     * The level of a chat message that would usually get {@code usual}. A chat with one person never gets
     * the digest, also not if it was a group when the owner chose: a direct message that is hidden has no
     * good place to wait yet.
     */
    LogEntry.Level levelOf(String app, long chatId, boolean group, LogEntry.Level usual) {
        Chat chosen = chat(chatId);
        if (chosen == null || !chosen.app.equals(app)
                || chosen.level == LogEntry.Level.DIGEST && !group) {
            return usual;
        }
        return chosen.level;
    }

    /** The levels an owner can choose for a chat. */
    static List<LogEntry.Level> levelsFor(boolean group) {
        List<LogEntry.Level> levels = new ArrayList<>();
        levels.add(LogEntry.Level.RING);
        levels.add(LogEntry.Level.BUZZ);
        levels.add(LogEntry.Level.SHOW);
        if (group) {
            levels.add(LogEntry.Level.DIGEST);
        }
        return levels;
    }

    // ---- Changing them --------------------------------------------------------------------

    /**
     * Leaves an app out of the log, or takes it in again. Only what is in the log can be hidden, so
     * leaving it out also takes back that it may hide. Its chats go too, as nothing of it is to be kept.
     */
    GuardianRules withLeftOut(String app, boolean out, long now) throws StoreException {
        GuardianRules next = copy();
        next.logged.put(app, out ? LEFT_OUT : now);
        if (out) {
            next.mayHide.remove(app);
            next.chats.values().removeIf(chat -> chat.app.equals(app));
        }
        return next.checked();
    }

    GuardianRules withMayHide(String app, boolean may) throws StoreException {
        if (may && leavesOut(app)) {
            throw new StoreException("An app that is not logged cannot be hidden either");
        }
        GuardianRules next = copy();
        if (may) {
            next.mayHide.add(app);
        } else {
            next.mayHide.remove(app);
        }
        return next.checked();
    }

    GuardianRules withChat(Chat chat) throws StoreException {
        if (chat.id == 0 || leavesOut(chat.app) || !levelsFor(chat.group).contains(chat.level)) {
            throw new StoreException("This chat cannot have that level");
        }
        GuardianRules next = copy();
        next.chats.put(chat.id, chat);
        return next.checked();
    }

    /** The chat gets its usual level again. */
    GuardianRules withoutChat(long id) {
        GuardianRules next = copy();
        next.chats.remove(id);
        return next;
    }

    private GuardianRules copy() {
        return new GuardianRules(new TreeMap<>(logged), new TreeSet<>(mayHide), new TreeMap<>(chats));
    }

    private GuardianRules checked() throws StoreException {
        if (logged.size() > MOST_APPS || mayHide.size() > MOST_APPS || chats.size() > MOST_CHATS
                || bytes().length > MOST_BYTES) {
            throw new StoreException("There are too many rules. Take one away first");
        }
        return this;
    }

    // ---- How they are saved ---------------------------------------------------------------

    /** The same rules always give the same bytes. */
    byte[] bytes() throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeInt(logged.size());
            for (Map.Entry<String, Long> each : logged.entrySet()) {
                out.writeUTF(each.getKey());
                out.writeLong(each.getValue());
            }
            out.writeInt(mayHide.size());
            for (String app : mayHide) {
                out.writeUTF(app);
            }
            out.writeInt(chats.size());
            for (Chat each : chats.values()) {
                out.writeUTF(each.app);
                out.writeLong(each.id);
                out.writeUTF(each.name);
                out.writeBoolean(each.group);
                out.writeByte(each.level.ordinal());
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write the Guardian's rules", failed);
        }
        return bytes.toByteArray();
    }

    /** Reads what {@link #bytes} wrote, and refuses what makes no sense. */
    static GuardianRules read(byte[] saved) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            checkFormat(in, FORMAT);
            TreeMap<String, Long> logged = readLogged(in);
            TreeSet<String> mayHide = new TreeSet<>();
            for (int i = many(in, MOST_APPS); i > 0; i--) {
                mayHide.add(in.readUTF());
            }
            TreeMap<Long, Chat> chats = new TreeMap<>();
            for (int i = many(in, MOST_CHATS); i > 0; i--) {
                Chat chat = new Chat(in.readUTF(), in.readLong(), in.readUTF(), in.readBoolean(),
                        LogEntry.oneOf(LogEntry.Level.values(), in.readUnsignedByte()));
                if (chat.id == 0 || !levelsFor(chat.group).contains(chat.level)) {
                    throw new IOException("A chat with a level it cannot have");
                }
                chats.put(chat.id, chat);
            }
            checkEnd(in);
            return new GuardianRules(logged, mayHide, chats);
        }
    }

    /** Reads the list of apps to leave out that was kept on its own, up to 0.3.96. */
    static GuardianRules fromOldList(byte[] saved) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            checkFormat(in, OLD_LIST_FORMAT);
            TreeMap<String, Long> logged = readLogged(in);
            checkEnd(in);
            return new GuardianRules(logged, new TreeSet<>(), new TreeMap<>());
        }
    }

    private static TreeMap<String, Long> readLogged(DataInputStream in) throws IOException {
        TreeMap<String, Long> logged = new TreeMap<>();
        for (int i = many(in, MOST_APPS); i > 0; i--) {
            logged.put(in.readUTF(), in.readLong());
        }
        return logged;
    }

    private static int many(DataInputStream in, int most) throws IOException {
        int many = in.readInt();
        if (many < 0 || many > most) {
            throw new IOException("A number of rules that cannot be");
        }
        return many;
    }

    private static void checkFormat(DataInputStream in, int format) throws IOException {
        if (in.readUnsignedByte() != format) {
            throw new IOException("Damaged, or from a newer OwnBridge");
        }
    }

    private static void checkEnd(DataInputStream in) throws IOException {
        if (in.read() != -1) {
            throw new IOException("There is more in it than there should be");
        }
    }
}
