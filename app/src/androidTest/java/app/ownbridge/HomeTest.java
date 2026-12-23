// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.GridView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs on a virtual phone: the list of apps, and the two presses of the app button. */
@RunWith(AndroidJUnit4.class)
public class HomeTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void listsOtherAppsButNotItself() {
        List<AppEntry> apps = new AppList(context).load();
        assertFalse(apps.isEmpty());
        for (AppEntry app : apps) {
            assertFalse(app.component.getPackageName().equals(context.getPackageName()));
        }
    }

    @Test
    public void searchShowsOnlyMatches() {
        List<AppEntry> apps = new AppList(context).load();
        String name = apps.get(0).label;
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            AtomicInteger shown = new AtomicInteger();
            home.onActivity(activity -> {
                activity.findViewById(R.id.app_button).performClick();
                ((android.widget.EditText) activity.findViewById(R.id.search)).setText(name);
            });
            for (int tries = 0; tries < 50 && shown.get() == 0; tries++) {
                SystemClock.sleep(200);
                home.onActivity(activity ->
                        shown.set(((GridView) activity.findViewById(R.id.grid)).getAdapter().getCount()));
            }
            assertTrue(shown.get() >= 1 && shown.get() < apps.size());
        }
    }

    @Test
    public void thirdPressCloses() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                for (int press = 0; press < 3; press++) {
                    activity.findViewById(R.id.app_button).performClick();
                }
                assertEquals(View.GONE, activity.findViewById(R.id.panel).getVisibility());
            });
        }
    }

    @Test
    public void secondPressShowsEveryApp() {
        int installed = new AppList(context).load().size();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            AtomicInteger shown = new AtomicInteger();
            home.onActivity(activity -> {
                activity.findViewById(R.id.app_button).performClick();
                activity.findViewById(R.id.app_button).performClick();
            });
            // The list is read in the background, so give it time.
            for (int tries = 0; tries < 50 && shown.get() != installed; tries++) {
                SystemClock.sleep(200);
                home.onActivity(activity ->
                        shown.set(((GridView) activity.findViewById(R.id.grid)).getAdapter().getCount()));
            }
            assertEquals(installed, shown.get());
            home.onActivity(activity -> {
                activity.onBackPressed();
                assertTrue(activity.findViewById(R.id.panel).getVisibility() == View.GONE);
            });
        }
    }

    @Test
    public void tabOpensItsDrawerAndBackShutsIt() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_librarian).performClick();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.drawer).getVisibility());
                TextView title = activity.findViewById(R.id.drawer_title);
                assertEquals("Librarian", title.getText().toString());
                activity.onBackPressed();
                assertEquals(View.GONE, activity.findViewById(R.id.drawer).getVisibility());
            });
        }
    }

    @Test
    public void openingTheAppsShutsTheDrawer() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_assistant).performClick();
                activity.findViewById(R.id.app_button).performClick();
                assertEquals(View.GONE, activity.findViewById(R.id.drawer).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.root).getVisibility());
                assertEquals("the bar makes way", View.GONE,
                        activity.findViewById(R.id.floating_bar).getVisibility());
                activity.findViewById(R.id.panel_close).performClick();
                assertEquals(View.GONE, activity.findViewById(R.id.panel).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.floating_bar).getVisibility());
            });
        }
    }

    @Test
    public void mostUsedLeavesOutPinnedAndBarApps() {
        List<AppEntry> apps = new AppList(context).load();
        String pinnedKey = apps.get(0).key;
        String barKey = apps.get(1).key;
        String otherKey = apps.get(2).key;
        PinStore store = new PinStore(context);
        KeyList pinned = KeyList.parse(pinnedKey, PinStore.PINNED_LIMIT);
        BarPlaces bar = BarPlaces.parse(barKey);
        store.savePinned(pinned);
        store.saveBar(bar);
        Usage usage = Usage.parse("");
        for (String key : new String[] {pinnedKey, barKey, otherKey}) {
            usage.opened(key, System.currentTimeMillis());
        }
        store.saveUsage(usage);

        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            AtomicInteger shown = new AtomicInteger();
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            for (int tries = 0; tries < 50 && shown.get() == 0; tries++) {
                SystemClock.sleep(200);
                home.onActivity(activity -> shown.set(
                        ((GridView) activity.findViewById(R.id.most_used)).getAdapter().getCount()));
            }
            assertEquals(1, shown.get());
            home.onActivity(activity -> {
                GridView used = activity.findViewById(R.id.most_used);
                assertEquals(otherKey, ((AppEntry) used.getAdapter().getItem(0)).key);
            });
        } finally {
            store.savePinned(KeyList.parse("", PinStore.PINNED_LIMIT));
            store.saveUsage(Usage.parse(""));
        }
    }

    /** Android's own patterns for some regions, not ones made up for a test on a computer. */
    @Test
    public void theDateFollowsThePhonesRegion() {
        java.util.Date day = new java.util.GregorianCalendar(2026, 11, 23).getTime();
        String[][] wanted = {{"en-GB", "Wed, 23 Dec '26"}, {"en-NL", "Wed, 23 Dec '26"},
                {"nl-NL", "wo 23 dec '26"}, {"en-US", "Wed, Dec 23 '26"}, {"zh-CN", "2026年12月23日周三"},
                {"pt-BR", "qua., 23 de dez. de 2026"}};
        java.util.Locale before = java.util.Locale.getDefault();
        try {
            for (String[] each : wanted) {
                java.util.Locale region = java.util.Locale.forLanguageTag(each[0]);
                String pattern = ShortDate.shorten(
                        android.text.format.DateFormat.getBestDateTimePattern(region, ShortDate.PARTS));
                // The clock on the screen writes its text with this same Android class.
                java.util.Locale.setDefault(region);
                assertEquals(each[0] + " with " + pattern, each[1],
                        android.text.format.DateFormat.format(pattern, day).toString()
                                .replace("dec.", "dec"));
            }
        } finally {
            java.util.Locale.setDefault(before);
        }
    }
}
