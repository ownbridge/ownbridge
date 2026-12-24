// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

/** Runs on a virtual phone: loading a layout file, undoing it, and files that must not be loaded. */
@RunWith(AndroidJUnit4.class)
public class LayoutLoadTest {
    private static final LayoutFile.Cells SPOT = new LayoutFile.Cells(1, 2, 2, 2);
    private static final LayoutFile.Part NOT_HERE =
            new LayoutFile.Part(LayoutFile.MAIN, "com.nobody.made/com.nobody.made.Clock");

    private final Instrumentation phone = InstrumentationRegistry.getInstrumentation();
    private final Context context = phone.getTargetContext();
    private final File source = new File(context.getCacheDir(), "layout to load.txt");

    @Before
    @After
    public void startAndEndWithNothingSaved() {
        for (String each : new String[] {"look", "pins", "widgets", LayoutSwap.SAVED}) {
            context.getSharedPreferences(each, Context.MODE_PRIVATE).edit().clear().commit();
        }
        source.delete();
        LayoutSwap.madeHere = false;
        LayoutFileActivity.reading = null;
        LayoutFileActivity.preview = null;
        LayoutFileActivity.loadOutcome = "";
    }

    private AppEntry anApp() {
        List<AppEntry> apps = new AppList(context).load();
        Assume.assumeFalse("The virtual phone has no apps", apps.isEmpty());
        return apps.get(0);
    }

    private LayoutSwap swap() {
        return new LayoutSwap(context);
    }

    /** A layout with a setting, an app under another name, a tab, and a widget that is not on this phone. */
    private LayoutFile aLayout(AppEntry app) {
        LayoutFile file = new LayoutFile();
        file.saved = "a good day";
        file.settings.put("columns", "7");
        file.settings.put("theme", "1");
        LayoutFile.Part part = new Profiles(context).partOf(app.key);
        file.pinned.add(part);
        file.names.put(part, "Not its name” is safe");
        file.hidden.add(new LayoutFile.Part(LayoutFile.MAIN, "com.nobody.made/com.nobody.made.Main"));
        file.tabs.add(new TabBook.Own("T3", "Fishing", "FISH"));
        file.order.add("T3");
        file.widgets.add(new LayoutFile.Widget(WidgetLayout.DESKTOP, 120, SPOT, NOT_HERE, "Their clock"));
        return file;
    }

    private void waitForLoaded(ActivityScenario<HomeActivity> home) {
        Waits.until(home, "the home screen did not settle on the loaded layout", activity -> swap().canUndo());
    }

    // ---- The page ------------------------------------------------------------------------

    @Test
    public void thePageShowsWhatIsInTheFileAndOnlyThenLoadsIt() throws Exception {
        AppEntry app = anApp();
        Files.write(source.toPath(), aLayout(app).format());
        new LookStore(context).setColumns(5);
        try (ActivityScenario<LayoutFileActivity> page = ActivityScenario.launch(LayoutFileActivity.class)) {
            String words = readThroughThePage(page);
            assertTrue(words, words.contains("gets the name “Not its name' is safe”"));
            assertTrue(words, words.contains(app.originalLabel));
            assertFalse("the file spoke for itself: " + words, words.contains("a good day"));
            assertTrue(words, words.contains(app.component.getPackageName()));
            assertTrue("an app that is hidden and not here", words.contains("com.nobody.made"));
            assertEquals("reading changes nothing", 5, new LookStore(context).columns());
            assertFalse(swap().isUnderWay());

            // The home screen is not really opened here: the test only looks whether it is asked for.
            Instrumentation.ActivityMonitor home = phone.addMonitor(HomeActivity.class.getName(), null, true);
            try {
                page.onActivity(activity -> activity.findViewById(R.id.layout_load_yes).performClick());
                assertTrue("the load was not written down", swap().isWaiting());
                assertEquals("the home screen makes the change", 5, new LookStore(context).columns());
                assertEquals("the home screen was not opened", 1, home.getHits());
            } finally {
                phone.removeMonitor(home);
            }
        }
    }

    @Test
    public void aDamagedFileIsRefusedAndChangesNothing() throws Exception {
        byte[] bytes = aLayout(anApp()).format();
        bytes[bytes.length / 2] ^= 1;
        Files.write(source.toPath(), bytes);
        new LookStore(context).setColumns(5);
        try (ActivityScenario<LayoutFileActivity> page = ActivityScenario.launch(LayoutFileActivity.class)) {
            String words = readThroughThePage(page);
            assertTrue(words, words.contains(context.getString(R.string.layout_refused_damaged)));
            page.onActivity(activity -> assertNull(activity.findViewById(R.id.layout_load_yes)));
        }
        assertEquals(5, new LookStore(context).columns());
        assertFalse(swap().isUnderWay());
    }

    /** Taps the row, answers in the place of Android's own screen, and gives back what the page then says. */
    private String readThroughThePage(ActivityScenario<LayoutFileActivity> page) throws Exception {
        IntentFilter asked = new IntentFilter(Intent.ACTION_OPEN_DOCUMENT);
        asked.addCategory(Intent.CATEGORY_OPENABLE);
        asked.addDataType("*/*");
        Instrumentation.ActivityMonitor files = phone.addMonitor(asked, new Instrumentation.ActivityResult(
                Activity.RESULT_OK, new Intent().setData(Uri.fromFile(source))), true);
        try {
            page.onActivity(activity -> {
                View load = rowOf(activity, R.string.layout_load);
                assertNotNull(load);
                load.performClick();
            });
            long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
            boolean[] done = new boolean[1];
            while (!done[0] && SystemClock.uptimeMillis() < end) {
                SystemClock.sleep(50);
                page.onActivity(activity -> done[0] = LayoutFileActivity.reading == null
                        && (LayoutFileActivity.preview != null || !LayoutFileActivity.loadOutcome.isEmpty()));
            }
            assertTrue("the file was not read in time", done[0]);
            String[] words = new String[1];
            page.onActivity(activity -> words[0] = LayoutSaveTest.wordsIn(
                    activity.findViewById(R.id.layout_file_content)));
            return words[0];
        } finally {
            phone.removeMonitor(files);
        }
    }

    private View rowOf(LayoutFileActivity page, int title) {
        ViewGroup rows = page.findViewById(R.id.layout_file_content);
        for (int i = 0; i < rows.getChildCount(); i++) {
            if (LayoutSaveTest.wordsIn(rows.getChildAt(i)).startsWith(context.getString(title))) {
                return rows.getChildAt(i);
            }
        }
        return null;
    }

    // ---- The home screen -----------------------------------------------------------------

    /** As on a new phone: nothing is saved, and the first thing home does is put the file in place. */
    @Test
    public void onAFreshInstallTheLayoutComesBackFromTheFile() {
        AppEntry app = anApp();
        assertTrue(new LayoutLoader(context).load(aLayout(app), 1));
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitForLoaded(home);
            home.onActivity(activity -> {
                assertEquals(7, new LookStore(activity).columns());
                assertEquals("home is drawn in the colours of the file", activity.getColor(R.color.art_light),
                        activity.getColor(R.color.art_ground));
                assertEquals(Collections.singletonList(app.key), new PinStore(activity).pinned().keys());
                assertEquals("Fishing", new TabStore(activity, new LookStore(activity)).book().own().get(0).name);
                assertEquals("the bar of the file is empty, so it is not filled as on the first day", 0,
                        new PinStore(activity).bar().keys().size());
                String tile = LayoutSaveTest.wordsIn(Waits.firstOnDesktop(activity));
                assertTrue(tile, tile.contains("Their clock"));
            });
        }
    }

    /** Home is still there behind settings, with the old layout in memory. None of that may be saved again. */
    @Test
    public void aHomeScreenThatWasAlreadyThereTakesOnTheLayoutAndUndoGivesTheOldOneBack() {
        AppEntry app = anApp();
        new LookStore(context).setColumns(5);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.widgetDesk().commitDesktop("before", WidgetLayout.empty()
                    .with(WidgetLayout.Placement.app(app.key).withCells(0, 0, 1, 1))));
            home.moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
            assertTrue(new LayoutLoader(context).load(aLayout(app), 1));
            home.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            waitForLoaded(home);
            home.onActivity(activity -> {
                assertEquals(7, new LookStore(activity).columns());
                assertNull(activity.widgetDesk().desktopLayout().findApp(app.key));
                assertEquals(1, activity.widgetDesk().widgetCount(WidgetLayout.DESKTOP));
                assertFalse("undo on the desktop does not reach the old layout",
                        activity.widgetDesk().canUndo(WidgetLayout.DESKTOP));
            });

            home.moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
            assertTrue(swap().undo());
            home.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            Waits.until(home, "the undo did not come to its end", activity -> !swap().isUnderWay());
            home.onActivity(activity -> {
                assertEquals(5, new LookStore(activity).columns());
                assertNotNull(activity.widgetDesk().desktopLayout().findApp(app.key));
                assertTrue("the history of the desktop is back too",
                        activity.widgetDesk().canUndo(WidgetLayout.DESKTOP));
            });
            assertFalse(swap().canUndo());
        }
    }

    /** The way an owner goes: home, settings, the page, yes, and back to a home that was out of sight. */
    @Test
    public void yesOnThePageBringsUpHomeWithTheNewLayout() throws Exception {
        LayoutFile file = aLayout(anApp());
        new LookStore(context).setColumns(5);
        Instrumentation.ActivityMonitor pages =
                phone.addMonitor(LayoutFileActivity.class.getName(), null, false);
        boolean[] outOfSight = new boolean[1];
        ActivityLifecycleCallback watch = (activity, stage) ->
                outOfSight[0] |= activity instanceof HomeActivity && stage == Stage.STOPPED;
        phone.runOnMainSync(() -> ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(watch));
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                LayoutFileActivity.preview = new LayoutLoader.Preview(file, "looked at");
                activity.startActivity(new Intent(activity, LayoutFileActivity.class));
            });
            Activity page = pages.waitForActivityWithTimeout(Waits.LONG_MS);
            assertNotNull("the page did not open", page);
            long stopBy = SystemClock.uptimeMillis() + Waits.LONG_MS;
            while (!outOfSight[0] && SystemClock.uptimeMillis() < stopBy) {
                SystemClock.sleep(50);
                phone.waitForIdleSync();
            }
            assertTrue("home was not out of sight", outOfSight[0]);
            phone.runOnMainSync(() -> page.findViewById(R.id.layout_load_yes).performClick());
            long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
            while (!swap().canUndo() && SystemClock.uptimeMillis() < end) {
                SystemClock.sleep(50);
            }
            assertTrue("home did not put the layout in place", swap().canUndo());
            assertEquals(7, new LookStore(context).columns());
            assertTrue("the page is gone", page.isDestroyed() || page.isFinishing());
        } finally {
            phone.runOnMainSync(() ->
                    ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(watch));
            phone.removeMonitor(pages);
        }
    }

    @Test
    public void afterTwoCrashesTheOldLayoutIsBack() {
        new LookStore(context).setColumns(5);
        assertTrue(new LayoutLoader(context).load(aLayout(anApp()), 1));
        for (int i = 0; i < 2; i++) {
            swap().finish();
            assertEquals(7, new LookStore(context).columns());
            LayoutSwap.madeHere = false; // What a crash does.
        }
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> assertEquals(5, new LookStore(activity).columns()));
        }
        assertFalse(swap().isUnderWay());
    }

    /** With a real widget of the virtual phone. The right to bind stands in for the owner's yes. */
    @Test
    public void aTileBecomesTheWidgetInTheSameSpotAndAWidgetThatIsHereIsUsedAgain() throws Exception {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        AppWidgetProviderInfo simple = manager.getInstalledProviders().stream()
                .filter(each -> each.configure == null).findFirst().orElse(null);
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        LayoutFile file = new LayoutFile();
        file.widgets.add(new LayoutFile.Widget(WidgetLayout.DESKTOP, 120, SPOT,
                new LayoutFile.Part(LayoutFile.MAIN, simple.provider.flattenToString()), "A name to mislead"));
        assertTrue(new LayoutLoader(context).load(file, 1));
        LayoutSaveTest.shell("appwidget grantbind --package " + context.getPackageName() + " --user 0");
        int[] made = new int[1];
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitForLoaded(home);
            home.onActivity(activity -> {
                String tile = LayoutSaveTest.wordsIn(Waits.firstOnDesktop(activity));
                assertTrue(tile, tile.contains(simple.loadLabel(activity.getPackageManager())));
                assertFalse("the app's own name counts, not the file's", tile.contains("mislead"));
                WidgetLayout.Placement placed = activity.widgetDesk().desktopLayout().all().get(0);
                assertTrue(WidgetStore.isTile(placed.id));
                activity.widgetDesk().setUp(placed);
            });
            Waits.until(home, "the widget did not take the place of the tile", activity ->
                    activity.widgetDesk().desktopLayout().all().get(0).id > 0);
            home.onActivity(activity -> {
                assertEquals(1, activity.widgetDesk().desktopLayout().all().size());
                WidgetLayout.Placement placed = activity.widgetDesk().desktopLayout().all().get(0);
                made[0] = placed.id;
                assertEquals(1, placed.col);
                assertEquals(2, placed.row);
                assertEquals(2, placed.cols);
            });

            // The same file again. Now the widget is on this phone, so there is nothing to set up.
            home.moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
            assertTrue(new LayoutLoader(context).load(file, 2));
            home.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            Waits.until(home, "the second load did not settle",
                    activity -> swap().canUndo() && swap().loadedAt() == 2);
            home.onActivity(activity -> assertEquals(made[0],
                    activity.widgetDesk().desktopLayout().all().get(0).id));

            // Taken off and forgotten by the desktop. Undo of the load can still bring it back, so Android
            // must not get it.
            home.onActivity(activity -> {
                WidgetDesk desk = activity.widgetDesk();
                desk.commitDesktop("off", WidgetLayout.empty());
                for (int i = 0; i < LayoutHistory.MAX_VERSIONS + 2; i++) {
                    desk.commitDesktop("change " + i, desk.desktopLayout()
                            .with(WidgetLayout.Placement.app("not.there/" + i + "#0")));
                }
                assertNotNull("given back to Android too early", manager.getAppWidgetInfo(made[0]));
            });
        } finally {
            LayoutSaveTest.shell("appwidget revokebind --package " + context.getPackageName() + " --user 0");
            new AppWidgetHost(context, WidgetDesk.HOST_ID).deleteAppWidgetId(made[0]);
        }
    }
}
