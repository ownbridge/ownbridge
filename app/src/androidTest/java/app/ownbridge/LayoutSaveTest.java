// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.app.Instrumentation;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Runs on a virtual phone: what goes in a layout file, and saving it to where the owner chose. */
@RunWith(AndroidJUnit4.class)
public class LayoutSaveTest {
    /** Saved with the look, but not one of the plain settings: the tabs have lines of their own. */
    private static final Set<String> NOT_PLAIN = new HashSet<>(Collections.singletonList(LookStore.BAR_ORDER));

    private final Instrumentation phone = InstrumentationRegistry.getInstrumentation();
    private final Context context = phone.getTargetContext();
    private final File target = new File(context.getCacheDir(), "layout test.txt");

    @Before
    @After
    public void startAndEndWithNothingSaved() {
        for (String each : new String[] {"look", "pins", "widgets", LayoutSwap.SAVED}) {
            context.getSharedPreferences(each, Context.MODE_PRIVATE).edit().clear().commit();
        }
        target.delete();
        LayoutFileActivity.outcome = "";
        LayoutFileActivity.saving = null;
    }

    private LayoutFile gathered() throws LayoutFile.Refused {
        LayoutFile file = LayoutFile.parse(new LayoutSaver(context).gather("today").file.format());
        assertEquals("a load would leave something out", 0, file.skipped);
        return file;
    }

    /** Sets every setting there is. One that was added later and forgotten here fails this test. */
    @Test
    public void everySettingOfTheLookGoesInTheFile() throws Exception {
        LookStore look = new LookStore(context);
        for (Method each : LookStore.class.getDeclaredMethods()) {
            if (!each.getName().startsWith("set")) {
                continue;
            }
            Object[] values = new Object[each.getParameterCount()];
            for (int i = 0; i < values.length; i++) {
                Class<?> type = each.getParameterTypes()[i];
                if (type == int.class) {
                    values[i] = 1; // Brought inside its limits by the setting itself.
                } else if (type == boolean.class) {
                    values[i] = true;
                } else if (type == float.class) {
                    values[i] = 0.3f;
                } else if (type == String.class) {
                    values[i] = LookStore.MENU_HIDE;
                } else if (type == BarPlan.Edge.class) {
                    values[i] = BarPlan.Edge.BOTTOM;
                } else {
                    fail("this test does not know how to use " + each);
                }
            }
            each.setAccessible(true);
            each.invoke(look, values);
        }
        Set<String> inPhone = new HashSet<>(
                context.getSharedPreferences("look", Context.MODE_PRIVATE).getAll().keySet());
        assertTrue("the settings were not set: " + inPhone, inPhone.size() > 15);
        inPhone.removeAll(NOT_PLAIN);
        assertEquals(inPhone, gathered().settings.keySet());
    }

    @Test
    public void anIconSizeOfTheFirstBuildsIsSavedAsAPercentage() throws Exception {
        context.getSharedPreferences("look", Context.MODE_PRIVATE).edit().putInt("iconSize", 2).commit();
        assertEquals("120", gathered().settings.get("iconPercent"));
    }

    @Test
    public void appsNamesTabsAndIconsAreInTheFileAndWhatYouOpenIsNot() throws Exception {
        List<AppEntry> apps = new AppList(context).load();
        Assume.assumeTrue("The virtual phone has too few apps", apps.size() >= 4);
        PinStore pins = new PinStore(context);
        pins.savePinned(KeyList.parse(apps.get(0).key + "\ncom.gone/.App#0", PinStore.PINNED_LIMIT));
        BarPlaces bar = BarPlaces.parse("places\n\n" + apps.get(1).key + "\n\n");
        pins.saveBar(bar);
        pins.saveHidden(KeyList.parse(apps.get(2).key + "\ncom.work/.App#99", Integer.MAX_VALUE));
        AppNames names = pins.names();
        names.set(apps.get(0).key, "Mine");
        pins.saveNames(names);
        Usage usage = pins.usage();
        usage.opened(apps.get(3).key, 1);
        pins.saveUsage(usage);
        TabStore tabs = new TabStore(context, new LookStore(context));
        TabBook book = tabs.book();
        book.remove("HEALTH");
        book.add("Fishing", "FISH", id -> false);
        tabs.save(book, null);
        new WidgetStore(context).saveHistories(Collections.singletonMap(WidgetLayout.DESKTOP,
                LayoutHistory.startingWith(WidgetLayout.empty()
                        .with(WidgetLayout.Placement.app(apps.get(3).key).withCells(2, 1, 1, 1)))));

        LayoutSaver.Gathered all = new LayoutSaver(context).gather("today");
        LayoutFile file = LayoutFile.parse(all.file.format());

        assertEquals("an app that is not on the phone now keeps its pin", 2, file.pinned.size());
        assertEquals(apps.get(0).component.flattenToString(), file.pinned.get(0).component);
        assertEquals(LayoutFile.MAIN, file.pinned.get(0).profile);
        assertEquals(Collections.singleton(1), file.bar.keySet());
        assertEquals("an app of a profile that is gone cannot be named", 1, file.hidden.size());
        assertEquals(1, all.leftOut);
        assertEquals("Mine", file.names.get(file.pinned.get(0)));
        assertEquals(5, file.tabs.size());
        assertTrue(file.tabs.stream().noneMatch(each -> each.id.equals("HEALTH")));
        assertEquals("Fishing", file.tabs.get(4).name);
        assertEquals("also the one that is off", 9, file.order.size());
        assertEquals(Collections.singletonList("NOTEPAD"), file.off);
        assertEquals(1, file.icons.size());
        assertEquals(2, file.icons.get(0).cells.col);
        pins.saveUsage(Usage.parse(""));
        assertArrayEquals("the file says something of which apps are opened", all.file.format(),
                new LayoutSaver(context).gather("today").file.format());
    }

    /** With a real widget of the virtual phone, in a drawer. One whose app is gone is left out. */
    @Test
    public void aWidgetIsSavedByItsAppAndPlaceAndNotByItsNumber() throws Exception {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        AppWidgetProviderInfo simple = manager.getInstalledProviders().stream()
                .filter(each -> each.configure == null).findFirst().orElse(null);
        Assume.assumeNotNull("The virtual phone has no widget that needs no setup", simple);
        AppWidgetHost host = new AppWidgetHost(context, WidgetDesk.HOST_ID);
        int id = host.allocateAppWidgetId();
        shell("appwidget grantbind --package " + context.getPackageName() + " --user 0");
        try {
            Assume.assumeTrue("Could not bind", manager.bindAppWidgetIdIfAllowed(id, simple.provider));
            new WidgetStore(context).saveHistories(Collections.singletonMap("MUSIC",
                    LayoutHistory.startingWith(WidgetLayout.empty()
                            .with(new WidgetLayout.Placement(id, "MUSIC", 200))
                            .with(new WidgetLayout.Placement(987654, "MUSIC", 100)))));
            LayoutSaver.Gathered all = new LayoutSaver(context).gather("today");
            LayoutFile file = LayoutFile.parse(all.file.format());
            assertEquals(1, file.widgets.size());
            assertEquals("MUSIC", file.widgets.get(0).place);
            assertEquals(200, file.widgets.get(0).heightDp);
            assertEquals(simple.provider.flattenToString(), file.widgets.get(0).provider.component);
            assertFalse(file.widgets.get(0).label.isEmpty());
            assertEquals(1, all.leftOut);
        } finally {
            host.deleteAppWidgetId(id);
            shell("appwidget revokebind --package " + context.getPackageName() + " --user 0");
        }
    }

    /** The page from end to end. The test answers in the place of Android's own screen. */
    @Test
    public void thePageSavesAWholeFileOverALongerOne() throws Exception {
        Files.write(target.toPath(), new byte[200_000]); // What is left of this must not stay.
        new LookStore(context).setColumns(7);
        String words = saveThroughThePage(Uri.fromFile(target));
        assertEquals("7", LayoutFile.parse(Files.readAllBytes(target.toPath())).settings.get("columns"));
        assertTrue(words, words.contains("Saved and checked"));
    }

    @Test
    public void thePageSaysSoWhenItCouldNotSave() throws Exception {
        String words = saveThroughThePage(Uri.parse("content://app.ownbridge.nobody/here"));
        assertTrue(words, words.contains("Not saved"));
    }

    private String saveThroughThePage(Uri answer) throws Exception {
        IntentFilter asked = new IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
        asked.addCategory(Intent.CATEGORY_OPENABLE);
        asked.addDataType("text/plain");
        Instrumentation.ActivityMonitor files = phone.addMonitor(asked,
                new Instrumentation.ActivityResult(Activity.RESULT_OK, new Intent().setData(answer)), true);
        try (ActivityScenario<LayoutFileActivity> page = ActivityScenario.launch(LayoutFileActivity.class)) {
            String[] row = new String[1];
            page.onActivity(activity -> {
                View save = saveRow(activity);
                assertNotNull(save);
                row[0] = wordsIn(save);
                save.performClick();
            });
            String before = row[0];
            String saving = context.getString(R.string.layout_saving);
            long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
            while ((row[0].equals(before) || row[0].contains(saving)) && SystemClock.uptimeMillis() < end) {
                SystemClock.sleep(50);
                page.onActivity(activity -> row[0] = wordsIn(saveRow(activity)));
            }
            assertEquals("Android was not asked where", 1, files.getHits());
            return row[0];
        } finally {
            phone.removeMonitor(files);
        }
    }

    private View saveRow(LayoutFileActivity page) {
        ViewGroup rows = page.findViewById(R.id.layout_file_content);
        for (int i = 0; i < rows.getChildCount(); i++) {
            if (wordsIn(rows.getChildAt(i)).startsWith(context.getString(R.string.layout_save))) {
                return rows.getChildAt(i);
            }
        }
        return null;
    }

    static String wordsIn(View view) {
        if (view instanceof TextView) {
            return ((TextView) view).getText().toString();
        }
        StringBuilder words = new StringBuilder();
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                words.append(wordsIn(((ViewGroup) view).getChildAt(i))).append(' ');
            }
        }
        return words.toString();
    }

    static void shell(String command) throws IOException {
        try (ParcelFileDescriptor said = InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
                java.io.InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(said)) {
            while (in.read() >= 0) {
                continue; // Until the command is done.
            }
        }
    }
}
