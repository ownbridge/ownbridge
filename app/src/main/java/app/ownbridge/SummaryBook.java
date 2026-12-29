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
    private static final int FORMAT = 1;
    private static final int MOST_LINES_A_PAGE = BYTES_A_PAGE / 80 + 1;
    private static final int MOST_KNOWN = 20_000;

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
            if (!where.containsKey(each.mark)) {
                put(page, each);
                remember(each);
                nextNumber = Math.max(nextNumber, each.number + 1);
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
        return where.containsKey(item.mark) || known.get(item.mark) != null // Asking keeps it from being forgotten.
                || item.markWithoutTime != 0 && known.get(item.markWithoutTime) != null;
    }

    // ---- Adding ---------------------------------------------------------------------------

    /**
     * Takes in what one notification holds.
     *
     * @param whole they are not messages of a chat, but the notification itself
     * @param again it says what it said before, and never went away meanwhile
     * @param may whether the owner lets it in. What may not is not taken in later either
     */
    void take(List<SummaryItem> items, boolean whole, boolean again, Predicate<SummaryItem> may) {
        for (SummaryItem each : items) {
            if (knows(each)) {
                stillThere(each);
                continue;
            }
            SummaryItem same = whole ? waitingWithTheSameWords(each) : null;
            if (whole && again && (same == null || same.text.equals(each.text))) {
                continue; // An app can post the same every second, and that must cost nothing.
            }
            remember(each);
            if (!may.test(each)) {
                continue;
            }
            if (same != null) {
                remove(same); // The newest has the same first line, and may have more under it.
            }
            add(each);
        }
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
        for (SummaryItem each : all()) {
            if (!each.seen && each.saysTheSameAs(item)) {
                return each;
            }
        }
        return null;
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
            drop(chat.get(i));
        }
        if (bytes > MOST_BYTES_OF_ONE_APP) {
            shrink(those(each -> each.app.equals(newest.app)), MOST_BYTES_OF_ONE_APP);
        }
        if (bytes > MOST_BYTES) {
            shrink(all(), MOST_BYTES);
        }
    }

    /** If these take too much, the first to go do, and a little more, so that it need not be done each time. */
    private void shrink(List<SummaryItem> from, int most) {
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
            drop(each);
        }
    }

    private void drop(SummaryItem item) {
        remove(item);
        countOver(1, item.at);
    }

    /** So many were not kept, because there was too much. */
    void countOver(int many, long now) {
        if (many > 0) {
            over = (int) Math.min(Integer.MAX_VALUE, (long) over + many);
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
     * or it would stay for years.
     */
    void tidy(long now) {
        if (now < ShadowLog.CLOCK_IS_RIGHT) {
            return;
        }
        for (SummaryItem each : all()) {
            if (each.at < now - NoticeRules.KEEP_MS) {
                remove(each);
            } else if (each.at > now + NoticeRules.DAY_MS) {
                replace(where.get(each.mark), each.keptAt(now));
            }
        }
        if (over > 0 && (overAt < now - NoticeRules.KEEP_MS || overAt > now + NoticeRules.DAY_MS)) {
            over = 0;
            overUnsaved = true;
        }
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
        overUnsaved = false;
        changes++;
    }

    // ---- Reading --------------------------------------------------------------------------

    /** All of it as the page shows it. Nothing older than a week, also if it could not be removed yet. */
    SummaryLines lines(long now, GuardianRules rules) {
        return new SummaryLines(those(each -> each.at >= now - NoticeRules.KEEP_MS
                && (rules == null || !rules.leavesOut(each.app))));
    }

    int over() {
        return over;
    }

    int damagedPages() {
        return damaged.size();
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

    /** Writes the pages that changed. What could not be written is tried again the next time. */
    void save() throws StoreException {
        while (!unsaved.isEmpty()) {
            Page page = pages.get(unsaved.first());
            if (page.items.isEmpty()) {
                records.remove(PAGE + page.place);
            } else {
                records.put(PAGE + page.place, pageBytes(page));
            }
            unsaved.remove(page.place);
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
            checkFormat(in);
            int many = in.readInt();
            if (many < 0 || many > MOST_LINES_A_PAGE) {
                throw new IOException("A page of the Summary makes no sense");
            }
            List<SummaryItem> found = new ArrayList<>();
            for (int i = 0; i < many; i++) {
                found.add(SummaryItem.read(in));
            }
            checkEnd(in);
            return found;
        }
    }

    private byte[] overBytes() throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeInt(over);
            out.writeLong(overAt);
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
                checkFormat(in);
                int many = in.readInt();
                long when = in.readLong();
                checkEnd(in);
                over = Math.max(0, many);
                overAt = when;
            }
        } catch (StoreException | IOException broken) {
            over = 0;
        }
    }

    private static void checkFormat(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) {
            throw new IOException("Damaged, or from a newer OwnBridge");
        }
    }

    private static void checkEnd(DataInputStream in) throws IOException {
        if (in.read() != -1) {
            throw new IOException("There is more in it than there should be");
        }
    }
}
