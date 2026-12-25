// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

public class ShadowLogTest {
    private static final long NOW = NoticeRulesTest.NOW;
    private static final long DAY = NoticeRules.DAY_MS;

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    /** Records in memory, which can be damaged, and which can be full. */
    private static final class Memory implements Records {
        final Map<String, byte[]> all = new TreeMap<>();
        final List<String> written = new ArrayList<>();
        boolean full;

        @Override
        public void put(String name, byte[] value) throws StoreException {
            if (full) {
                throw new StoreException("full");
            }
            assertTrue(value.length <= RecordFiles.MAX_VALUE_BYTES);
            all.put(name, value.clone());
            written.add(name);
        }

        @Override
        public byte[] get(String name) {
            byte[] value = all.get(name);
            return value == null ? null : value.clone();
        }

        @Override
        public void remove(String name) {
            all.remove(name);
        }

        @Override
        public RecordFiles.Listing list() {
            return new RecordFiles.Listing(new ArrayList<>(all.keySet()), 0);
        }

        long size() {
            return all.values().stream().mapToLong(value -> value.length).sum();
        }
    }

    private Memory memory;
    private ShadowLog log;

    @Before
    public void setUp() {
        memory = new Memory();
        log = new ShadowLog(memory);
    }

    private static LogEntry entry(String app, String line, long at) {
        return new LogEntry(app, "Anna", "", line, "msg", LogEntry.Level.SHOW,
                LogEntry.Withheld.NOTHING, false, false, at, at,
                LogEntry.markOf(app, line, "" + at), 0);
    }

    private static List<String> lines(ShadowLog log, long now) {
        List<String> lines = new ArrayList<>();
        log.newestFirst(now).forEach(each -> lines.add(each.line));
        return lines;
    }

    private void restart() {
        log = new ShadowLog(memory);
    }

    @Test
    public void whatIsSavedComesBackNewestFirst() throws Exception {
        log.add(entry("a", "one", NOW));
        log.add(new LogEntry("b", "Dads", "Bob", "two 😀", "msg", LogEntry.Level.DIGEST,
                LogEntry.Withheld.NOTHING, true, true, NOW + 1, NOW - 7, 3, 4));
        log.save();
        restart();
        assertEquals(Arrays.asList("two 😀", "one"), lines(log, NOW));
        LogEntry back = log.newestFirst(NOW).get(0);
        assertEquals("Dads", back.who);
        assertEquals("Bob", back.sender);
        assertEquals(LogEntry.Level.DIGEST, back.level);
        assertTrue(back.own && back.late);
        assertEquals(NOW - 7, back.sent);
        assertEquals(3, back.mark);
        assertEquals(4, back.markWithoutTime);
    }

    @Test
    public void itWorksInTheRealStoreToo() throws Exception {
        File folder = temp.newFolder("store");
        byte[] key = KeyEnvelope.newDataKey();
        log = new ShadowLog(new RecordFiles(folder, "working", key));
        log.add(entry("a", "a stranger's words", NOW));
        log.save();
        for (File file : folder.listFiles()) {
            assertFalse(new String(Files.readAllBytes(file.toPath()), "ISO-8859-1").contains("stranger"));
        }
        assertEquals(1, new ShadowLog(new RecordFiles(folder, "working", key)).newestFirst(NOW).size());
    }

    @Test
    public void theSameMessageIsLoggedOnceAlsoAfterARestart() throws Exception {
        for (int i = 0; i < 3; i++) {
            log.add(entry("a", "one", NOW));
            log.add(entry("a", "two", NOW));
            log.save();
            restart();
        }
        assertEquals(2, log.newestFirst(NOW).size());
    }

    @Test
    public void whatIsOverADayIsCountedAndNotKept() throws Exception {
        for (int i = 0; i < ShadowLog.MOST_A_DAY + 20; i++) {
            log.add(entry("loud", "line " + i, NOW));
            if (i == 300) {
                log.save();
                restart(); // The count goes on after a restart.
            }
        }
        log.add(entry("quiet", "still kept", NOW));
        log.add(entry("loud", "the next day", NOW + DAY));
        assertEquals(20, log.over());
        log.save();
        restart();
        assertEquals(ShadowLog.MOST_A_DAY + 2, log.newestFirst(NOW).size());
        assertEquals(20, log.over());
    }

    @Test
    public void theWholeStaysSmallAndTheOldestGoesFirst() throws Exception {
        String wide = new String(new char[LogEntry.LONGEST_LINE]).replace("\0", "字");
        for (int i = 0; i < 20_000; i++) {
            log.add(entry("app" + i % 100, i + wide, NOW + i));
        }
        log.save();
        assertTrue("" + memory.size(), memory.size() < 4_000_000);
        List<String> kept = lines(log, NOW);
        assertTrue(kept.get(0).startsWith("19999"));
        assertEquals(20_000, kept.size() + log.over());
        restart();
        assertEquals(kept, lines(log, NOW));
    }

    @Test
    public void aWeekLaterItIsGone() throws Exception {
        log.add(entry("a", "old", NOW));
        log.add(entry("a", "new", NOW + 3 * DAY));
        log.save();
        log.tidy(NOW + 7 * DAY + 1);
        assertEquals(Collections.singletonList("new"), lines(log, NOW));
        restart();
        assertEquals(Collections.singletonList("new"), lines(log, NOW));
        log.tidy(NOW + 20 * DAY);
        restart();
        assertTrue(lines(log, NOW).isEmpty());
    }

    @Test
    public void aLineIsNotShownAfterAWeekEvenBeforeItIsRemoved() throws Exception {
        log.add(entry("a", "old", NOW));
        assertTrue(lines(log, NOW + 7 * DAY + 1).isEmpty());
    }

    @Test
    public void aWrongClockNeitherEmptiesTheLogNorKeepsItForYears() throws Exception {
        log.add(entry("a", "now", NOW));
        log.add(entry("a", "from the future", NOW + 1000 * DAY));
        log.tidy(5); // A clock that started again in 1970.
        assertEquals(2, log.newestFirst(NOW).size());
        log.tidy(NOW);
        log.tidy(NOW + 7 * DAY + 1);
        assertTrue(lines(log, NOW).isEmpty());
    }

    @Test
    public void eraseLeavesNoPageAndKeepsTheChoices() throws Exception {
        log.leaveOut("work", true, NOW);
        for (int i = 0; i < 1000; i++) {
            log.add(entry("app" + i, "line", NOW));
        }
        log.save();
        memory.all.put("log.page.40", new byte[] {9});
        restart();
        log.erase();
        assertEquals(Collections.singleton(ShadowLog.CHOICES), memory.all.keySet());
        assertFalse(log.hasUnsaved());
        restart();
        assertEquals(Collections.singletonList("work"), log.leftOutApps());
        log.add(entry("a", "goes on", NOW));
        assertEquals(1, log.newestFirst(NOW).size());
    }

    @Test
    public void oneAppCanBeErasedFromEveryPage() throws Exception {
        for (int i = 0; i < 900; i++) {
            log.add(entry("app" + i % 9, "line " + i, NOW));
        }
        log.eraseApp("app4");
        assertEquals(800, log.newestFirst(NOW).size());
        restart();
        for (LogEntry each : log.newestFirst(NOW)) {
            assertFalse(each.app.equals("app4"));
        }
        assertEquals(800, log.newestFirst(NOW).size());
    }

    private boolean may(long sent) {
        return log.mayLog(entry("a", "one", sent), 0, NOW + 20);
    }

    /** What a chat looks like that posts all its messages again with each new one. */
    private void post(long posted, boolean late, long erasedAt, Notice.Message... messages)
            throws StoreException {
        Notice notice = new Notice("chat", "key", posted);
        notice.late = late;
        notice.title = "Anna";
        for (Notice.Message each : messages) {
            notice.messages.add(each);
        }
        for (LogEntry each : NoticeRules.entries(notice, true, posted + 1)) {
            if (log.mayLog(each, erasedAt, posted + 1)) {
                log.add(each);
            } else {
                log.skip(each);
            }
        }
    }

    @Test
    public void messagesWithoutATimeAreLoggedOnceAndDoNotComeBack() throws Exception {
        Notice.Message one = NoticeRulesTest.from("Anna", "one", 0);
        Notice.Message two = NoticeRulesTest.from("Anna", "two", 0);
        Notice.Message three = NoticeRulesTest.from("Anna", "three", 0);
        post(NOW, false, 0, one);
        post(NOW + 1000, false, 0, one, two);
        assertEquals(Arrays.asList("two", "one"), lines(log, NOW));
        log.save();
        restart();
        post(NOW + 2000, true, 0, one, two);
        assertEquals(2, log.newestFirst(NOW).size());

        log.erase();
        post(NOW + 4000, false, NOW + 3000, one, two, three);
        assertEquals(Collections.singletonList("three"), lines(log, NOW));

        // After a restart nobody remembers them. What was showing then stays out.
        log.erase();
        log.save();
        restart();
        post(NOW + 6000, true, NOW + 5000, one, two, three);
        post(NOW + 7000, false, NOW + 5000, one, two, three);
        assertTrue(lines(log, NOW).isEmpty());
    }

    /** Android's own words in place of hidden ones: the time is new at each change, and a little late. */
    @Test
    public void aPlaceholderWithANewTimeAtEachChangeIsLoggedOnce() throws Exception {
        for (int i = 0; i < 5; i++) {
            long posted = NOW + i * 1000;
            post(posted, false, 0, NoticeRulesTest.from("", "Hidden", posted + i % 2));
        }
        assertEquals(1, log.newestFirst(NOW).size());
    }

    @Test
    public void aMessageFromAClockThatIsAheadIsLoggedOnce() throws Exception {
        Notice.Message ahead = NoticeRulesTest.from("Anna", "one", NOW + 500);
        post(NOW, false, 0, ahead);
        post(NOW + 10_000, false, 0, ahead, NoticeRulesTest.from("Anna", "two", NOW + 9000));
        assertEquals(Arrays.asList("two", "one"), lines(log, NOW));
    }

    @Test
    public void theSameWordsTwiceAreTwoMessagesAlsoWhenTheirClockIsALittleAhead() throws Exception {
        Notice.Message ok = NoticeRulesTest.from("Anna", "ok", NOW + 1500);
        Notice.Message when = NoticeRulesTest.from("Anna", "what time?", NOW + 11_500);
        Notice.Message again = NoticeRulesTest.from("Anna", "ok", NOW + 21_500);
        post(NOW, false, 0, ok);
        post(NOW + 10_000, false, 0, ok, when);
        post(NOW + 20_000, false, 0, ok, when, again);
        assertEquals(Arrays.asList("ok", "what time?", "ok"), lines(log, NOW));
        // Posted before the erase by our clock, so it stays out.
        log.erase();
        restart();
        post(NOW + 20_000, true, NOW + 20_001, ok, when, again);
        assertTrue(lines(log, NOW).isEmpty());
    }

    @Test
    public void anEraseOfLongAgoNoLongerKeepsMessagesOut() throws Exception {
        post(NOW, true, NOW - 8 * DAY, NoticeRulesTest.from("Anna", "one", 0));
        assertEquals(1, log.newestFirst(NOW).size());
        assertFalse("its time is known, so it stays out",
                log.mayLog(entry("a", "one", NOW - 9 * DAY), NOW - 8 * DAY, NOW));
    }

    @Test
    public void aFloodOfAnotherAppDoesNotMakeAShowingMessageNew() throws Exception {
        Notice.Message one = NoticeRulesTest.from("Anna", "one", NOW - 5);
        for (int i = 0; i < 45_000; i++) {
            if (i % 5_000 == 0) {
                post(NOW + i, false, 0, one);
            }
            log.skip(entry("flood", "line " + i, NOW));
        }
        assertEquals(1, log.newestFirst(NOW).size());
        assertTrue("" + log.marks().size(), log.marks().size() <= 20_000);
    }

    @Test
    public void whatCameWithoutATimeWhileAnAppWasLeftOutStaysOut() throws Exception {
        Notice.Message work = NoticeRulesTest.from("Boss", "for work", 0);
        log.leaveOut("chat", true, NOW);
        post(NOW + 1, false, 0, work);
        log.leaveOut("chat", false, NOW + 2);
        post(NOW + 1000, false, 0, work, NoticeRulesTest.from("Boss", "later", 0));
        assertEquals(Collections.singletonList("later"), lines(log, NOW));
    }

    @Test
    public void aClockThatWasAheadDoesNotStopAnAppForAYear() throws Exception {
        log.leaveOut("a", false, NOW + 365 * DAY);
        assertTrue(may(NOW));
    }

    @Test
    public void theMarksGoOnInTheNextStore() throws Exception {
        post(NOW, false, 0, NoticeRulesTest.from("Anna", "one", 0));
        ShadowLog next = new ShadowLog(new Memory());
        next.rememberMarks(log.marks());
        log = next;
        post(NOW + 1000, false, 0, NoticeRulesTest.from("Anna", "one", 0));
        assertTrue(lines(log, NOW).isEmpty());
    }

    @Test
    public void aLostListOfAppsStaysLostUntilTheOwnerSettlesIt() throws Exception {
        log.leaveOut("work", true, NOW);
        log.add(entry("a", "one", NOW));
        log.save();
        memory.all.remove(ShadowLog.CHOICES);
        restart();
        log.erase();
        restart();
        assertFalse(log.choicesAreKnown());
        log.startChoicesAgain();
        restart();
        assertTrue(log.choicesAreKnown());
    }

    @Test
    public void erasingAnAppSaysSoIfAPartDoesNotOpen() throws Exception {
        for (int i = 0; i < 450; i++) {
            log.add(entry("app" + i % 3, "line " + i, NOW));
        }
        log.save();
        memory.all.put("log.page.0", new byte[] {1});
        try {
            log.eraseApp("app1");
            fail("it may still be in there");
        } catch (StoreException right) {
            assertTrue(log.newestFirst(NOW).stream().noneMatch(each -> each.app.equals("app1")));
        }
    }

    @Test
    public void whatWasNotLookedAtIsCountedAndErasingStartsAtNothing() throws Exception {
        log.countOver(7);
        for (int i = 0; i < ShadowLog.MOST_A_DAY + 1; i++) {
            log.add(entry("a", "line " + i, NOW));
        }
        assertEquals(8, log.over());
        log.save();
        restart();
        assertEquals(8, log.over());
        log.erase();
        assertEquals(0, log.over());
        assertFalse(log.hasUnsaved());
        log.add(entry("a", "the day starts anew", NOW));
        assertEquals(1, log.newestFirst(NOW).size());
    }

    @Test
    public void whatCameWhileAnAppWasLeftOutStaysOut() throws Exception {
        assertTrue(may(NOW));
        log.leaveOut("a", true, NOW);
        assertFalse(may(NOW + 5));
        restart();
        assertFalse(may(NOW + 5));
        log.leaveOut("a", false, NOW + 10);
        restart();
        assertFalse(may(NOW + 5));
        assertTrue(may(NOW + 11));
        assertTrue(log.leftOutApps().isEmpty());
    }

    @Test
    public void ifTheChoicesAreGoneOrDamagedTheyAreNotKnown() throws Exception {
        log.add(entry("a", "one", NOW));
        log.save();
        assertEquals("the choices come first", ShadowLog.CHOICES, memory.written.get(0));
        byte[] choices = memory.all.remove(ShadowLog.CHOICES);
        restart();
        assertFalse(log.choicesAreKnown());
        for (int cut = 0; cut < choices.length; cut++) {
            memory.all.put(ShadowLog.CHOICES, Arrays.copyOf(choices, cut));
            restart();
            assertFalse(log.choicesAreKnown());
        }
        try {
            log.leaveOut("a", true, NOW);
            fail("the list would look whole again");
        } catch (StoreException right) {
            // Only the owner can start it anew.
        }
        log.startChoicesAgain();
        restart();
        assertTrue(log.choicesAreKnown());
    }

    @Test
    public void aNewStoreAfterALostOneKeepsNoWordsUntilTheOwnerSettlesIt() throws Exception {
        Memory made = new Memory();
        assertFalse(new ShadowLog(made, true).choicesAreKnown());
        assertFalse("also when the app starts again", new ShadowLog(made, false).choicesAreKnown());
        new ShadowLog(made, true).startChoicesAgain();
        assertTrue(new ShadowLog(made, true).choicesAreKnown());
    }

    @Test
    public void aFullPhoneDoesNotMakeALostListLookKnown() throws Exception {
        Memory made = new Memory();
        made.full = true;
        assertFalse(new ShadowLog(made, true).choicesAreKnown());
        made.full = false;
        assertFalse(new ShadowLog(made, true).choicesAreKnown());
    }

    @Test
    public void aListThatIsStillThereCountsAlsoIfItWasThoughtLost() throws Exception {
        log.leaveOut("work", true, NOW);
        assertEquals(Collections.singletonList("work"), new ShadowLog(memory, true).leftOutApps());
    }

    @Test
    public void erasingAnAppBeforeTheFirstSaveStillWritesTheChoicesFirst() throws Exception {
        log.add(entry("a", "one", NOW));
        log.add(entry("b", "two", NOW));
        log.eraseApp("a");
        restart();
        assertTrue(log.choicesAreKnown());
        assertEquals(Collections.singletonList("two"), lines(log, NOW));
    }

    @Test
    public void aFullPhoneLosesNothingThatWasSavedAndGoesOnLater() throws Exception {
        log.add(entry("a", "saved", NOW));
        log.save();
        memory.full = true;
        log.add(entry("a", "waits", NOW + 1));
        try {
            log.save();
            fail("it was full");
        } catch (StoreException right) {
            assertTrue(log.hasUnsaved());
        }
        for (int i = 0; i < 1000; i++) {
            try {
                log.add(entry("a" + i, "too many", NOW + 2));
            } catch (StoreException full) {
                // Those are lost, and memory does not fill up instead.
            }
        }
        assertTrue(log.newestFirst(NOW).size() <= ShadowLog.LINES_A_PAGE);
        memory.full = false;
        log.save();
        restart();
        assertTrue(lines(log, NOW).containsAll(Arrays.asList("saved", "waits")));
    }

    @Test
    public void aDamagedPageIsCountedAndItsPlaceUsedAgainOnlyWhenNeeded() throws Exception {
        for (int i = 0; i < ShadowLog.LINES_A_PAGE * 3; i++) {
            log.add(entry("app" + i % 50, "line " + i, NOW));
        }
        log.save();
        memory.all.put("log.page.1", new byte[0]);
        restart();
        assertEquals(1, log.damagedPages());
        assertEquals(ShadowLog.LINES_A_PAGE * 2, log.newestFirst(NOW).size());
        for (int i = 0; i < ShadowLog.LINES_A_PAGE * ShadowLog.PAGES; i++) {
            log.add(entry("other" + i % 500, "line " + i, NOW));
        }
        assertEquals(0, log.damagedPages());
        log.save();
        restart();
        assertEquals("it is gone from the store too", 0, log.damagedPages());
    }

    /** Whatever is in the saved form, it is read or refused. It never throws anything else. */
    @Test
    public void damagedPagesAreReadOrRefused() throws Exception {
        for (int i = 0; i < 20; i++) {
            log.add(entry("app" + i, "line " + i, NOW));
        }
        log.leaveOut("x", true, NOW);
        log.save();
        byte[] page = memory.all.get("log.page.0");
        byte[] choices = memory.all.get(ShadowLog.CHOICES);
        Random random = new Random(7);
        int refused = 0;
        for (int round = 0; round < 5_000; round++) {
            memory.all.put("log.page.0", harm(page, random));
            memory.all.put(ShadowLog.CHOICES, harm(choices, random));
            ShadowLog read = new ShadowLog(memory);
            read.newestFirst(NOW);
            read.over();
            read.add(entry("a", "after", NOW));
            refused += read.damagedPages();
        }
        assertTrue("" + refused, refused > 1_000 && refused < 5_000);
    }

    private static byte[] harm(byte[] good, Random random) {
        byte[] bad = random.nextInt(4) == 0
                ? Arrays.copyOf(good, random.nextInt(good.length + 10)) : good.clone();
        for (int i = random.nextInt(4); i > 0 && bad.length > 0; i--) {
            bad[random.nextInt(bad.length)] = (byte) random.nextInt(256);
        }
        return bad;
    }

    /** Random and hostile notifications, all the way from the rules to the saved form and back. */
    @Test
    public void hostileNotificationsCannotBreakItOrGetPastItsLimits() throws Exception {
        Random random = new Random(11);
        NoticeSorter sorter = new NoticeSorter();
        for (int round = 0; round < 20_000; round++) {
            Notice notice = new Notice("app" + random.nextInt(5), "key" + random.nextInt(50),
                    NOW - random.nextInt(1000));
            notice.kind = Notice.Kind.values()[random.nextInt(12) == 0 ? random.nextInt(4) : 3];
            notice.category = random.nextBoolean() ? "msg" : words(random);
            notice.pack = random.nextBoolean() ? "" : "pack" + random.nextInt(5);
            notice.summary = random.nextInt(5) == 0;
            notice.lasting = random.nextInt(5) == 0;
            notice.secret = random.nextInt(10) == 0;
            notice.notUnderstood = random.nextInt(20) == 0;
            notice.title = words(random);
            notice.text = words(random);
            notice.chat = words(random);
            for (int i = random.nextInt(6); i > 0; i--) {
                notice.messages.add(new Notice.Message(words(random), words(random),
                        random.nextBoolean() ? NOW - random.nextInt(9999) : random.nextLong(),
                        random.nextInt(4) == 0));
            }
            boolean secret = notice.secret || notice.notUnderstood
                    || notice.kind != Notice.Kind.OTHER;
            for (LogEntry each : sorter.sort(notice, true, NOW)) {
                assertFalse(secret && each.hasWords());
                assertTrue(each.line.codePointCount(0, each.line.length()) <= LogEntry.LONGEST_LINE);
                assertFalse(each.line.contains("\n") || each.who.contains("\u202E"));
                log.add(each);
            }
            if (random.nextInt(500) == 0) {
                log.save();
                List<String> before = lines(log, NOW);
                restart();
                assertEquals(before, lines(log, NOW));
                assertEquals(0, log.damagedPages());
            }
        }
        Map<String, Integer> perApp = new TreeMap<>();
        log.newestFirst(NOW).forEach(each -> perApp.merge(each.app, 1, Integer::sum));
        perApp.values().forEach(many -> assertTrue(many <= ShadowLog.MOST_A_DAY));
        assertTrue(log.over() > 0);
    }

    private static String words(Random random) {
        String[] pieces = {"", "a", "code 482913", "\n", "\r\n", "\0", "\u202E", "\u200B", "😀",
                "\uD83D", "\uDE00", "\uFFFE", "\t", "”", "https://a.b/c", "字", "é", "\u2028", " "};
        StringBuilder words = new StringBuilder();
        for (int i = random.nextInt(12); i > 0; i--) {
            words.append(pieces[random.nextInt(pieces.length)]);
        }
        return random.nextInt(50) == 0 ? new String(new char[300]).replace("\0", words + "x")
                : words.toString();
    }
}
