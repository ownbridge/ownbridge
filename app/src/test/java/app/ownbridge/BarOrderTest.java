// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class BarOrderTest {
    private static final List<String> LEFT = Arrays.asList("ASSISTANT", "LIBRARIAN", "GUARDIAN", "MUSIC");
    private static final List<String> RIGHT = Arrays.asList("CALENDAR", "HEALTH", "BUDGET", "NOTEPAD");

    private static String shown(String savedLeft, String savedRight, String saved) {
        return String.join(",", BarOrder.of(LEFT, savedLeft, RIGHT, savedRight, saved));
    }

    @Test
    public void aFirstStartHasTheLeftTabsThenTheRight() {
        assertEquals("ASSISTANT,LIBRARIAN,GUARDIAN,MUSIC,CALENDAR,HEALTH,BUDGET,NOTEPAD",
                shown("", "", ""));
    }

    @Test
    public void theOrdersOfTheOldTwoSidesCarryOver() {
        assertEquals("MUSIC,ASSISTANT,LIBRARIAN,GUARDIAN,NOTEPAD,HEALTH,CALENDAR,BUDGET",
                shown("MUSIC,ASSISTANT,LIBRARIAN,GUARDIAN", "NOTEPAD,HEALTH,CALENDAR,BUDGET", ""));
    }

    @Test
    public void anOldOrderUnderTheDogNamesCarriesOver() {
        assertEquals("GUARDIAN,ASSISTANT,MUSIC,LIBRARIAN,CALENDAR,HEALTH,BUDGET,NOTEPAD",
                shown("LUNA,PLUM,MUSIC,ROSE", "", ""));
    }

    @Test
    public void onceTheBarHasAnOrderOfItsOwnTheOldOnesNoLongerCount() {
        assertEquals("NOTEPAD,ASSISTANT,LIBRARIAN,GUARDIAN,MUSIC,CALENDAR,HEALTH,BUDGET",
                shown("MUSIC,GUARDIAN,ASSISTANT,LIBRARIAN", "",
                        "NOTEPAD,ASSISTANT,LIBRARIAN,GUARDIAN,MUSIC,CALENDAR,HEALTH,BUDGET"));
    }

    @Test
    public void everyTabIsAlwaysThereOnceWhateverWasSaved() {
        for (String damaged : new String[] {"", ",", ",,,", "MUSIC,MUSIC", "NOBODY", " MUSIC", "music",
                "BUDGET;HEALTH", "\n", "BUDGET,NOBODY,,ASSISTANT"}) {
            List<String> order = BarOrder.of(LEFT, damaged, RIGHT, damaged, damaged);
            assertEquals(damaged, 8, order.size());
            assertTrue(damaged, order.containsAll(LEFT) && order.containsAll(RIGHT));
        }
    }

    @Test
    public void savingKeepsTheOrderAndTheTabsOfALaterBuild() {
        List<String> order = Arrays.asList("MUSIC", "ASSISTANT");
        assertEquals("MUSIC,ASSISTANT,T1,T2", BarOrder.format(order, "ASSISTANT,T1,MUSIC,T2,T1"));
        assertEquals("MUSIC,ASSISTANT", BarOrder.format(order, ""));
        assertEquals("damage is not kept", "MUSIC,ASSISTANT", BarOrder.format(order, ", ,a b,;"));
    }

    @Test
    public void aTabThatCameWithAnUpdateIsFirstUntilTheOwnerMovesOne() {
        List<String> order = Arrays.asList("T1", "GUARDIAN", "SUMMARY");
        assertEquals(Arrays.asList("SUMMARY", "T1", "GUARDIAN"), BarOrder.newcomerFirst(order, "SUMMARY", ""));
        assertEquals(Arrays.asList("SUMMARY", "T1", "GUARDIAN"), BarOrder.newcomerFirst(order, "SUMMARY", "T1,GUARDIAN"));
        assertEquals(order, BarOrder.newcomerFirst(order, "SUMMARY", "T1,GUARDIAN,SUMMARY"));
        assertEquals("not there", Arrays.asList("T1"), BarOrder.newcomerFirst(Arrays.asList("T1"), "SUMMARY", ""));
    }

    @Test
    public void aTabThatIsOffKeepsItsPlaceWhenTheOthersMove() {
        List<String> all = Arrays.asList("A", "OFF", "B", "C", "LAST");
        assertEquals(Arrays.asList("C", "OFF", "A", "B", "LAST"), BarOrder.merged(all, Arrays.asList("C", "A", "B")));
        assertEquals(all, BarOrder.merged(all, Arrays.asList("A", "B", "C")));
        assertEquals("a tab that is not known is not lost", Arrays.asList("B", "OFF", "A", "C", "LAST", "NEW"),
                BarOrder.merged(all, Arrays.asList("B", "A", "C", "NEW")));
    }

    @Test
    public void aCarriedTabTakesItsPlaceAndTheOthersShift() {
        List<String> order = Arrays.asList("A", "B", "C", "D");
        assertEquals(Arrays.asList("B", "C", "A", "D"), BarOrder.moved(order, 0, 2));
        assertEquals(Arrays.asList("D", "A", "B", "C"), BarOrder.moved(order, 3, 0));
        assertEquals(order, BarOrder.moved(order, 1, 1));
    }

    @Test
    public void anIdIsNeverAnythingThatCouldBreakTheSavedText() {
        assertTrue(BarOrder.isId("T12_a"));
        for (String bad : new String[] {"", "a,b", "a;b", "a b", "a\nb", "é", "🎵"}) {
            assertFalse(bad, BarOrder.isId(bad));
        }
    }
}
