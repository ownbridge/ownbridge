// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Makes the places of the bottom bar a second drop target for a carried app, beside the desktop.
 * Everything not over the bar is passed on to the desktop. A carried app dropped on a place takes
 * it: an app already in the bar swaps with whatever was there, an app from outside replaces it
 * (see {@link BarPlaces#drop}). The place under the finger is outlined while the app is over it.
 *
 * A carry of an icon from the desktop does not come through {@link PanelCarry}, so the desktop
 * calls {@link #fingerOver}, {@link #fingerDropped} and {@link #carryEnded} itself.
 */
final class BarDrop implements PanelCarry.Target {
    private static final int OUTLINE_DP = 2;
    private static final int OUTLINE_COLOUR = 0xFFFFFFFF;

    private final PanelCarry.Target desktop;
    private final PinStore store;
    private final Supplier<Set<String>> installed;
    private final Runnable redrawBar;
    private final View[] places;
    private final float density;
    private View outlined;
    private GradientDrawable box;

    BarDrop(PanelCarry.Target desktop, PinStore store, Supplier<Set<String>> installed,
            Runnable redrawBar, View... places) {
        this.desktop = desktop;
        this.store = store;
        this.installed = installed;
        this.redrawBar = redrawBar;
        this.places = places;
        density = places[0].getResources().getDisplayMetrics().density;
    }

    /** The place of the bar under this point of the screen, or -1. */
    int placeAt(float screenX, float screenY) {
        int[] at = new int[2];
        for (int i = 0; i < places.length; i++) {
            View place = places[i];
            if (place.getWidth() == 0) {
                continue;
            }
            place.getLocationOnScreen(at);
            if (screenX >= at[0] && screenX < at[0] + place.getWidth()
                    && screenY >= at[1] && screenY < at[1] + place.getHeight()) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void over(AppEntry app, float screenX, float screenY) {
        desktop.over(app, screenX, screenY);
        int place = placeAt(screenX, screenY);
        outline(place < 0 ? null : places[place]);
    }

    @Override
    public boolean dropped(AppEntry app, float screenX, float screenY) {
        outline(null);
        int place = placeAt(screenX, screenY);
        if (place < 0) {
            return desktop.dropped(app, screenX, screenY);
        }
        desktop.left(); // Puts the outline of a desktop cell and the bins away.
        return putOnPlace(app, place);
    }

    private boolean putOnPlace(AppEntry app, int place) {
        BarPlaces bar = store.bar();
        bar.keepOnly(installed.get());
        if (!bar.drop(app.key, place)) {
            return false;
        }
        store.saveBar(bar);
        redrawBar.run();
        return true;
    }

    // ---- A carry of an icon from the desktop ---------------------------------------------

    /** The finger carries an icon over this point. Outlines the bar place under it, if there is one. */
    boolean fingerOver(float screenX, float screenY) {
        int place = placeAt(screenX, screenY);
        outline(place < 0 ? null : places[place]);
        return place >= 0;
    }

    /** The finger let go here. True if it was over a place of the bar, which then took the app. */
    boolean fingerDropped(AppEntry app, float screenX, float screenY) {
        outline(null);
        int place = placeAt(screenX, screenY);
        return place >= 0 && putOnPlace(app, place);
    }

    /** The carry is over, however it ended. */
    void carryEnded() {
        outline(null);
    }

    @Override
    public void left() {
        outline(null);
        desktop.left();
    }

    /**
     * Draws the white box over a place. It goes in the bar's overlay, not in the place's own
     * background, because an empty place is invisible and would not show it.
     */
    private void outline(View place) {
        if (place == outlined) {
            return;
        }
        if (outlined != null && box != null) {
            ((ViewGroup) outlined.getParent()).getOverlay().remove(box);
            box = null;
        }
        outlined = place;
        if (place != null) {
            box = new GradientDrawable();
            box.setCornerRadius(8 * density);
            box.setStroke(Math.round(OUTLINE_DP * density), OUTLINE_COLOUR);
            box.setBounds(place.getLeft(), place.getTop(), place.getRight(), place.getBottom());
            ((ViewGroup) place.getParent()).getOverlay().add(box);
        }
    }
}
