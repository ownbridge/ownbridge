// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

/**
 * The three drawers were first saved under dog names (PLUM, ROSE, LUNA) and are now called by
 * their jobs. What an older build saved holds the owner's widgets, so it must still be found, read
 * under the new names, and moved over when saved again. This runs the real stores on the real
 * SharedPreferences, in a sandbox of their own so no other test or the app itself is touched.
 */
@RunWith(AndroidJUnit4.class)
public class DrawerMigrationTest {
    private static final String PREFIX = "migration-test-";

    /** A context whose saved settings live in files of their own. */
    private static final class Sandbox extends ContextWrapper {
        Sandbox(Context base) {
            super(base);
        }

        @Override
        public SharedPreferences getSharedPreferences(String name, int mode) {
            return super.getSharedPreferences(PREFIX + name, mode);
        }
    }

    private Context sandbox;

    @Before
    public void startClean() {
        sandbox = new Sandbox(InstrumentationRegistry.getInstrumentation().getTargetContext());
        wipe();
    }

    @After
    public void endClean() {
        wipe();
    }

    private void wipe() {
        sandbox.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().clear().commit();
        sandbox.getSharedPreferences("look", Context.MODE_PRIVATE).edit().clear().commit();
    }

    /** What an older build wrote for a history holding widget 7 in one place. */
    private static String oldHistoryText(String newPlace, String oldPlace) {
        WidgetLayout layout = WidgetLayout.empty().with(new WidgetLayout.Placement(7, newPlace, 160));
        return LayoutHistory.startingWith(layout).format().replace(newPlace, oldPlace);
    }

    @Test
    public void aHistorySavedUnderADogNameIsFoundAndMovedWhenSavedAgain() {
        SharedPreferences prefs = sandbox.getSharedPreferences("widgets", Context.MODE_PRIVATE);
        String old = oldHistoryText("ASSISTANT", "PLUM");
        assertTrue("the test text really is the old form", old.contains("PLUM"));
        prefs.edit().putString("history.PLUM", old).commit();

        WidgetStore store = new WidgetStore(sandbox);
        assertTrue(store.hasHistory("ASSISTANT"));
        LayoutHistory found = store.history("ASSISTANT");
        assertEquals(1, found.current().in("ASSISTANT").size());
        assertEquals(7, found.current().in("ASSISTANT").get(0).id);

        save(store, "ASSISTANT", found);
        assertFalse("the old key is let go", prefs.contains("history.PLUM"));
        assertTrue(prefs.contains("history.ASSISTANT"));
        assertFalse("and no dog name is saved any more", prefs.getString("history.ASSISTANT", "").contains("PLUM"));
        assertEquals(7, new WidgetStore(sandbox).history("ASSISTANT").current().in("ASSISTANT").get(0).id);
    }

    @Test
    public void aNewerHistoryWinsOverAnOldOneLeftBehind() {
        SharedPreferences prefs = sandbox.getSharedPreferences("widgets", Context.MODE_PRIVATE);
        WidgetLayout newer = WidgetLayout.empty().with(new WidgetLayout.Placement(9, "LIBRARIAN", 100));
        prefs.edit()
                .putString("history.ROSE", oldHistoryText("LIBRARIAN", "ROSE"))
                .putString("history.LIBRARIAN", LayoutHistory.startingWith(newer).format())
                .commit();
        LayoutHistory found = new WidgetStore(sandbox).history("LIBRARIAN");
        assertEquals(1, found.current().in("LIBRARIAN").size());
        assertEquals(9, found.current().in("LIBRARIAN").get(0).id);
    }

    @Test
    public void aDrawerThatWasNeverRenamedStillSavesAndReads() {
        // Guards the save: letting go of an old key must never remove the key just written.
        WidgetStore store = new WidgetStore(sandbox);
        WidgetLayout layout = WidgetLayout.empty().with(new WidgetLayout.Placement(5, "MUSIC", 120));
        save(store, "MUSIC", LayoutHistory.startingWith(layout));
        assertTrue(store.hasHistory("MUSIC"));
        assertEquals(5, new WidgetStore(sandbox).history("MUSIC").current().in("MUSIC").get(0).id);

        save(store, "desktop", LayoutHistory.startingWith(WidgetLayout.empty()));
        assertTrue(store.hasHistory("desktop"));
    }

    /** The floating bar has keys of its own, so an owner who goes back a build finds the old layout. */
    @Test
    public void theBarNeverTouchesWhatTheOldTabsSaved() {
        SharedPreferences prefs = sandbox.getSharedPreferences("look", Context.MODE_PRIVATE);
        prefs.edit().putInt("drawerWidth.LUNA", 777).putInt("drawerWidth.MUSIC", 555)
                .putString("tabOrder.left", "LUNA,PLUM,MUSIC,ROSE")
                .putString("tabOrder.right", "BUDGET,HEALTH,CALENDAR,NOTEPAD").commit();

        LookStore look = new LookStore(sandbox);
        look.setBarPlace(BarPlan.Edge.BOTTOM, 0.25f);
        look.setBarOrder("MUSIC,BUDGET");
        look.setBarIsWide(true);
        look.setBarSeeThrough(99);

        assertEquals(777, prefs.getInt("drawerWidth.LUNA", -1));
        assertEquals(555, prefs.getInt("drawerWidth.MUSIC", -1));
        assertEquals("LUNA,PLUM,MUSIC,ROSE", prefs.getString("tabOrder.left", ""));
        assertEquals("BUDGET,HEALTH,CALENDAR,NOTEPAD", prefs.getString("tabOrder.right", ""));

        LookStore again = new LookStore(sandbox);
        assertEquals(BarPlan.Edge.BOTTOM, again.barEdge());
        assertEquals(0.25f, again.barAlong(), 0.001f);
        assertEquals("MUSIC,BUDGET", again.barOrder());
        assertTrue(again.barIsWide());
        assertEquals("never past the floor", 60, again.barSeeThrough());
    }

    @Test
    public void aNewOwnerGetsTheSlimBarOnTheRight() {
        LookStore look = new LookStore(sandbox);
        assertEquals(BarPlan.Edge.RIGHT, look.barEdge());
        assertFalse(look.barIsWide());
        assertEquals("", look.barOrder());
        assertEquals(32, look.barSeeThrough());
    }

    @Test
    public void aTabOrderSavedUnderDogNamesStillOrdersTheTabs() {
        SharedPreferences prefs = sandbox.getSharedPreferences("look", Context.MODE_PRIVATE);
        prefs.edit().putString("tabOrder.left", "LUNA,PLUM,MUSIC,ROSE").commit();
        java.util.List<String> usual = java.util.Arrays.asList("ASSISTANT", "LIBRARIAN", "GUARDIAN", "MUSIC");
        assertEquals(java.util.Arrays.asList("GUARDIAN", "ASSISTANT", "MUSIC", "LIBRARIAN"),
                TabOrder.apply(usual, new LookStore(sandbox).tabOrder(false)));
    }

    @Test
    public void noDrawerIsCalledByADogName() {
        for (Drawer each : Drawer.values()) {
            assertFalse(each.name(), each.name().equals("PLUM") || each.name().equals("ROSE")
                    || each.name().equals("LUNA"));
        }
    }

    private static void save(WidgetStore store, String place, LayoutHistory history) {
        assertTrue(store.saveHistoriesNow(Collections.singletonMap(place, history)));
    }
}
