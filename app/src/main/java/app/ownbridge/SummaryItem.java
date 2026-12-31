// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * One message or other notification in the Summary, with its words in full. Those come from strangers, unless
 * {@link #own} says that the owner wrote them, so they are only ever shown as plain text between quotes. Plain Java.
 *
 * <p>The log keeps a first line and what the Guardian would have done. This keeps what the owner needs to read it
 * here instead of on the screen. Both are made of the same notification, in {@link NoticeRules}.
 */
final class SummaryItem {
    static final int LONGEST_TEXT = 2000;
    /** One that is longer is not kept at all. A part of it could be the id of another chat. */
    static final int LONGEST_CHAT_NAME = 200;
    /** What a line takes besides its words. */
    private static final int BYTES_WITHOUT_WORDS = 114;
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
    /** There was more in it than these words: it was longer than what is kept, or there was a picture. */
    final boolean cut;
    /** It was already there when the Guardian woke. */
    final boolean late;
    /** The owner opened it or swiped it away, or its app took it back. */
    final boolean seen;
    /**
     * When the owner put it away with Done, by the phone's clock, or 0. It is never seen as well: what was put away
     * must be new again after Undo, whatever became of its notification meanwhile.
     */
    final long done;
    /**
     * When it comes back, by the phone's clock, or 0. The owner asked to be reminded of it, and until then it is in
     * "Later". It is new, seen, done or later, and never two of these.
     */
    final long remindAt;
    /**
     * When the last reminder of it was due, by the phone's clock, or 0 if there was none. It stays with the message
     * once that is seen, done or put off again, so that Undo brings it back among the reminders.
     */
    final long backFor;
    /** When it really came back, which can be later. */
    final long backAt;
    /** When it was put here, by the phone's clock. */
    final long at;
    /** When it was sent, as its app says. */
    final long sent;
    /** By these two the same message is known when its app posts it again. See {@link LogEntry}. */
    final long mark;
    final long markWithoutTime;
    /** What stands on one line of the Summary: a chat, or else one place among the notifications. */
    final long thread;
    /**
     * Android's own id for that chat, to open it with, or empty. It can hold a phone number, so it is never shown, and
     * it goes to nobody but Android. It is only kept if {@link #thread} is made of it.
     */
    final String chatName;
    /** A number made of Android's name for the notification it was in, to know what went away with it. */
    final long place;
    /** What its app calls this kind of notification, as a number and by name. See {@link Notice#kindId}. */
    final long kindId;
    final String kindName;
    /** The order in which they came. The {@link SummaryBook} gives it. */
    final long number;

    private SummaryItem(String app, String who, String sender, String text, Kind kind, LogEntry.Withheld withheld,
            boolean own, boolean cut, boolean late, boolean seen, long done, long remindAt, long backFor, long backAt,
            long at, long sent, long mark, long markWithoutTime, long thread, String chatName, long place, long kindId, String kindName,
            long number) {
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
        this.done = seen ? 0 : done;
        this.remindAt = seen || done != 0 ? 0 : remindAt;
        this.backFor = backFor;
        this.backAt = backFor == 0 ? 0 : backAt;
        this.at = at;
        this.sent = sent;
        this.mark = mark;
        this.markWithoutTime = markWithoutTime;
        this.thread = thread;
        // As it is, without any cleaning, or it would be another chat.
        this.chatName = isNameOf(thread, app, chatName) ? chatName : "";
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
                entry.group ? Kind.GROUP : Kind.PERSON, entry.withheld, entry.own, message.cut || message.more, entry.late,
                entry.own, 0, 0, 0, 0, entry.at, entry.sent, mark, withoutTime,
                entry.chatId != 0 ? entry.chatId : place, chatNameOf(notice, entry), place, notice.kindId,
                notice.kindName, 0);
    }

    /** A notification that is not a list of messages. */
    static SummaryItem ofWhole(Notice notice, LogEntry entry) {
        long place = placeOf(notice.app, notice.key);
        String text = entry.withheld == LogEntry.Withheld.NOTHING ? notice.fullest() : "";
        Kind kind = notice.category.equals("msg") ? notice.group ? Kind.GROUP : Kind.PERSON
                : notice.category.equals("promo") ? Kind.PROMO
                : notice.category.equals("email") ? Kind.EMAIL : Kind.APP;
        return new SummaryItem(entry.app, entry.who, "", text, kind, entry.withheld, false, notice.fullIsCut || notice.more || notice.toClear && notice.smallText,
                entry.late, false, 0, 0, 0, 0, entry.at, entry.sent,
                LogEntry.markOf("whole", "" + entry.mark, "" + place, text), 0,
                entry.chatId != 0 ? entry.chatId : place, chatNameOf(notice, entry), place, notice.kindId,
                notice.kindName, 0);
    }

    /** Not while nobody can tell what the owner decided, because this may be an app that was left out. */
    private static String chatNameOf(Notice notice, LogEntry entry) {
        return entry.withheld == LogEntry.Withheld.CHOICES_UNREADABLE ? "" : notice.chatName;
    }

    private static boolean isNameOf(long thread, String app, String chatName) {
        return !chatName.isEmpty() && chatName.length() <= LONGEST_CHAT_NAME
                && Notice.chatIdOf(app, chatName) == thread;
    }

    /** Only a number, because the name of a notification can hold a phone number. */
    static long placeOf(String app, String key) {
        return LogEntry.markOf(app, "place", key);
    }

    // ---- The same, but for one thing ------------------------------------------------------

    /** It is new: the owner has neither seen it nor put it away, now or until later. */
    boolean waits() {
        return !seen && done == 0 && remindAt == 0;
    }

    /** The owner put it away until a time of their choice. */
    boolean isLater() {
        return remindAt != 0;
    }

    /** A reminder of it came, and the owner has not dealt with it yet. */
    boolean isBack() {
        return waits() && backFor != 0;
    }

    /** The owner still wants to see it, now or later. So it is not among the first to go when there is too much. */
    boolean isWanted() {
        return waits() || isLater();
    }

    SummaryItem asSeen() {
        return with(true, 0, 0, backFor, backAt, at, chatName, place, number);
    }

    SummaryItem asDone(long time) {
        return with(false, Math.max(1, time), 0, backFor, backAt, at, chatName, place, number);
    }

    /** @param time when it comes back */
    SummaryItem asLater(long time) {
        return with(false, 0, Math.max(1, time), backFor, backAt, at, chatName, place, number);
    }

    SummaryItem asNew() {
        return with(false, 0, 0, backFor, backAt, at, chatName, place, number);
    }

    /** The reminder of it came. It is new again. */
    SummaryItem asBack(long now) {
        return with(false, 0, 0, remindAt, Math.max(1, now), at, chatName, place, number);
    }

    /** It takes the place of one that says less. If that was a reminder, so is this. */
    SummaryItem insteadOf(SummaryItem other) {
        return with(seen, done, remindAt, other.backFor, other.backAt, at, chatName, place, number);
    }

    /** What the owner did with another copy of it, done with this one too. */
    SummaryItem inTheStateOf(SummaryItem other) {
        return with(other.seen, other.done, other.remindAt, other.backFor, other.backAt, at, chatName, place, number);
    }

    SummaryItem keptAt(long time) {
        return with(seen, done, remindAt, backFor, backAt, time, chatName, place, number);
    }

    SummaryItem inPlace(long other) {
        return with(seen, done, remindAt, backFor, backAt, at, chatName, other, number);
    }

    SummaryItem inChat(String name) {
        return with(seen, done, remindAt, backFor, backAt, at, name, place, number);
    }

    SummaryItem numbered(long next) {
        return with(seen, done, remindAt, backFor, backAt, at, chatName, place, next);
    }

    /**
     * It went from the screen, and nobody saw it there. So whatever happens to the notification that has its name next
     * says nothing about this one. As its place it gets the opposite number, which no notification finds by itself.
     */
    SummaryItem offTheScreen() {
        return inPlace(offTheScreen(place));
    }

    private static long offTheScreen(long place) {
        return ~place;
    }

    boolean isFrom(long other) {
        return place == other || place == offTheScreen(other);
    }

    /** The same words, but sent anew. Only for one without a time to trust, or its mark would tell that by itself. */
    SummaryItem sentAnew() {
        return new SummaryItem(app, who, sender, text, kind, withheld, own, cut, late, seen, done,
                remindAt, backFor, backAt, at, sent, LogEntry.markOf("anew", "" + mark, "" + sent), markWithoutTime, thread, chatName, place, kindId,
                kindName, number);
    }

    /** A number for exactly these words in this place, whenever they came. */
    long markOfWords() {
        return LogEntry.markOf("words", "" + Math.max(place, offTheScreen(place)), who, text, "" + withheld);
    }

    private SummaryItem with(boolean isSeen, long doneAt, long later, long dueAt, long cameAt, long time,
            String name, long inPlace, long next) {
        return new SummaryItem(app, who, sender, text, kind, withheld, own, cut, late, isSeen, doneAt, later,
                dueAt, cameAt, time, sent, mark, markWithoutTime, thread, name, inPlace, kindId, kindName, next);
    }

    /** The same, and to the last letter. */
    boolean saysExactlyTheSameAs(SummaryItem other) {
        return saysTheSameAs(other) && text.equals(other.text) && cut == other.cut;
    }

    /**
     * Whether nothing is lost if this one takes the place of that one: the same first line, and all of its other lines
     * too. If there was more in that one than words, this one must say so as well.
     */
    boolean holdsAllOf(SummaryItem other) {
        List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n")));
        for (String each : other.text.split("\n")) {
            if (!lines.remove(each)) {
                return false;
            }
        }
        return saysTheSameAs(other) && (cut || !other.cut);
    }

    /** Whether it says the same as another one in the same place, as far as a first line goes. */
    boolean saysTheSameAs(SummaryItem other) {
        return thread == other.thread && isFrom(other.place) && withheld == other.withheld && own == other.own
                && who.equals(other.who)
                && NoticeRules.firstLine(text).equals(NoticeRules.firstLine(other.text));
    }

    // ---- How it is saved ------------------------------------------------------------------

    /** About how many bytes it takes when saved, and never fewer. */
    int size() {
        return BYTES_WITHOUT_WORDS + 3 * (app.length() + who.length() + sender.length() + text.length()
                + kindName.length() + chatName.length());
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
        out.writeLong(done);
        out.writeUTF(chatName);
        out.writeLong(remindAt);
        out.writeLong(backFor);
        out.writeLong(backAt);
    }

    /**
     * Cuts and cleans what it reads as if it were new, and refuses what makes no sense.
     *
     * @param withKind false for one from 0.3.169, which did not know what kind of notification it was
     * @param withDone false for one from before there was a Done and an id to open the chat with
     * @param withLater false for one from before there were reminders
     * @param withBack false for one from before it was kept that a reminder came
     */
    static SummaryItem read(DataInputStream in, boolean withKind, boolean withDone, boolean withLater,
            boolean withBack) throws IOException {
        String app = in.readUTF();
        String who = in.readUTF();
        String sender = in.readUTF();
        String text = in.readUTF();
        Kind kind = LogEntry.oneOf(Kind.values(), in.readUnsignedByte());
        LogEntry.Withheld withheld = LogEntry.oneOf(LogEntry.Withheld.values(), in.readUnsignedByte());
        boolean own = in.readBoolean();
        boolean cut = in.readBoolean();
        boolean late = in.readBoolean();
        boolean seen = in.readBoolean();
        long at = in.readLong();
        long sent = in.readLong();
        long mark = in.readLong();
        long markWithoutTime = in.readLong();
        long thread = in.readLong();
        long place = in.readLong();
        long kindId = withKind ? in.readLong() : 0;
        String kindName = withKind ? in.readUTF() : "";
        long number = in.readLong();
        long done = withDone ? in.readLong() : 0;
        String chatName = withDone ? in.readUTF() : "";
        long remindAt = withLater ? in.readLong() : 0;
        long backFor = withBack ? in.readLong() : 0;
        long backAt = withBack ? in.readLong() : 0;
        SummaryItem item = new SummaryItem(app, who, sender, text, kind, withheld, own, cut, late, seen, done,
                remindAt, backFor, backAt, at, sent, mark, markWithoutTime, thread, chatName, place, kindId, kindName,
                number);
        if (item.number < 1 || item.number == Long.MAX_VALUE) {
            throw new IOException("A line of the Summary makes no sense");
        }
        return item;
    }
}
