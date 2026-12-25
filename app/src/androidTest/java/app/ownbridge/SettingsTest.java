// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs on a virtual phone: the settings page, and what its rows do to the home screen. */
@RunWith(AndroidJUnit4.class)
public class SettingsTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    @After
    public void startAndEndWithTheStandardLook() {
        context.getSharedPreferences("look", Context.MODE_PRIVATE).edit().clear().commit();
        PinStore store = new PinStore(context);
        store.savePinned(KeyList.parse("", PinStore.PINNED_LIMIT));
        store.saveUsage(Usage.parse(""));
        store.saveHidden(KeyList.parse("", Integer.MAX_VALUE));
    }

    @Test
    public void thePageOpensWithAllItsSections() {
        try (ActivityScenario<SettingsActivity> page = ActivityScenario.launch(SettingsActivity.class)) {
            page.onActivity(activity -> {
                LinearLayout rows = activity.findViewById(R.id.settings_content);
                // A title, the headings and the rows between them.
                assertTrue("only " + rows.getChildCount() + " rows", rows.getChildCount() > 20);
            });
        }
    }

    @Test
    public void rowsAndColumnsSetHowManyAppsFit() {
        LookStore look = new LookStore(context);
        assertEquals("one row of six to begin with", 6, look.pinnedCapacity());
        assertEquals("and one of most used", 6, look.mostUsedCapacity());
        look.setColumns(4);
        look.setPinnedRows(3);
        look.setMostUsedRows(2);
        assertEquals(12, look.pinnedCapacity());
        assertEquals(8, look.mostUsedCapacity());
    }

    @Test
    public void theMostThatCanBeShownIsTheMostThatCanBeStored() {
        assertEquals(PinStore.PINNED_LIMIT,
                GridPlan.capacity(GridPlan.MAX_ROWS, GridPlan.MAX_COLUMNS));
    }

    @Test
    public void anIconChoiceOfTheEarlierBuildsIsReadAsAPercentage() {
        context.getSharedPreferences("look", Context.MODE_PRIVATE).edit()
                .putInt("iconSize", 2).commit();
        LookStore look = new LookStore(context);
        assertEquals(120, look.iconPercent());
        look.setIconPercent(150);
        assertEquals("the new choice wins", 150, look.iconPercent());
    }

    @Test
    public void theDrawerFollowsTheDesktopUntilToldOtherwise() {
        LookStore look = new LookStore(context);
        look.setIconPercent(150);
        look.setColumns(5);
        assertEquals(150, look.drawerIconPercent());
        assertEquals(5, look.drawerColumns());
        look.setDrawerMatchesDesktopIcons(false);
        look.setDrawerIconPercent(70);
        look.setDrawerMatchesDesktopColumns(false);
        look.setDrawerColumns(8);
        assertEquals(70, look.drawerIconPercent());
        assertEquals(8, look.drawerColumns());
        assertEquals("the desktop is untouched", 150, look.iconPercent());
    }

    @Test
    public void everyMenuEntryIsOnToBeginWithAndCanBeSwitchedOff() {
        LookStore look = new LookStore(context);
        assertTrue(look.menuEntry(LookStore.MENU_UNINSTALL));
        look.setMenuEntry(LookStore.MENU_UNINSTALL, false);
        assertFalse(look.menuEntry(LookStore.MENU_UNINSTALL));
        assertTrue(look.menuEntry(LookStore.MENU_STORE));
    }

    /** More pinned rows show more of the pinned apps, and fewer rows hide them without losing them. */
    @Test
    public void morePinnedRowsShowMorePinsAndFewerOnlyHideThem() {
        List<AppEntry> apps = new AppList(context).load();
        Assume.assumeTrue("The virtual phone has too few apps", apps.size() >= 8);
        StringBuilder keys = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            keys.append(apps.get(i).key).append('\n');
        }
        PinStore store = new PinStore(context);
        store.savePinned(KeyList.parse(keys.toString(), PinStore.PINNED_LIMIT));
        LookStore look = new LookStore(context);
        look.setColumns(6);
        look.setPinnedRows(2);

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            // Eight pins in two rows of six: twelve places, eight of them filled.
            assertEquals(12, waitForPlaces(home, 12));
        }
        look.setPinnedRows(1);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            // The app list is read in the background.
            Waits.within(home, Waits.LONG_MS, activity -> ((GridView) activity.findViewById(R.id.grid))
                    .getAdapter().getCount() == 6);
            AtomicInteger places = new AtomicInteger();
            home.onActivity(activity -> places.set(
                    ((GridView) activity.findViewById(R.id.grid)).getAdapter().getCount()));
            assertEquals("one row of six", 6, places.get());
        }
        assertEquals("the two hidden pins are still kept", 8, store.pinned().keys().size());
    }

    /** The owner's pins are worth more than the setting: none may go. */
    @Test
    public void noRowsHideThePinsAndTheirHeadingAndLoseNothing() {
        List<AppEntry> apps = new AppList(context).load();
        Assume.assumeTrue("The virtual phone has too few apps", apps.size() >= 3);
        PinStore store = new PinStore(context);
        store.savePinned(KeyList.parse(
                apps.get(0).key + "\n" + apps.get(1).key + "\ncom.gone/.App#0", PinStore.PINNED_LIMIT));
        List<String> before = store.pinned().keys();
        Usage usage = store.usage();
        usage.opened(apps.get(2).key, System.currentTimeMillis()); // Or most used would be empty anyway.
        store.saveUsage(usage);
        LookStore look = new LookStore(context);
        look.setPinnedRows(0);
        look.setMostUsedRows(0);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            Waits.until(home, "the services did not show", activity ->
                    activity.findViewById(R.id.info_services).getHeight() > 0);
            home.onActivity(activity -> {
                for (int id : new int[] {R.id.grid, R.id.panel_title, R.id.no_pins}) {
                    assertEquals(View.GONE, activity.findViewById(id).getVisibility());
                }
                assertTrue(activity.findViewById(R.id.search).isShown());
                assertTrue(activity.findViewById(R.id.info_time).isShown());
                activity.findViewById(R.id.app_button).performClick();
            });
            Waits.until(home, "all apps did not show", activity -> {
                GridView all = activity.findViewById(R.id.grid);
                return all.isShown() && all.getChildCount() > 2;
            });
            home.onActivity(activity -> { // The apps are read by now, so most used could show.
                activity.findViewById(R.id.app_button).performClick();
                activity.findViewById(R.id.app_button).performClick();
                assertEquals(View.GONE, activity.findViewById(R.id.most_used_title).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.grid).getVisibility());
            });
        }
        assertEquals(before, store.pinned().keys());
        look.setPinnedRows(1);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            Waits.until(home, "the pins did not come back in their order", activity -> {
                GridView pinned = activity.findViewById(R.id.grid);
                AppEntry first = pinned.getCount() == 0 ? null : (AppEntry) pinned.getItemAtPosition(0);
                AppEntry second = pinned.getCount() < 2 ? null : (AppEntry) pinned.getItemAtPosition(1);
                return pinned.isShown() && first != null && first.key.equals(before.get(0))
                        && second != null && second.key.equals(before.get(1));
            });
        }
        assertEquals(before, store.pinned().keys());
    }

    /** Hide takes a pin away where the owner can see it. With no rows that would be a silent loss. */
    @Test
    public void withNoRowsTheMenuHasNoPinAndHidingAnAppKeepsItsPin() {
        List<AppEntry> apps = new AppList(context).load();
        AppEntry app = apps.get(0);
        PinStore store = new PinStore(context);
        LookStore look = new LookStore(context);
        for (int rows : new int[] {0, 1}) {
            store.savePinned(KeyList.parse(app.key, PinStore.PINNED_LIMIT));
            look.setPinnedRows(rows);
            try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
                Waits.until(home, "home is not drawn", activity ->
                        activity.findViewById(R.id.app_button).getHeight() > 0);
                home.onActivity(activity -> {
                    PopupWindow menu = activity.appMenu().show(activity.findViewById(R.id.app_button), app);
                    View lines = menu.getContentView();
                    assertEquals("the line to unpin", rows > 0,
                            saying(lines, activity.getString(R.string.unpin)) != null);
                    press(saying(lines, activity.getString(R.string.hide)));
                    menu.dismiss();
                });
            }
            assertTrue("it is hidden", store.hidden().contains(app.key));
            assertEquals("its pin with " + rows + " rows", rows == 0, store.pinned().contains(app.key));
            store.saveHidden(KeyList.parse("", Integer.MAX_VALUE));
        }
    }

    /** Both lists are in one view, so the place where one was left must not be where the other starts. */
    @Test
    public void withNoRowsTheFullListStillOpensAtItsTop() {
        LookStore look = new LookStore(context);
        look.setPinnedRows(0);
        look.setDrawerMatchesDesktopColumns(false);
        look.setDrawerColumns(3);
        look.setDrawerMatchesDesktopIcons(false);
        look.setDrawerIconPercent(IconSize.MAX_PERCENT);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openAll(home);
            home.onActivity(activity -> {
                GridView all = activity.findViewById(R.id.grid);
                all.setSelection(all.getCount() - 1);
            });
            Waits.until(home, "the list is too short to scroll", activity ->
                    ((GridView) activity.findViewById(R.id.grid)).getFirstVisiblePosition() > 0);
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            openAll(home);
            home.onActivity(activity -> assertEquals(0,
                    ((GridView) activity.findViewById(R.id.grid)).getFirstVisiblePosition()));
        }
    }

    private static void openAll(ActivityScenario<HomeActivity> home) {
        // One step at a time, as a person does, so that each step is drawn.
        home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
        Waits.until(home, "the panel did not open", activity ->
                activity.findViewById(R.id.info_services).getHeight() > 0);
        SystemClock.sleep(300);
        home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
        Waits.until(home, "all apps did not show", activity -> {
            GridView all = activity.findViewById(R.id.grid);
            return all.isShown() && all.getChildCount() > 2 && all.getChildAt(0).getHeight() > 0
                    && !all.isLayoutRequested();
        });
    }

    /** The text view with these words, or null. */
    private static View saying(View view, String words) {
        if (view instanceof TextView && words.contentEquals(((TextView) view).getText())) {
            return view;
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                View found = saying(((ViewGroup) view).getChildAt(i), words);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Presses this view, or the row that it is in. */
    private static void press(View view) {
        View pressed = view;
        while (!pressed.performClick()) {
            pressed = (View) pressed.getParent();
        }
    }

    private static int waitForPlaces(ActivityScenario<HomeActivity> home, int wanted) {
        AtomicInteger places = new AtomicInteger();
        for (int tries = 0; tries < 50 && places.get() != wanted; tries++) {
            SystemClock.sleep(200);
            home.onActivity(activity -> places.set(
                    ((GridView) activity.findViewById(R.id.grid)).getAdapter().getCount()));
        }
        return places.get();
    }
}
