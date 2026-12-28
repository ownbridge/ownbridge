// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A widget is in one place only: on the desktop or in one drawer. Each place has a history of its
 * own, so a widget carried from the desktop into a drawer is in two of them. This keeps the two in
 * step. Plain Java, so it can be tested on a computer.
 *
 * <p>Every version that takes a widget in from another place, or sends it there, says so
 * ({@link LayoutHistory.Move}). When undo or redo in one place takes a widget away, that is how a
 * widget that was moved is told from one that was added or removed. The moved one goes to the other
 * place. If that place is gone, the widget stays where it is. So a widget that is on the screen only
 * goes away when the step is the very one that added or removed it.
 */
final class OnePlace {
    /** Says in words that a widget moved, for the history of a place. */
    interface Words {
        String moved(int id, String to);
    }

    private final Map<String, LayoutHistory> all;
    private final Collection<String> shown;
    private final Words words;
    private final Set<String> changed = new LinkedHashSet<>();

    /**
     * @param all every place that has something saved
     * @param shown the places that are in use, also the drawer of a tab that is off. A widget never
     *     goes to any other.
     */
    OnePlace(Map<String, LayoutHistory> all, Collection<String> shown, Words words) {
        this.all = all;
        this.shown = shown;
        this.words = words;
    }

    /** Every widget that any version of any place still holds. Only the others may be let go. */
    static Set<Integer> heldIds(Collection<LayoutHistory> all) {
        Set<Integer> held = new LinkedHashSet<>();
        for (LayoutHistory each : all) {
            held.addAll(each.allIds());
        }
        return held;
    }

    /** The places that have a new version, or are at another one, and have to be saved. */
    Set<String> changed() {
        return changed;
    }

    /** Moves a desktop widget into a drawer, last in it and this tall. */
    void move(int id, String drawer, int heightDp) {
        LayoutHistory desktop = all.get(WidgetLayout.DESKTOP);
        LayoutHistory into = all.get(drawer);
        if (into == null || into == desktop || desktop.current().find(id) == null) {
            return;
        }
        String label = words.moved(id, drawer);
        into.commit(label, into.current().without(id).with(
                new WidgetLayout.Placement(id, drawer, WidgetLayout.clampHeight(heightDp))),
                new LayoutHistory.Move(id, WidgetLayout.DESKTOP));
        desktop.commit(label, desktop.current().without(id), new LayoutHistory.Move(id, drawer));
        changed.add(drawer);
        changed.add(WidgetLayout.DESKTOP);
    }

    /** Goes to another version of one place, by undo, redo, or a choice from the list. */
    void goTo(String place, int version) {
        LayoutHistory here = all.get(place);
        int from = here.position();
        WidgetLayout before = here.current();
        here.jumpTo(version);
        int to = here.position();
        changed.add(place);

        for (int id : here.current().ids()) { // Whatever is here now is nowhere else.
            for (String other : all.keySet()) {
                if (!other.equals(place) && all.get(other).current().find(id) != null) {
                    letGo(other, id, to < from ? -1 : 1, place);
                    noteWhereFrom(here, id, from, to, other);
                }
            }
        }
        // Read before anything is slipped in here, because that shifts the versions.
        List<LayoutHistory.Move> left = new ArrayList<>();
        for (int id : before.ids()) {
            LayoutHistory.Move move = here.current().find(id) == null && !isAnywhere(id)
                    ? moveCrossed(here, id, from, to) : null;
            if (move != null) {
                left.add(move);
            }
        }
        for (LayoutHistory.Move move : left) {
            if (shown.contains(move.elsewhere) && all.containsKey(move.elsewhere)
                    && !move.elsewhere.equals(place)) {
                takeIn(move.elsewhere, move.id, to < from ? -1 : 1, place, before.find(move.id));
            } else {
                WidgetLayout.Placement stays = before.find(move.id);
                here.keepIn(move.id, to < from ? -1 : 1, layout -> with(layout, stays));
            }
        }
    }

    /**
     * Redoing an old "Added" can take a widget out of a drawer it was carried to since. The version
     * then says so, and pressing undo puts the widget back in that drawer.
     */
    private static void noteWhereFrom(LayoutHistory here, int id, int from, int to, String other) {
        int step = to < from ? -1 : 1;
        for (int i = to; i != from; i -= step) {
            if (here.at(i - step).find(id) == null) {
                here.noteMove(Math.max(i, i - step), new LayoutHistory.Move(id, other));
                return;
            }
        }
    }

    private boolean isAnywhere(int id) {
        for (LayoutHistory each : all.values()) {
            if (each.current().find(id) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The move by which a widget last left, on the way from one version to another. Null if it left
     * because the owner had added it (and that was undone) or removed it (and that was redone).
     */
    private static LayoutHistory.Move moveCrossed(LayoutHistory here, int id, int from, int to) {
        int step = to < from ? -1 : 1;
        for (int i = to - step; i != from - step; i -= step) {
            if (here.at(i + step).find(id) == null && here.at(i).find(id) != null) {
                LayoutHistory.Move move = here.moveAt(Math.max(i, i + step));
                return move != null && move.id == id ? move : null;
            }
        }
        return null;
    }

    /** By a step the same way if that changes nothing else, or else as a new version. */
    private void letGo(String other, int id, int step, String goesTo) {
        LayoutHistory history = all.get(other);
        WidgetLayout next = history.at(history.position() + step);
        if (next != null && next.format().equals(history.current().without(id).format())) {
            history.jumpTo(history.position() + step);
        } else {
            history.slipIn(words.moved(id, goesTo), new LayoutHistory.Move(id, goesTo),
                    layout -> layout.without(id));
        }
        changed.add(other);
    }

    /** The other half of {@link #letGo}. The widget gets the place it had there, if that is known. */
    private void takeIn(String other, int id, int step, String comesFrom, WidgetLayout.Placement was) {
        LayoutHistory history = all.get(other);
        changed.add(other);
        WidgetLayout next = history.at(history.position() + step);
        if (next != null && next.find(id) != null
                && next.without(id).format().equals(history.current().format())) {
            history.jumpTo(history.position() + step);
            return;
        }
        WidgetLayout.Placement had = lastPlaceOf(history, id);
        WidgetLayout.Placement comes = had != null ? had
                : new WidgetLayout.Placement(id, other, was.heightDp);
        history.slipIn(words.moved(id, other), new LayoutHistory.Move(id, comesFrom),
                layout -> with(layout, comes));
    }

    private static WidgetLayout.Placement lastPlaceOf(LayoutHistory history, int id) {
        for (int i = history.labels().size() - 1; i >= 0; i--) {
            WidgetLayout.Placement had = history.at(i).find(id);
            if (had != null) {
                return had;
            }
        }
        return null;
    }

    private static WidgetLayout with(WidgetLayout layout, WidgetLayout.Placement added) {
        return layout.find(added.id) != null ? layout : layout.with(added);
    }
}
