// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

/**
 * These lists are saved as places in a list: the lines of the log have all three, and the rules have the level.
 * If this test fails, old lines and rules would read wrongly, for example Show as Digest. Do not change it to make it
 * pass. Only add at the end, here too.
 */
public class SavedOrderTest {
    @Test
    public void theLevelsKeepTheirPlaces() {
        assertEquals("[RING, BUZZ, SHOW, DIGEST, LEFT_ALONE]", Arrays.toString(LogEntry.Level.values()));
    }

    @Test
    public void theReasonsToKeepNoWordsKeepTheirPlaces() {
        assertEquals("[NOTHING, CALL, ALARM, CODE, SECRET, CHOICES_UNREADABLE, NOT_UNDERSTOOD]",
                Arrays.toString(LogEntry.Withheld.values()));
    }

    @Test
    public void whetherItWasHiddenKeepsItsPlaces() {
        assertEquals("[NO, WOULD_BE, HIDDEN]", Arrays.toString(LogEntry.Hiding.values()));
    }

    @Test
    public void whereALineOfTheSummaryCameFromKeepsItsPlaces() {
        assertEquals("[PERSON, GROUP, APP, PROMO, EMAIL]", Arrays.toString(SummaryItem.Kind.values()));
    }

    @Test
    public void whatStandsOnAListKeepsItsPlaces() {
        assertEquals("[APP, KIND, CHAT]", Arrays.toString(OwnerLists.What.values()));
    }
}
