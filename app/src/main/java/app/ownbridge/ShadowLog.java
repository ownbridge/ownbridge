// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The Guardian's log of what it would have done, kept in the working store. It holds strangers' words,
 * so it is small and short: a week, a number of lines for each app each day, and a size for the whole.
 * What is over is counted, not kept.
 *
 * <p>The store is slow with thousands of records, so many lines go in one record, called a page. The
 * pages have a fixed set of names. So all of them can be found and removed without reading them, also
 * one that is damaged. Only the newest page is written again when a line is added.
 *
 * <p>The apps the owner wants left out are in a record of their own, written before the first page. If
 * it is gone or damaged while there are pages, nobody knows what the owner chose, so no words are kept
 * until the owner has started the list anew.
 *
 * <p>Plain Java, so all of it is tested on a computer. For one thread.
 */
final class ShadowLog {
    static final int MOST_A_DAY = 500;
    static final int PAGES = 64;
    static final int LINES_A_PAGE = 200;
    static final int BYTES_A_PAGE = 48 * 1024;
    static final String CHOICES = "log.choices";
    private static final String PAGE = "log.page.";
    private static final int FORMAT = 1;
    private static final int MOST_CHOICES = 2000;
    private static final int MOST_KNOWN = 20_000;
    /** The app is left out. Any other number is since when it is logged again. */
    private static final long LEFT_OUT = Long.MAX_VALUE;
    /** A clock that says it is before this is wrong, and must not decide what is old: 1 December 2026. */
    private static final long CLOCK_IS_RIGHT = 1_796_083_200_000L;

    /** What is known of a page without reading it again. */
    private static final class Page {
        final int place;
        /** Pages are numbered in the order they were begun. */
        final long number;
        int lines;
        int over;
        long oldest = Long.MAX_VALUE;
        long newest = Long.MIN_VALUE;

        Page(int place, long number) {
            this.place = place;
            this.number = number;
        }

        void count(List<LogEntry> entries) {
            lines = entries.size();
            oldest = Long.MAX_VALUE;
            newest = Long.MIN_VALUE;
            for (LogEntry each : entries) {
                oldest = Math.min(oldest, each.at);
                newest = Math.max(newest, each.at);
            }
        }
    }

    private final Records records;
    /** The pages that are saved or begun, oldest first. */
    private final TreeMap<Long, Page> pages = new TreeMap<>();
    /** Places with a page that will not open. */
    private final TreeSet<Integer> damaged = new TreeSet<>();
    /** The newest page, which is in memory too. Null if there is none yet. */
    private Page newest;
    private List<LogEntry> lines = new ArrayList<>();
    private int bytes;
    private boolean unsaved;
    /** The messages that were seen before, by their mark. The one not seen for longest goes first. */
    private final Map<Long, Boolean> known = new LinkedHashMap<Long, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
            return size() > MOST_KNOWN;
        }
    };
    /** How many lines each app has on each day. */
    private final Map<String, Integer> today = new HashMap<>();
    /** Since when an app may be logged, or {@link #LEFT_OUT}. Null if it cannot be read. */
    private TreeMap<String, Long> choices;
    /** Whether the choices are saved, also when there are none. */
    private boolean choicesSaved;

    ShadowLog(Records records) {
        this(records, false);
    }

    /**
     * Reads what is there. What will not open is counted, and does not stop the rest.
     *
     * @param choicesWereLost the store before this one could not be opened. If there is no list of apps
     *     to leave out here, there may well have been one there
     */
    ShadowLog(Records records, boolean choicesWereLost) {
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
        try {
            byte[] saved = records.get(CHOICES);
            if (saved != null) {
                choices = readChoices(saved);
                choicesSaved = true;
            } else if (!choicesWereLost && pages.isEmpty() && damaged.isEmpty()) {
                choices = new TreeMap<>();
            } else {
                // Leaves a mark that will not read as a list. Otherwise it would look as if there
                // never was one, once the pages are gone too.
                records.put(CHOICES, new byte[0]);
            }
        } catch (StoreException | IOException broken) {
            choices = null;
        }
    }

    private void open(int place, byte[] saved) throws IOException {
        List<LogEntry> found = new ArrayList<>();
        Page page = readPage(place, saved, found);
        if (pages.containsKey(page.number)) {
            throw new IOException("Two pages have the same number");
        }
        pages.put(page.number, page);
        for (LogEntry each : found) {
            remember(each);
            today.merge(dayOf(each), 1, Integer::sum);
        }
        if (newest == null || page.number > newest.number) {
            newest = page;
            use(found);
        }
    }

    // ---- What the owner chose -------------------------------------------------------------

    /** False if nobody knows any more which apps the owner wants left out. */
    boolean choicesAreKnown() {
        return choices != null;
    }

    /**
     * Whether the owner lets it into the log.
     *
     * @param erasedAt when the log was last erased, or 0
     */
    boolean mayLog(LogEntry entry, long erasedAt, long now) {
        long after = erasedAt;
        Long since = choices == null ? null : choices.get(entry.app);
        if (since != null) {
            if (since == LEFT_OUT) {
                return false;
            }
            after = Math.max(after, since <= now ? since : 0); // From a clock that was ahead.
        }
        if (entry.hasTime()) {
            return entry.sent > after;
        }
        // Without a true time nobody can tell whether one that was already showing is from before. It
        // stays out, but not for ever.
        return after < now - NoticeRules.KEEP_MS || !entry.late && entry.sent > after;
    }

    /** It is not logged, and not later either when its app posts it again. */
    void skip(LogEntry entry) {
        remember(entry);
    }

    /** The marks of the messages that were seen, for the log that takes the place of this one. */
    List<Long> marks() {
        return new ArrayList<>(known.keySet());
    }

    void rememberMarks(List<Long> marks) {
        marks.forEach(mark -> known.put(mark, true));
    }

    private void remember(LogEntry entry) {
        known.put(entry.mark, true);
        if (!entry.hasTime()) {
            known.put(entry.markWithoutTime, true);
        }
    }

    List<String> leftOutApps() {
        List<String> apps = new ArrayList<>();
        if (choices != null) {
            choices.forEach((app, since) -> {
                if (since == LEFT_OUT) {
                    apps.add(app);
                }
            });
        }
        return apps;
    }

    /** What came while an app was left out stays out, also when its app shows it again later. */
    void leaveOut(String app, boolean out, long now) throws StoreException {
        if (choices == null) {
            throw new StoreException("The list of apps to leave out cannot be read");
        }
        TreeMap<String, Long> next = new TreeMap<>(choices);
        next.put(app, out ? LEFT_OUT : now);
        if (next.size() > MOST_CHOICES) {
            throw new StoreException("The list of apps to leave out is full");
        }
        saveChoices(next);
    }

    /** The owner starts the list anew, with no app left out. */
    void startChoicesAgain() throws StoreException {
        saveChoices(new TreeMap<>());
    }

    // ---- Adding ---------------------------------------------------------------------------

    /**
     * Adds a line, unless the message was seen before or its app is over its number for the day. It is
     * saved at the next {@link #save}.
     */
    void add(LogEntry entry) throws StoreException {
        boolean seen = known.containsKey(entry.mark)
                || !entry.hasTime() && known.containsKey(entry.markWithoutTime);
        remember(entry);
        if (seen) {
            return;
        }
        if (newest == null || lines.size() >= LINES_A_PAGE || bytes >= BYTES_A_PAGE) {
            try {
                save();
                begin();
            } catch (StoreException full) { // The full page stays, and this line is lost.
                if (newest != null) {
                    newest.over = plus(newest.over, 1);
                }
                throw full;
            }
        }
        unsaved = true;
        if (today.getOrDefault(dayOf(entry), 0) >= MOST_A_DAY) {
            newest.over = plus(newest.over, 1);
            return;
        }
        today.merge(dayOf(entry), 1, Integer::sum);
        lines.add(entry);
        bytes += entry.size();
        newest.count(lines);
    }

    /** So many were not even looked at, because too much came at once. */
    void countOver(int many) throws StoreException {
        if (many > 0) {
            if (newest == null) {
                begin();
            }
            newest.over = plus(newest.over, many);
            unsaved = true;
        }
    }

    boolean hasUnsaved() {
        return unsaved;
    }

    void save() throws StoreException {
        if (!unsaved) {
            return;
        }
        write(newest, lines);
        unsaved = false;
    }

    private void write(Page page, List<LogEntry> entries) throws StoreException {
        if (!choicesSaved && choices != null) {
            saveChoices(choices); // Always before the first page. See above.
        }
        records.put(PAGE + page.place, pageBytes(page, entries));
    }

    /** Begins a page in a free place. If there is none, a damaged page goes, or else the oldest. */
    private void begin() throws StoreException {
        TreeSet<Integer> free = new TreeSet<>();
        for (int place = 0; place < PAGES; place++) {
            free.add(place);
        }
        free.removeAll(damaged);
        pages.values().forEach(page -> free.remove(page.place));
        int over = 0;
        int place;
        if (!free.isEmpty()) {
            place = free.first();
        } else if (!damaged.isEmpty()) {
            place = damaged.first();
            records.remove(PAGE + place);
            damaged.remove(place);
        } else {
            Page oldest = pages.firstEntry().getValue();
            place = oldest.place;
            over = plus(oldest.over, oldest.lines);
            records.remove(PAGE + place);
            pages.remove(oldest.number);
        }
        newest = new Page(place, pages.isEmpty() ? 1 : pages.lastKey() + 1);
        newest.over = over;
        pages.put(newest.number, newest);
        use(new ArrayList<>());
    }

    // ---- Removing -------------------------------------------------------------------------

    /**
     * Removes what is older than a week. A line from the future, from when the clock was wrong, counts
     * from today, or it would stay for years.
     */
    void tidy(long now) throws StoreException {
        if (now < CLOCK_IS_RIGHT) {
            return;
        }
        long limit = now - NoticeRules.KEEP_MS;
        today.keySet().removeIf(day ->
                Long.parseLong(day.substring(0, day.indexOf(' '))) < limit / NoticeRules.DAY_MS);
        for (Page page : new ArrayList<>(pages.values())) {
            if (page.oldest < limit || page.newest > now + NoticeRules.DAY_MS) {
                change(page, entry -> entry.at >= limit, now);
            }
        }
    }

    /** Throws if a part would not open, because nobody can tell whether the app is in that. */
    void eraseApp(String app) throws StoreException {
        for (Page page : new ArrayList<>(pages.values())) {
            change(page, entry -> !entry.app.equals(app), Long.MAX_VALUE);
        }
        if (!damaged.isEmpty()) {
            throw new StoreException("Parts of the log will not open and may still hold this app. "
                    + "Erase the whole log to be sure");
        }
    }

    /** Erases every line. What the owner chose about apps stays. */
    void erase() throws StoreException {
        for (int place = 0; place < PAGES; place++) {
            records.remove(PAGE + place);
        }
        pages.clear();
        damaged.clear();
        newest = null;
        use(new ArrayList<>());
        unsaved = false;
        today.clear();
    }

    /** Keeps only some lines of a page. None of them is from later than {@code latest} afterwards. */
    private void change(Page page, Predicate<LogEntry> stays, long latest) throws StoreException {
        List<LogEntry> kept = new ArrayList<>();
        List<LogEntry> before;
        try {
            before = linesOf(page);
        } catch (StoreException broken) {
            doesNotOpen(page);
            return;
        }
        for (LogEntry each : before) {
            if (stays.test(each)) {
                kept.add(each.at > latest ? each.loggedAt(latest) : each);
            }
        }
        if (kept.equals(before)) {
            return;
        }
        if (kept.isEmpty() && page != newest) {
            records.remove(PAGE + page.place);
            pages.remove(page.number);
            return;
        }
        write(page, kept);
        page.count(kept);
        if (page == newest) {
            use(kept);
            unsaved = false;
        }
    }

    // ---- Reading --------------------------------------------------------------------------

    /** Every line, newest first. Nothing older than a week, also if it could not be removed yet. */
    List<LogEntry> newestFirst(long now) {
        List<LogEntry> all = new ArrayList<>();
        for (Page page : new ArrayList<>(pages.descendingMap().values())) {
            try {
                List<LogEntry> found = linesOf(page);
                for (int i = found.size() - 1; i >= 0; i--) {
                    if (found.get(i).at >= now - NoticeRules.KEEP_MS) {
                        all.add(found.get(i));
                    }
                }
            } catch (StoreException broken) {
                doesNotOpen(page);
            }
        }
        return all;
    }

    private void doesNotOpen(Page page) {
        pages.remove(page.number);
        damaged.add(page.place);
    }

    /** How many were not kept, because there were too many. */
    int over() {
        int over = 0;
        for (Page page : pages.values()) {
            over = plus(over, page.over);
        }
        return over;
    }

    int damagedPages() {
        return damaged.size();
    }

    /** The newest page is in memory, and may hold lines that are not saved yet. */
    private List<LogEntry> linesOf(Page page) throws StoreException {
        if (page == newest) {
            return lines;
        }
        byte[] saved = records.get(PAGE + page.place);
        if (saved == null) {
            throw new StoreException("A page of the log is gone");
        }
        List<LogEntry> found = new ArrayList<>();
        try {
            readPage(page.place, saved, found);
        } catch (IOException broken) {
            throw new StoreException("A page of the log is damaged", broken);
        }
        return found;
    }

    // ---- How it is saved ------------------------------------------------------------------

    private void use(List<LogEntry> next) {
        lines = next;
        bytes = 0;
        for (LogEntry each : next) {
            bytes += each.size();
        }
    }

    private static byte[] pageBytes(Page page, List<LogEntry> entries) throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeLong(page.number);
            out.writeInt(page.over);
            out.writeInt(entries.size());
            for (LogEntry each : entries) {
                each.write(out);
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write a page of the log", failed);
        }
        return bytes.toByteArray();
    }

    private static Page readPage(int place, byte[] saved, List<LogEntry> found) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            checkFormat(in);
            Page page = new Page(place, in.readLong());
            page.over = in.readInt();
            int many = in.readInt();
            if (page.number < 1 || page.number == Long.MAX_VALUE || page.over < 0
                    || many < 0 || many > LINES_A_PAGE) {
                throw new IOException("A page of the log makes no sense");
            }
            for (int i = 0; i < many; i++) {
                found.add(LogEntry.read(in));
            }
            checkEnd(in);
            page.count(found);
            return page;
        }
    }

    private void saveChoices(TreeMap<String, Long> next) throws StoreException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeInt(next.size());
            for (Map.Entry<String, Long> each : next.entrySet()) {
                out.writeUTF(each.getKey());
                out.writeLong(each.getValue());
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot write the list of apps to leave out", failed);
        }
        records.put(CHOICES, bytes.toByteArray());
        choices = next;
        choicesSaved = true;
    }

    private static TreeMap<String, Long> readChoices(byte[] saved) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            checkFormat(in);
            int many = in.readInt();
            if (many < 0 || many > MOST_CHOICES) {
                throw new IOException("The list of apps to leave out makes no sense");
            }
            TreeMap<String, Long> found = new TreeMap<>();
            for (int i = 0; i < many; i++) {
                found.put(in.readUTF(), in.readLong());
            }
            checkEnd(in);
            return found;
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

    private static int plus(int many, int more) {
        return (int) Math.min(Integer.MAX_VALUE, (long) many + more);
    }

    private static String dayOf(LogEntry entry) {
        return Math.floorDiv(entry.at, NoticeRules.DAY_MS) + " " + entry.app;
    }
}
