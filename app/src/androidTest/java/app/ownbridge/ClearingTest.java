// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.content.Context;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ListView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Clearing by the owner's lists on a virtual phone, and what Done takes away, with real notifications. They come from
 * the phone's own shell, which counts as an app here, as in {@link QuietTest}.
 */
@RunWith(AndroidJUnit4.class)
public class ClearingTest {
    private static final String SHELL = "com.android.shell";
    private static final OwnerLists.Entry THE_SHELL = OwnerLists.Entry.app(SHELL);
    private static final OwnerLists.Entry ANOTHER = OwnerLists.Entry.app("com.somebody.else");

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final SummaryTest summary = new SummaryTest();
    private final String run = Long.toString(System.currentTimeMillis(), 36);
    /** What this test posted, to take it away again. */
    private final Set<String> posted = new HashSet<>();

    @Before
    public void startEmptyAndAwake() throws Exception {
        summary.startEmptyAndAwake();
        Clearer.countsAsAnApp = SHELL;
        assertEquals(ClearingState.OFF, GuardianLog.clearingNow(context));
    }

    @After
    public void endEmpty() throws Exception {
        GuardianListener listener = Guardian.connectedNow();
        if (listener != null) {
            for (StatusBarNotification each : listener.getActiveNotifications()) {
                if (posted.contains(each.getTag())) {
                    listener.cancelNotification(each.getKey());
                }
            }
        }
        Clearer.countsAsAnApp = "";
        summary.endEmpty();
        assertEquals("erasing the store ends it", ClearingState.OFF, GuardianLog.clearingNow(context));
        context.getSharedPreferences("guardian", Context.MODE_PRIVATE).edit().remove("had.access").commit();
    }

    // ---- Helpers --------------------------------------------------------------------------

    private void start(OwnerLists.Entry white) throws Exception {
        if (white != null) {
            summary.list(lists -> lists.with(white, true));
        }
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.startClearing(context, white == null, done)));
        assertEquals(ClearingState.ON, GuardianLog.clearingNow(context));
    }

    private void stop() throws Exception {
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.stopClearing(context, done)));
        assertEquals(ClearingState.OFF, GuardianLog.clearingNow(context));
    }

    private void post(String tag, String words) throws Exception {
        posted.add(run + tag);
        GuardianLogTest.shell("cmd notification post -t A_title " + run + tag + " " + words + run);
    }

    private StatusBarNotification showing(String tag) {
        for (StatusBarNotification each : Guardian.connectedNow().getActiveNotifications()) {
            if ((run + tag).equals(each.getTag())) {
                return each;
            }
        }
        return null;
    }

    private SummaryItem inSummary(String words) throws Exception {
        for (SummaryLines.Line line : summary.of(SHELL)) {
            for (SummaryItem each : line.messages) {
                if (each.text.equals(words + run)) {
                    return each;
                }
            }
        }
        return null;
    }

    private void untilInSummary(String words) throws Exception {
        GuardianLogTest.until("it is not in the Summary: " + words, () -> inSummary(words) != null);
    }

    private void staysOnTheScreen(String tag, String words) throws Exception {
        post(tag, words);
        untilInSummary(words);
        SystemClock.sleep(2_000);
        assertNotNull("it went: " + words, showing(tag));
    }

    private void goesToTheSummary(String tag, String words) throws Exception {
        post(tag, words);
        untilInSummary(words);
        GuardianLogTest.until("it still shows: " + words, () -> showing(tag) == null);
        assertTrue("nobody saw it, so it is new", inSummary(words).waits());
    }

    // ---- By the lists ---------------------------------------------------------------------

    @Test
    public void onlyWhatIsNotImportantGoesAndStopStopsIt() throws Exception {
        staysOnTheScreen("before", "Was_here_");
        start(ANOTHER);
        goesToTheSummary("one", "Hello_");
        assertNotNull("what was there already stays", showing("before"));
        LockedStorage.restart(); // As when the app starts again.
        assertTrue("saved before it went", inSummary("Hello_").waits());
        assertEquals("it goes on after a restart", ClearingState.ON, GuardianLog.clearingNow(context));
        goesToTheSummary("two", "Again_");

        summary.list(lists -> lists.with(THE_SHELL, true));
        staysOnTheScreen("white", "Important_");
        summary.list(lists -> lists.without(THE_SHELL));
        goesToTheSummary("three", "Not_any_more_");

        stop();
        staysOnTheScreen("four", "After_stop_");
        LockedStorage.restart();
        staysOnTheScreen("five", "After_a_restart_");
        assertEquals(ClearingState.OFF, GuardianLog.clearingNow(context));
    }

    @Test
    public void aLoginCodeGoesOnlyFromTheBlackListAndThenWithoutItsWords() throws Exception {
        start(ANOTHER);
        post("code", "Your_login_code_is_482913_");
        GuardianLogTest.until("the code did not come in", () -> showing("code") != null);
        goesToTheSummary("last", "Words_");
        assertNotNull("a code stays", showing("code"));
        assertEquals(0, withoutWords());

        summary.list(lists -> lists.with(THE_SHELL, false));
        post("black", "Your_login_code_is_604518_");
        GuardianLogTest.until("it has no line", () -> withoutWords() == 1);
        GuardianLogTest.until("it still shows", () -> showing("black") == null);
        assertNull("no words of it are kept", inSummary("Your_login_code_is_604518_"));
    }

    private long withoutWords() throws Exception {
        return summary.of(SHELL).stream().flatMap(line -> line.messages.stream())
                .filter(each -> each.withheld == LogEntry.Withheld.CODE).count();
    }

    @Test
    public void anEmptyWhiteListIsRefusedUnlessTheOwnerMeansIt() throws Exception {
        assertFalse(GuardianLogTest.change(done -> GuardianLog.startClearing(context, false, done)).isEmpty());
        assertEquals(ClearingState.OFF, GuardianLog.clearingNow(context));
        staysOnTheScreen("one", "Stays_");
        start(null);
        goesToTheSummary("two", "Goes_");
    }

    @Test
    public void aWhiteListThatBecomesEmptyStopsIt() throws Exception {
        start(ANOTHER);
        summary.list(lists -> lists.without(ANOTHER));
        assertEquals(ClearingState.OFF, GuardianLog.clearingNow(context));
        staysOnTheScreen("one", "Stays_");
        LockedStorage.restart();
        summary.only(SHELL);
        assertEquals(ClearingState.OFF, GuardianLog.clearingNow(context));
    }

    @Test
    public void whileTheListsCannotBeReadItIsPausedAndHomeSaysSo() throws Exception {
        start(ANOTHER);
        LockedStorage.working(context).guarded().put(RuleBook.LISTS, new byte[] {99});
        LockedStorage.restart();
        staysOnTheScreen("one", "Stays_");
        assertEquals(ClearingState.PAUSED, GuardianLog.clearingNow(context));
        String words = InfoStrip.wordsFor(context, News.LISTS_LOST);
        assertEquals(context.getString(R.string.news_with_clearing, context.getString(R.string.news_lists_lost)),
                words);
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.startListsAgain(context, done)));
        assertEquals("with new lists the owner has to say so again", ClearingState.OFF,
                GuardianLog.clearingNow(context));
    }

    @Test
    public void withoutAccessEveryPageSaysThatItIsPaused() throws Exception {
        start(ANOTHER);
        assertEquals(ClearingState.ON, InfoStrip.clearingNow(context));
        GuardianLogTest.shell("cmd notification disallow_listener "
                + Guardian.listenerName(context).flattenToString());
        GuardianLogTest.until("it still has access", () -> !Guardian.hasAccess(context));
        assertEquals(ClearingState.PAUSED, InfoStrip.clearingNow(context));
        assertEquals(News.CLEARING_WITHOUT_ACCESS, InfoStrip.newsNow(context, Guardian.status(context)));
        try (ActivityScenario<ClearingActivity> page = ActivityScenario.launch(ClearingActivity.class)) {
            page.onActivity(activity -> {
                View content = activity.findViewById(R.id.clearing_content);
                assertNotNull(GuardianLogTest.saying(content, context.getString(R.string.clearing_paused)));
                assertNotNull("it can still be stopped",
                        GuardianLogTest.saying(content, context.getString(R.string.clearing_stop)));
            });
        }
        stop();
        assertEquals(ClearingState.OFF, InfoStrip.clearingNow(context));
    }

    /** The word outside the store alone, or the switch in it alone, does nothing. */
    @Test
    public void oneOfTheTwoWordsIsNotEnough() throws Exception {
        summary.list(lists -> lists.with(ANOTHER, true));
        assertTrue(QuietNotes.writeByLists(context, true));
        staysOnTheScreen("one", "Stays_");
        assertFalse("nobody switched it on, so that word goes", QuietNotes.mayClearByLists(context));

        start(ANOTHER);
        assertTrue(QuietNotes.writeByLists(context, false));
        staysOnTheScreen("two", "Stays_too_");
    }

    @Test
    public void stopEndsQuietToo() throws Exception {
        start(THE_SHELL);
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.startQuiet(context, SHELL, 1, done)));
        goesToTheSummary("one", "On_quiet_");
        stop();
        assertTrue(GuardianLog.quietNow(context).isEmpty());
        staysOnTheScreen("two", "After_stop_");
    }

    // ---- Done -----------------------------------------------------------------------------

    private void done(String... words) throws Exception {
        List<Long> marks = new ArrayList<>();
        for (String each : words) {
            marks.add(inSummary(each).mark);
        }
        List<Long> gone = Collections.synchronizedList(new ArrayList<>());
        assertEquals("", GuardianLogTest.change(finished -> GuardianLog.putAway(context, marks, gone, finished)));
        assertEquals(words.length, gone.size());
    }

    @Test
    public void doneTakesItsNotificationAwayAndNoOther() throws Exception {
        staysOnTheScreen("one", "First_");
        staysOnTheScreen("two", "Second_");
        done("First_");
        GuardianLogTest.until("it still shows", () -> showing("one") == null);
        SystemClock.sleep(1_000);
        assertNotNull(showing("two"));
        assertTrue("it is done, and nothing else", inSummary("First_").done != 0);
        assertTrue(inSummary("Second_").waits());
        assertTrue("it was seen, so it does not count as cleared", QuietNotes.cleared(context).isEmpty());
    }

    @Test
    public void aChatOfWhichOnlyAPartIsDoneStays() throws Exception {
        posted.add(run + "chat");
        GuardianLogTest.shell("cmd notification post -S messaging --conversation Dads --message Bob:One_" + run
                + " --message Eve:Two_" + run + " " + run + "chat text");
        untilInSummary("One_");
        untilInSummary("Two_");
        done("One_");
        SystemClock.sleep(2_000);
        assertNotNull(showing("chat"));
        done("Two_");
        GuardianLogTest.until("it still shows", () -> showing("chat") == null);
    }

    @Test
    public void doneForAWholePartPutsAwayWhatIsInItAndUndoBringsItBack() throws Exception {
        staysOnTheScreen("one", "First_");
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hello")));
        summary.only("com.somebody.chat");
        summary.list(lists -> lists.with(THE_SHELL, true));
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(SummaryTest.shows(page, context.getString(R.string.summary_people)));
            String done = context.getResources().getQuantityString(R.plurals.summary_done_part, 1, 1,
                    context.getString(R.string.summary_people));
            SystemClock.sleep(1_000); // Just after the lines moved, the buttons do nothing.
            GuardianLogTest.until("there is no Done for the part", () -> press(page, done));
            GuardianLogTest.until("it is not done", () -> summary.only("com.somebody.chat").fresh == 0);
            assertTrue("another part", inSummary("First_").waits());
            GuardianLogTest.until("there is no Undo", () -> summary.undo(page, true));
            GuardianLogTest.until("Undo did nothing", () -> summary.only("com.somebody.chat").fresh == 1);
        }
    }

    private static boolean press(ActivityScenario<SummaryActivity> page, String what) {
        boolean[] pressed = new boolean[1];
        page.onActivity(activity -> {
            ArrayList<View> found = new ArrayList<>();
            ListView list = activity.findViewById(R.id.summary_content);
            for (int i = 0; i < list.getChildCount(); i++) {
                list.getChildAt(i).findViewsWithText(found, what, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            }
            pressed[0] = found.stream().filter(each -> each instanceof ImageButton).findFirst()
                    .map(View::performClick).orElse(false);
        });
        return pressed[0];
    }

    // ---- The page -------------------------------------------------------------------------

    @Test
    public void thePageShowsWhatWouldGoAndSwitchesItOnAndOff() throws Exception {
        staysOnTheScreen("one", "Hello_");
        try (ActivityScenario<ClearingActivity> page = ActivityScenario.launch(ClearingActivity.class)) {
            String start = context.getString(R.string.clearing_start);
            GuardianLogTest.until("there is no switch", () -> tap(page, start));
            GuardianLogTest.until("it does not say that the list is empty", () -> answers(page,
                    context.getString(R.string.clearing_start_empty)));
            GuardianLogTest.until("it is not on", () -> GuardianLog.clearingNow(context) == ClearingState.ON);
            HelpTest.opens(page, R.id.clearing_content, HelpActivity.Subject.CLEARING, 1);
            assertNotNull("looking clears nothing", showing("one"));
            GuardianLogTest.until("there is no Stop", () -> tap(page, context.getString(R.string.clearing_stop)));
            assertEquals(ClearingState.OFF, GuardianLog.clearingNow(context));
        }
        start(ANOTHER);
        try (ActivityScenario<GuardianActivity> page = ActivityScenario.launch(GuardianActivity.class)) {
            page.onActivity(activity -> assertNotNull(GuardianLogTest.saying(
                    activity.findViewById(R.id.guardian_content), context.getString(R.string.clearing_stop))));
        }
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            SummaryTest.shows(page, context.getString(R.string.summary_people));
            page.onActivity(activity -> assertTrue(activity.findViewById(R.id.summary_stop).isShown()));
            page.onActivity(activity -> activity.movedAt = 0);
            page.onActivity(activity -> assertTrue(activity.findViewById(R.id.summary_stop).performClick()));
            GuardianLogTest.until("it did not stop", () -> GuardianLog.clearingNow(context) == ClearingState.OFF);
            GuardianLogTest.until("Stop is still there", () -> {
                boolean[] shown = new boolean[1];
                page.onActivity(activity -> shown[0] = activity.findViewById(R.id.summary_stop).isShown());
                return !shown[0];
            });
            page.onActivity(activity -> assertTrue("all moved up, so a second tap can be for something else",
                    activity.movedAt > 0));
        }
    }

    private static boolean tap(ActivityScenario<ClearingActivity> page, String words) {
        boolean[] done = new boolean[1];
        page.onActivity(activity -> {
            View found = GuardianLogTest.saying(activity.findViewById(R.id.clearing_content), words);
            while (found != null && !found.isClickable()) {
                found = (View) found.getParent();
            }
            done[0] = found != null && found.performClick();
        });
        return done[0];
    }

    /** Presses the button of the question if it says this. */
    private static boolean answers(ActivityScenario<ClearingActivity> page, String words) {
        boolean[] done = new boolean[1];
        page.onActivity(activity -> {
            AlertDialog question = activity.questions.question;
            done[0] = question != null && question.isShowing()
                    && words.contentEquals(question.getButton(AlertDialog.BUTTON_POSITIVE).getText())
                    && question.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        return done[0];
    }
}
