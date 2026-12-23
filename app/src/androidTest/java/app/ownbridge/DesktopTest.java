// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs on a virtual phone: app icons on the desktop grid, carried about by a long press and a drag.
 * Real touches are handed to the icon's frame, as Android's own dispatch would.
 */
@RunWith(AndroidJUnit4.class)
public class DesktopTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    /** Every test starts with an empty desktop, whatever an earlier test left. */
    @Before
    public void startWithAnEmptyDesktop() {
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void anIconCanBeAddedCarriedToAnotherCellAndUndoPutsItBack() {
        AppEntry app = new AppList(context).load().get(0);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            // The grid gets its size after the screen is made, and the apps are read in the
            // background. The icon only appears once both are there.
            waitUntil(home, activity -> ((DesktopGrid) activity.findViewById(R.id.desktop_grid))
                    .isMeasured());
            home.onActivity(activity -> activity.desktop().add(app));
            waitUntil(home, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                    .getChildCount() == 1);

            assertCell(home, app, 0, 0);

            AtomicInteger cellWidth = new AtomicInteger();
            float[] centre = new float[2];
            home.onActivity(activity -> {
                ViewGroup grid = activity.findViewById(R.id.desktop_grid);
                cellWidth.set(((DesktopGrid) grid).cellWidthPx());
                centre[0] = grid.getChildAt(0).getWidth() / 2f;
                centre[1] = grid.getChildAt(0).getHeight() / 2f;
            });
            // The apps are still being read in the background, and when they arrive the desktop is
            // drawn again, which would take the icon from under a finger. A person would simply
            // try again, and so does the test.
            StringBuilder seen = new StringBuilder();
            boolean landed = false;
            for (int attempt = 0; attempt < 3 && !landed; attempt++) {
                if (carry(home, centre[0], centre[1], cellWidth.get(), 0)) {
                    landed = Waits.within(home, 5000, activity -> activity.widgetDesk()
                            .desktopLayout().findApp(app.key).col == 1);
                }
                if (!landed) {
                    home.onActivity(activity -> seen.append(" layout=")
                            .append(activity.widgetDesk().desktopLayout().format()));
                }
            }
            assertTrue("the icon did not move:" + seen, landed);
            assertCell(home, app, 1, 0);

            home.onActivity(activity -> activity.widgetDesk().undo(WidgetLayout.DESKTOP));
            assertCell(home, app, 0, 0);
        }
    }

    @Test
    public void anIconDroppedWhereNoRoomIsGoesBackAndNothingIsSaved() {
        AppEntry app = new AppList(context).load().get(0);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitUntil(home, activity -> ((DesktopGrid) activity.findViewById(R.id.desktop_grid))
                    .isMeasured());
            home.onActivity(activity -> activity.desktop().add(app));
            waitUntil(home, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                    .getChildCount() == 1);
            AtomicInteger versions = new AtomicInteger();
            float[] centre = new float[2];
            home.onActivity(activity -> {
                View icon = ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
                centre[0] = icon.getWidth() / 2f;
                centre[1] = icon.getHeight() / 2f;
                versions.set(activity.widgetDesk().desktopLayout().format().length());
            });
            // Dropped on its own cell, after being carried a little: nothing changes.
            boolean lifted = false;
            for (int attempt = 0; attempt < 3 && !lifted; attempt++) {
                lifted = carry(home, centre[0], centre[1], 12, 0);
            }
            assertTrue("the icon could not be lifted", lifted);
            // The drop is handled after the finger lifts. Wait for the screen to be quiet, then look.
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Waits.settled(home, Waits::firstOnDesktopLook);
            home.onActivity(activity -> {
                assertEquals(versions.get(), activity.widgetDesk().desktopLayout().format().length());
                assertNotNull(activity.widgetDesk().desktopLayout().findApp(app.key));
                assertNull(activity.widgetDesk().desktopLayout().findApp("not an app"));
            });
        }
    }

    @Test
    public void anIconDroppedOnTheTopBinLeavesTheDesktop() {
        AppEntry app = new AppList(context).load().get(0);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitUntil(home, activity -> ((DesktopGrid) activity.findViewById(R.id.desktop_grid))
                    .isMeasured());
            home.onActivity(activity -> activity.desktop().add(app));
            waitUntil(home, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                    .getChildCount() == 1);
            float[] centre = new float[2];
            float[][] bin = new float[1][];
            home.onActivity(activity -> {
                View icon = ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
                centre[0] = icon.getWidth() / 2f;
                centre[1] = icon.getHeight() / 2f;
                bin[0] = activity.desktop().bins().centreOnScreen(DropBins.Bin.TOP);
            });
            boolean gone = false;
            for (int attempt = 0; attempt < 3 && !gone; attempt++) {
                if (carryToScreen(home, centre[0], centre[1], bin[0][0], bin[0][1])) {
                    gone = Waits.within(home, 5000, activity ->
                            activity.widgetDesk().desktopLayout().findApp(app.key) == null);
                }
                if (!gone) {
                    // The first try can be lost to a redraw, which leaves the icon without a frame.
                    waitUntil(home, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                            .getChildCount() == 1);
                }
            }
            assertTrue("the icon is still on the desktop", gone);
            home.onActivity(activity -> assertTrue("the bins should be gone",
                    !activity.desktop().bins().isShown()));
        }
    }

    @Test
    public void anIconDroppedOnAPlaceOfTheBarMovesThereAndLeavesTheDesktop() {
        AppEntry app = new AppList(context).load().get(0);
        // An empty bar (saved, so the starter bar is not made again): the first place is free.
        new PinStore(context).saveBar(BarPlaces.parse(""));
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitUntil(home, activity -> ((DesktopGrid) activity.findViewById(R.id.desktop_grid))
                    .isMeasured());
            home.onActivity(activity -> activity.desktop().add(app));
            waitUntil(home, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                    .getChildCount() == 1);
            float[] centre = new float[2];
            float[] place = new float[2];
            home.onActivity(activity -> {
                View icon = ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
                centre[0] = icon.getWidth() / 2f;
                centre[1] = icon.getHeight() / 2f;
                View first = activity.findViewById(R.id.bar_1);
                int[] at = new int[2];
                first.getLocationOnScreen(at);
                place[0] = at[0] + first.getWidth() / 2f;
                place[1] = at[1] + first.getHeight() / 2f;
            });
            boolean moved = false;
            for (int attempt = 0; attempt < 3 && !moved; attempt++) {
                if (carryToScreen(home, centre[0], centre[1], place[0], place[1])) {
                    moved = Waits.within(home, 5000, activity ->
                            activity.widgetDesk().desktopLayout().findApp(app.key) == null
                                    && new PinStore(context).bar().placeOf(app.key) == 0);
                }
                if (!moved) {
                    // The first try can be lost to a redraw, which leaves the icon without a frame.
                    waitUntil(home, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                            .getChildCount() == 1);
                }
            }
            assertTrue("the icon did not move to the bar", moved);
        }
    }

    private static void assertCell(ActivityScenario<HomeActivity> home, AppEntry app, int col, int row) {
        home.onActivity(activity -> {
            WidgetLayout.Placement placed = activity.widgetDesk().desktopLayout().findApp(app.key);
            assertNotNull("the icon is not on the desktop", placed);
            assertEquals("column", col, placed.col);
            assertEquals("row", row, placed.row);
        });
    }

    /**
     * Puts the finger down, waits for the long press to take, moves it, and lifts it. False if
     * the long press did not take (the desktop was drawn again before it did): the finger is then
     * let go without moving, and the caller can try again.
     */
    private static boolean carry(ActivityScenario<HomeActivity> home, float x, float y,
            float across, float down) {
        int[] origin = originOfIcon(home);
        long start = SystemClock.uptimeMillis();
        send(home, start, MotionEvent.ACTION_DOWN, origin, x, y);
        if (!Waits.within(home, 5000, Waits::firstOnDesktopIsHeld)) {
            send(home, start, MotionEvent.ACTION_CANCEL, origin, x, y);
            return false;
        }
        for (int step = 1; step <= 10; step++) {
            send(home, start, MotionEvent.ACTION_MOVE, origin, x + across * step / 10,
                    y + down * step / 10);
        }
        send(home, start, MotionEvent.ACTION_UP, origin, x + across, y + down);
        return true;
    }

    /** The same, ending at a point on the screen. */
    private static boolean carryToScreen(ActivityScenario<HomeActivity> home, float x, float y,
            float screenX, float screenY) {
        int[] origin = originOfIcon(home);
        return carry(home, x, y, screenX - origin[0] - x, screenY - origin[1] - y);
    }

    /** Where the icon's frame is on the screen before it is carried. */
    private static int[] originOfIcon(ActivityScenario<HomeActivity> home) {
        int[] origin = new int[2];
        home.onActivity(activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                .getChildAt(0).getLocationOnScreen(origin));
        return origin;
    }

    /**
     * Touches are given to the frame in its own coordinates, but the screen position is kept
     * as Android keeps it, so the bins can tell where the finger really is.
     */
    private static void send(ActivityScenario<HomeActivity> home, long down, int action,
            int[] origin, float x, float y) {
        home.onActivity(activity -> {
            View frame = ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    origin[0] + x, origin[1] + y, 0);
            event.offsetLocation(-origin[0], -origin[1]);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            frame.dispatchTouchEvent(event);
            event.recycle();
        });
    }

    /** Waits up to ten seconds for something the screen does by itself. */
    private static void waitUntil(ActivityScenario<HomeActivity> home, Waits.Condition condition) {
        Waits.until(home, "it did not happen in time", condition);
    }
}
