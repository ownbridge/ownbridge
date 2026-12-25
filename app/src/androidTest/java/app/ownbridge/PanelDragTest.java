// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.GridView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs on a virtual phone: an app is lifted from the list of all apps with a long press, carried
 * to the desktop and dropped. Real touches are handed to the list, as Android's own dispatch would.
 */
@RunWith(AndroidJUnit4.class)
public class PanelDragTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    /** Every test starts with an empty desktop, whatever an earlier test left. */
    @Before
    public void startWithAnEmptyDesktop() {
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void anAppCarriedFromAllAppsLandsOnTheCellAndTheListCloses() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openAllApps(home);
            AppEntry app = appAt(home, 0);
            assertTrue("the icon did not land", carryUntilPlaced(home, 0, app, 2, 1));
            assertCell(home, app, 2, 1);
            waitUntil(home, activity ->
                    activity.findViewById(R.id.panel).getVisibility() == View.GONE);
        }
    }

    @Test
    public void anAppDroppedOnATakenCellTakesItAndTheIconThereMovesAway() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openAllApps(home);
            AppEntry carried = appAt(home, 0);
            AppEntry sitting = appAt(home, 1);
            home.onActivity(activity -> activity.desktop().add(sitting));
            waitUntil(home, activity -> activity.widgetDesk().desktopLayout()
                    .findApp(sitting.key) != null);
            assertCell(home, sitting, 0, 0);

            assertTrue("the icon did not land", carryUntilPlaced(home, 0, carried, 0, 0));
            home.onActivity(activity -> {
                WidgetLayout.Placement moved =
                        activity.widgetDesk().desktopLayout().findApp(sitting.key);
                assertNotNull("the icon that was there is gone", moved);
                assertTrue("it should have moved away", moved.col != 0 || moved.row != 0);
            });
        }
    }

    @Test
    public void anAppAlreadyOnTheDesktopIsMovedByCarryingItFromTheList() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openAllApps(home);
            AppEntry app = appAt(home, 0);
            home.onActivity(activity -> activity.desktop().add(app));
            waitUntil(home, activity -> activity.widgetDesk().desktopLayout()
                    .findApp(app.key) != null);
            assertCell(home, app, 0, 0);

            assertTrue("the icon did not move", carryUntilPlaced(home, 0, app, 3, 1));
            assertCell(home, app, 3, 1);
        }
    }

    @Test
    public void anAppDroppedOnTheTopBinIsCancelledAndTheListStaysOpen() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openAllApps(home);
            AppEntry carried = appAt(home, 0);
            float[][] bin = new float[1][];
            home.onActivity(activity ->
                    bin[0] = activity.desktop().bins().centreOnScreen(DropBins.Bin.TOP));

            boolean lifted = false;
            for (int attempt = 0; attempt < 3 && !lifted; attempt++) {
                lifted = carryTo(home, 0, bin[0][0], bin[0][1]);
            }
            assertTrue("the app could not be lifted", lifted);
            // The drop is handled after the finger lifts. Wait for the screen to be quiet, then look.
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Waits.until(home, "the bins did not go", activity -> !activity.desktop().bins().isShown());
            home.onActivity(activity -> {
                assertNull("nothing should have been added",
                        activity.widgetDesk().desktopLayout().findApp(carried.key));
                assertEquals(View.VISIBLE, activity.findViewById(R.id.panel).getVisibility());
                assertEquals(1f, activity.findViewById(R.id.panel).getAlpha(), 0f);
                assertTrue("the bins should be gone", !activity.desktop().bins().isShown());
            });
        }
    }

    @Test
    public void anAppCarriedFromTheBarToTheTopBinLeavesTheBarButStaysInstalled() {
        AppEntry app = new AppList(context).load().get(0);
        BarPlaces saved = BarPlaces.parse("");
        saved.drop(app.key, 0);
        new PinStore(context).saveBar(saved);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitUntil(home, activity -> activity.findViewById(R.id.bar_1).getVisibility()
                    == View.VISIBLE && activity.findViewById(R.id.bar_1).getWidth() > 0);
            float[] from = new float[2];
            float[] to = new float[2];
            home.onActivity(activity -> {
                View place = activity.findViewById(R.id.bar_1);
                from[0] = place.getWidth() / 2f;
                from[1] = place.getHeight() / 2f;
                int[] at = new int[2];
                place.getLocationOnScreen(at);
                float[] bin = activity.desktop().bins().centreOnScreen(DropBins.Bin.TOP);
                // Touches go to the place in its own coordinates.
                to[0] = bin[0] - at[0];
                to[1] = bin[1] - at[1];
            });
            boolean left = false;
            for (int attempt = 0; attempt < 3 && !left; attempt++) {
                long start = SystemClock.uptimeMillis();
                sendToBar(home, start, MotionEvent.ACTION_DOWN, from[0], from[1]);
                if (!Waits.within(home, 5000, activity -> activity.panelCarry().isLifted())) {
                    sendToBar(home, start, MotionEvent.ACTION_CANCEL, from[0], from[1]);
                    continue; // The press did not take. A person would try again.
                }
                for (int step = 1; step <= 10; step++) {
                    sendToBar(home, start, MotionEvent.ACTION_MOVE,
                            from[0] + (to[0] - from[0]) * step / 10,
                            from[1] + (to[1] - from[1]) * step / 10);
                }
                sendToBar(home, start, MotionEvent.ACTION_UP, to[0], to[1]);
                left = Waits.within(home, 5000, activity -> new PinStore(context).bar().at(0) == null);
            }
            assertTrue("the app is still in the bar", left);
            home.onActivity(activity -> assertNull("it must not land on the desktop",
                    activity.widgetDesk().desktopLayout().findApp(app.key)));
            assertTrue("the app must stay installed",
                    new AppList(context).load().stream().anyMatch(each -> each.key.equals(app.key)));
        }
    }

    private static void sendToBar(ActivityScenario<HomeActivity> home, long down, int action,
            float x, float y) {
        home.onActivity(activity -> {
            View place = activity.findViewById(R.id.bar_1);
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            place.dispatchTouchEvent(event);
            event.recycle();
        });
    }

    @Test
    public void aPinnedAppCarriedToAnotherPinnedPlaceTakesItAndTheOthersShiftAlong() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openAllApps(home);
            String a = appAt(home, 0).key;
            String b = appAt(home, 1).key;
            String c = appAt(home, 2).key;
            new PinStore(context).savePinned(KeyList.parse(a + "\n" + b + "\n" + c, 24));
            home.onActivity(activity -> {
                activity.findViewById(R.id.app_button).performClick(); // All apps shuts.
                activity.findViewById(R.id.app_button).performClick(); // Pinned opens.
            });
            waitUntil(home, activity -> {
                GridView list = activity.findViewById(R.id.grid);
                return list.getChildCount() > 2 && list.getChildAt(2).getHeight() > 0
                        && a.equals(((AppEntry) list.getItemAtPosition(0)).key);
            });
            float[] third = new float[2];
            home.onActivity(activity -> {
                GridView list = activity.findViewById(R.id.grid);
                View item = list.getChildAt(2);
                int[] listAt = new int[2];
                list.getLocationOnScreen(listAt);
                third[0] = listAt[0] + item.getLeft() + item.getWidth() / 2f;
                third[1] = listAt[1] + item.getTop() + item.getHeight() / 2f;
            });

            boolean moved = false;
            for (int attempt = 0; attempt < 3 && !moved; attempt++) {
                if (carryTo(home, 0, third[0], third[1])) {
                    moved = Waits.within(home, 5000, activity -> java.util.Arrays.asList(b, c, a)
                            .equals(new PinStore(context).pinned().keys()));
                }
            }
            assertTrue("the pinned order did not change to b, c, a: "
                    + new PinStore(context).pinned().keys(), moved);
            home.onActivity(activity -> {
                assertEquals("the panel should stay open", View.VISIBLE,
                        activity.findViewById(R.id.panel).getVisibility());
                assertEquals(1f, activity.findViewById(R.id.panel).getAlpha(), 0f);
            });
        }
    }

    /** Holding a carried app over the app button opens the pinned places, but only if there are any. */
    @Test
    public void aCarryOpensThePinnedPlacesOnlyIfTheOwnerHasRowsForThem() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            openAllApps(home);
            AppEntry app = appAt(home, 0);
            assertFalse("no rows", opensAfterAHover(home, app, 0));
            assertTrue("one row", opensAfterAHover(home, app, 6));
        }
    }

    private boolean opensAfterAHover(ActivityScenario<HomeActivity> home, AppEntry app, int capacity) {
        AtomicBoolean opened = new AtomicBoolean();
        PinnedDrop[] drop = new PinnedDrop[1];
        home.onActivity(activity -> {
            drop[0] = new PinnedDrop(activity, null, new PinStore(context), HashSet::new, () -> capacity,
                    new PinnedDrop.Host() {
                        @Override
                        public boolean pinnedOpen() {
                            return opened.get();
                        }

                        @Override
                        public void openPinned() {
                            opened.set(true);
                        }

                        @Override
                        public void closePanel() {
                        }

                        @Override
                        public List<String> shownKeys() {
                            return new ArrayList<>();
                        }

                        @Override
                        public void preview(List<String> keys, String gapKey) {
                        }
                    });
            View button = activity.findViewById(R.id.app_button);
            int[] at = new int[2];
            button.getLocationOnScreen(at);
            drop[0].fingerOver(app, at[0] + button.getWidth() / 2f, at[1] + button.getHeight() / 2f);
        });
        boolean did = Waits.within(home, 2000, activity -> opened.get());
        home.onActivity(activity -> drop[0].carryEnded());
        return did;
    }

    /** Opens the list of all apps: the app button, twice, and waits until the apps are shown. */
    private static void openAllApps(ActivityScenario<HomeActivity> home) {
        waitUntil(home, activity -> ((DesktopGrid) activity.findViewById(R.id.desktop_grid))
                .isMeasured());
        home.onActivity(activity -> {
            activity.findViewById(R.id.app_button).performClick();
            activity.findViewById(R.id.app_button).performClick();
        });
        waitUntil(home, activity -> {
            GridView list = activity.findViewById(R.id.grid);
            return list.getChildCount() > 1 && list.getChildAt(1).getHeight() > 0;
        });
    }

    private static AppEntry appAt(ActivityScenario<HomeActivity> home, int position) {
        AppEntry[] found = new AppEntry[1];
        home.onActivity(activity ->
                found[0] = (AppEntry) ((GridView) activity.findViewById(R.id.grid))
                        .getItemAtPosition(position));
        assertNotNull("no app at that place in the list", found[0]);
        return found[0];
    }

    /**
     * Carries the app at this place in the list to a cell, and waits to see it there. The list can
     * be redrawn while the apps are still being read, which a long press cannot survive. A person
     * would simply try again, and so does the test.
     */
    private static boolean carryUntilPlaced(ActivityScenario<HomeActivity> home, int position,
            AppEntry app, int col, int row) {
        for (int attempt = 0; attempt < 3; attempt++) {
            if (carry(home, position, col, row) && Waits.within(home, 5000, activity -> {
                WidgetLayout.Placement placed =
                        activity.widgetDesk().desktopLayout().findApp(app.key);
                return placed != null && placed.col == col && placed.row == row;
            })) {
                return true;
            }
        }
        return false;
    }

    /** Holds a finger on the app past the long press time, moves it to the cell, and lifts it. */
    private static boolean carry(ActivityScenario<HomeActivity> home, int position, int col, int row) {
        float[] to = new float[2];
        home.onActivity(activity -> {
            DesktopGrid desktop = activity.findViewById(R.id.desktop_grid);
            int[] desktopAt = new int[2];
            desktop.getLocationOnScreen(desktopAt);
            to[0] = desktopAt[0] + (col + 0.5f) * desktop.cellWidthPx();
            to[1] = desktopAt[1] + desktop.topOffsetPx() + (row + 0.5f) * desktop.cellHeightPx();
        });
        return carryTo(home, position, to[0], to[1]);
    }

    /**
     * The same, to a point on the screen. False if the app was not lifted (the list was filled
     * again before the long press took): the finger is then let go on the spot, which must not
     * count as a tap on the app, and the caller can try again.
     */
    private static boolean carryTo(ActivityScenario<HomeActivity> home, int position, float screenX,
            float screenY) {
        float[] from = new float[2];
        float[] to = new float[2];
        home.onActivity(activity -> {
            GridView list = activity.findViewById(R.id.grid);
            View item = list.getChildAt(position);
            from[0] = item.getLeft() + item.getWidth() / 2f;
            from[1] = item.getTop() + item.getHeight() / 2f;
            int[] listAt = new int[2];
            list.getLocationOnScreen(listAt);
            // Touches are given to the list in its own coordinates.
            to[0] = screenX - listAt[0];
            to[1] = screenY - listAt[1];
        });
        long start = SystemClock.uptimeMillis();
        send(home, start, MotionEvent.ACTION_DOWN, from[0], from[1]);
        if (!Waits.within(home, 5000, activity -> activity.panelCarry().isLifted())) {
            send(home, start, MotionEvent.ACTION_CANCEL, from[0], from[1]);
            return false;
        }
        for (int step = 1; step <= 10; step++) {
            send(home, start, MotionEvent.ACTION_MOVE, from[0] + (to[0] - from[0]) * step / 10,
                    from[1] + (to[1] - from[1]) * step / 10);
        }
        send(home, start, MotionEvent.ACTION_UP, to[0], to[1]);
        return true;
    }

    private static void send(ActivityScenario<HomeActivity> home, long down, int action,
            float x, float y) {
        home.onActivity(activity -> {
            GridView list = activity.findViewById(R.id.grid);
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            list.dispatchTouchEvent(event);
            event.recycle();
        });
    }

    private static void assertCell(ActivityScenario<HomeActivity> home, AppEntry app, int col,
            int row) {
        home.onActivity(activity -> {
            WidgetLayout.Placement placed = activity.widgetDesk().desktopLayout().findApp(app.key);
            assertNotNull("the icon is not on the desktop", placed);
            assertEquals("column", col, placed.col);
            assertEquals("row", row, placed.row);
        });
    }

    /** Waits up to ten seconds for something the screen does by itself. */
    private static void waitUntil(ActivityScenario<HomeActivity> home, Waits.Condition condition) {
        Waits.until(home, "it did not happen in time", condition);
    }
}
