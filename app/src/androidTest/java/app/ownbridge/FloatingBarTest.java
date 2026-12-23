// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

/**
 * Runs on a virtual phone with Android's swipe navigation on (see try_it.sh): the floating bar under
 * a finger. The touches are put in on the screen itself, so Android's back swipe sees them too and
 * may take them, as on a real phone.
 */
@RunWith(AndroidJUnit4.class)
public class FloatingBarTest {
    private static final String USUAL =
            "ASSISTANT,LIBRARIAN,GUARDIAN,MUSIC,CALENDAR,HEALTH,BUDGET,NOTEPAD";
    /** One step of a finger, as a real screen reports it. */
    private static final long STEP_MS = 12;

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final LookStore look = new LookStore(context);

    @Before
    @After
    public void startAndEndWithTheUsualBar() {
        context.getSharedPreferences("look", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().clear().commit();
    }

    /**
     * The one thing this design stands on. Ten drags from one side to the other and back, half of
     * them starting on the very last pixel, where the back swipe listens hardest. If Android takes
     * the touch, the bar goes back to where it was, and this fails.
     */
    @Test
    public void draggingTheGripOffASideNeverSetsOffTheBackSwipe() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            BarPlan.Edge from = BarPlan.Edge.RIGHT;
            for (int round = 1; round <= 10; round++) {
                BarPlan.Edge to = from == BarPlan.Edge.RIGHT ? BarPlan.Edge.LEFT : BarPlan.Edge.RIGHT;
                float[] grip = middleOf(home, R.id.bar_grip);
                float[] screen = middleOf(home, R.id.floating_bar);
                float lastPixel = from == BarPlan.Edge.LEFT ? 1 : 2 * screen[0] - 2;
                float startX = round % 2 == 0 ? lastPixel : grip[0];
                float endX = 2 * screen[0] - grip[0];
                swipe(startX, grip[1], endX, grip[1]);
                assertTrue("round " + round + ": the drag off the " + from + " edge was lost",
                        Waits.within(home, 3000, activity -> look.barEdge() == to));
                from = to;
                letAndroidHearOfTheGrip();
            }
        }
    }

    /** The same swipe without asking Android to leave the grip alone. It shows the test above can fail. */
    @Test
    public void withoutAskingAndroidTheSameDragIsTakenAsBack() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> activity.findViewById(R.id.floating_bar)
                    .setSystemGestureExclusionRects(Collections.emptyList()));
            letAndroidHearOfTheGrip();
            float[] grip = middleOf(home, R.id.bar_grip);
            float[] screen = middleOf(home, R.id.floating_bar);
            swipe(2 * screen[0] - 2, grip[1], 2 * screen[0] - grip[0], grip[1]);
            assertFalse("Android did not take the swipe, so this phone cannot test the back swipe",
                    Waits.within(home, 1500, activity -> look.barEdge() == BarPlan.Edge.LEFT));
        }
    }

    @Test
    public void theBarStaysAtTheBottomWhenTheScreenIsMadeAgain() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float[] grip = middleOf(home, R.id.bar_grip);
            float[] screen = middleOf(home, R.id.floating_bar);
            swipe(grip[0], grip[1], screen[0], 2 * screen[1] - topOf(home) - 40);
            Waits.until(home, "the bar did not go to the bottom",
                    activity -> look.barEdge() == BarPlan.Edge.BOTTOM);
            float[] before = middleOf(home, R.id.bar_grip);
            home.recreate();
            Waits.until(home, "no bar", activity -> activity.findViewById(R.id.bar_grip).getWidth() > 0);
            float[] after = middleOf(home, R.id.bar_grip);
            assertEquals(before[0], after[0], 2);
            assertEquals(before[1], after[1], 2);
        }
    }

    @Test
    public void aTouchOnASymbolOpensItsDrawerAndTheCrossShutsIt() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            for (Drawer each : Drawer.values()) {
                float[] at = middleOf(home, each.tab);
                tap(at[0], at[1]);
                Waits.until(home, each + " did not open", activity ->
                        activity.findViewById(R.id.drawer).getVisibility() == View.VISIBLE);
                home.onActivity(activity -> {
                    assertEquals(context.getString(each.label), ((TextView) activity.findViewById(
                            R.id.drawer_title)).getText().toString());
                    assertEquals("the drawer is the whole screen", activity.findViewById(R.id.screen)
                            .getHeight(), activity.findViewById(R.id.drawer).getHeight());
                    activity.findViewById(R.id.drawer_close).performClick();
                    assertEquals(View.GONE, activity.findViewById(R.id.drawer).getVisibility());
                    assertEquals(View.VISIBLE, activity.findViewById(R.id.root).getVisibility());
                });
                Waits.until(home, "no focus", HomeActivity::hasWindowFocus);
            }
        }
    }

    @Test
    public void aHeldSymbolShowsItsNameAndSlidesToAnotherPlace() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float[] music = middleOf(home, R.id.tab_music);
            float[] librarian = middleOf(home, R.id.tab_librarian);
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, music[0], music[1]);
            Waits.until(home, "the name did not show", activity -> {
                TextView name = activity.findViewById(R.id.bar_name);
                return name.getVisibility() == View.VISIBLE && "Music".contentEquals(name.getText());
            });
            for (int step = 1; step <= 10; step++) {
                SystemClock.sleep(STEP_MS);
                send(down, MotionEvent.ACTION_MOVE, music[0],
                        music[1] + (librarian[1] - music[1]) * step / 10);
            }
            send(down, MotionEvent.ACTION_UP, librarian[0], librarian[1]);
            Waits.until(home, "the order was not kept: " + look.barOrder(), activity ->
                    "ASSISTANT,MUSIC,LIBRARIAN,GUARDIAN,CALENDAR,HEALTH,BUDGET,NOTEPAD"
                            .equals(look.barOrder()));
            home.onActivity(activity -> {
                assertEquals("a slide is not a tap", View.GONE,
                        activity.findViewById(R.id.drawer).getVisibility());
                assertEquals(View.INVISIBLE, activity.findViewById(R.id.bar_name).getVisibility());
            });
        }
    }

    @Test
    public void holdingASymbolWithoutMovingChangesNothing() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float[] music = middleOf(home, R.id.tab_music);
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, music[0], music[1]);
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 300);
            send(down, MotionEvent.ACTION_UP, music[0], music[1]);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            home.onActivity(activity -> assertEquals(View.GONE,
                    activity.findViewById(R.id.drawer).getVisibility()));
            assertEquals("", look.barOrder());
        }
    }

    @Test
    public void theBarFadesWhenLeftAloneAndIsSolidUnderAFinger() {
        look.setBarSeeThrough(40);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            Waits.until(home, "the bar did not fade", activity -> Math.abs(
                    ((FloatingBar) activity.findViewById(R.id.floating_bar)).solid() - 0.6f) < 0.01f);
            float[] music = middleOf(home, R.id.tab_music);
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, music[0], music[1]);
            Waits.until(home, "the bar did not wake", activity ->
                    ((FloatingBar) activity.findViewById(R.id.floating_bar)).solid() == 1f);
            send(down, MotionEvent.ACTION_CANCEL, music[0], music[1]);
        }
    }

    @Test
    public void theOldTwoSidesBecomeOneOrderAndStaySaved() {
        SharedPreferences prefs = context.getSharedPreferences("look", Context.MODE_PRIVATE);
        prefs.edit().putString("tabOrder.left", "MUSIC,ASSISTANT,LIBRARIAN,GUARDIAN")
                .putString("tabOrder.right", "NOTEPAD,CALENDAR,HEALTH,BUDGET").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float before = -1;
            for (int id : new int[] {R.id.tab_music, R.id.tab_assistant, R.id.tab_librarian,
                    R.id.tab_guardian, R.id.tab_notepad, R.id.tab_calendar, R.id.tab_health,
                    R.id.tab_budget}) {
                float y = middleOf(home, id)[1];
                assertTrue("a tab is out of its place", y > before);
                before = y;
            }
        }
        assertEquals("MUSIC,ASSISTANT,LIBRARIAN,GUARDIAN", prefs.getString("tabOrder.left", ""));
        assertEquals("NOTEPAD,CALENDAR,HEALTH,BUDGET", prefs.getString("tabOrder.right", ""));
    }

    /** What an older build saved in all eight drawers is found again, as tall as it was, and untouched. */
    @Test
    public void everyDrawerStillHasItsWidgetsAfterTheUpdate() {
        WidgetStore store = new WidgetStore(context);
        for (Drawer each : Drawer.values()) {
            store.saveHistory(each.name(), LayoutHistory.startingWith(WidgetLayout.empty().with(
                    new WidgetLayout.Placement(900 + each.ordinal(), each.name(), 120 + each.ordinal()))));
        }
        SharedPreferences prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE);
        java.util.Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        float dp = context.getResources().getDisplayMetrics().density;
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                for (Drawer each : Drawer.values()) {
                    activity.findViewById(each.tab).performClick();
                    android.view.ViewGroup widgets = activity.findViewById(R.id.drawer_widgets);
                    assertEquals(each.name(), 1, widgets.getChildCount());
                    assertEquals(each.name(), Math.round((120 + each.ordinal()) * dp),
                            widgets.getChildAt(0).getLayoutParams().height);
                    activity.onBackPressed();
                    assertEquals(View.GONE, activity.findViewById(R.id.drawer).getVisibility());
                }
            });
        }
        for (Drawer each : Drawer.values()) {
            String key = "history." + each.name();
            assertEquals(key, before.get(key), prefs.getAll().get(key));
        }
    }

    @Test
    public void theUsualOrderIsTheEightTabsOfBefore() {
        StringBuilder names = new StringBuilder();
        for (Drawer each : Drawer.values()) {
            names.append(names.length() == 0 ? "" : ",").append(each.name());
        }
        assertEquals(USUAL, names.toString());
    }

    // ---- Fingers -------------------------------------------------------------------------

    private static void ready(ActivityScenario<HomeActivity> home) {
        Waits.until(home, "the home screen never got focus, or has no bar", activity ->
                activity.hasWindowFocus() && activity.findViewById(R.id.bar_grip).getWidth() > 0);
        letAndroidHearOfTheGrip();
    }

    /**
     * Android passes the wish to leave the grip alone on to the part of itself that watches for the
     * back swipe. The app is not told when that has happened, so here a fixed pause is all there is.
     */
    private static void letAndroidHearOfTheGrip() {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        SystemClock.sleep(700);
    }

    private static float topOf(ActivityScenario<HomeActivity> home) {
        int[] at = new int[2];
        home.onActivity(activity -> activity.findViewById(R.id.floating_bar).getLocationOnScreen(at));
        return at[1];
    }

    private static float[] middleOf(ActivityScenario<HomeActivity> home, int id) {
        float[] middle = new float[2];
        home.onActivity(activity -> {
            View view = activity.findViewById(id);
            int[] at = new int[2];
            view.getLocationOnScreen(at);
            middle[0] = at[0] + view.getWidth() / 2f;
            middle[1] = at[1] + view.getHeight() / 2f;
        });
        return middle;
    }

    private static void tap(float x, float y) {
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, x, y);
        SystemClock.sleep(40);
        send(down, MotionEvent.ACTION_UP, x, y);
    }

    /** About a third of a second, as a person swipes. */
    private static void swipe(float x, float y, float toX, float toY) {
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, x, y);
        int steps = 24;
        for (int step = 1; step <= steps; step++) {
            SystemClock.sleep(STEP_MS);
            send(down, MotionEvent.ACTION_MOVE, x + (toX - x) * step / steps, y + (toY - y) * step / steps);
        }
        send(down, MotionEvent.ACTION_UP, toX, toY);
    }

    private static void send(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(event, true);
        event.recycle();
    }
}
