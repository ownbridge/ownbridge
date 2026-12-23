// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

public class LayoutHistoryTest {
    private static WidgetLayout withWidgets(int... ids) {
        WidgetLayout layout = WidgetLayout.empty();
        for (int id : ids) {
            layout = layout.with(new WidgetLayout.Placement(id, "ASSISTANT", 120));
        }
        return layout;
    }

    @Test
    public void startsEmptyWithNothingToUndo() {
        LayoutHistory history = LayoutHistory.start();
        assertTrue(history.current().ids().isEmpty());
        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
    }

    @Test
    public void undoAndRedoWalkBackAndForward() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added one", withWidgets(1));
        history.commit("Added two", withWidgets(1, 2));

        assertEquals("Added two", history.undoLabel());
        history.undo();
        assertEquals(Collections.singleton(1), history.current().ids());
        assertEquals("Added two", history.redoLabel());
        history.redo();
        assertEquals(new HashSet<>(Arrays.asList(1, 2)), history.current().ids());
    }

    @Test
    public void aWidgetTakenOffStaysInTheHistorySoUndoCanBringItBack() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added one", withWidgets(1));
        assertTrue("nothing to give back", history.commit("Removed one", withWidgets()).isEmpty());
        assertTrue(history.allIds().contains(1));
        history.undo();
        assertEquals(Collections.singleton(1), history.current().ids());
    }

    @Test
    public void aChangeAfterUndoEndsTheRedoTrailAndReturnsTheIdsLost() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added one", withWidgets(1));
        history.commit("Added two", withWidgets(1, 2));
        history.undo();

        assertEquals("widget 2 can no longer be brought back",
                Collections.singleton(2), history.commit("Added three", withWidgets(1, 3)));
        assertFalse(history.canRedo());
        assertEquals("Added three", history.undoLabel());
    }

    @Test
    public void theSameLayoutIsNotANewVersion() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added one", withWidgets(1));
        history.commit("Nothing really", withWidgets(1));
        assertEquals(Arrays.asList("Start", "Added one"), history.labels());
    }

    @Test
    public void onlyTheLastVersionsAreKeptAndLostWidgetsAreReported() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added 1", withWidgets(1));
        history.commit("Removed 1", withWidgets());
        HashSet<Integer> lost = new HashSet<>();
        for (int i = 0; i < LayoutHistory.MAX_VERSIONS; i++) {
            // Each step adds a new widget, then takes it away again.
            lost.addAll(history.commit("Added " + (i + 2), withWidgets(i + 2)));
            lost.addAll(history.commit("Removed " + (i + 2), withWidgets()));
        }
        assertEquals(LayoutHistory.MAX_VERSIONS, history.labels().size());
        assertTrue("widget 1 fell out of the history", lost.contains(1));
        assertFalse(history.allIds().contains(1));
        assertEquals(LayoutHistory.MAX_VERSIONS - 1, history.position());
    }

    @Test
    public void survivesSaveAndLoadWithItsPlaceInTheTrail() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added one", withWidgets(1));
        history.commit("Added two", withWidgets(1, 2));
        history.undo();

        LayoutHistory again = LayoutHistory.parse(history.format());
        assertEquals(history.format(), again.format());
        assertEquals(Collections.singleton(1), again.current().ids());
        assertTrue(again.canRedo());
        assertEquals("Added two", again.redoLabel());
    }

    @Test
    public void damagedTextGivesAFreshStart() {
        LayoutHistory history = LayoutHistory.parse("at=banana\nnothing useful");
        assertTrue(history.current().ids().isEmpty());
        assertFalse(history.canUndo());
        assertEquals(Collections.singletonList("Start"), history.labels());
    }

    @Test
    public void aSavedPlaceBeyondTheTrailIsBroughtBackInside() {
        LayoutHistory history = LayoutHistory.parse("at=99\nStart\t\nAdded\t1,ASSISTANT,80");
        assertEquals(1, history.position());
    }

    @Test
    public void jumpingGoesStraightToAVersion() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added one", withWidgets(1));
        history.commit("Added two", withWidgets(1, 2));
        history.jumpTo(0);
        assertTrue(history.current().ids().isEmpty());
        history.jumpTo(2);
        assertEquals(new HashSet<>(Arrays.asList(1, 2)), history.current().ids());
    }

    @Test
    public void labelsCannotBreakTheSavedFormat() {
        LayoutHistory history = LayoutHistory.start();
        history.commit("Added\tClock\nwidget", withWidgets(1));
        LayoutHistory again = LayoutHistory.parse(history.format());
        assertEquals("Added Clock widget", again.undoLabel());
        assertEquals(Collections.singleton(1), again.current().ids());
    }

    @Test
    public void aHistoryCanStartFromAnExistingLayout() {
        WidgetLayout layout = WidgetLayout.empty().with(new WidgetLayout.Placement(7, "GUARDIAN", 160));
        LayoutHistory history = LayoutHistory.startingWith(layout);
        assertEquals(layout.format(), history.current().format());
        assertFalse("nothing to undo before anything is done", history.canUndo());
        assertTrue(history.allIds().contains(7));
    }

    @Test
    public void aLabelThatLooksLikeThePositionLineSurvivesSaving() {
        WidgetLayout one = WidgetLayout.empty().with(new WidgetLayout.Placement(1, "GUARDIAN", 160));
        LayoutHistory history = LayoutHistory.start();
        history.commit("at=Clock", one);
        LayoutHistory again = LayoutHistory.parse(history.format());
        assertEquals(one.format(), again.current().format());
        assertEquals(history.labels(), again.labels());
    }
}
