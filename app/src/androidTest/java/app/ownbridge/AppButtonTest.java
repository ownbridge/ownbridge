// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Runs on a virtual phone: the drawbridge on the app button goes up with the apps, and down again. */
@RunWith(AndroidJUnit4.class)
public class AppButtonTest {
    @Test
    public void theBridgeGoesUpThenComesTheWaterAndBackIsAsItWas() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitFor(home, 0, 0);
            Bitmap down = pictureOf(home);
            press(home);
            waitFor(home, 1, 0);
            Bitmap up = pictureOf(home);
            press(home);
            waitFor(home, 1, 1);
            Bitmap water = pictureOf(home);
            assertFalse("up looks like down", down.sameAs(up));
            assertFalse("the water cannot be seen", up.sameAs(water));
            home.onActivity(HomeActivity::onBackPressed);
            waitFor(home, 0, 0);
            assertTrue("it did not come back as it was", down.sameAs(pictureOf(home)));
        }
    }

    @Test
    public void aBridgeStoppedHalfwayStillComesDown() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitFor(home, 0, 0);
            Bitmap down = pictureOf(home);
            for (int pause = 20; pause <= 200; pause += 60) {
                home.onActivity(activity -> button(activity).showOpen(AppButton.ALL_APPS));
                SystemClock.sleep(pause);
                home.onActivity(activity -> button(activity).showOpen(AppButton.CLOSED));
                waitFor(home, 0, 0);
                assertTrue("it did not come back as it was", down.sameAs(pictureOf(home)));
            }
        }
    }

    private static AppButton button(HomeActivity activity) {
        return activity.findViewById(R.id.app_button);
    }

    private static void press(ActivityScenario<HomeActivity> home) {
        home.onActivity(activity -> button(activity).performClick());
    }

    private static void waitFor(ActivityScenario<HomeActivity> home, float raised, float water) {
        Waits.until(home, "the bridge did not get to " + raised + " with water " + water, activity ->
                button(activity).getWidth() > 0 && button(activity).raised() == raised
                        && button(activity).water() == water);
    }

    private static Bitmap pictureOf(ActivityScenario<HomeActivity> home) {
        Bitmap[] picture = new Bitmap[1];
        home.onActivity(activity -> {
            View button = button(activity);
            picture[0] = Bitmap.createBitmap(button.getWidth(), button.getHeight(), Bitmap.Config.ARGB_8888);
            button.draw(new Canvas(picture[0]));
        });
        return picture[0];
    }
}
