// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.GridView;
import android.widget.Toast;

import java.util.List;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Makes the pinned apps a drop target for a carried app. Three things happen here:
 *
 * <ul>
 * <li>Holding a carried app over the app button for half a second opens the pinned panel, so an
 * app carried from the desktop or the bottom bar can be pinned.</li>
 * <li>With the pinned panel open, the pinned places are a target. The app under the finger leaves
 * a gap and the others shuffle along as the finger moves (a preview, nothing is saved until the
 * finger lifts). Letting go slips the app in at that place, as in {@link KeyList#insertAt}. An app
 * already pinned is moved, which is how the pinned apps are put in order. Any other app is pinned
 * and stays where it was (a copy).</li>
 * <li>A panel that was opened by a carry is shut again when the finger leaves it, going back up
 * to the desktop, or when the carry ends.</li>
 * </ul>
 *
 * With no rows for pinned none of this happens.
 *
 * It sits in front of the other targets of a carry (the bottom bar, then the desktop) and passes
 * on everything that is not over the pinned places. A carry from the desktop's own icons does not
 * come through {@link PanelCarry}, so the desktop calls {@link #fingerOver},
 * {@link #fingerOverPlaces}, {@link #fingerDropped} and {@link #carryEnded} itself.
 */
final class PinnedDrop implements PanelCarry.Target {
    /** What the home screen does for this class. */
    interface Host {
        /** Whether the pinned panel is the one showing. */
        boolean pinnedOpen();

        void openPinned();

        void closePanel();

        /** The pinned apps now showing, as saved. */
        List<String> shownKeys();

        /**
         * Draws the pinned places in this order, with the app of {@code gapKey} left as an empty
         * gap. Null keys draw what is saved.
         */
        void preview(List<String> keys, String gapKey);
    }

    private static final long HOVER_MS = 500;
    /** The panel opened by a carry is faint while the finger is not over its pinned places. */
    private static final float DIMMED = 0.4f;
    /** How far above the panel the finger may go before the panel it opened shuts again. */
    private static final int LEAVE_DP = 24;

    private final Activity home;
    private final PanelCarry.Target next;
    private final PinStore store;
    private final Supplier<Set<String>> installed;
    private final IntSupplier capacity;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean hoverWaiting;
    /** True while the ring on the app button says that a carried app can be dropped on it. */
    private boolean hinting;
    /** True when this class opened the pinned panel, so it must shut it again. */
    private boolean openedByCarry;
    private boolean overPlaces;
    /** The finger is over the panel opened by the carry, anywhere on it. */
    private boolean overPanel;
    /** How see-through the panel was before the finger came over the pinned places. */
    private float alphaBefore = 1f;
    /** The place the finger last chose, or -1. */
    private int place = -1;
    private List<String> shownOrder;
    private boolean keepOpen;

    private final Runnable hoverFired;

    PinnedDrop(Activity home, PanelCarry.Target next, PinStore store,
            Supplier<Set<String>> installed, IntSupplier capacity, Host host) {
        this.home = home;
        this.next = next;
        this.store = store;
        this.installed = installed;
        this.capacity = capacity;
        this.host = host;
        // Made here, not where it is declared: it reads fields that are only set above.
        hoverFired = () -> {
            hoverWaiting = false;
            if (!host.pinnedOpen()) {
                alphaBefore = 1f;
                host.openPinned();
                openedByCarry = true;
                panel().setAlpha(DIMMED);
            }
        };
    }

    /**
     * True once, right after an app has been dropped on the pinned places while the panel was
     * already open: the panel stays, so apps can be put in order one after another.
     */
    boolean keepsPanelOpen() {
        boolean keep = keepOpen;
        keepOpen = false;
        return keep;
    }

    // ---- A carry from a list or the bottom bar -------------------------------------------

    @Override
    public void over(AppEntry app, float screenX, float screenY) {
        hover(screenX, screenY);
        boolean inside = insidePlaces(screenX, screenY);
        boolean entered = inside && !overPlaces;
        setInside(inside);
        if (inside) {
            if (entered) {
                next.left(); // The desktop's outline, the bins and the bar's outline go.
            }
            preview(app, screenX, screenY);
        } else {
            clearPreview();
            next.over(app, screenX, screenY);
        }
    }

    @Override
    public boolean dropped(AppEntry app, float screenX, float screenY) {
        if (!insidePlaces(screenX, screenY)) {
            finish();
            return next.dropped(app, screenX, screenY);
        }
        next.left();
        boolean pinned = pin(app, screenX, screenY);
        keepOpen = pinned && !openedByCarry;
        finish();
        return pinned;
    }

    @Override
    public void left() {
        finish();
        next.left();
    }

    // ---- A carry of an icon from the desktop ---------------------------------------------

    /** The finger carries this app over this point. True if it is over the pinned places. */
    boolean fingerOver(AppEntry app, float screenX, float screenY) {
        hover(screenX, screenY);
        boolean inside = insidePlaces(screenX, screenY);
        setInside(inside);
        if (inside) {
            preview(app, screenX, screenY);
        } else {
            clearPreview();
        }
        return inside;
    }

    /** Whether this point of the screen is over the pinned places, with the panel open. */
    boolean fingerOverPlaces(float screenX, float screenY) {
        return insidePlaces(screenX, screenY);
    }

    /**
     * The finger let go over the pinned places. True if the app was pinned (or put in its new
     * place); false if it was not, because the pinned places are full or the finger was elsewhere.
     */
    boolean fingerDropped(AppEntry app, float screenX, float screenY) {
        if (!insidePlaces(screenX, screenY)) {
            return false;
        }
        keepOpen = false;
        return pin(app, screenX, screenY);
    }

    /** The carry is over, however it ended. */
    void carryEnded() {
        finish();
    }

    // ---- Shared --------------------------------------------------------------------------

    /** Opens the pinned panel when the finger has been over the app button long enough. */
    private void hover(float screenX, float screenY) {
        if (capacity.getAsInt() == 0) {
            return; // The owner wants no pinned places, so there is nothing to open for a drop.
        }
        AppButton button = home.findViewById(R.id.app_button);
        boolean onButton = contains(button, screenX, screenY);
        if (!hinting && !host.pinnedOpen()) {
            hinting = true; // A carry has begun and the button can take it: show the ring at once.
            button.showDropHint(true);
        }
        if (onButton && !hoverWaiting && !host.pinnedOpen()) {
            hoverWaiting = true;
            handler.postDelayed(hoverFired, HOVER_MS);
            button.brightenDropHint(HOVER_MS);
        } else if (!onButton && hoverWaiting) {
            hoverWaiting = false;
            handler.removeCallbacks(hoverFired);
            button.dimDropHint();
        }
        if (openedByCarry) {
            View panel = panel();
            int[] at = new int[2];
            panel.getLocationOnScreen(at);
            float slack = LEAVE_DP * home.getResources().getDisplayMetrics().density;
            // Only going up past the top of the panel leaves it. Everything below the top, the
            // gap above the app button and the bar included, still counts as being on the way.
            if (screenY < at[1] - slack) {
                openedByCarry = false;
                overPlaces = false;
                overPanel = false;
                clearPreview();
                panel.setAlpha(1f);
                host.closePanel();
                button.dimDropHint();
            } else {
                overPanel = screenY >= at[1] && contains(panel, screenX, screenY);
                if (!overPlaces) {
                    panel.setAlpha(overPanel ? 1f : DIMMED); // The whole panel is in full while over it.
                }
            }
        }
    }

    private boolean insidePlaces(float screenX, float screenY) {
        GridView places = places();
        return host.pinnedOpen() && places.getVisibility() == View.VISIBLE
                && contains(places, screenX, screenY);
    }

    /** The panel shows in full while the finger is over the pinned places, and faint or gone elsewhere. */
    private void setInside(boolean inside) {
        if (inside == overPlaces) {
            return;
        }
        overPlaces = inside;
        View panel = panel();
        if (inside) {
            alphaBefore = panel.getAlpha();
            panel.setAlpha(1f);
        } else {
            panel.setAlpha(openedByCarry ? (overPanel ? 1f : DIMMED) : alphaBefore);
        }
    }

    private void preview(AppEntry app, float screenX, float screenY) {
        List<String> shown = host.shownKeys();
        int at = placeAt(screenX, screenY);
        if (at >= 0) {
            place = at;
        } else if (place < 0) {
            place = shown.size();
        }
        if (!shown.contains(app.key) && shown.size() >= capacity.getAsInt()) {
            clearPreview(); // Full: nothing to show, and dropping says so.
            return;
        }
        List<String> order = KeyList.order(shown, app.key, place);
        if (!order.equals(shownOrder)) {
            shownOrder = order;
            host.preview(order, app.key);
        }
    }

    private void clearPreview() {
        place = -1;
        if (shownOrder != null) {
            shownOrder = null;
            host.preview(null, null);
        }
    }

    /** Saves the app at the place the finger chose. False, with a word to the owner, if it is full. */
    private boolean pin(AppEntry app, float screenX, float screenY) {
        List<String> shown = host.shownKeys();
        if (!shown.contains(app.key) && shown.size() >= capacity.getAsInt()) {
            Toast.makeText(home, R.string.pinned_full, Toast.LENGTH_SHORT).show();
            return false;
        }
        int at = placeAt(screenX, screenY);
        if (at < 0) {
            at = place >= 0 ? place : shown.size();
        }
        KeyList list = store.pinned();
        if (!list.contains(app.key)) {
            list.makeRoom(installed.get());
        }
        if (!list.insertAmong(shown, app.key, at)) {
            Toast.makeText(home, R.string.pinned_full, Toast.LENGTH_SHORT).show();
            return false;
        }
        list.keepWhatFits(installed.get(), capacity.getAsInt());
        store.savePinned(list);
        return true;
    }

    /** The carry is over: stop waiting, draw what is saved, and shut a panel the carry opened. */
    private void finish() {
        hoverWaiting = false;
        handler.removeCallbacks(hoverFired);
        if (hinting) {
            hinting = false;
            AppButton button = home.findViewById(R.id.app_button);
            button.showDropHint(false);
        }
        clearPreview();
        overPlaces = false;
        overPanel = false;
        panel().setAlpha(1f);
        if (openedByCarry) {
            openedByCarry = false;
            host.closePanel();
        }
    }

    /** The pinned place under this point of the screen, or -1 between two. */
    private int placeAt(float screenX, float screenY) {
        GridView places = places();
        int[] at = new int[2];
        places.getLocationOnScreen(at);
        return places.pointToPosition(Math.round(screenX - at[0]), Math.round(screenY - at[1]));
    }

    private static boolean contains(View view, float screenX, float screenY) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return screenX >= at[0] && screenX < at[0] + view.getWidth()
                && screenY >= at[1] && screenY < at[1] + view.getHeight();
    }

    private GridView places() {
        return home.findViewById(R.id.grid);
    }

    private View panel() {
        return home.findViewById(R.id.panel);
    }
}
