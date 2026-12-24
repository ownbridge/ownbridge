// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class BarPlacesTest {
    @Test
    public void anOldCompactListFillsThePlacesInOrder() {
        BarPlaces bar = BarPlaces.parse("a\nb\nc");
        assertEquals("a", bar.at(0));
        assertEquals("b", bar.at(1));
        assertEquals("c", bar.at(2));
        assertNull(bar.at(3));
    }

    @Test
    public void anEmptySavedBarHasFourEmptyPlaces() {
        BarPlaces bar = BarPlaces.parse("");
        assertTrue(bar.keys().isEmpty());
        assertEquals("places\n\n\n\n", bar.format());
    }

    @Test
    public void emptyPlacesSurviveSavingAndReading() {
        BarPlaces bar = BarPlaces.parse("a\nb\nc\nd");
        bar.remove("b");
        BarPlaces again = BarPlaces.parse(bar.format());
        assertEquals("a", again.at(0));
        assertNull("b's place stays empty and c does not slide left", again.at(1));
        assertEquals("c", again.at(2));
        assertEquals("d", again.at(3));
    }

    @Test
    public void addingFillsTheFirstEmptyPlaceAndAFullBarRefuses() {
        BarPlaces bar = BarPlaces.parse("a\nb\nc\nd");
        assertFalse(bar.add("e"));
        bar.remove("b");
        assertTrue(bar.add("e"));
        assertEquals("e", bar.at(1));
        assertTrue("already there is fine", bar.add("e"));
    }

    @Test
    public void droppingOnATakenPlaceSwapsAnAppThatIsAlreadyInTheBar() {
        BarPlaces bar = BarPlaces.parse("a\nb\nc");
        assertTrue(bar.drop("a", 2));
        assertEquals("c", bar.at(0));
        assertEquals("b", bar.at(1));
        assertEquals("a", bar.at(2));
    }

    @Test
    public void droppingAnAppFromOutsideReplacesWhatWasThere() {
        BarPlaces bar = BarPlaces.parse("a\nb\nc");
        assertTrue(bar.drop("x", 1));
        assertEquals("x", bar.at(1));
        assertFalse(bar.contains("b"));
        assertEquals("a", bar.at(0));
    }

    @Test
    public void droppingOnAnEmptyPlaceMovesAnAppAndLeavesItsOldPlaceEmpty() {
        BarPlaces bar = BarPlaces.parse("a\nb");
        assertTrue(bar.drop("a", 3));
        assertNull(bar.at(0));
        assertEquals("b", bar.at(1));
        assertEquals("a", bar.at(3));
    }

    @Test
    public void droppingOnItsOwnPlaceChangesNothingAndNoSuchPlaceIsRefused() {
        BarPlaces bar = BarPlaces.parse("a\nb");
        assertTrue(bar.drop("a", 0));
        assertEquals("a", bar.at(0));
        assertFalse(bar.drop("a", 4));
        assertFalse(bar.drop("a", -1));
    }

    @Test
    public void anAppThatIsGoneKeepsItsPlaceUntilThatIsNeeded() {
        BarPlaces bar = BarPlaces.parse("a\ngone\nc");
        assertTrue(bar.add("d", Arrays.asList("a", "c", "d", "e")));
        assertEquals("the empty place first", "d", bar.at(3));
        assertEquals("gone", bar.at(1));
        assertTrue(bar.add("e", Arrays.asList("a", "c", "d", "e")));
        assertEquals("e", bar.at(1));
        assertFalse(bar.add("f", Arrays.asList("a", "c", "d", "e", "f")));
    }

    @Test
    public void repeatsAreDropped() {
        BarPlaces repeated = BarPlaces.parse("places\na\na\n\n");
        assertEquals(Arrays.asList("a"), repeated.keys());
    }
}
