// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.PopupWindow;

import java.util.function.BiFunction;

/**
 * A finger carrying an app from one of the lists in the panel (pinned, most used, all apps) to the
 * desktop. It starts with the long press that used to open the app menu. If the finger then moves,
 * a copy of the icon follows it, the panel fades out of the way so the desktop shows, and the cell
 * under the finger is outlined. Letting go drops the app there. If the finger lifts without having
 * moved, the app menu stays open. The menu opens with the press, so it is clear the press has
 * taken, and moving the finger closes it again.
 *
 * The list keeps handing this touch out, so it is watched from the list's own touch listener
 * ({@link #onTouch}), and the panel is only made invisible, never hidden, which would end the touch.
 */
final class PanelCarry {
    /** What the desktop does with a carried app. */
    interface Target {
        /** The finger is over this point of the screen with the app. */
        void over(AppEntry app, float screenX, float screenY);

        /** The finger let go over this point. True if the app was put there. */
        boolean dropped(AppEntry app, float screenX, float screenY);

        /** The carry ended with no drop. */
        void left();
    }

    /** What to do once a carried app has been put somewhere. */
    interface Placed {
        /**
         * The app was dropped with the finger over this point of the screen, and the target took it.
         * {@code fromBarPlace} is the place of the bottom bar it was lifted from, or -1.
         */
        void placed(AppEntry app, float screenX, float screenY, int fromBarPlace);
    }

    private static final float GHOST_SCALE = 1.15f;
    private static final int DEFAULT_ICON_DP = 48;

    private final Activity home;
    private final Target target;
    private final BiFunction<View, AppEntry, PopupWindow> showMenu;
    private final Placed placed;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int slop;
    private final float density;

    /** Where the finger went down, on the screen. Only meaningful while {@link #touching}. */
    private float downX;
    private float downY;
    private boolean touching;
    /** The app lifted by the long press, or null if none is. */
    private AppEntry app;
    /** The menu opened by the press. Carrying the app off closes it. */
    private PopupWindow menu;
    private boolean carried;
    /** The place of the bottom bar the app was lifted from, or -1 for an app from a list. */
    private int barPlace = -1;
    private java.util.function.Consumer<Boolean> carryState = on -> { };
    private ImageView ghost;
    private int ghostSize;

    /**
     * @param showMenu opens the app menu and hands it back
     * @param placed what to do after an app has been dropped somewhere that took it
     */
    PanelCarry(Activity home, Target target, BiFunction<View, AppEntry, PopupWindow> showMenu,
            Placed placed) {
        this.home = home;
        this.target = target;
        this.showMenu = showMenu;
        this.placed = placed;
        slop = ViewConfiguration.get(home).getScaledTouchSlop();
        density = home.getResources().getDisplayMetrics().density;
    }

    /** The place of the bottom bar the app being carried was lifted from, or -1. */
    int fromBarPlace() {
        return barPlace;
    }

    /** Told when a carry starts (true) and when it is over (false). */
    void onCarry(java.util.function.Consumer<Boolean> told) {
        carryState = told;
    }

    /** True while a finger is down on one of the lists. */
    boolean isTouching() {
        return touching;
    }

    /** True while an app lifted from a list is held, for the tests on the virtual phone. */
    boolean isLifted() {
        return app != null;
    }

    /** A finger went down on one of the lists. Call this for every first touch on a list. */
    void noteDown(View list, MotionEvent event) {
        int[] at = new int[2];
        list.getLocationOnScreen(at);
        downX = event.getX() + at[0];
        downY = event.getY() + at[1];
        touching = true;
    }

    /**
     * The list noticed a long press on this app. With a finger down, the app is lifted. Without one
     * (a long press asked for by an accessibility service, say) there is nothing to carry, so the
     * menu opens at once.
     */
    void lifted(View appCell, AppEntry lifted) {
        lifted(appCell, lifted, -1);
    }

    /** As {@link #lifted(View, AppEntry)}, for an app lifted from this place of the bottom bar. */
    void lifted(View appCell, AppEntry lifted, int fromBarPlace) {
        if (!touching) {
            showMenu.apply(appCell, lifted);
            return;
        }
        removeGhost();
        app = lifted;
        carried = false;
        barPlace = fromBarPlace;
        closeKeyboard(); // It would cover the pinned panel and the bar, which are drop places.
        menu = showMenu.apply(appCell, lifted);
        View icon = appCell.findViewById(R.id.icon);
        ghostSize = icon != null && icon.getWidth() > 0 ? icon.getWidth()
                : Math.round(DEFAULT_ICON_DP * density);
        ghost = new ImageView(home);
        ghost.setImageDrawable(lifted.iconCopy());
        ghost.setScaleX(GHOST_SCALE);
        ghost.setScaleY(GHOST_SCALE);
        ghost.setAlpha(0.9f);
        root().getOverlay().add(ghost);
        moveGhost(downX, downY);
    }

    /**
     * Sees every touch on a list. True while an app is lifted, when this takes the touch: the list
     * must not scroll or click while the finger carries something.
     */
    boolean onTouch(View list, MotionEvent event) {
        int action = event.getActionMasked();
        if (app == null) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touching = false;
            }
            return false;
        }
        int[] at = new int[2];
        list.getLocationOnScreen(at);
        float x = event.getX() + at[0];
        float y = event.getY() + at[1];
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                if (!carried && (Math.abs(x - downX) > slop || Math.abs(y - downY) > slop)) {
                    carried = true;
                    closeMenu();
                    panel().setAlpha(0f); // Out of the way, but still part of this touch.
                    carryState.accept(true);
                }
                if (carried) {
                    moveGhost(x, y);
                    target.over(app, x, y);
                }
                break;
            case MotionEvent.ACTION_UP:
                finish(list, event, x, y, true);
                break;
            case MotionEvent.ACTION_CANCEL:
                finish(list, event, x, y, false);
                break;
            default:
                break;
        }
        return true;
    }

    /** Drops everything: the screen is leaving, or something else took over. */
    void cancel() {
        if (app != null || ghost != null) {
            app = null;
            carried = false;
            barPlace = -1;
            touching = false;
            closeMenu();
            removeGhost();
            panel().setAlpha(1f);
            carryState.accept(false);
            target.left();
        }
    }

    private void finish(View list, MotionEvent event, float x, float y, boolean lifted) {
        AppEntry carriedApp = app;
        boolean wasCarried = carried;
        int fromBar = barPlace;
        barPlace = -1;
        app = null;
        carried = false;
        touching = false;
        removeGhost();
        panel().setAlpha(1f);
        carryState.accept(false);
        if (!lifted) {
            closeMenu(); // Android took the touch away: the menu goes with it.
        } else {
            menu = null; // Left open on purpose, for the owner to choose from.
        }
        // The list never saw the end of this touch, so it would stay pressed. Tell it it is over.
        MotionEvent over = MotionEvent.obtain(event);
        over.setAction(MotionEvent.ACTION_CANCEL);
        list.onTouchEvent(over);
        over.recycle();
        // Changing the screen now would pull things out from under a touch still being handed out.
        handler.post(() -> {
            if (!lifted) {
                target.left();
            } else if (wasCarried && target.dropped(carriedApp, x, y)) {
                placed.placed(carriedApp, x, y, fromBar);
            }
        });
    }

    /** Puts the keyboard away. The search box keeps its focus, so tapping it brings the keyboard back. */
    private void closeKeyboard() {
        home.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(
                home.getWindow().getDecorView().getWindowToken(), 0);
    }

    private void closeMenu() {
        if (menu != null) {
            menu.dismiss();
            menu = null;
        }
    }

    private void moveGhost(float screenX, float screenY) {
        int[] at = new int[2];
        root().getLocationOnScreen(at);
        int left = Math.round(screenX - at[0]) - ghostSize / 2;
        int top = Math.round(screenY - at[1]) - ghostSize / 2;
        ghost.layout(left, top, left + ghostSize, top + ghostSize);
    }

    private void removeGhost() {
        if (ghost != null) {
            root().getOverlay().remove(ghost);
            ghost = null;
        }
    }

    private ViewGroup root() {
        return home.findViewById(R.id.root);
    }

    private View panel() {
        return home.findViewById(R.id.panel);
    }
}
