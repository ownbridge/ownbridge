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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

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
        goTo(place, all.get(place).position() - 1, SHOWN);
    }

    private void redo(String place) {
        goTo(place, all.get(place).position() + 1, SHOWN);
    }

    private void move(int id, String to) {
        onePlace(SHOWN).move(id, to, 200);
    }

    private void goTo(String place, int version, List<String> shown) {
        onePlace(shown).goTo(place, version);
    }

    private OnePlace onePlace(List<String> shown) {
        return new OnePlace(all, shown, (id, to) -> "Moved " + id + " to " + to);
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
    public void redoIntoATabThatWasRemovedLeavesTheWidgetOnTheDesktop() {
        move(1, "MUSIC");
        undo(DESKTOP);
        List<String> withoutMusic = Arrays.asList(DESKTOP, "HEALTH");
        goTo(DESKTOP, all.get(DESKTOP).position() + 1, withoutMusic);
        expect("[2, 1]", "[3]");
        goTo(DESKTOP, all.get(DESKTOP).position() - 1, withoutMusic);
        expect("[1, 2]", "[3]");
        undoToTheStart(withoutMusic);
    }

    @Test
    public void undoDoesNotGetStuckWhenTheTabItCameBackFromIsGone() {
        move(1, "MUSIC");
        add(DESKTOP, 4);
        undo("MUSIC");
        undoToTheStart(Arrays.asList(DESKTOP, "HEALTH"));
    }

    private void undoToTheStart(List<String> shown) {
        for (int i = all.get(DESKTOP).position() - 1; i >= 0; i--) {
            goTo(DESKTOP, i, shown);
            assertEquals("undo is stuck", i, all.get(DESKTOP).position());
        }
        assertEquals("[]", ids(DESKTOP));
    }

    @Test
    public void aFarJumpGoesByTheLastThingThatHappenedToAWidget() {
        move(1, "MUSIC");
        undo(DESKTOP);
        remove(DESKTOP, 1);
        add(DESKTOP, 4);
        redo("MUSIC");
        undo("MUSIC");
        move(1, "HEALTH");
        int newest = all.get(DESKTOP).position();
        goTo(DESKTOP, 2, SHOWN);
        assertEquals("[1, 2]", ids(DESKTOP));
        goTo(DESKTOP, newest, SHOWN);
        assertEquals("[1]", ids("HEALTH"));
    }

    @Test
    public void undoAfterRedoingAnOldAddPutsTheWidgetBackInItsDrawer() {
        move(1, "MUSIC");
        goTo(DESKTOP, 0, SHOWN);
        expect("[]", "[3, 1]");
        redo(DESKTOP);
        expect("[1]", "[3]");
        undo(DESKTOP);
        expect("[]", "[3, 1]");
    }

    @Test
    public void aPlainUndoAndRedoOfAMoveAddNoVersions() {
        move(1, "MUSIC");
        List<String> before = all.get("MUSIC").labels();
        undo(DESKTOP);
        redo(DESKTOP);
        undo("MUSIC");
        redo("MUSIC");
        assertEquals(before, all.get("MUSIC").labels());
        assertEquals(4, all.get(DESKTOP).labels().size());
    }

    @Test
    public void aFullHistoryAtItsStartTakesInAWidgetAndStaysThere() {
        for (int i = 0; i < LayoutHistory.MAX_VERSIONS; i++) {
            add("MUSIC", 100 + i);
        }
        goTo("MUSIC", 0, SHOWN);
        move(1, "HEALTH");
        LayoutHistory music = all.get("MUSIC");
        music.slipIn("Moved 9", new LayoutHistory.Move(9, DESKTOP),
                layout -> layout.with(new WidgetLayout.Placement(9, "MUSIC", 100)));
        assertEquals(LayoutHistory.MAX_VERSIONS, music.labels().size());
        assertEquals(1, music.position());
        assertNotNull(music.current().find(9));
        undo("MUSIC");
        assertNull(music.current().find(9));
    }

    @Test
    public void redoOnTheDesktopAfterTheDrawerWasChangedMovesItAgain() {
        move(1, "MUSIC");
        add("MUSIC", 4);
        undo(DESKTOP);
        redo(DESKTOP);
        expect("[2]", "[3, 4, 1]");
    }

    @Test
    public void farBackAndForwardInTheListOfVersionsKeepsTheWidget() {
        move(1, "MUSIC");
        add(DESKTOP, 4);
        goTo(DESKTOP, 2, SHOWN);
        expect("[1, 2]", "[3]");
        goTo(DESKTOP, 4, SHOWN);
        expect("[2, 4]", "[3, 1]");
    }

    @Test
    public void undoInTheDrawerAndThenOnTheDesktopSendsItToTheDrawerAgain() {
        move(1, "MUSIC");
        add(DESKTOP, 4);
        undo("MUSIC");
        undo(DESKTOP);
        expect("[2, 4]", "[3, 1]");
    }

    @Test
    public void undoInTheDrawerWorksWhenTheDesktopHasForgottenTheWidget() {
        move(1, "MUSIC");
        for (int i = 0; i < LayoutHistory.MAX_VERSIONS + 5; i++) {
            add(DESKTOP, 100 + i);
        }
        undo("MUSIC");
        assertNotNull(all.get(DESKTOP).current().find(1));
        assertEquals("not on a cell yet", -1, all.get(DESKTOP).current().find(1).row);
        assertEquals("[3]", ids("MUSIC"));
    }

    @Test
    public void undoHereLeavesWhatCanBeRedoneThere() {
        move(1, "MUSIC");
        add("MUSIC", 4);
        add("MUSIC", 5);
        undo("MUSIC");
        undo(DESKTOP);
        expect("[1, 2]", "[3, 4]");
        assertTrue("widget 5 would go back to Android", OnePlace.heldIds(all.values()).contains(5));
        redo("MUSIC");
        expect("[1, 2]", "[3, 4, 5]");
    }

    @Test
    public void whereAWidgetCameFromIsSavedAndAnOlderBuildCanReadTheRest() {
        move(1, "MUSIC");
        String saved = all.get("MUSIC").format();
        assertTrue(saved, saved.contains("\nmove=1,desktop\nMoved 1 to MUSIC\t"));
        for (String place : SHOWN) {
            all.put(place, LayoutHistory.parse(all.get(place).format()));
        }
        assertEquals(saved, all.get("MUSIC").format());
        undo("MUSIC");
        expect("[1, 2]", "[3]");
        for (String line : saved.split("\n")) { // 0.3.52 leaves out every line without a tab.
            assertEquals(line, line.startsWith("move=") || line.startsWith("at="), !line.contains("\t"));
        }
        assertEquals("[3]", LayoutHistory.parse("at=9\nmove=x\nmove=1\nmove=1,2,3\nA\t3,MUSIC,100")
                .current().ids().toString());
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

    /**
     * Thousands of random steps, also far jumps, and Health is now and then hidden. A widget is never
     * in two places, and it only goes from the screen by the step that added it or removed it.
     */
    @Test
    public void whateverIsDoneAWidgetIsInOnePlaceAndNeverGetsLost() {
        int moved = 0;
        for (int seed = 0; seed < 60; seed++) {
            all.clear();
            start();
            Random random = new Random(seed);
            int next = 10;
            for (int step = 0; step < 1500; step++) {
                List<String> shown = random.nextInt(4) == 0 ? Arrays.asList(DESKTOP, "MUSIC") : SHOWN;
                String place = shown.get(random.nextInt(shown.size()));
                Integer[] here = all.get(place).current().ids().toArray(new Integer[0]);
                int one = here.length == 0 ? -1 : here[random.nextInt(here.length)];
                Set<Integer> before = onScreen();
                Set<Integer> mayGo = new HashSet<>();
                int what = random.nextInt(9);
                if (what == 0) {
                    add(place, next++);
                } else if (what == 1 && one > 0) {
                    remove(place, one);
                    mayGo.add(one);
                } else if (what <= 3 && one > 0 && place.equals(DESKTOP)) {
                    onePlace(shown).move(one, shown.get(1 + random.nextInt(shown.size() - 1)), 200);
                    moved++;
                } else {
                    LayoutHistory history = all.get(place);
                    int versions = history.labels().size();
                    int to = what < 6 ? history.position() - 1 : what < 8 ? history.position() + 1
                            : random.nextInt(versions);
                    to = Math.max(0, Math.min(versions - 1, to));
                    mayGo = lastAddedOrRemoved(history, to);
                    goTo(place, to, shown);
                    if (shown == SHOWN) {
                        assertEquals("seed " + seed + ", step " + step, to, history.position());
                    }
                    assertTrue(all.get(place).labels().size() <= LayoutHistory.MAX_VERSIONS);
                }
                Set<Integer> lost = new HashSet<>(before);
                lost.removeAll(onScreen()); // This also checks that none is in two places.
                lost.removeAll(mayGo);
                assertTrue("seed " + seed + ", step " + step + ": lost " + lost, lost.isEmpty());
                for (Map.Entry<String, LayoutHistory> each : all.entrySet()) {
                    each.setValue(LayoutHistory.parse(each.getValue().format())); // As after a restart.
                }
            }
        }
        assertTrue("hardly anything was moved", moved > 5000);
    }

    /** The widgets whose last leaving, on the way to a version, is by their own add or removal. */
    private static Set<Integer> lastAddedOrRemoved(LayoutHistory history, int to) {
        Set<Integer> found = new HashSet<>();
        int step = to < history.position() ? -1 : 1;
        for (int id : history.current().ids()) {
            for (int i = to; i != history.position(); i -= step) {
                if (history.at(i).find(id) == null && history.at(i - step).find(id) != null) {
                    String label = history.labels().get(Math.max(i, i - step));
                    if (label.equals((step < 0 ? "Added " : "Removed ") + id)) {
                        found.add(id);
                    }
                    break;
                }
            }
        }
        return found;
    }

    private Set<Integer> onScreen() {
        Set<Integer> seen = new HashSet<>();
        for (LayoutHistory each : all.values()) {
            for (int id : each.current().ids()) {
                assertTrue(id + " is in two places", seen.add(id));
            }
        }
        return seen;
    }
}
