// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Collections;

public class SummaryCountTest {
    private static SummaryCount of(int waiting, boolean mayBeMore) {
        SummaryLines lines = SummaryLines.none();
        SummaryLines some = new SummaryLines(
                Collections.singletonList(SummaryBookTest.item("a", "Hello", 1)), OwnerLists.NONE);
        for (int i = 0; i < waiting; i++) {
            lines.peopleAndApps.add(some.peopleAndApps.get(0));
        }
        return SummaryCount.of(lines, mayBeMore);
    }

    @Test
    public void nothingNewIsOnlySaidIfAllIsWell() {
        for (GuardianState.Status each : GuardianState.Status.values()) {
            assertEquals(SummaryCount.Says.NOTHING_NEW, of(0, false).says(GuardianState.Status.AWAKE, true));
            SummaryCount.Says expected = each == GuardianState.Status.NOT_SET_UP
                    ? SummaryCount.Says.NOTHING_YET : SummaryCount.Says.NOT_KNOWN;
            assertEquals(expected, of(0, false).says(each, false));
            assertEquals(expected, SummaryCount.NOT_KNOWN.says(each, false));
        }
        assertEquals("a part of it will not open", SummaryCount.Says.NOT_KNOWN,
                of(0, true).says(GuardianState.Status.AWAKE, true));
        assertEquals("nobody has looked", SummaryCount.Says.NOT_KNOWN,
                SummaryCount.NOT_KNOWN.says(GuardianState.Status.AWAKE, true));
    }

    @Test
    public void whatWaitsIsAlwaysSaid() {
        for (GuardianState.Status each : GuardianState.Status.values()) {
            assertEquals(SummaryCount.Says.NEW, of(2, false).says(each, false));
        }
        assertEquals(2, of(2, false).waiting);
    }

    @Test
    public void whatIsForTheOwnerCountsBeforeTheRest() {
        SummaryLines lines = SummaryLines.none();
        lines.forYou.add(new SummaryLines(
                Collections.singletonList(SummaryBookTest.item("a", "Hello", 1)), OwnerLists.NONE)
                .peopleAndApps.get(0));
        SummaryCount count = SummaryCount.of(lines, false);
        assertEquals(SummaryCount.Says.FOR_YOU, count.says(GuardianState.Status.AWAKE, true));
        assertEquals(1, count.forYou);
    }

    @Test
    public void beforeAnythingCameInItSaysNothingYet() {
        assertEquals(SummaryCount.Says.NOTHING_YET,
                SummaryCount.NOTHING_KEPT.says(GuardianState.Status.AWAKE, false));
        assertEquals(SummaryCount.Says.NOT_KNOWN,
                SummaryCount.NOTHING_KEPT.says(GuardianState.Status.ASLEEP, false));
        assertEquals(SummaryCount.Says.NOT_KNOWN,
                SummaryCount.NOTHING_KEPT.says(GuardianState.Status.SWITCHED_OFF, false));
    }
}
