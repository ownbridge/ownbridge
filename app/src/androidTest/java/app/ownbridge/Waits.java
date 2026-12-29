// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;

import java.util.function.Function;

/**
 * Waiting in the tests on the virtual phone. A test waits for something to be true, never for a
 * time to pass: a fixed pause is too short on a busy phone and wastes time on a quiet one, which
 * is how a touch test comes to fail one run in four. The polling pause here only says how often
 * to look.
 */
final class Waits {
    /** What a test waits for. */
    interface Condition {
        boolean holds(HomeActivity activity);
    }

    /** How long a wait lasts before the test gives up and says so. */
    static final long LONG_MS = 10_000;

    private static final long LOOK_EVERY_MS = 50;
    private static final long SETTLED_FOR_MS = 300;

    private Waits() {
    }

    /** True as soon as the condition holds, false if it has not within the time. */
    static boolean within(ActivityScenario<HomeActivity> home, long millis, Condition condition) {
        long end = SystemClock.uptimeMillis() + millis;
        boolean[] holds = new boolean[1];
        while (true) {
            home.onActivity(activity -> holds[0] = condition.holds(activity));
            if (holds[0]) {
                return true;
            }
            if (SystemClock.uptimeMillis() >= end) {
                return false;
            }
            SystemClock.sleep(LOOK_EVERY_MS);
        }
    }

    /** Fails the test with this message unless the condition holds within ten seconds. */
    static void until(ActivityScenario<HomeActivity> home, String message, Condition condition) {
        assertTrue(message, within(home, LONG_MS, condition));
    }

    /**
     * Waits until what {@code look} says about the screen has stayed the same for a third of a
     * second, and returns it. For a screen that moves by itself (a drawer sliding, a widget laid
     * out) and has no one thing to wait for.
     */
    static String settled(ActivityScenario<HomeActivity> home, Function<HomeActivity, String> look) {
        String[] last = new String[1];
        String[] now = new String[1];
        long end = SystemClock.uptimeMillis() + LONG_MS;
        long since = SystemClock.uptimeMillis();
        while (SystemClock.uptimeMillis() < end) {
            home.onActivity(activity -> now[0] = look.apply(activity));
            if (!now[0].equals(last[0])) {
                last[0] = now[0];
                since = SystemClock.uptimeMillis();
            } else if (SystemClock.uptimeMillis() - since >= SETTLED_FOR_MS) {
                return now[0];
            }
            SystemClock.sleep(LOOK_EVERY_MS);
        }
        fail("the screen did not settle in time: " + now[0]);
        return now[0];
    }

    /** The home screen is in front. Only then can a menu open over it. */
    static void inFront(ActivityScenario<HomeActivity> home) {
        until(home, "the home screen never got focus", HomeActivity::hasWindowFocus);
    }

    /** A line of the open drawer's menu, which is opened first if it is shut. */
    static View menuLine(HomeActivity activity, int id) {
        DrawerMenu menu = activity.tabDrawers().menu();
        if (menu.line(id) == null) {
            activity.findViewById(R.id.drawer_more).performClick();
        }
        return menu.line(id);
    }

    /** The first thing on the desktop, or null if there is nothing there. */
    static View firstOnDesktop(HomeActivity activity) {
        return ((ViewGroup) activity.findViewById(R.id.desktop_grid)).getChildAt(0);
    }

    /** True while a finger that long pressed the first thing on the desktop is still holding it. */
    static boolean firstOnDesktopIsHeld(HomeActivity activity) {
        View first = firstOnDesktop(activity);
        return first instanceof LongPressFrame && ((LongPressFrame) first).isHeld();
    }

    /** Where the first thing on the desktop is and how big, as text, for {@link #settled}. */
    static String firstOnDesktopLook(HomeActivity activity) {
        View first = firstOnDesktop(activity);
        if (first == null) {
            return "nothing";
        }
        int[] at = new int[2];
        first.getLocationOnScreen(at);
        return at[0] + "," + at[1] + " " + first.getWidth() + "x" + first.getHeight();
    }
}
