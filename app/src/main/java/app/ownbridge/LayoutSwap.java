// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Puts another layout in the place of this one, and keeps the old one so that it can come back.
 *
 * <p>The layout is spread over three saved files, which cannot be changed in one go. So the whole
 * change is written down first, in a file of its own: what there was and what comes. Then the home
 * screen makes the change before it draws anything ({@link #finish}). If the phone stops halfway, the
 * next start does it again from what was written down.
 *
 * <p>The change only counts as done once the home screen has been on the screen for a moment
 * ({@link #settle}). If OwnBridge stops before that twice, the third start puts the old layout back by
 * itself. So a layout that home cannot show never locks the owner out of the phone.
 *
 * <p>After a load, what there was is kept until the next load, for one undo. An undo is the same change
 * the other way round.
 */
final class LayoutSwap {
    /** What is saved for the layout, by the file it is in and its name there. */
    static final class Contents {
        final Map<String, Map<String, ?>> files = new HashMap<>();

        Contents(Map<String, ?> look, Map<String, ?> pins, Map<String, ?> widgets) {
            files.put(LOOK, look);
            files.put(PINS, pins);
            files.put(WIDGETS, widgets);
        }

        /** Every widget that any version of any place holds. */
        Set<Integer> widgetIds() {
            return idsIn(files.get(WIDGETS));
        }
    }

    /** What became of a change, for the owner. */
    enum Ended { NOTHING, LOADED, UNDONE, WENT_BACK }

    static final String SAVED = "swap";
    private static final String LOOK = "look";
    private static final String PINS = "pins";
    private static final String WIDGETS = "widgets";
    private static final String[] FILES = {LOOK, PINS, WIDGETS};
    private static final int MOST_TRIES = 2;

    private static final String STATE = "state";
    private static final String LOADING = "loading";
    private static final String UNDOING = "undoing";
    /** Nothing is under way, and there is a layout to go back to. */
    private static final String CAN_UNDO = "canUndo";
    /** The change failed, and what there was is being put back. */
    private static final String GOING_BACK = "goingBack";
    /** What there was is back by itself, and the owner has not been told yet. */
    private static final String WENT_BACK = "wentBack";
    private static final String TRIES = "tries";
    private static final String WHEN = "when";
    private static final String LET_GO = "letGo";
    private static final String BEFORE = "before/";
    private static final String NEXT = "next/";

    /** Whether this run of the app has made the change. A run that crashes takes this with it. */
    static boolean madeHere;

    private final Function<String, SharedPreferences> files;
    private final SharedPreferences saved;

    LayoutSwap(Context context) {
        this(name -> context.getSharedPreferences(name, Context.MODE_PRIVATE));
    }

    /** For the tests on a computer, which break off the change at every step. */
    LayoutSwap(Function<String, SharedPreferences> files) {
        this.files = files;
        saved = files.apply(SAVED);
    }

    private String state() {
        return saved.getString(STATE, "");
    }

    /** Whether a change is written down that did not come to its end. */
    boolean isUnderWay() {
        return state().equals(LOADING) || state().equals(UNDOING);
    }

    /** Whether the home screen has to be made again for a change that was asked for. */
    boolean isWaiting() {
        return isUnderWay() && !madeHere;
    }

    boolean canUndo() {
        return state().equals(CAN_UNDO);
    }

    /** When the layout that can be undone was loaded. */
    long loadedAt() {
        return saved.getLong(WHEN, 0);
    }

    // ---- What is saved now ---------------------------------------------------------------

    /** The layout as it is saved now. */
    Contents current() {
        return new Contents(covered(LOOK), covered(PINS), covered(WIDGETS));
    }

    private Map<String, Object> covered(String file) {
        Map<String, Object> found = new HashMap<>();
        for (Map.Entry<String, ?> each : files.apply(file).getAll().entrySet()) {
            if (isLayout(file, each.getKey())) {
                found.put(each.getKey(), each.getValue());
            }
        }
        return found;
    }

    /**
     * Which apps are opened most is not part of the layout, and neither is a widget that Android is
     * still asking about, or one that another app has just handed over.
     */
    private static boolean isLayout(String file, String key) {
        return file.equals(LOOK) || file.equals(PINS) && !key.equals(PinStore.USAGE)
                || file.equals(WIDGETS) && WidgetStore.isLayout(key);
    }

    private static Set<Integer> idsIn(Map<String, ?> widgets) {
        Set<Integer> ids = new LinkedHashSet<>();
        for (Map.Entry<String, ?> each : widgets.entrySet()) {
            if (WidgetStore.isHistory(each.getKey()) && each.getValue() instanceof String) {
                ids.addAll(LayoutHistory.parse((String) each.getValue()).allIds());
            }
        }
        return ids;
    }

    // ---- Asking for a change ---------------------------------------------------------------

    /**
     * Writes down that this layout has to come. The home screen does the rest. False if it could not be
     * saved, and then nothing has changed.
     */
    boolean load(Contents next, long now) {
        if (isUnderWay()) {
            return false;
        }
        Contents before = current();
        Set<Integer> letGo = lettingGo();
        if (canUndo()) {
            letGo.addAll(written(BEFORE).widgetIds()); // That layout can no longer come back.
        }
        letGo.removeAll(before.widgetIds());
        letGo.removeAll(next.widgetIds());
        return write(LOADING, before, next, letGo, now);
    }

    /** Writes down that the layout from before the last load has to come back. False as in {@link #load}. */
    boolean undo() {
        return canUndo() && write(UNDOING, current(), written(BEFORE), lettingGo(), loadedAt());
    }

    /** All in one go: after this, either everything is written down or nothing is. */
    private boolean write(String state, Contents before, Contents next, Set<Integer> letGo, long when) {
        Map<String, ?> old = saved.getAll();
        SharedPreferences.Editor edit = saved.edit().clear();
        put(edit, BEFORE, before);
        put(edit, NEXT, next);
        edit.putString(STATE, state).putInt(TRIES, 0).putLong(WHEN, when).putString(LET_GO, text(letGo));
        if (edit.commit()) {
            madeHere = false;
            return true;
        }
        // Android has changed it in memory all the same, so that is put back.
        SharedPreferences.Editor back = saved.edit().clear();
        old.forEach((key, value) -> put(back, key, value));
        back.commit();
        return false;
    }

    private static void put(SharedPreferences.Editor edit, String slot, Contents contents) {
        for (Map.Entry<String, Map<String, ?>> file : contents.files.entrySet()) {
            for (Map.Entry<String, ?> each : file.getValue().entrySet()) {
                put(edit, slot + file.getKey() + "/" + each.getKey(), each.getValue());
            }
        }
    }

    private static void put(SharedPreferences.Editor edit, String key, Object value) {
        if (value instanceof String) {
            edit.putString(key, (String) value);
        } else if (value instanceof Integer) {
            edit.putInt(key, (Integer) value);
        } else if (value instanceof Boolean) {
            edit.putBoolean(key, (Boolean) value);
        } else if (value instanceof Float) {
            edit.putFloat(key, (Float) value);
        } else if (value instanceof Long) {
            edit.putLong(key, (Long) value);
        } else {
            throw new IllegalStateException("Cannot keep " + key); // Better than losing it unseen.
        }
    }

    private Contents written(String slot) {
        Map<String, Map<String, Object>> files = new HashMap<>();
        for (String file : FILES) {
            files.put(file, new HashMap<>());
        }
        for (Map.Entry<String, ?> each : saved.getAll().entrySet()) {
            for (String file : FILES) {
                String start = slot + file + "/";
                if (each.getKey().startsWith(start)) {
                    files.get(file).put(each.getKey().substring(start.length()), each.getValue());
                }
            }
        }
        return new Contents(files.get(LOOK), files.get(PINS), files.get(WIDGETS));
    }

    // ---- Making the change -----------------------------------------------------------------

    /**
     * Makes the change that is written down, if there is one. The home screen calls this before it
     * reads anything that is saved, also its colours.
     */
    void finish() {
        if (!isWaiting()) {
            return;
        }
        int tries = saved.getInt(TRIES, 0);
        if (tries >= MOST_TRIES || saved.getBoolean(GOING_BACK, false)) {
            goBack();
            return;
        }
        // Counted before it is tried, or a try that crashes would not count.
        boolean counted = saved.edit().putInt(TRIES, tries + 1).commit();
        madeHere = true;
        if (!counted || !make(written(NEXT))) {
            goBack(); // No room on the phone, most likely.
        }
    }

    /** False if a part of it could not be saved. */
    private boolean make(Contents contents) {
        boolean all = true;
        for (String name : FILES) {
            SharedPreferences.Editor edit = files.apply(name).edit();
            Map<String, ?> wanted = contents.files.get(name);
            for (String key : covered(name).keySet()) {
                if (!wanted.containsKey(key)) {
                    edit.remove(key);
                }
            }
            wanted.forEach((key, value) -> put(edit, key, value));
            all &= edit.commit();
        }
        return all;
    }

    /**
     * Puts back what there was. If that cannot be saved either, it stays written down, and the next
     * start tries again. After an undo that failed, the undo can still be tried.
     */
    private void goBack() {
        madeHere = true;
        saved.edit().putBoolean(GOING_BACK, true).commit();
        if (!make(written(BEFORE))) {
            return;
        }
        if (state().equals(UNDOING)) {
            keepForUndo(written(NEXT), true);
        } else {
            saved.edit().clear().putString(LET_GO, text(lettingGo())).putBoolean(WENT_BACK, true).commit();
        }
    }

    private void keepForUndo(Contents old, boolean wentBack) {
        Set<Integer> letGo = lettingGo();
        long when = loadedAt();
        SharedPreferences.Editor edit = saved.edit().clear();
        put(edit, BEFORE, old);
        edit.putString(STATE, CAN_UNDO).putLong(WHEN, when).putString(LET_GO, text(letGo));
        if (wentBack) {
            edit.putBoolean(WENT_BACK, true);
        }
        edit.commit();
    }

    /**
     * The home screen has shown the new layout and still runs, so the change is done. Says what there
     * is to tell the owner, once.
     */
    Ended settle() {
        if (saved.contains(WENT_BACK)) {
            saved.edit().remove(WENT_BACK).commit();
            return Ended.WENT_BACK;
        }
        if (!isUnderWay() || !madeHere || saved.contains(GOING_BACK)) {
            return Ended.NOTHING;
        }
        if (state().equals(LOADING)) {
            keepForUndo(written(BEFORE), false);
            return Ended.LOADED;
        }
        Set<Integer> letGo = lettingGo();
        letGo.addAll(written(BEFORE).widgetIds());
        letGo.removeAll(current().widgetIds());
        saved.edit().clear().putString(LET_GO, text(letGo)).commit();
        return Ended.UNDONE;
    }

    // ---- Widgets ---------------------------------------------------------------------------

    /** The widgets of a layout that can still come back. Android must not get these. */
    Set<Integer> heldIds() {
        Set<Integer> ids = written(BEFORE).widgetIds();
        ids.addAll(written(NEXT).widgetIds());
        return ids;
    }

    /** The widgets that only a layout used that can no longer come back. */
    Set<Integer> lettingGo() {
        Set<Integer> ids = new LinkedHashSet<>();
        for (String each : saved.getString(LET_GO, "").split(",")) {
            if (each.matches("-?[0-9]{1,9}|[0-9]{10}")) {
                ids.add((int) Long.parseLong(each));
            }
        }
        return ids;
    }

    /** Android has them back. */
    void letGoIsDone() {
        if (saved.contains(LET_GO)) {
            saved.edit().remove(LET_GO).apply();
        }
    }

    private static String text(Set<Integer> ids) {
        StringBuilder text = new StringBuilder();
        for (int each : ids) {
            text.append(text.length() == 0 ? "" : ",").append(each);
        }
        return text.toString();
    }
}
