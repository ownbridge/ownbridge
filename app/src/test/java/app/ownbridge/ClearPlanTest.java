// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** When something is cleared, and what is left alone because it only comes back. */
public class ClearPlanTest {
    private static final long NOW = 1_000_000;
    private static final long HOUR = ClearPlan.HOUR_MS;

    private final ClearPlan plan = new ClearPlan();

    /** It comes in, and is cleared if it is not left alone. @return whether it was cleared */
    private boolean comes(long said, boolean oneSound, boolean news, long when) {
        plan.posted("key", when);
        if (plan.leaveAlone("key", said, oneSound, news, ClearPlan.BACK_WITHIN_MS, when)) {
            return false;
        }
        plan.cleared("key", "pack", said, when + 100);
        return true;
    }

    @Test
    public void oneThatDoesNotChangeGoesAtOnce() {
        plan.posted("key", NOW);
        assertEquals(0, plan.waitFor("key", NOW));
        plan.posted("other", NOW + 10);
        assertEquals("another name", 0, plan.waitFor("other", NOW + 10));
        plan.posted("key", NOW + 2_001);
        assertEquals(0, plan.waitFor("key", NOW + 2_001));
    }

    @Test
    public void oneThatChangesAllTheTimeWaitsUntilItIsStillAndNotForEver() {
        plan.posted("key", NOW);
        plan.posted("key", NOW + 500);
        assertEquals(1_000, plan.waitFor("key", NOW + 500));
        assertEquals(400, plan.waitFor("key", NOW + 1_100));
        for (long at = NOW + 1_000; at < NOW + 3_500; at += 500) {
            plan.posted("key", at);
        }
        assertEquals("three seconds since it began", 500, plan.waitFor("key", NOW + 3_000));
        plan.posted("key", NOW + 3_600);
        assertEquals(0, plan.waitFor("key", NOW + 3_600));
        plan.posted("key", NOW + 6_000);
        assertEquals("it was still for a while", 0, plan.waitFor("key", NOW + 6_000));
    }

    /** Otherwise only the first three seconds of a long row would have to wait. */
    @Test
    public void afterClearingTheWaitBeginsAnew() {
        plan.posted("key", NOW);
        plan.posted("key", NOW + 500);
        plan.cleared("key", "", 1, NOW + 3_500);
        plan.posted("key", NOW + 3_600);
        plan.posted("key", NOW + 4_000);
        assertEquals(1_000, plan.waitFor("key", NOW + 4_000));
    }

    @Test
    public void anAppThatPutsTheSameBackThreeTimesIsLeftAloneForAnHour() {
        long at = NOW;
        assertTrue(comes(1, false, false, at));
        assertTrue(comes(1, false, false, at += 1_000));
        assertTrue(comes(1, false, false, at += 1_000));
        assertFalse(plan.isLeftAlone("key", at));
        assertFalse(comes(1, false, false, at += 1_000));
        assertTrue(plan.insists("key", at));
        assertFalse(comes(2, false, false, at + HOUR - 1));
        assertTrue(comes(2, false, false, at + HOUR));
    }

    @Test
    public void otherWordsOrALittleLaterIsNotPuttingItBack() {
        for (int i = 0; i < 10; i++) {
            assertTrue("other words", comes(i, false, false, NOW + i * 1_000));
        }
        for (int i = 0; i < 10; i++) {
            assertTrue("later", comes(1, false, false, NOW + 100_000 + i * 2_200));
        }
    }

    @Test
    public void whileItWaitsItIsNotCountedAsPutBack() {
        assertTrue(comes(1, false, false, NOW));
        for (int i = 1; i < 10; i++) { // Posted again and again, and not cleared in between.
            plan.posted("key", NOW + i * 100);
            assertFalse(plan.leaveAlone("key", 1, false, false, ClearPlan.BACK_WITHIN_MS, NOW + i * 100));
        }
    }

    @Test
    public void whatSoundsOnlyOnceIsLeftWhenItComesBackWithinAnHour() {
        assertTrue(comes(1, true, false, NOW));
        assertFalse("it makes one more sound, and then none", comes(2, true, false, NOW + 60_000));
        assertFalse("Android keeps this silent", comes(3, true, false, NOW + 120_000));
        plan.gone("key");
        assertTrue("its app took it away, so it would sound again", comes(4, true, false, NOW + 180_000));
        assertTrue("once an hour", comes(5, true, false, NOW + 240_000));
        assertFalse(plan.insists("key", NOW + 240_000));
        assertFalse(comes(6, true, false, NOW + 60_000 + HOUR));
    }

    @Test
    public void whatSoundsOnlyOnceAndComesAfterMoreThanAnHourIsCleared() {
        assertTrue(comes(1, true, false, NOW));
        assertTrue(comes(2, true, false, NOW + 100 + HOUR));
    }

    /** That is somebody who writes. */
    @Test
    public void aChatWithSomethingNewIsNeverLeftAlone() {
        for (int i = 0; i < 20; i++) {
            assertTrue(comes(1, true, true, NOW + i * 1_000));
        }
        assertFalse("without news it is", comes(1, true, false, NOW + 21_000));
        assertTrue(comes(1, true, true, NOW + 22_000));
    }

    @Test
    public void thePackIsRemembered() {
        assertFalse(plan.clearedIn("pack"));
        assertTrue(comes(1, false, false, NOW));
        assertTrue(plan.clearedIn("pack"));
        assertFalse(plan.clearedIn("other"));
        plan.cleared("alone", "", 1, NOW);
        assertFalse("not in a pack", plan.clearedIn(""));
    }

    @Test
    public void thousandsOfNamesDoNotFillTheMemory() {
        for (int i = 0; i < 50_000; i++) {
            plan.posted("key" + i, NOW);
            plan.cleared("key" + i, "pack" + i, 1, NOW);
        }
        assertFalse(plan.clearedIn("pack0"));
        assertTrue(plan.clearedIn("pack49999"));
    }

    /** By the lists it counts as put back on purpose up to ten seconds, and on Quiet only up to two. */
    @Test
    public void howSoonItMustBeBackDependsOnWhyItWent() {
        for (long within : new long[] {ClearPlan.BACK_WITHIN_MS, ClearPlan.BACK_WITHIN_ON_LISTS_MS}) {
            ClearPlan fresh = new ClearPlan();
            boolean alone = false;
            for (int i = 0; i < 5 && !alone; i++) {
                long when = NOW + i * 6_000L;
                fresh.posted("bell", when);
                alone = fresh.leaveAlone("bell", 1, false, false, within, when);
                if (!alone) {
                    fresh.cleared("bell", "", 1, when + 100);
                }
            }
            assertEquals(within == ClearPlan.BACK_WITHIN_ON_LISTS_MS, alone);
        }
    }
}
