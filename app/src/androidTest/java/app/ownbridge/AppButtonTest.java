// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Runs on a virtual phone: the drawbridge on the app button goes up with the apps, and down again. */
@RunWith(AndroidJUnit4.class)
public class AppButtonTest {
    @Test
    public void theBridgeGoesHalfwayThenUprightAndBackIsAsItWas() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitFor(home, 0);
            Bitmap down = pictureOf(home);
            press(home);
            waitFor(home, 45);
            Bitmap halfway = pictureOf(home);
            press(home);
            waitFor(home, 90);
            Bitmap upright = pictureOf(home);
            assertFalse("halfway looks like down", down.sameAs(halfway));
            assertFalse("upright looks like halfway", halfway.sameAs(upright));
            int ink = inkOf(home);
            assertFalse("something stands on the road while it is closed", hasInkAboveTheRoad(down, ink));
            assertTrue("halfway it does not go up", hasInkAboveTheRoad(halfway, ink));
            assertTrue("upright it does not stand on the road", hasInkAboveTheRoad(upright, ink));
            home.onActivity(HomeActivity::onBackPressed);
            waitFor(home, 0);
            assertTrue("it did not come back as it was", down.sameAs(pictureOf(home)));
        }
    }

    /** The maintainer's rule: when the bridge is closed, its road is on the middle line of the round button. */
    @Test
    public void theClosedRoadIsOnTheMiddleLine() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            waitFor(home, 0);
            Bitmap down = pictureOf(home);
            int ink = inkOf(home);
            int first = -1;
            int last = -1;
            for (int y = 0; y < down.getHeight(); y++) {
                if (down.getPixel(down.getWidth() / 2, y) == ink) {
                    first = first < 0 ? y : first;
                    last = y;
                }
            }
            assertTrue("there is no road in the middle of the button", first >= 0);
            assertEquals("the road is not on the middle line", down.getHeight() / 2f, (first + last + 1) / 2f, 1f);
        }
    }

    /**
     * GitHub's virtual phone has Android's animations off, so this test turns them on, and slow. It uses a
     * button of its own, because home puts the real one back whenever it draws the panel of apps.
     */
    @Test
    public void aBridgeStoppedHalfwayStillComesDown() throws Exception {
        String before = Settings.Global.getString(InstrumentationRegistry.getInstrumentation().getTargetContext()
                .getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE);
        run("settings put global animator_duration_scale 5");
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.until(home, "animations stay off", activity -> ValueAnimator.areAnimatorsEnabled());
            AppButton[] made = new AppButton[1];
            home.onActivity(activity -> {
                made[0] = new AppButton(activity, null);
                made[0].layout(0, 0, 200, 200);
            });
            AppButton button = made[0];
            Bitmap down = pictureOf(button);
            stopWhen(home, button, "in its first step", () -> button.degreesUp() > 0 && button.degreesUp() < 45);
            assertTrue("it did not come back as it was", down.sameAs(pictureOf(button)));
            stopWhen(home, button, "in its second step", () -> button.degreesUp() > 45 && button.degreesUp() < 90);
            assertTrue("it did not come back as it was", down.sameAs(pictureOf(button)));
        } finally {
            run(before == null ? "settings delete global animator_duration_scale"
                    : "settings put global animator_duration_scale " + before);
        }
    }

    /**
     * Opens the bridge, turns it back the moment it is halfway, and waits until it is down. It looks again
     * every few milliseconds on the screen's own thread, because a look from the test could come too late.
     */
    private static void stopWhen(ActivityScenario<HomeActivity> home, AppButton button, String where,
            BooleanSupplier halfway) throws InterruptedException {
        CountDownLatch turned = new CountDownLatch(1);
        Handler main = new Handler(Looper.getMainLooper());
        Runnable look = new Runnable() {
            @Override
            public void run() {
                if (halfway.getAsBoolean()) {
                    button.showOpen(AppButton.CLOSED);
                    turned.countDown();
                } else {
                    main.postDelayed(this, 5);
                }
            }
        };
        main.post(() -> {
            button.showOpen(AppButton.ALL_APPS);
            look.run();
        });
        boolean seen = turned.await(Waits.LONG_MS, TimeUnit.MILLISECONDS);
        main.removeCallbacks(look);
        assertTrue("the bridge was never " + where, seen);
        Waits.until(home, "the bridge did not come down again", activity -> button.degreesUp() == 0);
    }

    /** Runs a command on the phone, and waits until it is done. */
    private static void run(String command) throws IOException {
        try (InputStream answer = new ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry
                .getInstrumentation().getUiAutomation().executeShellCommand(command))) {
            while (answer.read() >= 0) {
                // Read to the end, which is when the command is done.
            }
        }
    }

    private static AppButton button(HomeActivity activity) {
        return activity.findViewById(R.id.app_button);
    }

    private static int inkOf(ActivityScenario<HomeActivity> home) {
        int[] ink = new int[1];
        home.onActivity(activity -> ink[0] = activity.getColor(R.color.art_ink));
        return ink[0];
    }

    /** Whether there is any ink in the top 45 hundredths of the button. The closed road is below that. */
    private static boolean hasInkAboveTheRoad(Bitmap picture, int ink) {
        for (int y = 0; y < picture.getHeight() * 45 / 100; y++) {
            for (int x = 0; x < picture.getWidth(); x++) {
                if (picture.getPixel(x, y) == ink) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void press(ActivityScenario<HomeActivity> home) {
        home.onActivity(activity -> button(activity).performClick());
    }

    private static void waitFor(ActivityScenario<HomeActivity> home, float degrees) {
        Waits.until(home, "the bridge did not get to " + degrees + " degrees", activity ->
                button(activity).getWidth() > 0 && button(activity).degreesUp() == degrees);
    }

    private static Bitmap pictureOf(ActivityScenario<HomeActivity> home) {
        AppButton[] shown = new AppButton[1];
        home.onActivity(activity -> shown[0] = button(activity));
        return pictureOf(shown[0]);
    }

    private static Bitmap pictureOf(AppButton button) {
        Bitmap picture = Bitmap.createBitmap(button.getWidth(), button.getHeight(), Bitmap.Config.ARGB_8888);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> button.draw(new Canvas(picture)));
        return picture;
    }
}
