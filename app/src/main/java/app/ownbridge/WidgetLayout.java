// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which widgets (and, on the desktop, which app icons) are placed where. Never changed once made:
 * every change gives a new layout, so an older one can be kept as a version. Plain Java, so it can
 * be tested on a computer.
 *
 * In a drawer a widget can be any height between {@link #MIN_HEIGHT_DP} and
 * {@link #MAX_HEIGHT_DP}, in steps of {@link #SNAP_DP}, and the owner sets it by dragging the
 * border of the widget. On the desktop a widget or icon sits on a grid of cells instead: a column,
 * a row, and how many cells wide and tall it is. {@link DesktopPlan} works out the cells.
 */
final class WidgetLayout {
    /** The place for widgets on the wallpaper. Any other place is the name of a drawer. */
    static final String DESKTOP = "desktop";

    static final int MIN_HEIGHT_DP = 60;
    static final int MAX_HEIGHT_DP = 640;
    /** A dragged height snaps to a multiple of this, so versions are not told apart by a pixel. */
    static final int SNAP_DP = 4;
    /** A new widget starts at least this tall, even if it says it can be smaller. */
    static final int START_MIN_DP = 80;

    /**
     * One widget or app icon in one place. A widget has the id Android gave it. An app icon has id
     * 0 and the app's key, and only ever sits on the desktop.
     *
     * The cells are used on the desktop only. A row of -1 means "not placed yet", and 0 cells wide
     * or tall means "not chosen yet". Both are filled in when the desktop is drawn.
     */
    static final class Placement {
        final int id;
        final String place;
        final int heightDp;
        final String appKey;
        final int col;
        final int row;
        final int cols;
        final int rows;

        /** A widget with no cells yet: how every widget was saved before the desktop grid. */
        Placement(int id, String place, int heightDp) {
            this(id, place, heightDp, "", -1, -1, 0, 0);
        }

        Placement(int id, String place, int heightDp, String appKey, int col, int row, int cols,
                int rows) {
            this.id = id;
            this.place = place;
            this.heightDp = heightDp;
            this.appKey = appKey;
            this.col = col;
            this.row = row;
            this.cols = cols;
            this.rows = rows;
        }

        /** An app icon on the desktop, not placed on a cell yet. */
        static Placement app(String appKey) {
            return new Placement(0, DESKTOP, START_MIN_DP, appKey, -1, -1, 1, 1);
        }

        boolean isApp() {
            return !appKey.isEmpty();
        }

        /** Whether both are the same widget, or the same app. */
        boolean sameThing(Placement other) {
            return isApp() ? appKey.equals(other.appKey) : !other.isApp() && id == other.id;
        }

        Placement withCells(int newCol, int newRow, int newCols, int newRows) {
            return new Placement(id, place, heightDp, appKey, newCol, newRow, newCols, newRows);
        }

        /** The cells are only kept for things that have some, so older saved layouts stay as they were. */
        private boolean onGrid() {
            return isApp() || cols > 0 || row >= 0;
        }
    }

    private static final WidgetLayout EMPTY = new WidgetLayout(Collections.emptyList());

    private final List<Placement> items;

    private WidgetLayout(List<Placement> items) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    static WidgetLayout empty() {
        return EMPTY;
    }

    /** Reads what {@link #format} wrote. Anything that does not make sense is left out. */
    static WidgetLayout parse(String saved) {
        List<Placement> items = new ArrayList<>();
        for (String part : saved.split(";")) {
            // -1 keeps an empty last field, which is how a widget (with no app) is saved.
            String[] fields = part.split(",", -1);
            if (fields.length != 3 && fields.length != 8) {
                continue;
            }
            try {
                int height = clampHeight(Integer.parseInt(fields[2]));
                if (fields.length == 3) {
                    items.add(new Placement(Integer.parseInt(fields[0]), DrawerIds.current(fields[1]), height));
                } else {
                    items.add(new Placement(Integer.parseInt(fields[0]), DrawerIds.current(fields[1]), height,
                            fields[7], Integer.parseInt(fields[3]), Integer.parseInt(fields[4]),
                            Math.max(0, Integer.parseInt(fields[5])),
                            Math.max(0, Integer.parseInt(fields[6]))));
                }
            } catch (NumberFormatException damaged) {
                // A damaged entry must not take the others with it.
            }
        }
        return new WidgetLayout(items);
    }

    String format() {
        StringBuilder text = new StringBuilder();
        for (Placement each : items) {
            if (text.length() > 0) {
                text.append(';');
            }
            text.append(each.id).append(',').append(each.place).append(',').append(each.heightDp);
            if (each.onGrid()) {
                text.append(',').append(each.col).append(',').append(each.row)
                        .append(',').append(each.cols).append(',').append(each.rows)
                        .append(',').append(each.appKey);
            }
        }
        return text.toString();
    }

    /** The widgets in one place, in the order they were added. */
    List<Placement> in(String place) {
        List<Placement> found = new ArrayList<>();
        for (Placement each : items) {
            if (each.place.equals(place)) {
                found.add(each);
            }
        }
        return found;
    }

    /** Everything, whatever place it is in. */
    List<Placement> all() {
        return items;
    }

    /** The widget with this Android number, or null. */
    Placement find(int id) {
        for (Placement each : items) {
            if (!each.isApp() && each.id == id) {
                return each;
            }
        }
        return null;
    }

    /** The icon of this app, or null. */
    Placement findApp(String appKey) {
        for (Placement each : items) {
            if (each.isApp() && each.appKey.equals(appKey)) {
                return each;
            }
        }
        return null;
    }

    /** The numbers Android gave the widgets. An app icon has none. */
    Set<Integer> ids() {
        Set<Integer> ids = new LinkedHashSet<>();
        for (Placement each : items) {
            if (!each.isApp()) {
                ids.add(each.id);
            }
        }
        return ids;
    }

    WidgetLayout with(Placement added) {
        List<Placement> next = new ArrayList<>(items);
        next.add(added);
        return new WidgetLayout(next);
    }

    WidgetLayout without(int id) {
        List<Placement> next = new ArrayList<>(items);
        next.removeIf(each -> !each.isApp() && each.id == id);
        return new WidgetLayout(next);
    }

    WidgetLayout withoutApp(String appKey) {
        List<Placement> next = new ArrayList<>(items);
        next.removeIf(each -> each.isApp() && each.appKey.equals(appKey));
        return new WidgetLayout(next);
    }

    /** The same layout with one thing swapped for a changed copy of itself, in the same order. */
    WidgetLayout replacing(Placement before, Placement after) {
        List<Placement> next = new ArrayList<>();
        for (Placement each : items) {
            next.add(each.sameThing(before) ? after : each);
        }
        return new WidgetLayout(next);
    }

    /**
     * The same layout with this widget at another place in its own drawer's order, the others
     * shifting along. A place past the end puts it last. Other places keep their order.
     */
    WidgetLayout movedTo(int id, int index) {
        Placement mover = find(id);
        if (mover == null) {
            return this;
        }
        List<Placement> inPlace = in(mover.place);
        inPlace.removeIf(each -> each.sameThing(mover));
        inPlace.add(Math.max(0, Math.min(inPlace.size(), index)), mover);
        List<Placement> next = new ArrayList<>();
        Iterator<Placement> ordered = inPlace.iterator();
        for (Placement each : items) {
            next.add(each.place.equals(mover.place) ? ordered.next() : each);
        }
        return new WidgetLayout(next);
    }

    /** The same layout with one widget set to a height. Anything out of range is brought in. */
    WidgetLayout withHeight(int id, int heightDp) {
        List<Placement> next = new ArrayList<>();
        for (Placement each : items) {
            if (!each.isApp() && each.id == id) {
                each = new Placement(each.id, each.place, clampHeight(heightDp), each.appKey,
                        each.col, each.row, each.cols, each.rows);
            }
            next.add(each);
        }
        return new WidgetLayout(next);
    }

    /** The nearest height a widget can be set to. */
    static int clampHeight(int heightDp) {
        int snapped = Math.round(heightDp / (float) SNAP_DP) * SNAP_DP;
        return Math.max(MIN_HEIGHT_DP, Math.min(MAX_HEIGHT_DP, snapped));
    }

    /** The height a new widget starts at, given the smallest height it says it works at. */
    static int startHeight(int minimumDp) {
        return clampHeight(Math.max(START_MIN_DP, minimumDp));
    }
}
