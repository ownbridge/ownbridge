// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/**
 * Turns a layout file into what this phone would save for it. The file replaces the layout, the two
 * are not mixed: a setting that is not in the file goes back to its standard. Plain Java, so it can be
 * tested on a computer. {@link LayoutSwap} puts it in place.
 *
 * <p>An app that is not on this phone keeps its place, because it may still be installing. An app of a
 * profile that this phone does not have (a work profile, mostly) is left out and counted.
 */
final class LayoutNext {
    /** A widget that is on this phone now, in the layout or in the history of a place. */
    static final class OnPhone {
        final WidgetLayout.Placement placed;
        final LayoutFile.Part provider;
        /** In the layout as it is now, and not only in an older version. */
        final boolean showing;

        OnPhone(WidgetLayout.Placement placed, LayoutFile.Part provider, boolean showing) {
            this.placed = placed;
            this.provider = provider;
            this.showing = showing;
        }

        /** How well this fits a widget of the same app in the file. More is better. */
        private int fits(LayoutFile.Widget wanted) {
            boolean samePlace = placed.place.equals(wanted.place);
            boolean sameSpot = samePlace && placed.col == wanted.cells.col && placed.row == wanted.cells.row
                    && placed.heightDp == wanted.heightDp;
            return (showing ? 4 : 0) + (sameSpot ? 2 : 0) + (samePlace ? 1 : 0);
        }
    }

    final Map<String, Object> look = new HashMap<>();
    final Map<String, Object> pins = new HashMap<>();
    final Map<String, Object> widgets = new HashMap<>();
    /** Apps and widgets of a profile that this phone does not have. */
    int leftOut;
    /** Widgets that are not on this phone, so the owner has to set them up. */
    int tiles;

    private final LayoutFile file;
    private final ToLongFunction<String> profileNumber;

    /**
     * @param lookNow what is saved for the look now, for what older builds left there
     * @param profileNumber this phone's number for a profile, or -1
     * @param onPhone the widgets there are, which are used again
     * @param freeId a number below zero. It and every lower one are not in use
     */
    LayoutNext(LayoutFile file, Map<String, ?> lookNow, ToLongFunction<String> profileNumber,
            List<OnPhone> onPhone, int freeId) {
        this.file = file;
        this.profileNumber = profileNumber;
        makeLook(lookNow);
        makePins();
        makeWidgets(match(onPhone), freeId);
    }

    private void makeLook(Map<String, ?> lookNow) {
        look.putAll(lookNow);
        Predicate<String> replaced = key -> LookSettings.ALL.containsKey(key) || TabStore.isForTabs(key)
                || key.equals(LookStore.BAR_ORDER) || key.equals(LookStore.OLD_ICON_SIZE);
        look.keySet().removeIf(replaced);
        file.settings.forEach((name, text) -> look.put(name, LookSettings.ALL.get(name).read(text)));
        TabStore.write(look, file.tabs, file.off);
        look.put(LookStore.BAR_ORDER, String.join(",", file.order));
    }

    /** How many of its pins will not fit once this layout is in use. Those that are left out do not count. */
    int pinsTooMany() {
        int pinned = KeyList.parse((String) pins.get(PinStore.PINNED), PinStore.PINNED_LIMIT).keys().size();
        return Math.max(0, pinned - pinnedPlaces());
    }

    private int pinnedPlaces() {
        Object rows = look.get("pinnedRows");
        Object columns = look.get("columns");
        return GridPlan.capacity(rows == null ? GridPlan.STANDARD_ROWS : (Integer) rows,
                columns == null ? LookStore.STANDARD_COLUMNS : (Integer) columns);
    }

    private void makePins() {
        KeyList pinned = KeyList.parse("", PinStore.PINNED_LIMIT);
        for (LayoutFile.Part each : file.pinned) {
            String key = keyOf(each);
            if (key != null) {
                pinned.add(key);
            }
        }
        pins.put(PinStore.PINNED, pinned.format());
        BarPlaces bar = BarPlaces.parse("");
        file.bar.forEach((place, app) -> {
            String key = keyOf(app);
            if (key != null) {
                bar.drop(key, place);
            }
        });
        pins.put(PinStore.BAR, bar.format());
        KeyList hidden = KeyList.parse("", Integer.MAX_VALUE);
        for (LayoutFile.Part each : file.hidden) {
            String key = keyOf(each);
            if (key != null) {
                hidden.add(key);
            }
        }
        pins.put(PinStore.HIDDEN, hidden.format());
        AppNames names = AppNames.parse("");
        file.names.forEach((app, name) -> {
            String key = keyOf(app);
            if (key != null) {
                names.set(key, name);
            }
        });
        pins.put(PinStore.NAMES, names.format());
    }

    /** The key of an app on this phone. Null, and counted, if its profile is not here. */
    private String keyOf(LayoutFile.Part app) {
        long profile = profileNumber.applyAsLong(app.profile);
        if (profile < 0) {
            leftOut++;
            return null;
        }
        return AppEntry.keyOf(app.component, profile);
    }

    /**
     * Which widget of this phone goes where. The best fits are given out first, so that of two clocks
     * each stays in its own spot. Every widget is used once.
     */
    private Map<LayoutFile.Widget, Integer> match(List<OnPhone> onPhone) {
        Map<LayoutFile.Widget, Integer> chosen = new LinkedHashMap<>();
        List<OnPhone> free = new ArrayList<>(onPhone);
        for (int fit = 7; fit >= 0; fit--) {
            for (LayoutFile.Widget wanted : file.widgets) {
                if (chosen.containsKey(wanted)) {
                    continue;
                }
                for (OnPhone each : free) {
                    if (each.provider.equals(wanted.provider) && each.fits(wanted) == fit) {
                        chosen.put(wanted, each.placed.id);
                        // The same widget can be in several versions of several places.
                        free.removeIf(other -> other.placed.id == each.placed.id);
                        break;
                    }
                }
            }
        }
        return chosen;
    }

    private void makeWidgets(Map<LayoutFile.Widget, Integer> chosen, int freeId) {
        Map<String, WidgetLayout> places = new LinkedHashMap<>();
        places.put(WidgetLayout.DESKTOP, WidgetLayout.empty());
        int nextId = freeId;
        for (LayoutFile.Widget each : file.widgets) {
            Integer id = chosen.get(each);
            if (id == null) {
                long profile = profileNumber.applyAsLong(each.provider.profile);
                if (profile < 0) {
                    leftOut++;
                    continue;
                }
                id = nextId--;
                tiles++;
                WidgetStore.write(widgets, id,
                        new WidgetStore.Tile(profile, each.provider.component, each.label));
            }
            add(places, new WidgetLayout.Placement(id, each.place, each.heightDp, "",
                    each.cells.col, each.cells.row, each.cells.cols, each.cells.rows));
        }
        for (LayoutFile.Icon each : file.icons) {
            String key = keyOf(each.app);
            if (key != null) {
                add(places, WidgetLayout.Placement.app(key).withCells(each.cells.col, each.cells.row, 1, 1));
            }
        }
        places.forEach((place, layout) -> WidgetStore.write(widgets, place, layout));
    }

    private static void add(Map<String, WidgetLayout> places, WidgetLayout.Placement added) {
        places.put(added.place, places.getOrDefault(added.place, WidgetLayout.empty()).with(added));
    }
}
