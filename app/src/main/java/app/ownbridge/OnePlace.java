// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * A widget is in one place only: on the desktop or in one drawer. Each place has a history of its
 * own, so a widget carried from the desktop into a drawer is in two of them. This keeps the two in
 * step: undoing the move on either side undoes it on both, and so does redoing it. Plain Java, so it
 * can be tested on a computer.
 *
 * <p>Widgets are only ever carried from the desktop into a drawer, and the rules here lean on that.
 */
final class OnePlace {
    private OnePlace() {
    }

    /** Every widget that any version of any place still holds. Only the others may be let go. */
    static Set<Integer> heldIds(Collection<LayoutHistory> all) {
        Set<Integer> held = new LinkedHashSet<>();
        for (LayoutHistory each : all) {
            held.addAll(each.allIds());
        }
        return held;
    }

    /** Moves a desktop widget into a drawer, last in it and this tall. Both get a new version. */
    static Set<String> move(Map<String, LayoutHistory> all, int id, String drawer, int heightDp,
            String label) {
        Set<String> changed = new LinkedHashSet<>();
        LayoutHistory desktop = all.get(WidgetLayout.DESKTOP);
        LayoutHistory into = all.get(drawer);
        if (into == null || into == desktop || desktop.current().find(id) == null) {
            return changed;
        }
        into.commit(label, into.current().without(id)
                .with(new WidgetLayout.Placement(id, drawer, WidgetLayout.clampHeight(heightDp))));
        desktop.commit(label, desktop.current().without(id));
        changed.add(drawer);
        changed.add(WidgetLayout.DESKTOP);
        return changed;
    }

    /**
     * Goes to another version of one place, by undo, redo, or a choice from the list. Returns the
     * places that changed.
     *
     * @param shown the places the owner can see. A widget never comes back in another.
     */
    static Set<String> goTo(Map<String, LayoutHistory> all, String place, int version,
            Collection<String> shown) {
        Set<String> changed = new LinkedHashSet<>();
        LayoutHistory here = all.get(place);
        boolean back = version < here.position();
        String undone = here.undoLabel();
        Set<Integer> before = here.current().ids();
        here.jumpTo(version);
        changed.add(place);
        Set<Integer> now = here.current().ids();

        for (int id : now) { // Whatever is here now is nowhere else.
            for (Map.Entry<String, LayoutHistory> other : all.entrySet()) {
                if (!other.getKey().equals(place) && other.getValue().current().find(id) != null) {
                    letGo(other.getValue(), id, back, back ? undone : here.undoLabel());
                    changed.add(other.getKey());
                }
            }
        }
        for (int id : before) {
            if (!now.contains(id) && !isAnywhere(all, id)) {
                String to = back ? backOnDesktop(all, place, id) : againInDrawer(all, place, id, shown);
                if (to != null) {
                    changed.add(to);
                }
            }
        }
        return changed;
    }

    private static boolean isAnywhere(Map<String, LayoutHistory> all, int id) {
        for (LayoutHistory each : all.values()) {
            if (each.current().find(id) != null) {
                return true;
            }
        }
        return false;
    }

    /** By a step the same way if that changes nothing else, or else as a new version. */
    private static void letGo(LayoutHistory other, int id, boolean back, String label) {
        WidgetLayout without = other.current().without(id);
        int step = other.position() + (back ? -1 : 1);
        if (same(other.at(step), without)) {
            other.jumpTo(step);
        } else {
            other.commit(label, without);
        }
    }

    /** The move into a drawer was undone in that drawer, so the widget goes back to the desktop. */
    private static String backOnDesktop(Map<String, LayoutHistory> all, String place, int id) {
        LayoutHistory desktop = all.get(WidgetLayout.DESKTOP);
        if (place.equals(WidgetLayout.DESKTOP)) {
            return null; // It was added to the desktop, and that was undone.
        }
        int step = desktop.position() - 1;
        WidgetLayout older = desktop.at(step);
        if (older != null && older.find(id) != null && same(older.without(id), desktop.current())) {
            desktop.jumpTo(step);
            return WidgetLayout.DESKTOP;
        }
        // The desktop was changed since. The widget goes back to the cells it had, as a new version.
        for (int i = desktop.labels().size() - 1; i >= 0; i--) {
            WidgetLayout.Placement had = desktop.at(i).find(id);
            if (had != null) {
                desktop.commit(all.get(place).redoLabel(), desktop.current().with(had));
                return WidgetLayout.DESKTOP;
            }
        }
        return null; // It was added in the drawer itself.
    }

    /** The move was redone on the desktop, so the widget goes into its drawer again. */
    private static String againInDrawer(Map<String, LayoutHistory> all, String place, int id,
            Collection<String> shown) {
        if (!place.equals(WidgetLayout.DESKTOP)) {
            return null;
        }
        String redone = all.get(place).undoLabel();
        for (String drawer : shown) {
            LayoutHistory history = all.get(drawer);
            if (history == null || drawer.equals(place)) {
                continue;
            }
            WidgetLayout newer = history.at(history.position() + 1);
            // The same words, so that a widget taken off by the bin is not mistaken for a moved one.
            if (newer != null && newer.find(id) != null && same(newer.without(id), history.current())
                    && history.redoLabel().equals(redone)) {
                history.jumpTo(history.position() + 1);
                return drawer;
            }
        }
        return null; // Taken off the desktop. Undo still has it.
    }

    private static boolean same(WidgetLayout one, WidgetLayout other) {
        return one != null && one.format().equals(other.format());
    }
}
