// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;

/** Keeps the pinned apps, the bottom bar and the app use on the phone. */
final class PinStore {
    static final int PINNED_LIMIT = 24; // The most the settings allow: 3 rows of 8.

    private static final String PINNED = "pinned";
    private static final String BAR = "bar";
    private static final String USAGE = "usage";
    private static final String HIDDEN = "hidden";
    private static final String NAMES = "names";

    private final SharedPreferences saved;

    PinStore(Context context) {
        saved = context.getSharedPreferences("pins", Context.MODE_PRIVATE);
    }

    KeyList pinned() {
        return KeyList.parse(saved.getString(PINNED, ""), PINNED_LIMIT);
    }

    BarPlaces bar() {
        return BarPlaces.parse(saved.getString(BAR, ""));
    }

    /** Apps left out of the drawer. Search still finds them. */
    KeyList hidden() {
        return KeyList.parse(saved.getString(HIDDEN, ""), Integer.MAX_VALUE);
    }

    void saveHidden(KeyList list) {
        saved.edit().putString(HIDDEN, list.format()).apply();
    }

    /** The names the owner gave to apps. */
    AppNames names() {
        return AppNames.parse(saved.getString(NAMES, ""));
    }

    void saveNames(AppNames names) {
        saved.edit().putString(NAMES, names.format()).apply();
    }

    Usage usage() {
        return Usage.parse(saved.getString(USAGE, ""));
    }

    void saveUsage(Usage usage) {
        saved.edit().putString(USAGE, usage.format()).apply();
    }

    /** True once the bottom bar has been filled or changed, even if it is now empty. */
    boolean hasBar() {
        return saved.contains(BAR);
    }

    void savePinned(KeyList list) {
        saved.edit().putString(PINNED, list.format()).apply();
    }

    void saveBar(BarPlaces bar) {
        saved.edit().putString(BAR, bar.format()).apply();
    }
}
