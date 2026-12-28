// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Which tabs are off the bar: on the first start, after a change, and whatever was saved. */
public class TabsOffTest {
    private static final List<String> FIXED = Arrays.asList("SUMMARY", "ASSISTANT", "LIBRARIAN", "GUARDIAN");

    /** OwnBridge's own four, and then these. */
    private static List<String> tabs(String... own) {
        List<String> order = new ArrayList<>(FIXED);
        order.addAll(Arrays.asList(own));
        return order;
    }

    private static String off(List<String> order, String saved) {
        return String.join(",", TabsOff.of(order, FIXED::contains, saved));
    }

    @Test
    public void onTheFirstStartOnlyTheTabThatDoesNotFitGoesOff() {
        String[] own = {"MUSIC", "CALENDAR", "HEALTH", "BUDGET", "NOTEPAD"};
        for (int count = 0; count <= 4; count++) {
            assertEquals(count + " of the owner's", "", off(tabs(Arrays.copyOf(own, count)), null));
        }
        assertEquals("NOTEPAD", off(tabs(own), null));
    }

    @Test
    public void itIsTheLastOfTheOwnersOwnAlsoWhenOneOfOursStandsAfterIt() {
        List<String> order = Arrays.asList("T1", "SUMMARY", "T2", "ASSISTANT", "T3", "T4", "T5", "LIBRARIAN", "GUARDIAN");
        assertEquals("T5", off(order, null));
    }

    @Test
    public void onceSavedTheOrderNoLongerDecides() {
        assertEquals("MUSIC", off(tabs("NOTEPAD", "MUSIC", "CALENDAR", "HEALTH", "BUDGET"), "MUSIC"));
        assertEquals("nothing off is remembered too", "", off(tabs("MUSIC"), ""));
        assertEquals("one of ours may be off", "GUARDIAN,MUSIC", off(tabs("MUSIC", "T1"), "GUARDIAN,MUSIC"));
    }

    @Test
    public void withTooFewLeftTheFirstComeBackOn() {
        assertEquals("GUARDIAN,MUSIC", off(tabs("MUSIC"), "SUMMARY,ASSISTANT,LIBRARIAN,GUARDIAN,MUSIC"));
        assertEquals("a tab of the owner's was removed", "ASSISTANT,LIBRARIAN,GUARDIAN",
                off(tabs("T1", "T2"), "SUMMARY,ASSISTANT,LIBRARIAN,GUARDIAN"));
    }

    @Test
    public void theLimitsOfTheSwitches() {
        assertTrue(TabsOff.maySwitch(true, 7));
        assertFalse(TabsOff.maySwitch(true, 8));
        assertTrue(TabsOff.maySwitch(false, 4));
        assertFalse(TabsOff.maySwitch(false, 3));
    }

    /** Whatever is saved, there are three to eight on the bar, and what is off is a tab that exists. */
    @Test
    public void noDamageBreaksTheLimits() {
        Random random = new Random(66);
        String[] pieces = {"SUMMARY", "ASSISTANT", "LIBRARIAN", "GUARDIAN", "T1", "T2", "T3", "T12", "NOBODY", ",", ",,",
                "\n", " ", "t1", "PLUM", ";"};
        for (int round = 0; round < 20_000; round++) {
            List<String> order = new ArrayList<>(FIXED);
            int own = random.nextInt(TabBook.MOST_OWN + 1);
            for (int i = 1; i <= own; i++) {
                order.add(random.nextInt(order.size() + 1), "T" + i);
            }
            StringBuilder saved = new StringBuilder();
            for (int i = random.nextInt(20); i > 0; i--) {
                saved.append(pieces[random.nextInt(pieces.length)]).append(random.nextInt(4) == 0 ? "" : ",");
            }
            List<String> off = TabsOff.of(order, FIXED::contains, random.nextInt(9) == 0 ? null : saved.toString());
            int on = order.size() - off.size();
            assertTrue(order + " " + saved + " leaves " + on, on >= TabsOff.LEAST && on <= TabBook.MOST);
            assertTrue(order.containsAll(off));
            assertEquals("said twice", off.size(), off.stream().distinct().count());
            assertEquals("a second look changes nothing", off, TabsOff.of(order, FIXED::contains, String.join(",", off)));
        }
    }
}
