// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Instrumentation;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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

import java.util.HashMap;
import java.util.Map;

/**
 * Runs on a virtual phone: the four fixed icons above the pinned apps, and tabs or the whole bar
 * switched off. The widgets are numbers Android does not know, as in {@link OwnTabsTest}.
 */
@RunWith(AndroidJUnit4.class)
public class KeyPagesTest {
    private static final int[] PLACES = {R.id.place_summary, R.id.place_guardian, R.id.place_assistant,
            R.id.place_librarian};

    private final Instrumentation phone = InstrumentationRegistry.getInstrumentation();
    private final Context context = phone.getTargetContext();
    private final SharedPreferences widgets = context.getSharedPreferences("widgets", Context.MODE_PRIVATE);
    private final SharedPreferences saved = context.getSharedPreferences("look", Context.MODE_PRIVATE);
    private final LookStore look = new LookStore(context);
    private final TabStore tabs = new TabStore(context, look);

    @Before
    @After
    public void startAndEndWithNothingSaved() {
        saved.edit().clear().commit();
        widgets.edit().clear().commit();
        context.getSharedPreferences(LayoutSwap.SAVED, Context.MODE_PRIVATE).edit().clear().commit();
        LayoutSwap.madeHere = false;
    }

    // ---- The icons -----------------------------------------------------------------------

    @Test
    public void theFirstTwoIconsOpenTheirPageAndFromThereTheirWidgets() {
        look.setBarIsOn(false);
        Class<?>[] pages = {SummaryActivity.class, GuardianActivity.class};
        Drawer[] drawers = {Drawer.SUMMARY, Drawer.GUARDIAN};
        for (int i = 0; i < pages.length; i++) {
            widgets.edit().putString("history." + drawers[i], "at=0\nStart\t901," + drawers[i] + ",160").commit();
            Instrumentation.ActivityMonitor opened = phone.addMonitor(pages[i].getName(), null, false);
            try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
                openPanel(home);
                int place = PLACES[i];
                home.onActivity(activity -> assertTrue(activity.findViewById(place).performClick()));
                Activity page = phone.waitForMonitorWithTimeout(opened, Waits.LONG_MS);
                assertNotNull(drawers[i] + " has no page", page);
                pressWidgets(page);
                String name = context.getString(drawers[i].label);
                Waits.until(home, "its drawer did not open", activity -> activity.hasWindowFocus()
                        && isOpen(activity) && name.contentEquals(title(activity)));
                home.onActivity(activity -> assertEquals(1, widgetsIn(activity)));
            } finally {
                phone.removeMonitor(opened);
            }
        }
    }

    /** On the Summary's page that is behind the three dots, and on the Guardian's it is a row. */
    private void pressWidgets(Activity page) {
        long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
        while (!page.hasWindowFocus() && SystemClock.uptimeMillis() < end) { // No finger can be sooner.
            SystemClock.sleep(50);
        }
        if (page instanceof SummaryActivity) {
            phone.runOnMainSync(() -> assertTrue(page.findViewById(R.id.summary_dots).performClick()));
            phone.waitForIdleSync(); // Android cannot shut a menu that it has not drawn yet.
        }
        phone.runOnMainSync(() -> {
            if (page instanceof SummaryActivity) {
                assertTrue(((SummaryActivity) page).menu.line(R.id.summary_menu_widgets).performClick());
            } else {
                press(saying(page.findViewById(R.id.guardian_content), "Your widgets"));
            }
        });
    }

    @Test
    public void theLastTwoIconsOpenTheirDrawerAlsoWithoutABar() {
        look.setBarIsOn(false);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            for (int place : new int[] {R.id.place_assistant, R.id.place_librarian}) {
                openPanel(home);
                home.onActivity(activity -> {
                    assertTrue(activity.findViewById(place).performClick());
                    assertTrue("no drawer", isOpen(activity));
                    assertEquals(place == R.id.place_assistant ? "Assistant" : "Librarian", title(activity));
                    assertFalse("the panel is in the way", activity.findViewById(R.id.panel).isShown());
                    activity.onBackPressed();
                    assertFalse(isOpen(activity));
                    assertEquals("the bar came back", View.GONE, activity.findViewById(R.id.floating_bar).getVisibility());
                });
            }
        }
    }

    /** The alarm is made up here, because only a clock app may set one. */
    @Test
    public void aTapOnTheAlarmOpensItsAppAndASwipeIsForThePanel() {
        AlarmManager.AlarmClockInfo alarm = new AlarmManager.AlarmClockInfo(System.currentTimeMillis() + 60_000,
                PendingIntent.getActivity(context, 7, new Intent(context, HelpActivity.class), PendingIntent.FLAG_IMMUTABLE));
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openPanel(home);
            home.onActivity(activity -> {
                activity.infoStrip().showAlarm(null);
                assertFalse("there is nothing to open", activity.findViewById(R.id.info_alarm).isClickable());
                activity.infoStrip().showAlarm(new AlarmManager.AlarmClockInfo(1, null));
                assertFalse("its app gave no link", activity.findViewById(R.id.info_alarm).isClickable());
                activity.infoStrip().showAlarm(alarm);
            });
            for (int farDp : new int[] {200, -200}) {
                home.onActivity(activity -> {
                    activity.infoStrip().showAlarm(alarm);
                    swipe(activity.findViewById(R.id.info_alarm), farDp);
                });
                Waits.until(home, "the swipe was lost", activity -> farDp > 0
                        ? !activity.findViewById(R.id.panel).isShown()
                        : activity.findViewById(R.id.panel_name).isShown());
                SystemClock.sleep(300);
                home.onActivity(activity -> {
                    if (farDp < 0) {
                        activity.findViewById(R.id.app_button).performClick();
                    }
                });
                openPanel(home);
            }
            HelpTest.leadsTo(HelpActivity.class, home, activity -> {
                activity.infoStrip().showAlarm(alarm);
                return activity.findViewById(R.id.info_alarm);
            });
        }
    }

    /** Down shuts the panel, up opens all apps. Short and long, and no page or drawer opens. */
    @Test
    public void aSwipeThatStartsOnAnIconIsForThePanel() {
        Instrumentation.ActivityMonitor[] pages = {phone.addMonitor(SummaryActivity.class.getName(), null, false),
                phone.addMonitor(GuardianActivity.class.getName(), null, false)};
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            for (int place : PLACES) {
                for (int farDp : new int[] {200, 51, -200, -51}) {
                    openPanel(home);
                    home.onActivity(activity -> swipe(activity.findViewById(place), farDp));
                    Waits.until(home, "the swipe was lost", activity -> farDp > 0
                            ? !activity.findViewById(R.id.panel).isShown()
                            : activity.findViewById(R.id.panel_name).isShown());
                    SystemClock.sleep(300);
                    home.onActivity(activity -> {
                        assertFalse("a drawer opened", isOpen(activity));
                        if (farDp < 0) {
                            activity.findViewById(R.id.app_button).performClick();
                        }
                    });
                }
            }
            for (Instrumentation.ActivityMonitor each : pages) {
                assertEquals("a page opened", 0, each.getHits());
            }
        } finally {
            for (Instrumentation.ActivityMonitor each : pages) {
                phone.removeMonitor(each);
            }
        }
    }

    // ---- The update ----------------------------------------------------------------------

    /** What 0.3.134 has saved for an owner with five tabs of their own, moved, and one that was removed. */
    @Test
    public void afterTheUpdateNothingIsLostAndTheLastOwnTabIsOff() {
        saved.edit().putString("tabs.own", "MUSIC,CALENDAR,BUDGET,NOTEPAD,T1").putString("tabs.removed", "HEALTH")
                .putString("tab.name.T1", "Fishing").putString("tab.icon.T1", "FISH").putInt("tabs.next", 2)
                .putString("bar.order", "T1,ASSISTANT,MUSIC,LIBRARIAN,NOTEPAD,GUARDIAN,CALENDAR,BUDGET,HEALTH").commit();
        SharedPreferences.Editor edit = widgets.edit();
        int id = 900;
        for (String place : new String[] {"MUSIC", "CALENDAR", "BUDGET", "NOTEPAD", "T1", "HEALTH", "ASSISTANT",
                "LIBRARIAN", "GUARDIAN"}) {
            edit.putString("history." + place, "at=0\nStart\t" + id++ + "," + place + ",160");
        }
        edit.commit();
        Map<String, ?> before = new HashMap<>(widgets.getAll());
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            assertEquals("SUMMARY,T1,ASSISTANT,MUSIC,LIBRARIAN,NOTEPAD,GUARDIAN,CALENDAR",
                    String.join(",", tabs.shownIds()));
            assertEquals("BUDGET", saved.getString("tabs.off", ""));
            assertEquals("the removed tab can still come back", "HEALTH", tabs.book().removed().id);
            // The owner moves a tab. The one that is off stays off, and in its place.
            look.setBarOrder(BarOrder.format(BarOrder.merged(tabs.allIds(), java.util.Arrays.asList("CALENDAR",
                    "SUMMARY", "T1", "ASSISTANT", "MUSIC", "LIBRARIAN", "NOTEPAD", "GUARDIAN")), look.barOrder()));
            home.recreate();
            ready(home);
            assertEquals("BUDGET", String.join(",", tabs.offIds()));
        }
        Map<String, Object> after = new HashMap<>(widgets.getAll());
        after.keySet().removeIf(key -> !WidgetStore.isHistory(key)); // Not the note of an id on its way.
        assertEquals("a widget was touched", before, after);
    }

    // ---- Off and on ----------------------------------------------------------------------

    @Test
    public void aTabThatWasOffForARestartHasItsWidgetsAndItsPlace() {
        widgets.edit().putString("history.MUSIC", "at=0\nStart\t901,MUSIC,160").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
        }
        String order = String.join(",", tabs.shownIds());
        try (ActivityScenario<SettingsActivity> page = ActivityScenario.launch(SettingsActivity.class)) {
            page.onActivity(activity -> press(saying(activity.findViewById(R.id.settings_content), "Music")));
        }
        assertFalse(tabs.shownIds().contains("MUSIC"));
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> {
                assertNull(activity.findViewById(R.id.tab_music));
                assertEquals("its widget is still held", 1, activity.widgetDesk().widgetCount("MUSIC"));
            });
        }
        try (ActivityScenario<SettingsActivity> page = ActivityScenario.launch(SettingsActivity.class)) {
            page.onActivity(activity -> press(saying(activity.findViewById(R.id.settings_content), "Music")));
        }
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            assertEquals(order, String.join(",", tabs.shownIds()));
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_music).performClick();
                assertEquals(1, widgetsIn(activity));
            });
        }
    }

    @Test
    public void theWholeBarOffStaysOffAndComesBackAsItWas() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            String order = String.join(",", tabs.shownIds());
            look.setBarIsOn(false);
            home.recreate();
            Waits.until(home, "no focus", HomeActivity::hasWindowFocus);
            openPanel(home);
            home.onActivity(activity -> {
                activity.findViewById(R.id.panel_close).performClick();
                assertEquals("shutting the panel brought it back", View.GONE,
                        activity.findViewById(R.id.floating_bar).getVisibility());
            });
            look.setBarIsOn(true);
            home.recreate();
            ready(home);
            home.onActivity(activity -> assertTrue(activity.findViewById(R.id.tab_guardian).isShown()));
            assertEquals(order, String.join(",", tabs.shownIds()));
        }
    }

    @Test
    public void withThreeLeftAndWithEightTheSwitchesSayWhy() {
        saved.edit().putString("tabs.off", "SUMMARY,ASSISTANT,LIBRARIAN,BUDGET,NOTEPAD").commit();
        assertEquals(4, tabs.shownIds().size());
        try (ActivityScenario<SettingsActivity> page = ActivityScenario.launch(SettingsActivity.class)) {
            page.onActivity(activity -> {
                View list = activity.findViewById(R.id.settings_content);
                press(saying(list, "Music"));
                assertEquals("GUARDIAN,CALENDAR,HEALTH", String.join(",", tabs.shownIds()));
                View row = rowOf(saying(list, "Calendar"));
                assertFalse("a fourth can be switched off", row.isEnabled() || row.hasOnClickListeners());
                assertNotNull(saying(list, "At least 3 tabs stay on. For fewer, switch the whole bar off."));
                assertTrue("one can be switched on", rowOf(saying(list, "Music")).isEnabled());
            });
        }
        saved.edit().clear().commit(); // The first day: eight on the bar, and Notepad off.
        try (ActivityScenario<SettingsActivity> page = ActivityScenario.launch(SettingsActivity.class)) {
            page.onActivity(activity -> {
                View row = rowOf(saying(activity.findViewById(R.id.settings_content), "Notepad"));
                assertFalse("a ninth can be switched on", row.isEnabled() || row.hasOnClickListeners());
                assertTrue(LayoutSaveTest.wordsIn(row).contains("The bar is full with 8 tabs."));
            });
        }
    }

    /** Taking the owner's tab away when only three are on: one of the others comes back. */
    @Test
    public void removingOneOfTheLastThreeBringsAnotherBackOn() {
        saved.edit().putString("tabs.own", "MUSIC,CALENDAR")
                .putString("tabs.off", "SUMMARY,ASSISTANT,LIBRARIAN").commit();
        TabBook book = tabs.book();
        assertNull(book.remove("MUSIC"));
        tabs.save(book, null);
        assertEquals("SUMMARY,GUARDIAN,CALENDAR", String.join(",", tabs.shownIds()));
        assertEquals("ASSISTANT,LIBRARIAN", saved.getString("tabs.off", ""));
    }

    /** The trap: a tab that is off is not a tab that is gone. */
    @Test
    public void undoOnTheDesktopTakesAWidgetOutOfATabThatIsOff() {
        widgets.edit().putString("history.desktop", "at=0\nStart\t960,desktop,120,1,1,2,2,").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> {
                BarTab music = tabs.shown().stream().filter(each -> each.id.equals("MUSIC")).findFirst().get();
                activity.widgetDesk().moveToDrawer(activity.widgetDesk().desktopLayout().find(960), music, 160);
                assertEquals(1, activity.widgetDesk().widgetCount("MUSIC"));
            });
            tabs.switchTo("MUSIC", false);
            home.recreate();
            ready(home);
            home.onActivity(activity -> {
                WidgetDesk desk = activity.widgetDesk();
                desk.undo("desktop");
                assertEquals(1, desk.widgetCount("desktop"));
                assertEquals("it is in two places", 0, desk.widgetCount("MUSIC"));
                desk.redo("desktop");
                assertEquals("it is not in the tab it was moved to", 1, desk.widgetCount("MUSIC"));
                assertEquals(0, desk.widgetCount("desktop"));
            });
        }
    }

    /** By a real finger, past a tab that is off. That one stays the fourth, whatever moves round it. */
    @Test
    public void slidingATabPastOneThatIsOffLeavesThatOneWhereItWas() {
        saved.edit().putString("tabs.off", "GUARDIAN").putString("tabs.own", "MUSIC,CALENDAR").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            slide(home, R.id.tab_calendar, R.id.tab_assistant);
            Waits.until(home, "the order was not kept: " + look.barOrder(), activity ->
                    "SUMMARY,CALENDAR,ASSISTANT,GUARDIAN,LIBRARIAN,MUSIC".equals(look.barOrder()));
        }
        tabs.switchTo("GUARDIAN", true);
        assertEquals("SUMMARY,CALENDAR,ASSISTANT,GUARDIAN,LIBRARIAN,MUSIC", String.join(",", tabs.shownIds()));
    }

    /** Through the menu and its questions, as the owner does it. */
    @Test
    public void aTabThatIsOffCanBeRemovedAndComesBackOnTheBar() {
        saved.edit().putString("tabs.own", "MUSIC,CALENDAR").putString("tabs.off", "CALENDAR").commit();
        widgets.edit().putString("history.CALENDAR", "at=0\nStart\t901,CALENDAR,160").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            OwnTabsTest.chooseInMenu(home, "Edit a tab");
            OwnTabsTest.click("Calendar (off)");
            OwnTabsTest.click("Remove tab");
            OwnTabsTest.click("Remove");
            Waits.until(home, "it was not removed", activity -> tabs.book().removed() != null);
            assertEquals("", saved.getString("tabs.off", ""));
            assertTrue("its widgets stay saved", widgets.contains("history.CALENDAR"));
            OwnTabsTest.chooseInMenu(home, "Bring back Calendar");
            Waits.until(home, "it is not on the bar", activity -> activity.findViewById(R.id.tab_calendar) != null);
            home.onActivity(activity -> assertEquals(1, activity.widgetDesk().widgetCount("CALENDAR")));
        }
    }

    @Test
    public void removingOneOfTheLastThreeInTheMenuPutsAnotherOnTheBar() {
        saved.edit().putString("tabs.own", "MUSIC,CALENDAR").putString("tabs.off", "SUMMARY,ASSISTANT,LIBRARIAN").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> assertNull(activity.findViewById(R.id.tab_summary)));
            OwnTabsTest.chooseInMenu(home, "Edit a tab");
            OwnTabsTest.click("Music");
            OwnTabsTest.click("Remove tab");
            OwnTabsTest.click("Remove");
            Waits.until(home, "the bar has only two", activity -> activity.findViewById(R.id.tab_music) == null
                    && activity.findViewById(R.id.tab_summary) != null);
        }
    }

    /** To remove one makes the tab that waits go for good, so the menu must never advise that. */
    @Test
    public void onAFullBarTheMenuSaysToSwitchOneOffToBringATabBack() {
        saved.edit().putString("tabs.own", "MUSIC,CALENDAR,BUDGET,NOTEPAD").putString("tabs.removed", "HEALTH").commit();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            ready(home);
            home.onActivity(activity -> activity.findViewById(R.id.bar_grip).performClick());
            OwnTabsTest.find(each -> OwnTabsTest.says(each, "Bring back Health (full: switch one off first)"::equals),
                    "the line to bring it back");
        }
    }

    @Test
    public void onlyTheFirstStartSaysWhichTabWentOff() {
        assertEquals("NOTEPAD", tabs.settleOff().get(0).id);
        assertTrue("told twice", tabs.settleOff().isEmpty());
        tabs.switchTo("MUSIC", false);
        assertTrue("the owner did that", tabs.settleOff().isEmpty());
    }

    /** What an owner reads before loading a file of an older build, with five tabs of their own. */
    @Test
    public void aFileOfBeforeSaysThatATabWillBeOff() throws Exception {
        LayoutFile file = new LayoutFile();
        for (String each : new String[] {"MUSIC", "CALENDAR", "HEALTH", "BUDGET", "NOTEPAD"}) {
            file.tabs.add(new TabBook.Own(each, "", ""));
        }
        java.io.File where = new java.io.File(context.getCacheDir(), "tabs test.txt");
        try {
            java.nio.file.Files.write(where.toPath(), file.format());
            String words = new LayoutLoader(context).read(android.net.Uri.fromFile(where)).words;
            assertTrue(words, words.contains(context.getString(R.string.layout_file_tabs_off, 1)));
        } finally {
            where.delete();
        }
    }

    // ---- The layout file -----------------------------------------------------------------

    @Test
    public void aLayoutFileKeepsATabThatIsOffAndUndoOfALoadToo() throws Exception {
        String tile = "0\tcom.nobody.made/com.nobody.made.Clock\tTheir clock";
        widgets.edit().putString("history.NOTEPAD", "at=0\nStart\t-1,NOTEPAD,160").putString("tile.-1", tile).commit();
        look.setBarIsOn(false);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.until(home, "no focus", HomeActivity::hasWindowFocus);
        }
        byte[] bytes = new LayoutSaver(context).gather("today").file.format();
        LayoutFile file = LayoutFile.parse(bytes);
        assertEquals("[NOTEPAD]", String.valueOf(file.off));
        assertEquals(5, file.tabs.size());
        assertEquals("NOTEPAD", file.widgets.get(0).place);

        // Another layout, as of an older build: one tab, and it does not say what is off.
        startAndEndWithNothingSaved();
        saved.edit().putString("tabs.own", "T5").putString("tab.name.T5", "Other").commit();
        assertTrue(new LayoutLoader(context).load(file, 1));
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.until(home, "it did not settle", activity -> new LayoutSwap(context).canUndo());
            assertEquals("NOTEPAD", String.join(",", tabs.offIds()));
            assertFalse(look.barIsOn());
            home.onActivity(activity -> assertEquals(1, activity.widgetDesk().widgetCount("NOTEPAD")));

            home.moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
            assertTrue(new LayoutSwap(context).undo());
            home.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            Waits.until(home, "the undo did not end", activity -> !new LayoutSwap(context).isUnderWay());
            assertEquals("SUMMARY,ASSISTANT,LIBRARIAN,GUARDIAN,T5", String.join(",", tabs.shownIds()));
            assertEquals("decided again, as after an update", "", saved.getString("tabs.off", "not saved"));
            assertTrue(look.barIsOn());
        }
    }

    /** Where another app's new widget may go: only where the owner can find it. */
    @Test
    public void aNewWidgetIsOnlyOfferedAPlaceThatCanBeOpened() {
        assertEquals("[SUMMARY, ASSISTANT, LIBRARIAN, GUARDIAN, MUSIC, CALENDAR, HEALTH, BUDGET]", withinReach());
        tabs.switchTo("GUARDIAN", false);
        tabs.switchTo("MUSIC", false);
        assertEquals("[SUMMARY, ASSISTANT, LIBRARIAN, GUARDIAN, CALENDAR, HEALTH, BUDGET]", withinReach());
        look.setBarIsOn(false);
        assertEquals("[SUMMARY, ASSISTANT, LIBRARIAN, GUARDIAN]", withinReach());
    }

    private String withinReach() {
        java.util.List<String> ids = new java.util.ArrayList<>();
        tabs.withinReach().forEach(each -> ids.add(each.id));
        return ids.toString();
    }

    // ---- Helpers -------------------------------------------------------------------------

    private static void ready(ActivityScenario<HomeActivity> home) {
        Waits.until(home, "the home screen never got focus, or has no bar", activity ->
                activity.hasWindowFocus() && activity.findViewById(R.id.bar_grip).getWidth() > 0);
    }

    private static void openPanel(ActivityScenario<HomeActivity> home) {
        Waits.until(home, "no focus", HomeActivity::hasWindowFocus);
        String[] before = new String[1];
        home.onActivity(activity -> {
            before[0] = state(activity);
            activity.findViewById(R.id.app_button).performClick();
            before[0] += "; just after the tap: " + state(activity);
        });
        if (!Waits.within(home, Waits.LONG_MS, activity -> activity.findViewById(R.id.info_services).isShown()
                && activity.findViewById(R.id.info_services).getHeight() > 0)) {
            home.onActivity(activity -> {
                throw new AssertionError("the icons did not show. Before: " + before[0] + "; now: " + state(activity));
            });
        }
    }

    /** What home is doing, for when a test on the virtual phone fails only sometimes. */
    private static String state(HomeActivity activity) {
        View services = activity.findViewById(R.id.info_services);
        return "home " + System.identityHashCode(activity) + (activity.isFinishing() ? " finishing" : "")
                + (activity.hasWindowFocus() ? " has focus" : " no focus") + ", window "
                + activity.getWindow().getDecorView().getWindowVisibility() + ", root "
                + activity.findViewById(R.id.root).getVisibility() + ", panel "
                + activity.findViewById(R.id.panel).getVisibility() + ", icons " + services.getVisibility() + " high "
                + services.getHeight() + (services.isLayoutRequested() ? " waiting for a layout" : "") + ", drawer "
                + activity.findViewById(R.id.drawer).getVisibility();
    }

    private static boolean isOpen(HomeActivity activity) {
        return activity.findViewById(R.id.drawer).getVisibility() == View.VISIBLE;
    }

    private static String title(HomeActivity activity) {
        return ((TextView) activity.findViewById(R.id.drawer_title)).getText().toString();
    }

    private static int widgetsIn(HomeActivity activity) {
        return ((ViewGroup) activity.findViewById(R.id.drawer_widgets)).getChildCount();
    }

    /** Holds one tab until its name shows, and carries it to the place of another, on the screen itself. */
    private void slide(ActivityScenario<HomeActivity> home, int tab, int to) {
        float[][] at = new float[2][2];
        home.onActivity(activity -> {
            for (int i = 0; i < 2; i++) {
                View view = activity.findViewById(i == 0 ? tab : to);
                int[] corner = new int[2];
                view.getLocationOnScreen(corner);
                at[i][0] = corner[0] + view.getWidth() / 2f;
                at[i][1] = corner[1] + view.getHeight() / 2f;
            }
        });
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, at[0][0], at[0][1]);
        Waits.until(home, "the tab was not lifted", activity ->
                activity.findViewById(R.id.bar_name).getVisibility() == View.VISIBLE);
        for (int step = 1; step <= 10; step++) {
            SystemClock.sleep(12);
            send(down, MotionEvent.ACTION_MOVE, at[0][0], at[0][1] + (at[1][1] - at[0][1]) * step / 10);
        }
        send(down, MotionEvent.ACTION_UP, at[1][0], at[1][1]);
    }

    private void send(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        phone.getUiAutomation().injectInputEvent(event, true);
        event.recycle();
    }

    /** A quick finger from inside the view, down by this much, or up if it is less than zero. */
    private static void swipe(View view, int farDp) {
        float dp = view.getResources().getDisplayMetrics().density;
        float from = farDp > 0 ? dp : view.getHeight() - dp;
        long start = SystemClock.uptimeMillis();
        for (int step = 0; step <= 10; step++) {
            MotionEvent event = MotionEvent.obtain(start, start + step * 10, step == 0 ? MotionEvent.ACTION_DOWN
                    : step == 10 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE, view.getWidth() / 2f,
                    from + farDp * dp * step / 10, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            view.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    private static View saying(View view, String words) {
        if (view instanceof TextView && words.contentEquals(((TextView) view).getText())) {
            return view;
        }
        for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup) view).getChildCount(); i++) {
            View found = saying(((ViewGroup) view).getChildAt(i), words);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The row of a settings page that these words are in: the words, their column, the row. */
    private static View rowOf(View words) {
        assertNotNull("not on the page", words);
        return (View) words.getParent().getParent();
    }

    private static void press(View words) {
        assertTrue("cannot be pressed", rowOf(words).performClick());
    }
}
