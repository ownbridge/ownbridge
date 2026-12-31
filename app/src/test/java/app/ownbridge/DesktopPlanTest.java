// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class DesktopPlanTest {
    private static final int COLUMNS = 4;
    private static final int ROWS = 5;
    private static final int CELL_DP = 72;

    private static WidgetLayout.Placement widget(int id, int col, int row, int cols, int rows) {
        return new WidgetLayout.Placement(id, WidgetLayout.DESKTOP, 80, "", col, row, cols, rows);
    }

    private static WidgetLayout.Placement icon(String key, int col, int row) {
        return WidgetLayout.Placement.app(key).withCells(col, row, 1, 1);
    }

    private static List<DesktopPlan.Slot> resolve(WidgetLayout.Placement... items) {
        return DesktopPlan.resolve(Arrays.asList(items), COLUMNS, ROWS, CELL_DP);
    }

    private static void assertCells(DesktopPlan.Cells cells, int col, int row, int cols, int rows) {
        assertNotNull(cells);
        assertEquals("col", col, cells.col);
        assertEquals("row", row, cells.row);
        assertEquals("cols", cols, cells.cols);
        assertEquals("rows", rows, cells.rows);
    }

    /** Applies the changes and checks that everything is on the grid and nothing overlaps. */
    private static void assertTidyAfter(List<DesktopPlan.Slot> slots,
            List<DesktopPlan.Change> changes, int columns, int rows) {
        List<DesktopPlan.Cells> after = new ArrayList<>();
        for (DesktopPlan.Slot each : slots) {
            DesktopPlan.Cells cells = each.cells;
            for (DesktopPlan.Change change : changes) {
                if (change.placement.sameThing(each.placement)) {
                    cells = change.cells;
                }
            }
            if (cells != null) {
                assertTrue("on the grid", cells.inside(columns, rows));
                after.add(cells);
            }
        }
        for (int i = 0; i < after.size(); i++) {
            for (int j = i + 1; j < after.size(); j++) {
                assertTrue("no overlap between " + i + " and " + j, !after.get(i).overlaps(after.get(j)));
            }
        }
    }

    @Test
    public void thingsKeepTheirSavedPlace() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, 2), icon("a", 2, 3));
        assertCells(slots.get(0).cells, 0, 0, 4, 2);
        assertCells(slots.get(1).cells, 2, 3, 1, 1);
    }

    @Test
    public void aThingNotPlacedYetGoesToTheFirstFreePlace() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, 2),
                WidgetLayout.Placement.app("a"), WidgetLayout.Placement.app("b"));
        assertCells(slots.get(1).cells, 0, 2, 1, 1);
        assertCells(slots.get(2).cells, 1, 2, 1, 1);
    }

    @Test
    public void aSavedPlaceIsNotStolenByAnEarlierUnplacedThing() {
        // The unplaced icon comes first in the list, but the widget keeps the top left.
        List<DesktopPlan.Slot> slots = resolve(WidgetLayout.Placement.app("a"),
                widget(1, 0, 0, 2, 2));
        assertCells(slots.get(1).cells, 0, 0, 2, 2);
        assertCells(slots.get(0).cells, 2, 0, 1, 1);
    }

    @Test
    public void aWidgetSavedBeforeTheGridTakesTheFullWidthAndAsManyRowsAsItsHeightNeeds() {
        WidgetLayout.Placement old = new WidgetLayout.Placement(1, WidgetLayout.DESKTOP, 160);
        DesktopPlan.Cells cells = resolve(old).get(0).cells;
        assertCells(cells, 0, 0, COLUMNS, 3); // 160 dp needs 3 rows of 72 dp.
    }

    @Test
    public void thingsThatNoLongerFitMoveAndTheSavedPlaceIsNotChanged() {
        WidgetLayout.Placement far = icon("a", 5, 0);
        List<DesktopPlan.Slot> slots = resolve(far);
        assertCells(slots.get(0).cells, 0, 0, 1, 1);
        assertEquals("the saved column is untouched", 5, far.col);
    }

    // The grid had one row more when these were saved, as before the desktop kept room for the bar.

    @Test
    public void withARowFewerAnIconAndAWidgetMoveUpInTheirOwnColumns() {
        List<DesktopPlan.Slot> slots = resolve(icon("a", 3, ROWS), widget(1, 0, ROWS - 1, 3, 2), icon("b", 0, 0));
        assertCells(slots.get(0).cells, 3, ROWS - 1, 1, 1);
        assertCells(slots.get(1).cells, 0, ROWS - 2, 3, 2);
        assertCells(slots.get(2).cells, 0, 0, 1, 1);
    }

    @Test
    public void withARowFewerAWidgetGoesBeforeTheIconsAndKeepsItsSizeIfItCan() {
        // Above it is taken, but higher up its whole size is free.
        List<DesktopPlan.Slot> slots = resolve(icon("a", 0, ROWS), widget(1, 0, ROWS - 1, 2, 2),
                icon("b", 0, ROWS - 2));
        assertCells(slots.get(1).cells, 0, 0, 2, 2);
        assertCells(slots.get(0).cells, 0, ROWS - 1, 1, 1);
    }

    @Test
    public void withARowFewerAndNoOtherRoomAWidgetGetsShorterWhereItIs() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, ROWS - 1), icon("a", 3, ROWS),
                widget(2, 0, ROWS - 1, 3, 2));
        assertCells(slots.get(2).cells, 0, ROWS - 1, 3, 1);
        assertCells(slots.get(1).cells, 3, ROWS - 1, 1, 1);
    }

    @Test
    public void withARowFewerTheLastFreeCellGoesToAWidgetAndNotToAnIcon() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, ROWS - 1), widget(2, 0, ROWS - 1, 3, 1),
                icon("a", 3, ROWS), widget(3, 0, ROWS, 3, 1));
        assertCells(slots.get(3).cells, 3, ROWS - 1, 1, 1);
        assertNull(slots.get(2).cells);
    }

    @Test
    public void overlappingThingsAreSeparatedInListOrder() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 2, 2), icon("a", 1, 1));
        assertCells(slots.get(0).cells, 0, 0, 2, 2);
        assertCells(slots.get(1).cells, 2, 0, 1, 1);
    }

    @Test
    public void aWidgetBiggerThanTheGridIsMadeToFit() {
        DesktopPlan.Cells cells = resolve(widget(1, 0, 0, 9, 9)).get(0).cells;
        assertCells(cells, 0, 0, COLUMNS, ROWS);
    }

    @Test
    public void aWidgetThatHasNoRoomAtItsSizeShrinksAndAFullGridLeavesTheLastOneOut() {
        List<WidgetLayout.Placement> items = new ArrayList<>();
        for (int i = 0; i < COLUMNS * ROWS + 1; i++) {
            items.add(WidgetLayout.Placement.app("app" + i));
        }
        List<DesktopPlan.Slot> slots = DesktopPlan.resolve(items, COLUMNS, ROWS, CELL_DP);
        assertNull("no room for the last one", slots.get(slots.size() - 1).cells);
        assertNotNull(slots.get(slots.size() - 2).cells);

        List<DesktopPlan.Slot> shrunk = resolve(widget(1, 0, 0, 4, 4),
                widget(2, -1, -1, 4, 4));
        assertCells(shrunk.get(1).cells, 0, 4, 4, 1);
    }

    @Test
    public void aThingMovesToAFreePlace() {
        List<DesktopPlan.Slot> slots = resolve(icon("a", 0, 0));
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, slots.get(0).placement, 3, 4, COLUMNS, ROWS);
        assertEquals(1, changes.size());
        assertCells(changes.get(0).cells, 3, 4, 1, 1);
    }

    @Test
    public void aMoveIsBroughtInsideTheGrid() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 2, 2));
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, slots.get(0).placement, 9, 9, COLUMNS, ROWS);
        assertCells(changes.get(0).cells, 2, 3, 2, 2);
    }

    @Test
    public void droppingOnAnEqualThingSwapsTheTwo() {
        List<DesktopPlan.Slot> slots = resolve(icon("a", 0, 0), icon("b", 2, 1));
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, slots.get(0).placement, 2, 1, COLUMNS, ROWS);
        assertEquals(2, changes.size());
        assertCells(changes.get(0).cells, 2, 1, 1, 1);
        assertEquals("b", changes.get(1).placement.appKey);
        assertCells(changes.get(1).cells, 0, 0, 1, 1);
    }

    @Test
    public void droppingOnAnUnequalThingPushesItToTheNearestFreeRoom() {
        // Icon a goes onto the 2x2 widget at (1,0). The widget cannot stay, so it moves to the
        // nearest place a 2x2 fits: the dropped icon holds (2,1), so right under the top is out.
        List<DesktopPlan.Slot> slots = resolve(icon("a", 0, 0), widget(1, 1, 0, 2, 2));
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, slots.get(0).placement, 2, 1, COLUMNS, ROWS);
        assertEquals(2, changes.size());
        assertCells(changes.get(0).cells, 2, 1, 1, 1);
        assertEquals(1, changes.get(1).placement.id);
        assertTrue("the widget is clear of the icon",
                !changes.get(1).cells.overlaps(changes.get(0).cells));
        assertTrue("and still on the grid", changes.get(1).cells.inside(COLUMNS, ROWS));
        assertEquals(2, changes.get(1).cells.cols);
        assertEquals(2, changes.get(1).cells.rows);
    }

    @Test
    public void aWidgetDroppedOverIconsPushesThemAway() {
        List<DesktopPlan.Slot> slots = resolve(icon("a", 0, 0), icon("b", 1, 0),
                widget(1, 2, 3, 2, 1));
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, slots.get(2).placement, 0, 0, COLUMNS, ROWS);
        assertEquals("the widget and both icons", 3, changes.size());
        assertCells(changes.get(0).cells, 0, 0, 2, 1);
        assertTidyAfter(slots, changes, COLUMNS, ROWS);
    }

    @Test
    public void aPushedThingPushesTheNextWhenThereIsNoFreeRoomForIt() {
        // 2x2 grid. Row 0: [a][b]. Row 1: [w w]. Moving a onto the widget's row: the widget has
        // to go to row 0, which pushes b, which takes the free cell where a was... the free
        // cell is (1,1) after the widget leaves it.
        List<WidgetLayout.Placement> items = Arrays.asList(icon("a", 0, 0), icon("b", 1, 0),
                widget(1, 0, 1, 2, 1));
        List<DesktopPlan.Slot> slots = DesktopPlan.resolve(items, 2, 2, CELL_DP);
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, slots.get(0).placement, 0, 1, 2, 2);
        assertEquals("a, the widget, and b pushed in turn", 3, changes.size());
        assertCells(changes.get(0).cells, 0, 1, 1, 1);
        assertTidyAfter(slots, changes, 2, 2);
    }

    @Test
    public void whenNothingCanBeArrangedTheDropIsRefused() {
        // 3x2 grid: a tall widget on the left, two wide ones stacked on the right. Dropping the
        // tall one on the right would need both wide ones in a single column, which they cannot
        // fit. Nothing may be shrunk, so the drop is refused.
        List<WidgetLayout.Placement> items = Arrays.asList(widget(1, 0, 0, 1, 2),
                widget(2, 1, 0, 2, 1), widget(3, 1, 1, 2, 1));
        List<DesktopPlan.Slot> slots = DesktopPlan.resolve(items, 3, 2, CELL_DP);
        assertTrue(DesktopPlan.move(slots, slots.get(0).placement, 1, 0, 3, 2).isEmpty());
    }

    @Test
    public void aChainOfPushesLeavesNothingOverlapping() {
        // 3x2 grid, every cell used: Row 0 [a][b][c]. Row 1 [w w][d]. d dropped on the widget's
        // right cell sends the widget to row 0, and a and b into the cells left over.
        List<WidgetLayout.Placement> items = Arrays.asList(icon("a", 0, 0), icon("b", 1, 0),
                icon("c", 2, 0), widget(1, 0, 1, 2, 1), icon("d", 2, 1));
        List<DesktopPlan.Slot> slots = DesktopPlan.resolve(items, 3, 2, CELL_DP);
        List<DesktopPlan.Change> onWidget =
                DesktopPlan.move(slots, slots.get(4).placement, 1, 1, 3, 2);
        assertEquals("d, the widget, a and b", 4, onWidget.size());
        assertCells(onWidget.get(0).cells, 1, 1, 1, 1);
        assertTidyAfter(slots, onWidget, 3, 2);
        List<DesktopPlan.Change> swap =
                DesktopPlan.move(slots, slots.get(4).placement, 0, 0, 3, 2);
        assertEquals("equal sizes still swap", 2, swap.size());
    }

    @Test
    public void aPushedIconTakesTheMoversOldPlaceBeforeAnyOtherFreeCell() {
        // Moving the widget (0,0 2x1) down onto the icon at (0,1): the icon's nearest free room
        // is the cell the widget left.
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 2, 1), icon("a", 0, 1));
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, slots.get(0).placement, 0, 1, COLUMNS, ROWS);
        assertEquals(2, changes.size());
        assertCells(changes.get(0).cells, 0, 1, 2, 1);
        assertEquals("a", changes.get(1).placement.appKey);
        assertTrue(changes.get(1).cells.inside(COLUMNS, ROWS));
        assertTrue(!changes.get(1).cells.overlaps(changes.get(0).cells));
    }

    @Test
    public void pushingNeverShrinksOrLeavesThingsOffTheGrid() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, 2), icon("a", 0, 4));
        List<DesktopPlan.Change> pushed = DesktopPlan.pushAside(slots, slots.get(1).placement,
                new DesktopPlan.Cells(0, 1, 1, 1), COLUMNS, ROWS);
        assertNotNull(pushed);
        assertEquals(1, pushed.size());
        assertEquals(4, pushed.get(0).cells.cols);
        assertEquals(2, pushed.get(0).cells.rows);
        assertTrue(pushed.get(0).cells.inside(COLUMNS, ROWS));
        assertTrue(!pushed.get(0).cells.overlaps(new DesktopPlan.Cells(0, 1, 1, 1)));
    }

    @Test
    public void droppingBackOnItsOwnPlaceChangesNothing() {
        List<DesktopPlan.Slot> slots = resolve(icon("a", 1, 1));
        assertTrue(DesktopPlan.move(slots, slots.get(0).placement, 1, 1, COLUMNS, ROWS).isEmpty());
    }

    @Test
    public void aWidgetGrowsWhereThereIsRoomAndStopsAtItsNeighbour() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 1, 1), icon("a", 2, 0));
        WidgetLayout.Placement thing = slots.get(0).placement;
        assertCells(DesktopPlan.resize(slots, thing, 2, 1, COLUMNS, ROWS), 0, 0, 2, 1);
        assertCells(DesktopPlan.resize(slots, thing, 4, 1, COLUMNS, ROWS), 0, 0, 2, 1);
        assertCells(DesktopPlan.resize(slots, thing, 2, 3, COLUMNS, ROWS), 0, 0, 2, 3);
    }

    @Test
    public void growingAWidgetPushesItsNeighboursAside() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 1, 1), icon("a", 1, 0));
        DesktopPlan.Resized grown =
                DesktopPlan.resizePushing(slots, slots.get(0).placement, 3, 1, COLUMNS, ROWS);
        assertCells(grown.cells, 0, 0, 3, 1);
        assertEquals(1, grown.pushed.size());
        assertEquals("a", grown.pushed.get(0).placement.appKey);
        assertTrue(!grown.pushed.get(0).cells.overlaps(grown.cells));
    }

    @Test
    public void aWidgetThatCannotPushEnoughStopsAtTheLastSizeThatWorks() {
        // One row, three columns: widget then icon a then icon b. Making the widget 3 wide would
        // need room for two icons, and there is none.
        List<WidgetLayout.Placement> items = Arrays.asList(widget(1, 0, 0, 1, 1), icon("a", 1, 0),
                icon("b", 2, 0));
        List<DesktopPlan.Slot> slots = DesktopPlan.resolve(items, 3, 1, CELL_DP);
        DesktopPlan.Resized grown =
                DesktopPlan.resizePushing(slots, slots.get(0).placement, 3, 1, 3, 1);
        assertCells(grown.cells, 0, 0, 1, 1);
        assertTrue(grown.pushed.isEmpty());
    }

    @Test
    public void aWidgetNeverGrowsPastTheEdgeOrBelowOneCell() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 1, 3, 2, 1));
        WidgetLayout.Placement thing = slots.get(0).placement;
        assertCells(DesktopPlan.resize(slots, thing, 9, 9, COLUMNS, ROWS), 1, 3, 3, 2);
        assertCells(DesktopPlan.resize(slots, thing, 0, -2, COLUMNS, ROWS), 1, 3, 1, 1);
    }

    @Test
    public void aNewThingGoesToTheFirstFreePlaceAndShrinksIfItMust() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, 2), icon("a", 0, 2));
        assertCells(DesktopPlan.placeNew(slots, new DesktopPlan.Cells(0, 0, 1, 1), COLUMNS, ROWS),
                1, 2, 1, 1);
        assertCells(DesktopPlan.placeNew(slots, new DesktopPlan.Cells(0, 0, 4, 3), COLUMNS, ROWS),
                0, 3, 4, 2);
    }

    @Test
    public void aNewIconDroppedOnAFreeCellGoesThere() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, 2), icon("a", 2, 3));
        assertCells(DesktopPlan.dropNew(slots, 1, 3, COLUMNS, ROWS), 1, 3, 1, 1);
    }

    @Test
    public void aNewIconDroppedOnAThingIsRefused() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 4, 2), icon("a", 2, 3));
        assertNull("on the widget", DesktopPlan.dropNew(slots, 3, 1, COLUMNS, ROWS));
        assertNull("on an icon", DesktopPlan.dropNew(slots, 2, 3, COLUMNS, ROWS));
    }

    @Test
    public void aNewIconDroppedOffTheGridIsRefused() {
        List<DesktopPlan.Slot> slots = resolve();
        assertNull(DesktopPlan.dropNew(slots, -1, 0, COLUMNS, ROWS));
        assertNull(DesktopPlan.dropNew(slots, COLUMNS, 0, COLUMNS, ROWS));
        assertNull(DesktopPlan.dropNew(slots, 0, ROWS, COLUMNS, ROWS));
        assertCells(DesktopPlan.dropNew(slots, COLUMNS - 1, ROWS - 1, COLUMNS, ROWS),
                COLUMNS - 1, ROWS - 1, 1, 1);
    }

    @Test
    public void aThingWithNoRoomDoesNotBlockADrop() {
        // A widget with no cells is not on screen, so the cell under the finger is free.
        List<DesktopPlan.Slot> slots = new ArrayList<>();
        slots.add(new DesktopPlan.Slot(widget(1, 0, 0, 4, 2), null));
        assertCells(DesktopPlan.dropNew(slots, 0, 0, COLUMNS, ROWS), 0, 0, 1, 1);
    }

    @Test
    public void anIconInTheWayIsMovedToTheNearestFreeCell() {
        List<DesktopPlan.Slot> slots = resolve(icon("a", 0, 0), icon("b", 1, 0));
        List<DesktopPlan.Change> pushed = DesktopPlan.pushAside(slots, null,
                new DesktopPlan.Cells(0, 0, 1, 1), COLUMNS, ROWS);
        assertNotNull(pushed);
        assertEquals(1, pushed.size());
        assertEquals("a", pushed.get(0).placement.appKey);
        assertCells(pushed.get(0).cells, 0, 1, 1, 1);
    }

    @Test
    public void aWidgetInTheWayIsPushedToo() {
        List<DesktopPlan.Slot> slots = resolve(widget(1, 0, 0, 2, 2));
        List<DesktopPlan.Change> pushed = DesktopPlan.pushAside(slots, null,
                new DesktopPlan.Cells(1, 1, 1, 1), COLUMNS, ROWS);
        assertNotNull(pushed);
        assertEquals(1, pushed.size());
        assertEquals(2, pushed.get(0).cells.cols);
        assertEquals(2, pushed.get(0).cells.rows);
        assertTrue(!pushed.get(0).cells.overlaps(new DesktopPlan.Cells(1, 1, 1, 1)));
    }

    @Test
    public void nothingIsPushedFromAFreeCellAndAFullGridRefuses() {
        List<DesktopPlan.Change> none = DesktopPlan.pushAside(resolve(icon("a", 0, 0)), null,
                new DesktopPlan.Cells(3, 3, 1, 1), COLUMNS, ROWS);
        assertNotNull(none);
        assertTrue(none.isEmpty());
        // One row of one column: the only cell is taken, so the icon has nowhere to go.
        List<DesktopPlan.Slot> full = DesktopPlan.resolve(Arrays.asList(icon("a", 0, 0)), 1, 1, CELL_DP);
        assertNull(DesktopPlan.pushAside(full, null, new DesktopPlan.Cells(0, 0, 1, 1), 1, 1));
        assertNull("off the grid",
                DesktopPlan.pushAside(resolve(), null, new DesktopPlan.Cells(COLUMNS, 0, 1, 1), COLUMNS, ROWS));
    }

    @Test
    public void aPushedThingCanPushAnotherWhenNoCellIsFree() {
        // 2 columns, 2 rows. Row 0: [a][b]. Row 1: [c][ ]. A new icon dropped on a: a goes to the
        // free cell (1,1). Nobody else moves.
        List<DesktopPlan.Slot> slots = DesktopPlan.resolve(Arrays.asList(icon("a", 0, 0),
                icon("b", 1, 0), icon("c", 0, 1)), 2, 2, CELL_DP);
        List<DesktopPlan.Change> pushed = DesktopPlan.pushAside(slots, null,
                new DesktopPlan.Cells(0, 0, 1, 1), 2, 2);
        assertEquals(1, pushed.size());
        assertCells(pushed.get(0).cells, 1, 1, 1, 1);
        // With the grid full except for a 1x1 hole and a wide thing to push, a chain is needed:
        // [w w] on top, [a][ ] below. Dropping onto w's left cell with a 2-wide mover is not
        // possible here, so use the widget as mover onto the row of a.
        List<DesktopPlan.Slot> chain = DesktopPlan.resolve(Arrays.asList(widget(1, 0, 0, 2, 1),
                icon("a", 0, 1)), 2, 2, CELL_DP);
        List<DesktopPlan.Change> down = DesktopPlan.move(chain, chain.get(0).placement, 0, 1, 2, 2);
        assertEquals(2, down.size());
        assertCells(down.get(0).cells, 0, 1, 2, 1);
        assertCells(down.get(1).cells, 0, 0, 1, 1);
    }
}
