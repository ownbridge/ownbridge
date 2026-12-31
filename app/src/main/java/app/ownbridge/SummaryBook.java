// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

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
    /** Since it is kept that a reminder came. An older page is read, and written as this. */
    private static final int FORMAT = 5;
    /** Since the lines can come back later. */
    private static final int FORMAT_WITHOUT_BACK = 4;
    /** Since they can be done, and know their chat's id. */
    private static final int FORMAT_WITHOUT_LATER = 3;
    private static final int FORMAT_WITHOUT_DONE = 2;
    private static final int FORMAT_WITHOUT_KINDS = 1;
    private static final int FORMAT_OF_OVER = 1;
    /** A line took 80 bytes at least in the older forms, so an old page can hold more of them than a new one. */
    private static final int MOST_LINES_A_PAGE = BYTES_A_PAGE / 80 + 1;
    private static final int MOST_KNOWN = 20_000;
    /** A login code has no words here, so only the time tells that another one took its place. */
    private static final long ANOTHER_AFTER_MS = 60_000;
    private static final int MOST_CODES = 1_000;
    /**
     * What was done or opened here can still be on the screen. Many apps post again what is there, every second or so,
     * and that is nothing new. But after this long without a sign of it, the same words are news.
     */
    private static final long QUIET_BEFORE_NEWS_MS = 60_000;
    private static final int MOST_POSTED = 2_000;
    /** The longest that the owner can choose for a reminder. */
    static final int MOST_HOURS = 8;
    static final long HOUR_MS = 60 * 60 * 1000L;
    /** One that is further ahead was set while the clock was wrong. The clock can also be put right by a little. */
    private static final long TOO_FAR_AHEAD_MS = (MOST_HOURS + 1) * HOUR_MS;

    /** What goes first when there is too much: what was seen or done, and then what came first. */
    private static final Comparator<SummaryItem> FIRST_TO_GO =
            Comparator.comparing(SummaryItem::isWanted).thenComparingLong(each -> each.number);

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
    /** What comes in now goes from the screen. So nobody sees there what does not fit here. */
    private boolean clearing;
    /** The messages that were here, or were kept out, by their mark. The one not seen for longest goes first. */
    private final Map<Long, Boolean> known = new LinkedHashMap<Long, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
            return size() > MOST_KNOWN;
        }
    };

    /** The marks of what was cleared from the screen, as far as is known since the start. */
    private final Set<Long> offTheScreen = new HashSet<>();

    /** When the last login code came in each place. */
    private final Map<Long, Long> codes = new LinkedHashMap<Long, Long>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Long> eldest) {
            return size() > MOST_CODES;
        }
    };

    /** When the same words were last posted in the same place, also if that was nothing new. */
    private final Map<Long, Long> posted = new LinkedHashMap<Long, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Long> eldest) {
            return size() > MOST_POSTED;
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
            SummaryItem kept = other.items.get(each.mark);
            if (!each.waits() && kept.waits()) {
                replace(other, kept.inTheStateOf(each));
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

    /** What became of the messages in one notification. */
    static final class Taken {
        /** The marks of the lines here that now stand for them, in the same order. 0 if there is none. */
        final List<Long> marks = new ArrayList<>();
        final List<ClearRules.Found> found = new ArrayList<>();
        /** The mark for the last one. */
        long last;
    }

    /** The same as below, for one that nobody wants to clear. */
    long take(NoticeRules.Kept kept, Predicate<SummaryItem> may) {
        return take(kept, false, may).last;
    }

    /**
     * Takes in what one notification holds.
     *
     * @param toClear it is to go from the screen. Then what it says must be seen here, also if the owner put the same
     *     words away before. Otherwise it would be silent and nowhere to be seen
     * @param may whether the owner lets it in. What may not is not taken in later either
     */
    Taken take(NoticeRules.Kept kept, boolean toClear, Predicate<SummaryItem> may) {
        Taken taken = new Taken();
        clearing = toClear;
        for (SummaryItem each : kept.items) {
            long before = nextNumber;
            long mark = kept.whole ? takeWhole(each, kept.again, toClear, may)
                    : takeMessage(each, kept.items.size() == 1, kept.appeared, toClear, may);
            taken.marks.add(mark);
            taken.found.add(new ClearRules.Found(howItIs(each, mark, kept.whole, nextNumber != before), each.own,
                    each.markWithoutTime == 0));
        }
        for (int i = 0; i < taken.marks.size(); i++) {
            if (!where.containsKey(taken.marks.get(i))) { // Also if a later one pushed it out.
                taken.marks.set(i, 0L);
                ClearRules.Found lost = taken.found.get(i);
                taken.found.set(i, new ClearRules.Found(ClearRules.There.NOT_THERE, lost.own, lost.hasTime));
            }
        }
        taken.last = taken.marks.isEmpty() ? 0 : taken.marks.get(taken.marks.size() - 1);
        return taken;
    }

    /** Whether the line with this mark really says what came in, in the same chat and in full. */
    private ClearRules.There howItIs(SummaryItem item, long mark, boolean whole, boolean isNew) {
        Page page = where.get(mark);
        SummaryItem kept = page == null ? null : page.items.get(mark);
        if (kept == null || kept.thread != item.thread || kept.own != item.own || kept.withheld != item.withheld
                || !kept.text.equals(item.text) || item.cut && !kept.cut
                || whole && !kept.who.equals(item.who)) { // The name of a chat can change, but a title is words.
            return ClearRules.There.NOT_THERE;
        }
        return isNew ? ClearRules.There.NEW : kept.waits() ? ClearRules.There.WAITS : ClearRules.There.PUT_AWAY;
    }

    /** Where these were, for {@link #isDone}. */
    Set<Long> placesOf(Collection<Long> marks) {
        Set<Long> places = new HashSet<>();
        for (long mark : marks) {
            Page page = where.get(mark);
            if (page != null) {
                places.add(page.items.get(mark).place);
            }
        }
        return places;
    }

    /**
     * Whether the owner put away all of what is in this notification. What was seen counts too, but at least one must be
     * done. If something in it is not here, or not in full, it is not.
     */
    boolean isDone(NoticeRules.Kept kept) {
        if (kept.withoutWords || kept.incomplete || kept.items.isEmpty()) {
            return false;
        }
        boolean done = false;
        for (SummaryItem item : kept.items) {
            if (item.own) {
                continue;
            }
            List<SummaryItem> same = those(each -> each.thread == item.thread && each.text.equals(item.text)
                    && each.withheld == item.withheld && each.own == item.own && (each.cut || !item.cut)
                    && (kept.whole ? each.isFrom(item.place) && each.who.equals(item.who)
                    : each.mark == item.mark
                            || item.markWithoutTime != 0 && each.markWithoutTime == item.markWithoutTime));
            if (same.isEmpty() || same.stream().anyMatch(SummaryItem::isWanted)
                    || item.withheld != LogEntry.Withheld.NOTHING) {
                return false;
            }
            done |= same.get(same.size() - 1).done != 0;
        }
        return done;
    }

    /** Whether all of these are still here. */
    boolean holdsAll(Collection<Long> marks) {
        return where.keySet().containsAll(marks);
    }

    /**
     * @param alone it is the only message in its notification
     * @param appeared that notification was not showing a moment ago
     */
    private long takeMessage(SummaryItem item, boolean alone, boolean appeared, boolean toClear,
            Predicate<SummaryItem> may) {
        if (!knows(item)) {
            remember(item);
            if (may.test(item)) {
                add(item);
            }
            return item.mark;
        }
        List<SummaryItem> before = item.markWithoutTime == 0 ? Collections.emptyList()
                : those(each -> each.markWithoutTime == item.markWithoutTime);
        // Its app gives no time, so only a pause tells that somebody sent the same words again.
        boolean afterAPause = alone && item.markWithoutTime != 0 && isAfterAPause(item, item.markWithoutTime, before);
        if (alone && item.markWithoutTime != 0 && !item.own && (appeared && isSentAgain(item, before)
                || (afterAPause || toClear) && before.stream().noneMatch(SummaryBook::standsForAnother))) {
            SummaryItem anew = item.sentAnew();
            if (!knowsMark(anew.mark)) {
                remember(anew);
                if (may.test(anew)) {
                    add(anew);
                }
            }
            return anew.mark;
        }
        stillThere(item);
        return where.containsKey(item.mark) ? item.mark : newestOf(before);
    }

    private long takeWhole(SummaryItem item, boolean again, boolean toClear, Predicate<SummaryItem> may) {
        long words = item.markOfWords();
        List<SummaryItem> before = those(each -> each.isFrom(item.place) && each.markOfWords() == words);
        boolean afterAPause = isAfterAPause(item, words, before);
        if (knows(item)) {
            stillThere(item);
            return item.mark;
        }
        SummaryItem exact = any(each -> each.waits() && each.saysExactlyTheSameAs(item));
        SummaryItem same = exact != null ? exact : any(each -> each.waits() && item.holdsAllOf(each));
        // Not without words, because then nobody can tell whether it says the same.
        SummaryItem later = same != null || toClear || item.withheld != LogEntry.Withheld.NOTHING ? null
                : any(each -> each.isLater() && each.saysExactlyTheSameAs(item));
        if (later != null) {
            return later.mark; // The owner does not want to hear this before then.
        }
        if (again && !isAnotherCode(item)
                && (same != null ? same == exact : !toClear && knowsMark(words) && !afterAPause)) {
            // An app can post the same every second, and that must cost nothing.
            return same != null ? same.mark : newestOf(before);
        }
        if (same == null && item.late && !before.isEmpty()
                && before.get(before.size() - 1).done >= item.sent) {
            known.put(words, true); // Or it is new after all once its app posts it again.
            return newestOf(before); // Found on waking, and it was there already when the owner put it away.
        }
        remember(item);
        if (item.withheld == LogEntry.Withheld.CODE) {
            codes.put(item.place, item.sent);
        }
        known.put(words, true);
        if (!may.test(item)) {
            return 0;
        }
        if (same != null) {
            remove(same); // All of its lines are in the newest, which may have more under them.
        }
        add(same == null ? item : item.insteadOf(same));
        return item.mark;
    }

    /**
     * The same words were here before, and then for a while they were not posted. That goes too if they were erased
     * since: what was posted before the erasing is kept out by the one who asks us to take it. Has to be asked each time they are,
     * because it also remembers when that was. The clock can have been changed, so it only counts how far apart.
     *
     * @param before those with the same words that are still here, in the order they came
     */
    private boolean isAfterAPause(SummaryItem item, long words, List<SummaryItem> before) {
        Long last = posted.put(words, item.sent);
        if (last == null && before.isEmpty()) {
            return false; // Nobody knows when that was.
        }
        long then = last != null ? last : before.get(before.size() - 1).sent;
        return Math.abs(item.sent - then) >= QUIET_BEFORE_NEWS_MS;
    }

    private static long newestOf(List<SummaryItem> before) {
        return before.isEmpty() ? 0 : before.get(before.size() - 1).mark;
    }

    private boolean isAnotherCode(SummaryItem item) {
        Long last = item.withheld == LogEntry.Withheld.CODE ? codes.get(item.place) : null;
        return last != null && item.sent - last >= ANOTHER_AFTER_MS;
    }

    /**
     * It is new, so the same words again say nothing more. But not a reminder that came: that is about the first time,
     * and somebody who writes the same again must be seen.
     */
    private static boolean standsForAnother(SummaryItem item) {
        return item.waits() && !item.isBack();
    }

    /**
     * For words without a time to tell them apart: not if they are here and still wait. Those in
     * Later do not count: Android puts the same words in the place of any that it hides. What was found on waking can
     * be the old one, unless it was posted later than any that was seen.
     */
    private boolean isSentAgain(SummaryItem item, List<SummaryItem> before) {
        boolean later = !before.isEmpty();
        for (SummaryItem each : before) {
            if (standsForAnother(each)) {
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
        if (kept == null) {
            return;
        }
        SummaryItem now = !kept.seen && kept.place != item.place ? kept.inPlace(item.place) : kept;
        if (now.chatName.isEmpty() && !item.chatName.isEmpty()) {
            now = now.inChat(item.chatName); // It is from before that was kept.
        }
        if (now.place != kept.place || !now.chatName.equals(kept.chatName)) {
            replace(page, now);
        }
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
            SummaryItem first = chat.get(i);
            remove(first);
            countOver(1, (clearing || offTheScreen.contains(first.mark)) && first.isWanted() ? 1 : 0, newest.at); // Its chat is still here to see.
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
            countOver(1, each.isWanted() ? 1 : 0, now);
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

    // ---- Seen, done and later --------------------------------------------------------------------

    /**
     * The notification in this place was opened, swiped away or taken back, and so all that waited in it is seen. But
     * not a reminder that came: only the owner ends that, here.
     */
    void seen(long place) {
        for (SummaryItem each : those(each -> each.waits() && !each.isBack() && each.place == place)) {
            replace(where.get(each.mark), each.asSeen());
        }
    }

    /**
     * These went from the screen, by Quiet or by the lists. They stay as they are, whatever happens there from now on. The same goes for all
     * else that waits in that place: it was replaced, mostly before anybody can have looked at it.
     */
    void cleared(Collection<Long> marks, long place) {
        for (SummaryItem each : those(each -> each.place == place && (each.waits() || marks.contains(each.mark)))) {
            replace(where.get(each.mark), each.offTheScreen());
            offTheScreen.add(each.mark);
        }
    }

    /** The owner opened these from the Summary. By their marks, so that one that just came in stays new. */
    void opened(Collection<Long> marks) {
        change(marks, SummaryItem::waits, SummaryItem::asSeen);
    }

    /** Takes that back. They are new again, also if their notification went away because they were opened. */
    void notOpened(Collection<Long> marks) {
        change(marks, each -> each.seen && !each.own, SummaryItem::asNew);
    }

    /**
     * The owner put these away. By their marks, so that one that just came in stays new.
     *
     * @return those that did wait or were in Later, for {@link #notDone}
     */
    List<Long> done(Collection<Long> marks, long now) {
        return change(marks, SummaryItem::isWanted, each -> each.asDone(now));
    }

    /** Takes that back. They are new again, also if their notification went away meanwhile. */
    void notDone(Collection<Long> marks) {
        change(marks, each -> each.done != 0, SummaryItem::asNew);
    }

    /**
     * The owner wants to be reminded of these. They are out of the way until then. Also for one that is in Later
     * already, which then gets another time, and for one that was seen while the owner chose when.
     *
     * @param when by the phone's clock. All that get the same time are one reminder
     * @return those that are still here, for {@link #notLater}
     */
    List<Long> later(Collection<Long> marks, long when) {
        return change(marks, each -> true, each -> each.asLater(when));
    }

    /** Takes that back. They are new again at once. */
    void notLater(Collection<Long> marks) {
        change(marks, SummaryItem::isLater, SummaryItem::asNew);
    }

    /**
     * Makes new again what is due. It has to be done here and not worked out while looking, or the page and the
     * numbers elsewhere would not agree.
     *
     * @return the marks of what is due now, by the time it was to come back. Each of those times is one reminder
     */
    Map<Long, List<Long>> due(long now) {
        Map<Long, List<Long>> due = new TreeMap<>();
        if (now >= ShadowLog.CLOCK_IS_RIGHT) { // Or nobody knows what time it is.
            for (SummaryItem each : those(each -> isDue(each.remindAt, now))) {
                replace(where.get(each.mark), each.asBack(now));
                due.computeIfAbsent(each.remindAt, time -> new ArrayList<>()).add(each.mark);
            }
        }
        return due;
    }

    /** @param remindAt can be 0, for never */
    static boolean isDue(long remindAt, long now) {
        return remindAt != 0 && now >= ShadowLog.CLOCK_IS_RIGHT
                && (remindAt <= now || remindAt > now + TOO_FAR_AHEAD_MS);
    }

    /** When the next one comes back, or 0. */
    long nextReminder() {
        return those(SummaryItem::isLater).stream().mapToLong(each -> each.remindAt).min().orElse(0);
    }

    /** The app of this message, or empty if it is not here. */
    String appOf(long mark) {
        Page page = where.get(mark);
        return page == null ? "" : page.items.get(mark).app;
    }

    /** Whether this message is here and new. */
    boolean waits(long mark) {
        Page page = where.get(mark);
        return page != null && page.items.get(mark).waits();
    }

    /** The number of the last one that came in. After a restart it can start lower again. */
    long lastNumber() {
        return nextNumber - 1;
    }

    private List<Long> change(Collection<Long> marks, Predicate<SummaryItem> which, UnaryOperator<SummaryItem> how) {
        List<Long> changed = new ArrayList<>();
        for (long mark : marks) {
            Page page = where.get(mark);
            if (page != null && which.test(page.items.get(mark))) {
                replace(page, how.apply(page.items.get(mark)));
                changed.add(mark);
            }
        }
        return changed;
    }

    boolean holds(long mark) {
        return where.containsKey(mark);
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
        offTheScreen.clear();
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
        offTheScreen.remove(item.mark);
        page.items.remove(item.mark);
        page.bytes -= item.size();
        bytes -= item.size();
        unsaved.add(page.place);
        changes++;
    }

    /** The same line with something else about it. */
    private void replace(Page page, SummaryItem item) {
        int more = item.size() - page.items.put(item.mark, item).size();
        page.bytes += more;
        bytes += more;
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
            if (format < FORMAT_WITHOUT_KINDS || format > FORMAT) {
                throw new IOException("Damaged, or from a newer OwnBridge");
            }
            int many = in.readInt();
            if (many < 0 || many > MOST_LINES_A_PAGE) {
                throw new IOException("A page of the Summary makes no sense");
            }
            List<SummaryItem> found = new ArrayList<>();
            for (int i = 0; i < many; i++) {
                found.add(SummaryItem.read(in, format >= FORMAT_WITHOUT_DONE, format >= FORMAT_WITHOUT_LATER,
                        format >= FORMAT_WITHOUT_BACK, format == FORMAT));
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
