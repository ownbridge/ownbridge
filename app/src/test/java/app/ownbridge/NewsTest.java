// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** One piece of news at a time, the worst first, and none when all is well. */
public class NewsTest {
    private static final GuardianState.Status AWAKE = GuardianState.Status.AWAKE;
    private static final RuleBook.State KNOWN = RuleBook.State.KNOWN;

    @Test
    public void whenAllIsWellThereIsNoNews() {
        for (GuardianState.Status each : GuardianState.Status.values()) {
            assertEquals(each == GuardianState.Status.ASLEEP ? News.ASLEEP : News.NONE,
                    News.of(each, StoreTrouble.NONE, KNOWN));
        }
    }

    @Test
    public void theWorstComesFirst() {
        assertEquals(News.ASLEEP, News.of(GuardianState.Status.ASLEEP, StoreTrouble.GONE, RuleBook.State.LOST));
        assertEquals(News.STORE_TROUBLE, News.of(AWAKE, StoreTrouble.NOT_SURE, RuleBook.State.LOST));
        assertEquals(News.RULES_LOST, News.of(AWAKE, StoreTrouble.NONE, RuleBook.State.LOST));
        assertEquals(News.RULES_NOT_TRUSTED, News.of(AWAKE, StoreTrouble.NONE, RuleBook.State.NOT_TRUSTED));
    }

    @Test
    public void storageTroubleIsToldAlsoWithoutAccess() {
        assertEquals(News.STORE_TROUBLE,
                News.of(GuardianState.Status.SWITCHED_OFF, StoreTrouble.GONE, KNOWN));
    }

    @Test
    public void nobodyHasLookedYetIsNoNews() {
        assertEquals(News.NONE, News.of(AWAKE, StoreTrouble.NONE, RuleBook.State.LOOK_AGAIN));
    }

    @Test
    public void aGuardianWithoutAccessDoesNotAskForItsRules() {
        assertEquals(News.NONE,
                News.of(GuardianState.Status.SWITCHED_OFF, StoreTrouble.NONE, RuleBook.State.LOST));
    }

    @Test
    public void onlySleepSaysItselfAtTheGuardiansPlace() {
        assertFalse(News.NONE.needsOwner());
        assertFalse(News.ASLEEP.needsOwner());
        assertTrue(News.STORE_TROUBLE.needsOwner());
        assertTrue(News.RULES_LOST.needsOwner());
        assertTrue(News.RULES_NOT_TRUSTED.needsOwner());
    }
}
