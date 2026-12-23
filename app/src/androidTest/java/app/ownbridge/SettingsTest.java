// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.widget.GridView;
import android.widget.LinearLayout;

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
