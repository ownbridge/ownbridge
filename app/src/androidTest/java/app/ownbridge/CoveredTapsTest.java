// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * A touch that Android marks as covered must not press a guarded button. The mark is made here by
 * hand. Whether Android sets it when another app really covers the button is Android's side.
 */
@RunWith(AndroidJUnit4.class)
public class CoveredTapsTest {
    private volatile int pressed;

    /** Taps the middle of the button, with these marks on the finger going down and coming up. */
    private void tap(Button button, int down, int up) {
        long start = SystemClock.uptimeMillis();
        for (int step = 0; step < 2; step++) {
            MotionEvent.PointerProperties finger = new MotionEvent.PointerProperties();
            finger.toolType = MotionEvent.TOOL_TYPE_FINGER;
            MotionEvent.PointerCoords at = new MotionEvent.PointerCoords();
            at.x = 50;
            at.y = 50;
            MotionEvent event = MotionEvent.obtain(start, start + step * 20,
                    step == 0 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP, 1,
                    new MotionEvent.PointerProperties[] {finger},
                    new MotionEvent.PointerCoords[] {at}, 0, 0, 1, 1, 0, 0, 0,
                    step == 0 ? down : up);
            button.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    /** The button is on a real screen, because Android only hands out a click there. */
    private int pressesAfter(ActivityScenario<StorageActivity> page, int down, int up) {
        pressed = 0;
        Button[] button = new Button[1];
        page.onActivity(activity -> {
            button[0] = new Button(activity);
            button[0].setOnClickListener(view -> pressed++);
            CoveredTaps.guard(button[0]);
            activity.addContentView(button[0], new ViewGroup.LayoutParams(300, 300));
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync(); // It is laid out now.
        page.onActivity(activity -> tap(button[0], down, up));
        // A click is posted, and a press in a scrolling page is shown a moment later. Wait for both.
        SystemClock.sleep(300);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        page.onActivity(activity -> ((ViewGroup) button[0].getParent()).removeView(button[0]));
        return pressed;
    }

    @Test
    public void anOpenTouchPressesAndACoveredOneDoesNot() {
        int covered = MotionEvent.FLAG_WINDOW_IS_OBSCURED;
        try (ActivityScenario<StorageActivity> page =
                ActivityScenario.launch(StorageActivity.class)) {
            assertEquals("a normal tap", 1, pressesAfter(page, 0, 0));
            assertEquals("covered all along", 0, pressesAfter(page, covered, covered));
            assertEquals("covered as the finger lands", 0, pressesAfter(page, covered, 0));
            assertEquals("covered as the finger lifts", 0, pressesAfter(page, 0, covered));
        }
    }
}
