// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.content.Context;
import android.content.res.Resources;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Quiet on a virtual phone, with real notifications that Android really takes away. They come from the phone's own
 * shell. No owner can open that, so here it counts as an app.
 */
@RunWith(AndroidJUnit4.class)
public class QuietTest {
    private static final String SHELL = "com.android.shell";

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final SummaryTest summary = new SummaryTest();
    /** Other words and names each time, because one of an earlier test can still show. */
    private final String run = Long.toString(System.currentTimeMillis(), 36);

    @Before
    public void startEmptyAndAwake() throws Exception {
        summary.startEmptyAndAwake();
        Clearer.countsAsAnApp = SHELL;
    }

    @After
    public void endEmpty() throws Exception {
        try {
            GuardianListener listener = Guardian.connectedNow();
            // Android gives no list while the Guardian loses its connection.
            StatusBarNotification[] left = listener == null ? null : listener.getActiveNotifications();
            if (left != null) { // Android shows 50 of one app at most, so they must not pile up over many rounds.
                for (StatusBarNotification each : left) {
                    if (each.getTag() != null && each.getTag().startsWith(run)) {
                        listener.cancelNotification(each.getKey());
                    }
                }
            }
        } finally {
            Clearer.countsAsAnApp = "";
            summary.endEmpty();
            assertTrue("erasing the store ends Quiet", GuardianLog.quietNow(context).isEmpty());
            // As if the Guardian never had access, which the tests of the home screen start from.
            context.getSharedPreferences("guardian", Context.MODE_PRIVATE).edit().remove("had.access").commit();
        }
    }

    // ---- Helpers --------------------------------------------------------------------------

    private void start(String app) throws Exception {
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.startQuiet(context, app, 1, done)));
        assertTrue(GuardianLog.quietNow(context).has(app));
    }

    private void stop(String app) throws Exception {
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.stopQuiet(context, app, done)));
        assertFalse(GuardianLog.quietNow(context).has(app));
    }

    private void post(String tag, String words) throws Exception {
        GuardianLogTest.shell("cmd notification post -t A_title " + run + tag + " " + words + run);
    }

    /** One that shows on the phone now, or null. */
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

    private LogEntry.Hiding inLog(String words) throws Exception {
        return GuardianLog.settled(context).stream().filter(each -> each.line.equals(words + run))
                .map(each -> each.hiding).findFirst().orElse(null);
    }

    // ---- Clearing -------------------------------------------------------------------------

    @Test
    public void onQuietItGoesFromTheScreenAndWaitsInTheSummary() throws Exception {
        post("before", "Was_here_");
        untilInSummary("Was_here_");
        start(SHELL);
        post("one", "Hello_");
        untilInSummary("Hello_");
        GuardianLogTest.until("it still shows", () -> showing("one") == null);
        SystemClock.sleep(1_000);
        assertTrue("nobody saw it, so it is new", inSummary("Hello_").waits());
        assertEquals(LogEntry.Hiding.HIDDEN, inLog("Hello_"));
        assertTrue(QuietNotes.cleared(context).isEmpty()); // The owner looked, and nothing was wrong.

        assertNotNull("what was there already stays", showing("before"));
        assertEquals(LogEntry.Hiding.NO, inLog("Was_here_"));

        LockedStorage.restart(); // As when the app starts again: it was saved before it went.
        assertTrue(inSummary("Hello_").waits());

        stop(SHELL);
        post("two", "Again_");
        untilInSummary("Again_");
        SystemClock.sleep(2_000);
        assertNotNull("after Stop it stays", showing("two"));
    }

    @Test
    public void howLongItTookIsKnownAndCounted() throws Exception {
        start(SHELL);
        post("one", "Hello_");
        GuardianLogTest.until("it was not counted", () ->
                QuietNotes.cleared(context).getOrDefault(SHELL, 0) > 0);
        assertNull(showing("one"));
        long[] took = {-1};
        GuardianLog.lookAtQuiet(context, look -> took[0] = look.lastTook);
        GuardianLogTest.until("nobody knows how long it took", () -> took[0] >= 0);
        assertTrue(took[0] + " ms", took[0] < 30_000);
    }

    @Test
    public void aLoginCodeStaysAndIsNotInTheSummary() throws Exception {
        start(SHELL);
        post("code", "Your_login_code_is_482913_");
        GuardianLogTest.until("the code did not come in", () -> showing("code") != null);
        post("last", "Words_");
        untilInSummary("Words_"); // Or it does not show only because it has not come in yet.
        GuardianLogTest.until("it still shows", () -> showing("last") == null);
        assertNotNull("a code stays", showing("code"));
        assertNull("and it is not in the Summary", inSummary("Your_login_code_is_482913_"));
        assertEquals(0, summary.of(SHELL).stream().flatMap(line -> line.messages.stream())
                .filter(each -> each.withheld != LogEntry.Withheld.NOTHING).count());
    }

    @Test
    public void onlyTheAppThatIsOnQuietIsSilent() throws Exception {
        Clearer.countsAsAnApp = "com.somebody.else";
        start("com.somebody.else");
        post("other", "Stays_");
        untilInSummary("Stays_");
        SystemClock.sleep(2_000);
        assertNotNull(showing("other"));
    }

    /** What belongs to the phone itself is never touched, also if a record says so. */
    @Test
    public void anAppThatCannotBeOpenedCannotGoOnQuiet() throws Exception {
        Clearer.countsAsAnApp = "";
        assertFalse(Clearer.canBeOpened(context, SHELL));
        assertTrue(Clearer.canBeOpened(context, "com.android.settings"));
        String said = GuardianLogTest.change(done -> GuardianLog.startQuiet(context, SHELL, 1, done));
        assertFalse(said.isEmpty());
        assertTrue(GuardianLog.quietNow(context).isEmpty());

        Clearer.countsAsAnApp = SHELL;
        start(SHELL);
        Clearer.countsAsAnApp = "";
        post("system", "Stays_");
        untilInSummary("Stays_");
        SystemClock.sleep(2_000);
        assertNotNull(showing("system"));
    }

    @Test
    public void aChatGoesWithAllOfItsMessages() throws Exception {
        start(SHELL);
        GuardianLogTest.shell("cmd notification post -S messaging --conversation Dads --message Bob:One_" + run
                + " --message Eve:Two_" + run + " " + run + "chat text");
        untilInSummary("One_");
        untilInSummary("Two_");
        GuardianLogTest.until("it still shows", () -> showing("chat") == null);
        assertTrue(inSummary("One_").waits() && inSummary("Two_").waits());
    }

    /**
     * The second of two that come at once can go with the first before we ever hear of it. That is a known limit, so
     * nothing is said about it here. But the next one must be there.
     */
    @Test
    public void afterTwoAtOnceUnderOneNameTheNextIsThere() throws Exception {
        start(SHELL);
        for (int i = 0; i < 3; i++) {
            post("same", "First_" + i + "_");
            post("same", "Second_" + i + "_");
            SystemClock.sleep(4_000);
            post("same", "Third_" + i + "_");
            untilInSummary("Third_" + i + "_");
            untilInSummary("First_" + i + "_");
            GuardianLogTest.until("it still shows", () -> showing("same") == null);
            SystemClock.sleep(2_500);
        }
        assertTrue(inSummary("First_0_").waits() && inSummary("Third_0_").waits());
    }

    /** A login code stays under the name that was cleared before. Swiping that away says nothing about the other. */
    @Test
    public void whatWasClearedStaysNewWhateverHappensToTheNextOne() throws Exception {
        start(SHELL);
        post("bank", "Paid_");
        untilInSummary("Paid_");
        GuardianLogTest.until("it still shows", () -> showing("bank") == null);
        stop(SHELL);
        post("bank", "Rates_");
        untilInSummary("Rates_");
        Guardian.connectedNow().onNotificationRemoved(showing("bank"), null,
                android.service.notification.NotificationListenerService.REASON_CANCEL);
        GuardianLogTest.until("it was not seen", () -> !inSummary("Rates_").waits());
        assertTrue(inSummary("Paid_").waits());
    }

    // ---- What Android tells ---------------------------------------------------------------

    /** Without this sentence a login code that Android hides would be taken for ordinary words. */
    @Test
    public void androidSaysHowItHidesWords() {
        assertNotNull(HiddenWords.now(context));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            int id = Resources.getSystem().getIdentifier("redacted_notification_message", "string", "android");
            assertTrue(HiddenWords.now(context).contains(Resources.getSystem().getString(id)));
        }
        assertEquals(0, QuietWords.whyNot(context));
    }

    @Test
    public void picturesAndOwnLayoutsAreSeen() {
        assertFalse(read(summary.builder().setContentTitle("A").setContentText("B")).more);
        assertTrue(read(summary.builder().setContentTitle("A").setContentText("B").setStyle(
                new Notification.BigPictureStyle().bigPicture(
                        android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)))).more);
        assertTrue("words that are nowhere else", read(summary.builder().setContentTitle("A")
                .setContentText("Other words").setStyle(new Notification.BigTextStyle()
                        .bigText("A long text that does not have them"))).more);
        assertFalse(read(summary.builder().setContentTitle("A").setContentText("Lunch").setStyle(
                new Notification.BigTextStyle().bigText("Lunch\nAt one?"))).more);

        RemoteViews drawn = new RemoteViews(context.getPackageName(), R.layout.service_place);
        assertTrue(read(summary.builder().setCustomContentView(drawn)).ownLayout);
        assertTrue(read(summary.builder().setCustomBigContentView(drawn)
                .setStyle(new Notification.DecoratedCustomViewStyle())).ownLayout);
        assertFalse(read(summary.builder().setContentTitle("A")).ownLayout);
        assertFalse(read(summary.builder().setOngoing(true)).clearable);
        assertTrue(read(summary.builder().setOnlyAlertOnce(true)).oneSound);
    }

    private static Notice read(Notification.Builder made) {
        return NoticeReader.read(SummaryTest.as(SHELL, "read", made), false);
    }

    // ---- What the owner sees --------------------------------------------------------------

    @Test
    public void homeShowsTheSignAndThePageStopsIt() throws Exception {
        start(SHELL);
        LockedStorage.restart();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            GuardianLogTest.until("there is no sign", () -> sign(home).equals(context.getString(R.string.quiet_sign)));
            HelpTest.leadsTo(QuietActivity.class, home, activity -> activity.findViewById(R.id.quiet_icon));
        }
        try (ActivityScenario<QuietActivity> page = ActivityScenario.launch(QuietActivity.class)) {
            String stop = context.getString(R.string.quiet_stop,
                    GuardianLogActivity.nameOf(context.getPackageManager(), SHELL));
            GuardianLogTest.until("there is no Stop", () -> tap(page, stop));
            GuardianLogTest.until("it goes on", () -> GuardianLog.quietNow(context).isEmpty());
            HelpTest.opens(page, R.id.quiet_content, HelpActivity.Subject.QUIET, 1);
        }
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            GuardianLogTest.until("the sign is still there", () -> sign(home).isEmpty());
        }
    }

    /** What the sign on the home screen says, or empty if it is not there. */
    private static String sign(ActivityScenario<HomeActivity> home) {
        String[] says = new String[1];
        home.onActivity(activity -> says[0] = activity.findViewById(R.id.quiet_icon).getVisibility() != View.VISIBLE
                ? "" : ((TextView) activity.findViewById(R.id.quiet_icon).findViewById(R.id.sign_words)).getText().toString());
        return says[0];
    }

    private static boolean tap(ActivityScenario<QuietActivity> page, String words) {
        boolean[] done = new boolean[1];
        page.onActivity(activity -> {
            View found = GuardianLogTest.saying(activity.findViewById(R.id.quiet_content), words);
            while (found != null && !found.isClickable()) {
                found = (View) found.getParent();
            }
            done[0] = found != null && found.performClick();
        });
        return done[0];
    }

    /** The question names what goes silent of the owner's own white list. */
    @Test
    public void theQuestionSaysWhatOfTheWhiteListGoesSilentToo() {
        OwnerLists.Entry anna = OwnerLists.Entry.chat("chat", 1, "Anna", false);
        OwnerLists.Entry bob = OwnerLists.Entry.chat("chat", 2, "Bob", false);
        OwnerLists.Entry other = OwnerLists.Entry.app("other");
        OwnerLists none = OwnerLists.NONE;
        assertEquals("", QuietWords.whiteOf(context, "chat", none));
        assertEquals(context.getString(R.string.quiet_lists_unknown), QuietWords.whiteOf(context, "chat", null));
        OwnerLists lists;
        try {
            lists = none.with(anna, true).with(bob, true).with(other, true);
        } catch (StoreException full) {
            throw new AssertionError(full);
        }
        assertEquals(context.getResources().getQuantityString(R.plurals.quiet_also_chats, 2, 2),
                QuietWords.whiteOf(context, "chat", lists));
        assertEquals(context.getString(R.string.quiet_also_white), QuietWords.whiteOf(context, "other", lists));
    }

    @Test
    public void leavingAnAppOutOfTheLogEndsItsQuiet() throws Exception {
        start(SHELL);
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.leaveOut(context, SHELL, true, false, done)));
        assertTrue(GuardianLog.quietNow(context).isEmpty());
        assertFalse(GuardianLogTest.change(done -> GuardianLog.startQuiet(context, SHELL, 1, done)).isEmpty());
    }
}
