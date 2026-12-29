// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * What the Summary shows, in the working store, in records of its own beside those of the {@link ShadowLog}. It holds
 * strangers' words in full, so it is limited: a week, a number for each chat, a size for each app and one for the
 * whole. What is over is counted, not kept.
 *
 * <p>All of it is in memory too, as there is so little of it, and nothing here waits for the store until
 * {@link #save}. Many lines go in one record, called a page, and only the pages that changed are written again. A line
 * can be on any page. The pages have a fixed set of names, so all of them can be erased without reading them, also one
 * that is damaged.
 *
 * <p>Plain Java, so all of it is tested on a computer. For one thread, the log's own.
 */
final class SummaryBook {
    static final int MOST_IN_A_CHAT = 200;
    static final int MOST_BYTES = 4 << 20;
    /** So that one app that posts without end cannot push out the others. */
    static final int MOST_BYTES_OF_ONE_APP = 1 << 20;
    /** Together they hold more than {@link #MOST_BYTES}, so there is always a page with room. */
    static final int PAGES = 80;
    static final int BYTES_A_PAGE = 64 * 1024;
    private static final String PAGE = "summary.page.";
    private static final String OVER = "summary.over";
    /** Since the lines say what kind of notification they were. An older page is read, and written as this. */
    private static final int FORMAT = 2;
    private static final int FORMAT_WITHOUT_KINDS = 1;
    private static final int FORMAT_OF_OVER = 1;
    private static final int MOST_LINES_A_PAGE = BYTES_A_PAGE / 80 + 1;
    private static final int MOST_KNOWN = 20_000;
    /** A login code has no words here, so only the time tells that another one took its place. */
    private static final long ANOTHER_AFTER_MS = 60_000;
    private static final int MOST_CODES = 1_000;

    /** What goes first when there is too much: what was seen, and then what came first. */
    private static final Comparator<SummaryItem> FIRST_TO_GO =
            Comparator.comparing((SummaryItem each) -> !each.seen).thenComparingLong(each -> each.number);

    private static final class Page {
        final int place;
        final Map<Long, SummaryItem> items = new LinkedHashMap<>();
        int bytes;

        Page(int place) {
            this.place = place;
        }
    }

    private final Records records;
    private final TreeMap<Integer, Page> pages = new TreeMap<>();
    /** Places with a page that will not open. */
    private final TreeSet<Integer> damaged = new TreeSet<>();
    /** The pages that are not saved as they are now. */
    private final TreeSet<Integer> unsaved = new TreeSet<>();
    /** On which page each line is, by its mark. */
    private final Map<Long, Page> where = new HashMap<>();
    /** The page that new lines go on, until it is full. */
    private Page filling;
    private int bytes;
    private long nextNumber = 1;
    private int over;
    /** Of those, how many nobody has seen, and that left no other sign here. */
    private int overUnseen;
    private long unseenAt;
    private long overAt;
    private boolean overUnsaved;
    private int changes;
    /** The messages that were here, or were kept out, by their mark. The one not seen for longest goes first. */
    private final Map<Long, Boolean> known = new LinkedHashMap<Long, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
            return size() > MOST_KNOWN;
        }
    };

    /** When the last login code came in each place. */
    private final Map<Long, Long> codes = new LinkedHashMap<Long, Long>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Long> eldest) {
            return size() > MOST_CODES;
        }
    };

    /** Reads what is there. What will not open is counted, and does not stop the rest. */
    SummaryBook(Records records) {
        this.records = records;
        for (int place = 0; place < PAGES; place++) {
            try {
                byte[] saved = records.get(PAGE + place);
                if (saved != null) {
                    open(place, saved);
                }
            } catch (StoreException | IOException broken) {
                damaged.add(place);
            }
        }
        readOver();
    }

    private void open(int place, byte[] saved) throws IOException {
        List<SummaryItem> found = readPage(saved); // All of it or nothing.
        Page page = new Page(place);
        pages.put(place, page);
        for (SummaryItem each : found) {
            Page other = where.get(each.mark);
            if (other == null) {
                put(page, each);
                remember(each);
                nextNumber = Math.max(nextNumber, each.number + 1);
                continue;
            }
            // It came again while its page would not open. This copy goes, or it would be left when it is erased.
            unsaved.add(place);
            if (each.seen && !other.items.get(each.mark).seen) {
                replace(other, other.items.get(each.mark).asSeen());
            }
        }
    }

    /** Nothing was ever kept here, as far as can be told. */
    boolean isEmpty() {
        return where.isEmpty() && damaged.isEmpty();
    }

    /** Goes up with every change, so that others know when to look again. */
    int changes() {
        return changes;
    }

    // ---- What was here before -------------------------------------------------------------

    /** The marks of all that was here, for the book that takes the place of this one. */
    List<Long> marks() {
        return new ArrayList<>(known.keySet());
    }

    void rememberMarks(List<Long> marks) {
        marks.forEach(mark -> known.put(mark, true));
    }

    private void remember(SummaryItem item) {
        known.put(item.mark, true);
        if (item.markWithoutTime != 0) {
            known.put(item.markWithoutTime, true);
        }
    }

    private boolean knows(SummaryItem item) {
        return knowsMark(item.mark) || item.markWithoutTime != 0 && knowsMark(item.markWithoutTime);
    }

    private boolean knowsMark(long mark) {
        return where.containsKey(mark) || known.get(mark) != null; // Asking keeps it from being forgotten.
    }

    // ---- Adding ---------------------------------------------------------------------------

    /**
     * Takes in what one notification holds.
     *
     * @param may whether the owner lets it in. What may not is not taken in later either
     */
    void take(NoticeRules.Kept kept, Predicate<SummaryItem> may) {
        for (SummaryItem each : kept.items) {
            if (kept.whole) {
                takeWhole(each, kept.again, may);
            } else {
                takeMessage(each, kept.appeared && kept.items.size() == 1, may);
            }
        }
    }

    /** @param alone it is the only message in a notification that was not showing a moment ago */
    private void takeMessage(SummaryItem item, boolean alone, Predicate<SummaryItem> may) {
        if (!knows(item)) {
            remember(item);
            if (may.test(item)) {
                add(item);
            }
        } else if (alone && item.markWithoutTime != 0 && !item.own && isSentAgain(item)) {
            // Its app gives no time, so only that it was away tells that somebody sent the same words again.
            SummaryItem anew = item.sentAnew();
            if (!knowsMark(anew.mark)) {
                remember(anew);
                if (may.test(anew)) {
                    add(anew);
                }
            }
        } else {
            stillThere(item);
        }
    }

    private void takeWhole(SummaryItem item, boolean again, Predicate<SummaryItem> may) {
        if (knows(item)) {
            stillThere(item);
            return;
        }
        SummaryItem same = waitingWithTheSameWords(item);
        if (again && !isAnotherCode(item)
                && (same != null ? same.text.equals(item.text) : knowsMark(item.markOfWords()))) {
            return; // An app can post the same every second, and that must cost nothing.
        }
        remember(item);
        if (item.withheld == LogEntry.Withheld.CODE) {
            codes.put(item.place, item.sent);
        }
        known.put(item.markOfWords(), true);
        if (!may.test(item)) {
            return;
        }
        if (same != null) {
            remove(same); // The newest has the same first line, and may have more under it.
        }
        add(item);
    }

    private boolean isAnotherCode(SummaryItem item) {
        Long last = item.withheld == LogEntry.Withheld.CODE ? codes.get(item.place) : null;
        return last != null && item.sent - last >= ANOTHER_AFTER_MS;
    }

    /**
     * For words without a time to tell them apart: not if they are here and not seen yet. What was found on waking can
     * be the old one, unless it was posted later than any that was seen.
     */
    private boolean isSentAgain(SummaryItem item) {
        List<SummaryItem> before = those(each -> each.markWithoutTime == item.markWithoutTime);
        boolean later = !before.isEmpty();
        for (SummaryItem each : before) {
            if (!each.seen) {
                return false;
            }
            later &= item.sent > each.sent;
        }
        return later || !item.late;
    }

    /** Its app posted it again, perhaps as another notification. When that one goes away, it was seen. */
    private void stillThere(SummaryItem item) {
        Page page = where.get(item.mark);
        SummaryItem kept = page == null ? null : page.items.get(item.mark);
        if (kept != null && !kept.seen && kept.place != item.place) {
            replace(page, kept.inPlace(item.place));
        }
    }

    private SummaryItem waitingWithTheSameWords(SummaryItem item) {
        return any(each -> !each.seen && each.saysTheSameAs(item));
    }

    private void add(SummaryItem item) {
        SummaryItem next = item.numbered(nextNumber++);
        if (filling == null || filling.bytes + next.size() > BYTES_A_PAGE) {
            filling = pageWithRoom();
        }
        put(filling, next);
        unsaved.add(filling.place);
        changes++;
        makeRoom(next);
    }

    /** The one with the most room. Only if all are full a damaged one is given up. */
    private Page pageWithRoom() {
        Page best = null;
        for (int place = 0; place < PAGES; place++) {
            if (!damaged.contains(place)) {
                Page page = pages.computeIfAbsent(place, Page::new);
                best = best == null || page.bytes < best.bytes ? page : best;
            }
        }
        if (best == null || best.bytes >= BYTES_A_PAGE && !damaged.isEmpty()) {
            int place = damaged.pollFirst();
            best = new Page(place);
            pages.put(place, best);
        }
        return best;
    }

    private void makeRoom(SummaryItem newest) {
        List<SummaryItem> chat = those(each -> each.thread == newest.thread);
        for (int i = 0; i < chat.size() - MOST_IN_A_CHAT; i++) {
            remove(chat.get(i));
            countOver(1, 0, newest.at); // Its chat is still here, so nobody can miss that.
        }
        if (bytes > MOST_BYTES_OF_ONE_APP) {
            shrink(those(each -> each.app.equals(newest.app)), MOST_BYTES_OF_ONE_APP, newest.at);
        }
        if (bytes > MOST_BYTES) {
            shrink(all(), MOST_BYTES, newest.at);
        }
    }

    /** If these take too much, the first to go do, and a little more, so that it need not be done each time. */
    private void shrink(List<SummaryItem> from, int most, long now) {
        long size = 0;
        for (SummaryItem each : from) {
            size += each.size();
        }
        if (size <= most) {
            return;
        }
        from.sort(FIRST_TO_GO);
        for (SummaryItem each : from) {
            if (size <= most - most / 16) {
                return;
            }
            size -= each.size();
            remove(each);
            countOver(1, each.seen ? 0 : 1, now);
        }
    }

    /** So many were not even looked at, because too much came at once. */
    void countOver(int many, long now) {
        countOver(many, many, now);
    }

    private void countOver(int many, int unseen, long now) {
        if (many > 0) {
            over = (int) Math.min(Integer.MAX_VALUE, (long) over + many);
            if (unseen > 0) {
                overUnseen = (int) Math.min(Integer.MAX_VALUE, (long) overUnseen + unseen);
                unseenAt = now;
            }
            changes++;
            overAt = now;
            overUnsaved = true;
        }
    }

    // ---- Seen -----------------------------------------------------------------------------

    /** The notification in this place was opened, swiped away or taken back, and so all that waited in it is seen. */
    void seen(long place) {
        for (SummaryItem each : those(each -> !each.seen && each.place == place)) {
            replace(where.get(each.mark), each.asSeen());
        }
    }

    // ---- Removing -------------------------------------------------------------------------

    /**
     * Removes what is older than a week. What is from the future, from when the clock was wrong, counts from today,
     * or it would stay for years. Also removes what should have been gone already, because an older version or a phone
     * that was too full did only half of it.
     *
     * @param rules what the owner decided, or null if that is not known
     * @param erasedAt when the log or the Summary was last erased, or 0
     */
    void tidy(long now, GuardianRules rules, long erasedAt) {
        if (now < ShadowLog.CLOCK_IS_RIGHT) {
            return;
        }
        for (SummaryItem each : all()) {
            if (each.at < now - NoticeRules.KEEP_MS || each.at < erasedAt
                    || rules != null && rules.leavesOut(each.app)) {
                remove(each);
            } else if (each.at > now + NoticeRules.DAY_MS) {
                replace(where.get(each.mark), each.keptAt(now));
            }
        }
        if (overUnseen > 0 && isOver(unseenAt, now)) {
            overUnseen = 0;
            changes++;
            overUnsaved = true;
        }
        if (over > 0 && isOver(overAt, now)) {
            over = 0;
            overUnsaved = true;
        }
    }

    private static boolean isOver(long at, long now) {
        return at < now - NoticeRules.KEEP_MS || at > now + NoticeRules.DAY_MS;
    }

    /** Throws if a part would not open, because nobody can tell whether the app is in that. */
    void eraseApp(String app) throws StoreException {
        those(each -> each.app.equals(app)).forEach(this::remove);
        save();
        if (!damaged.isEmpty()) {
            throw new StoreException("Parts of the Summary will not open and may still hold this app. "
                    + "Erase the Summary to be sure");
        }
    }

    /** Erases every line. What was here is remembered by its mark, so it does not come back from the screen. */
    void erase() throws StoreException {
        for (int place = 0; place < PAGES; place++) {
            records.remove(PAGE + place);
        }
        records.remove(OVER);
        pages.clear();
        damaged.clear();
        unsaved.clear();
        where.clear();
        filling = null;
        bytes = 0;
        over = 0;
        overUnseen = 0;
        overUnsaved = false;
        changes++;
    }

    // ---- Reading --------------------------------------------------------------------------

    /**
     * All of it as the page shows it.
     *
     * @param lists the owner's lists, or null if they are not known. Then only the plain rules count
     */
    SummaryLines lines(long now, GuardianRules rules, OwnerLists lists) {
        return new SummaryLines(newestFirst(now, rules), lists == null ? OwnerLists.NONE : lists);
    }

    /** Every message. Nothing older than a week, also if it could not be removed yet. */
    List<SummaryItem> newestFirst(long now, GuardianRules rules) {
        List<SummaryItem> found = those(each -> each.at >= now - NoticeRules.KEEP_MS
                && (rules == null || !rules.leavesOut(each.app)));
        found.sort(SummaryItem.NEWEST_FIRST);
        return found;
    }

    int over() {
        return over;
    }

    /** Something may have come in that is not here, and nobody knows what. */
    boolean mayMissSome() {
        return overUnseen > 0 || !damaged.isEmpty();
    }

    int damagedPages() {
        return damaged.size();
    }

    /** One that passes, or null. */
    private SummaryItem any(Predicate<SummaryItem> wanted) {
        for (Page page : pages.values()) {
            for (SummaryItem each : page.items.values()) {
                if (wanted.test(each)) {
                    return each;
                }
            }
        }
        return null;
    }

    /** Those that pass, in the order they came. */
    private List<SummaryItem> those(Predicate<SummaryItem> wanted) {
        List<SummaryItem> found = new ArrayList<>();
        for (Page page : pages.values()) {
            for (SummaryItem each : page.items.values()) {
                if (wanted.test(each)) {
                    found.add(each);
                }
            }
        }
        found.sort(Comparator.comparingLong(each -> each.number));
        return found;
    }

    private List<SummaryItem> all() {
        return those(each -> true);
    }

    // ---- Lines on their page --------------------------------------------------------------

    private void put(Page page, SummaryItem item) {
        page.items.put(item.mark, item);
        page.bytes += item.size();
        bytes += item.size();
        where.put(item.mark, page);
    }

    private void remove(SummaryItem item) {
        Page page = where.remove(item.mark);
        page.items.remove(item.mark);
        page.bytes -= item.size();
        bytes -= item.size();
        unsaved.add(page.place);
        changes++;
    }

    /** The same line with something else about it. Its size stays the same. */
    private void replace(Page page, SummaryItem item) {
        page.items.put(item.mark, item);
        unsaved.add(page.place);
        changes++;
    }

    // ---- How it is saved ------------------------------------------------------------------

    boolean hasUnsaved() {
        return overUnsaved || !unsaved.isEmpty();
    }

    /**
     * Writes the pages that changed. What could not be written is tried again the next time. Empty pages go first,
     * because on a full phone that makes the room.
     */
    void save() throws StoreException {
        for (int place : new ArrayList<>(unsaved)) {
            if (pages.get(place).items.isEmpty()) {
                records.remove(PAGE + place);
                unsaved.remove(place);
            }
        }
        while (!unsaved.isEmpty()) {
            int place = unsaved.first();
            records.put(PAGE + place, pageBytes(pages.get(place)));
            unsaved.remove(place);
        }
        if (overUnsaved) {
            if (over == 0) {
                records.remove(OVER);
            } else {
                records.put(OVER, overBytes());
            }
            overUnsaved = false;
        }
    }

    private static byte[] pageBytes(Page page) throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeInt(page.items.size());
            for (SummaryItem each : page.items.values()) {
                each.write(out);
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write a page of the Summary", failed);
        }
        return bytes.toByteArray();
    }

    private static List<SummaryItem> readPage(byte[] saved) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            int format = in.readUnsignedByte();
            if (format != FORMAT && format != FORMAT_WITHOUT_KINDS) {
                throw new IOException("Damaged, or from a newer OwnBridge");
            }
            int many = in.readInt();
            if (many < 0 || many > MOST_LINES_A_PAGE) {
                throw new IOException("A page of the Summary makes no sense");
            }
            List<SummaryItem> found = new ArrayList<>();
            for (int i = 0; i < many; i++) {
                found.add(SummaryItem.read(in, format != FORMAT_WITHOUT_KINDS));
            }
            checkEnd(in);
            return found;
        }
    }

    private byte[] overBytes() throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT_OF_OVER);
            out.writeInt(over);
            out.writeInt(overUnseen);
            out.writeLong(overAt);
            out.writeLong(unseenAt);
        } catch (IOException failed) {
            throw new StoreException("Cannot write the count of the Summary", failed);
        }
        return bytes.toByteArray();
    }

    /** Only a number to tell. If it will not open it starts from nothing, and no line is lost with it. */
    private void readOver() {
        try {
            byte[] saved = records.get(OVER);
            if (saved == null) {
                return;
            }
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
                if (in.readUnsignedByte() != FORMAT_OF_OVER) {
                    throw new IOException("Damaged, or from a newer OwnBridge");
                }
                int many = in.readInt();
                int unseen = in.readInt();
                long when = in.readLong();
                long unseenWhen = in.readLong();
                checkEnd(in);
                over = Math.max(0, many);
                overUnseen = Math.max(0, unseen);
                overAt = when;
                unseenAt = unseenWhen;
            }
        } catch (StoreException | IOException broken) {
            over = 0;
        }
    }

    private static void checkEnd(DataInputStream in) throws IOException {
        if (in.read() != -1) {
            throw new IOException("There is more in it than there should be");
        }
    }
}
