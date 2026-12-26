// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.BooleanSupplier;

/**
 * Runs on a virtual phone, with real notifications from Android's own shell. The access is given and
 * taken by a command, as a test cannot tap through Android's settings.
 */
@RunWith(AndroidJUnit4.class)
public class GuardianTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    @After
    public void withoutAccess() throws IOException {
        access(false);
        until("still connected", () -> Guardian.connectedNow() == null);
        context.getSharedPreferences("guardian", Context.MODE_PRIVATE).edit().clear().commit();
        Guardian.startOver(context); // Forgets the faults of a test before.
    }

    @Test
    public void itWakesWhenGivenAccessAndSaysSoWhenThatIsTakenAway() throws IOException {
        assertEquals(GuardianState.Status.NOT_SET_UP, Guardian.status(context));
        awake();
        access(false);
        until("not switched off", () -> Guardian.connectedNow() == null
                && Guardian.status(context) == GuardianState.Status.SWITCHED_OFF);
        awake();
    }

    @Test
    public void itSeesANewNotification() throws IOException {
        awake();
        int before = Guardian.seen();
        shell("cmd notification post -t Title guardian-test Words");
        until("the notification was not seen", () -> Guardian.seen() > before);
    }

    @Test
    public void itStillAnswersWhenLookedAt() throws IOException {
        awake();
        for (int i = 0; i < 3; i++) {
            Guardian.check(context);
            SystemClock.sleep(200);
        }
        // Longer than an answer may take. A question left open would make it asleep by now.
        SystemClock.sleep(GuardianState.ANSWER_MS + 500);
        assertEquals(GuardianState.Status.AWAKE, Guardian.status(context));
    }

    /** Android still has it, but the app lost it. Android then ignores a plain request to connect. */
    @Test
    public void aTapGetsItBackWhenOnlyAndroidThinksItIsConnected() throws IOException {
        awake();
        GuardianListener before = Guardian.connectedNow();
        assertTrue(Guardian.letGo(context, before));
        assertEquals(GuardianState.Status.WAKING, Guardian.status(context));
        Guardian.startOver(context);
        until("it did not come back", () -> Guardian.connectedNow() != null
                && Guardian.connectedNow() != before
                && Guardian.status(context) == GuardianState.Status.AWAKE);
    }

    /** The last message to a listener that is already gone. */
    @Test
    public void aListenerThatIsGoneCannotSayThatItIsConnected() throws IOException {
        awake();
        GuardianListener before = Guardian.connectedNow();
        access(false);
        until("still connected", () -> Guardian.connectedNow() == null);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(before::onListenerConnected);
        assertNull(Guardian.connectedNow());
    }

    /** This one has no phone behind it, so even handling its fault goes wrong. */
    @Test
    public void aFaultWhileHandlingAFaultDoesNotGetOut() {
        GuardianListener broken = new GuardianListener();
        for (int i = 0; i <= GuardianState.MOST_FAULTS; i++) {
            broken.carefully(() -> {
                throw new StackOverflowError("made by the test");
            });
        }
        assertTrue(Guardian.hasGivenUp());
    }

    @Test
    public void faultsStopItWithoutTakingHomeDownAndTheOwnerCanWakeIt() throws IOException {
        awake();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                GuardianListener listener = Guardian.connectedNow();
                for (int i = 0; i < GuardianState.MOST_FAULTS; i++) {
                    listener.carefully(() -> {
                        throw new IllegalStateException("a fault made by the test");
                    });
                }
                assertEquals(GuardianState.Status.ASLEEP, Guardian.status(activity));
                activity.findViewById(R.id.app_button).performClick();
            });
            Waits.until(home, "no warning", activity ->
                    news(activity).equals(activity.getString(R.string.guardian_asleep_warning)));
            assertEquals("Asleep", place(home));

            HelpTest.leadsTo(GuardianActivity.class, home, activity -> activity.findViewById(R.id.news));

            int before = Guardian.seen();
            shell("cmd notification post -t Title guardian-asleep Words");
            SystemClock.sleep(1000);
            assertEquals("it really stopped", before, Guardian.seen());

            home.onActivity(Guardian::startOver);
            Waits.until(home, "the warning stays", activity ->
                    Guardian.status(activity) == GuardianState.Status.AWAKE
                            && news(activity).equals(activity.getString(R.string.news_all_quiet)));
            assertEquals("Awake", place(home));
        }
    }

    private static String news(HomeActivity activity) {
        TextView box = activity.findViewById(R.id.news);
        return box.isShown() ? box.getText().toString() : "not shown";
    }

    /** Without access nobody watches, so it must not say that all is quiet. A tap does nothing. */
    @Test
    public void withoutAccessTheBoxSaysNoNewsAndNotAllQuiet() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            Waits.until(home, "the box is not there", activity ->
                    activity.findViewById(R.id.news).getHeight() > 0
                            && news(activity).equals(activity.getString(R.string.news_none)));
            home.onActivity(activity -> {
                assertFalse(activity.findViewById(R.id.news).isClickable());
                activity.findViewById(R.id.app_button).performClick();
                assertFalse("it is not above all apps", activity.findViewById(R.id.news).isShown());
            });
        }
    }

    @Test
    public void theQuestionMarkBesideTheStatusOpensItsHelp() {
        try (ActivityScenario<GuardianActivity> page = ActivityScenario.launch(GuardianActivity.class)) {
            HelpTest.opens(page, R.id.guardian_content, HelpActivity.Subject.STATUS, 1);
        }
    }

    @Test
    public void onlyTheGuardiansDrawerLeadsToItsPage() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_guardian).performClick();
                assertTrue(activity.findViewById(R.id.guardian_page).isShown());
                activity.findViewById(R.id.drawer_close).performClick();
                activity.findViewById(R.id.tab_assistant).performClick();
                assertEquals(View.GONE, activity.findViewById(R.id.guardian_page).getVisibility());
            });
        }
    }

    @Test
    public void thePageOffersTheStepsOnlyUntilItHasAccess() throws IOException {
        String step = context.getString(R.string.guardian_switch_on);
        try (ActivityScenario<GuardianActivity> page = ActivityScenario.launch(GuardianActivity.class)) {
            page.onActivity(activity -> assertTrue(
                    says(activity.findViewById(R.id.guardian_content), step)));
            access(true);
            until("the page did not follow", () -> {
                boolean[] right = new boolean[1];
                page.onActivity(activity -> {
                    View content = activity.findViewById(R.id.guardian_content);
                    right[0] = says(content, "Awake") && !says(content, step);
                });
                return right[0];
            });
        }
    }

    @Test
    public void aTapOnItsPlaceOpensItsPage() {
        Instrumentation phone = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor pages =
                phone.addMonitor(GuardianActivity.class.getName(), null, false);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            Waits.until(home, "the places did not show", activity ->
                    activity.findViewById(R.id.info_services).getHeight() > 0);
            home.onActivity(activity -> {
                ViewGroup places = activity.findViewById(R.id.info_services);
                assertTrue(places.getChildAt(0).performClick());
                assertFalse("nothing to open yet", places.getChildAt(1).performClick());
            });
            Activity page = phone.waitForMonitorWithTimeout(pages, Waits.LONG_MS);
            assertNotNull("its page did not open", page);
            page.finish();
        } finally {
            phone.removeMonitor(pages);
        }
    }

    /** Its place takes the touches for its tap, but a swipe is still for the panel. */
    @Test
    public void aSwipeThatStartsOnItsPlaceShutsThePanelAndOpensNoPage() {
        swipeDownItsPlace(200);
        swipeDownItsPlace(51); // So short that Android counts it as a tap on the place too.
    }

    private void swipeDownItsPlace(int farDp) {
        Instrumentation phone = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor pages =
                phone.addMonitor(GuardianActivity.class.getName(), null, false);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            Waits.until(home, "the places did not show", activity ->
                    activity.findViewById(R.id.info_services).getHeight() > 0);
            home.onActivity(activity -> {
                View place = ((ViewGroup) activity.findViewById(R.id.info_services)).getChildAt(0);
                float dp = activity.getResources().getDisplayMetrics().density;
                long start = SystemClock.uptimeMillis();
                for (int step = 0; step <= 10; step++) {
                    MotionEvent event = MotionEvent.obtain(start, start + step * 10,
                            step == 0 ? MotionEvent.ACTION_DOWN : step == 10 ? MotionEvent.ACTION_UP
                                    : MotionEvent.ACTION_MOVE,
                            place.getWidth() / 2f, dp + farDp * dp * step / 10, 0);
                    event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                    place.dispatchTouchEvent(event);
                    event.recycle();
                }
            });
            Waits.until(home, "the panel did not shut", activity ->
                    activity.findViewById(R.id.panel).getVisibility() == View.GONE);
            assertNull("it opened the page too", phone.waitForMonitorWithTimeout(pages, 1000));
        } finally {
            phone.removeMonitor(pages);
        }
    }

    // ---- Helpers -------------------------------------------------------------------------

    private void awake() throws IOException {
        access(true);
        Guardian.check(context);
        until("it did not wake", () -> Guardian.status(context) == GuardianState.Status.AWAKE);
    }

    private void access(boolean on) throws IOException {
        shell("cmd notification " + (on ? "allow_listener " : "disallow_listener ")
                + Guardian.listenerName(context).flattenToString());
        until("the access did not change", () -> Guardian.hasAccess(context) == on);
    }

    private static String place(ActivityScenario<HomeActivity> home) {
        String[] words = new String[1];
        home.onActivity(activity -> words[0] = ((TextView) ((ViewGroup) activity.findViewById(
                R.id.info_services)).getChildAt(0).findViewById(R.id.service_status))
                .getText().toString());
        return words[0];
    }

    private static boolean says(View view, String words) {
        if (view instanceof TextView) {
            return ((TextView) view).getText().toString().equals(words);
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                if (says(((ViewGroup) view).getChildAt(i), words)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void until(String message, BooleanSupplier holds) {
        long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
        while (!holds.getAsBoolean()) {
            assertFalse(message, SystemClock.uptimeMillis() >= end);
            SystemClock.sleep(50);
        }
    }

    /** Runs a command as Android's shell and waits for it to end. */
    private static void shell(String command) throws IOException {
        try (InputStream out = new ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation().getUiAutomation()
                        .executeShellCommand(command))) {
            byte[] piece = new byte[1024];
            while (out.read(piece) >= 0) {
                // What it prints does not matter.
            }
        }
    }
}
