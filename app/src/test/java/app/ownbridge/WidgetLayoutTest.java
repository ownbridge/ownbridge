// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;

public class WidgetLayoutTest {
    private static WidgetLayout.Placement at(int id, String place, int height) {
        return new WidgetLayout.Placement(id, place, height);
    }

    @Test
    public void keepsPlacesAndOrderThroughSaveAndLoad() {
        WidgetLayout layout = WidgetLayout.empty()
                .with(at(7, "ASSISTANT", 160))
                .with(at(3, WidgetLayout.DESKTOP, 80))
                .with(at(9, "ASSISTANT", 240));
        WidgetLayout again = WidgetLayout.parse(layout.format());
        assertEquals(layout.format(), again.format());
        assertEquals(2, again.in("ASSISTANT").size());
        assertEquals(7, again.in("ASSISTANT").get(0).id);
        assertEquals(9, again.in("ASSISTANT").get(1).id);
        assertEquals(1, again.in(WidgetLayout.DESKTOP).size());
    }

    @Test
    public void aDamagedEntryDoesNotTakeTheOthersWithIt() {
        WidgetLayout layout = WidgetLayout.parse("7,ASSISTANT,160;nonsense;x,LIBRARIAN,80;4,LIBRARIAN");
        assertEquals(new LinkedHashSet<>(Arrays.asList(7)), layout.ids());
    }

    @Test
    public void emptyTextIsAnEmptyLayout() {
        assertTrue(WidgetLayout.parse("").ids().isEmpty());
    }

    @Test
    public void removingLeavesTheOthersInOrder() {
        WidgetLayout layout = WidgetLayout.empty()
                .with(at(1, "ASSISTANT", 80)).with(at(2, "ASSISTANT", 80)).with(at(3, "ASSISTANT", 80))
                .without(2);
        assertEquals(Arrays.asList(1, 3),
                Arrays.asList(layout.in("ASSISTANT").get(0).id, layout.in("ASSISTANT").get(1).id));
        assertNull(layout.find(2));
    }

    @Test
    public void aLayoutNeverChangesAfterItIsMade() {
        WidgetLayout before = WidgetLayout.empty().with(at(1, "ASSISTANT", 160));
        WidgetLayout after = before.withHeight(1, 240);
        assertEquals(160, before.find(1).heightDp);
        assertEquals(240, after.find(1).heightDp);
    }

    @Test
    public void anyHeightInRangeCanBeSetAndSnapsToTheGrid() {
        WidgetLayout layout = WidgetLayout.empty().with(at(1, "ASSISTANT", 160)).with(at(2, "ASSISTANT", 80));
        WidgetLayout after = layout.withHeight(1, 203);
        assertEquals(204, after.find(1).heightDp);
        assertEquals("the other widget is left alone", 80, after.find(2).heightDp);
    }

    @Test
    public void aHeightOutOfRangeIsBroughtIn() {
        WidgetLayout layout = WidgetLayout.empty().with(at(1, "ASSISTANT", 160));
        assertEquals(WidgetLayout.MIN_HEIGHT_DP, layout.withHeight(1, 5).find(1).heightDp);
        assertEquals(WidgetLayout.MAX_HEIGHT_DP, layout.withHeight(1, 9000).find(1).heightDp);
        assertEquals(WidgetLayout.MIN_HEIGHT_DP, WidgetLayout.clampHeight(-40));
    }

    @Test
    public void aWidgetStartsAtLeastEightyAndAtItsOwnMinimum() {
        assertEquals(80, WidgetLayout.startHeight(10));
        assertEquals(124, WidgetLayout.startHeight(123));
        assertEquals(WidgetLayout.MAX_HEIGHT_DP, WidgetLayout.startHeight(5000));
    }

    @Test
    public void everySavedHeightOfTheEarlierBuildsSurvivesSavingUnchanged() {
        // The first builds saved only these six heights. They must not move.
        for (int old : new int[] {80, 120, 160, 240, 320, 480}) {
            assertEquals(old, WidgetLayout.parse("1,ASSISTANT," + old).find(1).heightDp);
        }
    }

    @Test
    public void aSavedHeightOffTheGridSnapsAndOneOutOfRangeIsBroughtIn() {
        assertEquals(252, WidgetLayout.parse("1,ASSISTANT,250").find(1).heightDp);
        assertEquals(WidgetLayout.MAX_HEIGHT_DP, WidgetLayout.parse("1,ASSISTANT,99999").find(1).heightDp);
        assertEquals(WidgetLayout.MIN_HEIGHT_DP, WidgetLayout.parse("1,ASSISTANT,1").find(1).heightDp);
    }

    @Test
    public void aDraggedHeightSurvivesSaveAndLoad() {
        WidgetLayout layout = WidgetLayout.empty().with(at(1, "ASSISTANT", 160)).withHeight(1, 276);
        assertEquals(276, WidgetLayout.parse(layout.format()).find(1).heightDp);
    }

    @Test
    public void aWidgetSavedBeforeTheGridIsSavedTheSameWay() {
        assertEquals("7,desktop,160",
                WidgetLayout.empty().with(at(7, WidgetLayout.DESKTOP, 160)).format());
    }

    @Test
    public void cellsAndAppIconsSurviveSaveAndLoad() {
        WidgetLayout.Placement app = WidgetLayout.Placement.app("com.x/.Main#0").withCells(2, 3, 1, 1);
        WidgetLayout.Placement widget = at(7, WidgetLayout.DESKTOP, 160).withCells(0, 1, 4, 2);
        WidgetLayout layout = WidgetLayout.empty().with(widget).with(app);
        WidgetLayout again = WidgetLayout.parse(layout.format());
        assertEquals(layout.format(), again.format());
        WidgetLayout.Placement gotWidget = again.find(7);
        assertEquals(0, gotWidget.col);
        assertEquals(1, gotWidget.row);
        assertEquals(4, gotWidget.cols);
        assertEquals(2, gotWidget.rows);
        assertTrue(gotWidget.appKey.isEmpty());
        WidgetLayout.Placement gotApp = again.findApp("com.x/.Main#0");
        assertEquals(2, gotApp.col);
        assertEquals(3, gotApp.row);
        assertTrue(gotApp.isApp());
    }

    @Test
    public void anAppIconIsNotAWidgetNumber() {
        WidgetLayout layout = WidgetLayout.empty().with(at(7, WidgetLayout.DESKTOP, 80))
                .with(WidgetLayout.Placement.app("a"));
        assertEquals(new LinkedHashSet<>(Arrays.asList(7)), layout.ids());
        assertNull("no widget has number 0", layout.find(0));
        assertEquals(1, layout.without(0).findApp("a") == null ? 0 : 1);
        assertNull(layout.withoutApp("a").findApp("a"));
        assertEquals(7, layout.withoutApp("a").find(7).id);
    }

    @Test
    public void replacingKeepsTheOrderAndTheOtherThings() {
        WidgetLayout.Placement one = at(1, WidgetLayout.DESKTOP, 80).withCells(0, 0, 2, 1);
        WidgetLayout.Placement app = WidgetLayout.Placement.app("a").withCells(2, 0, 1, 1);
        WidgetLayout layout = WidgetLayout.empty().with(one).with(app);
        WidgetLayout moved = layout.replacing(app, app.withCells(3, 3, 1, 1));
        assertEquals(1, moved.in(WidgetLayout.DESKTOP).get(0).id);
        assertEquals(3, moved.findApp("a").col);
        assertEquals("the other thing is untouched", 0, moved.find(1).col);
    }

    @Test
    public void aDamagedGridEntryIsLeftOut() {
        WidgetLayout layout = WidgetLayout.parse("1,desktop,80,0,0,x,1,;2,desktop,80,0,0,1,1,;3,desktop,80,0");
        assertEquals(new LinkedHashSet<>(Arrays.asList(2)), layout.ids());
    }

    @Test
    public void aWidgetCanBeMovedWithinItsDrawerAndTheOthersShiftAlong() {
        WidgetLayout layout = WidgetLayout.empty()
                .with(new WidgetLayout.Placement(1, "ASSISTANT", 100))
                .with(new WidgetLayout.Placement(2, "ASSISTANT", 100))
                .with(new WidgetLayout.Placement(3, "ASSISTANT", 100));
        assertEquals("2,3,1", ids(layout.movedTo(1, 2).in("ASSISTANT")));
        assertEquals("3,1,2", ids(layout.movedTo(3, 0).in("ASSISTANT")));
        assertEquals("1,2,3", ids(layout.movedTo(2, 1).in("ASSISTANT")));
        assertEquals("a place past the end puts it last", "1,3,2",
                ids(layout.movedTo(2, 99).in("ASSISTANT")));
    }

    @Test
    public void movingAWidgetLeavesOtherDrawersAndTheDesktopAlone() {
        WidgetLayout layout = WidgetLayout.empty()
                .with(new WidgetLayout.Placement(1, "ASSISTANT", 100))
                .with(new WidgetLayout.Placement(7, "MUSIC", 100))
                .with(new WidgetLayout.Placement(2, "ASSISTANT", 100))
                .with(new WidgetLayout.Placement(8, WidgetLayout.DESKTOP, 100));
        WidgetLayout moved = layout.movedTo(1, 1);
        assertEquals("2,1", ids(moved.in("ASSISTANT")));
        assertEquals("7", ids(moved.in("MUSIC")));
        assertEquals("8", ids(moved.in(WidgetLayout.DESKTOP)));
        assertEquals("the other places keep their spot in the saved list",
                "2,ASSISTANT,100;7,MUSIC,100;1,ASSISTANT,100;8,desktop,100", moved.format());
        assertEquals("the old layout is never changed", "1,2", ids(layout.in("ASSISTANT")));
    }

    @Test
    public void movingAWidgetThatIsNotThereChangesNothing() {
        WidgetLayout layout = WidgetLayout.empty().with(new WidgetLayout.Placement(1, "ASSISTANT", 100));
        assertEquals(layout.format(), layout.movedTo(99, 0).format());
    }

    private static String ids(java.util.List<WidgetLayout.Placement> placed) {
        StringBuilder text = new StringBuilder();
        for (WidgetLayout.Placement each : placed) {
            text.append(text.length() == 0 ? "" : ",").append(each.id);
        }
        return text.toString();
    }

    @Test
    public void aLayoutSavedUnderTheOldDogNamesIsReadUnderTheNewOnes() {
        // The two shapes an older build wrote: three fields, and eight for a desktop app or grid widget.
        WidgetLayout layout = WidgetLayout.parse("7,PLUM,160;8,ROSE,120;9,LUNA,100;4,MUSIC,100;"
                + "5,desktop,100,0,1,2,2,");
        assertEquals("7", ids(layout.in("ASSISTANT")));
        assertEquals("8", ids(layout.in("LIBRARIAN")));
        assertEquals("9", ids(layout.in("GUARDIAN")));
        assertEquals("4", ids(layout.in("MUSIC")));
        assertEquals(0, layout.in("PLUM").size());
        assertEquals("what is saved next time uses the new names",
                "7,ASSISTANT,160;8,LIBRARIAN,120;9,GUARDIAN,100;4,MUSIC,100;5,desktop,100,0,1,2,2,",
                layout.format());
    }
}
