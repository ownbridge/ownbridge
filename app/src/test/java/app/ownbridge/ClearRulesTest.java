// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** What may go from the screen: from a made-up notification, through the Summary, to a yes or a no. */
public class ClearRulesTest {
    private static final long NOW = NoticeRulesTest.NOW;
    private static final Set<String> HIDDEN = Collections.singleton("Sensitive notification content hidden");

    private final SummaryBook book = new SummaryBook(new Nowhere());
    private final NoticeSorter sorter = new NoticeSorter(new ClearPlan());
    private SummaryBook.Taken taken;

    private static final class Nowhere implements Records {
        @Override
        public void put(String name, byte[] value) {
        }

        @Override
        public byte[] get(String name) {
            return null;
        }

        @Override
        public void remove(String name) {
        }

        @Override
        public RecordFiles.Listing list() {
            return new RecordFiles.Listing(Collections.emptyList(), 0);
        }
    }

    private static Notice whole(String text, long posted) {
        Notice notice = new Notice("app", "key", posted);
        notice.title = "Title";
        notice.text = text;
        return notice;
    }

    private static Notice chat(Notice.Message... messages) {
        Notice notice = new Notice("chat", "anna", NOW);
        notice.category = "msg";
        notice.title = "Anna";
        notice.text = "newest";
        notice.chatId = Notice.chatIdOf("chat", "anna@id");
        notice.messages.addAll(Arrays.asList(messages));
        return notice;
    }

    private static Notice.Message from(String who, String text, long sent) {
        return new Notice.Message(who, text, sent, false);
    }

    private static Notice.Message mine(String text, long sent) {
        return new Notice.Message("", text, sent, true);
    }

    /** One of the kind of which nobody can tell when it was sent. */
    private static Notice.Message untimed(String text) {
        return from("Anna", text, 0);
    }

    private boolean goes(Notice notice) {
        return goes(notice, item -> true);
    }

    private boolean goes(Notice notice, Predicate<SummaryItem> may) {
        NoticeRules.Kept kept = sorter.sort(notice, GuardianRules.NONE, NOW);
        taken = book.take(kept, true, may);
        return ClearRules.allIsThere(kept, taken.found, false);
    }

    private void putAway() {
        List<Long> all = new java.util.ArrayList<>();
        book.newestFirst(NOW, null).forEach(each -> all.add(each.mark));
        book.done(all, NOW);
    }

    private int waiting() {
        return (int) book.newestFirst(NOW, null).stream().filter(SummaryItem::waits).count();
    }

    // ---- What kind may go ------------------------------------------------------------------

    private static boolean mayGo(Consumer<Notice> change) {
        Notice notice = whole("Words", NOW);
        change.accept(notice);
        return ClearRules.mayGo(notice, true, HIDDEN);
    }

    @Test
    public void onlyAnOrdinaryOneMayGo() {
        assertTrue(mayGo(notice -> { }));
        assertFalse(mayGo(notice -> notice.kind = Notice.Kind.CALL));
        assertFalse(mayGo(notice -> notice.kind = Notice.Kind.MISSED_CALL));
        assertFalse(mayGo(notice -> notice.kind = Notice.Kind.ALARM));
        assertFalse(mayGo(notice -> notice.lasting = true));
        assertFalse(mayGo(notice -> notice.mustStay = true));
        assertFalse(mayGo(notice -> notice.clearable = false));
        assertFalse(mayGo(notice -> notice.notUnderstood = true));
        assertFalse(mayGo(notice -> notice.secret = true));
        assertFalse(mayGo(notice -> notice.ownLayout = true));
        assertFalse(mayGo(notice -> notice.summary = true));
        assertFalse(mayGo(notice -> notice.late = true));
        assertFalse("of the phone itself", ClearRules.mayGo(whole("Words", NOW), false, HIDDEN));
    }

    /** The most important one: the login code that Android hides behind a sentence of its own. */
    @Test
    public void whatAndroidHidesStaysInAnyLanguage() {
        for (String sentence : new String[] {"Sensitive notification content hidden",
                "Gevoelige meldingscontent verborgen", "\u6a5f\u5bc6\u6027\u306e\u9ad8\u3044\u901a\u77e5"}) {
            Set<String> hidden = Collections.singleton(sentence);
            assertFalse(ClearRules.mayGo(whole(sentence, NOW), true, hidden));
            Notice behind = whole("", NOW);
            behind.behind = "\n" + sentence + "\n";
            assertFalse(ClearRules.mayGo(behind, true, hidden));
            assertFalse(ClearRules.mayGo(chat(from("", sentence, NOW + 5)), true, hidden));
            assertTrue("ordinary words", ClearRules.mayGo(whole("Words", NOW), true, hidden));
        }
        assertFalse("nobody can tell what it says", ClearRules.mayGo(whole("Words", NOW), true, null));
        assertTrue("an older Android hides nothing",
                ClearRules.mayGo(whole("Words", NOW), true, Collections.emptySet()));
        assertFalse("made at that very moment, by nobody",
                ClearRules.mayGo(chat(from("", "Other words", NOW)), true, HIDDEN));
        assertTrue(ClearRules.mayGo(chat(from("Anna", "Hi", NOW)), true, HIDDEN));
    }

    // ---- Whether all of it is there --------------------------------------------------------

    @Test
    public void whatIsNewGoesAndStaysNew() {
        assertTrue(goes(whole("Words", NOW)));
        assertTrue(goes(chat(from("Anna", "One", NOW - 5), from("Anna", "Two", NOW - 4))));
        assertEquals(3, waiting());
        assertTrue("posted again, and it still waits", goes(chat(from("Anna", "Two", NOW - 4))));
        assertEquals(3, waiting());
    }

    @Test
    public void whatHasNoWordsToKeepStays() {
        assertFalse(goes(whole("Your login code is 482913", NOW)));
        Notice secret = whole("Words", NOW);
        secret.secret = true;
        assertFalse(goes(secret));
        assertFalse("a chat with one in it, as a whole",
                goes(chat(from("Anna", "One", NOW - 5), from("Anna", "Your login code is 482913", NOW - 4))));
        assertFalse(goes(whole("", NOW)));
        NoticeRules.Kept unknown = NoticeRules.keep(whole("Words", NOW), null, NOW);
        assertTrue("nobody knows the rules", unknown.withoutWords);
    }

    @Test
    public void whatIsNotThereInFullStays() {
        assertFalse("too old for the Summary",
                goes(chat(from("Anna", "Old", NOW - 8 * NoticeRules.DAY_MS), from("Anna", "New", NOW - 4))));
        assertFalse("nothing in it", goes(chat(from("Anna", " \u200b", NOW - 5))));
        assertFalse("cut when it was read", goes(chat(new Notice.Message("Anna", "Long", NOW - 5, false, true))));
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < 101; i++) {
            lines.append("line ").append(i).append('\n');
        }
        assertFalse("more lines than are kept", goes(chat(from("Anna", lines.toString(), NOW - 5))));
        Notice title = whole("Words", NOW);
        title.title = new String(new char[81]).replace('\0', 'x');
        assertFalse("a title that is cut", goes(title));
        assertFalse("its app was left out", goes(whole("Words", NOW + 1), item -> false));
        assertFalse(goes(chat(from("Anna", "One", NOW - 3), from("Anna", "Two", NOW - 2)),
                item -> !item.text.equals("One")));
    }

    @Test
    public void afterErasingAChatStaysUntilItIsOpened() throws Exception {
        assertTrue(goes(chat(from("Anna", "One", NOW - 5))));
        book.erase();
        assertFalse(goes(chat(from("Anna", "One", NOW - 5), from("Anna", "Two", NOW - 4))));
        assertEquals("the new one is there", 1, waiting());
        assertTrue("and now it holds only that", goes(chat(from("Anna", "Two", NOW - 4))));
    }

    @Test
    public void aPictureGoesAndTheLineSaysThatThereWasMore() {
        assertTrue(goes(chat(new Notice.Message("Anna", "", NOW - 5, false, false, true))));
        assertTrue(book.newestFirst(NOW, null).get(0).cut);
        Notice picture = whole("Look", NOW);
        picture.more = true;
        assertTrue(goes(picture));
        assertEquals(2, waiting());
        assertTrue(book.newestFirst(NOW, null).stream().allMatch(each -> each.cut));
    }

    @Test
    public void theOwnersReplyDoesNotBringAChatBack() {
        Notice.Message one = from("Anna", "One", NOW - 5);
        assertTrue(goes(chat(one)));
        putAway();
        assertTrue("known by its time, and it was put away", goes(chat(one, mine("Yes", NOW - 4))));
        assertEquals(0, waiting());
        assertFalse("nobody else in it", goes(chat(mine("Yes", NOW - 4))));
    }

    @Test
    public void whatWasPutAwayAndComesAloneIsNewAgainIfItGoesFromTheScreen() {
        assertTrue(goes(whole("Someone is there", NOW - 60)));
        putAway();
        sorter.gone("key");
        assertTrue(goes(whole("Someone is there", NOW - 50)));
        assertEquals("never silent and nowhere to be seen", 1, waiting());

        book.later(taken.marks, NOW + 1_000);
        sorter.gone("key");
        assertTrue(goes(whole("Someone is there", NOW - 40)));
        assertEquals("the first is in Later", 1, waiting());

        Notice untimed = chat(untimed("Hello"));
        assertTrue(goes(untimed));
        putAway();
        Notice again = new Notice("chat", "anna", NOW + 1);
        again.category = "msg";
        again.title = "Anna";
        again.chatId = untimed.chatId;
        again.messages.add(untimed("Hello"));
        assertTrue(goes(again));
        assertEquals(1, waiting());
    }

    /** Some apps repeat their whole list, and give no times. */
    @Test
    public void aListWithoutTimesStaysIfNothingInItIsNew() {
        assertTrue(goes(chat(untimed("One"), untimed("Two"))));
        putAway();
        assertFalse(goes(chat(untimed("One"), untimed("Two"))));
        assertEquals("what was put away stays away", 0, waiting());
        assertTrue(goes(chat(untimed("One"), untimed("Two"), untimed("Three"))));
        assertEquals(1, waiting());
        putAway();
        assertFalse("somebody may have said the same again",
                goes(chat(untimed("Four"), untimed("One"))));
    }

    /** Two chats of one app can hold a message with the same name, words and time. */
    @Test
    public void theSameMessageInAnotherChatIsNotThere() {
        assertTrue(goes(chat(from("Anna", "Hi all", NOW - 5))));
        Notice other = new Notice("chat", "bob", NOW);
        other.category = "msg";
        other.title = "Bob";
        other.chatId = Notice.chatIdOf("chat", "bob@id");
        other.messages.add(from("Anna", "Hi all", NOW - 5));
        assertFalse(goes(other));
    }

    /** What was cleared was never seen, whatever becomes of the next one with the same name. */
    @Test
    public void whatWasClearedStaysNewWhenTheNextOneIsSwipedAway() {
        long place = SummaryItem.placeOf("app", "key");
        assertTrue(goes(whole("50 euro to X", NOW)));
        book.cleared(taken.marks, place);
        assertTrue(goes(whole("900 euro to Y", NOW + 1)));
        book.seen(place);
        assertEquals(1, waiting());
        assertTrue(book.newestFirst(NOW, null).stream().anyMatch(each -> each.waits() && each.text.startsWith("50")));

        long anna = SummaryItem.placeOf("chat", "anna");
        Notice.Message one = from("Anna", "Come now", NOW - 5);
        assertTrue(goes(chat(one)));
        book.cleared(taken.marks, anna);
        goes(chat(from("Anna", "ok bye", NOW - 4)));
        book.seen(anna);
        assertEquals(2, waiting());
        goes(chat(one, from("Anna", "ok bye", NOW - 4)));
        book.seen(anna);
        assertEquals("shown again, and then swiped away", 1, waiting());
    }

    /** Done took the notification away, and at that very moment one more came in and went with it. */
    @Test
    public void whatCameInWhileDoneTookItAwayStaysNew() {
        long anna = SummaryItem.placeOf("chat", "anna");
        goes(chat(from("Anna", "One", NOW - 5)));
        putAway();
        goes(chat(from("Anna", "One", NOW - 5), from("Anna", "Come now", NOW - 4)));
        book.cleared(Collections.emptyList(), anna);
        goes(chat(from("Anna", "Three", NOW - 3)));
        book.seen(anna);
        assertEquals(1, waiting());
        assertTrue(book.newestFirst(NOW, null).stream().anyMatch(each -> each.waits() && each.text.equals("Come now")));
    }

    /** Three in two seconds: the second waits its turn, and the third takes its place before that comes. */
    @Test
    public void whatWasReplacedWhileItWaitedStaysNewToo() {
        long place = SummaryItem.placeOf("app", "key");
        assertTrue(goes(whole("50 euro to X", NOW)));
        assertTrue(goes(whole("900 euro to Y", NOW + 1)));
        book.cleared(taken.marks, place);
        assertTrue(goes(whole("Rates", NOW + 2)));
        book.seen(place);
        assertEquals(2, waiting());
        assertTrue(book.newestFirst(NOW, null).stream().filter(SummaryItem::waits)
                .allMatch(each -> each.text.contains("euro")));
    }

    /** Or a noisy app would have a message here for each time. */
    @Test
    public void theSameWordsAgainAfterClearingAreStillOneLine() {
        for (int i = 0; i < 5; i++) {
            assertTrue(goes(whole("Motion", NOW + i)));
            book.cleared(taken.marks, SummaryItem.placeOf("app", "key"));
            sorter.gone("key");
        }
        assertEquals(1, waiting());
    }

    @Test
    public void whoWroteItIsKeptIfTheChatDoesNotSaySo() {
        Notice family = chat(from("Bob", "I am in hospital", NOW - 5));
        family.chat = "Family";
        assertTrue(goes(family));
        assertEquals("Bob", book.newestFirst(NOW, null).get(0).sender);
        family.chat = "Bob's party";
        family.messages.set(0, from("Bo", "Me too", NOW - 5));
        assertTrue(goes(family));
        assertTrue(book.newestFirst(NOW, null).stream().anyMatch(each -> each.sender.equals("Bo")));
        Notice counts = chat(from("Anna", "Hello", NOW - 4));
        counts.title = "Anna (2 messages)";
        assertTrue(goes(counts));
        assertTrue(book.newestFirst(NOW, null).stream().noneMatch(each -> each.sender.equals("Anna")));
        assertTrue(goes(chat(from("Anna", "Hi", NOW - 4))));
        assertEquals("it is above it already", "", book.newestFirst(NOW, null).get(0).sender);
    }

    @Test
    public void aSmallTextThatIsNotKeptIsToldWhenItGoes() {
        Notice ride = whole("Ride finished", NOW);
        ride.smallText = true;
        assertTrue(goes(ride));
        assertFalse(book.newestFirst(NOW, null).get(0).cut);
        Notice next = whole("Ride finished again", NOW + 1);
        next.smallText = true;
        next.toClear = true;
        assertTrue(goes(next));
        assertTrue(book.newestFirst(NOW, null).get(0).cut);
    }

    @Test
    public void onlyAChatWithSomethingNewBringsNews() {
        ClearRules.Found fresh = new ClearRules.Found(ClearRules.There.NEW, false, true);
        ClearRules.Found waits = new ClearRules.Found(ClearRules.There.WAITS, false, true);
        ClearRules.Found own = new ClearRules.Found(ClearRules.There.NEW, true, true);
        NoticeRules.Kept kept = new NoticeRules.Kept();
        assertTrue(ClearRules.bringsNews(kept, Arrays.asList(waits, fresh)));
        assertFalse(ClearRules.bringsNews(kept, Arrays.asList(waits, own)));
        kept.whole = true;
        assertFalse(ClearRules.bringsNews(kept, Collections.singletonList(fresh)));
    }

    // ---- By the owner's lists --------------------------------------------------------------

    private static ClearRules.Why why(Notice notice, boolean onQuiet, boolean clearing, OwnerLists lists) {
        return ClearRules.decide(notice, true, HIDDEN, onQuiet, clearing, lists);
    }

    private static ClearRules.Why byLists(Notice notice, OwnerLists lists) {
        return why(notice, false, true, lists);
    }

    private static final long ANNA = Notice.chatIdOf("chat", "anna@id");
    private static final OwnerLists.Entry CHAT_OF_ANNA = OwnerLists.Entry.chat("chat", ANNA, "Anna", false);

    @Test
    public void withoutQuietAndClearingAllOfItStays() {
        assertEquals(ClearRules.Why.STAYS, why(whole("Words", NOW), false, false, OwnerLists.NONE));
        assertEquals("nobody knows what is important", ClearRules.Why.STAYS, byLists(whole("Words", NOW), null));
        assertEquals("Quiet needs no lists", ClearRules.Why.QUIET, why(whole("Words", NOW), true, true, null));
    }

    @Test
    public void onlyWhatIsOnTheWhiteListStays() throws Exception {
        OwnerLists lists = OwnerLists.NONE.with(CHAT_OF_ANNA, true);
        Notice anna = chat(from("Anna", "Hi", NOW - 5));
        assertEquals(ClearRules.Why.STAYS, byLists(anna, lists));
        assertEquals("Quiet goes over it", ClearRules.Why.QUIET, why(anna, true, true, lists));
        assertEquals("also with its app on the black list", ClearRules.Why.STAYS,
                byLists(anna, lists.with(OwnerLists.Entry.app("chat"), false)));
        Notice bob = chat(from("Bob", "Hi", NOW - 5));
        bob.chatId = Notice.chatIdOf("chat", "bob@id");
        assertEquals("on no list", ClearRules.Why.LISTS, byLists(bob, lists));
        assertEquals(ClearRules.Why.LISTS, byLists(whole("Words", NOW), lists));
        assertEquals(ClearRules.Why.STAYS,
                byLists(whole("Words", NOW), lists.with(OwnerLists.Entry.app("app"), true)));
        Notice kind = whole("Words", NOW);
        kind.kindId = 7;
        OwnerLists.Entry seven = OwnerLists.Entry.kind("app", 7, "Seven");
        assertEquals(ClearRules.Why.STAYS, byLists(kind, lists.with(seven, true)));
        assertEquals("the kind goes before the app", ClearRules.Why.LISTS,
                byLists(kind, lists.with(OwnerLists.Entry.app("app"), true).with(seven, false)));
    }

    @Test
    public void aChatThatHidesWhichItIsStaysIfItCanBeTheImportantOne() throws Exception {
        Notice unknown = chat(from("Anna", "Hi", NOW - 5));
        unknown.chatId = 0;
        assertEquals(ClearRules.Why.LISTS, byLists(unknown, OwnerLists.NONE));
        OwnerLists lists = OwnerLists.NONE.with(CHAT_OF_ANNA, true);
        assertEquals(ClearRules.Why.STAYS, byLists(unknown, lists));
        assertEquals(ClearRules.Why.STAYS, byLists(unknown, lists.with(OwnerLists.Entry.app("chat"), false)));
        Notice backup = new Notice("chat", "backup", NOW);
        backup.text = "Backup done";
        assertEquals("not a chat", ClearRules.Why.LISTS, byLists(backup, lists));
    }

    @Test
    public void aReminderStaysUnlessItIsOnTheBlackList() throws Exception {
        for (String category : new String[] {"reminder", "event"}) {
            Notice notice = whole("Dentist at ten", NOW);
            notice.category = category;
            assertEquals(ClearRules.Why.STAYS, byLists(notice, OwnerLists.NONE));
            assertEquals(ClearRules.Why.LISTS,
                    byLists(notice, OwnerLists.NONE.with(OwnerLists.Entry.app("app"), false)));
            assertEquals(ClearRules.Why.QUIET, why(notice, true, true, OwnerLists.NONE));
        }
    }

    /** Whatever the lists say, also the black one. */
    @Test
    public void whatMayNeverGoStaysOnTheBlackListToo() throws Exception {
        OwnerLists black = OwnerLists.NONE.with(OwnerLists.Entry.app("app"), false);
        for (Consumer<Notice> change : Arrays.<Consumer<Notice>>asList(
                notice -> notice.kind = Notice.Kind.CALL, notice -> notice.kind = Notice.Kind.MISSED_CALL,
                notice -> notice.kind = Notice.Kind.ALARM, notice -> notice.lasting = true,
                notice -> notice.mustStay = true, notice -> notice.clearable = false,
                notice -> notice.notUnderstood = true, notice -> notice.ownLayout = true,
                notice -> notice.summary = true, notice -> notice.late = true,
                notice -> notice.text = "Sensitive notification content hidden")) {
            for (boolean onQuiet : new boolean[] {false, true}) {
                Notice notice = whole("Words", NOW);
                change.accept(notice);
                assertEquals(ClearRules.Why.STAYS, why(notice, onQuiet, true, black));
            }
        }
        assertEquals(ClearRules.Why.STAYS,
                ClearRules.decide(whole("Words", NOW), false, HIDDEN, true, true, black));
        assertEquals(ClearRules.Why.STAYS, ClearRules.decide(whole("Words", NOW), true, null, true, true, black));
    }

    @Test
    public void withoutWordsItGoesOnlyFromTheBlackList() throws Exception {
        OwnerLists black = OwnerLists.NONE.with(OwnerLists.Entry.app("app"), false);
        Notice secret = whole("Words", NOW);
        secret.secret = true;
        assertEquals(ClearRules.Why.LISTS, byLists(secret, black));
        assertEquals(ClearRules.Why.STAYS, byLists(secret, OwnerLists.NONE));
        assertEquals("Quiet alone is not enough", ClearRules.Why.STAYS, why(secret, true, false, black));
        assertFalse(ClearRules.mayGoWithoutWords(secret, true, null));
        assertFalse(ClearRules.mayGoWithoutWords(secret, false, black));
        assertFalse("it may be the important chat", ClearRules.mayGoWithoutWords(secret, true,
                black.with(OwnerLists.Entry.chat("app", 5, "Anna", false), true)));
        Notice inChat = chat(from("Anna", "Your login code is 482913", NOW - 5));
        assertFalse("a chat stays as a whole", ClearRules.mayGoWithoutWords(inChat, true,
                OwnerLists.NONE.with(OwnerLists.Entry.app("chat"), false)));

        for (Notice each : new Notice[] {secret, whole("Your login code is 482913", NOW + 1)}) {
            NoticeRules.Kept kept = sorter.sort(each, GuardianRules.NONE, NOW);
            sorter.gone("key");
            taken = book.take(kept, true, item -> true);
            assertTrue(ClearRules.allIsThere(kept, taken.found, true));
            assertFalse(ClearRules.allIsThere(kept, taken.found, false));
            SummaryItem line = book.newestFirst(NOW, null).stream()
                    .filter(item -> item.mark == taken.last).findFirst().get();
            assertEquals("", line.text + line.who);
            assertTrue(line.waits());
        }
        book.tidy(NOW, GuardianRules.NONE, 0);
        assertEquals("they stay in the Summary", 2, waiting());
        NoticeRules.Kept leftOut = sorter.sort(secret, GuardianRules.NONE, NOW);
        assertFalse(ClearRules.allIsThere(leftOut,
                new SummaryBook(new Nowhere()).take(leftOut, true, item -> false).found, true));
    }

    // ---- What the owner put away -----------------------------------------------------------

    private boolean isDone(Notice notice) {
        return book.isDone(NoticeRules.keep(notice, GuardianRules.NONE, NOW));
    }

    @Test
    public void onlyWhatIsDoneInFullMayGoAfterDone() {
        Notice.Message one = from("Anna", "One", NOW - 5);
        Notice.Message two = from("Anna", "Two", NOW - 4);
        goes(chat(one, two));
        assertFalse("it waits", isDone(chat(one, two)));
        putAway();
        assertTrue(isDone(chat(one, two)));
        assertTrue("with the owner's own reply", isDone(chat(one, mine("Yes", NOW - 3))));
        assertFalse("something new came in", isDone(chat(one, two, from("Anna", "Three", NOW - 3))));
        assertFalse("a code is not in the Summary in full",
                isDone(chat(one, from("Anna", "Your login code is 482913", NOW - 3))));
        assertFalse("nobody else in it", isDone(chat(mine("Yes", NOW - 3))));
        book.notDone(taken.marks);
        assertFalse("after Undo", isDone(chat(one, two)));
        book.later(taken.marks, NOW + 1_000);
        assertFalse("in Later", isDone(chat(one, two)));
        book.opened(taken.marks);
        assertFalse(isDone(chat(one, two)));
        book.later(taken.marks, NOW + 1_000);
        book.notLater(taken.marks);
        book.opened(taken.marks);
        assertFalse("seen, and nothing done", isDone(chat(one, two)));
    }

    @Test
    public void afterDoneAnotherOneWithOtherWordsStays() {
        goes(whole("50 euro to X", NOW));
        putAway();
        assertTrue(isDone(whole("50 euro to X", NOW)));
        assertFalse(isDone(whole("900 euro to Y", NOW + 1)));
        Notice other = new Notice("app", "other", NOW);
        other.title = "Title";
        other.text = "50 euro to X";
        assertFalse("in another place", isDone(other));
        assertEquals(1, book.placesOf(taken.marks).size());
        assertTrue(book.placesOf(taken.marks).contains(SummaryItem.placeOf("app", "key")));
        goes(chat(untimed("Hello")));
        putAway();
        assertTrue(isDone(chat(untimed("Hello"))));
    }
}
