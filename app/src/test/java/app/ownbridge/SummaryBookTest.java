// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/** What the Summary keeps, from a made-up notification to the lines on the page, also after a restart. */
public class SummaryBookTest {
    private static final long NOW = NoticeRulesTest.NOW;
    private static final long DAY = NoticeRules.DAY_MS;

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
    }

    private Memory memory;
    private SummaryBook book;
    private NoticeSorter sorter;

    @Before
    public void setUp() {
        memory = new Memory();
        restart();
    }

    private void restart() {
        book = new SummaryBook(memory);
        sorter = new NoticeSorter(new ClearPlan());
    }

    // ---- Made-up notifications ------------------------------------------------------------

    private static Notice whole(String app, String key, String category, String title, String text, long posted) {
        Notice notice = new Notice(app, key, posted);
        notice.category = category;
        notice.title = title;
        notice.text = text;
        return notice;
    }

    private static Notice chat(String app, String key, boolean group, Notice.Message... messages) {
        Notice notice = whole(app, key, "msg", "Anna", "newest", NOW);
        notice.group = group;
        notice.chat = group ? "Dads" : "";
        notice.chatId = Notice.chatIdOf(app, key + "@id");
        notice.messages.addAll(Arrays.asList(messages));
        return notice;
    }

    private static Notice.Message from(String sender, String text, long sent) {
        return new Notice.Message(sender, text, sent, false);
    }

    /** One line, for the tests of what is made of it. */
    static SummaryItem item(String app, String text, long number) {
        return NoticeRules.keep(whole(app, "key", "", "Title", text, NOW), GuardianRules.NONE, NOW)
                .items.get(0).numbered(number);
    }

    private void take(Notice notice) {
        take(notice, item -> true);
    }

    private void take(Notice notice, java.util.function.Predicate<SummaryItem> may) {
        NoticeRules.Kept kept = sorter.sort(notice, GuardianRules.NONE, NOW);
        book.take(kept, may);
    }

    private void seen(Notice notice) {
        sorter.gone(notice.key);
        book.seen(SummaryItem.placeOf(notice.app, notice.key));
    }

    private SummaryLines lines() {
        return book.lines(NOW, GuardianRules.NONE, OwnerLists.NONE);
    }

    private static List<String> texts(SummaryLines.Line line) {
        List<String> texts = new ArrayList<>();
        line.messages.forEach(each -> texts.add(each.text));
        return texts;
    }

    // ---- Groups and lines -----------------------------------------------------------------

    @Test
    public void plainRulesPlaceEachOfThem() {
        take(chat("chat", "anna", false, from("Anna", "Hi", NOW - 5)));
        take(chat("chat", "dads", true, from("Bob", "Pub?", NOW - 4)));
        take(whole("mail", "m1", "email", "Bank", "Statement", NOW - 3));
        take(whole("shop", "s1", "promo", "Shop", "Half price", NOW - 2));
        SummaryLines lines = lines();
        assertEquals("nothing chosen yet", 0, lines.forYou.size());
        assertEquals("the newest first", Arrays.asList("mail", "chat"),
                Arrays.asList(lines.peopleAndApps.get(0).app, lines.peopleAndApps.get(1).app));
        assertEquals(2, lines.peopleAndApps.size());
        assertEquals(Arrays.asList("shop", "chat"),
                Arrays.asList(lines.theRest.get(0).app, lines.theRest.get(1).app));
        assertEquals("Dads", lines.theRest.get(1).who);
        assertEquals("Bob", lines.theRest.get(1).newest().sender);
        assertEquals(4, lines.waiting());
        assertEquals(0, lines.seen.size());
    }

    @Test
    public void aChatIsOneLineWithAllOfItsMessagesInFull() {
        take(chat("chat", "anna", false, from("Anna", "One\nwith a second line", NOW - 9)));
        take(chat("chat", "anna", false, from("Anna", "One\nwith a second line", NOW - 9),
                from("Anna", "Two", NOW - 8)));
        assertEquals("its app posts the old ones again", 1, lines().peopleAndApps.size());
        SummaryLines.Line anna = lines().peopleAndApps.get(0);
        assertEquals(Arrays.asList("Two", "One\nwith a second line"), texts(anna));
        assertEquals(2, anna.fresh);
        assertEquals(1, lines().waiting());
    }

    @Test
    public void theFullestTextIsKept() {
        Notice mail = whole("mail", "m", "email", "Bob", "Lunch", NOW);
        mail.full = "Lunch\nShall we meet at one?";
        take(mail);
        assertEquals("Lunch\nShall we meet at one?", lines().peopleAndApps.get(0).newest().text);

        mail.full = "Lunch\nShall we meet at one?\nOr later?";
        take(mail); // The log's line stays the same, and there is more under it.
        assertEquals(Collections.singletonList("Lunch\nShall we meet at one?\nOr later?"),
                texts(lines().peopleAndApps.get(0)));
    }

    /** The same first line is not enough: the one before would go unseen. */
    @Test
    public void aNewerOneTakesThePlaceOnlyIfAllLinesOfTheOldOneAreInIt() {
        Notice bank = whole("bank", "b", "", "Bank", "Payment", NOW);
        bank.full = "Payment\n50 euro to X";
        take(bank);
        bank.full = "Payment\n900 euro to Y";
        take(bank);
        assertEquals(2, lines().peopleAndApps.get(0).fresh);
        bank.full = "Payment\n900 euro to Y\n50 euro to X\nThat is all";
        take(bank);
        assertEquals("one of the two it stands for", 2, lines().peopleAndApps.get(0).fresh);

        Notice photo = whole("photo", "p", "", "Camera", "Look", NOW);
        photo.more = true;
        take(photo);
        photo.more = false;
        take(photo);
        assertTrue("that there was a picture is not lost", lines().peopleAndApps.stream()
                .filter(line -> line.app.equals("photo")).anyMatch(line -> line.messages.stream().anyMatch(each -> each.cut)));
    }

    @Test
    public void whatHasNoWordsStaysWhenItIsTidied() {
        Notice play = whole("play", "p", "", "", "", NOW);
        play.secret = true;
        take(play);
        Notice other = whole("play", "q", "", "", "", NOW);
        other.secret = true;
        take(other);
        book.later(Collections.singletonList(book.newestFirst(NOW, null).get(0).mark), NOW + DAY / 24);
        take(chat("chat", "anna", false, from("Anna", "Hi", NOW - 5), from("Anna", "Your login code is 482913", NOW - 4)));
        assertEquals(4, book.newestFirst(NOW, null).size());
        book.tidy(NOW, GuardianRules.NONE, 0);
        List<SummaryItem> left = book.newestFirst(NOW, null);
        assertEquals("it can have been cleared from the screen, and is nowhere else then", 4, left.size());
    }

    /** Nobody sees on the screen what was cleared, so what does not fit in a busy chat counts as missed. */
    @Test
    public void whatIsPushedOutOfABusyChatIsMissedOnlyIfItWasCleared() {
        for (boolean clears : new boolean[] {false, true}) {
            for (int i = 0; i <= SummaryBook.MOST_IN_A_CHAT; i++) {
                book.take(sorter.sort(chat("chat" + clears, "anna", true, from("Anna", "m" + i, NOW - 500 + i)),
                        GuardianRules.NONE, NOW), clears, item -> true);
            }
            assertEquals(clears, book.mayMissSome());
        }
    }

    @Test
    public void whatIsGoingOnAndCallsAndAlarmsAreNotInIt() {
        Notice music = whole("music", "m", "transport", "Song", "Band", NOW);
        music.lasting = true;
        take(music);
        for (Notice.Kind kind : new Notice.Kind[] {Notice.Kind.CALL, Notice.Kind.MISSED_CALL, Notice.Kind.ALARM}) {
            Notice call = whole("phone", "" + kind, "call", "Anna", "Calling", NOW);
            call.kind = kind;
            take(call);
        }
        assertEquals(0, lines().waiting());
        Notice odd = chat("chat", "anna", false, from("Anna", "Hi", NOW));
        odd.lasting = true;
        take(odd);
        assertEquals("a message always is", 1, lines().waiting());
    }

    // ---- Login codes and secrets ----------------------------------------------------------

    @Test
    public void aLoginCodeKeepsNoWordsWhereverItStands() {
        take(whole("bank", "b1", "", "Bank", "Your code is 482913", NOW));
        Notice deep = whole("bank", "b2", "", "Bank", "Hello", NOW);
        deep.full = "Hello\nDear customer\nYour login code is 482913";
        take(deep);
        take(chat("chat", "x", false, from("Anna", "Look\nthe password is\nab12cd", NOW)));
        assertEquals("the bank is one line", 2, lines().waiting());
        assertEquals(2, line("bank").fresh);
        assertEquals(1, line("chat").fresh);
        for (SummaryLines.Line line : lines().peopleAndApps) {
            for (SummaryItem each : line.messages) {
                assertEquals(LogEntry.Withheld.CODE, each.withheld);
                assertEquals("", each.text + each.who + each.sender);
            }
        }
    }

    private SummaryLines.Line line(String app) {
        List<SummaryLines.Line> all = new ArrayList<>(lines().peopleAndApps);
        all.addAll(lines().reminders);
        return all.stream().filter(each -> each.app.equals(app)).findFirst()
                .orElseThrow(() -> new AssertionError("no line of " + app));
    }

    @Test
    public void withoutRulesAndForASecretNoWordsAreKept() {
        Notice secret = whole("app", "s", "", "Title", "Words", NOW);
        secret.secret = true;
        take(secret);
        assertEquals("", line("app").newest().text);
        NoticeRules.Kept kept = NoticeRules.keep(chat("chat", "x", false, from("Anna", "Hi", NOW)), null, NOW);
        assertEquals("", kept.items.get(0).text + kept.items.get(0).who);
        assertEquals(LogEntry.Withheld.CHOICES_UNREADABLE, kept.items.get(0).withheld);
    }

    // ---- Repeats and changes --------------------------------------------------------------

    @Test
    public void aRepeatCostsNothing() throws Exception {
        Notice notice = whole("app", "k", "", "Title", "Words", NOW);
        take(notice);
        book.save();
        int changes = book.changes();
        for (int i = 1; i < 100; i++) {
            take(whole("app", "k", "", "Title", "Words", NOW + i));
        }
        assertEquals(changes, book.changes());
        assertFalse(book.hasUnsaved());
        assertEquals(1, lines().peopleAndApps.get(0).messages.size());
    }

    @Test
    public void nothingIsLostWhenAnAppChangesItsWords() {
        take(whole("app", "k", "", "Title", "First", NOW));
        take(whole("app", "k", "", "Title", "Second", NOW + 1));
        assertEquals(Arrays.asList("Second", "First"), texts(line("app")));
    }

    @Test
    public void anEditedMessageStandsBesideTheOldOne() {
        take(chat("chat", "a", false, from("Anna", "At one", NOW - 5)));
        take(chat("chat", "a", false, from("Anna", "At two", NOW - 5)));
        take(chat("chat", "a", false, from("Anna", "At two\nand bring Bob", NOW - 5)));
        assertEquals(new HashSet<>(Arrays.asList("At one", "At two", "At two\nand bring Bob")),
                new HashSet<>(texts(line("chat"))));
    }

    @Test
    public void whatTheOwnerWroteIsKeptAndNotNew() {
        take(chat("chat", "a", false, from("Anna", "Hi", NOW - 5),
                new Notice.Message("", "On my way", NOW - 4, true)));
        assertEquals(1, line("chat").fresh);
        assertEquals(2, line("chat").messages.size());
        assertTrue(line("chat").newest().own);
    }

    // ---- Seen -----------------------------------------------------------------------------

    @Test
    public void whatIsSeenMovesAndANewMessageBringsTheChatBack() {
        Notice anna = chat("chat", "a", false, from("Anna", "One", NOW - 5));
        take(anna);
        take(chat("chat", "b", false, from("Bob", "Hi", NOW - 5)));
        seen(anna);
        assertEquals(1, lines().waiting());
        assertEquals(1, lines().seen.size());
        take(chat("chat", "a", false, from("Anna", "One", NOW - 5), from("Anna", "Two", NOW - 1)));
        assertEquals("the old one stays seen", 1, lines().peopleAndApps.get(0).fresh);
        assertEquals(Arrays.asList("Two", "One"), texts(lines().peopleAndApps.get(0)));
        assertEquals(0, lines().seen.size());
    }

    @Test
    public void seenOrNotIsStillKnownAfterARestart() throws Exception {
        Notice anna = chat("chat", "a", false, from("Anna", "One", NOW - 5));
        take(anna);
        take(chat("chat", "b", false, from("Bob", "Hi", NOW - 5)));
        seen(anna);
        book.save();
        restart();
        assertEquals("what is not showing any more is not seen by that", 1, lines().waiting());
        assertEquals(1, lines().seen.size());
        take(anna);
        assertEquals("an old message that comes again", 1, lines().seen.size());
    }

    @Test
    public void aMessagePostedAgainInAnotherPlaceGoesWithThatOne() {
        Notice first = chat("chat", "a", false, from("Anna", "One", NOW - 5));
        take(first);
        Notice second = new Notice("chat", "a2", NOW);
        second.category = "msg";
        second.title = "Anna";
        second.chatId = first.chatId;
        second.messages.addAll(first.messages);
        take(second);
        seen(first); // The app took the old one back after it posted the new one.
        assertEquals(1, lines().waiting());
        seen(second);
        assertEquals(0, lines().waiting());
    }

    @Test
    public void theSameWordsAfterItWasSeenAreNew() {
        take(whole("bell", "k", "", "Door", "Somebody rang", NOW - 100));
        seen(whole("bell", "k", "", "", "", 0));
        take(whole("bell", "k", "", "Door", "Somebody rang", NOW));
        assertEquals(1, line("bell").fresh);
        assertEquals(2, line("bell").messages.size());
    }

    /** Its app gives no time, so the words are all there is to tell one message from another. */
    @Test
    public void theSameWordsWithoutATimeAreNewOnceTheOldOnesWereSeen() throws Exception {
        for (String sender : new String[] {"Anna", ""}) { // Without a name it is how Android hides words from us.
            setUp();
            Notice first = chat("chat", "a", false, from(sender, "Call me", 0));
            take(first);
            take(first);
            assertEquals(1, line("chat").messages.size());
            seen(first);
            book.save();
            restart();
            Notice next = chat("chat", "a", false, from(sender, "Call me", 0));
            Notice later = new Notice(next.app, next.key, NOW + DAY);
            later.category = "msg";
            later.title = "Anna";
            later.chatId = next.chatId;
            later.messages.addAll(next.messages);
            take(later);
            take(later);
            assertEquals("sender " + sender, 1, line("chat").fresh);
            assertEquals(2, line("chat").messages.size());
        }
    }

    @Test
    public void oldMessagesWithoutATimeInAChatThatComesBackStaySeen() {
        Notice first = chat("chat", "a", false, from("Anna", "One", 0));
        take(first);
        seen(first);
        take(chat("chat", "a", false, from("Anna", "One", 0), from("Anna", "Two", 0)));
        assertEquals(1, line("chat").fresh);
        Notice late = chat("chat", "b", false, from("Bob", "Hi", 0));
        take(late);
        seen(late);
        late.late = true;
        take(late);
        assertEquals("found on waking, it can be the old one", 1, lines().seen.size());
        Notice later = new Notice(late.app, late.key, NOW + DAY);
        later.category = "msg";
        later.chatId = late.chatId;
        later.late = true;
        later.messages.addAll(late.messages);
        sorter.gone(late.key);
        take(later);
        assertEquals("but not if it was posted later", 0, lines().seen.size());
    }

    /** One that was missed gives a doubt for a week, however much a busy group still pushes out. */
    @Test
    public void theDoubtEndsAlsoWithABusyGroup() throws Exception {
        book.countOver(1, NOW);
        for (int day = 0; day < 9; day++) {
            long now = NOW + day * DAY;
            for (int i = 0; i < 250; i++) {
                Notice dads = chat("chat", "a", true, from("Bob", "Day " + day + " number " + i, now - 1000 + i));
                book.take(NoticeRules.keep(dads, GuardianRules.NONE, now), item -> true);
            }
            book.tidy(now, null, 0);
            book.save();
            restart();
            assertEquals("day " + day, day <= 7, book.mayMissSome());
            assertTrue(book.over() > 0);
        }
    }

    @Test
    public void aSecondLoginCodeIsShownAlsoAfterErasing() throws Exception {
        take(whole("bank", "k", "", "Bank", "Your code is 482913", NOW - 600_000));
        book.erase();
        take(whole("bank", "k", "", "Bank", "Your code is 482913", NOW - 599_000));
        assertEquals("the same one", 0, lines().waiting());
        take(whole("bank", "k", "", "Bank", "Your code is 771204", NOW));
        assertEquals(1, lines().waiting());
    }

    @Test
    public void aSecondLoginCodeInTheSamePlaceHasItsOwnTime() {
        take(whole("bank", "k", "", "Bank", "Your code is 482913", NOW - 3_600_000));
        take(whole("bank", "k", "", "Bank", "Your code is 771204", NOW));
        assertEquals(NOW, line("bank").newest().sent);
        assertEquals(1, line("bank").messages.size());
    }

    @Test
    public void aBlankLongTextDoesNotHideTheRealOne() {
        Notice notice = whole("app", "k", "", "Title", "Hi", NOW);
        notice.full = "\n\n\n \u200B\u200B\u200B\n\n";
        take(notice);
        assertEquals("Hi", line("app").newest().text);
    }

    // ---- Erasing and leaving out ------------------------------------------------------------

    @Test
    public void whatWasErasedDoesNotComeBackFromTheScreen() throws Exception {
        Notice anna = chat("chat", "a", false, from("Anna", "One", NOW - 5));
        Notice app = whole("app", "k", "", "Title", "Words", NOW - 5);
        take(anna);
        take(app);
        book.save();
        book.erase();
        assertTrue(memory.all.isEmpty());
        assertEquals(0, lines().waiting());
        take(anna);
        take(app);
        take(whole("app", "k", "", "Title", "Words", NOW));
        assertEquals(0, lines().waiting());
        assertFalse(book.hasUnsaved());

        List<Long> marks = book.marks();
        restart();
        book.rememberMarks(marks);
        take(anna);
        assertEquals("nor in the store that takes its place", 0, lines().waiting());
    }

    @Test
    public void whatMayNotComeInStaysOutLaterToo() {
        Notice anna = chat("chat", "a", false, from("Anna", "One", NOW - 5));
        take(anna, item -> false);
        take(anna);
        assertEquals(0, lines().waiting());
    }

    @Test
    public void anAppThatIsLeftOutLeavesNothing() throws Exception {
        take(whole("app", "k", "", "Title", "Secret words", NOW));
        take(whole("other", "k", "", "Title", "Words", NOW));
        book.save();
        GuardianRules rules = GuardianRules.NONE.withLeftOut("app", true, NOW);
        assertEquals("not shown, also before it is erased", 1, book.lines(NOW, rules, OwnerLists.NONE).waiting());
        book.eraseApp("app");
        restart();
        assertEquals("other", lines().peopleAndApps.get(0).app);
        assertEquals(1, lines().waiting());

        memory.all.put("summary.page.7", new byte[] {9});
        restart();
        try {
            book.eraseApp("other");
            fail("a part that does not open may hold it");
        } catch (StoreException expected) {
            assertEquals(0, lines().waiting());
        }
    }

    @Test
    public void newWordsUnderTheSameFirstLineComeInAlsoAfterErasing() throws Exception {
        Notice mail = whole("mail", "k", "email", "Inbox", "New mail", NOW);
        mail.full = "New mail\nFrom Bob";
        take(mail);
        book.erase();
        take(mail);
        assertEquals(0, lines().waiting());
        mail.full = "New mail\nFrom Bob\nFrom Eve";
        take(mail);
        assertEquals("New mail\nFrom Bob\nFrom Eve", line("mail").newest().text);
    }

    /** A page that would not open for a moment, while the same message came again. */
    @Test
    public void aSecondCopyGoesWithTheFirst() throws Exception {
        Notice anna = chat("chat", "a", false, from("Anna", "One", NOW - 5));
        take(anna);
        seen(anna);
        book.save();
        byte[] page = memory.all.remove("summary.page.0");
        memory.all.put("summary.page.0", new byte[] {9});
        restart();
        take(anna);
        book.save();
        memory.all.put("summary.page.0", page);
        restart();
        assertEquals(0, lines().waiting());
        assertEquals(1, line(lines().seen, "chat").messages.size());
        book.eraseApp("chat");
        assertTrue(memory.all.keySet().toString(), memory.all.isEmpty());
    }

    private static SummaryLines.Line line(List<SummaryLines.Line> lines, String app) {
        return lines.stream().filter(each -> each.app.equals(app)).findFirst().get();
    }

    @Test
    public void tidyingRemovesWhatShouldHaveBeenGone() {
        take(whole("work", "k1", "", "Title", "Left out", NOW));
        take(whole("app", "k2", "", "Title", "Stays", NOW));
        book.tidy(NOW, GuardianRules.NONE, NOW);
        assertEquals(2, lines().waiting());
        book.tidy(NOW, leftOut("work"), 0);
        assertEquals("Stays", line("app").newest().text);
        assertEquals(1, lines().waiting());
        book.tidy(NOW + 1, null, NOW + 1);
        assertEquals("an older version erased the log", 0, lines().waiting());
    }

    private static GuardianRules leftOut(String app) {
        try {
            return GuardianRules.NONE.withLeftOut(app, true, NOW);
        } catch (Exception impossible) {
            throw new AssertionError(impossible);
        }
    }

    // ---- Limits ---------------------------------------------------------------------------

    private static String long1(int signs) {
        return String.join("", Collections.nCopies(signs / 8, "\u6F22word 1 "));
    }

    @Test
    public void ofAChatTheNewestAreKeptAndTheRestCounted() {
        for (int i = 0; i < SummaryBook.MOST_IN_A_CHAT + 30; i++) {
            take(chat("chat", "a", true, from("Bob", "Message " + i, NOW - 1000 + i)));
        }
        SummaryLines.Line dads = lines().theRest.get(0);
        assertEquals(SummaryBook.MOST_IN_A_CHAT, dads.messages.size());
        assertEquals("Message " + (SummaryBook.MOST_IN_A_CHAT + 29), dads.newest().text);
        assertEquals(30, book.over());
        assertFalse("the chat is still there", book.mayMissSome());
        take(chat("chat", "a", true, from("Bob", "Message 0", NOW - 1000)));
        assertEquals("one that was given up does not come back", 30, book.over());
    }

    @Test
    public void oneAppCannotPushOutTheOthers() throws Exception {
        take(chat("chat", "a", false, from("Anna", "Important", NOW - 5)));
        for (int i = 0; i < 1500; i++) {
            take(whole("noise", "k" + i, "", "Title " + i, long1(1900) + i, NOW + i));
            if (i % 50 == 0) {
                book.save();
            }
        }
        book.save();
        restart();
        assertEquals("Important", line("chat").newest().text);
        assertTrue(book.over() > 0);
        assertTrue("nobody has seen those", book.mayMissSome());
        assertTrue(size() <= SummaryBook.MOST_BYTES_OF_ONE_APP + 1000);
    }

    @Test
    public void theWholeStaysWithinItsSizeAndWhatWasSeenGoesFirst() throws Exception {
        take(whole("first", "k", "", "Title", "Not seen", NOW - 5));
        for (int app = 0; app < 12; app++) {
            for (int i = 0; i < 200; i++) {
                Notice each = whole("app" + app, "k" + i, "", "Title", long1(1900) + i, NOW + i);
                take(each);
                seen(each);
            }
            book.save();
        }
        assertTrue(size() <= SummaryBook.MOST_BYTES);
        assertEquals("the oldest of all, but not seen", "Not seen", line("first").newest().text);
        assertFalse("only what was seen had to go", book.mayMissSome());
        restart();
        assertEquals(1, lines().waiting());
        assertEquals(0, book.damagedPages());
        for (byte[] page : memory.all.values()) {
            assertTrue("a page is " + page.length, page.length < SummaryBook.BYTES_A_PAGE + 16 * 1024);
        }
    }

    private long size() {
        return memory.all.values().stream().mapToLong(each -> each.length).sum();
    }

    @Test
    public void aVeryLongMessageSaysThatItIsCut() {
        take(whole("app", "k", "", "Title", long1(4000), NOW));
        assertTrue(line("app").newest().cut);
        assertTrue(line("app").newest().text.codePointCount(0, line("app").newest().text.length())
                <= SummaryItem.LONGEST_TEXT);
        Notice.Message cut = new Notice.Message("Anna", "Start", NOW, false, true);
        take(chat("chat", "a", false, cut));
        assertTrue(line("chat").newest().cut);
    }

    // ---- Time -----------------------------------------------------------------------------

    @Test
    public void afterAWeekItIsGone() throws Exception {
        take(whole("app", "k", "", "Title", "Words", NOW));
        book.countOver(3, NOW);
        book.save();
        long later = NOW + 7 * DAY + 1;
        assertEquals("not shown, also before it is removed", 0,
                book.lines(later, GuardianRules.NONE, OwnerLists.NONE).waiting());
        book.tidy(NOW + 6 * DAY, null, 0);
        assertEquals(1, lines().waiting());
        book.tidy(1000, null, 0);
        assertEquals("a clock that is wrong decides nothing", 1, lines().waiting());
        book.tidy(later, null, 0);
        book.save();
        assertTrue(memory.all.isEmpty());
        assertEquals(0, book.over());
    }

    @Test
    public void whatCameFromTheFutureDoesNotStayForYears() {
        NoticeRules.Kept kept = NoticeRules.keep(whole("app", "k", "", "T", "Words", NOW + 900 * DAY),
                GuardianRules.NONE, NOW + 900 * DAY);
        book.take(kept, item -> true);
        book.tidy(NOW, null, 0);
        assertEquals(1, lines().waiting());
        book.tidy(NOW + 8 * DAY, null, 0);
        assertEquals(0, lines().waiting());
    }

    // ---- Done and opened ------------------------------------------------------------------

    /** A notification that stays on the screen, and is posted again at this time. */
    private void motion(long posted) {
        takeAt(whole("monitor", "m", "", "Camera", "Motion detected", posted), posted);
    }

    private long takeAt(Notice notice, long now) {
        return book.take(sorter.sort(notice, GuardianRules.NONE, now), item -> true);
    }

    private static Notice.Message untimed(String text) {
        return new Notice.Message("Anna", text, 0, false);
    }

    @Test
    public void doneTakesOnlyWhatWasOnThePageAndUndoBringsItBack() throws Exception {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9), from("Anna", "Two", NOW - 8)));
        SummaryLines.Line shown = line("chat");
        take(chat("chat", "anna", false, from("Anna", "Two", NOW - 8), from("Anna", "Three", NOW - 7)));
        List<Long> gone = book.done(shown.waiting(), NOW);
        assertEquals(2, gone.size());
        assertEquals("the one that came in meanwhile is new", 1, line("chat").fresh);
        assertEquals("Three", line("chat").newest().text);
        assertEquals("twice does nothing", 0, book.done(shown.waiting(), NOW + 1).size());

        seen(chat("chat", "anna", false)); // Its notification is swiped away meanwhile.
        assertEquals(1, lines().seen.size());
        book.save();
        restart();
        assertEquals(gone.size(), lines().seen.get(0).lastDone().size());
        book.notDone(lines().seen.get(0).lastDone());
        assertEquals("new again, and Three stays seen", 2, line("chat").fresh);
        assertEquals(0, line("chat").lastDone().size());
    }

    @Test
    public void notDoneTakesBackOnlyTheLastTime() {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9)));
        book.done(line("chat").waiting(), NOW);
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9), from("Anna", "Two", NOW - 8)));
        assertEquals(1, line("chat").fresh);
        book.done(line("chat").waiting(), NOW + 5);
        book.notDone(lines().seen.get(0).lastDone());
        assertEquals(1, line("chat").fresh);
        assertEquals("Two", line("chat").front().text);
    }

    /** An app with one line for all: what is done stands behind what is new, and does not lead it. */
    @Test
    public void whatIsDoneDoesNotStandInFront() {
        take(whole("bank", "a", "", "Bank", "Payment failed", NOW - 9));
        take(whole("bank", "b", "", "Bank", "New offer", NOW - 8));
        book.done(Collections.singletonList(line("bank").newest().mark), NOW);
        assertEquals("Payment failed", line("bank").front().text);
        assertEquals(1, line("bank").fresh);
    }

    @Test
    public void theSameWordsAfterAPauseAreNewAlsoIfTheOldOnesWereDoneOrOpened() {
        for (boolean opened : new boolean[] {false, true}) {
            setUp();
            motion(NOW);
            if (opened) {
                book.opened(line("monitor").waiting());
            } else {
                book.done(line("monitor").waiting(), NOW + 1_000);
            }
            motion(NOW + 20_000);
            assertEquals("so soon it is the same", 1, lines().seen.size());
            motion(NOW + 80_000);
            assertEquals("opened " + opened, 1, line("monitor").fresh);
            assertEquals(0, lines().seen.size());
        }
    }

    @Test
    public void anAppThatPostsTheSameAllTheTimeDoesNotComeBack() {
        motion(NOW);
        book.done(line("monitor").waiting(), NOW + 500);
        for (int i = 1; i <= 300; i++) {
            motion(NOW + i * 1_000L);
            assertEquals("after " + i + " seconds", 1, lines().seen.size());
        }
        assertEquals(1, lines().seen.get(0).messages.size());
    }

    @Test
    public void theSameMessageWithoutATimeIsNewAfterAPause() {
        Notice first = new Notice("chat", "anna", NOW);
        Notice soon = new Notice("chat", "anna", NOW + 10_000);
        Notice later = new Notice("chat", "anna", NOW + 90_000);
        for (Notice each : Arrays.asList(first, soon, later)) {
            each.category = "msg";
            each.title = "Anna";
            each.messages.add(untimed("Call me"));
        }
        takeAt(first, NOW);
        book.done(line("chat").waiting(), NOW + 1);
        takeAt(soon, NOW + 10_000);
        assertEquals(1, lines().seen.size());
        takeAt(later, NOW + 90_000);
        assertEquals(1, line("chat").fresh);
    }

    @Test
    public void afterARestartWhatWasDoneDoesNotComeBackFromTheScreen() throws Exception {
        motion(NOW);
        book.done(line("monitor").waiting(), NOW + 30_000);
        book.save();
        restart();
        Notice still = whole("monitor", "m", "", "Camera", "Motion detected", NOW + 20_000);
        still.late = true;
        takeAt(still, NOW + 40_000);
        assertEquals("it was posted before Done", 1, lines().seen.size());
        restart();
        Notice again = whole("monitor", "m", "", "Camera", "Motion detected", NOW + 35_000);
        again.late = true;
        takeAt(again, NOW + 40_000);
        assertEquals("it was posted after Done", 1, line("monitor").fresh);
    }

    /** What is still on the screen does not come back, but the same thing happening again later is news. */
    @Test
    public void afterErasingTheSameWordsAreNewOnlyAfterAPause() throws Exception {
        motion(NOW);
        book.erase();
        motion(NOW + 20_000);
        assertEquals(0, lines().waiting());
        motion(NOW + 90_000);
        assertEquals(1, line("monitor").fresh);
    }

    @Test
    public void doneHoldsAfterARestartAlsoIfItsAppKeepsPosting() throws Exception {
        motion(NOW);
        book.done(line("monitor").waiting(), NOW + 30_000);
        book.save();
        restart();
        Notice still = whole("monitor", "m", "", "Camera", "Motion detected", NOW + 29_000);
        still.late = true;
        takeAt(still, NOW + 40_000);
        for (int i = 41; i < 200; i++) {
            motion(NOW + i * 1_000L);
            assertEquals(0, lines().waiting());
        }
    }

    /** The link of a notification belongs to the message that stands for it. */
    @Test
    public void takingSaysWhichLineStandsForIt() {
        long first = takeAt(whole("monitor", "m", "", "Camera", "Motion detected", NOW), NOW);
        assertEquals(line("monitor").newest().mark, first);
        assertEquals("posted again", first,
                takeAt(whole("monitor", "m", "", "Camera", "Motion detected", NOW + 5), NOW + 5));
        book.done(Collections.singletonList(first), NOW + 6);
        assertEquals("and after Done", first,
                takeAt(whole("monitor", "m", "", "Camera", "Motion detected", NOW + 7), NOW + 7));
        Notice other = whole("other", "o", "", "O", "Words", NOW);
        assertEquals("one that may not come in", 0,
                book.take(sorter.sort(other, GuardianRules.NONE, NOW), item -> false));
    }

    // ---- Later ----------------------------------------------------------------------------

    private static final long HOUR = SummaryBook.HOUR_MS;

    @Test
    public void laterIsOutOfTheWayAndComesBackWhenItIsDue() throws Exception {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9), from("Anna", "Two", NOW - 8)));
        SummaryLines.Line shown = line("chat");
        take(chat("chat", "anna", false, from("Anna", "Three", NOW - 7)));
        assertEquals(2, book.later(shown.atHand(), NOW + HOUR).size());
        assertEquals("the one that came in meanwhile is new", 1, line("chat").fresh);
        assertEquals("and the others are not lost", 2, line("chat").later().size());
        assertEquals("with something new, the rest is left alone", 1, line("chat").atHand().size());
        book.done(line("chat").atHand(), NOW);
        assertEquals(0, lines().waiting());
        assertEquals(1, lines().later.size());
        assertEquals(NOW + HOUR, lines().later.get(0).remindAt());
        assertEquals(0, lines().seen.size());

        book.save();
        restart();
        assertEquals(NOW + HOUR, book.nextReminder());
        int changes = book.changes();
        assertEquals("not yet", 0, book.due(NOW + HOUR - 1).size());
        assertEquals(changes, book.changes());
        Map<Long, List<Long>> due = book.due(NOW + HOUR);
        assertEquals("one reminder", Collections.singleton(NOW + HOUR), due.keySet());
        assertEquals(2, due.get(NOW + HOUR).size());
        assertTrue("the count has to be made again", book.changes() > changes);
        assertEquals("what was done stays done", 2, line("chat").fresh);
        assertEquals(0, book.nextReminder());
        assertEquals("once", 0, book.due(NOW + HOUR).size());
    }

    @Test
    public void onlyTheOwnerEndsAReminder() {
        Notice anna = chat("chat", "anna", false, from("Anna", "One", NOW - 9));
        take(anna);
        List<Long> marks = book.later(line("chat").waiting(), NOW + HOUR);
        seen(anna);
        book.opened(marks);
        assertEquals("swiped away and opened", 1, lines().later.size());
        assertEquals("a time in its place", 1, book.later(marks, NOW + 4 * HOUR).size());
        assertEquals(NOW + 4 * HOUR, book.nextReminder());
        book.notLater(marks);
        assertEquals(1, line("chat").fresh);
        assertEquals(0, book.nextReminder());

        book.later(marks, NOW + HOUR);
        assertEquals(1, book.done(marks, NOW).size());
        assertEquals(1, lines().seen.size());
        assertEquals(0, book.nextReminder());
        book.notDone(marks);
        assertEquals("new, and not later", 1, line("chat").fresh);
    }

    @Test
    public void whatCameBackIsAReminderUntilTheOwnerDealsWithItAndUndoMakesItOneAgain() throws Exception {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9)));
        List<Long> marks = book.later(line("chat").waiting(), NOW + HOUR);
        assertEquals(0, lines().reminders.size());
        book.due(NOW + HOUR + 5_000);
        book.save();
        restart();
        SummaryItem item = lines().reminders.get(0).front();
        assertEquals("when it was due", NOW + HOUR, item.backFor);
        assertEquals("when it came", NOW + HOUR + 5_000, item.backAt);
        assertEquals("only there", 1, lines().waiting());

        book.done(marks, NOW);
        assertEquals(0, lines().reminders.size());
        book.notDone(marks);
        assertEquals("Undo of Done", 1, lines().reminders.size());
        book.opened(marks);
        assertEquals(1, lines().seen.size());
        book.notOpened(marks);
        assertEquals("Undo of Open", 1, lines().reminders.size());
        book.later(marks, NOW + 4 * HOUR);
        assertEquals(1, lines().later.size());
        book.notLater(marks);
        assertEquals("Undo of another time", NOW + HOUR, lines().reminders.get(0).front().backFor);
        book.later(marks, NOW + 4 * HOUR);
        book.due(NOW + 4 * HOUR);
        assertEquals("the last one counts", NOW + 4 * HOUR, lines().reminders.get(0).front().backFor);
    }

    /** Its notification can still be on the screen, or one with its name can come after it. */
    @Test
    public void swipingANotificationAwayDoesNotEndAReminderThatCame() {
        Notice one = chat("chat", "anna", false, from("Anna", "One", NOW - 9));
        take(one);
        book.later(line("chat").waiting(), NOW + HOUR);
        book.due(NOW + HOUR);
        seen(one);
        assertEquals("One", lines().reminders.get(0).front().text);

        Notice two = chat("chat", "anna", false, from("Anna", "Two", NOW + HOUR + 9));
        take(two);
        assertEquals(1, lines().peopleAndApps.size());
        seen(two);
        assertEquals("One", lines().reminders.get(0).front().text);
        assertEquals("what else was new is seen", 1, lines().waiting());
    }

    /** An app that gives no times. The second time must be seen, and the reminder is about the first. */
    @Test
    public void theSameWordsSentAgainAreNewBesideAReminderThatCame() {
        Notice first = chat("chat", "a", false, from("Anna", "Call me", 0));
        take(first);
        book.later(line("chat").waiting(), NOW + HOUR);
        book.due(NOW + HOUR);
        seen(first);
        Notice again = new Notice(first.app, first.key, NOW + 5 * HOUR);
        again.category = "msg";
        again.title = "Anna";
        again.chatId = first.chatId;
        again.messages.addAll(first.messages);
        take(again);
        assertEquals(1, lines().reminders.size());
        assertEquals(1, lines().peopleAndApps.size());
        take(again);
        assertEquals("and that is one", 2, lines().waiting());
    }

    /** Undo on a line that was in Later: it goes back there, and does not become new. */
    @Test
    public void undoPutsWhatWasInLaterBackThereForTheSameTime() {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9)));
        List<Long> marks = book.later(line("chat").waiting(), NOW + HOUR);
        for (ActedLines.What what : new ActedLines.What[] {ActedLines.What.DONE, ActedLines.What.LATER}) {
            ActedLines acted = new ActedLines();
            acted.add(what, marks, lines());
            if (what == ActedLines.What.DONE) {
                book.done(marks, NOW);
            } else {
                book.later(marks, NOW + 4 * HOUR);
            }
            acted.in(SummaryLines.Part.LATER, lines()).get(0).acted.undo(book);
            assertEquals(1, lines().later.size());
            assertEquals(NOW + HOUR, book.nextReminder());
        }
        book.notLater(marks);
        ActedLines acted = new ActedLines();
        acted.add(ActedLines.What.LATER, marks, lines());
        book.later(marks, NOW + HOUR);
        acted.in(SummaryLines.Part.PEOPLE, lines()).get(0).acted.undo(book);
        assertEquals("it was new before", 1, line("chat").fresh);
    }

    /** An app that puts more under its words takes the place of the old one, and must not hide the reminder. */
    @Test
    public void whatTakesThePlaceOfAReminderIsOneToo() {
        take(whole("post", "p", "", "Parcel", "On its way", NOW - 9));
        book.later(line("post").waiting(), NOW + HOUR);
        book.due(NOW + HOUR);
        take(whole("post", "p", "", "Parcel", "On its way\nAt four", NOW + HOUR + 9));
        assertEquals(1, lines().waiting());
        assertEquals("On its way\nAt four", lines().reminders.get(0).front().text);
        assertEquals(NOW + HOUR, lines().reminders.get(0).front().backFor);
    }

    @Test
    public void onlyWhatWasSeenComesBackByUndoOfOpenAndNeverTheOwnersOwnWords() {
        Notice anna = chat("chat", "anna", false, from("Anna", "One", NOW - 9));
        anna.messages.add(new Notice.Message("", "Mine", NOW - 8, true));
        take(anna);
        List<Long> all = book.marks();
        book.done(line("chat").waiting(), NOW);
        book.notOpened(all);
        assertEquals("what was done stays done", 0, lines().waiting());
        book.notDone(all);
        seen(anna);
        book.notOpened(all);
        assertEquals(1, line("chat").fresh);
        assertEquals("One", line("chat").messages.stream().filter(SummaryItem::waits).findFirst().get().text);
    }

    /** The baby monitor, while somebody else puts the baby to sleep. */
    @Test
    public void theSameWordsAreNotNewWhileTheyAreInLater() throws Exception {
        motion(NOW);
        book.later(line("monitor").waiting(), NOW + HOUR);
        for (int i = 1; i < 50; i++) {
            motion(NOW + i * 61_000L);
            assertEquals("after " + i + " minutes", 0, lines().waiting());
            if (i == 20) {
                book.save();
                restart();
            }
        }
        assertEquals(1, lines().later.get(0).messages.size());
        assertEquals(1, book.due(NOW + HOUR).size());
        assertEquals(1, line("monitor").fresh);

        take(whole("monitor", "m", "", "Camera", "Battery low", NOW + HOUR));
        assertEquals("other words are new", 1, lines().peopleAndApps.size());
        assertEquals("and the reminder stands by itself", 1, lines().reminders.size());
    }

    @Test
    public void whatOnlyBeginsTheSameIsNewWhileTheFirstIsInLater() {
        Notice mail = whole("mail", "m", "", "Bank", "Statement", NOW);
        mail.full = "Statement\nof May";
        take(mail);
        book.later(line("mail").waiting(), NOW + HOUR);
        Notice next = whole("mail", "m", "", "Bank", "Statement", NOW + 90_000);
        next.full = "Statement\nof June";
        takeAt(next, NOW + 90_000);
        assertEquals(1, line("mail").fresh);
        assertEquals(1, line("mail").later().size());
        assertEquals("Statement\nof June", line("mail").front().text);
    }

    /** Without words two of them look the same. The second one is for now, also after a restart. */
    @Test
    public void whatHasNoWordsIsNewWhileTheFirstIsInLater() throws Exception {
        for (boolean restarted : new boolean[] {false, true}) {
            for (boolean secret : new boolean[] {false, true}) {
                setUp();
                for (int i = 0; i < 2; i++) {
                    long posted = NOW + i * 600_000L;
                    Notice each = whole("bank", "b", "", "Bank", secret ? "Words " + i : "Your code is 48291" + i, posted);
                    each.secret = secret;
                    takeAt(each, posted);
                    assertEquals(secret + " " + restarted + " " + i, 1, line("bank").fresh);
                    book.later(i == 0 ? line("bank").waiting() : Collections.emptyList(), NOW + HOUR);
                    if (restarted) {
                        book.save();
                        restart();
                    }
                }
            }
        }
    }

    /** Android puts the same words in the place of any that it hides, so these can be others. */
    @Test
    public void theSameMessageWithoutATimeIsNewAfterAPauseAlsoIfItIsInLater() {
        long[] posted = {NOW, NOW + 10_000, NOW + 90_000};
        for (int i = 0; i < 3; i++) {
            Notice anna = new Notice("chat", "anna", posted[i]);
            anna.category = "msg";
            anna.title = "Anna";
            anna.messages.add(untimed("Hidden"));
            takeAt(anna, posted[i]);
            assertEquals("at " + i, i == 1 ? 0 : 1, lines().waiting());
            if (i == 0) {
                book.later(line("chat").waiting(), NOW + HOUR);
            }
        }
    }

    /** Its app took it back and posts the same again, all within a minute. That was somebody who sent it again. */
    @Test
    public void theSameMessageWithoutATimeIsNewIfItCameBackWhileTheFirstIsInLater() {
        for (int i = 0; i < 2; i++) {
            Notice anna = new Notice("chat", "anna", NOW + i * 10_000);
            anna.category = "msg";
            anna.title = "Anna";
            anna.messages.add(untimed("Call me"));
            takeAt(anna, NOW + i * 10_000);
            assertEquals(1, line("chat").fresh);
            if (i == 0) {
                book.later(line("chat").waiting(), NOW + HOUR);
                seen(anna);
            }
        }
    }

    /** Its app posts it again as another notification, and then it is a line from the future. */
    @Test
    public void aReminderStaysWhateverElseChangesAboutItsMessage() throws Exception {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9)));
        book.later(line("chat").waiting(), NOW + HOUR);
        Notice moved = chat("chat", "anna", false, from("Anna", "One", NOW - 9));
        Notice elsewhere = new Notice("chat", "other", NOW);
        elsewhere.category = "msg";
        elsewhere.title = moved.title;
        elsewhere.chatId = moved.chatId;
        elsewhere.messages.addAll(moved.messages);
        take(elsewhere);
        assertEquals(NOW + HOUR, book.nextReminder());
        assertEquals("it moved", SummaryItem.placeOf("chat", "other"), lines().later.get(0).newest().place);
        book.tidy(NOW - 3 * DAY, GuardianRules.NONE, 0);
        assertEquals("the clock was ahead", NOW - 3 * DAY,
                book.newestFirst(NOW - 3 * DAY, null).get(0).at);
        assertEquals(NOW + HOUR, book.nextReminder());
    }

    @Test
    public void whatWasSeenWhileTheOwnerChoseWhenIsStillPutInLater() {
        Notice anna = chat("chat", "anna", false, from("Anna", "One", NOW - 9));
        take(anna);
        List<Long> marks = line("chat").waiting();
        assertTrue(book.waits(marks.get(0)));
        seen(anna);
        assertFalse(book.waits(marks.get(0)));
        assertEquals(1, book.later(marks, NOW + HOUR).size());
        assertEquals(NOW + HOUR, book.nextReminder());
        assertFalse(book.waits(marks.get(0)));
    }

    @Test
    public void theNumberOfTheLastOneIsThatOfTheNewestLine() {
        assertEquals(0, book.lastNumber());
        motion(NOW);
        assertEquals(line("monitor").newest().number, book.lastNumber());
    }

    /** What it takes when saved is never more than it says, or a page could grow too big. */
    @Test
    public void aLineIsNeverBiggerThanItSays() throws Exception {
        Notice secret = whole("", "k", "", "Title", "Words", NOW); // So none of its words are in it.
        secret.secret = true;
        SummaryItem small = NoticeRules.keep(secret, GuardianRules.NONE, NOW).items.get(0).asLater(NOW);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        small.write(new DataOutputStream(bytes));
        assertTrue(bytes.size() + " " + small.size(), bytes.size() <= small.size());
    }

    @Test
    public void aReminderFromAWrongClockComesAtOnceAndNoneComesByAWrongClock() {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9)));
        List<Long> marks = line("chat").waiting();
        book.later(marks, NOW + 8 * HOUR);
        assertEquals("the clock was put right by a little", 0, book.due(NOW - 60_000).size());
        assertEquals("nobody knows the time", 0, book.due(1_000).size());
        book.later(marks, NOW + 400 * DAY);
        assertEquals(0, book.due(1_000).size());
        assertEquals(1, book.due(NOW).size());
        assertEquals(1, line("chat").fresh);
    }

    @Test
    public void twoRemindersAreTwoAndOneCanWait() {
        take(chat("chat", "anna", false, from("Anna", "One", NOW - 9)));
        take(whole("bank", "b", "", "Bank", "Paid", NOW - 8));
        take(whole("shop", "s", "", "Shop", "Sent", NOW - 7));
        book.later(line("chat").waiting(), NOW + HOUR);
        book.later(line("bank").waiting(), NOW + HOUR + 5);
        book.later(line("shop").waiting(), NOW + 4 * HOUR);
        assertEquals("the first is on top", "chat", lines().later.get(0).app);
        assertEquals("shop", lines().later.get(2).app);
        assertEquals(2, book.due(NOW + HOUR + 5).size());
        assertEquals(NOW + 4 * HOUR, book.nextReminder());
    }

    @Test
    public void whatIsInLaterIsAmongTheLastToGoAndIsMissedIfItDoes() throws Exception {
        take(whole("noise", "first", "", "Title", "Remind me of this", NOW));
        book.later(line("noise").waiting(), NOW + HOUR);
        for (int i = 0; i < 900; i++) {
            Notice each = whole("noise", "k" + i, "", "Title " + i, long1(1900) + i, NOW + i);
            take(each);
            seen(each);
        }
        assertTrue(book.over() > 0);
        assertFalse("only what was seen went", book.mayMissSome());
        assertEquals(NOW + HOUR, book.nextReminder());
        for (int i = 0; i < 900; i++) {
            take(whole("noise", "n" + i, "", "Title " + i, long1(1900) + "new" + i, NOW + i));
        }
        assertEquals("the oldest of what is wanted went", 0, book.nextReminder());

        setUp();
        take(whole("noise", "first", "", "Title", "Remind me of this", NOW));
        int i = 0;
        for (long when = NOW + HOUR; book.over() == 0; i++) { // All of them are in Later, and then one goes.
            take(whole("noise", "k" + i, "", "Title " + i, long1(1900) + i, NOW + i));
            book.later(line("noise").waiting(), when);
        }
        assertTrue("a reminder went without a sign", book.mayMissSome());
    }

    @Test
    public void aReminderGoesWithItsMessage() throws Exception {
        take(whole("bank", "b", "", "Bank", "Paid", NOW));
        assertTrue(line("bank").staysFor(8, NOW));
        assertTrue(line("bank").staysFor(1, NOW + 5 * DAY));
        assertFalse("it can be late, and then it would be gone", line("bank").staysFor(8, NOW + 6 * DAY));
        book.later(line("bank").waiting(), NOW + HOUR);
        book.eraseApp("bank");
        assertEquals(0, book.nextReminder());
        take(whole("bank", "c", "", "Bank", "Paid again", NOW));
        book.later(line("bank").waiting(), NOW + HOUR);
        book.tidy(NOW + 8 * DAY, GuardianRules.NONE, 0);
        assertEquals(0, book.nextReminder());
    }

    /** The same message on two pages, because the one would not open for a while. */
    @Test
    public void ofTwoCopiesTheReminderIsKept() throws Exception {
        take(whole("bank", "b", "", "Bank", "Paid", NOW));
        book.save();
        byte[] fresh = memory.get("summary.page.0");
        book.later(line("bank").waiting(), NOW + HOUR);
        book.save();
        memory.put("summary.page.1", memory.get("summary.page.0"));
        memory.put("summary.page.0", fresh);
        restart();
        assertEquals(1, lines().later.size());
        assertEquals(NOW + HOUR, book.nextReminder());
    }

    // ---- The chat's own id ----------------------------------------------------------------

    private Notice withName(String name, boolean secret) {
        Notice notice = chat("chat", name, false, from("Anna", "Hi", NOW - 5));
        notice.chatId = Notice.chatIdOf("chat", name);
        notice.chatName = name;
        notice.secret = secret;
        return notice;
    }

    @Test
    public void theIdOfAChatIsKeptAsItIsOrNotAtAll() throws Exception {
        String odd = " 31612345678@s.whatsapp.net\u200b\n";
        take(withName(odd, false));
        book.save();
        restart();
        assertEquals(odd, line("chat").chatName());

        setUp();
        take(withName(new String(new char[201]).replace('\0', 'x'), false));
        assertEquals("too long", "", line("chat").chatName());
        setUp();
        take(withName("anna", true));
        assertEquals("its app hides it", "", line("chat").chatName());
        setUp();
        Notice wrong = withName("anna", false);
        wrong.chatName = "bob";
        take(wrong);
        assertEquals("another chat", "", line("chat").chatName());
        setUp();
        book.take(sorter.sort(withName("anna", false), null, NOW), item -> true);
        assertEquals("nobody knows whether it was left out", "", line("chat").chatName());
    }

    @Test
    public void anOlderLineGetsItsIdWhenItsAppPostsItAgain() {
        Notice old = withName("anna", false);
        old.chatName = "";
        take(old);
        assertEquals("", line("chat").chatName());
        take(withName("anna", false));
        assertEquals("anna", line("chat").chatName());
        assertEquals(1, line("chat").messages.size());
    }

    // ---- Saving ---------------------------------------------------------------------------

    @Test
    public void everythingAboutALineIsSaved() throws Exception {
        Notice dads = chat("chat", "d", true, from("Bob", "One\n\ntwo", NOW - 7),
                new Notice.Message("", "Mine", 5, true, true));
        dads.late = true;
        dads.kindId = 44;
        dads.kindName = "Group messages";
        dads.chatName = "d@id";
        take(dads);
        assertEquals("d@id", lines().theRest.get(0).chatName());
        book.done(Collections.singletonList(lines().theRest.get(0).messages.get(0).mark), NOW + 3);
        book.countOver(7, NOW);
        assertTrue(book.mayMissSome());
        book.save();
        SummaryLines.Line before = lines().theRest.get(0);
        restart();
        SummaryLines.Line after = lines().theRest.get(0);
        assertEquals(7, book.over());
        assertTrue(book.mayMissSome());
        assertEquals(2, after.messages.size());
        for (int i = 0; i < 2; i++) {
            SummaryItem one = before.messages.get(i);
            SummaryItem other = after.messages.get(i);
            assertEquals(Arrays.asList(one.app, one.who, one.sender, one.text, one.kind, one.withheld, one.own,
                    one.cut, one.late, one.seen, one.done, one.backFor, one.backAt, one.chatName, one.at, one.sent,
                    one.mark, one.markWithoutTime, one.thread,
                    one.place, one.kindId, one.kindName, one.number),
                    Arrays.asList(other.app, other.who, other.sender, other.text, other.kind, other.withheld,
                    other.own, other.cut, other.late, other.seen, other.done, other.backFor, other.backAt,
                    other.chatName,
                    other.at, other.sent, other.mark,
                    other.markWithoutTime, other.thread, other.place, other.kindId, other.kindName, other.number));
        }
    }

    /** A page as 0.3.169 wrote it, before a line said what kind of notification it was. */
    @Test
    public void aPageOfTheVersionBeforeIsReadAndWrittenAsANewOne() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(1);
        out.writeInt(2);
        for (int i = 1; i <= 2; i++) {
            for (String each : new String[] {"mail", "Bank", "", "Statement " + i}) {
                out.writeUTF(each);
            }
            out.writeByte(2); // An app.
            out.writeByte(0);
            for (int j = 0; j < 4; j++) {
                out.writeBoolean(false);
            }
            for (long each : new long[] {NOW, NOW - 9 + i, 100 + i, 0, 200 + i, 200 + i, i}) {
                out.writeLong(each);
            }
        }
        memory.all.put("summary.page.0", bytes.toByteArray());
        restart();
        assertEquals(0, book.damagedPages());
        assertEquals(Arrays.asList("Statement 2", "Statement 1"), texts(line("mail")));
        assertEquals(0, line("mail").newest().kindId);
        book.seen(202);
        book.save();
        restart();
        assertEquals("it is new until it is seen", 1, line("mail").fresh);
        assertEquals("Statement 1", line("mail").front().text);
        assertEquals(5, memory.all.get("summary.page.0")[0]);
    }

    /** A page as 0.3.192 wrote it, with a line that is done and the id of a chat. */
    @Test
    public void aPageFromBeforeThereWasALaterIsRead() throws Exception {
        long thread = Notice.chatIdOf("chat", "anna@id");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(3);
        out.writeInt(2);
        for (int i = 1; i <= 2; i++) {
            for (String each : new String[] {"chat", "Anna", "", "Words " + i}) {
                out.writeUTF(each);
            }
            out.writeByte(0); // A person.
            out.writeByte(0);
            for (int j = 0; j < 4; j++) {
                out.writeBoolean(false);
            }
            for (long each : new long[] {NOW, NOW - 9 + i, 100 + i, 0, thread, 200, 7}) {
                out.writeLong(each);
            }
            out.writeUTF("Messages");
            out.writeLong(i);
            out.writeLong(i == 1 ? NOW - 3 : 0);
            out.writeUTF("anna@id");
        }
        memory.all.put("summary.page.0", bytes.toByteArray());
        restart();
        assertEquals(0, book.damagedPages());
        assertEquals(1, line("chat").fresh);
        assertEquals(1, line("chat").lastDone().size());
        assertEquals("anna@id", line("chat").chatName());
        assertEquals(0, book.nextReminder());
        assertEquals(Arrays.asList("Words 2", "Words 1"), texts(line("chat")));
    }

    /** A page as 0.3.213 wrote it: in Later, and before it was kept that a reminder came. */
    @Test
    public void aPageFromBeforeRemindersHadAPartOfTheirOwnIsRead() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(4);
        out.writeInt(2);
        for (int i = 1; i <= 2; i++) {
            for (String each : new String[] {"mail", "Bank", "", "Statement " + i}) {
                out.writeUTF(each);
            }
            out.writeByte(2);
            out.writeByte(0);
            for (int j = 0; j < 4; j++) {
                out.writeBoolean(false);
            }
            for (long each : new long[] {NOW, NOW - 9 + i, 100 + i, 0, 200 + i, 200 + i, 7}) {
                out.writeLong(each);
            }
            out.writeUTF("");
            out.writeLong(i);
            out.writeLong(0);
            out.writeUTF("");
            out.writeLong(i == 1 ? NOW + HOUR : 0);
        }
        memory.all.put("summary.page.0", bytes.toByteArray());
        restart();
        assertEquals(0, book.damagedPages());
        assertEquals(1, line("mail").fresh);
        assertEquals(NOW + HOUR, book.nextReminder());
        assertEquals("nothing came back yet", 0, lines().reminders.size());
        book.due(NOW + HOUR);
        book.save();
        restart();
        assertEquals("Statement 1", lines().reminders.get(0).front().text);
        assertEquals("Statement 2", lines().peopleAndApps.get(0).front().text);
    }

    /** A full page as 0.3.176 wrote it, with lines as small as they can be. The new form takes more, but it opens. */
    @Test
    public void aFullPageFromBeforeThereWasADoneIsRead() throws Exception {
        int many = SummaryBook.BYTES_A_PAGE / 80;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(2);
        out.writeInt(many);
        for (int i = 1; i <= many; i++) {
            for (String each : new String[] {"", "", "", ""}) {
                out.writeUTF(each);
            }
            out.writeByte(2);
            out.writeByte(0);
            for (int j = 0; j < 4; j++) {
                out.writeBoolean(j == 3 && i == 1); // The first one is seen.
            }
            for (long each : new long[] {NOW, NOW, 100 + i, 0, 200 + i, 200 + i, 7}) {
                out.writeLong(each);
            }
            out.writeUTF("");
            out.writeLong(i);
        }
        memory.all.put("summary.page.0", bytes.toByteArray());
        restart();
        assertEquals(0, book.damagedPages());
        assertEquals(many - 1, line("").fresh);
        book.done(line("").waiting(), NOW);
        book.save();
        restart();
        assertEquals(0, book.damagedPages());
        assertEquals(many - 1, lines().seen.get(0).lastDone().size());
    }

    /** Its app's own word for a kind. Not if no words may be kept, but a login code has a kind like any other. */
    @Test
    public void theNameOfAKindFollowsTheRulesForWords() {
        Notice code = whole("bank", "c", "", "Bank", "Your code is 482913", NOW);
        Notice secret = whole("bank", "s", "", "Bank", "Hello", NOW);
        secret.secret = true;
        for (Notice each : Arrays.asList(code, secret)) {
            each.kindId = 5;
            each.kindName = "Sign-in";
            take(each);
        }
        assertEquals(2, line("bank").messages.size());
        for (SummaryItem each : line("bank").messages) {
            assertEquals("", each.text);
            assertEquals(5, each.kindId);
            assertEquals(each.withheld == LogEntry.Withheld.CODE ? "Sign-in" : "", each.kindName);
        }
    }

    @Test
    public void onAFullPhoneItWaitsInMemoryAndIsSavedLater() throws Exception {
        memory.full = true;
        take(whole("app", "k", "", "Title", "Words", NOW));
        try {
            book.save();
            fail("it is full");
        } catch (StoreException expected) {
            assertTrue(book.hasUnsaved());
        }
        assertEquals(1, lines().waiting());
        memory.full = false;
        book.save();
        restart();
        assertEquals(1, lines().waiting());
    }

    @Test
    public void onlyWhatChangedIsWrittenAgain() throws Exception {
        for (int i = 0; i < 100; i++) {
            take(whole("app" + i, "k" + i, "", "Title", long1(1900) + i, NOW));
        }
        book.save();
        assertTrue(memory.all.size() > 3);
        memory.written.clear();
        seen(whole("app0", "k0", "", "", "", 0));
        book.save();
        assertEquals(1, memory.written.size());
    }

    @Test
    public void damagedPagesAreCountedAndTheRestStillOpens() throws Exception {
        for (int i = 0; i < 100; i++) {
            take(whole("app" + i, "k" + i, "", "Title", long1(1900) + i, NOW));
        }
        book.save();
        List<String> names = new ArrayList<>(memory.all.keySet());
        byte[] page = memory.all.get(names.get(0));
        memory.all.put(names.get(0), Arrays.copyOf(page, page.length - 1));
        restart();
        assertEquals(1, book.damagedPages());
        assertTrue(lines().waiting() > 0 && lines().waiting() < 100);
        take(whole("new", "k", "", "Title", "After the damage", NOW));
        book.save();
        restart();
        assertEquals("After the damage", line("new").newest().text);
        assertEquals("it is still told", 1, book.damagedPages());
        book.erase();
        assertEquals(0, book.damagedPages());
        assertTrue(memory.all.isEmpty());
    }

    @Test
    public void ifEveryPageIsDamagedItStillGoesOn() throws Exception {
        for (int i = 0; i < SummaryBook.PAGES; i++) {
            memory.all.put("summary.page." + i, new byte[] {1, 2, 3});
        }
        memory.all.put("summary.over", new byte[] {1});
        restart();
        assertFalse("there was something", book.isEmpty());
        take(whole("new", "k", "", "Title", "Words", NOW));
        book.save();
        restart();
        assertEquals(1, lines().waiting());
        assertEquals(SummaryBook.PAGES - 1, book.damagedPages());
    }

    /** Whatever is changed in a page, it opens or it is counted, and never causes a fault. */
    @Test
    public void damageOfAnyKindCausesNoFault() throws Exception {
        take(chat("chat", "a", true, from("Bob", "One", NOW - 5), from("Eve", "Two", NOW - 4)));
        book.save();
        String name = memory.all.keySet().iterator().next();
        byte[] good = memory.all.get(name);
        Random random = new Random(68);
        for (int i = 0; i < 5000; i++) {
            byte[] bad = Arrays.copyOf(good, random.nextInt(good.length + 1));
            for (int j = random.nextInt(4); j > 0 && bad.length > 0; j--) {
                bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            }
            memory.all.put(name, bad);
            restart();
            lines();
            take(whole("new", "k", "", "Title", "Words", NOW));
            book.tidy(NOW, null, 0);
            book.save();
        }
    }

    // ---- With the log ---------------------------------------------------------------------

    /** They share a store, and neither may touch the records of the other. An older version knows only the log. */
    @Test
    public void theLogAndTheSummaryLeaveEachOtherAlone() throws Exception {
        GuardedRecords guarded = new GuardedRecords(memory, new TestCounter(), "guarded-settings");
        ShadowLog log = new ShadowLog(memory, guarded, false);
        Notice anna = chat("chat", "a", false, from("Anna", "One\nmore", NOW - 5));
        NoticeRules.Kept kept = sorter.sort(anna, GuardianRules.NONE, NOW);
        book.take(kept, item -> log.mayKeep(item, 0, NOW));
        log.addAll(kept.entries, 0, NOW);
        log.save();
        book.save();
        ShadowLog older = new ShadowLog(memory, guarded, false);
        assertEquals(1, older.newestFirst(NOW).size());
        assertEquals("One", older.newestFirst(NOW).get(0).line);
        assertEquals(RuleBook.State.KNOWN, older.book().state());
        older.erase();
        restart();
        assertEquals("One\nmore", line("chat").newest().text);
        book.erase();
        Set<String> left = new HashSet<>(memory.all.keySet());
        assertNotEquals("the rules stay", Collections.emptySet(), left);
        assertTrue(left.stream().noneMatch(each -> each.startsWith("summary.")));
    }

    @Test
    public void whatTheLogKeepsOutStaysOutOfTheSummary() throws Exception {
        GuardedRecords guarded = new GuardedRecords(memory, new TestCounter(), "guarded-settings");
        ShadowLog log = new ShadowLog(memory, guarded, false);
        log.book().change(GuardianRules.NONE.withLeftOut("work", true, NOW));
        take(whole("work", "k", "", "Title", "Words", NOW), item -> log.mayKeep(item, 0, NOW));
        take(whole("app", "k", "", "Title", "Before erasing", NOW - 50), item -> log.mayKeep(item, NOW - 20, NOW));
        take(whole("app", "k2", "", "Title", "After erasing", NOW), item -> log.mayKeep(item, NOW - 20, NOW));
        assertEquals(1, lines().waiting());
        assertEquals("After erasing", line("app").newest().text);
    }

    /** Anything at all in a notification, many times over. The words of a page must open again. */
    @Test
    public void hostileWordsDoNoHarm() throws Exception {
        Random random = new Random(1968);
        for (int i = 0; i < 3000; i++) {
            Notice notice = random.nextBoolean() ? chat("a" + random.nextInt(3), "k" + random.nextInt(9),
                    random.nextBoolean(), from(words(random), words(random), NOW - random.nextInt(99)),
                    new Notice.Message(words(random), words(random), random.nextLong(), random.nextBoolean()))
                    : whole("a", "k" + random.nextInt(9), "", words(random), words(random), NOW + i);
            notice.full = words(random);
            notice.kindId = random.nextInt(4);
            notice.kindName = words(random);
            take(notice);
            if (random.nextInt(9) == 0) {
                seen(notice);
            }
        }
        int waiting = lines().waiting();
        book.save();
        restart();
        assertEquals(0, book.damagedPages());
        assertEquals(waiting, lines().waiting());
    }

    private static String words(Random random) {
        StringBuilder words = new StringBuilder();
        String signs = "ab 1\n\r\t\u0000\u202E\u200B\u3164\u2028\uD83D\uDE00\uD800\uFFFF\u201C\u201D\u6F22";
        for (int i = random.nextInt(60); i > 0; i--) {
            words.append(signs.charAt(random.nextInt(signs.length())));
        }
        return words.toString();
    }
}
