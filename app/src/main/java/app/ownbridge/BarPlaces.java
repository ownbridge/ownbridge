// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The bottom bar: a fixed number of places, each holding an app or nothing. Taking an app out
 * leaves its place empty, so the others never slide along. Plain Java, so it can be tested on a
 * computer.
 *
 * Saved as {@code places} on the first line, then one line per place, empty for an empty place.
 * The first builds saved a compact list of keys instead; that is read as places 1, 2, 3 and 4 in
 * order, which is where they were drawn.
 */
final class BarPlaces {
    static final int PLACES = 4;
    private static final String MARK = "places";

    private final String[] keys = new String[PLACES];

    static BarPlaces parse(String saved) {
        BarPlaces bar = new BarPlaces();
        String[] lines = saved.split("\n", -1);
        if (lines.length > 0 && lines[0].equals(MARK)) {
            for (int i = 0; i < PLACES && i + 1 < lines.length; i++) {
                bar.keys[i] = lines[i + 1].isEmpty() ? null : lines[i + 1];
            }
        } else {
            for (String key : lines) {
                if (!key.isEmpty()) {
                    bar.add(key);
                }
            }
        }
        bar.removeRepeats();
        return bar;
    }

    String format() {
        StringBuilder text = new StringBuilder(MARK);
        for (String key : keys) {
            text.append('\n').append(key == null ? "" : key);
        }
        return text.toString();
    }

    /** The app in this place, or null if it is empty. */
    String at(int place) {
        return place >= 0 && place < PLACES ? keys[place] : null;
    }

    /** Where this app is, or -1. */
    int placeOf(String key) {
        for (int i = 0; i < PLACES; i++) {
            if (key.equals(keys[i])) {
                return i;
            }
        }
        return -1;
    }

    boolean contains(String key) {
        return placeOf(key) >= 0;
    }

    /** The apps in the bar, in the order of their places, leaving out empty places. */
    List<String> keys() {
        List<String> found = new ArrayList<>();
        for (String key : keys) {
            if (key != null) {
                found.add(key);
            }
        }
        return found;
    }

    /**
     * Puts the app in the first empty place, or else in the first that holds an app that is not on the
     * phone, which looks empty to the owner. False when every place is taken.
     */
    boolean add(String key, Collection<String> installed) {
        if (add(key)) {
            return true;
        }
        for (int i = 0; i < PLACES; i++) {
            if (!installed.contains(keys[i])) {
                keys[i] = key;
                return true;
            }
        }
        return false;
    }

    /** Puts the app in the first empty place. False when every place is taken. */
    boolean add(String key) {
        if (contains(key)) {
            return true;
        }
        for (int i = 0; i < PLACES; i++) {
            if (keys[i] == null) {
                keys[i] = key;
                return true;
            }
        }
        return false;
    }

    /** Empties the place the app is in. The others stay where they are. */
    void remove(String key) {
        int place = placeOf(key);
        if (place >= 0) {
            keys[place] = null;
        }
    }

    /**
     * An app is dropped on a place. If the app is already in the bar, it and whatever is in that
     * place swap (an empty place just takes it, and leaves the old one empty). If it is not, it
     * takes the place, and an app that was there leaves the bar. False if there is no such place.
     */
    boolean drop(String key, int place) {
        if (place < 0 || place >= PLACES) {
            return false;
        }
        int from = placeOf(key);
        if (from == place) {
            return true;
        }
        if (from >= 0) {
            keys[from] = keys[place];
        }
        keys[place] = key;
        return true;
    }

    private void removeRepeats() {
        for (int i = 0; i < PLACES; i++) {
            for (int j = i + 1; j < PLACES; j++) {
                if (keys[i] != null && keys[i].equals(keys[j])) {
                    keys[j] = null;
                }
            }
        }
    }
}
