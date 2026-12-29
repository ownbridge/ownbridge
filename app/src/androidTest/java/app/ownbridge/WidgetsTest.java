// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs on a virtual phone: the widget lines in a drawer's menu, and adding, undoing and redoing. */
@RunWith(AndroidJUnit4.class)
public class WidgetsTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    /** Every test starts with no widgets, whatever an earlier test left. */
    @Before
    public void startWithNoWidgets() {
        context.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void drawerOffersToAddAWidgetAndNothingIsToUndoAtFirst() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.inFront(home);
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_guardian).performClick();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.add_first_widget).getVisibility());
                assertEquals(View.VISIBLE, Waits.menuLine(activity, R.id.add_widget).getVisibility());
                assertFalse(Waits.menuLine(activity, R.id.undo_widget).isEnabled());
                assertFalse(Waits.menuLine(activity, R.id.redo_widget).isEnabled());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.drawer_body).getVisibility());
            });
        }
    }

    /**
     * Adds a real widget from the virtual phone, then undoes and redoes it. A person would tap
     * through Android's question, so the test grants the right to bind first.
     */
    @Test
    public void anAddedWidgetShowsInItsDrawerAndUndoRemovesIt() throws IOException {
        AppWidgetProviderInfo simple = firstWidgetWithoutSetup();
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        Assume.assumeTrue("Could not grant the right to bind",
                run(grantOrRevoke("grantbind")));

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.inFront(home);
            AtomicBoolean added = new AtomicBoolean();
            home.onActivity(activity -> {
                activity.widgetDesk().add(simple, "GUARDIAN");
                added.set(activity.widgetDesk().canUndo("GUARDIAN"));
            });
            assertTrue("the widget was not added", added.get());
            AtomicBoolean elsewhere = new AtomicBoolean(true);
            home.onActivity(activity -> {
                // Each tab has its own history, so no other place can undo this one.
                elsewhere.set(activity.widgetDesk().canUndo("LIBRARIAN")
                        || activity.widgetDesk().canUndo(WidgetLayout.DESKTOP));
            });
            assertFalse("undo in one tab reached another", elsewhere.get());

            AtomicInteger shown = new AtomicInteger();
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_guardian).performClick();
                shown.set(((LinearLayout) activity.findViewById(R.id.drawer_widgets)).getChildCount());
                assertTrue(Waits.menuLine(activity, R.id.undo_widget).isEnabled());
                assertEquals(View.GONE, activity.findViewById(R.id.drawer_body).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.add_first_widget).getVisibility());
            });
            assertEquals(1, shown.get());

            home.onActivity(activity -> {
                Waits.menuLine(activity, R.id.undo_widget).performClick();
                ViewGroup widgets = activity.findViewById(R.id.drawer_widgets);
                assertEquals("undo takes it off the screen", 0, widgets.getChildCount());
                assertTrue(Waits.menuLine(activity, R.id.redo_widget).isEnabled());
                Waits.menuLine(activity, R.id.redo_widget).performClick();
                assertEquals("redo brings it back", 1, widgets.getChildCount());
            });
        } finally {
            run(grantOrRevoke("revokebind"));
        }
    }

    /**
     * The desktop forgets a widget it no longer has after so many changes. One that was carried into a
     * drawer must live on then. Once its tab is gone for good, Android gets the widget back.
     */
    @Test
    public void aWidgetCarriedIntoADrawerOutlivesTheDesktopsHistory() throws IOException {
        AppWidgetProviderInfo simple = firstWidgetWithoutSetup();
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        Assume.assumeTrue("Could not grant the right to bind",
                run(grantOrRevoke("grantbind")));

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                WidgetDesk desk = activity.widgetDesk();
                AppWidgetManager manager = AppWidgetManager.getInstance(activity);
                desk.add(simple, WidgetLayout.DESKTOP);
                WidgetLayout.Placement placed = desk.desktopLayout().in(WidgetLayout.DESKTOP).get(0);
                BarTab music = null;
                for (BarTab each : new TabStore(activity, new LookStore(activity)).shown()) {
                    music = each.id.equals("MUSIC") ? each : music;
                }
                desk.moveToDrawer(placed, music, 200);
                assertEquals(1, desk.widgetCount("MUSIC"));
                assertEquals(0, desk.widgetCount(WidgetLayout.DESKTOP));

                for (int i = 0; i < LayoutHistory.MAX_VERSIONS + 5; i++) {
                    desk.commitDesktop("change " + i, desk.desktopLayout()
                            .with(WidgetLayout.Placement.app("not.there/" + i + "#0")));
                }
                assertFalse("the desktop should have forgotten the widget by now", new WidgetStore(activity)
                        .history(WidgetLayout.DESKTOP).allIds().contains(placed.id));
                assertTrue("the widget was given back to Android while a drawer still had it",
                        manager.getAppWidgetInfo(placed.id) != null);

                desk.forget("MUSIC");
                assertTrue("a widget nobody has should go back to Android",
                        manager.getAppWidgetInfo(placed.id) == null);
            });
        } finally {
            run(grantOrRevoke("revokebind"));
        }
    }

    @Test
    public void theLayoutSurvivesTheAppBeingOpenedAgain() throws IOException {
        AppWidgetProviderInfo simple = firstWidgetWithoutSetup();
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        Assume.assumeTrue("Could not grant the right to bind",
                run(grantOrRevoke("grantbind")));

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.widgetDesk().add(simple, WidgetLayout.DESKTOP));
        }
        try (ActivityScenario<HomeActivity> again = ActivityScenario.launch(HomeActivity.class)) {
            AtomicInteger shown = new AtomicInteger();
            again.onActivity(activity -> shown.set(
                    ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildCount()));
            assertEquals(1, shown.get());
        } finally {
            run(grantOrRevoke("revokebind"));
        }
    }

    /**
     * A long press on a widget puts a border on it. Dragging the handle on that border changes its
     * height, and undo gives the old height back. Real touches are sent to the screen, so Android
     * decides which view gets them, as on a phone.
     */
    @Test
    public void draggingTheHandleResizesAWidgetAndUndoGivesTheOldHeightBack() throws IOException {
        AppWidgetProviderInfo simple = firstWidgetWithoutSetup();
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        Assume.assumeTrue("Could not grant the right to bind",
                run(grantOrRevoke("grantbind")));

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.widgetDesk().add(simple, WidgetLayout.DESKTOP));
            Waits.until(home, "the widget was not drawn on the desktop", activity -> {
                View first = Waits.firstOnDesktop(activity);
                return first != null && first.getWidth() > 0 && first.getHeight() > 0;
            });
            Waits.settled(home, Waits::firstOnDesktopLook);
            AtomicInteger before = new AtomicInteger();
            int[] widget = new int[2];
            home.onActivity(activity -> {
                View frame = ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
                before.set(frame.getLayoutParams().height);
                // A small screen may have it below the edge: bring it into view first.
                frame.requestRectangleOnScreen(
                        new android.graphics.Rect(0, 0, frame.getWidth(), frame.getHeight()), true);
            });
            assertTrue("the widget was not added", before.get() > 0);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Waits.settled(home, Waits::firstOnDesktopLook);
            home.onActivity(activity -> centreOnScreen(
                    ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0), widget));

            hold(home, widget[0], widget[1]);
            Waits.within(home, 5000, activity -> activity.findViewById(R.id.resize_handle) != null);
            int[] handle = new int[2];
            AtomicBoolean found = new AtomicBoolean();
            StringBuilder seen = new StringBuilder();
            home.onActivity(activity -> {
                ViewGroup column = activity.findViewById(R.id.desktop_grid);
                ViewGroup frame = (ViewGroup) column.getChildAt(0);
                seen.append(" frame children=").append(frame.getChildCount())
                        .append(" frame at ").append(frame.getLeft()).append(',').append(frame.getTop())
                        .append(' ').append(frame.getWidth()).append('x').append(frame.getHeight())
                        .append(" focus=").append(activity.hasWindowFocus());
                View grip = activity.findViewById(R.id.resize_handle);
                found.set(grip != null);
                if (grip != null) {
                    centreOnScreen(grip, handle);
                }
            });
            assertTrue("a long press at " + widget[0] + "," + widget[1]
                    + " did not put a border with a handle on the widget:" + seen + heldReport, found.get());

            dragDown(home, handle[0], handle[1], 200);
            Waits.within(home, 5000, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                    .getChildAt(0).getLayoutParams().height > before.get() + 100);
            AtomicInteger after = new AtomicInteger();
            home.onActivity(activity -> after.set(((ViewGroup) activity
                    .findViewById(R.id.desktop_grid)).getChildAt(0).getLayoutParams().height));
            assertTrue("dragging the handle down did not make it taller: " + before.get() + " to "
                    + after.get(), after.get() > before.get() + 100);

            home.onActivity(activity -> {
                assertTrue("the new height is a version of its own",
                        activity.widgetDesk().canUndo(WidgetLayout.DESKTOP));
                activity.widgetDesk().undo(WidgetLayout.DESKTOP);
            });
            AtomicInteger undone = new AtomicInteger();
            home.onActivity(activity -> undone.set(((ViewGroup) activity
                    .findViewById(R.id.desktop_grid)).getChildAt(0).getLayoutParams().height));
            assertEquals("undo did not give the old height back", before.get(), undone.get());
        } finally {
            run(grantOrRevoke("revokebind"));
        }
    }

    /**
     * On the desktop a widget also has a handle on its right edge. Dragging it back by one cell
     * makes the widget one cell narrower, and undo gives the old width back.
     */
    @Test
    public void draggingTheSideHandleChangesTheWidthByWholeCellsAndUndoGivesItBack() throws IOException {
        AppWidgetProviderInfo simple = firstWidgetWithoutSetup();
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        Assume.assumeTrue("Could not grant the right to bind",
                run(grantOrRevoke("grantbind")));

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.widgetDesk().add(simple, WidgetLayout.DESKTOP));
            Waits.until(home, "the widget was not drawn on the desktop", activity -> {
                View first = Waits.firstOnDesktop(activity);
                return first != null && first.getWidth() > 0 && first.getHeight() > 0;
            });
            Waits.settled(home, Waits::firstOnDesktopLook);
            AtomicInteger before = new AtomicInteger();
            AtomicInteger cell = new AtomicInteger();
            int[] widget = new int[2];
            home.onActivity(activity -> {
                ViewGroup grid = activity.findViewById(R.id.desktop_grid);
                before.set(grid.getChildAt(0).getLayoutParams().width);
                cell.set(((DesktopGrid) grid).cellWidthPx());
                centreOnScreen(grid.getChildAt(0), widget);
            });
            assertTrue("the widget was not added", before.get() > 0);
            Assume.assumeTrue("The widget is one cell wide, so it cannot be made narrower",
                    before.get() > cell.get() + cell.get() / 2);

            hold(home, widget[0], widget[1]);
            Waits.within(home, 5000,
                    activity -> activity.findViewById(R.id.resize_handle_width) != null);
            int[] handle = new int[2];
            AtomicBoolean found = new AtomicBoolean();
            home.onActivity(activity -> {
                View grip = activity.findViewById(R.id.resize_handle_width);
                found.set(grip != null);
                if (grip != null) {
                    centreOnScreen(grip, handle);
                }
            });
            assertTrue("a long press did not put a side handle on the desktop widget", found.get());

            dragAcross(home, handle[0], handle[1], -cell.get());
            Waits.within(home, 5000, activity -> ((ViewGroup) activity.findViewById(R.id.desktop_grid))
                    .getChildAt(0).getLayoutParams().width == before.get() - cell.get());
            AtomicInteger after = new AtomicInteger();
            home.onActivity(activity -> after.set(((ViewGroup) activity
                    .findViewById(R.id.desktop_grid)).getChildAt(0).getLayoutParams().width));
            assertEquals("one cell narrower", before.get() - cell.get(), after.get());

            home.onActivity(activity -> activity.widgetDesk().undo(WidgetLayout.DESKTOP));
            AtomicInteger undone = new AtomicInteger();
            home.onActivity(activity -> undone.set(((ViewGroup) activity
                    .findViewById(R.id.desktop_grid)).getChildAt(0).getLayoutParams().width));
            assertEquals("undo did not give the old width back", before.get(), undone.get());
        } finally {
            run(grantOrRevoke("revokebind"));
        }
    }

    /**
     * Carrying a desktop widget to the top bin removes it, as one version that undo brings back.
     * The touches carry real screen positions, so the bin can tell where the finger is.
     */
    @Test
    public void aDesktopWidgetCarriedToTheTopBinIsRemovedAndUndoBringsItBack() throws IOException {
        AppWidgetProviderInfo simple = firstWidgetWithoutSetup();
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        Assume.assumeTrue("Could not grant the right to bind",
                run(grantOrRevoke("grantbind")));

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.widgetDesk().add(simple, WidgetLayout.DESKTOP));
            // A person whose press did not take would try again, and so does the test.
            StringBuilder problems = new StringBuilder();
            boolean gone = false;
            for (int attempt = 1; attempt <= 3 && !gone; attempt++) {
                String problem = carryTheWidgetToTheTopBin(home);
                gone = problem == null;
                if (!gone) {
                    problems.append(" try ").append(attempt).append(": ").append(problem);
                }
            }
            assertTrue("the widget is still on the desktop:" + problems, gone);
            home.onActivity(activity -> {
                assertFalse("the bins should be gone", activity.desktop().bins().isShown());
                assertTrue("removing is a version of its own",
                        activity.widgetDesk().canUndo(WidgetLayout.DESKTOP));
                activity.widgetDesk().undo(WidgetLayout.DESKTOP);
            });
            AtomicInteger back = new AtomicInteger();
            home.onActivity(activity -> back.set(((ViewGroup) activity
                    .findViewById(R.id.desktop_grid)).getChildCount()));
            assertEquals("one undo should bring the widget back", 1, back.get());
        } finally {
            run(grantOrRevoke("revokebind"));
        }
    }

    /**
     * One try at carrying the widget on the desktop to the top bin, the way a finger would: down,
     * wait for the long press to take, move, lift. Null if the widget was taken off, otherwise
     * what went wrong. The finger is let go either way, so the next try starts clean.
     */
    private static String carryTheWidgetToTheTopBin(ActivityScenario<HomeActivity> home) {
        if (!Waits.within(home, Waits.LONG_MS, activity -> {
            View first = Waits.firstOnDesktop(activity);
            return first != null && first.getWidth() > 0 && first.getHeight() > 0;
        })) {
            return "the widget was not on the desktop";
        }
        Waits.settled(home, Waits::firstOnDesktopLook);
        float[] widget = new float[2];
        int[] origin = new int[2];
        float[][] bin = new float[1][];
        home.onActivity(activity -> {
            View frame = Waits.firstOnDesktop(activity);
            frame.getLocationOnScreen(origin);
            widget[0] = origin[0] + frame.getWidth() / 2f;
            widget[1] = origin[1] + frame.getHeight() / 2f;
            bin[0] = activity.desktop().bins().centreOnScreen(DropBins.Bin.TOP);
        });
        long start = SystemClock.uptimeMillis();
        sendOnScreen(home, start, MotionEvent.ACTION_DOWN, origin, widget[0], widget[1]);
        if (!Waits.within(home, 5000, Waits::firstOnDesktopIsHeld)) {
            sendOnScreen(home, start, MotionEvent.ACTION_CANCEL, origin, widget[0], widget[1]);
            return "the long press did not take";
        }
        for (int step = 1; step <= 10; step++) {
            sendOnScreen(home, start, MotionEvent.ACTION_MOVE, origin,
                    widget[0] + (bin[0][0] - widget[0]) * step / 10,
                    widget[1] + (bin[0][1] - widget[1]) * step / 10);
        }
        if (!Waits.within(home, 5000, activity -> activity.desktop().bins().isShown())) {
            sendOnScreen(home, start, MotionEvent.ACTION_CANCEL, origin, bin[0][0], bin[0][1]);
            return "the bin did not show while the widget was carried";
        }
        sendOnScreen(home, start, MotionEvent.ACTION_UP, origin, bin[0][0], bin[0][1]);
        if (!Waits.within(home, Waits.LONG_MS, activity -> ((ViewGroup) activity
                .findViewById(R.id.desktop_grid)).getChildCount() == 0)) {
            Waits.within(home, 5000, activity -> !activity.desktop().bins().isShown());
            return "the drop on the bin did not take the widget off";
        }
        return null;
    }

    /** A touch for the first thing on the desktop, kept at its real place on the screen. */
    private static void sendOnScreen(ActivityScenario<HomeActivity> home, long down, int action,
            int[] origin, float screenX, float screenY) {
        home.onActivity(activity -> {
            View frame = ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    screenX, screenY, 0);
            event.offsetLocation(-origin[0], -origin[1]);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            frame.dispatchTouchEvent(event);
            event.recycle();
        });
    }

    private static void centreOnScreen(View view, int[] into) {
        view.getLocationInWindow(into);
        into[0] += view.getWidth() / 2;
        into[1] += view.getHeight() / 2;
    }

    /**
     * A finger held down past the long press time, then lifted. The touches go straight to the
     * activity, as Android would hand them over, so no other window on the virtual phone can take
     * them first.
     */
    private static String heldReport = "";

    private static void hold(ActivityScenario<HomeActivity> home, float x, float y) {
        long down = SystemClock.uptimeMillis();
        send(home, down, MotionEvent.ACTION_DOWN, x, y);
        Waits.within(home, 5000, Waits::firstOnDesktopIsHeld);
        StringBuilder report = new StringBuilder(" timeout=")
                .append(ViewConfiguration.getLongPressTimeout());
        home.onActivity(activity -> {
            View at = activity.getWindow().getDecorView();
            while (at instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) at;
                View next = null;
                for (int i = group.getChildCount() - 1; i >= 0 && next == null; i--) {
                    View child = group.getChildAt(i);
                    int[] spot = new int[2];
                    child.getLocationInWindow(spot);
                    if (child.getVisibility() == View.VISIBLE && x >= spot[0] && y >= spot[1]
                            && x < spot[0] + child.getWidth() && y < spot[1] + child.getHeight()) {
                        next = child;
                    }
                }
                report.append(" > ").append(at.getClass().getSimpleName());
                if (next == null) {
                    break;
                }
                at = next;
            }
            report.append(" > ").append(at.getClass().getSimpleName());
        });
        heldReport = report.toString();
        send(home, down, MotionEvent.ACTION_UP, x, y);
    }

    private static void dragDown(ActivityScenario<HomeActivity> home, float x, float y, float down) {
        long start = SystemClock.uptimeMillis();
        send(home, start, MotionEvent.ACTION_DOWN, x, y);
        for (int step = 1; step <= 10; step++) {
            send(home, start, MotionEvent.ACTION_MOVE, x, y + down * step / 10);
        }
        send(home, start, MotionEvent.ACTION_UP, x, y + down);
    }

    private static void dragAcross(ActivityScenario<HomeActivity> home, float x, float y, float across) {
        long start = SystemClock.uptimeMillis();
        send(home, start, MotionEvent.ACTION_DOWN, x, y);
        for (int step = 1; step <= 10; step++) {
            send(home, start, MotionEvent.ACTION_MOVE, x + across * step / 10, y);
        }
        send(home, start, MotionEvent.ACTION_UP, x + across, y);
    }

    private static void send(ActivityScenario<HomeActivity> home, long down, int action,
            float x, float y) {
        home.onActivity(activity -> {
            // Straight to the widget's frame, with its own coordinates, as its parents would pass them.
            View frame = ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
            int[] corner = new int[2];
            frame.getLocationInWindow(corner);
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    x - corner[0], y - corner[1], 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            frame.dispatchTouchEvent(event);
            event.recycle();
        });
    }

    private AppWidgetProviderInfo firstWidgetWithoutSetup() {
        for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(context).getInstalledProviders()) {
            boolean forHome =
                    (info.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0;
            if (forHome && info.configure == null) {
                return info;
            }
        }
        return null;
    }

    /**
     * The command that lets this app bind widgets without Android asking. On the virtual phone
     * "cmd appwidget grantbind", with or without a user, said nothing and changed nothing. This
     * form worked when tried alongside them, so it is the only one used.
     */
    private String grantOrRevoke(String which) {
        return "appwidget " + which + " --package " + context.getPackageName() + " --user 0";
    }

    /** Runs a command as the shell user and says whether it made no complaint. */
    private static boolean run(String command) throws IOException {
        return !said(command).toLowerCase().matches("(?s).*(error|exception|unknown).*");
    }

    /** What a shell command printed. */
    private static String said(String command) throws IOException {
        ParcelFileDescriptor output = InstrumentationRegistry.getInstrumentation()
                .getUiAutomation().executeShellCommand(command);
        StringBuilder text = new StringBuilder();
        try (InputStream in = new FileInputStream(output.getFileDescriptor())) {
            byte[] buffer = new byte[512];
            for (int read = in.read(buffer); read > 0; read = in.read(buffer)) {
                text.append(new String(buffer, 0, read));
            }
        }
        return text.toString();
    }
}
