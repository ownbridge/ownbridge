// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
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

    private static SummaryCount ofItems(SummaryItem... newestFirst) {
        return SummaryCount.of(new SummaryLines(Arrays.asList(newestFirst), OwnerLists.NONE), false);
    }

    /** For the sign on the home screen. */
    @Test
    public void theReminderThatComesFirstIsKnownAndHowManyThereAre() {
        SummaryItem mail = SummaryBookTest.item("mail", "One", 1);
        SummaryItem chat = SummaryBookTest.item("chat", "Two", 2);
        SummaryItem shop = SummaryBookTest.item("shop", "Three", 3);
        SummaryCount none = ofItems(shop, chat.asSeen(), mail.asDone(5));
        assertEquals(0, none.reminders);
        assertEquals(0, none.remindAt);
        assertEquals("", none.remindApp);

        SummaryCount two = ofItems(shop, chat.asLater(2_000), mail.asLater(1_000));
        assertEquals(2, two.reminders);
        assertEquals("mail", two.remindApp);
        assertEquals(1_000, two.remindAt);
        assertEquals("what is in Later does not wait", 1, two.waiting);

        SummaryCount together = ofItems(shop, chat.asLater(1_000), mail.asLater(1_000));
        assertEquals("the same time is one reminder", 1, together.reminders);
        assertEquals("the newest of them", "chat", together.remindApp);
    }

    @Test
    public void whatCameBackIsForTheOwnerAndNoLongerStillToCome() {
        SummaryCount count = ofItems(SummaryBookTest.item("shop", "New", 2),
                SummaryBookTest.item("mail", "Old", 1).asLater(1_000).asBack(1_500));
        assertEquals(1, count.forYou);
        assertEquals(2, count.waiting);
        assertEquals(0, count.reminders);
    }

    /** Then it is on a line higher up on the page, and it still comes back. */
    @Test
    public void aReminderOnALineWithSomethingNewCountsToo() {
        SummaryCount count = ofItems(SummaryBookTest.item("mail", "New", 2),
                SummaryBookTest.item("mail", "Old", 1).asLater(1_000));
        assertEquals(1, count.reminders);
        assertEquals("mail", count.remindApp);
    }

    @Test
    public void nothingIsSaidAboutRemindersThatNobodyCouldLookFor() {
        assertEquals(0, SummaryCount.NOT_KNOWN.reminders);
        assertEquals(0, SummaryCount.NOTHING_KEPT.reminders);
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
