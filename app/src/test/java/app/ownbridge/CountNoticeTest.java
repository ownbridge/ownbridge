// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** When our own silent notification is there. */
public class CountNoticeTest {
    private static SummaryCount upTo(int... numbers) {
        List<SummaryItem> items = new ArrayList<>();
        for (int each : numbers) {
            items.add(SummaryBookTest.item("app" + each, "Hello", each));
        }
        return SummaryCount.of(new SummaryLines(items, OwnerLists.NONE), false);
    }

    @Test
    public void itShowsOnlyWhatIsKnownAndOnlyIfItIsOn() {
        assertEquals(CountNotice.Do.SHOW, CountNotice.what(upTo(1, 2), true, 0, 2));
        assertEquals(CountNotice.Do.REMOVE, CountNotice.what(upTo(1, 2), false, 0, 2));
        assertEquals(CountNotice.Do.REMOVE, CountNotice.what(upTo(), true, 0, 2));
        assertEquals(CountNotice.Do.REMOVE, CountNotice.what(SummaryCount.NOTHING_KEPT, true, 0, 0));
        assertEquals("not a word while nobody can tell", CountNotice.Do.LEAVE,
                CountNotice.what(SummaryCount.NOT_KNOWN, true, 0, 0));
        assertEquals(CountNotice.Do.REMOVE, CountNotice.what(SummaryCount.NOT_KNOWN, false, 0, 0));
    }

    @Test
    public void swipedAwayItStaysAwayUntilSomethingNewerComesIn() {
        assertEquals(3, upTo(1, 3, 2).newest);
        assertEquals(CountNotice.Do.LEAVE, CountNotice.what(upTo(1, 3), true, 3, 3));
        assertEquals("one was done", CountNotice.Do.LEAVE, CountNotice.what(upTo(1), true, 3, 3));
        assertEquals("as many as before, but another", CountNotice.Do.SHOW, CountNotice.what(upTo(1, 4), true, 3, 4));
        assertEquals("the numbers began again", CountNotice.Do.SHOW, CountNotice.what(upTo(1), true, 300, 1));
    }
}
