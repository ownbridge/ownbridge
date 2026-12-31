// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;


/**
 * Runs on a virtual phone with Android's swipe navigation on (see try_it.sh): the floating bar under
 * a finger. The touches are put in on the screen itself, so Android's back swipe sees them too and
 * may take them, as on a real phone.
 */
@RunWith(AndroidJUnit4.class)
public class FloatingBarTest {
    /** With OwnBridge's own four there is no room for the last, so Notepad starts off the bar. */
    private static final String USUAL =
            "SUMMARY,ASSISTANT,LIBRARIAN,GUARDIAN,MUSIC,CALENDAR,HEALTH,BUDGET,NOTEPAD";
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
            home.onActivity(activity -> assertEquals("Android took a touch", 0, bar(activity).touchesLost()));
        }
    }

    /** The same swipe without asking Android to leave the grip alone. It shows the test above can fail. */
    @Test
    public void withoutAskingAndroidTheSameDragIsTakenAsBack() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> bar(activity).leaveGripToBackSwipe());
            letAndroidHearOfTheGrip();
            float[] grip = middleOf(home, R.id.bar_grip);
            float[] screen = middleOf(home, R.id.floating_bar);
            swipe(2 * screen[0] - 2, grip[1], 2 * screen[0] - grip[0], grip[1]);
            assertTrue("Android did not take the swipe, so this phone cannot test the back swipe",
                    Waits.within(home, 3000, activity -> bar(activity).touchesLost() == 1));
            assertEquals("a lost touch puts the bar back", BarPlan.Edge.RIGHT, look.barEdge());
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

    /** Slim and wide. With the bar at a side the room is kept too, so moving the bar moves no icon. */
    @Test
    public void theDesktopEndsAboveABarAtTheBottom() {
        int[] rows = new int[2];
        for (boolean wide : new boolean[] {false, true}) {
            look.setBarIsWide(wide);
            for (BarPlan.Edge edge : new BarPlan.Edge[] {BarPlan.Edge.RIGHT, BarPlan.Edge.BOTTOM}) {
                look.setBarPlace(edge, 0.5f);
                try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
                    ready(home);
                    Waits.until(home, "the desktop reaches under the bar", activity -> {
                        View desktop = activity.findViewById(R.id.desktop_grid);
                        View grip = activity.findViewById(R.id.bar_grip);
                        return desktop.getHeight() > 0 && (edge != BarPlan.Edge.BOTTOM
                                || topOnScreen(desktop) + desktop.getHeight() <= topOnScreen(grip));
                    });
                    home.onActivity(activity -> rows[edge == BarPlan.Edge.BOTTOM ? 1 : 0] =
                            ((DesktopGrid) activity.findViewById(R.id.desktop_grid)).rows());
                }
            }
            assertTrue(rows[0] > 0);
            assertEquals("moving the bar changes the rows", rows[0], rows[1]);
        }
    }

    private static int topOnScreen(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1];
    }

    @Test
    public void aTouchOnASymbolOpensItsDrawerAndTheCrossShutsIt() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            for (Drawer each : onTheBar()) {
                float[] at = middleOf(home, each.tab);
                if (each == Drawer.SUMMARY) { // It has a page, and that page opens its drawer.
                    Instrumentation phone = InstrumentationRegistry.getInstrumentation();
                    Instrumentation.ActivityMonitor page = phone.addMonitor(SummaryActivity.class.getName(), null, false);
                    tap(at[0], at[1]);
                    Activity opened = phone.waitForMonitorWithTimeout(page, Waits.LONG_MS);
                    phone.removeMonitor(page);
                    assertNotNull("the page did not open", opened);
                    phone.runOnMainSync(opened::finish);
                    Waits.until(home, "no focus", HomeActivity::hasWindowFocus);
                    continue;
                }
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
                    "SUMMARY,ASSISTANT,MUSIC,LIBRARIAN,GUARDIAN,CALENDAR,HEALTH,BUDGET,NOTEPAD"
                            .equals(look.barOrder()));
            home.onActivity(activity -> {
                assertEquals("a slide is not a tap", View.GONE,
                        activity.findViewById(R.id.drawer).getVisibility());
                assertEquals(View.INVISIBLE, activity.findViewById(R.id.bar_name).getVisibility());
            });
            SystemClock.sleep(500);
            home.onActivity(activity -> assertTrue("a slide opened the menu", activity.hasWindowFocus()));
        }
    }

    @Test
    public void holdingAFixedTabWithoutMovingChangesNothing() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float[] guardian = middleOf(home, R.id.tab_guardian);
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, guardian[0], guardian[1]);
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 300);
            send(down, MotionEvent.ACTION_UP, guardian[0], guardian[1]);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            SystemClock.sleep(500); // Long enough for a menu to take the focus.
            home.onActivity(activity -> {
                assertEquals(View.GONE, activity.findViewById(R.id.drawer).getVisibility());
                assertTrue("a menu opened", activity.hasWindowFocus());
            });
            assertEquals("", look.barOrder());
        }
    }

    @Test
    public void theBarFadesWhenLeftAloneAndIsSolidUnderAFinger() {
        look.setBarSeeThrough(40);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            Waits.until(home, "the bar did not fade", activity -> Math.abs(
                    bar(activity).solid() - 0.6f) < 0.01f);
            float[] music = middleOf(home, R.id.tab_music);
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, music[0], music[1]);
            Waits.until(home, "the bar did not wake", activity ->
                    bar(activity).solid() == 1f);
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
            for (int id : new int[] {R.id.tab_summary, R.id.tab_music, R.id.tab_assistant,
                    R.id.tab_librarian, R.id.tab_guardian, R.id.tab_notepad, R.id.tab_calendar,
                    R.id.tab_health}) { // The last of the owner's own, Budget, no longer fits.
                float y = middleOf(home, id)[1];
                assertTrue("a tab is out of its place", y > before);
                before = y;
            }
        }
        assertEquals("MUSIC,ASSISTANT,LIBRARIAN,GUARDIAN", prefs.getString("tabOrder.left", ""));
        assertEquals("NOTEPAD,CALENDAR,HEALTH,BUDGET", prefs.getString("tabOrder.right", ""));
    }

    /**
     * The exact text that 0.3.39 saves for each drawer and the desktop, with a version to undo in
     * one of them. It is found again, as tall as it was, and opening the drawers leaves it alone.
     */
    @Test
    public void everyDrawerStillHasItsWidgetsAfterTheUpdate() {
        SharedPreferences prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE);
        SharedPreferences.Editor older = prefs.edit();
        for (Drawer each : Drawer.values()) {
            older.putString("history." + each.name(), "at=0\nStart\t" + (900 + each.ordinal()) + ","
                    + each.name() + "," + heightOf(each));
        }
        older.putString("history.MUSIC",
                "at=1\nStart\t904,MUSIC,176\nAdded Clock\t904,MUSIC,176;950,MUSIC,240");
        older.putString("history.desktop", "at=0\nStart\t960,desktop,120");
        older.commit();
        java.util.Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        float dp = context.getResources().getDisplayMetrics().density;
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.inFront(home);
            home.onActivity(activity -> {
                assertEquals(960, activity.widgetDesk().desktopLayout().in("desktop").get(0).id);
                assertEquals("off the bar, and kept", 1, activity.widgetDesk().widgetCount("NOTEPAD"));
                for (Drawer each : onTheBar()) {
                    activity.tabDrawers().open(each);
                    ViewGroup widgets = activity.findViewById(R.id.drawer_widgets);
                    assertEquals(each.name(), each == Drawer.MUSIC ? 2 : 1, widgets.getChildCount());
                    assertEquals(each.name(), Math.round(heightOf(each) * dp),
                            widgets.getChildAt(0).getLayoutParams().height);
                    assertEquals(each == Drawer.MUSIC,
                            Waits.menuLine(activity, R.id.undo_widget).isEnabled());
                    activity.onBackPressed();
                    assertEquals(View.GONE, activity.findViewById(R.id.drawer).getVisibility());
                }
            });
        }
        for (String key : before.keySet()) {
            assertEquals(key, before.get(key), prefs.getAll().get(key));
        }
    }

    /** The tabs of the first day, without the one that does not fit. */
    private static List<Drawer> onTheBar() {
        List<Drawer> shown = new ArrayList<>(Arrays.asList(Drawer.values()));
        shown.remove(Drawer.NOTEPAD);
        return shown;
    }

    private static int heightOf(Drawer drawer) {
        return 160 + 4 * drawer.ordinal();
    }

    /** A solid bar once hid its own symbols, because its shadow layer lay over them. */
    @Test
    public void theSymbolsCanBeSeenOnASolidBar() {
        look.setBarSeeThrough(0);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> assertEquals(1f, bar(activity).solid(), 0f));
            Bitmap screen = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            int ink = context.getColor(R.color.logo_ink); // The usual look is the dark one, and this is its ink.
            for (Drawer each : onTheBar()) {
                assertTrue(each + " cannot be seen", inkIn(screen, home, each.tab, ink) > 40);
            }
            // Our own four are folded. One colour for the whole symbol would lose the blue side.
            int blue = context.getColor(R.color.logo_blue);
            for (Drawer each : new Drawer[] {Drawer.SUMMARY, Drawer.GUARDIAN, Drawer.ASSISTANT, Drawer.LIBRARIAN}) {
                assertTrue(each + " lost its fold", inkIn(screen, home, each.tab, blue) > 40);
            }
            assertTrue("the grip cannot be seen", dotsIn(screen, home, R.id.bar_grip) > 40);
        }
    }

    private static int inkIn(Bitmap screen, ActivityScenario<HomeActivity> home, int id, int ink) {
        int found = 0;
        for (int dot : pixelsOf(screen, home, id)) {
            if (Math.abs(Color.red(dot) - Color.red(ink)) < 24
                    && Math.abs(Color.green(dot) - Color.green(ink)) < 24
                    && Math.abs(Color.blue(dot) - Color.blue(ink)) < 24) {
                found++;
            }
        }
        return found;
    }

    /** The grip's line is a little see-through, so it is only looked for as clearly lighter dots. */
    private static int dotsIn(Bitmap screen, ActivityScenario<HomeActivity> home, int id) {
        int found = 0;
        for (int dot : pixelsOf(screen, home, id)) {
            if (Color.red(dot) > 130) {
                found++;
            }
        }
        return found;
    }

    /** The middle 24 dp or so of a view, on the picture, which stays inside the bar. */
    private static int[] pixelsOf(Bitmap screen, ActivityScenario<HomeActivity> home, int id) {
        float[] middle = middleOf(home, id);
        float dp = InstrumentationRegistry.getInstrumentation().getTargetContext().getResources()
                .getDisplayMetrics().density;
        int half = Math.round(12 * dp);
        int[] dots = new int[4 * half * half];
        screen.getPixels(dots, 0, 2 * half, Math.round(middle[0]) - half, Math.round(middle[1]) - half,
                2 * half, 2 * half);
        return dots;
    }

    @Test
    public void aFingerThatTremblesOnTheBorderOfTwoSymbolsMovesNothing() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float[] music = middleOf(home, R.id.tab_music);
            float[] calendar = middleOf(home, R.id.tab_calendar);
            float border = (music[1] + calendar[1]) / 2;
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, music[0], border - 3);
            Waits.until(home, "the name did not show", activity ->
                    activity.findViewById(R.id.bar_name).getVisibility() == View.VISIBLE);
            for (int step = 0; step < 7; step++) { // Odd, so it ends on the other side.
                send(down, MotionEvent.ACTION_MOVE, music[0], border + (step % 2 == 0 ? 3 : -3));
            }
            send(down, MotionEvent.ACTION_UP, music[0], border + 3);
            Waits.until(home, "a finger that trembles counts as still, so the menu opens", activity ->
                    !activity.hasWindowFocus());
            assertEquals("", look.barOrder());
        }
    }

    @Test
    public void aTouchThatAndroidTakesAwayPutsTheOrderBack() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float[] music = middleOf(home, R.id.tab_music);
            float[] assistant = middleOf(home, R.id.tab_assistant);
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, music[0], music[1]);
            Waits.until(home, "the name did not show", activity ->
                    activity.findViewById(R.id.bar_name).getVisibility() == View.VISIBLE);
            send(down, MotionEvent.ACTION_MOVE, music[0], assistant[1]);
            send(down, MotionEvent.ACTION_CANCEL, music[0], assistant[1]);
            Waits.until(home, "the touch was not seen as lost", activity -> bar(activity).touchesLost() == 1);
            assertEquals("", look.barOrder());
            assertEquals(music[1], middleOf(home, R.id.tab_music)[1], 1);
        }
    }

    @Test
    public void aTapOnTheGripOpensItsMenu() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            float[] grip = middleOf(home, R.id.bar_grip);
            tap(grip[0], grip[1]);
            Waits.until(home, "no menu took the focus", activity -> !activity.hasWindowFocus());
            assertEquals(BarPlan.Edge.RIGHT, look.barEdge());
        }
    }

    /**
     * The bar's view covers the whole space, so a touch a little beside the bar must fall through it
     * to the desktop, and a touch on the bar must not. The desktop's own touch code is swapped for one
     * that only counts, so this does not hang on how fast a slow virtual phone thinks a swipe was.
     */
    @Test
    public void aTouchBesideTheBarReachesTheDesktopAndOneOnTheBarDoesNot() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            int[] reached = new int[1];
            home.onActivity(activity -> activity.findViewById(R.id.dismiss).setOnTouchListener(
                    (view, event) -> {
                        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                            reached[0]++;
                        }
                        return true;
                    }));
            float dp = context.getResources().getDisplayMetrics().density;
            float[] music = middleOf(home, R.id.tab_music);
            // The bar is on the right, 48 dp with its gap. This is 8 dp past its inner side.
            tap(music[0] - 32 * dp, music[1]);
            Waits.until(home, "the touch beside the bar did not reach the desktop",
                    activity -> reached[0] == 1);

            tap(music[0], music[1]);
            Waits.until(home, "the touch on the bar did not open its drawer", activity ->
                    activity.findViewById(R.id.drawer).getVisibility() == View.VISIBLE);
            home.onActivity(activity -> assertEquals("a touch on the bar went through it", 1, reached[0]));
        }
    }

    /** Two widgets in one drawer: one is carried past the other, and then to the bin and back by undo. */
    @Test
    public void aWidgetIsCarriedInAFullScreenDrawerAndToTheBin() {
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().putString("history.MUSIC",
                "at=0\nStart\t901,MUSIC,120;902,MUSIC,120").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> activity.findViewById(R.id.tab_music).performClick());
            Waits.settled(home, activity -> activity.findViewById(R.id.drawer).getTranslationY() + "");
            float dp = context.getResources().getDisplayMetrics().density;
            float[] first = widgetAt(home, 0);
            carry(home, first, first[0], first[1] + 170 * dp);
            Waits.until(home, "the widgets did not change places", activity -> ids(activity).equals("902,901"));

            float[] bin = new float[2];
            home.onActivity(activity -> System.arraycopy(
                    activity.desktop().bins().centreOnScreen(DropBins.Bin.TOP), 0, bin, 0, 2));
            carry(home, widgetAt(home, 0), bin[0], bin[1]);
            Waits.until(home, "the bin did not take it", activity -> ids(activity).equals("901"));
            home.onActivity(activity -> {
                assertFalse("the bins are gone", activity.desktop().bins().isShown());
                Waits.menuLine(activity, R.id.undo_widget).performClick();
                assertEquals("902,901", ids(activity));
            });
        }
    }

    /** Small fixes 41 and 43. How fast it may go is worked out in EdgeScrollTest for any screen. */
    @Test
    public void aWidgetHeldAtTheEdgeOfATallDrawerScrollsIt() {
        StringBuilder many = new StringBuilder("at=0\nStart\t901,MUSIC,300");
        for (int id = 902; id <= 908; id++) {
            many.append(";").append(id).append(",MUSIC,300");
        }
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit()
                .putString("history.MUSIC", many.toString()).commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> activity.findViewById(R.id.tab_music).performClick());
            Waits.settled(home, activity -> activity.findViewById(R.id.drawer).getTranslationY() + "");
            float[] from = widgetAt(home, 0);
            float[] edge = new float[1];
            int[] toScroll = new int[1];
            home.onActivity(activity -> {
                View list = (View) activity.findViewById(R.id.drawer_widgets).getParent();
                int[] at = new int[2];
                list.getLocationOnScreen(at);
                edge[0] = at[1] + list.getHeight() - 4;
                toScroll[0] = activity.findViewById(R.id.drawer_widgets).getHeight() - list.getHeight();
            });
            assertTrue("nothing to scroll", toScroll[0] > 0);
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, from[0], from[1]);
            Waits.until(home, "the widget was not lifted", activity -> ((LongPressFrame)
                    ((ViewGroup) activity.findViewById(R.id.drawer_widgets)).getChildAt(0)).isHeld());
            long began = SystemClock.uptimeMillis();
            for (int step = 1; step <= 12; step++) {
                SystemClock.sleep(STEP_MS);
                send(down, MotionEvent.ACTION_MOVE, from[0], from[1] + (edge[0] - from[1]) * step / 12);
            }
            // The finger now stays where it is.
            Waits.until(home, "it did not scroll to the end", activity ->
                    !((View) activity.findViewById(R.id.drawer_widgets).getParent()).canScrollVertically(1));
            float seconds = (SystemClock.uptimeMillis() - began) / 1000f;
            float dp = context.getResources().getDisplayMetrics().density;
            assertTrue("too fast: " + toScroll[0] + " px in " + seconds + " s",
                    toScroll[0] <= ColumnDrag.FASTEST_DP * dp * seconds * 1.1f);
            send(down, MotionEvent.ACTION_UP, from[0], edge[0]);
            Waits.until(home, "it was not put down at the end", activity -> ids(activity).endsWith(",901"));
        }
    }

    private static String ids(HomeActivity activity) {
        StringBuilder ids = new StringBuilder();
        for (WidgetLayout.Placement each : new WidgetStore(activity).history("MUSIC").current().in("MUSIC")) {
            ids.append(ids.length() == 0 ? "" : ",").append(each.id);
        }
        return ids.toString();
    }

    private static float[] widgetAt(ActivityScenario<HomeActivity> home, int index) {
        float[] middle = new float[2];
        Waits.until(home, "no widget there", activity -> {
            ViewGroup widgets = activity.findViewById(R.id.drawer_widgets);
            return widgets.getChildCount() > index && widgets.getChildAt(index).getHeight() > 0;
        });
        home.onActivity(activity -> {
            View widget = ((ViewGroup) activity.findViewById(R.id.drawer_widgets)).getChildAt(index);
            int[] at = new int[2];
            widget.getLocationOnScreen(at);
            middle[0] = at[0] + widget.getWidth() / 2f;
            middle[1] = at[1] + widget.getHeight() / 2f;
        });
        return middle;
    }

    private static void carry(ActivityScenario<HomeActivity> home, float[] from, float x, float y) {
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, from[0], from[1]);
        Waits.until(home, "the widget was not lifted", activity -> {
            ViewGroup widgets = activity.findViewById(R.id.drawer_widgets);
            for (int i = 0; i < widgets.getChildCount(); i++) {
                if (((LongPressFrame) widgets.getChildAt(i)).isHeld()) {
                    return true;
                }
            }
            return false;
        });
        for (int step = 1; step <= 12; step++) {
            SystemClock.sleep(STEP_MS);
            send(down, MotionEvent.ACTION_MOVE, from[0] + (x - from[0]) * step / 12,
                    from[1] + (y - from[1]) * step / 12);
        }
        send(down, MotionEvent.ACTION_UP, x, y);
    }

    private static FloatingBar bar(HomeActivity activity) {
        return activity.findViewById(R.id.floating_bar);
    }

    @Test
    public void theUsualOrderIsSummaryAndThenTheEightTabsOfBefore() {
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
