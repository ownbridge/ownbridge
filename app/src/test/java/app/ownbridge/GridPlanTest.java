// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class GridPlanTest {
    @Test
    public void rowsAndColumnsStayInRange() {
        assertEquals("none is a choice", 0, GridPlan.clampRows(0));
        assertEquals(0, GridPlan.clampRows(-1));
        assertEquals(3, GridPlan.clampRows(9));
        assertEquals(3, GridPlan.clampColumns(1));
        assertEquals(8, GridPlan.clampColumns(20));
    }

    @Test
    public void capacityIsRowsTimesColumns() {
        assertEquals(6, GridPlan.capacity(1, 6));
        assertEquals(12, GridPlan.capacity(2, 6));
        assertEquals(24, GridPlan.capacity(3, 8));
        assertEquals("out of range values are brought in first", 9, GridPlan.capacity(7, 1));
        assertEquals(0, GridPlan.capacity(0, 6));
    }

    @Test
    public void aListShowsTheRowsItNeedsPlusOneSparePlace() {
        assertEquals("nothing pinned: one row", 1, GridPlan.rowsToShow(0, 6, 3));
        assertEquals(1, GridPlan.rowsToShow(5, 6, 3));
        assertEquals("a full row gets a spare row below it", 2, GridPlan.rowsToShow(6, 6, 3));
        assertEquals(2, GridPlan.rowsToShow(7, 6, 3));
        assertEquals("the spare place still fits in the second row", 2, GridPlan.rowsToShow(11, 6, 3));
        assertEquals(3, GridPlan.rowsToShow(12, 6, 3));
    }

    @Test
    public void aListNeverShowsMoreRowsThanTheOwnerAllows() {
        assertEquals("not even one for the spare place", 0, GridPlan.rowsToShow(0, 6, 0));
        assertEquals(0, GridPlan.rowsToShow(8, 6, 0));
        assertEquals(1, GridPlan.rowsToShow(6, 6, 1));
        assertEquals(2, GridPlan.rowsToShow(40, 6, 2));
    }

    @Test
    public void theDesktopHasOneFewerPerRowThanTheListsAndAtLeastTwo() {
        assertEquals(5, GridPlan.desktopColumns(6));
        assertEquals(2, GridPlan.desktopColumns(3));
        assertEquals(7, GridPlan.desktopColumns(8));
        assertEquals("a damaged value is brought into range first", 7, GridPlan.desktopColumns(99));
    }
}
