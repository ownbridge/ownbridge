// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Every version of the widget layout, with undo and redo. A new change after an undo ends the
 * redo trail, as in any editor. Only the last {@link #MAX_VERSIONS} are kept.
 *
 * Plain Java, so it can be tested on a computer.
 */
final class LayoutHistory {
    static final int MAX_VERSIONS = 20;

    /** One saved layout, and what was done to reach it. */
    static final class Version {
        final String label;
        final WidgetLayout layout;
        /** The widget this version brought in from another place or sent there, or null. */
        final Move move;

        Version(String label, WidgetLayout layout, Move move) {
            this.label = oneLine(label);
            this.layout = layout;
            this.move = move;
        }
    }

    /**
     * That a widget came from another place, or went there. Without it, a widget that came from
     * elsewhere looks the same as a new one, and one that went elsewhere as one that was removed.
     */
    static final class Move {
        /** Starts a line of its own before the version. It has no tab in it, so older builds skip it. */
        private static final String MARK = "move=";
        final int id;
        final String elsewhere;

        Move(int id, String elsewhere) {
            this.id = id;
            this.elsewhere = elsewhere;
        }

        private static Move parse(String line) {
            String[] parts = line.startsWith(MARK) ? line.substring(MARK.length()).split(",") : new String[0];
            try {
                return parts.length == 2 ? new Move(Integer.parseInt(parts[0]), parts[1]) : null;
            } catch (NumberFormatException damaged) {
                return null;
            }
        }

        private String format() {
            return MARK + id + ',' + elsewhere;
        }
    }

    private final List<Version> versions = new ArrayList<>();
    private int at;

    private LayoutHistory() {
    }

    /** A history with one version, the empty layout. */
    static LayoutHistory start() {
        LayoutHistory history = new LayoutHistory();
        history.versions.add(new Version("Start", WidgetLayout.empty(), null));
        return history;
    }

    /** A history with one version, the given layout. For places that had widgets before. */
    static LayoutHistory startingWith(WidgetLayout layout) {
        LayoutHistory history = new LayoutHistory();
        history.versions.add(new Version("Start", layout, null));
        return history;
    }

    /** Reads what {@link #format} wrote. Damaged text gives a fresh start, never a crash. */
    static LayoutHistory parse(String saved) {
        LayoutHistory history = new LayoutHistory();
        int position = 0;
        String[] lines = saved.split("\n");
        // Only the first line holds the position, so a label may start with anything it likes.
        if (lines.length > 0 && lines[0].startsWith("at=")) {
            try {
                position = Integer.parseInt(lines[0].substring(3));
            } catch (NumberFormatException damaged) {
                position = 0;
            }
        }
        Move move = null;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].contains("\t")) {
                String[] parts = lines[i].split("\t", 2);
                history.versions.add(new Version(parts[0], WidgetLayout.parse(parts[1]), move));
                move = null;
            } else {
                move = Move.parse(lines[i]);
            }
        }
        if (history.versions.isEmpty()) {
            return start();
        }
        history.at = Math.max(0, Math.min(history.versions.size() - 1, position));
        return history;
    }

    String format() {
        StringBuilder text = new StringBuilder("at=").append(at);
        for (Version each : versions) {
            if (each.move != null) {
                text.append('\n').append(each.move.format());
            }
            text.append('\n').append(each.label).append('\t').append(each.layout.format());
        }
        return text.toString();
    }

    WidgetLayout current() {
        return versions.get(at).layout;
    }

    /** The layout of one version, oldest first from 0, or null if there is no such version. */
    WidgetLayout at(int index) {
        return index < 0 || index >= versions.size() ? null : versions.get(index).layout;
    }

    /**
     * Saves a new version and makes it the current one. Returns the widget ids that no version of
     * this place holds any more. Another place may still have them (see {@link OnePlace#heldIds}).
     * Nothing changes if the layout is the same as the current one.
     */
    Set<Integer> commit(String label, WidgetLayout layout) {
        return commit(label, layout, null);
    }

    Set<Integer> commit(String label, WidgetLayout layout, Move move) {
        if (layout.format().equals(current().format())) {
            return new LinkedHashSet<>();
        }
        Set<Integer> before = allIds();
        versions.subList(at + 1, versions.size()).clear();
        versions.add(new Version(label, layout, move));
        while (versions.size() > MAX_VERSIONS) {
            versions.remove(0);
        }
        at = versions.size() - 1;
        Set<Integer> dropped = before;
        dropped.removeAll(allIds());
        return dropped;
    }

    /**
     * Makes a new version after the current one because of something done in another place. The owner
     * did nothing here, so what could be redone stays: {@code also} makes the same change to that.
     * Only when there are too many versions does the oldest go, as with any change.
     */
    void slipIn(String label, Move move, UnaryOperator<WidgetLayout> also) {
        List<Version> later = new ArrayList<>(versions.subList(at + 1, versions.size()));
        versions.subList(at + 1, versions.size()).clear();
        versions.add(new Version(label, also.apply(current()), move));
        at++;
        for (Version each : later) {
            WidgetLayout changed = also.apply(each.layout);
            if (!changed.format().equals(versions.get(versions.size() - 1).layout.format())) {
                versions.add(new Version(each.label, changed, each.move));
            }
        }
        while (versions.size() > MAX_VERSIONS && at > 1) {
            versions.remove(0);
            at--;
        }
        while (versions.size() > MAX_VERSIONS) {
            versions.remove(versions.size() - 1);
        }
    }

    /**
     * Puts a widget that must stay into this version and its neighbours that lack it. {@code step} is
     * the way the owner was going. No version is added, so undo and redo go on from here.
     */
    void keepIn(int id, int step, UnaryOperator<WidgetLayout> with) {
        int first = at;
        while (at(first - step) != null && at(first - step).find(id) == null) {
            first -= step;
        }
        for (int i = first; at(i) != null && at(i).find(id) == null; i += step) {
            Version each = versions.get(i);
            versions.set(i, new Version(each.label, with.apply(each.layout), each.move));
        }
    }

    boolean canUndo() {
        return at > 0;
    }

    boolean canRedo() {
        return at < versions.size() - 1;
    }

    /** What undo would take back. Only meaningful when {@link #canUndo}. */
    String undoLabel() {
        return versions.get(at).label;
    }

    /** What redo would do again. Only meaningful when {@link #canRedo}. */
    String redoLabel() {
        return versions.get(at + 1).label;
    }

    void undo() {
        if (canUndo()) {
            at--;
        }
    }

    void redo() {
        if (canRedo()) {
            at++;
        }
    }

    /** What this version brought in from another place or sent there, or null. */
    Move moveAt(int index) {
        return versions.get(index).move;
    }

    /** Notes afterwards that a version moved a widget. What it said before stays. */
    void noteMove(int index, Move move) {
        Version each = versions.get(index);
        if (each.move == null) {
            versions.set(index, new Version(each.label, each.layout, move));
        }
    }

    /** Goes straight to one version, oldest first from 0. */
    void jumpTo(int index) {
        at = Math.max(0, Math.min(versions.size() - 1, index));
    }

    int position() {
        return at;
    }

    List<String> labels() {
        List<String> labels = new ArrayList<>();
        for (Version each : versions) {
            labels.add(each.label);
        }
        return labels;
    }

    /** Every widget id in any version, current or not. Undo can bring all of them back. */
    Set<Integer> allIds() {
        Set<Integer> ids = new LinkedHashSet<>();
        for (Version each : versions) {
            ids.addAll(each.layout.ids());
        }
        return ids;
    }

    private static String oneLine(String text) {
        return text.replace('\t', ' ').replace('\n', ' ').trim();
    }
}
