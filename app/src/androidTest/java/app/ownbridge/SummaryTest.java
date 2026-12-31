// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The Summary on a virtual phone, with Android's real key store. Most notifications are handed to the listener as
 * Android would, because a test cannot swipe away or open those of another app.
 */
@RunWith(AndroidJUnit4.class)
public class SummaryTest {
    private static final String CHAT = "com.somebody.chat";
    private static final String MAIL = "com.somebody.mail";
    private static final String MONITOR = "com.somebody.monitor";
    /** Android's number for an app that was updated. It is not among those that apps can use by name. */
    private static final int BY_AN_UPDATE = 5;

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    public void startEmptyAndAwake() throws Exception {
        endEmpty();
        access(true);
        Guardian.check(context);
        GuardianLogTest.until("it did not wake", () -> Guardian.status(context) == GuardianState.Status.AWAKE);
    }

    @After
    public void endEmpty() throws Exception {
        access(false);
        GuardianLogTest.until("still connected", () -> Guardian.connectedNow() == null);
        GuardianLog.whileStill(context, LockedStorage.working(context)::erase);
        StoreWatch.look(context);
        GuardianLogTest.until("the store is still in trouble", () -> StoreWatch.last() == StoreTrouble.NONE);
        Guardian.startOver(context);
        context.getSharedPreferences("summary.folded", Context.MODE_PRIVATE).edit().clear().commit();
    }

    // ---- What goes in it ------------------------------------------------------------------

    @Test
    public void aRealNotificationComesIn() throws Exception {
        // Other words each time: one of an earlier run can still show, and what was erased may not come back.
        String words = "Some_words_" + System.currentTimeMillis();
        GuardianLogTest.shell("cmd notification post -t A_title sum-real " + words);
        GuardianLogTest.until("it is not there", () -> of("com.android.shell").stream()
                .flatMap(each -> each.messages.stream()).anyMatch(each -> each.text.equals(words)));
    }

    @Test
    public void aChatIsOneLineWithItsMessagesInFull() throws Exception {
        post(chat("anna", false, message("Anna", "One\nand more"), message("Anna", "Two")));
        SummaryLines.Line anna = only(CHAT);
        assertEquals(2, anna.fresh);
        assertEquals("Two", anna.messages.get(0).text);
        assertEquals("One\nand more", anna.messages.get(1).text);
        assertTrue("the log has the first line", GuardianLog.settled(context).stream()
                .anyMatch(each -> each.line.equals("One")));
    }

    @Test
    public void theFullestTextIsTaken() throws Exception {
        post(as(MAIL, "big", builder().setContentTitle("Bob").setContentText("Lunch")
                .setStyle(new Notification.BigTextStyle().bigText("Lunch\nAt one?"))));
        post(as(MAIL, "lines", builder().setContentTitle("Two").setContentText("2 new")
                .setStyle(new Notification.InboxStyle().addLine("First line").addLine("Second line"))));
        List<String> texts = new ArrayList<>();
        only(MAIL).messages.forEach(each -> texts.add(each.text));
        assertTrue(texts.toString(), texts.contains("Lunch\nAt one?"));
        assertTrue(texts.toString(), texts.contains("First line\nSecond line"));
    }

    @Test
    public void aCodeKeepsNoWordsAndACallAndMusicAreNotThere() throws Exception {
        post(as(MAIL, "code", builder().setContentTitle("Bank").setContentText("Hello")
                .setStyle(new Notification.BigTextStyle().bigText("Hello\nYour login code is 482913"))));
        post(as(CHAT, "call", builder().setContentTitle("Anna").setCategory(Notification.CATEGORY_CALL)));
        post(as(CHAT, "music", builder().setContentTitle("Song").setCategory(Notification.CATEGORY_TRANSPORT)));
        assertEquals("it stays on the screen, and there is nothing to read here", 0, of(MAIL).size());
        assertEquals(0, of(CHAT).size());
        post(chat("anna", false, message("Anna", "Hi"), message("Anna", "Your login code is 482913")));
        SummaryItem code = only(CHAT).newest();
        assertEquals("in a chat it has a line", LogEntry.Withheld.CODE, code.withheld);
        assertEquals("", code.text + code.who + code.sender);
    }

    // ---- Seen -----------------------------------------------------------------------------

    @Test
    public void openedOrSwipedAwayIsSeenAndAnythingElseIsNot() throws Exception {
        StatusBarNotification opened = chat("opened", false, message("Anna", "One"));
        StatusBarNotification updated = as(MAIL, "updated", builder().setContentTitle("Bob").setContentText("Two"));
        post(opened);
        post(updated);
        goes(updated, BY_AN_UPDATE);
        goes(opened, NotificationListenerService.REASON_CLICK);
        assertEquals("seen", 0, only(CHAT).fresh);
        assertEquals("nobody saw it", 1, only(MAIL).fresh);

        LockedStorage.restart();
        assertEquals("also after a restart", 0, only(CHAT).fresh);
        assertEquals(1, only(MAIL).fresh);
        assertEquals(1, look().lines.seen.stream().filter(each -> each.app.equals(CHAT)).count());
    }

    @Test
    public void takenBackByItsAppIsSeenUnlessItComesAgainAtOnce() throws Exception {
        StatusBarNotification anna = chat("anna", false, message("Anna", "One"));
        post(anna);
        goes(anna, NotificationListenerService.REASON_APP_CANCEL);
        post(anna);
        SystemClock.sleep(4_000);
        assertEquals("it only changed", 1, only(CHAT).fresh);
        goes(anna, NotificationListenerService.REASON_APP_CANCEL);
        GuardianLogTest.until("it was not seen", () -> only(CHAT).fresh == 0);
    }

    // ---- Erasing --------------------------------------------------------------------------

    @Test
    public void erasingTheLogErasesTheSummaryToo() throws Exception {
        StatusBarNotification anna = chat("anna", false, message("Anna", "One"));
        post(anna);
        assertEquals(1, of(CHAT).size());
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.erase(context, done)));
        assertEquals(0, of(CHAT).size());
        post(anna);
        assertEquals("it came back", 0, of(CHAT).size());
        LockedStorage.restart();
        post(anna);
        assertEquals("it came back after a restart", 0, of(CHAT).size());
    }

    /** Erased while the phone's clock was ahead. That must not count once the time has come. */
    @Test
    public void aTimeOfErasingThatIsStillToComeIsForgotten() throws Exception {
        endEmpty(); // Asleep, or the Guardian forgets that time itself when something real comes in.
        android.content.SharedPreferences saved = context.getSharedPreferences("guardian", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        saved.edit().putLong("log.erased.at", now + 5_000).putLong("summary.erased.at", now + 9_000).commit();
        assertEquals("a clock that is wrong forgets nothing", 0, LogNotes.summaryErasedAt(context, 1000));
        assertEquals(now + 9_000, LogNotes.summaryErasedAt(context, now + 9_000));
        assertEquals(0, LogNotes.summaryErasedAt(context, now));
        assertEquals(0, LogNotes.summaryErasedAt(context, now + 10_000));
        assertEquals(0, LogNotes.erasedAt(context, now + 10_000));
    }

    @Test
    public void erasingOnlyTheSummaryKeepsTheLog() throws Exception {
        StatusBarNotification anna = chat("anna", false, message("Anna", "One"));
        post(anna);
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.eraseSummary(context, done)));
        LockedStorage.restart();
        post(anna);
        assertEquals(0, of(CHAT).size());
        assertTrue(GuardianLog.settled(context).stream().anyMatch(each -> each.line.equals("One")));
        SystemClock.sleep(5);
        post(chat("anna", false, message("Anna", "Two")));
        assertEquals("a new one comes in", "Two", only(CHAT).newest().text);
    }

    @Test
    public void anAppThatIsLeftOutGoesFromItAtOnce() throws Exception {
        post(chat("anna", false, message("Anna", "One")));
        post(as(MAIL, "m", builder().setContentTitle("Bob").setContentText("Stays")));
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.leaveOut(context, CHAT, true, false, done)));
        assertEquals(0, of(CHAT).size());
        post(chat("anna", false, message("Anna", "Two")));
        assertEquals(0, of(CHAT).size());
        assertEquals(1, of(MAIL).size());
    }

    // ---- The owner's lists ----------------------------------------------------------------

    /** What Ben checks as 171, 172 and 176, all in one. */
    @Test
    public void theListsPutThingsAtTheTopAndAtTheBottom() throws Exception {
        post(chat("anna", false, message("Anna", "One")));
        post(chat("bob", false, message("Bob", "Two")));
        for (int i = 0; i < 5; i++) {
            post(as(MONITOR, "m" + i, builder().setContentTitle("Noise").setContentText("Heard " + i)));
        }
        post(as(MAIL, "e1", builder().setCategory(Notification.CATEGORY_EMAIL).setContentText("Letter one")));
        post(as(MAIL, "e2", builder().setCategory(Notification.CATEGORY_EMAIL).setContentText("Letter two")));
        assertEquals("each email has a line", 2, of(MAIL).size());
        assertEquals("the monitor has one", 5, only(MONITOR).fresh);
        assertTrue(in(look().lines.peopleAndApps, MONITOR));

        long anna = Notice.chatIdOf(CHAT, "anna");
        list(lists -> lists.with(OwnerLists.Entry.app(CHAT), false)
                .with(OwnerLists.Entry.chat(CHAT, anna, "Anna", false), true)
                .with(OwnerLists.Entry.kind(MONITOR, Notice.kindIdOf(MONITOR, "test"), ""), true));
        for (int i = 0; i < 2; i++) { // And once more after a restart.
            SummaryLines lines = look().lines;
            assertTrue(in(lines.forYou, MONITOR));
            assertEquals(1, lines.forYou.stream().filter(each -> each.key == anna).count());
            assertTrue("Bob is on the black list with his app", in(lines.theRest, CHAT));
            assertFalse(in(lines.peopleAndApps, CHAT));
            assertEquals("home hears of it at once", 2, GuardianLog.summaryCount().forYou);
            LockedStorage.restart();
        }
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.leaveOut(context, CHAT, true, false, done)));
        assertEquals("nothing of an app that is left out stays on a list", 1, lists().lists.white().size());
        assertEquals(0, lists().lists.black().size());
    }

    /** A kind has a name if Android knows it: the test's own notifications go through a real channel. */
    @Test
    public void aRealNotificationSaysWhatKindItIs() throws Exception {
        String words = "Of_a_kind_" + System.currentTimeMillis();
        GuardianLogTest.shell("cmd notification post -t A_title sum-kind " + words);
        GuardianLogTest.until("its kind is not there", () -> lists().kinds.stream()
                .anyMatch(each -> each.app.equals("com.android.shell") && !each.name.isEmpty()));
    }

    /** Lists from a newer OwnBridge, say. The Summary goes on, and says so. */
    @Test
    public void listsThatCannotBeReadAreToldAndNothingElseStops() throws Exception {
        list(lists -> lists.with(OwnerLists.Entry.app(CHAT), true));
        LockedStorage.working(context).guarded().put(RuleBook.LISTS, new byte[] {99});
        LockedStorage.restart();
        post(chat("anna", false, message("Anna", "One")));
        assertEquals("One", only(CHAT).newest().text);
        assertTrue(in(look().lines.peopleAndApps, CHAT));
        assertTrue(lists().listsAreLost);
        GuardianLog.askSoon();
        GuardianLogTest.until("home does not hear of it", () -> {
            GuardianLog.follow(context);
            return GuardianLog.rulesNow() == RuleBook.State.LISTS_LOST;
        });
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(shows(page, context.getString(R.string.lists_lost)));
        }
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.startListsAgain(context, done)));
        assertEquals(0, lists().lists.white().size());
        list(lists -> lists.with(OwnerLists.Entry.app(CHAT), true));
        assertTrue(in(look().lines.forYou, CHAT));
    }

    private static boolean in(List<SummaryLines.Line> lines, String app) {
        return lines.stream().anyMatch(each -> each.app.equals(app));
    }

    void list(GuardianLog.ListChange change) throws Exception {
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.changeLists(context, change, done)));
    }

    private GuardianLog.ListsLook lists() throws InterruptedException {
        return GuardianListsTest.look(context);
    }

    // ---- Done, Undo and Open --------------------------------------------------------------

    @Test
    public void doneAndUndoOnThePageAndWhatComesInMeanwhileStaysNew() throws Exception {
        post(chat("anna", false, message("Anna", "One")));
        look();
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(shows(page, "“One”"));
            post(chat("anna", false, message("Anna", "Two"))); // The page has not heard of it.
            look();
            press(page, "“One”", plural(R.plurals.summary_done, 1));
            GuardianLogTest.until("it was not put away", () -> only(CHAT).fresh == 1);
            assertEquals("Two", only(CHAT).newest().text);
            assertTrue(only(CHAT).messages.get(1).done != 0);
            assertNotNull(shows(page, "“Two”"));

            SystemClock.sleep(600); // The lines moved, so for a moment the buttons do nothing.
            press(page, "“Two”", plural(R.plurals.summary_done, 1));
            GuardianLogTest.until("it was not put away", () -> only(CHAT).fresh == 0);
            GuardianLogTest.until("there is no Undo", () -> undo(page, false));
            SystemClock.sleep(600);
            assertTrue(undo(page, true));
            GuardianLogTest.until("Undo did nothing", () -> only(CHAT).fresh == 1);
        }
        assertEquals("only the last Done", "Two", only(CHAT).front().text);
        LockedStorage.restart();
        assertEquals("also after a restart", 1, only(CHAT).fresh);
        assertEquals("anna", only(CHAT).chatName());
    }

    @Test
    public void notDoneBringsItBackFromTheFoldedPart() throws Exception {
        post(as(MONITOR, "m", builder().setContentTitle("Noise").setContentText("Heard it")));
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.changeSummary(context,
                summary -> summary.done(everyMark(summary), System.currentTimeMillis()), done)));
        assertEquals(0, only(MONITOR).fresh);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            tap(page, context.getString(R.string.summary_seen));
            press(page, "“Heard it”", context.getString(R.string.summary_not_done));
            GuardianLogTest.until("it did not come back", () -> only(MONITOR).fresh == 1);
        }
    }

    /** The app's own link opens the place, and only then it counts as seen. The rest of that app stays new. */
    @Test
    public void openGoesToTheLinkAndMarksOnlyWhatItOpened() throws Exception {
        post(as(MAIL, "one", builder().setContentTitle("Old").setContentText("Stays")));
        post(as(MAIL, "two", builder().setContentTitle("New").setContentText("Opens")
                .setContentIntent(toSettings(1))));
        assertNotNull(GuardianLog.links().to(only(MAIL).newest().mark));
        GuardianLogTest.shell("am start -W -a android.settings.SETTINGS"); // Once before, so that it opens quickly.
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            press(page, "“Opens”", context.getString(R.string.summary_open));
            GuardianLogTest.until("it does not count as seen", () -> only(MAIL).fresh == 1);
            assertEquals("Stays", only(MAIL).front().text);
            GuardianLogTest.shell("am force-stop com.android.settings"); // Then our page is in front again.
            GuardianLogTest.until("it does not look opened",
                    () -> find(page, context.getString(R.string.summary_acted_opened), false) != null);
            SystemClock.sleep(600);
            assertTrue(undo(page, true));
            GuardianLogTest.until("Undo did nothing", () -> only(MAIL).fresh == 2);
        } finally {
            GuardianLogTest.shell("am force-stop com.android.settings");
        }
    }

    /** No link and no shortcut: then it is the app, and nobody knows what was read in it. */
    @Test
    public void withoutALinkTheAppOpensAndTheLineStaysNew() throws Exception {
        post(as("com.android.settings", "s", builder().setContentTitle("Phone").setContentText("Look here")));
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            press(page, "“Look here”", context.getString(R.string.summary_open_app));
            SystemClock.sleep(2_000);
            assertTrue(only("com.android.settings").fresh > 0);
        } finally {
            GuardianLogTest.shell("am force-stop com.android.settings");
        }
    }

    @Test
    public void aLinkGoesToTheNewestThatUsesItAndNotToWhatIsGone() throws Exception {
        PendingIntent shared = toSettings(2);
        post(as(MAIL, "a", builder().setContentTitle("A").setContentText("First").setContentIntent(shared)));
        post(as(MONITOR, "b", builder().setContentTitle("B").setContentText("Second").setContentIntent(shared)));
        assertNull("it goes somewhere else now", GuardianLog.links().to(only(MAIL).newest().mark));
        assertEquals(shared, GuardianLog.links().to(only(MONITOR).newest().mark));

        post(as(CHAT, "c", builder().setContentTitle("C").setContentText("Third").setContentIntent(
                PendingIntent.getBroadcast(context, 3, new Intent("nothing").setPackage(context.getPackageName()),
                        PendingIntent.FLAG_IMMUTABLE))));
        assertNull("it opens no screen", GuardianLog.links().to(only(CHAT).newest().mark));

        long left = only(MONITOR).newest().mark;
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.leaveOut(context, MONITOR, true, false, done)));
        assertNull("it stays in memory", GuardianLog.links().to(left));
        post(as(MAIL, "d", builder().setContentTitle("D").setContentText("Fourth").setContentIntent(shared)));
        long erased = only(MAIL).newest().mark;
        assertEquals(shared, GuardianLog.links().to(erased));
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.eraseSummary(context, done)));
        assertNull("it stays in memory", GuardianLog.links().to(erased));
    }

    @Test
    public void moreOffersTheListsAndAsksWhere() throws Exception {
        post(chat("anna", false, message("Anna", "Hello")));
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            String white = list(R.string.lists_white);
            press(page, "“Hello”", context.getString(R.string.summary_more));
            GuardianLogTest.until("no menu", () -> inMenu(page, white, false));
            page.onActivity(activity -> assertTrue((activity.questions.question.getWindow().getAttributes().flags
                    & WindowManager.LayoutParams.FLAG_SECURE) != 0));
            assertFalse("a chat is never on the black list", inMenu(page, list(R.string.lists_black), false));
            assertTrue(inMenu(page, white, true));
            GuardianLogTest.until("it is not on the list", () -> in(look().lines.forYou, CHAT));
            assertNotNull("the card stays", shows(page, "“Hello”"));
            assertNotNull(shows(page, context.getString(R.string.summary_acted_white)));
            SystemClock.sleep(600); // The line moved to another part, so for a moment nothing can be pressed.
            assertTrue(undo(page, true));
            GuardianLogTest.until("it is still on the list", () -> in(look().lines.peopleAndApps, CHAT));

            long anna = only(CHAT).front().thread;
            list(lists -> lists.with(OwnerLists.Entry.chat(CHAT, anna, "Anna", false), true));
            page.recreate(); // So that it looks again.
            press(page, "“Hello”", context.getString(R.string.summary_more));
            GuardianLogTest.until("no menu", () -> inMenu(page, white, false));
            page.onActivity(activity -> assertTrue("it does not show that it is on it", described(
                    activity.questions.question.getWindow().getDecorView(), white).isSelected()));
            assertTrue(inMenu(page, white, true));
            GuardianLogTest.until("a second tap does not take it off", () -> in(look().lines.peopleAndApps, CHAT));
        }
    }

    /** The button of this list for the chat, as a screen reader says it. */
    private String list(int which) {
        return context.getString(R.string.log_line, context.getString(which), context.getString(R.string.summary_this_chat));
    }

    /** Whether the menu of a line has a button that is called this, or a line with these words. Presses it if asked to. */
    static boolean inMenu(ActivityScenario<SummaryActivity> page, String what, boolean press) {
        boolean[] there = new boolean[1];
        page.onActivity(activity -> {
            if (activity.questions.question != null && activity.questions.question.isShowing()) {
                View all = activity.questions.question.getWindow().getDecorView();
                View found = described(all, what);
                found = found != null ? found : GuardianLogTest.saying(all, what);
                there[0] = found != null && (!press || found.performClick());
            }
        });
        return there[0];
    }

    // ---- What stays visible of what was done, and folding -----------------------------------

    @Test
    public void aShortLineStaysWhereTheCardWasUntilThePageIsOpenedAnew() throws Exception {
        post(chat("anna", false, message("Anna", "Hello")));
        look();
        String done = context.getString(R.string.summary_acted_done);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            press(page, "“Hello”", plural(R.plurals.summary_done, 1));
            assertNotNull(shows(page, done));
            assertNull("the card is still there", find(page, "“Hello”", false));
            page.recreate(); // As when the phone is turned.
            assertNotNull("it was forgotten", shows(page, done));
            SystemClock.sleep(600);
            assertTrue(undo(page, true));
            assertNotNull(shows(page, "“Hello”"));
            SystemClock.sleep(600);
            press(page, "“Hello”", plural(R.plurals.summary_done, 1));
            assertNotNull(shows(page, done));
            post(chat("anna", false, message("Anna", "Something new")));
            assertEquals(1, only(CHAT).fresh);
            page.recreate(); // So that it looks again.
            assertNotNull("it is a card again", shows(page, "“Something new”"));
            assertNotNull("and Undo is there", shows(page, done));
        }
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(shows(page, "“Something new”"));
            assertNull(find(page, done, false));
        }
    }

    @Test
    public void aFoldedPartSaysHowMuchIsNewAndStaysFolded() throws Exception {
        post(chat("anna", false, message("Anna", "Hello")));
        look();
        String people = context.getString(R.string.summary_people);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(shows(page, "“Hello”"));
            tap(page, people);
            assertNull(find(page, "“Hello”", false));
            int many = look().lines.peopleAndApps.size();
            page.onActivity(activity -> assertNotNull("it does not say how many", described(
                    activity.findViewById(R.id.summary_content), plural(R.plurals.summary_folded, many))));
        }
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(shows(page, people));
            assertNull("it did not stay folded", find(page, "“Hello”", false));
            tap(page, people);
            assertNotNull(shows(page, "“Hello”"));
        }
    }

    /** The page is open and does not know yet that the link now goes to somebody else. */
    @Test
    public void aLinkThatIsUsedAgainWhileThePageIsOpenIsNotFollowed() throws Exception {
        PendingIntent shared = toSettings(4);
        post(as(MAIL, "a", builder().setContentTitle("A").setContentText("First").setContentIntent(shared)));
        look();
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            shows(page, "“First”");
            post(as(MONITOR, "b", builder().setContentTitle("B").setContentText("Second").setContentIntent(shared)));
            look();
            shows(page, "“First”");
            page.onActivity(activity -> assertTrue(openedCard(activity, "“First”").open.performClick()));
            SystemClock.sleep(2_000);
            assertEquals("nothing was opened, as there is no such app", 1, only(MAIL).fresh);
        }
    }

    /** The same page of Android again, for one that was read long ago. Then there is nothing to undo. */
    @Test
    public void openingWhatWasSeenBeforeMakesNothingNewByUndo() throws Exception {
        StatusBarNotification mail = as(MAIL, "m", builder().setContentTitle("Bob").setContentText("Read before")
                .setContentIntent(toSettings(5)));
        post(mail);
        goes(mail, NotificationListenerService.REASON_CANCEL);
        assertEquals(0, only(MAIL).fresh);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            tap(page, context.getString(R.string.summary_seen));
            shows(page, "“Read before”");
            page.onActivity(activity -> assertTrue(openedCard(activity, "“Read before”").open.performClick()));
            SystemClock.sleep(2_000);
            GuardianLogTest.shell("am force-stop com.android.settings");
            assertNotNull(shows(page, "“Read before”"));
            assertNull(find(page, context.getString(R.string.summary_acted_opened), false));
        } finally {
            GuardianLogTest.shell("am force-stop com.android.settings");
        }
    }

    /** Two quick taps on Done, with a new message in between: that one stays new, and so does Undo. */
    @Test
    public void aSecondTapOnDoneTakesNothingMore() throws Exception {
        post(chat("anna", false, message("Anna", "One")));
        look();
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            shows(page, "“One”");
            post(chat("anna", false, message("Anna", "Two")));
            look();
            String done = plural(R.plurals.summary_done, 1);
            page.onActivity(activity -> {
                View button = described(cardWith(activity, "“One”"), done);
                button.performClick();
                button.performClick();
            });
            GuardianLogTest.until("there is no Undo", () -> undo(page, false));
            shows(page, "“Two”");
            page.onActivity(activity -> {
                assertTrue("the page did not notice that the line changed", activity.movedAt > 0);
                activity.movedAt = SystemClock.elapsedRealtime(); // As at once after it, however slow this phone is.
                described(cardWith(activity, "“Two”"), done).performClick();
            });
            SystemClock.sleep(1_000);
            assertEquals("Two", only(CHAT).front().text);
            assertEquals(1, only(CHAT).fresh);
            assertTrue("Undo went away", undo(page, false));
        }
    }

    static boolean dialogOf(ActivityScenario<SummaryActivity> page, int choices) {
        boolean[] there = new boolean[1];
        page.onActivity(activity -> there[0] = activity.questions.question != null
                && activity.questions.question.isShowing()
                && activity.questions.question.getListView().getCount() == choices);
        return there[0];
    }

    private PendingIntent toSettings(int number) {
        return PendingIntent.getActivity(context, number, new Intent(Settings.ACTION_SETTINGS),
                PendingIntent.FLAG_IMMUTABLE);
    }

    List<Long> everyMark(SummaryBook summary) {
        List<Long> marks = new ArrayList<>();
        summary.newestFirst(System.currentTimeMillis(), null).forEach(each -> marks.add(each.mark));
        return marks;
    }

    private String plural(int words, int many) {
        return context.getResources().getQuantityString(words, many, many);
    }

    /** Presses the button with this description on the card that has these words. */
    static void press(ActivityScenario<SummaryActivity> page, String words, String button) throws Exception {
        shows(page, words);
        boolean[] there = new boolean[1];
        page.onActivity(activity -> {
            there[0] = described(cardWith(activity, words), button) != null;
            if (!there[0]) { // Only Done is on a line that is not opened out.
                assertTrue(cardWith(activity, words).card.performClick());
                activity.movedAt = 0; // The test need not wait until nobody can tap by mistake.
            }
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        shows(page, words);
        page.onActivity(activity -> {
            View found = described(cardWith(activity, words), button);
            assertNotNull("no button " + button, found);
            assertTrue(found.performClick());
        });
    }

    private static SummaryCard cardWith(SummaryActivity activity, String words) {
        View card = saying(activity.findViewById(R.id.summary_content), words);
        while (card.getParent() != activity.findViewById(R.id.summary_content)) {
            card = (View) card.getParent();
        }
        ListView list = (ListView) card.getParent();
        int at = list.indexOfChild(card); // The messages of a line that is opened out stand under its card.
        while (!(list.getChildAt(at) instanceof SummaryCard)) {
            at--;
        }
        return (SummaryCard) list.getChildAt(at);
    }

    /** Opens it out if it is not. Its buttons are only there then. */
    private static SummaryCard openedCard(SummaryActivity activity, String words) {
        SummaryCard card = cardWith(activity, words);
        if (!card.open.hasOnClickListeners()) {
            assertTrue(card.card.performClick());
            assertTrue("a second tap could be for a button", SystemClock.elapsedRealtime() - activity.movedAt < 500);
            activity.movedAt = 0;
            ListView list = activity.findViewById(R.id.summary_content);
            list.measure(View.MeasureSpec.makeMeasureSpec(list.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(list.getHeight(), View.MeasureSpec.EXACTLY));
            list.layout(list.getLeft(), list.getTop(), list.getRight(), list.getBottom());
            card = cardWith(activity, words);
        }
        return card;
    }

    /** The words of a message can have who wrote it in front, between quotes of its own. */
    private static TextView saying(View view, String words) {
        if (view instanceof TextView) {
            String all = ((TextView) view).getText().toString();
            return all.equals(words) || words.startsWith("“") && all.endsWith(" " + words) ? (TextView) view : null;
        }
        TextView found = null;
        for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup) view).getChildCount() && found == null; i++) {
            found = saying(((ViewGroup) view).getChildAt(i), words);
        }
        return found;
    }

    private static View described(View in, String what) {
        if (in.getVisibility() == View.VISIBLE && what.contentEquals(
                in.getContentDescription() == null ? "" : in.getContentDescription())) {
            return in;
        }
        View found = null;
        for (int i = 0; in instanceof ViewGroup && i < ((ViewGroup) in).getChildCount() && found == null; i++) {
            found = described(((ViewGroup) in).getChildAt(i), what);
        }
        return found;
    }

    /** Whether Undo is there, at the bottom or beside what was done, and presses it if asked to. */
    boolean undo(ActivityScenario<SummaryActivity> page, boolean press) {
        boolean[] there = new boolean[1];
        page.onActivity(activity -> {
            TextView undo = GuardianLogTest.saying(activity.findViewById(R.id.summary_undo),
                    context.getString(R.string.summary_undo));
            there[0] = undo != null && (!press || undo.performClick());
        });
        for (int row = 0; !there[0]; row++) {
            int at = row;
            boolean[] more = new boolean[1];
            page.onActivity(activity -> {
                ListView list = activity.findViewById(R.id.summary_content);
                more[0] = at < list.getCount();
                list.setSelection(at);
            });
            if (!more[0]) {
                return false;
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            page.onActivity(activity -> {
                TextView undo = shownUndo(activity.findViewById(R.id.summary_content));
                there[0] = undo != null && (!press || undo.performClick());
            });
        }
        return true;
    }

    /** Every card has one, and it is only there if something was done. */
    private TextView shownUndo(View in) {
        if (in.getVisibility() != View.VISIBLE) {
            return null;
        }
        if (in instanceof TextView && context.getString(R.string.summary_undo).contentEquals(
                ((TextView) in).getText())) {
            return (TextView) in;
        }
        TextView found = null;
        for (int i = 0; in instanceof ViewGroup && i < ((ViewGroup) in).getChildCount() && found == null; i++) {
            found = shownUndo(((ViewGroup) in).getChildAt(i));
        }
        return found;
    }

    // ---- The page and the icon ------------------------------------------------------------

    @Test
    public void thePageOpensAChatOutAndCannotBePictured() throws Exception {
        post(chat("dads", true, message("Bob", "First\nwww.example.com/now"), message("Eve", "Second")));
        StatusBarNotification mail = as(MAIL, "m", builder().setContentTitle("Bob").setContentText("Was seen"));
        post(mail);
        goes(mail, NotificationListenerService.REASON_CANCEL);
        look();
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            HelpTest.opens(page, R.id.summary_page, HelpActivity.Subject.SUMMARY, 1);
            page.onActivity(activity -> assertTrue((activity.getWindow().getAttributes().flags
                    & WindowManager.LayoutParams.FLAG_SECURE) != 0));
            String longOne = "“First\nwww.example.com/now”";
            assertNotNull(shows(page, "“Second”"));
            assertNull(find(page, longOne, false));
            tap(page, "“Second”");
            TextView words = shows(page, longOne);
            assertEquals("no links", 0, words.getUrls().length);
            assertNull(words.getMovementMethod());
            assertFalse(words.isTextSelectable());
            assertNotNull(shows(page, "“Bob”"));

            assertNull("what was seen is folded away", find(page, "“Was seen”", false));
            tap(page, context.getString(R.string.summary_seen));
            assertNotNull(shows(page, "“Was seen”"));
        }
    }

    /** What was at the bottom of the page is behind the three dots now, and each line leads somewhere. */
    @Test
    public void theThreeDotsAtTheTopHaveAllTheTools() throws Exception {
        post(chat("anna", false, message("Anna", "Hello")));
        look();
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            shows(page, "“Hello”");
            openTools(page);
            HelpTest.leadsTo(GuardianListsActivity.class, page, activity -> activity.menu.line(R.id.summary_menu_lists));
            openTools(page);
            HelpTest.leadsTo(ClearingActivity.class, page, activity -> activity.menu.line(R.id.summary_menu_clearing));
            post(chat("anna", false, message("Anna", "Hello again")));
            look();
            openTools(page);
            page.onActivity(activity -> assertTrue(activity.menu.line(R.id.summary_menu_look).performClick()));
            shows(page, "“Hello again”");
            openTools(page);
            page.onActivity(activity -> assertTrue(activity.menu.line(R.id.summary_menu_erase).performClick()));
            assertEquals("erasing asks first", 1, of(CHAT).size());
        }
    }

    private static void openTools(ActivityScenario<SummaryActivity> page) throws Exception {
        GuardianLogTest.until("the page is not in front", () -> {
            boolean[] there = new boolean[1];
            page.onActivity(activity -> there[0] = activity.hasWindowFocus());
            return there[0];
        });
        page.onActivity(activity -> assertTrue(activity.findViewById(R.id.summary_dots).performClick()));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync(); // Android cannot shut a menu that is not drawn yet.
    }

    /** One message is read on its own line, and its buttons are only there once it is opened out. */
    @Test
    public void aLineHasOnlyDoneUntilItIsOpened() throws Exception {
        post(chat("dads", true, message("Bob", "Lunch")));
        look();
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            shows(page, "“Bob” “Lunch”");
            page.onActivity(activity -> {
                SummaryCard card = cardWith(activity, "“Lunch”");
                assertNotNull(described(card, plural(R.plurals.summary_done, 1)));
                assertFalse(card.open.isShown() || card.later.isShown() || card.quiet.isShown() || card.more.isShown());
                card = openedCard(activity, "“Lunch”");
                assertTrue(card.open.isShown() && card.later.isShown() && card.more.isShown());
                assertTrue(card.done.isShown());
            });
            assertNotNull(shows(page, "“Dads”"));
            page.onActivity(activity -> assertEquals("the number at the top",
                    context.getString(R.string.summary_count_new, activity.waiting()),
                    ((TextView) activity.findViewById(R.id.summary_count)).getText().toString()));
        }
    }

    /** The time of a reminder from yesterday is long. It must not push out whose it is. */
    @Test
    public void aLongTimeLeavesRoomForTheName() throws Exception {
        post(chat("anna", false, message("Anna of the garden", "Hello")));
        look();
        long due = System.currentTimeMillis() - 26 * SummaryBook.HOUR_MS;
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.changeSummary(context,
                summary -> summary.later(everyMark(summary), due), done)));
        GuardianLogTest.until("it did not come back", () -> look().lines.reminders.size() > 0);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            TextView name = shows(page, "“Anna of the garden”");
            page.onActivity(activity -> assertTrue("no room for the name: " + name.getWidth(), name.getWidth()
                    >= name.getPaint().measureText("“Anna of the garden”")));
        }
    }

    @Test
    public void quietHasAButtonAndAsksForHowLong() throws Exception {
        post(as("com.android.settings", "s", builder().setContentTitle("Phone").setContentText("Look here")));
        look();
        String name = GuardianLogActivity.nameOf(context.getPackageManager(), "com.android.settings");
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            press(page, "“Look here”", context.getString(R.string.summary_more_quiet, OneLine.inQuotes(name)));
            GuardianLogTest.until("it does not ask for how long", () -> dialogOf(page, 3));
        }
    }

    /** The icon in the bar has the number of the page, and opens the page. */
    @Test
    public void theIconInTheBarCountsAndOpensThePage() throws Exception {
        StatusBarNotification anna = chat("anna", false, message("Anna", "One"), message("Anna", "Two"));
        post(anna);
        assertEquals(2, only(CHAT).fresh);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            GuardianLogTest.until("it does not say how many", () -> onTheBar(home).equals(
                    plural(R.plurals.summary_on_the_bar, look().lines.waiting())));
            HelpTest.leadsTo(SummaryActivity.class, home, activity -> activity.findViewById(R.id.tab_summary));
            assertEquals("", GuardianLogTest.change(done -> GuardianLog.eraseSummary(context, done)));
            GuardianLogTest.until("it still counts", () -> {
                int left = look().lines.waiting(); // The virtual phone's own apps can have something too.
                return onTheBar(home).equals(left == 0 ? context.getString(R.string.summary)
                        : plural(R.plurals.summary_on_the_bar, left));
            });
        }
    }

    private static String onTheBar(ActivityScenario<HomeActivity> home) {
        String[] says = new String[1];
        home.onActivity(activity -> says[0] = activity.findViewById(R.id.tab_summary).getContentDescription().toString());
        return says[0];
    }

    @Test
    public void aPageThatCannotTellDoesNotSayThatAllIsWell() throws Exception {
        access(false);
        GuardianLogTest.until("still connected", () -> Guardian.connectedNow() == null);
        // The virtual phone's own apps may have put something in it.
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.eraseSummary(context, done)));
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(shows(page, context.getString(R.string.summary_no_access)));
            assertNotNull(shows(page, context.getString(R.string.summary_nothing_known)));
            assertNull(find(page, context.getString(R.string.summary_nothing_new), false));
            page.onActivity(activity -> assertEquals(context.getString(R.string.summary_count_not_known),
                    ((TextView) activity.findViewById(R.id.summary_count)).getText().toString()));
        }
    }

    /** The virtual phone's own apps can have something waiting too, so this counts from what there is. */
    @Test
    public void theIconSaysHowMuchWaitsAndGoesDown() throws Exception {
        StatusBarNotification anna = chat("anna", false, message("Anna", "One"), message("Anna", "Two"));
        post(anna);
        post(as(MAIL, "m", builder().setContentTitle("Bob").setContentText("Three")));
        assertEquals(2, only(CHAT).fresh);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            int before = saysHowMuchWaits(home);
            goes(anna, NotificationListenerService.REASON_CANCEL);
            assertEquals(0, only(CHAT).fresh); // Looking also saves it.
            int after = saysHowMuchWaits(home);
            assertTrue(after + " after " + before, after >= 1);
            LockedStorage.restart(); // As when the app starts again: what is saved is counted.
            assertEquals(0, only(CHAT).fresh);
            assertEquals(1, only(MAIL).fresh);
            saysHowMuchWaits(home);
        }
    }

    /** Asks anew each time, because the virtual phone's own apps can post something in between. */
    private int saysHowMuchWaits(ActivityScenario<HomeActivity> home) throws Exception {
        int[] waiting = new int[1];
        GuardianLogTest.until("the icon says something else", () -> {
            waiting[0] = look().lines.waiting();
            String words = context.getString(R.string.summary_count_new, waiting[0]);
            boolean[] there = new boolean[1];
            home.onActivity(activity -> there[0] = GuardianLogTest.saying(
                    activity.findViewById(R.id.place_summary), words) != null);
            return there[0];
        });
        return waiting[0];
    }

    // ---- Helpers --------------------------------------------------------------------------

    GuardianLog.SummaryLook look() throws InterruptedException {
        CountDownLatch finished = new CountDownLatch(1);
        GuardianLog.SummaryLook[] seen = new GuardianLog.SummaryLook[1];
        GuardianLog.lookAtSummary(context, found -> {
            seen[0] = found;
            finished.countDown();
        });
        assertTrue(finished.await(10, TimeUnit.SECONDS));
        assertEquals("", seen[0].trouble);
        return seen[0];
    }

    List<SummaryLines.Line> of(String app) throws InterruptedException {
        List<SummaryLines.Line> found = new ArrayList<>();
        for (List<SummaryLines.Line> each : look().lines.all()) {
            each.stream().filter(line -> line.app.equals(app)).forEach(found::add);
        }
        return found;
    }

    SummaryLines.Line only(String app) throws InterruptedException {
        List<SummaryLines.Line> found = of(app);
        assertEquals(1, found.size());
        return found.get(0);
    }

    Notification.Builder builder() {
        return new Notification.Builder(context, "test").setSmallIcon(R.drawable.ic_guardian);
    }

    private long lastSent;

    Notification.MessagingStyle.Message message(String sender, String words) {
        lastSent = Math.max(lastSent + 1, System.currentTimeMillis());
        return new Notification.MessagingStyle.Message(words, lastSent,
                new Person.Builder().setName(sender).setKey(sender).build());
    }

    StatusBarNotification chat(String id, boolean group, Notification.MessagingStyle.Message... messages) {
        Notification.MessagingStyle style = new Notification.MessagingStyle(
                new Person.Builder().setName("Me").setKey("me").build()).setGroupConversation(group);
        if (group) {
            style.setConversationTitle("Dads");
        }
        for (Notification.MessagingStyle.Message each : messages) {
            style.addMessage(each);
        }
        return as(CHAT, id, builder().setCategory(Notification.CATEGORY_MESSAGE).setShortcutId(id).setStyle(style));
    }

    static StatusBarNotification as(String app, String tag, Notification.Builder made) {
        return new StatusBarNotification(app, app, 1, tag, 10_123, 1, 0, made.build(), Process.myUserHandle(),
                System.currentTimeMillis());
    }

    static void post(StatusBarNotification notification) {
        Guardian.connectedNow().onNotificationPosted(notification);
    }

    private static void goes(StatusBarNotification notification, int reason) {
        Guardian.connectedNow().onNotificationRemoved(notification, null, reason);
    }

    /** What the page shows once it does, wherever it is on the page. */
    static TextView shows(ActivityScenario<SummaryActivity> page, String words) throws Exception {
        TextView[] found = new TextView[1];
        GuardianLogTest.until("the page does not show " + words, () -> {
            found[0] = find(page, words, false);
            return found[0] != null;
        });
        return found[0];
    }

    /** Looks through the whole list, screen by screen, and taps what it finds if asked to. */
    private static TextView find(ActivityScenario<SummaryActivity> page, String words, boolean tap) {
        TextView[] found = new TextView[1];
        int[] rows = new int[1];
        page.onActivity(activity -> rows[0] = ((ListView) activity.findViewById(R.id.summary_content)).getCount());
        for (int i = 0; i < rows[0] && found[0] == null; i++) {
            int row = i;
            page.onActivity(activity ->
                    ((ListView) activity.findViewById(R.id.summary_content)).setSelection(row));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            page.onActivity(activity -> {
                ListView list = activity.findViewById(R.id.summary_content);
                found[0] = saying(list, words);
                if (found[0] != null && tap) {
                    View pressed = found[0]; // The words do nothing themselves, but what they stand on does.
                    while (!pressed.isClickable()) {
                        pressed = (View) pressed.getParent();
                    }
                    assertTrue(pressed.performClick());
                    activity.movedAt = 0; // The test need not wait until nobody can tap by mistake.
                }
            });
        }
        return found[0];
    }

    private static void tap(ActivityScenario<SummaryActivity> page, String words) {
        assertNotNull(find(page, words, true));
    }

    private void access(boolean on) throws Exception {
        GuardianLogTest.shell("cmd notification " + (on ? "allow_listener " : "disallow_listener ")
                + Guardian.listenerName(context).flattenToString());
        GuardianLogTest.until("the access did not change", () -> Guardian.hasAccess(context) == on);
    }
}
