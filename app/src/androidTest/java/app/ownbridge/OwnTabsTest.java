// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.accessibilityservice.AccessibilityService;
import android.app.UiAutomation;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.function.Predicate;

/**
 * Runs on a virtual phone: the owner's own tabs, through the same menu and questions the owner uses,
 * and a desktop widget carried onto a tab. The widgets are numbers Android does not know, which show
 * as a note, because only where they are saved matters here.
 */
@RunWith(AndroidJUnit4.class)
public class OwnTabsTest {
    /** Notepad does not fit beside OwnBridge's own four, so it starts off the bar. */
    private static final String ALL_EIGHT =
            "SUMMARY,ASSISTANT,LIBRARIAN,GUARDIAN,MUSIC,CALENDAR,HEALTH,BUDGET";

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final SharedPreferences widgets =
            context.getSharedPreferences("widgets", Context.MODE_PRIVATE);
    private final SharedPreferences look = context.getSharedPreferences("look", Context.MODE_PRIVATE);

    @Before
    @After
    public void startAndEndWithTheUsualTabs() {
        look.edit().clear().commit();
        widgets.edit().clear().commit();
    }

    @Test
    public void onlyWhatIsOffIsSavedAboutTabsUntilTheOwnerChangesOne() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            assertEquals(ALL_EIGHT, onTheBar());
            for (String key : look.getAll().keySet()) {
                assertFalse(key, key.startsWith("tab") && !key.equals("tabs.off"));
            }
            assertEquals("NOTEPAD", look.getString("tabs.off", ""));
        }
    }

    @Test
    public void aTabGetsAnotherNameAndIconAndKeepsItsWidgets() {
        widgets.edit().putString("history.MUSIC", "at=0\nStart\t901,MUSIC,160").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            chooseInMenu(home, "Edit a tab");
            click("Music");
            type("Radio; \"1, 2\"");
            click("Coffee");
            click("Save");
            Waits.until(home, "the new name is not on the bar", activity ->
                    tabCalled(activity, "Radio; \"1, 2\"") != null);
            home.recreate();
            ready(home);
            home.onActivity(activity -> {
                tabCalled(activity, "Radio; \"1, 2\"").performClick();
                assertEquals("Radio; \"1, 2\"",
                        ((TextView) activity.findViewById(R.id.drawer_title)).getText().toString());
                assertEquals(1, shownWidgets(activity));
            });
            assertEquals(ALL_EIGHT, onTheBar());
            assertEquals("COFFEE", look.getString("tab.icon.MUSIC", ""));
        }
    }

    @Test
    public void aRemovedTabKeepsItsWidgetsAndComesBackAfterARestart() {
        String saved = "at=1\nStart\t\nAdded Clock\t901,HEALTH,160";
        widgets.edit().putString("history.HEALTH", saved).commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            chooseInMenu(home, "Edit a tab");
            click("Health");
            click("Remove tab");
            find(node -> says(node, text -> text.startsWith("It holds 1 widget.")), "the count");
            click("Remove");
            Waits.until(home, "the tab is still there", activity ->
                    activity.findViewById(R.id.tab_health) == null);
            assertEquals("its widgets stay saved", saved, widgets.getString("history.HEALTH", ""));
        }
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> assertNull(activity.findViewById(R.id.tab_health)));
            chooseInMenu(home, "Bring back Health");
            Waits.until(home, "the tab did not come back", activity ->
                    activity.findViewById(R.id.tab_health) != null);
            assertEquals("in its old place", ALL_EIGHT, onTheBar());
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_health).performClick();
                assertEquals(1, shownWidgets(activity));
            });
        }
    }

    @Test
    public void aSecondRemovedTabLetsTheFirstGoAndMakesRoomForANewOne() {
        widgets.edit().putString("history.MUSIC", "at=0\nStart\t901,MUSIC,160").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            remove(home, "Music", R.id.tab_music);
            assertTrue(widgets.contains("history.MUSIC"));
            remove(home, "Budget", R.id.tab_budget);
            Waits.until(home, "what Music held is still saved", activity ->
                    !widgets.contains("history.MUSIC"));

            chooseInMenu(home, "Add a tab");
            type("Fishing");
            click("Fish");
            click("Add");
            Waits.until(home, "no new tab", activity -> tabCalled(activity, "Fishing") != null);
            assertEquals("SUMMARY,ASSISTANT,LIBRARIAN,GUARDIAN,CALENDAR,HEALTH,T1", onTheBar());
            home.recreate();
            ready(home);
            home.onActivity(activity -> {
                tabCalled(activity, "Fishing").performClick();
                assertEquals(0, shownWidgets(activity));
            });
        }
    }

    /** The app was stopped after the list was saved and before the widgets were let go. */
    @Test
    public void aRemovalThatWasCutShortIsFinishedAtTheNextStart() {
        look.edit().putString("tabs.own", "CALENDAR,HEALTH").putString("tabs.removed", "BUDGET")
                .putString("tabs.gone", "MUSIC").commit();
        widgets.edit().putString("history.MUSIC", "at=0\nStart\t901,MUSIC,160")
                .putString("history.BUDGET", "at=0\nStart\t902,BUDGET,160")
                .putString("history.HEALTH", "at=0\nStart\t903,HEALTH,160").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            assertFalse(widgets.contains("history.MUSIC"));
            assertFalse(look.contains("tabs.gone"));
            assertTrue("the one that can come back", widgets.contains("history.BUDGET"));
            assertTrue(widgets.contains("history.HEALTH"));
        }
        look.edit().putString("tabs.gone", "HEALTH").commit(); // Damage: a tab that is in use.
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            assertTrue("a tab in use lost its widgets", widgets.contains("history.HEALTH"));
        }
    }

    /** Saved as a tab of the owner's is, with a widget in it. A name may hold any sign. */
    @Test
    public void aTabTheOwnerMadeKeepsItsWidgetsAndItsOrder() {
        look.edit().putString("tabs.own", "MUSIC,T1").putString("tab.name.T1", "A,b;c\t|")
                .putString("tab.icon.T1", "FROM_A_LATER_BUILD").putInt("tabs.next", 2)
                .putString("bar.order", "T1,GUARDIAN,ASSISTANT,LIBRARIAN,MUSIC").commit();
        widgets.edit().putString("history.T1", "at=0\nStart\t901,T1,160").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            assertEquals("SUMMARY,T1,GUARDIAN,ASSISTANT,LIBRARIAN,MUSIC", onTheBar());
            home.onActivity(activity -> {
                tabCalled(activity, "A,b;c\t|").performClick();
                assertEquals(1, shownWidgets(activity));
            });
        }
    }

    @Test
    public void aDesktopWidgetIsCarriedOntoATabAndUndoOnEitherSideBringsItBack() {
        widgets.edit().putString("history.desktop",
                "at=0\nStart\t960,desktop,120,1,1,2,2,").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            carryOntoTab(home, R.id.tab_health, "Health");
            Waits.until(home, "it is not in the drawer", activity -> in(activity, "HEALTH") == 1);
            home.onActivity(activity -> {
                assertEquals("it is still on the desktop", 0, in(activity, "desktop"));
                assertEquals("the name is gone", View.INVISIBLE,
                        activity.findViewById(R.id.bar_name).getVisibility());
                assertFalse("the bins are gone", activity.desktop().bins().isShown());
                assertEquals("no drawer opened", View.GONE,
                        activity.findViewById(R.id.drawer).getVisibility());

                activity.widgetDesk().undo("desktop");
                assertEquals(1, in(activity, "desktop"));
                assertEquals("it is in two places", 0, in(activity, "HEALTH"));
                activity.widgetDesk().redo("desktop");
                assertEquals(0, in(activity, "desktop"));
                assertEquals(1, in(activity, "HEALTH"));

                activity.findViewById(R.id.tab_health).performClick();
                assertEquals(1, shownWidgets(activity));
                Waits.menuLine(activity, R.id.undo_widget).performClick();
                assertEquals(0, shownWidgets(activity));
                assertEquals("undo in the drawer puts it back", 1, in(activity, "desktop"));
            });
        }
        WidgetStore store = new WidgetStore(context);
        assertEquals("saved too", 1, store.history("desktop").current().in("desktop").size());
        assertEquals(0, store.history("HEALTH").current().in("HEALTH").size());
    }

    @Test
    public void theServicesSayHowTheyAreAboveThePinnedAppsOnly() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            Waits.until(home, "the places have no size", activity ->
                    activity.findViewById(R.id.info_services).getHeight() > 0);
            home.onActivity(activity -> {
                ViewGroup places = activity.findViewById(R.id.info_services);
                String[] names = {"Summary", "Guardian", "Assistant", "Librarian"};
                String[] says = {"Nothing yet", "Not set up", "Comes later", "Comes later"};
                assertEquals(names.length, places.getChildCount());
                for (int i = 0; i < names.length; i++) {
                    TextView name = places.getChildAt(i).findViewById(R.id.service_name);
                    TextView status = places.getChildAt(i).findViewById(R.id.service_status);
                    assertEquals(names[i], name.getText().toString());
                    assertEquals(says[i], status.getText().toString());
                    for (TextView each : new TextView[] {name, status}) {
                        assertEquals(each.getText() + " needs two lines", 1, each.getLineCount());
                        assertEquals(each.getText() + " is cut off", 0,
                                each.getLayout().getEllipsisCount(0));
                    }
                }
                activity.findViewById(R.id.app_button).performClick();
                assertEquals(View.GONE, places.getVisibility());
            });
        }
    }

    // ---- Holding a tab, and the menu in its drawer ----------------------------------------

    @Test
    public void holdingATabAndLettingGoOffersToChangeOrRemoveIt() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            hold(home, R.id.tab_music);
            click("Name and icon");
            type("Radio");
            click("Save");
            Waits.until(home, "the new name is not on the bar", activity ->
                    tabCalled(activity, "Radio") != null);
            ready(home);
            hold(home, R.id.tab_health);
            click("Remove tab");
            click("Remove");
            Waits.until(home, "the tab is still there", activity ->
                    activity.findViewById(R.id.tab_health) == null);
            home.onActivity(activity -> assertEquals("holding opened the drawer", View.GONE,
                    activity.findViewById(R.id.drawer).getVisibility()));
        }
    }

    @Test
    public void theMenuInTheDrawerChangesTheTabThatIsOpen() {
        widgets.edit().putString("history.MUSIC", "at=0\nStart\t901,MUSIC,160").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_guardian).performClick();
                assertEquals("a fixed tab can be edited", View.GONE,
                        Waits.menuLine(activity, R.id.edit_tab).getVisibility());
                activity.findViewById(R.id.drawer_close).performClick();
                activity.findViewById(R.id.tab_music).performClick();
            });
            click("More for this tab");
            click("Edit tab");
            type("Radio");
            click("Save");
            Waits.until(home, "the open drawer has the old name", activity -> "Radio".contentEquals(
                    ((TextView) activity.findViewById(R.id.drawer_title)).getText()));
            home.onActivity(activity -> assertEquals(1, shownWidgets(activity)));
            click("More for this tab");
            click("Edit tab");
            click("Remove tab");
            click("Remove");
            Waits.until(home, "the drawer of a removed tab stays open", activity ->
                    activity.findViewById(R.id.drawer).getVisibility() == View.GONE
                            && activity.findViewById(R.id.tab_music) == null);
            assertTrue("its widgets stay saved", widgets.contains("history.MUSIC"));
        }
    }

    // ---- Day or night starts while the owner is busy (small fix 42) --------------------------

    @Test
    public void aHalfTypedNameSurvivesTheStartOfTheNight() {
        nightIs(false);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            HomeActivity first = itself(home);
            hold(home, R.id.tab_music);
            click("Name and icon");
            type("Radio");
            nightIs(true);
            home.onActivity(HomeActivity::followTheTime);
            SystemClock.sleep(2500); // It looks again every second.
            assertSame("the screen was started anew", first, itself(home));
            find(node -> node.isEditable() && says(node, "Radio"::equals), "the typed name");
            click("Save");
            Waits.until(home, "the night never came", activity -> activity != first && isDark(activity));
            Waits.until(home, "the name is lost", activity -> tabCalled(activity, "Radio") != null);
        }
    }

    @Test
    public void anOpenDrawerStaysOpenWhenTheNightStarts() {
        nightIs(false);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            HomeActivity first = itself(home);
            home.onActivity(activity -> activity.findViewById(R.id.tab_music).performClick());
            nightIs(true);
            home.onActivity(HomeActivity::followTheTime);
            SystemClock.sleep(2500);
            assertSame("the screen was started anew", first, itself(home));
            home.onActivity(activity -> activity.findViewById(R.id.drawer_close).performClick());
            Waits.until(home, "the night never came", activity -> activity != first && isDark(activity));
        }
    }

    /** Android's own question is on the screen, and the answer must find the same home screen. */
    @Test
    public void aWidgetBeingAddedHoldsBackTheNight() {
        nightIs(false);
        AppWidgetProviderInfo any = AppWidgetManager.getInstance(context).getInstalledProviders().get(0);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            HomeActivity first = itself(home);
            Waits.until(home, "it is never free", HomeActivity::canStartAnew);
            home.onActivity(activity -> {
                activity.widgetDesk().add(any, "MUSIC");
                assertTrue("the add is not seen", activity.widgetDesk().isBusy());
                assertFalse("the add would be lost", activity.canStartAnew());
            });
            Waits.until(home, "Android asked nothing", activity -> !activity.hasWindowFocus());
            find(node -> !context.getPackageName().contentEquals(node.getPackageName()), "Android's question");
            nightIs(true);
            home.onActivity(HomeActivity::followTheTime);
            SystemClock.sleep(1500);
            assertSame("the screen was started anew", first, itself(home));
            home.onActivity(activity -> assertTrue("the add was lost", activity.widgetDesk().isBusy()));
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            Waits.until(home, "the night never came", activity -> activity != first && isDark(activity));
            home.onActivity(activity -> assertFalse(activity.widgetDesk().isBusy()));
        }
    }

    /** Sets the times of "By time of day" so that it is now an hour into the night, or into the day. */
    private void nightIs(boolean on) {
        int now = LookStore.minuteOfDayNow();
        int past = Math.floorMod(now - 60, DayNight.MINUTES_IN_DAY);
        int later = Math.floorMod(now + 600, DayNight.MINUTES_IN_DAY);
        look.edit().putInt("theme", LookStore.BY_TIME).putInt("nightStarts", on ? past : later)
                .putInt("dayStarts", on ? later : past).commit();
    }

    private static boolean isDark(HomeActivity activity) {
        return (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static HomeActivity itself(ActivityScenario<HomeActivity> home) {
        HomeActivity[] itself = new HomeActivity[1];
        home.onActivity(activity -> itself[0] = activity);
        return itself[0];
    }

    // ---- What there is -------------------------------------------------------------------

    private String onTheBar() {
        return String.join(",", new TabStore(context, new LookStore(context)).shownIds());
    }

    private static int in(HomeActivity activity, String place) {
        return activity.widgetDesk().widgetCount(place);
    }

    private static int shownWidgets(HomeActivity activity) {
        return ((ViewGroup) activity.findViewById(R.id.drawer_widgets)).getChildCount();
    }

    private static View tabCalled(HomeActivity activity, String name) {
        ViewGroup bar = activity.findViewById(R.id.floating_bar);
        for (int i = 0; i < bar.getChildCount(); i++) {
            if ((name + " drawer").contentEquals(String.valueOf(
                    bar.getChildAt(i).getContentDescription()))) {
                return bar.getChildAt(i);
            }
        }
        return null;
    }

    private static void ready(ActivityScenario<HomeActivity> home) {
        Waits.until(home, "the home screen never got focus, or has no bar", activity ->
                activity.hasWindowFocus() && activity.findViewById(R.id.bar_grip).getWidth() > 0);
    }

    // ---- The menu and its questions ------------------------------------------------------

    private static void remove(ActivityScenario<HomeActivity> home, String name, int id) {
        chooseInMenu(home, "Edit a tab");
        click(name);
        click("Remove tab");
        click("Remove");
        Waits.until(home, name + " is still there", activity -> activity.findViewById(id) == null);
    }

    static void chooseInMenu(ActivityScenario<HomeActivity> home, String choice) {
        ready(home);
        home.onActivity(activity -> activity.findViewById(R.id.bar_grip).performClick());
        click(choice);
    }

    /** Presses what has exactly these words, as a screen reader would. */
    static void click(String words) {
        AccessibilityNodeInfo node = find(each -> says(each, words::equals), words);
        while (node != null && !node.isClickable()) {
            node = node.getParent();
        }
        assertNotNull("cannot be pressed: " + words, node);
        assertTrue("greyed out: " + words, node.isEnabled());
        assertTrue("was not pressed: " + words, node.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private static void type(String text) {
        Bundle words = new Bundle();
        words.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        assertTrue(find(AccessibilityNodeInfo::isEditable, "a field to type in")
                .performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, words));
    }

    static boolean says(AccessibilityNodeInfo node, Predicate<String> wanted) {
        return (node.getText() != null && wanted.test(node.getText().toString()))
                || (node.getContentDescription() != null
                        && wanted.test(node.getContentDescription().toString()));
    }

    static AccessibilityNodeInfo find(Predicate<AccessibilityNodeInfo> wanted, String what) {
        UiAutomation screen = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
        while (SystemClock.uptimeMillis() < end) {
            AccessibilityNodeInfo found = search(screen.getRootInActiveWindow(), wanted);
            if (found != null) {
                return found;
            }
            SystemClock.sleep(50);
        }
        throw new AssertionError("not on the screen: " + what);
    }

    private static AccessibilityNodeInfo search(AccessibilityNodeInfo from,
            Predicate<AccessibilityNodeInfo> wanted) {
        if (from == null || wanted.test(from)) {
            return from;
        }
        for (int i = 0; i < from.getChildCount(); i++) {
            AccessibilityNodeInfo found = search(from.getChild(i), wanted);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    // ---- Fingers -------------------------------------------------------------------------

    private static void carryOntoTab(ActivityScenario<HomeActivity> home, int tab, String name) {
        Waits.until(home, "the widget was not drawn on the desktop", activity -> {
            View first = Waits.firstOnDesktop(activity);
            return first != null && first.getWidth() > 0;
        });
        float[] from = new float[2];
        float[] to = new float[2];
        home.onActivity(activity -> {
            middle(Waits.firstOnDesktop(activity), from);
            middle(activity.findViewById(tab), to);
        });
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, from[0], from[1]);
        Waits.until(home, "the widget was not lifted", Waits::firstOnDesktopIsHeld);
        for (int step = 1; step <= 12; step++) {
            SystemClock.sleep(12);
            send(down, MotionEvent.ACTION_MOVE, from[0] + (to[0] - from[0]) * step / 12,
                    from[1] + (to[1] - from[1]) * step / 12);
        }
        Waits.until(home, "the tab did not say its name", activity -> {
            TextView shown = activity.findViewById(R.id.bar_name);
            return shown.getVisibility() == View.VISIBLE && name.contentEquals(shown.getText());
        });
        send(down, MotionEvent.ACTION_UP, to[0], to[1]);
    }

    /** Holds a tab until its name shows, and lets go on the spot. */
    private static void hold(ActivityScenario<HomeActivity> home, int tab) {
        float[] at = new float[2];
        home.onActivity(activity -> middle(activity.findViewById(tab), at));
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, at[0], at[1]);
        Waits.until(home, "the tab was not lifted", activity ->
                activity.findViewById(R.id.bar_name).getVisibility() == View.VISIBLE);
        send(down, MotionEvent.ACTION_UP, at[0], at[1]);
    }

    private static void middle(View view, float[] middle) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        middle[0] = at[0] + view.getWidth() / 2f;
        middle[1] = at[1] + view.getHeight() / 2f;
    }

    private static void send(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(event, true);
        event.recycle();
    }
}
