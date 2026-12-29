// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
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

/** Runs on a virtual phone: the menu under the three dots of a drawer, under a real finger. */
@RunWith(AndroidJUnit4.class)
public class DrawerMenuTest {
    private static final String THREE_VERSIONS = "at=2\nStart\t901,MUSIC,120\n"
            + "Added Clock\t901,MUSIC,120;902,MUSIC,120\n"
            + "Added Radio\t901,MUSIC,120;902,MUSIC,120;903,MUSIC,120";

    private final Instrumentation phone = InstrumentationRegistry.getInstrumentation();
    private final Context context = phone.getTargetContext();

    @Before
    @After
    public void startAndEndWithTheUsualTabs() {
        context.getSharedPreferences("look", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void undoTwiceAndRedoOnceWithoutTheMenuClosing() {
        musicHas(THREE_VERSIONS);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openMenu(home, R.id.tab_music);
            waitForUndoRedo(home, 3, "Undo: Added Radio", "Nothing to redo");
            tapLine(home, R.id.undo_widget);
            waitForUndoRedo(home, 2, "Undo: Added Clock", "Redo: Added Radio");
            tapLine(home, R.id.undo_widget);
            waitForUndoRedo(home, 1, "Nothing to undo", "Redo: Added Clock");
            tapLine(home, R.id.undo_widget); // Grey now, so it does nothing, and does not close the menu.
            SystemClock.sleep(300);
            waitForUndoRedo(home, 1, "Nothing to undo", "Redo: Added Clock");
            home.onActivity(activity -> {
                assertFalse(line(activity, R.id.undo_widget).isEnabled());
                assertTrue(line(activity, R.id.redo_widget).isEnabled());
            });
            tapLine(home, R.id.redo_widget);
            waitForUndoRedo(home, 2, "Undo: Added Clock", "Redo: Added Radio");
        }
    }

    @Test
    public void backShutsTheMenuFirstAndThenTheDrawer() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openMenu(home, R.id.tab_music);
            back();
            waitUntilShut(home);
            home.onActivity(activity -> assertTrue("the drawer went too", activity.tabDrawers().isOpen()));
            Waits.inFront(home);
            back();
            Waits.until(home, "the drawer stayed", activity -> !activity.tabDrawers().isOpen());
        }
    }

    @Test
    public void aTapBesideTheMenuShutsOnlyTheMenu() {
        musicHas(THREE_VERSIONS);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openMenu(home, R.id.tab_music);
            float[] cross = new float[2];
            home.onActivity(activity -> middle(activity.findViewById(R.id.drawer_close), cross));
            tap(cross); // The cross is beside the menu, and must not be pressed by the same tap.
            waitUntilShut(home);
            SystemClock.sleep(300);
            home.onActivity(activity -> assertTrue("the tap went on to the drawer",
                    activity.tabDrawers().isOpen()));
        }
    }

    /** The menu is a window of its own, so it must go with the screen it belongs to. */
    @Test
    public void theMenuGoesWhenHomeStartsAnewOrTheHomeButtonIsPressed() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openMenu(home, R.id.tab_music);
            home.recreate();
            Waits.inFront(home);
            home.onActivity(activity -> assertNull("a new screen with an old menu", line(activity, R.id.undo_widget)));
            openMenu(home, R.id.tab_music);
            home.onActivity(activity -> activity.onNewIntent(new Intent(activity, HomeActivity.class)));
            waitUntilShut(home);
            home.onActivity(activity -> assertFalse("the drawer stayed", activity.tabDrawers().isOpen()));
        }
    }

    @Test
    public void eachTabHasItsOwnLines() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.inFront(home);
            home.onActivity(activity -> {
                hasLines(activity, R.id.tab_music, true, false);
                hasLines(activity, R.id.tab_assistant, false, false);
                hasLines(activity, R.id.tab_guardian, false, true);
            });
        }
    }

    private static void hasLines(HomeActivity activity, int tab, boolean edit, boolean guardian) {
        activity.findViewById(tab).performClick();
        assertEquals(View.VISIBLE, Waits.menuLine(activity, R.id.add_widget).getVisibility());
        assertEquals(edit ? View.VISIBLE : View.GONE, line(activity, R.id.edit_tab).getVisibility());
        assertEquals(guardian ? View.VISIBLE : View.GONE, line(activity, R.id.guardian_page).getVisibility());
        assertEquals(guardian ? View.VISIBLE : View.GONE, line(activity, R.id.guardian_log).getVisibility());
        activity.onBackPressed();
        assertNull("the menu outlived its drawer", line(activity, R.id.add_widget));
    }

    @Test
    public void theGuardiansLinesOpenItsPageAndItsLog() {
        opens(R.id.guardian_page, GuardianActivity.class);
        opens(R.id.guardian_log, GuardianLogActivity.class);
    }

    private void opens(int id, Class<? extends Activity> page) {
        // It sees that the page is asked for, and keeps it from opening.
        Instrumentation.ActivityMonitor asked = phone.addMonitor(page.getName(), null, true);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openMenu(home, R.id.tab_guardian);
            tapLine(home, id);
            waitUntilShut(home);
            Waits.until(home, page.getSimpleName() + " did not open", activity -> asked.getHits() == 1);
        } finally {
            phone.removeMonitor(asked);
        }
    }

    @Test
    public void anEmptyDrawerHasAButtonToAddAWidgetAndAFullOneHasNot() {
        musicHas(THREE_VERSIONS);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.inFront(home);
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_music).performClick();
                assertEquals(View.GONE, activity.findViewById(R.id.add_first_widget).getVisibility());
                activity.findViewById(R.id.drawer_close).performClick();
                activity.findViewById(R.id.tab_health).performClick();
            });
            OwnTabsTest.click("Add widget");
            OwnTabsTest.find(node -> OwnTabsTest.says(node, "Choose a widget"::equals), "the list of widgets");
        }
    }

    @Test
    public void addWidgetInTheMenuShutsItAndOpensTheList() {
        musicHas(THREE_VERSIONS);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openMenu(home, R.id.tab_music);
            tapLine(home, R.id.add_widget);
            waitUntilShut(home);
            OwnTabsTest.find(node -> OwnTabsTest.says(node, "Choose a widget"::equals), "the list of widgets");
        }
    }

    @Test
    public void aWidgetThatIsBeingResizedIsDoneWhenTheMenuOpens() {
        musicHas(THREE_VERSIONS);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.inFront(home);
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_music).performClick();
                ViewGroup widgets = activity.findViewById(R.id.drawer_widgets);
                activity.widgetDesk().beginEditing((LongPressFrame) widgets.getChildAt(0),
                        new WidgetStore(activity).history("MUSIC").current().in("MUSIC").get(0), null);
                assertEquals(901, activity.widgetDesk().editingId());
                activity.findViewById(R.id.drawer_more).performClick();
                assertEquals(0, activity.widgetDesk().editingId());
            });
        }
    }

    // ---- Helpers -------------------------------------------------------------------------

    private void musicHas(String history) {
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit()
                .putString("history.MUSIC", history).commit();
    }

    private static View line(HomeActivity activity, int id) {
        return activity.tabDrawers().menu().line(id);
    }

    /** Opens a drawer and taps its three dots, and waits until the menu can be tapped. */
    private static void openMenu(ActivityScenario<HomeActivity> home, int tab) {
        Waits.inFront(home);
        home.onActivity(activity -> activity.findViewById(tab).performClick());
        Waits.settled(home, activity -> activity.findViewById(R.id.drawer).getTranslationY() + "");
        float[] dots = new float[2];
        home.onActivity(activity -> middle(activity.findViewById(R.id.drawer_more), dots));
        tap(dots);
        Waits.until(home, "the menu did not open", activity -> {
            View line = line(activity, R.id.undo_widget);
            return line != null && line.hasWindowFocus() && line.getHeight() > 0;
        });
        Waits.settled(home, activity -> {
            float[] at = new float[2];
            middle(line(activity, R.id.undo_widget), at);
            return at[0] + "," + at[1];
        });
    }

    private static void waitUntilShut(ActivityScenario<HomeActivity> home) {
        Waits.until(home, "the menu is still open", activity -> line(activity, R.id.undo_widget) == null);
    }

    private static void waitForUndoRedo(ActivityScenario<HomeActivity> home, int widgets, String undo,
            String redo) {
        Waits.until(home, "not " + widgets + " widgets with " + undo + " and " + redo, activity -> {
            TextView undoLine = (TextView) line(activity, R.id.undo_widget);
            TextView redoLine = (TextView) line(activity, R.id.redo_widget);
            return undoLine != null && undo.contentEquals(undoLine.getText())
                    && redo.contentEquals(redoLine.getText())
                    && ((ViewGroup) activity.findViewById(R.id.drawer_widgets)).getChildCount() == widgets;
        });
    }

    private static void tapLine(ActivityScenario<HomeActivity> home, int id) {
        float[] at = new float[2];
        home.onActivity(activity -> {
            assertNotNull("the menu is shut", line(activity, id));
            middle(line(activity, id), at);
        });
        tap(at);
    }

    private static void middle(View view, float[] middle) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        middle[0] = at[0] + view.getWidth() / 2f;
        middle[1] = at[1] + view.getHeight() / 2f;
    }

    private void back() {
        assertTrue(phone.getUiAutomation().performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK));
    }

    private static void tap(float[] at) {
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, at);
        SystemClock.sleep(40);
        send(down, MotionEvent.ACTION_UP, at);
    }

    private static void send(long down, int action, float[] at) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at[0], at[1], 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(event, true);
        event.recycle();
    }
}
