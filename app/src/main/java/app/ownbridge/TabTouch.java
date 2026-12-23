// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Touches on one tab. A press opens or shuts its drawer, and an open tab can be dragged to make
 * its drawer wider or narrower. "Out" means away from the tab's own edge. A shut tab cannot be
 * pulled open: that swipe clashed with Android's back gesture, so a tap is the only way.
 *
 * A long press on a shut tab lifts it, and moving the finger up or down then carries it to another
 * place on its side. How is up to the {@link LongPressFrame.Drag} the actions hand out.
 */
final class TabTouch implements View.OnTouchListener {
    interface Actions {
        boolean isOpen();

        /** The open tab has been dragged this far out from where the finger went down. */
        void drag(float out);

        void letGo();

        /** A way to carry this tab up or down its side, or null when tabs cannot be moved now. */
        default LongPressFrame.Drag reorder() {
            return null;
        }
    }

    private final float still;
    private final int direction;
    private final Actions actions;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float fromX;
    private float fromY;
    private boolean dragging;
    private View pressed;
    /** The way the tab is being carried, once a long press has lifted it. */
    private LongPressFrame.Drag lifted;
    private boolean carried;
    private final Runnable lift;

    TabTouch(Context context, boolean onRight, Actions actions) {
        this.still = ViewConfiguration.get(context).getScaledTouchSlop();
        this.direction = onRight ? -1 : 1;
        this.actions = actions;
        lift = () -> {
            LongPressFrame.Drag way = actions.reorder();
            if (way != null && pressed != null) {
                lifted = way;
                pressed.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                if (pressed.getParent() != null) {
                    // The column must not take the touch from the finger that carries the tab.
                    pressed.getParent().requestDisallowInterceptTouchEvent(true);
                }
            }
        };
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        float out = (event.getRawX() - fromX) * direction;
        float down = event.getRawY() - fromY;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                fromX = event.getRawX();
                fromY = event.getRawY();
                dragging = false;
                lifted = null;
                carried = false;
                pressed = view;
                handler.postDelayed(lift, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_MOVE:
                if (lifted != null) {
                    carried = carried || Math.abs(down) > still;
                    if (carried) {
                        lifted.moved(0, down);
                    }
                    break;
                }
                if (Math.abs(out) > still || Math.abs(down) > still) {
                    handler.removeCallbacks(lift); // Moved before the long press: not a lift.
                }
                if (actions.isOpen() && (dragging || Math.abs(out) > still)) {
                    dragging = true;
                    actions.drag(out);
                }
                break;
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(lift);
                if (lifted != null) {
                    LongPressFrame.Drag way = lifted;
                    boolean wasCarried = carried;
                    lifted = null;
                    // Moving the tab in its column while this touch is still being handed out
                    // could take it from under the touch, so that waits.
                    handler.post(() -> way.dropped(0, down, wasCarried));
                } else if (dragging) {
                    actions.letGo();
                } else if (Math.abs(out) <= still && Math.abs(down) <= still) {
                    view.performClick();
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(lift);
                if (lifted != null) {
                    lifted.cancelled();
                    lifted = null;
                }
                // Android has taken the touch, for example as "back".
                if (dragging) {
                    actions.letGo();
                }
                break;
            default:
                break;
        }
        return true;
    }
}
