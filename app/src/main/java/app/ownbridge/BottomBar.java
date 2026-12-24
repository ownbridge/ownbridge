// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Draws the bottom bar: four fixed places for apps, with the app button in the middle. What is in
 * the places is {@link BarPlaces}, and dropping an app on one is {@link BarDrop}.
 */
final class BottomBar {
    private static final int[] PLACES = {R.id.bar_1, R.id.bar_2, R.id.bar_3, R.id.bar_4};

    private final Activity home;
    private final PinStore store;
    private final LookStore look;
    private final InstalledApps apps;
    private final Consumer<AppEntry> open;
    /** Given later, because the carry is made after the bar. */
    private PanelCarry carry;

    BottomBar(Activity home, PinStore store, LookStore look, InstalledApps apps,
            Consumer<AppEntry> open) {
        this.home = home;
        this.store = store;
        this.look = look;
        this.apps = apps;
        this.open = open;
    }

    void useCarry(PanelCarry newCarry) {
        carry = newCarry;
    }

    /** The views of the four places, from left to right. */
    View[] places() {
        View[] views = new View[PLACES.length];
        for (int i = 0; i < PLACES.length; i++) {
            views[i] = home.findViewById(PLACES[i]);
        }
        return views;
    }

    /** The icon size in the bottom bar, kept to what a place is wide (a fifth of the screen). */
    private int barIconPixels() {
        DisplayMetrics metrics = home.getResources().getDisplayMetrics();
        return IconSize.pixels(look.barIconPercent(), metrics.density, metrics.widthPixels / 5);
    }

    /** The four places either side of the app button. An empty place keeps its space. */
    void draw() {
        BarPlaces bar = store.bar();
        Map<String, AppEntry> installed = apps.byKey();
        float density = home.getResources().getDisplayMetrics().density;
        int icon = barIconPixels();
        View barView = home.findViewById(R.id.bar);
        if (barView.getLayoutParams().height != IconSize.barHeight(icon, density)) {
            barView.getLayoutParams().height = IconSize.barHeight(icon, density);
            barView.requestLayout();
        }
        spaceBar(barView, icon);
        for (int i = 0; i < PLACES.length; i++) {
            final int placeNumber = i;
            ImageView place = home.findViewById(PLACES[i]);
            place.getLayoutParams().height = IconSize.barPlaceHeight(icon, density);
            String key = bar.at(i);
            AppEntry app = key == null ? null : installed.get(key);
            if (app == null) {
                place.setVisibility(View.INVISIBLE);
                place.setOnClickListener(null);
                place.setOnLongClickListener(null);
                place.setOnTouchListener(null);
                continue;
            }
            place.setVisibility(View.VISIBLE);
            int gap = Math.max(0, (place.getLayoutParams().height - icon) / 2);
            place.setPadding(0, gap, 0, gap);
            place.setImageDrawable(app.icon);
            place.setContentDescription(app.label);
            place.setOnClickListener(view -> open.accept(app));
            // A long press lifts the app, like in the lists: carrying it moves it to another
            // place or onto the desktop, and lifting the finger without moving leaves its menu.
            place.setOnLongClickListener(view -> {
                carry.lifted(view, app, placeNumber);
                return true;
            });
            place.setOnTouchListener((view, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    carry.noteDown(view, event);
                }
                return carry.onTouch(view, event);
            });
        }
    }

    /**
     * Shares the bar's width so that the gaps are all the same: at both ends, and between the icons
     * and the app button. Each place is its icon and half a gap on either side, so there is no dead
     * space between two places for a carried app to fall into.
     */
    private void spaceBar(View barView, int icon) {
        DisplayMetrics metrics = home.getResources().getDisplayMetrics();
        int button = Math.round(AppButton.FACE_DP * metrics.density);
        int gap = IconSize.barGap(metrics.widthPixels, icon, button);
        barView.setPadding(gap / 2, 0, gap / 2, 0);
        for (int id : PLACES) {
            setWeight(home.findViewById(id), icon + gap);
        }
        setWeight(home.findViewById(R.id.app_button), button + gap);
    }

    private static void setWeight(View view, float weight) {
        LinearLayout.LayoutParams share = (LinearLayout.LayoutParams) view.getLayoutParams();
        if (share.weight != weight) {
            share.weight = weight;
            view.setLayoutParams(share);
        }
    }

    /** An app carried off the bottom bar leaves the place it was in, if it is still there. */
    void leave(AppEntry app, int place) {
        BarPlaces bar = store.bar();
        if (app.key.equals(bar.at(place))) {
            bar.remove(app.key);
            store.saveBar(bar);
            draw();
        }
    }
}
