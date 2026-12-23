// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Reports a drag to the right or left on a view, and a plain press. It measures where the finger
 * lifts, not how fast it moved, so a slow pull works too.
 */
final class SidewaysSwipe implements View.OnTouchListener {
    private final float shortest;
    private final float still;
    private final Runnable right;
    private final Runnable left;
    private float fromX;
    private float fromY;

    SidewaysSwipe(Context context, Runnable right, Runnable left) {
        this.shortest = 32 * context.getResources().getDisplayMetrics().density;
        this.still = ViewConfiguration.get(context).getScaledTouchSlop();
        this.right = right;
        this.left = left;
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            fromX = event.getRawX();
            fromY = event.getRawY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            float across = event.getRawX() - fromX;
            float down = event.getRawY() - fromY;
            if (Math.abs(across) >= shortest && Math.abs(across) > Math.abs(down)) {
                (across > 0 ? right : left).run();
            } else if (Math.abs(across) <= still && Math.abs(down) <= still) {
                view.performClick();
            }
        }
        // A cancelled touch does nothing: Android has taken it, for example as "back".
        return true;
    }
}
