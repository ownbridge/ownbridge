// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.util.Map;
import java.util.TreeMap;

/**
 * What is written down about Quiet and clearing outside the locked store, because it must work also when that does not
 * open: whether anything may be cleared, one word for each of the two, and how much was cleared of each app. Names of apps and numbers, and nobody's words. It is
 * not in the layout file.
 */
final class QuietNotes implements QuietBook.Outside {
    private static final String SAVED = "quiet";
    private static final String MAY_CLEAR = "may.clear";
    private static final String MAY_CLEAR_BY_LISTS = "may.clear.lists";
    private static final String WRITTEN_AT = "may.clear.lists.written";
    private static final String CLEARED = "cleared.";

    private static volatile boolean stopIsNotWritten;

    private final Context app;

    QuietNotes(Context app) {
        this.app = app;
    }

    @Override
    public boolean mayClear() {
        return saved(app).getBoolean(MAY_CLEAR, false);
    }

    @Override
    public boolean write(boolean may) {
        return mayClear() == may || saved(app).edit().putBoolean(MAY_CLEAR, may).commit();
    }

    /** The same word for clearing by the owner's lists. If it is missing, nothing is cleared. */
    static boolean mayClearByLists(Context context) {
        return saved(context).getBoolean(MAY_CLEAR_BY_LISTS, false);
    }

    /** @return whether the phone really wrote it down. Either way it counts until the app stops */
    static synchronized boolean writeByLists(Context context, boolean may) {
        if (mayClearByLists(context) == may && !stopIsNotWritten) {
            return true;
        }
        boolean written = saved(context).edit().putBoolean(MAY_CLEAR_BY_LISTS, may)
                .putLong(WRITTEN_AT, SystemClock.elapsedRealtime()).commit(); // Something new, or Android writes nothing.
        stopIsNotWritten = !written && !may;
        return written;
    }

    /** The owner stopped it and the phone could not write that down, so after a restart it can go on. */
    static boolean stopIsNotWritten() {
        return stopIsNotWritten;
    }

    // ---- How much was cleared, for when the Summary cannot be read --------------------------

    static void countCleared(Context context, String app) {
        SharedPreferences saved = saved(context);
        saved.edit().putInt(CLEARED + app, saved.getInt(CLEARED + app, 0) + 1).apply();
    }

    /** By app, since the owner last saw the Summary as it should be. */
    static Map<String, Integer> cleared(Context context) {
        Map<String, Integer> found = new TreeMap<>();
        saved(context).getAll().forEach((name, many) -> {
            if (name.startsWith(CLEARED) && many instanceof Integer) {
                found.put(name.substring(CLEARED.length()), (Integer) many);
            }
        });
        return found;
    }

    static void forgetCleared(Context context) {
        SharedPreferences.Editor change = saved(context).edit();
        cleared(context).keySet().forEach(app -> change.remove(CLEARED + app));
        change.apply();
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences(SAVED, Context.MODE_PRIVATE);
    }
}
