// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class KeyListTest {
    @Test
    public void keepsOrderThroughSaveAndLoad() {
        KeyList list = KeyList.parse("", 4);
        list.add("b");
        list.add("a");
        assertEquals(Arrays.asList("b", "a"), KeyList.parse(list.format(), 4).keys());
    }

    @Test
    public void refusesMoreThanItsLimit() {
        KeyList list = KeyList.parse("a\nb", 2);
        assertFalse(list.add("c"));
        assertTrue("adding what is already there is fine", list.add("a"));
        assertEquals(Arrays.asList("a", "b"), list.keys());
    }

    @Test
    public void removedAppsDoNotHoldAPlace() {
        KeyList list = KeyList.parse("gone\nb", 2);
        list.makeRoom(Collections.singleton("b"));
        assertTrue(list.add("c"));
        assertEquals(Arrays.asList("b", "c"), list.keys());
    }

    @Test
    public void appsThatAreGoneKeepTheirPlaceWhileThereIsRoom() {
        KeyList list = KeyList.parse("gone\nb\ngone too", 4);
        list.makeRoom(Collections.singleton("b"));
        assertEquals(3, list.keys().size());
        assertEquals(1, list.countOf(Collections.singleton("b")));
        KeyList full = KeyList.parse("gone\nb\ngone too", 3);
        full.makeRoom(Collections.singleton("b"));
        assertEquals("only as many as needed, the last first", Arrays.asList("gone", "b"), full.keys());
    }

    @Test
    public void aKeyCanBeMovedForwardAndTheOthersShift() {
        KeyList list = KeyList.parse("a\nb\nc\nd", 8);
        assertTrue(list.insertAt("d", 1));
        assertEquals(Arrays.asList("a", "d", "b", "c"), list.keys());
    }

    @Test
    public void aKeyCanBeMovedBackAndTheOthersShift() {
        KeyList list = KeyList.parse("a\nb\nc\nd", 8);
        assertTrue(list.insertAt("a", 2));
        assertEquals(Arrays.asList("b", "c", "a", "d"), list.keys());
    }

    @Test
    public void aNewKeyIsSlippedInAtItsPlace() {
        KeyList list = KeyList.parse("a\nb", 8);
        assertTrue(list.insertAt("x", 1));
        assertEquals(Arrays.asList("a", "x", "b"), list.keys());
    }

    @Test
    public void aPlacePastTheEndPutsTheKeyLastAndBeforeTheStartFirst() {
        KeyList list = KeyList.parse("a\nb", 8);
        list.insertAt("x", 99);
        list.insertAt("y", -3);
        assertEquals(Arrays.asList("y", "a", "b", "x"), list.keys());
    }

    @Test
    public void aFullListRefusesANewKeyButStillMovesOneItHolds() {
        KeyList list = KeyList.parse("a\nb", 2);
        assertFalse(list.insertAt("x", 0));
        assertEquals(Arrays.asList("a", "b"), list.keys());
        assertTrue(list.insertAt("b", 0));
        assertEquals(Arrays.asList("b", "a"), list.keys());
    }

    @Test
    public void thePreviewOrderLeavesTheListAlone() {
        java.util.List<String> keys = Arrays.asList("a", "b", "c");
        assertEquals(Arrays.asList("c", "a", "b"), KeyList.order(keys, "c", 0));
        assertEquals(Arrays.asList("a", "b", "c"), keys);
    }

    @Test
    public void thePlaceCountsInTheShownKeysWhenAGoneAppSitsInTheStoredList() {
        // "gone" is stored but not on screen. The finger chose the place after b.
        KeyList list = KeyList.parse("a\ngone\nb\nc", 8);
        assertTrue(list.insertAmong(Arrays.asList("a", "b", "c"), "x", 2));
        assertEquals(Arrays.asList("a", "b", "x", "c", "gone"), list.keys());
    }

    @Test
    public void pinsPastTheShownRowsFollowTheShownOnesAndAreKept() {
        KeyList list = KeyList.parse("a\nb\nc\nlater", 8);
        assertTrue(list.insertAmong(Arrays.asList("a", "b", "c"), "c", 0));
        assertEquals(Arrays.asList("c", "a", "b", "later"), list.keys());
    }

    @Test
    public void insertingAmongRefusesWhatWouldNotFitAndChangesNothing() {
        KeyList list = KeyList.parse("a\nb", 2);
        assertFalse(list.insertAmong(Arrays.asList("a", "b"), "x", 0));
        assertEquals(Arrays.asList("a", "b"), list.keys());
        assertTrue(list.insertAmong(Arrays.asList("a", "b"), "b", 0));
        assertEquals(Arrays.asList("b", "a"), list.keys());
    }

    @Test
    public void onlyWhatFitsIsKeptAndTheFirstOnesStay() {
        KeyList list = KeyList.parse("a\nb\nc\nd", 24);
        List<String> phone = Arrays.asList("a", "b", "c", "d");
        assertFalse("all fit", list.keepWhatFits(phone, 4));
        assertEquals(phone, list.keys());
        assertTrue(list.keepWhatFits(phone, 2));
        assertEquals(Arrays.asList("a", "b"), list.keys());
        assertTrue("no places at all", list.keepWhatFits(phone, 0));
        assertTrue(list.keys().isEmpty());
    }

    @Test
    public void anAppThatIsNotOnThePhoneKeepsOnlyAPlaceThatIsLeft() {
        List<String> phone = Arrays.asList("a", "b", "c");
        KeyList list = KeyList.parse("gone\na\nb\nc\ngone too", 24);
        assertTrue(list.keepWhatFits(phone, 4));
        assertEquals("the order stays", Arrays.asList("gone", "a", "b", "c"), list.keys());
        assertTrue("what the owner can see comes first", list.keepWhatFits(phone, 3));
        assertEquals(phone, list.keys());
    }

    @Test
    public void appsThatAreStillToBeInstalledKeepTheirPlaces() {
        KeyList list = KeyList.parse("x\ny\nz", 24);
        assertFalse(list.keepWhatFits(Collections.singleton("other"), 6));
        assertEquals(3, list.keys().size());
    }
}
