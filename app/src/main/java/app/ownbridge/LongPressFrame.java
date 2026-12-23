// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

/**
 * Holds a widget (or an icon) and notices a long press on it. A widget is another app's view and
 * takes its own touches, so a plain long-press listener would never be called. This frame watches
 * every touch on the way past, and once a long press fires it takes the rest of that touch for
 * itself.
 *
 * If a {@link Drag} is set, the finger can then carry the thing about: it hears how far the finger
 * has moved, and where it let go.
 */
final class LongPressFrame extends FrameLayout {
    /** What happens to a thing carried by a finger after a long press. */
    interface Drag {
        /** The finger is this far from where it went down, in pixels. */
        void moved(float dx, float dy);

        /** Where the finger is on the screen, in pixels. Called before {@link #moved}. */
        default void fingerAt(float screenX, float screenY) {
        }

        /** The finger lifted. {@code carried} is false if it never left the spot. */
        void dropped(float dx, float dy, boolean carried);

        /** Android took the touch away: put the thing back. */
        void cancelled();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int slop;
    private float downX;
    private float downY;
    private float rawDownX;
    private float rawDownY;
    private float dragX;
    private float dragY;
    private boolean carried;
    private boolean fired;
    /** True from the finger going down until it lifts or Android takes the touch away. */
    private boolean down;
    private boolean slopPassed;
    private Runnable onLongPress = () -> { };
    private Runnable onTap;
    private Drag drag;

    private final Runnable fire = () -> {
        fired = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (drag != null && getParent() != null) {
            // A drawer scrolls. Once a thing is lifted, the scrolling must not take its touch away.
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        onLongPress.run();
    };

    LongPressFrame(Context context) {
        super(context);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void setOnLongPress(Runnable action) {
        onLongPress = action;
    }

    /**
     * What a plain tap does. For a thing that is not a widget: a widget's own views hear the tap
     * first. Without this, a tap on this frame goes nowhere.
     */
    void setOnTap(Runnable action) {
        onTap = action;
    }

    /** Lets the finger carry this thing after a long press. */
    void setDrag(Drag listener) {
        drag = listener;
    }

    /**
     * True while a finger that has held this frame past the long press is still down. The thing
     * is being carried, or is about to be, so it must not be taken off the screen and made again.
     */
    boolean isHeld() {
        return down && fired;
    }

    /** Sees every touch, including the cancel that comes when a parent starts to scroll. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = true;
                fired = false;
                carried = false;
                slopPassed = false;
                downX = event.getX();
                downY = event.getY();
                rawDownX = event.getRawX();
                rawDownY = event.getRawY();
                handler.postDelayed(fire, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) {
                    slopPassed = true;
                    handler.removeCallbacks(fire);
                }
                if (fired && drag != null) {
                    dragX = event.getRawX() - rawDownX;
                    dragY = event.getRawY() - rawDownY;
                    carried = carried || Math.abs(dragX) > slop || Math.abs(dragY) > slop;
                    if (carried) {
                        drag.fingerAt(event.getRawX(), event.getRawY());
                        drag.moved(dragX, dragY);
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                down = false;
                handler.removeCallbacks(fire);
                if (fired && drag != null) {
                    finishDrag(event.getActionMasked() == MotionEvent.ACTION_CANCEL);
                } else if (!fired && !slopPassed && onTap != null
                        && event.getActionMasked() == MotionEvent.ACTION_UP) {
                    onTap.run();
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    /**
     * Tells the drag how it ended. The lift is seen in {@link #dispatchTouchEvent}, which is still
     * handing out the touch, and putting things back may take this very frame off the screen. So
     * that waits until Android has finished, as it does for the resize handle.
     */
    private void finishDrag(boolean cancelled) {
        Drag ending = drag;
        boolean wasCarried = carried;
        float dx = dragX;
        float dy = dragY;
        dragX = 0;
        dragY = 0;
        carried = false;
        handler.post(() -> {
            if (cancelled) {
                ending.cancelled();
            } else {
                ending.dropped(dx, dy, wasCarried);
            }
        });
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return fired;
    }

    /**
     * Takes a touch the widget did not want. Many widgets are not clickable, so without this a
     * press on one would fall through to the desktop behind and open its menu, and the long press
     * here would never see the lift or cancel that ends it. Once a long press has fired, the rest
     * of that touch ends here and the widget gets a cancel.
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        down = false;
        handler.removeCallbacks(fire);
        super.onDetachedFromWindow();
    }
}
