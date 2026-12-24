// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Keeps the widget layout, with all its versions for each place, on the phone. */
final class WidgetStore {
    /** The one shared history of earlier versions. Each place has its own now. */
    private static final String OLD_HISTORY = "history";
    private static final String HISTORY = "history.";
    private static final String ARRIVED = "arrived";
    private static final String PENDING = "pending";
    private static final String TILE = "tile.";

    /**
     * A widget that came in a layout file and is not on this phone. A grey tile keeps its place until
     * the owner sets it up. It has a number of our own, below zero, which Android never gives out.
     */
    static final class Tile {
        /** Android's number for the profile of its app. */
        final long profile;
        final String component;
        /** What the file called it. */
        final String label;

        Tile(long profile, String component, String label) {
            this.profile = profile;
            this.component = component;
            this.label = label;
        }

        private static Tile parse(String text) {
            String[] parts = text.split("\t", -1);
            return parts.length == 3 && parts[0].matches("[0-9]{1,18}")
                    ? new Tile(Long.parseLong(parts[0]), parts[1], parts[2]) : null;
        }

        private String format() {
            return profile + "\t" + component + "\t" + label;
        }
    }

    private final SharedPreferences saved;

    WidgetStore(Context context) {
        saved = context.getSharedPreferences("widgets", Context.MODE_PRIVATE);
    }

    /** Whether this place has been saved before. */
    boolean hasHistory(String place) {
        String old = oldKey(place);
        return saved.contains(HISTORY + place) || (old != null && saved.contains(old));
    }

    /**
     * A drawer renamed since its history was saved still finds it under the old key. The widgets
     * inside are read under their new names by {@link WidgetLayout#parse}.
     */
    LayoutHistory history(String place) {
        String text = saved.getString(HISTORY + place, null);
        String old = oldKey(place);
        if (text == null && old != null) {
            text = saved.getString(old, null);
        }
        return LayoutHistory.parse(text == null ? "" : text);
    }

    /** Under the current name. The old key goes, so nothing stale is left behind. */
    private static void put(SharedPreferences.Editor edit, String place, LayoutHistory history) {
        String old = oldKey(place);
        if (old != null) {
            // Removed first: in one editor the last call for a key wins, and the new key is never this one.
            edit.remove(old);
        }
        edit.putString(HISTORY + place, history.format());
    }

    /** Saves several places at once, so that a widget that moves is never saved in two, or in none. */
    void saveHistories(Map<String, LayoutHistory> changed) {
        editFor(changed).apply();
    }

    /** As {@link #saveHistories}, but waits until it is on the phone. False if it could not be saved. */
    boolean saveHistoriesNow(Map<String, LayoutHistory> changed) {
        return editFor(changed).commit();
    }

    /** Puts these in the place of the shared history of the first builds, all in one go. */
    boolean replaceOldHistory(Map<String, LayoutHistory> split) {
        return editFor(split).remove(OLD_HISTORY).commit();
    }

    private SharedPreferences.Editor editFor(Map<String, LayoutHistory> changed) {
        SharedPreferences.Editor edit = saved.edit();
        for (Map.Entry<String, LayoutHistory> each : changed.entrySet()) {
            put(edit, each.getKey(), each.getValue());
        }
        return edit;
    }

    /** Every place that has a history, also one that this build has no tab for. */
    Set<String> placesWithHistory() {
        Set<String> places = new LinkedHashSet<>();
        for (String key : saved.getAll().keySet()) {
            if (key.startsWith(HISTORY)) {
                places.add(DrawerIds.current(key.substring(HISTORY.length())));
            }
        }
        return places;
    }

    /** Lets go of what a place held. Only for a tab that will never come back. False if not saved. */
    boolean forgetHistory(String place) {
        return saved.edit().remove(HISTORY + place).commit();
    }

    /** The key an older build used for this place, or null if the place was never renamed. */
    private static String oldKey(String place) {
        String old = DrawerIds.oldName(place);
        return old == null ? null : HISTORY + old;
    }

    /** The shared history of the first widget builds, or null once it has been split up. */
    LayoutHistory oldHistory() {
        String text = saved.getString(OLD_HISTORY, null);
        return text == null ? null : LayoutHistory.parse(text);
    }

    // ---- Loading a layout file -----------------------------------------------------------

    /** Whether this is saved for the layout, and not for a widget that is still on its way. */
    static boolean isLayout(String key) {
        return isHistory(key) || key.startsWith(TILE);
    }

    static boolean isHistory(String key) {
        return key.equals(OLD_HISTORY) || key.startsWith(HISTORY);
    }

    /** One place of a loaded layout as it is saved. Its history starts here. */
    static void write(Map<String, Object> widgets, String place, WidgetLayout layout) {
        widgets.put(HISTORY + place, LayoutHistory.startingWith(layout).format());
    }

    static void write(Map<String, Object> widgets, int id, Tile tile) {
        widgets.put(TILE + id, tile.format());
    }

    static boolean isTile(int id) {
        return id < 0;
    }

    /** What belongs in the place of this tile, or null if that is not known. */
    Tile tile(int id) {
        String text = saved.getString(TILE + id, null);
        return text == null ? null : Tile.parse(text);
    }

    void forgetTile(int id) {
        saved.edit().remove(TILE + id).apply();
    }

    // ---- Widgets on their way --------------------------------------------------------------

    /** The id of a widget that was asked for but not yet placed, or 0. */
    int pending() {
        return saved.getInt(PENDING, 0);
    }

    /** Written at once, so an id is not lost if the app stops while Android asks the owner. */
    void setPending(int id) {
        saved.edit().putInt(PENDING, id).commit();
    }

    /** Adds a widget that an app asked us to pin. It is picked up when the home screen shows. */
    void addArrived(WidgetLayout.Placement placement) {
        WidgetLayout waiting = WidgetLayout.parse(saved.getString(ARRIVED, ""));
        saved.edit().putString(ARRIVED, waiting.with(placement).format()).commit();
    }

    /** The pinned widgets waiting to be placed. They stay stored until {@link #clearArrived}. */
    WidgetLayout arrived() {
        return WidgetLayout.parse(saved.getString(ARRIVED, ""));
    }

    /** Called only after the arrivals are safely in a history, so a crash in between loses none. */
    void clearArrived() {
        saved.edit().remove(ARRIVED).commit();
    }
}
