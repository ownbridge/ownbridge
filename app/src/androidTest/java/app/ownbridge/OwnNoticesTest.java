// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;


/**
 * Our own two notifications and the alarm, on a virtual phone. In the order of their names, because the first is about
 * a phone that does not allow them yet: to take that back later, Android would stop the app, and the tests with it.
 */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class OwnNoticesTest {
    private static final String CHAT = "com.somebody.chat";

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final NotificationManager notices = context.getSystemService(NotificationManager.class);
    private final SummaryTest summary = new SummaryTest();

    @Before
    public void startEmpty() throws Exception {
        forget();
        summary.startEmptyAndAwake();
    }

    @After
    public void endEmpty() throws Exception {
        summary.endEmpty();
        forget();
        // As if the Guardian never had access, which the tests of the home screen after this one start from.
        context.getSharedPreferences("guardian", Context.MODE_PRIVATE).edit().remove("had.access").commit();
        // Android takes them away a moment later.
        GuardianLogTest.until("the store is erased, and it still shows",
                () -> showing(OwnNotices.COUNT) == null && showing(OwnNotices.REMINDER) == null);
        assertFalse("the store is erased, and the alarm is still there", alarmIsSet());
    }

    private void forget() {
        context.getSharedPreferences("notices", Context.MODE_PRIVATE).edit().clear().commit();
        GuardianLog.noticeSettingsChanged(context);
    }

    private void allow() throws Exception {
        InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(
                context.getPackageName(), android.Manifest.permission.POST_NOTIFICATIONS);
        GuardianLogTest.until("it is not allowed", () -> OwnNotices.mayShow(context, OwnNotices.COUNT_CHANNEL));
    }

    private void switchOn() throws Exception {
        allow();
        OwnNotices.setCountIsOn(context, true);
        GuardianLog.noticeSettingsChanged(context);
    }

    private Notification showing(int id) {
        for (StatusBarNotification each : notices.getActiveNotifications()) {
            if (each.getId() == id) {
                return each.getNotification();
            }
        }
        return null;
    }

    private static String title(Notification notice) {
        return notice == null ? null : notice.extras.getString(Notification.EXTRA_TITLE);
    }

    private void untilTitled(int id, String words) throws Exception {
        GuardianLogTest.until("it does not say " + words, () -> words.equals(title(showing(id))));
    }

    private boolean alarmIsSet() {
        return PendingIntent.getBroadcast(context, OwnNotices.REMINDER, NoticeReceiver.due(context),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE) != null;
    }

    private void change(GuardianLog.SummaryChange change) throws Exception {
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.changeSummary(context, change, done)));
    }

    /** Only our own words and numbers, and as such for the lock screen too. */
    private void assertTellsNothing(Notification notice, String... secrets) {
        assertEquals(Notification.VISIBILITY_PUBLIC, notice.visibility);
        assertNull(notice.extras.getCharSequence(Notification.EXTRA_TEXT));
        for (String each : secrets) {
            assertFalse(notice.extras.toString().contains(each));
        }
    }

    private String plural(int words, int many) {
        return context.getResources().getQuantityString(words, many, many);
    }

    // ---- Not allowed ----------------------------------------------------------------------

    /** On a phone where it is allowed already, as in a second round, this only looks at the other half. */
    @Test
    public void aSwitchThatAndroidDoesNotAllowSaysSo() throws Exception {
        boolean allowed = OwnNotices.mayShow(context, OwnNotices.COUNT_CHANNEL);
        OwnNotices.setCountIsOn(context, true);
        OwnNotices.answered(context, false);
        assertFalse("it may not ask twice", OwnNotices.mayAsk(context));
        try (ActivityScenario<SettingsActivity> page = ActivityScenario.launch(SettingsActivity.class)) {
            page.onActivity(activity -> assertNotNull(GuardianLogTest.saying(
                    activity.findViewById(R.id.settings_content), context.getString(allowed
                            ? R.string.notice_count_summary : R.string.notice_count_blocked))));
        }
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "One")));
        assertEquals("the Summary goes on", 1, summary.only(CHAT).fresh);
        change(book -> book.later(summary.everyMark(book), System.currentTimeMillis() + SummaryBook.HOUR_MS));
        assertEquals(1, summary.only(CHAT).later().size());
    }

    // ---- How much waits -------------------------------------------------------------------

    @Test
    public void theCountIsOneSilentLineOfNumbers() throws Exception {
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hidden_words")));
        summary.only(CHAT);
        assertNull("it is off until the owner wants it", showing(OwnNotices.COUNT));
        switchOn();
        untilTitled(OwnNotices.COUNT, "1 new");
        Notification count = showing(OwnNotices.COUNT);
        assertTellsNothing(count, "Anna", "Hidden", CHAT);
        assertEquals(OwnNotices.COUNT_CHANNEL, count.getChannelId());
        assertEquals("silent", NotificationManager.IMPORTANCE_LOW,
                notices.getNotificationChannel(OwnNotices.COUNT_CHANNEL).getImportance());
        assertTrue(count.contentIntent.isActivity());

        summary.list(lists -> lists.with(OwnerLists.Entry.app(CHAT), true));
        SummaryTest.post(SummaryTest.as("com.somebody.mail", "m",
                summary.builder().setContentTitle("Bob").setContentText("Two")));
        untilTitled(OwnNotices.COUNT, "1 for you, 2 new");
        assertEquals("home says the same", 2, GuardianLog.summaryCount().waiting);
        assertEquals("our own does not come into the Summary", 0, summary.of(context.getPackageName()).size());

        change(book -> book.done(summary.everyMark(book), System.currentTimeMillis()));
        GuardianLogTest.until("nothing waits and it is still there", () -> showing(OwnNotices.COUNT) == null);
    }

    @Test
    public void theCountStaysAwayOnceSwipedUntilSomethingNewerComesIn() throws Exception {
        switchOn();
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "One")));
        SummaryTest.post(summary.chat("bob", false, summary.message("Bob", "Two")));
        untilTitled(OwnNotices.COUNT, "2 new");
        // The words stay the same with this one, but it stands for it too.
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Three")));
        assertEquals(2, summary.of(CHAT).size());
        SystemClock.sleep(6_000);
        untilTitled(OwnNotices.COUNT, "2 new");
        PendingIntent swiped = showing(OwnNotices.COUNT).deleteIntent;
        notices.cancel(OwnNotices.COUNT); // A test cannot swipe, and Android only tells of a swipe.
        swiped.send();
        SystemClock.sleep(1_000);
        change(book -> book.done(book.newestFirst(System.currentTimeMillis(), null).stream()
                .filter(each -> each.text.equals("Two")).map(each -> each.mark)
                .collect(java.util.stream.Collectors.toList()), System.currentTimeMillis()));
        SystemClock.sleep(6_000);
        assertNull("nothing came in", showing(OwnNotices.COUNT));
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Four")));
        untilTitled(OwnNotices.COUNT, "1 new");
        SummaryTest.post(summary.chat("bob", false, summary.message("Bob", "Five")));
        untilTitled(OwnNotices.COUNT, "2 new");
        change(book -> book.done(book.newestFirst(System.currentTimeMillis(), null).stream()
                .filter(each -> each.text.equals("Five")).map(each -> each.mark)
                .collect(java.util.stream.Collectors.toList()), System.currentTimeMillis()));
        untilTitled(OwnNotices.COUNT, "1 new"); // It must not stand still because it was swiped away before.
    }

    // ---- Reminders ------------------------------------------------------------------------

    /** The alarm itself can take minutes, so the test calls what it calls. That it is set is seen in Android's list. */
    @Test
    public void theReminderRingsAndTheLineIsNewAgain() throws Exception {
        allow();
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hidden_words")));
        summary.only(CHAT);
        assertFalse(alarmIsSet());
        change(book -> book.later(summary.everyMark(book), System.currentTimeMillis() + SummaryBook.HOUR_MS));
        assertTrue(alarmIsSet());
        assertTrue(GuardianLogTest.shell("dumpsys alarm").contains("*walarm*:due"));
        assertEquals(0, GuardianLog.summaryCount().waiting);
        LockedStorage.restart();
        assertEquals("also after a restart", 1, summary.only(CHAT).later().size());
        context.sendBroadcast(NoticeReceiver.due(context));
        SystemClock.sleep(1_000);
        assertEquals("not yet", 1, summary.only(CHAT).later().size());
        assertTrue("it was too early, and is set again", alarmIsSet());

        change(book -> book.later(summary.everyMark(book), System.currentTimeMillis() + 2_000));
        SystemClock.sleep(2_100);
        context.sendBroadcast(NoticeReceiver.due(context));
        untilTitled(OwnNotices.REMINDER, plural(R.plurals.notice_reminders, 1));
        Notification reminder = showing(OwnNotices.REMINDER);
        assertEquals("it names the app", CHAT, reminder.extras.getString(Notification.EXTRA_TEXT));
        assertFalse(reminder.extras.toString().contains("Anna") || reminder.extras.toString().contains("Hidden"));
        assertEquals("the lock screen", Notification.VISIBILITY_PRIVATE, reminder.visibility);
        assertNotNull("nothing for a lock screen that hides words", reminder.publicVersion);
        assertNull(reminder.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT));
        assertFalse(reminder.publicVersion.extras.toString().contains(CHAT));
        assertEquals(plural(R.plurals.notice_reminders, 1), title(reminder.publicVersion));
        assertEquals("with a sound", NotificationManager.IMPORTANCE_DEFAULT,
                notices.getNotificationChannel(reminder.getChannelId()).getImportance());
        assertEquals("it is new again", 1, summary.only(CHAT).fresh);
        assertFalse(alarmIsSet());
        assertNull("the silent one is off", showing(OwnNotices.COUNT));
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            GuardianLogTest.until("the owner looks, and it is still there",
                    () -> showing(OwnNotices.REMINDER) == null);
        }
    }

    @Test
    public void erasingTheSummaryTakesItsReminderAlong() throws Exception {
        switchOn();
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "One")));
        SummaryTest.post(SummaryTest.as("com.somebody.mail", "m",
                summary.builder().setContentTitle("Bob").setContentText("Two")));
        untilTitled(OwnNotices.COUNT, "2 new");
        change(book -> book.later(summary.everyMark(book).subList(0, 1),
                System.currentTimeMillis() + SummaryBook.HOUR_MS));
        assertTrue(alarmIsSet());
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.eraseSummary(context, done)));
        assertFalse(alarmIsSet());
        GuardianLogTest.until("it still counts", () -> showing(OwnNotices.COUNT) == null);
    }

    @Test
    public void thePagePutsALineInLaterAndBringsItBack() throws Exception {
        allow();
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hello")));
        summary.only(CHAT);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            remindInAnHour(page);
            GuardianLogTest.until("it is not in Later", () -> summary.only(CHAT).later().size() == 1);
            assertNotNull(SummaryTest.shows(page, context.getString(R.string.summary_later)));
            GuardianLogTest.until("there is no Undo", () -> summary.undo(page, false));
            SystemClock.sleep(1_000);
            assertTrue(summary.undo(page, true));
            GuardianLogTest.until("Undo did nothing", () -> summary.only(CHAT).fresh == 1);

            SystemClock.sleep(1_000); // The lines moved, so for a moment the buttons do nothing.
            remindInAnHour(page);
            GuardianLogTest.until("it is not in Later", () -> summary.only(CHAT).later().size() == 1);
            SystemClock.sleep(1_000);
            SummaryTest.press(page, "“Hello”", context.getString(R.string.summary_more));
            GuardianLogTest.until("it cannot be brought back",
                    () -> SummaryTest.inMenu(page, context.getString(R.string.summary_not_later), true));
            GuardianLogTest.until("it did not come back", () -> summary.only(CHAT).fresh == 1);
        }
    }

    @Test
    public void whatIsDueWhileThePageIsOpenShowsThere() throws Exception {
        allow();
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hello")));
        summary.only(CHAT);
        change(book -> book.later(summary.everyMark(book), System.currentTimeMillis() + SummaryBook.HOUR_MS));
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(SummaryTest.shows(page, context.getString(R.string.summary_later)));
            change(book -> book.later(summary.everyMark(book), System.currentTimeMillis() + 500));
            SystemClock.sleep(600);
            context.sendBroadcast(NoticeReceiver.due(context));
            assertNotNull(SummaryTest.shows(page, context.getString(R.string.summary_reminders)));
        }
    }

    /** Also if the owner folded that part. A reminder that is hidden would be none. */
    @Test
    public void whatCameBackStandsAmongTheRemindersAndOpensThatPart() throws Exception {
        allow();
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hello")));
        summary.only(CHAT);
        SummaryFolds.set(context, SummaryLines.Part.REMINDERS, true);
        long due = System.currentTimeMillis() + 500;
        change(book -> book.later(summary.everyMark(book), due));
        SystemClock.sleep(600);
        context.sendBroadcast(NoticeReceiver.due(context));
        untilTitled(OwnNotices.REMINDER, plural(R.plurals.notice_reminders, 1));
        SummaryItem item = summary.look().lines.reminders.get(0).front();
        assertEquals(due, item.backFor);
        assertTrue(item.backAt >= due);
        assertFalse(SummaryFolds.isFolded(context, SummaryLines.Part.REMINDERS));
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(SummaryTest.shows(page, "“Hello”"));
        }
    }

    @Test
    public void homeShowsAClockUntilTheReminderHasCome() throws Exception {
        allow();
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hello")));
        SummaryTest.post(SummaryTest.as("com.somebody.mail", "m",
                summary.builder().setContentTitle("Bob").setContentText("Two")));
        assertEquals(1, summary.of("com.somebody.mail").size());
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            assertNull("nothing is in Later", clock(home));
            long now = System.currentTimeMillis();
            change(book -> book.later(summary.everyMark(book).subList(0, 1), now + SummaryBook.HOUR_MS));
            GuardianLogTest.until("there is no clock", () -> "".equals(clock(home)));
            change(book -> book.later(summary.everyMark(book).subList(1, 2), now + 2 * SummaryBook.HOUR_MS));
            GuardianLogTest.until("it does not say how many", () -> "2".equals(clock(home)));
            home.onActivity(activity -> {
                String says = activity.findViewById(R.id.reminder_icon).getContentDescription().toString();
                assertFalse(says, says.contains("Bob") || says.contains("Two") || says.contains("Anna")
                        || says.contains("Hello"));
            });
            assertTrue("it goes to Later", HelpTest.leadsTo(SummaryActivity.class, home,
                    activity -> activity.findViewById(R.id.reminder_icon))
                    .getIntent().getBooleanExtra(SummaryActivity.AT_LATER, false));

            change(book -> book.notLater(summary.everyMark(book).subList(1, 2)));
            GuardianLogTest.until("it still counts two", () -> "".equals(clock(home)));
            change(book -> book.later(summary.everyMark(book).subList(0, 1), System.currentTimeMillis() + 500));
            SystemClock.sleep(600);
            context.sendBroadcast(NoticeReceiver.due(context));
            GuardianLogTest.until("it has come, and the clock is still there", () -> clock(home) == null);
        }
    }

    /** What stands beside the clock on the home screen, or null if there is none. */
    private static String clock(ActivityScenario<HomeActivity> home) {
        String[] says = new String[1];
        home.onActivity(activity -> {
            View sign = activity.findViewById(R.id.reminder_icon);
            says[0] = sign.getVisibility() != View.VISIBLE ? null
                    : ((TextView) sign.findViewById(R.id.sign_words)).getText().toString();
        });
        return says[0];
    }

    @Test
    public void fromTheClockThePageOpensAtLater() throws Exception {
        for (int i = 0; i < 20; i++) { // More than fits on the screen.
            SummaryTest.post(SummaryTest.as("com.somebody.app" + i, "m",
                    summary.builder().setContentTitle("Title").setContentText("Words " + i)));
        }
        SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Hello")));
        summary.only(CHAT);
        change(book -> book.later(summary.everyMark(book).subList(0, 1),
                System.currentTimeMillis() + SummaryBook.HOUR_MS));
        assertEquals(1, summary.only(CHAT).later().size());
        String later = context.getString(R.string.summary_later);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            assertNotNull(SummaryTest.shows(page, context.getString(R.string.summary_people)));
            page.onActivity(activity -> ((ListView) activity.findViewById(R.id.summary_content)).setSelection(0));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertFalse("the test needs more lines", seesNow(page, later));
        }
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(
                new Intent(context, SummaryActivity.class).putExtra(SummaryActivity.AT_LATER, true))) {
            GuardianLogTest.until("it is not at Later", () -> seesNow(page, later));
        }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false); // As with a keyboard.
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(
                new Intent(context, SummaryActivity.class).putExtra(SummaryActivity.AT_LATER, true))) {
            String[] how = new String[1];
            try {
                GuardianLogTest.until("with a keyboard it is not at Later", () -> seesNow(page, later));
            } catch (AssertionError no) {
                page.onActivity(a -> {
                    ListView l = a.findViewById(R.id.summary_content);
                    how[0] = "touch " + l.isInTouchMode() + " first " + l.getFirstVisiblePosition() + " last " + l.getLastVisiblePosition()
                            + " selected " + l.getSelectedItemPosition() + " of " + l.getCount() + " focus " + a.getCurrentFocus()
                            + " enabled " + l.getAdapter().isEnabled(l.getCount() - 2) + " children " + l.getChildCount();
                });
                throw new AssertionError(how[0]);
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        }
    }

    /** Without scrolling to it. */
    private static boolean seesNow(ActivityScenario<SummaryActivity> page, String words) {
        boolean[] seen = new boolean[1];
        page.onActivity(activity -> seen[0] =
                GuardianLogTest.saying(activity.findViewById(R.id.summary_content), words) != null);
        return seen[0];
    }

    private void remindInAnHour(ActivityScenario<SummaryActivity> page) throws Exception {
        SummaryTest.press(page, "“Hello”", context.getString(R.string.summary_remind));
        GuardianLogTest.until("it does not ask when", () -> SummaryTest.dialogOf(page, 3));
        page.onActivity(OwnNoticesTest::pressFirst);
    }

    private static void pressFirst(SummaryActivity activity) {
        ListView choices = activity.questions.question.getListView();
        choices.performItemClick(choices.getChildAt(0), 0, 0);
    }
}
