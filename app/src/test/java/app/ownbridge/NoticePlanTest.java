// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** What our own notifications do, as a story of what comes in and what the owner does. */
public class NoticePlanTest {
    private NoticePlan plan = new NoticePlan(0);
    private long last;

    private static SummaryCount upTo(int... numbers) {
        List<SummaryItem> items = new ArrayList<>();
        for (int each : numbers) {
            items.add(SummaryBookTest.item("app" + each, "Hello", each));
        }
        return SummaryCount.of(new SummaryLines(items, OwnerLists.NONE), false);
    }

    /** These messages wait now. Does what the plan says, as {@link OwnNotices} would. */
    private NoticePlan.Do waiting(int... numbers) {
        SummaryCount count = upTo(numbers);
        last = Math.max(last, count.newest);
        String words = numbers.length + " new";
        NoticePlan.Do what = plan.count(count, true, words, last);
        if (what == NoticePlan.Do.SHOW) {
            plan.isShown(words, count.newest);
        } else if (what == NoticePlan.Do.REMOVE) {
            plan.isNotShown();
        }
        return what;
    }

    @Test
    public void itShowsOnlyWhatIsKnownAndOnlyIfItIsOn() {
        assertEquals(NoticePlan.Do.REMOVE, plan.count(upTo(1, 2), false, "2 new", 2));
        assertEquals(NoticePlan.Do.REMOVE, plan.count(SummaryCount.NOT_KNOWN, false, "", 0));
        assertEquals("not a word while nobody can tell", NoticePlan.Do.LEAVE,
                plan.count(SummaryCount.NOT_KNOWN, true, "", 0));
        assertEquals(NoticePlan.Do.REMOVE, plan.count(SummaryCount.NOTHING_KEPT, true, "", 0));
        assertEquals(NoticePlan.Do.SHOW, waiting(1, 2));
        assertEquals("the same words", NoticePlan.Do.LEAVE, waiting(1, 2));
        assertEquals("one was done", NoticePlan.Do.SHOW, waiting(1));
        assertEquals(NoticePlan.Do.REMOVE, waiting());
        assertEquals("the same words as last time, but it was gone", NoticePlan.Do.SHOW, waiting(3));
    }

    @Test
    public void swipedAwayItStaysAwayUntilSomethingNewerComesIn() {
        waiting(1, 3);
        plan.isSwiped(3);
        assertEquals(NoticePlan.Do.LEAVE, waiting(1, 3));
        assertEquals("one was done", NoticePlan.Do.LEAVE, waiting(1));
        plan = new NoticePlan(plan.swiped());
        assertEquals("also after a restart", NoticePlan.Do.LEAVE, waiting(1));
        assertEquals(NoticePlan.Do.SHOW, waiting(1, 4));
        assertEquals("and from then on it follows again", NoticePlan.Do.SHOW, waiting(1));
        assertEquals(0, plan.swiped());
    }

    @Test
    public void aSwipeIsForAllThatItStoodFor() {
        waiting(1, 3);
        assertEquals("other messages, the same words", NoticePlan.Do.LEAVE, waiting(1, 5));
        plan.isSwiped(3); // Android tells for which one it was drawn.
        assertEquals(NoticePlan.Do.LEAVE, waiting(1, 5));
    }

    @Test
    public void aSwipeOfAnOlderOneDoesNotTouchTheOneThatIsThereNow() {
        waiting(1);
        waiting(1, 2);
        plan.isSwiped(1); // Only heard of now.
        assertEquals(0, plan.swiped());
        assertEquals(NoticePlan.Do.SHOW, waiting(1));
    }

    @Test
    public void numbersThatBeginAgainDoNotKeepItAway() {
        plan = new NoticePlan(300);
        assertEquals(NoticePlan.Do.SHOW, waiting(1));
        last = 400;
        assertEquals("nor once they are higher", NoticePlan.Do.SHOW, waiting(1, 200));
    }

    @Test
    public void whatAndroidDidNotShowIsTriedAgain() {
        assertEquals(NoticePlan.Do.SHOW, waiting(1));
        plan.isNotShown();
        assertEquals(NoticePlan.Do.SHOW, waiting(1));
        plan.isSwiped(1);
        plan.forgetSwipe();
        assertEquals("switched off and on", NoticePlan.Do.SHOW, waiting(1));
    }

    @Test
    public void remindersCountUntilTheyAreHandled() {
        plan.ring(Collections.singletonMap(10L, Arrays.asList(1L, 2L)));
        plan.ring(Collections.singletonMap(20L, Collections.singletonList(3L)));
        assertEquals(2, plan.reminders());
        assertFalse(plan.dropHandled(mark -> mark != 1));
        assertTrue(plan.dropHandled(mark -> mark == 3));
        assertEquals(1, plan.reminders());
        plan.noReminders();
        assertEquals(0, plan.reminders());
    }

    @Test
    public void aReminderNamesTheAppsOfWhatIsStillNewEachOnce() {
        plan.ring(Collections.singletonMap(20L, Collections.singletonList(3L)));
        plan.ring(Collections.singletonMap(10L, Arrays.asList(1L, 2L, 4L)));
        assertEquals("what was due first in front", Arrays.asList("app1", "app0"),
                plan.apps(mark -> mark != 2, mark -> mark == 4 ? "" : "app" + (mark == 3 ? 0 : mark % 2)));
        plan.noReminders();
        assertEquals(0, plan.apps(mark -> true, mark -> "app").size());
    }

    @Test
    public void itDoesNotTryAllNight() {
        long all = 0;
        long next;
        for (int i = 0; (next = plan.tryAgainAfter()) != 0; i++) {
            assertTrue(i < 10);
            all += next;
        }
        assertEquals("a quarter, a half, one and two hours", 225 * 60_000L, all);
        plan.storeOpens();
        assertEquals(15 * 60_000L, plan.tryAgainAfter());
    }
}
