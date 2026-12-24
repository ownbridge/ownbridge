// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.widget.Button;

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
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private int pressed;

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

    private int pressesAfter(int down, int up) {
        pressed = 0;
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Button button = new Button(context);
            button.layout(0, 0, 100, 100);
            button.setOnClickListener(view -> pressed++);
            CoveredTaps.guard(button);
            tap(button, down, up);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync(); // A click is posted.
        return pressed;
    }

    @Test
    public void anOpenTouchPressesAndACoveredOneDoesNot() {
        int covered = MotionEvent.FLAG_WINDOW_IS_OBSCURED;
        assertEquals("a normal tap", 1, pressesAfter(0, 0));
        assertEquals("covered all along", 0, pressesAfter(covered, covered));
        assertEquals("covered as the finger lands", 0, pressesAfter(covered, 0));
        assertEquals("covered as the finger lifts", 0, pressesAfter(0, covered));
    }
}
