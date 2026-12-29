// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Comparator;

/**
 * One message or other notification in the Summary, with its words in full. Those come from strangers, unless
 * {@link #own} says that the owner wrote them, so they are only ever shown as plain text between quotes. Plain Java.
 *
 * <p>The log keeps a first line and what the Guardian would have done. This keeps what the owner needs to read it
 * here instead of on the screen. Both are made of the same notification, in {@link NoticeRules}.
 */
final class SummaryItem {
    static final int LONGEST_TEXT = 2000;
    static final Comparator<SummaryItem> NEWEST_FIRST = Comparator.comparingLong((SummaryItem each) -> each.sent)
            .thenComparingLong(each -> each.number).reversed();

    /**
     * Where it came from, as far as plain rules can tell. It is saved as its place in this list, so only add at the
     * end.
     */
    enum Kind { PERSON, GROUP, APP, PROMO, EMAIL }

    final String app;
    /** The chat, the sender or the title. Empty if the words are not kept. */
    final String who;
    /** Who wrote it, in a group. Otherwise empty. */
    final String sender;
    final String text;
    final Kind kind;
    final LogEntry.Withheld withheld;
    final boolean own;
    /** It was longer than what is kept. */
    final boolean cut;
    /** It was already there when the Guardian woke. */
    final boolean late;
    /** The owner opened it or swiped it away, or its app took it back. */
    final boolean seen;
    /** When it was put here, by the phone's clock. */
    final long at;
    /** When it was sent, as its app says. */
    final long sent;
    /** By these two the same message is known when its app posts it again. See {@link LogEntry}. */
    final long mark;
    final long markWithoutTime;
    /** What stands on one line of the Summary: a chat, or else one place among the notifications. */
    final long thread;
    /** A number made of Android's name for the notification it was in, to know what went away with it. */
    final long place;
    /** What its app calls this kind of notification, as a number and by name. See {@link Notice#kindId}. */
    final long kindId;
    final String kindName;
    /** The order in which they came. The {@link SummaryBook} gives it. */
    final long number;

    private SummaryItem(String app, String who, String sender, String text, Kind kind, LogEntry.Withheld withheld,
            boolean own, boolean cut, boolean late, boolean seen, long at, long sent, long mark,
            long markWithoutTime, long thread, long place, long kindId, String kindName, long number) {
        boolean keep = withheld == LogEntry.Withheld.NOTHING;
        ManyLines clean = new ManyLines(keep ? text : "", LONGEST_TEXT);
        this.app = OneLine.fromFile(app, LogEntry.LONGEST_APP);
        this.who = keep ? OneLine.fromFile(who, LogEntry.LONGEST_NAME) : "";
        this.sender = keep ? OneLine.fromFile(sender, LogEntry.LONGEST_NAME) : "";
        this.text = clean.words;
        this.kind = kind;
        this.withheld = withheld;
        this.own = own;
        this.cut = keep && (cut || clean.cut);
        this.late = late;
        this.seen = seen;
        this.at = at;
        this.sent = sent;
        this.mark = mark;
        this.markWithoutTime = markWithoutTime;
        this.thread = thread;
        this.place = place;
        this.kindId = kindId;
        // Not if no words of it may be kept at all. That it was a login code says nothing about its kind.
        this.kindName = keep || withheld == LogEntry.Withheld.CODE
                ? OneLine.fromFile(kindName, LogEntry.LONGEST_NAME) : "";
        this.number = number;
    }

    /**
     * One message of a chat.
     *
     * @param entry the same message as the log has it, which says whether its words may be kept
     */
    static SummaryItem ofMessage(Notice notice, Notice.Message message, LogEntry entry) {
        long place = placeOf(notice.app, notice.key);
        // The log's own mark, unless there is more than its line. Then two that only begin alike are two.
        boolean more = entry.withheld == LogEntry.Withheld.NOTHING
                && !message.text.equals(NoticeRules.firstLine(message.text));
        long mark = more ? LogEntry.markOf("full", "" + entry.mark, message.text) : entry.mark;
        long withoutTime = entry.hasTime() ? 0
                : more ? LogEntry.markOf("full", "" + entry.markWithoutTime, message.text) : entry.markWithoutTime;
        return new SummaryItem(entry.app, entry.who, entry.sender, message.text,
                entry.group ? Kind.GROUP : Kind.PERSON, entry.withheld, entry.own, message.cut, entry.late,
                entry.own, entry.at, entry.sent, mark, withoutTime,
                entry.chatId != 0 ? entry.chatId : place, place, notice.kindId, notice.kindName, 0);
    }

    /** A notification that is not a list of messages. */
    static SummaryItem ofWhole(Notice notice, LogEntry entry) {
        long place = placeOf(notice.app, notice.key);
        String text = entry.withheld == LogEntry.Withheld.NOTHING ? notice.fullest() : "";
        Kind kind = notice.category.equals("msg") ? notice.group ? Kind.GROUP : Kind.PERSON
                : notice.category.equals("promo") ? Kind.PROMO
                : notice.category.equals("email") ? Kind.EMAIL : Kind.APP;
        return new SummaryItem(entry.app, entry.who, "", text, kind, entry.withheld, false, notice.fullIsCut,
                entry.late, false, entry.at, entry.sent,
                LogEntry.markOf("whole", "" + entry.mark, "" + place, text), 0,
                entry.chatId != 0 ? entry.chatId : place, place, notice.kindId, notice.kindName, 0);
    }

    /** Only a number, because the name of a notification can hold a phone number. */
    static long placeOf(String app, String key) {
        return LogEntry.markOf(app, "place", key);
    }

    // ---- The same, but for one thing ------------------------------------------------------

    SummaryItem asSeen() {
        return with(true, at, place, number);
    }

    SummaryItem keptAt(long time) {
        return with(seen, time, place, number);
    }

    SummaryItem inPlace(long other) {
        return with(seen, at, other, number);
    }

    SummaryItem numbered(long next) {
        return with(seen, at, place, next);
    }

    /** The same words, but sent anew. Only for one without a time to trust, or its mark would tell that by itself. */
    SummaryItem sentAnew() {
        return new SummaryItem(app, who, sender, text, kind, withheld, own, cut, late, seen, at, sent,
                LogEntry.markOf("anew", "" + mark, "" + sent), markWithoutTime, thread, place, kindId, kindName,
                number);
    }

    /** A number for exactly these words in this place, whenever they came. */
    long markOfWords() {
        return LogEntry.markOf("words", "" + place, who, text, "" + withheld);
    }

    private SummaryItem with(boolean isSeen, long time, long inPlace, long next) {
        return new SummaryItem(app, who, sender, text, kind, withheld, own, cut, late, isSeen, time, sent, mark,
                markWithoutTime, thread, inPlace, kindId, kindName, next);
    }

    /** Whether it says the same as another one that is still waiting in the same place, as far as a first line goes. */
    boolean saysTheSameAs(SummaryItem other) {
        return thread == other.thread && place == other.place && withheld == other.withheld && own == other.own
                && who.equals(other.who)
                && NoticeRules.firstLine(text).equals(NoticeRules.firstLine(other.text));
    }

    // ---- How it is saved ------------------------------------------------------------------

    /** About how many bytes it takes when saved, and never fewer. */
    int size() {
        return 80 + 3 * (app.length() + who.length() + sender.length() + text.length() + kindName.length());
    }

    void write(DataOutputStream out) throws IOException {
        out.writeUTF(app);
        out.writeUTF(who);
        out.writeUTF(sender);
        out.writeUTF(text);
        out.writeByte(kind.ordinal());
        out.writeByte(withheld.ordinal());
        out.writeBoolean(own);
        out.writeBoolean(cut);
        out.writeBoolean(late);
        out.writeBoolean(seen);
        out.writeLong(at);
        out.writeLong(sent);
        out.writeLong(mark);
        out.writeLong(markWithoutTime);
        out.writeLong(thread);
        out.writeLong(place);
        out.writeLong(kindId);
        out.writeUTF(kindName);
        out.writeLong(number);
    }

    /**
     * Cuts and cleans what it reads as if it were new, and refuses what makes no sense.
     *
     * @param withKind false for one from 0.3.169, which did not know what kind of notification it was
     */
    static SummaryItem read(DataInputStream in, boolean withKind) throws IOException {
        SummaryItem item = new SummaryItem(in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(),
                LogEntry.oneOf(Kind.values(), in.readUnsignedByte()),
                LogEntry.oneOf(LogEntry.Withheld.values(), in.readUnsignedByte()),
                in.readBoolean(), in.readBoolean(), in.readBoolean(), in.readBoolean(),
                in.readLong(), in.readLong(), in.readLong(), in.readLong(), in.readLong(), in.readLong(),
                withKind ? in.readLong() : 0, withKind ? in.readUTF() : "", in.readLong());
        if (item.number < 1 || item.number == Long.MAX_VALUE) {
            throw new IOException("A line of the Summary makes no sense");
        }
        return item;
    }
}
