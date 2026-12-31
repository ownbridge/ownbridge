// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** What stands on one line of the Summary, and in which group. */
public class SummaryLinesTest {
    private static final long NOW = NoticeRulesTest.NOW;

    private final List<SummaryItem> items = new ArrayList<>();
    private OwnerLists lists = OwnerLists.NONE;

    /** @param chat the id of its chat, or empty. The kind is a number, or 0 */
    private SummaryItem add(String app, String key, String category, long kind, String chat, String text) {
        Notice notice = new Notice(app, key, NOW - 1000 + items.size());
        notice.secret = text.startsWith("secret");
        notice.category = category;
        notice.title = "Title";
        notice.text = text;
        notice.kindId = kind;
        notice.chatId = Notice.chatIdOf(app, chat);
        SummaryItem item = NoticeRules.keep(notice, GuardianRules.NONE, NOW).items.get(0).numbered(items.size() + 1);
        items.add(item);
        return item;
    }

    private void seen(SummaryItem item) {
        items.set(items.indexOf(item), item.asSeen());
    }

    private SummaryLines lines() {
        List<SummaryItem> newestFirst = new ArrayList<>(items);
        newestFirst.sort(SummaryItem.NEWEST_FIRST);
        return new SummaryLines(newestFirst, lists);
    }

    private static List<String> texts(SummaryLines.Line line) {
        List<String> texts = new ArrayList<>();
        line.messages.forEach(each -> texts.add(each.text));
        return texts;
    }

    /** Apps, by the front of their lines, as "app: words". */
    private static List<String> fronts(List<SummaryLines.Line> lines) {
        List<String> fronts = new ArrayList<>();
        lines.forEach(each -> fronts.add(each.app + ": " + each.front().text));
        return fronts;
    }

    // ---- One line for each app ------------------------------------------------------------

    /** What Ben saw on 29 December: a baby monitor that gives each of its notifications a new id. */
    @Test
    public void aNoisyAppIsOneLineAndTwoEmailsAreTwo() {
        for (int i = 1; i <= 60; i++) {
            add("monitor", "m" + i, i % 2 == 0 ? "event" : "", 3, "", "Noise " + i);
            if (i % 20 == 0) {
                add("mail", "e" + i, "email", 9, "", "Letter " + i);
            }
        }
        add("chat", "a", "msg", 1, "anna", "Hi");
        add("chat", "b", "msg", 1, "bob", "Hello");
        SummaryLines lines = lines();
        assertEquals(Arrays.asList("chat: Hello", "chat: Hi", "mail: Letter 60", "monitor: Noise 60",
                "mail: Letter 40", "mail: Letter 20"), fronts(lines.peopleAndApps));
        SummaryLines.Line monitor = lines.peopleAndApps.get(3);
        assertEquals(60, monitor.fresh);
        assertEquals(60, monitor.messages.size());
        assertEquals("Noise 1", monitor.messages.get(59).text);
        assertEquals("the number above the pinned apps", 6, lines.waiting());
    }

    @Test
    public void whatIsSeenDoesNotStandInFrontOfWhatIsNew() {
        SummaryItem one = add("app", "1", "", 0, "", "One");
        SummaryItem two = add("app", "2", "", 0, "", "Two");
        add("other", "o", "", 0, "", "Between");
        SummaryItem three = add("app", "3", "", 0, "", "Three");
        seen(three);
        SummaryLines.Line app = lines().peopleAndApps.get(1);
        assertEquals("Two", app.front().text);
        assertEquals(2, app.fresh);
        assertEquals(Arrays.asList("Three", "Two", "One"), texts(app));
        seen(two);
        assertEquals("One", lines().peopleAndApps.get(1).front().text);
        seen(one);
        assertEquals(1, lines().waiting());
        assertEquals("all of it is seen", Arrays.asList("app: Three"), fronts(lines().seen));
    }

    @Test
    public void anAdvertAndTheRestOfAnAppAreTwoLinesUntilBothAreSeen() {
        SummaryItem ride = add("uber", "1", "", 1, "", "Your ride is here");
        SummaryItem advert = add("uber", "2", "promo", 2, "", "Half price");
        assertEquals(Arrays.asList("uber: Your ride is here"), fronts(lines().peopleAndApps));
        assertEquals(Arrays.asList("uber: Half price"), fronts(lines().theRest));
        Set<Long> keys = new HashSet<>();
        lines().peopleAndApps.forEach(each -> keys.add(each.key));
        lines().theRest.forEach(each -> keys.add(each.key));
        assertEquals("each opens out by itself", 2, keys.size());
        seen(advert);
        assertEquals(Arrays.asList("uber: Half price"), fronts(lines().seen));
        assertEquals("a tap must open the same line after a new look", lines().peopleAndApps.get(0).key,
                lines().peopleAndApps.get(0).key);
        seen(ride);
        assertEquals("one line again", 1, lines().seen.size());
        assertEquals(Arrays.asList("Half price", "Your ride is here"), texts(lines().seen.get(0)));
    }

    // ---- The owner's lists ----------------------------------------------------------------

    @Test
    public void theBlackListGoesDownButForAChatOnTheWhiteOne() throws Exception {
        add("chat", "a", "msg", 1, "anna", "From Anna");
        add("chat", "b", "msg", 1, "bob", "From Bob");
        add("chat", "x", "", 2, "", "Backup is done");
        lists = lists.with(OwnerLists.Entry.app("chat"), false)
                .with(OwnerLists.Entry.chat("chat", Notice.chatIdOf("chat", "anna"), "Anna", false), true);
        assertEquals(Arrays.asList("chat: From Anna"), fronts(lines().forYou));
        assertEquals(0, lines().peopleAndApps.size());
        assertEquals(Arrays.asList("chat: Backup is done", "chat: From Bob"), fronts(lines().theRest));
        assertEquals(3, lines().waiting());
    }

    @Test
    public void aKindOnTheWhiteListHasItsOwnLineAtTheTop() throws Exception {
        add("nursery", "1", "", 1, "", "Lunch today");
        add("nursery", "2", "", 2, "", "She has a fever");
        add("nursery", "3", "", 1, "", "Photos");
        add("nursery", "4", "promo", 2, "", "A second one");
        lists = lists.with(OwnerLists.Entry.kind("nursery", 2, "Urgent"), true);
        assertEquals(Arrays.asList("nursery: A second one"), fronts(lines().forYou));
        assertEquals(2, lines().forYou.get(0).fresh);
        assertEquals(Arrays.asList("nursery: Photos"), fronts(lines().peopleAndApps));
        assertEquals(2, lines().peopleAndApps.get(0).fresh);
    }

    /** One important message must not sink because a dull one of another kind came after it in the same chat. */
    @Test
    public void aChatWithOneImportantNewMessageStaysAtTheTop() throws Exception {
        SummaryItem alarm = add("chat", "a", "msg", 1, "anna", "Important");
        SummaryItem dull = add("chat", "a", "msg", 2, "anna", "Dull");
        lists = lists.with(OwnerLists.Entry.kind("chat", 1, "Loud"), true)
                .with(OwnerLists.Entry.kind("chat", 2, "Quiet"), false);
        assertEquals(Arrays.asList("chat: Dull"), fronts(lines().forYou));
        seen(alarm);
        assertEquals("only the dull one is new", Arrays.asList("chat: Dull"), fronts(lines().theRest));
        seen(dull);
        assertEquals(1, lines().seen.size());
        add("chat", "a", "msg", 3, "anna", "On no list");
        add("chat", "a", "msg", 2, "anna", "Dull again");
        assertEquals("not all of it is dull", 1, lines().peopleAndApps.size());
    }

    /** Its app hides which chat it is. Anna is on the white list and her app on the black one, so it can be hers. */
    @Test
    public void aChatThatIsNotKnownDoesNotSinkIfItCouldBeAnImportantOne() throws Exception {
        for (LogEntry.Withheld why : new LogEntry.Withheld[] {LogEntry.Withheld.SECRET,
                LogEntry.Withheld.NOT_UNDERSTOOD, LogEntry.Withheld.CHOICES_UNREADABLE}) {
            for (boolean group : new boolean[] {false, true}) {
                Notice notice = new Notice("chat", "k", NOW);
                notice.category = "msg";
                notice.text = "Hello";
                notice.group = group;
                notice.chatId = Notice.chatIdOf("chat", "anna");
                notice.secret = why == LogEntry.Withheld.SECRET;
                notice.notUnderstood = why == LogEntry.Withheld.NOT_UNDERSTOOD;
                items.clear();
                items.add(NoticeRules.keep(notice, why == LogEntry.Withheld.CHOICES_UNREADABLE ? null
                        : GuardianRules.NONE, NOW).items.get(0).numbered(1));
                assertEquals(why, items.get(0).withheld);
                lists = OwnerLists.NONE.with(OwnerLists.Entry.app("chat"), false);
                assertEquals("no chat is important", 1, lines().theRest.size());
                lists = lists.with(OwnerLists.Entry.chat("chat", notice.chatId, "Anna", group), true);
                boolean known = why == LogEntry.Withheld.CHOICES_UNREADABLE;
                assertEquals(why + " " + group, 1, (known ? lines().forYou : lines().peopleAndApps).size());
                lists = lists.with(OwnerLists.Entry.app("chat"), true);
                assertEquals("its app is important", 1, lines().forYou.size());
            }
        }
    }

    /** One notification of a chat without an id: something urgent, and something that its app hides. In any order. */
    @Test
    public void whatIsHiddenDoesNotTakeAnUrgentMessageFromTheTop() throws Exception {
        lists = lists.with(OwnerLists.Entry.kind("chat", 1, "Urgent"), true)
                .with(OwnerLists.Entry.chat("chat", 77, "Somebody else", false), true);
        for (boolean hiddenFirst : new boolean[] {true, false}) {
            items.clear();
            for (int i = 0; i < 2; i++) {
                Notice notice = new Notice("chat", "same", NOW + i);
                notice.category = "msg";
                notice.text = "Words " + i;
                notice.secret = hiddenFirst == (i == 0);
                notice.kindId = notice.secret ? 2 : 1;
                items.add(NoticeRules.keep(notice, GuardianRules.NONE, NOW).items.get(0).numbered(i + 1));
            }
            assertEquals("hidden first: " + hiddenFirst, 1, lines().forYou.size());
            assertEquals(2, lines().forYou.get(0).fresh);
        }
    }

    /** Whatever comes in and whatever is on the lists: every message is somewhere, once, and in the right group. */
    @Test
    public void nothingIsLostOrTwiceAndTheTopIsWhatTheListsSay() throws Exception {
        Random random = new Random(29);
        String[] categories = {"", "msg", "email", "promo", "event"};
        for (int round = 0; round < 400; round++) {
            items.clear();
            lists = OwnerLists.NONE;
            for (int i = random.nextInt(5); i > 0; i--) {
                String app = "app" + random.nextInt(3);
                int what = random.nextInt(3);
                lists = lists.with(what == 0 ? OwnerLists.Entry.app(app)
                        : what == 1 ? OwnerLists.Entry.kind(app, 1 + random.nextInt(3), "")
                        : OwnerLists.Entry.chat(app, Notice.chatIdOf(app, "c" + random.nextInt(2)), "", false),
                        what == 2 || random.nextBoolean());
            }
            for (int i = random.nextInt(40); i > 0; i--) {
                String category = categories[random.nextInt(5)];
                String chat = category.equals("msg") ? "c" + random.nextInt(2) : "";
                SummaryItem item = add("app" + random.nextInt(3), chat.isEmpty() ? "k" + i : chat, category,
                        random.nextInt(4), chat, (random.nextInt(4) == 0 ? "secret " : "words ") + i);
                if (random.nextBoolean()) {
                    seen(item);
                } else if (random.nextInt(3) == 0) {
                    items.replaceAll(each -> each.mark == item.mark ? each.asLater(5) : each);
                }
            }
            SummaryLines lines = lines();
            List<Long> found = new ArrayList<>();
            Set<Long> keys = new HashSet<>();
            int all = 0;
            for (List<SummaryLines.Line> group : Arrays.asList(lines.forYou, lines.peopleAndApps, lines.theRest,
                    lines.later, lines.seen)) {
                for (SummaryLines.Line line : group) {
                    all++;
                    keys.add(line.key);
                    boolean white = false;
                    boolean allBlack = true;
                    boolean unsure = false;
                    int fresh = 0;
                    boolean later = false;
                    for (SummaryItem each : line.messages) {
                        found.add(each.mark);
                        assertEquals(line.app, each.app);
                        later |= each.isLater();
                        if (each.waits()) {
                            fresh++;
                            OwnerLists.Verdict says = lists.say(each.app, each.kindId, each.thread);
                            white |= says == OwnerLists.Verdict.WHITE;
                            allBlack &= says == OwnerLists.Verdict.BLACK;
                            unsure |= each.withheld == LogEntry.Withheld.SECRET
                                    && each.kind != SummaryItem.Kind.PROMO && lists.hasChatOf(each.app);
                        }
                    }
                    assertEquals(fresh, line.fresh);
                    assertEquals(group == lines.seen, fresh == 0 && !later);
                    assertEquals(group == lines.later, fresh == 0 && later);
                    assertTrue(line.isChat() || !later || !line.front().seen);
                    if (fresh > 0) {
                        assertEquals(group == lines.forYou, white);
                        assertTrue(!allBlack || unsure || group == lines.theRest);
                        assertTrue("it could be an important chat", !unsure || group != lines.theRest);
                        assertTrue(line.isChat() || !line.front().seen);
                    }
                }
            }
            assertEquals("each line opens by itself", all, keys.size());
            Collections.sort(found);
            List<Long> marks = new ArrayList<>();
            items.forEach(each -> marks.add(each.mark));
            Collections.sort(marks);
            assertEquals(marks, found);
        }
    }

    @Test
    public void whatIsNewAndAlmostAWeekOldIsCounted() {
        long now = NoticeRulesTest.NOW;
        SummaryItem old = SummaryBookTest.item("old", "Hello", 1).keptAt(now - 6 * NoticeRules.DAY_MS - 1);
        SummaryItem seen = SummaryBookTest.item("seen", "Hello", 2).keptAt(old.at).asSeen();
        SummaryItem later = SummaryBookTest.item("later", "Hello", 3).keptAt(old.at).asLater(now + 5);
        SummaryItem recent = SummaryBookTest.item("new", "Hello", 4).keptAt(now - 5 * NoticeRules.DAY_MS);
        assertEquals(1, new SummaryLines(java.util.Arrays.asList(recent, later, seen, old), OwnerLists.NONE)
                .goingSoon(now));
    }

    // ---- What came back from Later --------------------------------------------------------

    private void cameBack(SummaryItem item, long due) {
        items.set(items.indexOf(item), item.asLater(due).asBack(due + 5));
    }

    @Test
    public void aReminderStandsAtTheTopWithAllOfItsChatIfNothingElseIsNew() {
        SummaryItem one = add("chat", "a", "msg", 1, "anna", "One");
        SummaryItem two = add("chat", "a", "msg", 1, "anna", "Two");
        SummaryItem three = add("chat", "a", "msg", 1, "anna", "Three");
        seen(one);
        seen(three);
        cameBack(two, NOW);
        SummaryLines lines = lines();
        assertEquals(1, lines.waiting());
        SummaryLines.Line anna = lines.reminders.get(0);
        assertEquals("what it is about, and not the last word", "Two", anna.front().text);
        assertEquals(Arrays.asList("Three", "Two", "One"), texts(anna));
        assertEquals(0, lines.seen.size());
    }

    /** A new message must not hide behind an old reminder, and not the other way round. */
    @Test
    public void whatElseIsNewInThatChatHasItsOwnLineInItsUsualPlace() {
        SummaryItem one = add("chat", "a", "msg", 1, "anna", "One");
        add("chat", "a", "msg", 1, "anna", "Two");
        lists = whiteChat("chat", "anna");
        cameBack(one, NOW);
        SummaryLines lines = lines();
        assertEquals(Arrays.asList("chat: One"), fronts(lines.reminders));
        assertEquals(Arrays.asList("chat: Two"), fronts(lines.forYou));
        assertEquals(1, lines.reminders.get(0).messages.size());
        assertEquals(1, lines.forYou.get(0).messages.size());
        assertTrue(lines.reminders.get(0).key != lines.forYou.get(0).key);
        assertEquals(2, lines.forTheOwner());
    }

    @Test
    public void ofAnAppOnlyWhatCameBackIsAReminderAndTheLastOneDueIsFirst() {
        SummaryItem one = add("shop", "1", "", 0, "", "One");
        add("shop", "2", "", 0, "", "Two");
        SummaryItem mail = add("mail", "m", "email", 0, "", "Letter");
        cameBack(one, NOW - 50);
        cameBack(mail, NOW);
        assertEquals(Arrays.asList("mail: Letter", "shop: One"), fronts(lines().reminders));
        assertEquals(Arrays.asList("shop: Two"), fronts(lines().peopleAndApps));
    }

    private static OwnerLists whiteChat(String app, String chat) {
        try {
            return OwnerLists.NONE.with(OwnerLists.Entry.chat(app, Notice.chatIdOf(app, chat), "Anna", false), true);
        } catch (StoreException full) {
            throw new AssertionError(full);
        }
    }
}
