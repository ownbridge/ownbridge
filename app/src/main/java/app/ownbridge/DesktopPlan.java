// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.List;

/**
 * The cell grid of the desktop: where each widget and app icon sits, and the rules for moving and
 * resizing them. Plain Java, so it can be tested on a computer.
 *
 * What is saved is where the owner put things. What is drawn is worked out from that every time
 * ({@link #resolve}), because the grid can change: the owner may choose more or fewer apps per
 * row, or the phone may turn. Things that no longer fit are drawn somewhere free, and go back
 * to their saved place when the room comes back, since the saved place is not touched until the
 * owner changes something.
 */
final class DesktopPlan {
    private DesktopPlan() {
    }

    /** A block of cells: the top left cell, and how many cells wide and tall. */
    static final class Cells {
        final int col;
        final int row;
        final int cols;
        final int rows;

        Cells(int col, int row, int cols, int rows) {
            this.col = col;
            this.row = row;
            this.cols = cols;
            this.rows = rows;
        }

        boolean overlaps(Cells other) {
            return col < other.col + other.cols && other.col < col + cols
                    && row < other.row + other.rows && other.row < row + rows;
        }

        boolean sameBlock(Cells other) {
            return col == other.col && row == other.row && cols == other.cols && rows == other.rows;
        }

        boolean sameSize(Cells other) {
            return cols == other.cols && rows == other.rows;
        }

        boolean inside(int gridColumns, int gridRows) {
            return col >= 0 && row >= 0 && cols >= 1 && rows >= 1
                    && col + cols <= gridColumns && row + rows <= gridRows;
        }

        Cells movedTo(int newCol, int newRow) {
            return new Cells(newCol, newRow, cols, rows);
        }
    }

    /** One thing and the cells it is drawn in. The cells are null when there is no room for it. */
    static final class Slot {
        final WidgetLayout.Placement placement;
        final Cells cells;

        Slot(WidgetLayout.Placement placement, Cells cells) {
            this.placement = placement;
            this.cells = cells;
        }
    }

    /** One thing and the cells it moves to. */
    static final class Change {
        final WidgetLayout.Placement placement;
        final Cells cells;

        Change(WidgetLayout.Placement placement, Cells cells) {
            this.placement = placement;
            this.cells = cells;
        }
    }

    /**
     * How many cells wide and tall a thing wants to be. An app icon is one cell. A widget saved
     * before the grid has no cells: it takes the full width, and as many rows as its height needs.
     * The size is never bigger than the grid.
     */
    static Cells wantedSize(WidgetLayout.Placement each, int gridColumns, int gridRows,
            int cellHeightDp) {
        int cols = each.cols;
        int rows = each.rows;
        if (each.isApp()) {
            cols = 1;
            rows = 1;
        } else {
            if (cols <= 0) {
                cols = gridColumns;
            }
            if (rows <= 0) {
                rows = Math.max(1, (each.heightDp + cellHeightDp - 1) / cellHeightDp);
            }
        }
        return new Cells(each.col, each.row, Math.max(1, Math.min(gridColumns, cols)),
                Math.max(1, Math.min(gridRows, rows)));
    }

    /**
     * Works out the cells for everything on the desktop, in the order given. Things that have a
     * saved place which fits and is free keep it. What stands partly or wholly under the last row, because the
     * grid has fewer rows than it had, stays near (see {@link #nearTheBottom}): widgets first, as one icon could
     * take the room of a whole widget. The others, and anything that would overlap,
     * go to the first free place their size fits, shorter if need be (see {@link #firstFree}). A thing for which
     * there is no room at all gets no cells.
     */
    static List<Slot> resolve(List<WidgetLayout.Placement> items, int gridColumns, int gridRows,
            int cellHeightDp) {
        boolean[][] taken = new boolean[Math.max(0, gridRows)][Math.max(0, gridColumns)];
        Cells[] chosen = new Cells[items.size()];
        Cells[] wanted = new Cells[items.size()];
        for (int i = 0; i < items.size(); i++) {
            wanted[i] = wantedSize(items.get(i), gridColumns, gridRows, cellHeightDp);
            if (wanted[i].inside(gridColumns, gridRows) && isFree(taken, wanted[i])) {
                chosen[i] = wanted[i];
                mark(taken, wanted[i]);
            }
        }
        for (boolean icons : new boolean[] {false, true}) {
            for (int i = 0; i < items.size(); i++) {
                if (chosen[i] == null && items.get(i).isApp() == icons) {
                    chosen[i] = nearTheBottom(taken, wanted[i]);
                    if (chosen[i] != null) {
                        mark(taken, chosen[i]);
                    }
                }
            }
        }
        for (int i = 0; i < items.size(); i++) {
            if (chosen[i] == null) {
                chosen[i] = firstFree(taken, wanted[i]);
                if (chosen[i] != null) {
                    mark(taken, chosen[i]);
                }
            }
        }
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            slots.add(new Slot(items.get(i), chosen[i]));
        }
        return slots;
    }

    /**
     * For a block that sticks out under the last row, and only there. It moves up in its own columns. If that is
     * taken, it goes where its whole size fits. Only then it gets smaller, because the owner's next change saves the
     * size that is drawn: shorter where it is, unless it can be bigger elsewhere. Null if it does not stick out, or
     * the grid is full.
     */
    private static Cells nearTheBottom(boolean[][] taken, Cells size) {
        int gridRows = taken.length;
        if (gridRows == 0 || size.col < 0 || size.row < 0 || size.col + size.cols > taken[0].length
                || size.row + size.rows <= gridRows) {
            return null;
        }
        Cells up = new Cells(size.col, gridRows - size.rows, size.cols, size.rows);
        if (isFree(taken, up)) {
            return up;
        }
        Cells elsewhere = firstOfSize(taken, size.cols, size.rows);
        if (elsewhere != null) {
            return elsewhere;
        }
        for (int rows = gridRows - size.row; rows >= 1; rows--) {
            Cells shorter = new Cells(size.col, size.row, size.cols, rows);
            if (isFree(taken, shorter)) {
                Cells other = firstFree(taken, size);
                return other != null && other.cols * other.rows > size.cols * rows ? other : shorter;
            }
        }
        return firstFree(taken, size);
    }

    /**
     * The first place, reading left to right and top to bottom, where a block of this size fits.
     * If none does, the block is made one row shorter and tried again, down to one row, and then
     * one column narrower, and so on down to one cell. So a widget keeps its width as long as it
     * can, which suits widgets, most of which are wide. Null if the grid is full.
     */
    private static Cells firstFree(boolean[][] taken, Cells size) {
        for (int cols = size.cols; cols >= 1; cols--) {
            for (int rows = size.rows; rows >= 1; rows--) {
                Cells here = firstOfSize(taken, cols, rows);
                if (here != null) {
                    return here;
                }
            }
        }
        return null;
    }

    /** The first free place for exactly this size, or null. */
    private static Cells firstOfSize(boolean[][] taken, int cols, int rows) {
        int gridRows = taken.length;
        int gridColumns = gridRows == 0 ? 0 : taken[0].length;
        for (int row = 0; row + rows <= gridRows; row++) {
            for (int col = 0; col + cols <= gridColumns; col++) {
                Cells here = new Cells(col, row, cols, rows);
                if (isFree(taken, here)) {
                    return here;
                }
            }
        }
        return null;
    }

    private static boolean isFree(boolean[][] taken, Cells block) {
        for (int row = block.row; row < block.row + block.rows; row++) {
            for (int col = block.col; col < block.col + block.cols; col++) {
                if (taken[row][col]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void mark(boolean[][] taken, Cells block) {
        for (int row = block.row; row < block.row + block.rows; row++) {
            for (int col = block.col; col < block.col + block.cols; col++) {
                taken[row][col] = true;
            }
        }
    }

    /** The cells of this thing as drawn, or null if it has none. */
    static Cells cellsOf(List<Slot> slots, WidgetLayout.Placement thing) {
        for (Slot each : slots) {
            if (each.placement.sameThing(thing)) {
                return each.cells;
            }
        }
        return null;
    }

    /**
     * What happens when a thing is dropped with its top left corner on a cell. The block is first
     * brought inside the grid. If the place is free, only this thing moves. If the place is held by
     * one other thing of exactly the same size and place, the two swap. Anything else in the way
     * is pushed aside (see {@link #pushAside}). If that cannot be done, the drop is refused, which
     * is an empty list. The first change is always the dropped thing itself.
     */
    static List<Change> move(List<Slot> slots, WidgetLayout.Placement thing, int dropCol,
            int dropRow, int gridColumns, int gridRows) {
        List<Change> changes = new ArrayList<>();
        Cells now = cellsOf(slots, thing);
        if (now == null) {
            return changes;
        }
        int col = Math.max(0, Math.min(gridColumns - now.cols, dropCol));
        int row = Math.max(0, Math.min(gridRows - now.rows, dropRow));
        Cells target = now.movedTo(col, row);
        if (target.sameBlock(now)) {
            return changes;
        }
        Slot only = null;
        int inTheWay = 0;
        for (Slot each : slots) {
            if (!each.placement.sameThing(thing) && each.cells != null
                    && each.cells.overlaps(target)) {
                only = each;
                inTheWay++;
            }
        }
        if (inTheWay == 1 && only.cells.sameBlock(target)) {
            changes.add(new Change(thing, target));
            changes.add(new Change(only.placement, now));
            return changes;
        }
        List<Change> pushed = pushAside(slots, thing, target, gridColumns, gridRows);
        if (pushed != null) {
            changes.add(new Change(thing, target));
            changes.addAll(pushed);
        }
        return changes;
    }

    /**
     * The size a thing can really be made when the owner wants it this many cells wide and tall:
     * the wanted size if the room is free, otherwise the free size nearest to it. Never bigger
     * than the grid allows from its top left corner, and never smaller than one cell.
     */
    static Cells resize(List<Slot> slots, WidgetLayout.Placement thing, int wantCols, int wantRows,
            int gridColumns, int gridRows) {
        Cells now = cellsOf(slots, thing);
        if (now == null) {
            return null;
        }
        int mostCols = Math.max(1, Math.min(wantCols, gridColumns - now.col));
        int mostRows = Math.max(1, Math.min(wantRows, gridRows - now.row));
        Cells best = null;
        int bestMiss = Integer.MAX_VALUE;
        for (int cols = 1; cols <= mostCols; cols++) {
            for (int rows = 1; rows <= mostRows; rows++) {
                Cells tried = new Cells(now.col, now.row, cols, rows);
                if (!roomFor(slots, thing, tried)) {
                    continue;
                }
                int miss = Math.abs(wantCols - cols) + Math.abs(wantRows - rows);
                boolean larger = best != null && cols * rows > best.cols * best.rows;
                if (best == null || miss < bestMiss || (miss == bestMiss && larger)) {
                    best = tried;
                    bestMiss = miss;
                }
            }
        }
        return best == null ? now : best;
    }

    /** What a resize comes to: the size the thing gets, and the things it pushed out of the way. */
    static final class Resized {
        final Cells cells;
        final List<Change> pushed;

        Resized(Cells cells, List<Change> pushed) {
            this.cells = cells;
            this.pushed = pushed;
        }
    }

    /** Most sizes tried, nearest to the wanted one first, before falling back to what is free. */
    private static final int MOST_SIZES_TRIED = 12;

    /**
     * Like {@link #resize}, but neighbours in the way are pushed aside. The wanted size is tried
     * first, then the sizes nearest to it, and the first one where everything can be moved wins.
     * If none of the nearest sizes works, the thing gets the biggest size that needs no pushing.
     * Null if the thing is not on screen.
     */
    static Resized resizePushing(List<Slot> slots, WidgetLayout.Placement thing, int wantCols,
            int wantRows, int gridColumns, int gridRows) {
        Cells now = cellsOf(slots, thing);
        if (now == null) {
            return null;
        }
        int mostCols = Math.max(1, Math.min(wantCols, gridColumns - now.col));
        int mostRows = Math.max(1, Math.min(wantRows, gridRows - now.row));
        List<Cells> sizes = new ArrayList<>();
        for (int cols = 1; cols <= mostCols; cols++) {
            for (int rows = 1; rows <= mostRows; rows++) {
                sizes.add(new Cells(now.col, now.row, cols, rows));
            }
        }
        final int wc = wantCols;
        final int wr = wantRows;
        java.util.Collections.sort(sizes, (a, b) -> {
            int missA = Math.abs(wc - a.cols) + Math.abs(wr - a.rows);
            int missB = Math.abs(wc - b.cols) + Math.abs(wr - b.rows);
            if (missA != missB) {
                return missA - missB;
            }
            return b.cols * b.rows - a.cols * a.rows;
        });
        int tried = 0;
        for (Cells size : sizes) {
            if (tried++ >= MOST_SIZES_TRIED) {
                break;
            }
            List<Change> pushed = pushAside(slots, thing, size, gridColumns, gridRows);
            if (pushed != null) {
                return new Resized(size, pushed);
            }
        }
        return new Resized(resize(slots, thing, wantCols, wantRows, gridColumns, gridRows),
                new ArrayList<Change>());
    }

    /** Whether nothing but the thing itself is in these cells. */
    static boolean roomFor(List<Slot> slots, WidgetLayout.Placement thing, Cells block) {
        for (Slot each : slots) {
            if (!each.placement.sameThing(thing) && each.cells != null
                    && each.cells.overlaps(block)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Where an icon that is new to the desktop goes when it is dropped with the finger over this
     * cell: that cell, if it is on the grid and nothing is on it. Otherwise null, and the drop is
     * refused. There is nothing to swap with, so it never moves anything else.
     */
    static Cells dropNew(List<Slot> slots, int col, int row, int gridColumns, int gridRows) {
        Cells target = new Cells(col, row, 1, 1);
        if (!target.inside(gridColumns, gridRows)) {
            return null;
        }
        for (Slot each : slots) {
            if (each.cells != null && each.cells.overlaps(target)) {
                return null;
            }
        }
        return target;
    }

    /** Most places tried while looking for room for pushed things. Past it, the push is refused. */
    private static final int PUSH_BUDGET = 3000;

    /**
     * What has to move so that a block of cells is left clear for the thing being dropped or
     * resized (the mover, or null for an icon that is new to the desktop). Every thing that is in
     * the way is lifted and put on the nearest place where it fits at its own size, preferring
     * places that are free over places that would push something else, and a thing pushed on
     * to another thing pushes that one in turn. Nothing is made smaller or left off the grid.
     * Returns the things that move (empty if nothing was in the way), or null if there is no way
     * to fit them all, or the block is not on the grid. The mover's own old place counts as free.
     */
    static List<Change> pushAside(List<Slot> slots, WidgetLayout.Placement mover, Cells target,
            int gridColumns, int gridRows) {
        if (!target.inside(gridColumns, gridRows)) {
            return null;
        }
        List<Slot> others = new ArrayList<>();
        for (Slot each : slots) {
            if (each.cells != null && (mover == null || !each.placement.sameThing(mover))) {
                others.add(each);
            }
        }
        Push push = new Push(others, target, gridColumns, gridRows);
        List<Integer> pending = new ArrayList<>();
        for (int i = 0; i < others.size(); i++) {
            if (push.origin[i].overlaps(target)) {
                push.pos[i] = null;
                pending.add(i);
            }
        }
        // The biggest are placed first, while there is most room to choose from.
        java.util.Collections.sort(pending, (x, y) -> push.area(y) - push.area(x));
        if (!push.place(pending)) {
            return null;
        }
        List<Change> changes = new ArrayList<>();
        for (int i = 0; i < others.size(); i++) {
            if (push.pos[i] != null && !push.pos[i].sameBlock(push.origin[i])) {
                changes.add(new Change(others.get(i).placement, push.pos[i]));
            }
        }
        return changes;
    }

    /** The search behind {@link #pushAside}: puts lifted things down one by one, backing out of dead ends. */
    private static final class Push {
        final Cells target;
        final int gridColumns;
        final int gridRows;
        final Cells[] origin;
        final Cells[] pos;
        final boolean[] fixed;
        int budget = PUSH_BUDGET;

        Push(List<Slot> others, Cells target, int gridColumns, int gridRows) {
            this.target = target;
            this.gridColumns = gridColumns;
            this.gridRows = gridRows;
            origin = new Cells[others.size()];
            pos = new Cells[others.size()];
            fixed = new boolean[others.size()];
            for (int i = 0; i < origin.length; i++) {
                origin[i] = others.get(i).cells;
                pos[i] = origin[i];
            }
        }

        int area(int i) {
            return origin[i].cols * origin[i].rows;
        }

        boolean place(List<Integer> pending) {
            if (pending.isEmpty()) {
                return true;
            }
            int p = pending.get(0);
            List<Cells> candidates = new ArrayList<>();
            List<Integer> victimCounts = new ArrayList<>();
            for (int row = 0; row + origin[p].rows <= gridRows; row++) {
                for (int col = 0; col + origin[p].cols <= gridColumns; col++) {
                    Cells c = new Cells(col, row, origin[p].cols, origin[p].rows);
                    if (c.overlaps(target) || overlapsFixed(c)) {
                        continue;
                    }
                    candidates.add(c);
                }
            }
            final Cells from = origin[p];
            final int[] counts = new int[candidates.size()];
            Integer[] order = new Integer[candidates.size()];
            for (int k = 0; k < order.length; k++) {
                order[k] = k;
                counts[k] = victimsOf(candidates.get(k)).size();
            }
            java.util.Arrays.sort(order, (x, y) -> {
                if (counts[x] != counts[y]) {
                    return counts[x] - counts[y];
                }
                Cells a = candidates.get(x);
                Cells b = candidates.get(y);
                int da = Math.abs(a.col - from.col) + Math.abs(a.row - from.row);
                int db = Math.abs(b.col - from.col) + Math.abs(b.row - from.row);
                if (da != db) {
                    return da - db;
                }
                return a.row != b.row ? a.row - b.row : a.col - b.col;
            });
            for (int k : order) {
                if (--budget < 0) {
                    return false;
                }
                Cells c = candidates.get(k);
                List<Integer> victims = victimsOf(c);
                pos[p] = c;
                fixed[p] = true;
                List<Integer> next = new ArrayList<>(pending.subList(1, pending.size()));
                for (int v : victims) {
                    pos[v] = null;
                    next.add(v);
                }
                if (place(next)) {
                    return true;
                }
                for (int v : victims) {
                    pos[v] = origin[v];
                }
                fixed[p] = false;
                pos[p] = null;
            }
            return false;
        }

        private boolean overlapsFixed(Cells c) {
            for (int i = 0; i < pos.length; i++) {
                if (fixed[i] && pos[i] != null && pos[i].overlaps(c)) {
                    return true;
                }
            }
            return false;
        }

        /** The things at rest, not yet placed, that a block put here would sit on. */
        private List<Integer> victimsOf(Cells c) {
            List<Integer> found = new ArrayList<>();
            for (int i = 0; i < pos.length; i++) {
                if (!fixed[i] && pos[i] != null && pos[i].overlaps(c)) {
                    found.add(i);
                }
            }
            return found;
        }
    }

    /** The first free place for a new thing of this size, or null. The size may be made smaller. */
    static Cells placeNew(List<Slot> slots, Cells size, int gridColumns, int gridRows) {
        boolean[][] taken = new boolean[Math.max(0, gridRows)][Math.max(0, gridColumns)];
        for (Slot each : slots) {
            if (each.cells != null) {
                mark(taken, each.cells);
            }
        }
        return firstFree(taken, size);
    }
}
