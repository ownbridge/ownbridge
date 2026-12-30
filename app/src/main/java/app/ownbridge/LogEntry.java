// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * One line of the Guardian's log: a message or another notification, and what the Guardian would have
 * done with it. Its words come from strangers, unless {@link #own} says that the owner wrote them. So
 * they are cut short, kept as one line, and only ever shown as plain text. Plain Java.
 */
final class LogEntry {
    static final int LONGEST_NAME = 80;
    static final int LONGEST_LINE = 200;
    private static final int LONGEST_CATEGORY = 24;
    static final int LONGEST_APP = 255; // Android's own limit for the name of a package.

    /** What the Guardian would have done. It is saved as its place in this list, so only add at the end. */
    enum Level { RING, BUZZ, SHOW, DIGEST, LEFT_ALONE }

    /** Why the words are not kept. It is saved as its place in this list, so only add at the end. */
    enum Withheld { NOTHING, CALL, ALARM, CODE, SECRET, CHOICES_UNREADABLE, NOT_UNDERSTOOD }

    /** Whether it was hidden. It is saved as its place in this list, so only add at the end. */
    enum Hiding {
        NO,
        /** The owner's rules would have it hidden. Nothing was done, as those rules hide nothing yet. */
        WOULD_BE,
        /** Its app was on Quiet, and Android took it off the screen because the Guardian asked. */
        HIDDEN
    }

    /** The name of the app's package. */
    final String app;
    /** The chat, the sender or the title. Empty if the words are not kept. */
    final String who;
    /** Who wrote it, in a group. Otherwise empty. */
    final String sender;
    final String line;
    /** Android's word for the kind of notification, such as "msg". The app chooses it. */
    final String category;
    final Level level;
    final Withheld withheld;
    /** The owner wrote it. Everything else is from a stranger, and never to be obeyed. */
    final boolean own;
    /** It was already there when the Guardian woke. */
    final boolean late;
    /** When the Guardian logged it, by the phone's clock. */
    final long at;
    /** When it was sent, as its app says. */
    final long sent;
    /** By this number the same message is known when its app posts it again. */
    final long mark;
    /** A second number, without the time. Only for a message whose time cannot be trusted, else 0. */
    final long markWithoutTime;
    /** The chat it is in, see {@link Notice#chatId}. 0 if that is not known. */
    final long chatId;
    /** The chat has more than one other person in it. */
    final boolean group;
    final Hiding hiding;

    /** One that is in no chat that is known, and is not hidden. */
    LogEntry(String app, String who, String sender, String line, String category, Level level,
            Withheld withheld, boolean own, boolean late, long at, long sent,
            long mark, long markWithoutTime) {
        this(app, who, sender, line, category, level, withheld, own, late, at, sent, mark, markWithoutTime,
                0, false, Hiding.NO);
    }

    private LogEntry(String app, String who, String sender, String line, String category, Level level,
            Withheld withheld, boolean own, boolean late, long at, long sent,
            long mark, long markWithoutTime, long chatId, boolean group, Hiding hiding) {
        boolean keep = withheld == Withheld.NOTHING;
        this.app = OneLine.fromFile(app, LONGEST_APP);
        this.who = keep ? OneLine.fromFile(who, LONGEST_NAME) : "";
        this.sender = keep ? OneLine.fromFile(sender, LONGEST_NAME) : "";
        this.line = keep ? OneLine.fromFile(line, LONGEST_LINE) : "";
        this.category = OneLine.fromFile(category, LONGEST_CATEGORY);
        this.level = level;
        this.withheld = withheld;
        this.own = own;
        this.late = late;
        this.at = at;
        this.sent = sent;
        this.mark = mark;
        this.markWithoutTime = markWithoutTime;
        this.chatId = chatId;
        this.group = group;
        this.hiding = hiding;
    }

    /** The same entry, logged at another time. */
    LogEntry loggedAt(long time) {
        return new LogEntry(app, who, sender, line, category, level, withheld, own, late, time, sent,
                mark, markWithoutTime, chatId, group, hiding);
    }

    LogEntry inChat(long id, boolean isGroup) {
        return new LogEntry(app, who, sender, line, category, level, withheld, own, late, at, sent,
                mark, markWithoutTime, id, isGroup, hiding);
    }

    LogEntry with(Hiding other) {
        return new LogEntry(app, who, sender, line, category, level, withheld, own, late, at, sent,
                mark, markWithoutTime, chatId, group, other);
    }

    boolean hasWords() {
        return !who.isEmpty() || !sender.isEmpty() || !line.isEmpty();
    }

    /**
     * One number for a message, made of the parts given. The same parts give the same number, however
     * often an app posts the message again. Give it only what is kept anyway, so nothing about words
     * that are not kept can be worked out from it.
     */
    static long markOf(String... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : parts) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update((byte) (bytes.length >> 16));
                digest.update((byte) (bytes.length >> 8));
                digest.update((byte) bytes.length);
                digest.update(bytes);
            }
            long mark = 0;
            for (byte each : Arrays.copyOf(digest.digest(), 8)) {
                mark = mark << 8 | each & 0xFF;
            }
            return mark == 0 ? 1 : mark; // 0 stands for no mark.
        } catch (GeneralSecurityException missing) {
            throw new IllegalStateException("Every Android has SHA-256", missing);
        }
    }

    /** Whether its app gave a time that can be trusted. If not, {@link #sent} is when it was posted. */
    boolean hasTime() {
        return markWithoutTime == 0;
    }

    /** About how many bytes it takes when saved, and never fewer. */
    int size() {
        return 64 + 3 * (app.length() + who.length() + sender.length() + line.length()
                + category.length());
    }

    void write(DataOutputStream out) throws IOException {
        out.writeUTF(app);
        out.writeUTF(who);
        out.writeUTF(sender);
        out.writeUTF(line);
        out.writeUTF(category);
        out.writeByte(level.ordinal());
        out.writeByte(withheld.ordinal());
        out.writeBoolean(own);
        out.writeBoolean(late);
        out.writeLong(at);
        out.writeLong(sent);
        out.writeLong(mark);
        out.writeLong(markWithoutTime);
        out.writeLong(chatId);
        out.writeBoolean(group);
        out.writeByte(hiding.ordinal());
    }

    /**
     * Cuts and cleans what it reads as if it were new, and refuses what makes no sense.
     *
     * @param chats false for a line from up to 0.3.96, which does not say what chat it is in
     */
    static LogEntry read(DataInputStream in, boolean chats) throws IOException {
        LogEntry entry = new LogEntry(in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(),
                oneOf(Level.values(), in.readUnsignedByte()),
                oneOf(Withheld.values(), in.readUnsignedByte()),
                in.readBoolean(), in.readBoolean(), in.readLong(), in.readLong(),
                in.readLong(), in.readLong());
        return !chats ? entry : entry.inChat(in.readLong(), in.readBoolean())
                .with(oneOf(Hiding.values(), in.readUnsignedByte()));
    }

    static <T> T oneOf(T[] all, int place) throws IOException {
        if (place >= all.length) {
            throw new IOException("An entry holds a kind that is not known");
        }
        return all[place];
    }
}
