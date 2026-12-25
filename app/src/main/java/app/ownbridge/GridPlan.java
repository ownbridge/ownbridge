// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * How many apps fit on the home screen: the rows and columns the owner chose. Plain Java, so it
 * can be tested on a computer.
 */
final class GridPlan {
    /** None at all is a choice too. What is pinned is kept, and comes back with the rows. */
    static final int MIN_ROWS = 0;
    /** Until the owner chooses. */
    static final int STANDARD_ROWS = 1;
    static final int MAX_ROWS = 3;
    static final int MIN_COLUMNS = 3;
    static final int MAX_COLUMNS = 8;

    private GridPlan() {
    }

    static int clampRows(int rows) {
        return Math.max(MIN_ROWS, Math.min(MAX_ROWS, rows));
    }

    /**
     * Apps per row on the desktop, for this many apps per row in the lists. The desktop is 104 dp
     * narrower than the lists, because the floating bar needs room, so with the same number its cells
     * would be narrower than the lists'. One fewer comes nearest to the same width.
     */
    static int desktopColumns(int listColumns) {
        return Math.max(2, clampColumns(listColumns) - 1);
    }

    static int clampColumns(int columns) {
        return Math.max(MIN_COLUMNS, Math.min(MAX_COLUMNS, columns));
    }

    /** The most apps a list of this many rows and columns can show. */
    static int capacity(int rows, int columns) {
        return clampRows(rows) * clampColumns(columns);
    }

    /**
     * How many rows to draw for a list that holds this many apps: the rows the apps need, plus one
     * spare place to show where the next one goes, and never more than the owner's limit. That can
     * be none.
     */
    static int rowsToShow(int apps, int columns, int maxRows) {
        int perRow = clampColumns(columns);
        int needed = (apps + perRow) / perRow;
        return Math.min(clampRows(maxRows), needed);
    }
}
