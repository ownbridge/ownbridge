// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** An ordered list of app keys with a size limit. Plain Java, so it can be tested on a computer. */
final class KeyList {
    private final List<String> keys = new ArrayList<>();
    private final int limit;

    private KeyList(int limit) {
        this.limit = limit;
    }

    static KeyList parse(String saved, int limit) {
        KeyList list = new KeyList(limit);
        for (String key : saved.split("\n")) {
            if (!key.isEmpty()) {
                list.add(key);
            }
        }
        return list;
    }

    String format() {
        return String.join("\n", keys);
    }

    List<String> keys() {
        return new ArrayList<>(keys);
    }

    boolean contains(String key) {
        return keys.contains(key);
    }

    /** False when the list is full. Adding a key that is already there changes nothing. */
    boolean add(String key) {
        if (keys.contains(key)) {
            return true;
        }
        if (keys.size() >= limit) {
            return false;
        }
        keys.add(key);
        return true;
    }

    void remove(String key) {
        keys.remove(key);
    }

    /**
     * Puts the key at this place in the list and shifts the others along, like a card slipped into
     * a hand. A key already in the list is moved. A new one is added, which is refused (false) when
     * the list is full. A place past the end puts it last, and one before the start puts it first.
     */
    boolean insertAt(String key, int place) {
        if (!keys.contains(key) && keys.size() >= limit) {
            return false;
        }
        List<String> next = order(keys, key, place);
        keys.clear();
        keys.addAll(next);
        return true;
    }

    /**
     * Like {@link #insertAt}, but the place counts in the keys on screen (shown), not in the whole
     * list. The list can hold more than is shown: apps that are not on the phone right now. The
     * shown keys take the new order and the others follow in their own order, so the key lands where
     * the finger put it. False, and nothing changes, when it would not fit.
     */
    boolean insertAmong(List<String> shown, String key, int place) {
        List<String> next = order(shown, key, place);
        for (String other : keys) {
            if (!next.contains(other)) {
                next.add(other);
            }
        }
        if (next.size() > limit) {
            return false;
        }
        keys.clear();
        keys.addAll(next);
        return true;
    }

    /**
     * The order these keys would be in with this key put at this place, shifting the others. The
     * keys given are left as they are, so this can draw a preview while a finger still carries the
     * app. The key may be one of them (it moves) or a new one (it is slipped in).
     */
    static List<String> order(List<String> keys, String key, int place) {
        List<String> next = new ArrayList<>(keys);
        next.remove(key);
        next.add(Math.max(0, Math.min(next.size(), place)), key);
        return next;
    }

    /**
     * When the list is full, drops the last app that is not on the phone, so that nothing the owner
     * cannot see takes up the room. Until then such an app keeps its place, because it may be back: it is
     * being updated, or it is still to be installed on a phone that got its layout from a file.
     */
    void makeRoom(Collection<String> installed) {
        for (int i = keys.size() - 1; i >= 0 && keys.size() >= limit; i--) {
            if (!installed.contains(keys.get(i))) {
                keys.remove(i);
            }
        }
    }

    /**
     * Keeps no more keys than there are places. Apps on the phone come first, in their own order. An app
     * that is not on the phone keeps its place only if one is left, because the owner cannot see it.
     * True if anything went.
     */
    boolean keepWhatFits(Collection<String> installed, int places) {
        int placesLeft = Math.max(0, places - countOf(installed));
        int placesForSeen = places;
        List<String> kept = new ArrayList<>();
        for (String key : keys) {
            if (installed.contains(key) ? placesForSeen-- > 0 : placesLeft-- > 0) {
                kept.add(key);
            }
        }
        boolean changed = kept.size() < keys.size();
        keys.clear();
        keys.addAll(kept);
        return changed;
    }

    /** How many of these are on the phone. */
    int countOf(Collection<String> installed) {
        int count = 0;
        for (String key : keys) {
            count += installed.contains(key) ? 1 : 0;
        }
        return count;
    }
}
