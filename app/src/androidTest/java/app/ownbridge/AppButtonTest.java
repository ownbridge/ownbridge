// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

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
            stopWhen(home, button, "on its way up", () -> button.raised() > 0 && button.raised() < 1);
            assertTrue("it did not come back as it was", down.sameAs(pictureOf(button)));
            stopWhen(home, button, "with half the water", () -> button.water() > 0 && button.water() < 1);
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
        Waits.until(home, "the bridge did not come down again", activity ->
                button.raised() == 0 && button.water() == 0);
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

    private static void press(ActivityScenario<HomeActivity> home) {
        home.onActivity(activity -> button(activity).performClick());
    }

    private static void waitFor(ActivityScenario<HomeActivity> home, float raised, float water) {
        Waits.until(home, "the bridge did not get to " + raised + " with water " + water, activity ->
                button(activity).getWidth() > 0 && button(activity).raised() == raised
                        && button(activity).water() == water);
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
