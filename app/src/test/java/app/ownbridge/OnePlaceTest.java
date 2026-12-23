// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** A widget carried from the desktop into a drawer, and undo on either side. */
public class OnePlaceTest {
    private static final String DESKTOP = WidgetLayout.DESKTOP;
    private static final List<String> SHOWN = Arrays.asList(DESKTOP, "MUSIC", "HEALTH");

    private final Map<String, LayoutHistory> all = new LinkedHashMap<>();

    /** Widgets 1 and 2 on the desktop, 3 in Music. */
    @Before
    public void start() {
        all.put(DESKTOP, LayoutHistory.start());
        all.put("MUSIC", LayoutHistory.start());
        all.put("HEALTH", LayoutHistory.start());
        add(DESKTOP, 1);
        add(DESKTOP, 2);
        add("MUSIC", 3);
    }

    private void add(String place, int id) {
        LayoutHistory history = all.get(place);
        WidgetLayout.Placement added = new WidgetLayout.Placement(id, place, 100);
        history.commit("Added " + id, history.current().with(
                place.equals(DESKTOP) ? added.withCells(0, id, 2, 1) : added));
    }

    private void remove(String place, int id) {
        all.get(place).commit("Removed " + id, all.get(place).current().without(id));
    }

    private void undo(String place) {
        OnePlace.goTo(all, place, all.get(place).position() - 1, SHOWN);
    }

    private void redo(String place) {
        OnePlace.goTo(all, place, all.get(place).position() + 1, SHOWN);
    }

    private void move(int id, String to) {
        OnePlace.move(all, id, to, 200, "Moved " + id + " to " + to);
    }

    private String ids(String place) {
        return all.get(place).current().ids().toString();
    }

    private void expect(String desktop, String music) {
        assertEquals("desktop", desktop, ids(DESKTOP));
        assertEquals("music", music, ids("MUSIC"));
    }

    @Test
    public void aMovedWidgetIsLastInTheDrawerAndOffTheDesktop() {
        move(1, "MUSIC");
        expect("[2]", "[3, 1]");
        WidgetLayout.Placement moved = all.get("MUSIC").current().find(1);
        assertEquals("MUSIC", moved.place);
        assertEquals(200, moved.heightDp);
        assertEquals("1,MUSIC,200 is all that is saved", "3,MUSIC,100;1,MUSIC,200",
                all.get("MUSIC").current().format());
    }

    @Test
    public void undoOnTheDesktopTakesItOutOfTheDrawerAndRedoPutsItIn() {
        String before = all.get(DESKTOP).current().format();
        move(1, "MUSIC");
        undo(DESKTOP);
        expect("[1, 2]", "[3]");
        assertEquals("on its old cells", before, all.get(DESKTOP).current().format());
        redo(DESKTOP);
        expect("[2]", "[3, 1]");
    }

    @Test
    public void undoInTheDrawerPutsItBackOnTheDesktopAndRedoTakesItAgain() {
        move(1, "MUSIC");
        undo("MUSIC");
        expect("[1, 2]", "[3]");
        redo("MUSIC");
        expect("[2]", "[3, 1]");
    }

    @Test
    public void undoInTheDrawerAfterTheDesktopWasChangedKeepsThatChange() {
        move(1, "MUSIC");
        add(DESKTOP, 4);
        undo("MUSIC");
        expect("[2, 4, 1]", "[3]");
        assertEquals("on the cells it had", 1, all.get(DESKTOP).current().find(1).row);
    }

    @Test
    public void undoOnTheDesktopAfterTheDrawerWasChangedKeepsThatChange() {
        move(1, "MUSIC");
        add("MUSIC", 4);
        undo(DESKTOP);
        expect("[1, 2]", "[3, 4]");
    }

    @Test
    public void undoingOlderThingsAfterAnUndoneMoveLeavesTheDrawerAlone() {
        move(1, "MUSIC");
        undo(DESKTOP);
        undo(DESKTOP); // Adding 2.
        undo(DESKTOP); // Adding 1.
        expect("[]", "[3]");
    }

    @Test
    public void undoingAnAddInADrawerTakesItOffAndNotToTheDesktop() {
        undo("MUSIC");
        expect("[1, 2]", "[]");
    }

    @Test
    public void redoOfTheBinIsNotTakenForAMove() {
        move(1, "MUSIC");
        undo(DESKTOP);
        remove(DESKTOP, 1);
        undo(DESKTOP);
        redo(DESKTOP);
        expect("[2]", "[3]");
        remove("MUSIC", 3);
        undo("MUSIC");
        redo("MUSIC");
        expect("[2]", "[]");
    }

    @Test
    public void aDrawerThatIsNotShownNeverGetsAWidgetBack() {
        move(1, "MUSIC");
        undo(DESKTOP);
        OnePlace.goTo(all, DESKTOP, all.get(DESKTOP).position() + 1, Arrays.asList(DESKTOP, "HEALTH"));
        expect("[2]", "[3]");
    }

    @Test
    public void theDrawerStillHoldsWhatTheDesktopHasForgotten() {
        move(1, "MUSIC");
        for (int i = 0; i < 2 * LayoutHistory.MAX_VERSIONS; i++) {
            add(DESKTOP, 100 + i);
        }
        assertFalse("the desktop has forgotten it", all.get(DESKTOP).allIds().contains(1));
        assertTrue(OnePlace.heldIds(all.values()).contains(1));
    }

    @Test
    public void movingWhatIsNotOnTheDesktopOrToNowhereChangesNothing() {
        move(9, "MUSIC");
        move(1, "GONE");
        move(1, DESKTOP);
        expect("[1, 2]", "[3]");
        assertNull(all.get("GONE"));
        assertNotNull(all.get("MUSIC"));
    }

    /** Thousands of random steps: no widget is ever in two places at once. */
    @Test
    public void whateverIsDoneNoWidgetIsInTwoPlaces() {
        Random random = new Random(43);
        String[] places = {DESKTOP, "MUSIC", "HEALTH"};
        int next = 10;
        for (int step = 0; step < 20000; step++) {
            String place = places[random.nextInt(3)];
            Integer[] here = all.get(place).current().ids().toArray(new Integer[0]);
            switch (random.nextInt(6)) {
                case 0:
                    add(place, next++);
                    break;
                case 1:
                    if (here.length > 0) {
                        remove(place, here[random.nextInt(here.length)]);
                    }
                    break;
                case 2:
                    if (place.equals(DESKTOP) && here.length > 0) {
                        int id = here[random.nextInt(here.length)];
                        move(id, places[1 + random.nextInt(2)]);
                        assertNull(all.get(DESKTOP).current().find(id));
                    }
                    break;
                case 3:
                    if (all.get(place).canRedo()) {
                        redo(place);
                    }
                    break;
                default:
                    if (all.get(place).canUndo()) {
                        undo(place);
                    }
            }
            int total = 0;
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (LayoutHistory each : all.values()) {
                total += each.current().ids().size();
                seen.addAll(each.current().ids());
            }
            assertEquals("step " + step, seen.size(), total);
        }
    }
}
