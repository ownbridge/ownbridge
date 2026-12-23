// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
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
                assertEquals(View.GONE, activity.findViewById(R.id.left_tabs).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.right_tabs).getVisibility());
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

    @Test
    public void draggedWidthIsRemembered() {
        // Start from a wide but not full width (the narrowest a drawer goes is 240 dp, 630 px on the test phone, so it has room to shrink by 200). At full width the tab sits against the screen edge, where
        // Android's own back gesture competes for the touch and this test failed now and then.
        // How a real finger fares there is a question for the phone, not this test.
        new LookStore(context).setDrawerWidth("CALENDAR", 850);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            AtomicInteger before = new AtomicInteger();
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_calendar).performClick();
                before.set(activity.findViewById(R.id.drawer).getLayoutParams().width);
            });
            // Let the tab finish sliding out with its drawer.
            // A touch put in from outside goes to the window that has focus, so wait for that too, and for the tab to stop moving on the screen.
            Waits.until(home, "the home screen never got window focus", activity -> activity.hasWindowFocus());
            Waits.settled(home, activity -> {
                int[] at = new int[2];
                activity.findViewById(R.id.tab_calendar).getLocationOnScreen(at);
                return activity.findViewById(R.id.tab_calendar).getTranslationX()
                        + "/" + activity.findViewById(R.id.drawer).getTranslationX()
                        + "/" + activity.findViewById(R.id.drawer).getWidth()
                        + "/" + at[0] + "," + at[1] + "/" + activity.hasWindowFocus();
            });

            int[] place = new int[2];
            home.onActivity(activity -> {
                View tab = activity.findViewById(R.id.tab_calendar);
                tab.getLocationOnScreen(place);
                place[0] += tab.getWidth() / 2;
                place[1] += tab.getHeight() / 2;
            });
            // Say what the screen looked like at the press, so a lost drag can be told from a tab that was not there.
            StringBuilder state = new StringBuilder();
            home.onActivity(activity -> state.append("focus=").append(activity.hasWindowFocus())
                    .append(" drawerShown=").append(activity.findViewById(R.id.drawer).getVisibility() == View.VISIBLE)
                    .append(" tabAt=").append(place[0]).append(',').append(place[1])
                    .append(" widthBefore=").append(before.get()));
            // This drawer is on the right, so a drag to the right makes it narrower.
            dragOnScreen(place[0], place[1], 200);

            home.onActivity(activity -> {
                View tab = activity.findViewById(R.id.tab_calendar);
                View drawer = activity.findViewById(R.id.drawer);
                int[] after = new int[2];
                tab.getLocationOnScreen(after);
                assertEquals("drag lost? " + state + " tabNow=" + after[0] + "," + after[1]
                        + " focusNow=" + activity.hasWindowFocus(),
                        before.get() - 200, drawer.getLayoutParams().width);
                tab.performClick();
                tab.performClick();
                assertEquals(before.get() - 200, drawer.getLayoutParams().width);
            });
        }
    }

    /** A finger on the screen itself, so Android decides which view gets it, as on a real phone. */
    private static void dragOnScreen(float x, float y, float across) {
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, x, y);
        for (int step = 1; step <= 10; step++) {
            send(down, MotionEvent.ACTION_MOVE, x + across * step / 10, y);
        }
        send(down, MotionEvent.ACTION_UP, x + across, y);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private static void send(long down, int action, float x, float y) {
        MotionEvent event =
                MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(event, true);
        event.recycle();
    }

    @Test
    public void shutTabsLeaveASliverToTapWhileADrawerIsOut() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.tab_librarian).performClick());
            // Let the tabs finish sliding.
            Waits.settled(home, activity -> activity.findViewById(R.id.tab_assistant).getTranslationX()
                    + "/" + activity.findViewById(R.id.tab_librarian).getTranslationX());
            home.onActivity(activity -> {
                View assistant = activity.findViewById(R.id.tab_assistant);
                assertTrue("a shut tab stays on screen", assistant.getVisibility() == View.VISIBLE);
                assertTrue("a shut tab is pushed toward its edge", assistant.getTranslationX() < 0);
                // A tap on the sliver swaps drawers.
                assistant.performClick();
            });
            Waits.within(home, 5000, activity ->
                    activity.findViewById(R.id.tab_assistant).getTranslationX() > 0);
            home.onActivity(activity -> assertTrue("the tapped tab is out now",
                    activity.findViewById(R.id.tab_assistant).getTranslationX() > 0));
        }
    }
}
