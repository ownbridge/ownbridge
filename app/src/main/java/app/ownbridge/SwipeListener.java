// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

/** Reports swipes up and down, taps and long presses on a view. */
final class SwipeListener implements View.OnTouchListener {
    interface Gestures {
        void up();

        void down();

        default void tap() {
        }

        default void longPress() {
        }
    }

    private final GestureDetector detector;
    private final boolean consume;

    /** Consume is false for a view that must still handle its own touches, such as a list. */
    SwipeListener(Context context, boolean consume, Gestures gestures) {
        this.consume = consume;
        float shortest = 48 * context.getResources().getDisplayMetrics().density;
        detector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent from, MotionEvent to, float speedX, float speedY) {
                if (from == null) {
                    return false;
                }
                float rise = from.getY() - to.getY();
                if (Math.abs(rise) < shortest || Math.abs(rise) < Math.abs(from.getX() - to.getX())) {
                    return false;
                }
                if (rise > 0) {
                    gestures.up();
                } else {
                    gestures.down();
                }
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent event) {
                gestures.tap();
                return true;
            }

            @Override
            public void onLongPress(MotionEvent event) {
                gestures.longPress();
            }
        });
        detector.setIsLongpressEnabled(consume);
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        detector.onTouchEvent(event);
        return consume;
    }
}
