// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NewsTest {
    private static final GuardianState.Status AWAKE = GuardianState.Status.AWAKE;
    private static final GuardianState.Status OFF = GuardianState.Status.SWITCHED_OFF;
    private static final StoreTrouble GOOD = StoreTrouble.NONE;
    private static final LogWatch.State WORKS = LogWatch.State.WORKS;
    private static final LogWatch.State STOPPED = LogWatch.State.STOPPED;
    private static final RuleBook.State KNOWN = RuleBook.State.KNOWN;
    private static final RuleBook.State LOST = RuleBook.State.LOST;

    @Test
    public void onlyAGuardianThatIsAwakeCanSayThatAllIsQuiet() {
        for (GuardianState.Status each : GuardianState.Status.values()) {
            News expected = each == AWAKE ? News.ALL_QUIET
                    : each == GuardianState.Status.ASLEEP ? News.ASLEEP : News.NONE;
            assertEquals(expected, News.of(each, GOOD, true, WORKS, KNOWN));
        }
    }

    @Test
    public void whatNobodyLookedAtIsNotQuiet() {
        assertEquals(News.NONE, News.of(AWAKE, GOOD, false, WORKS, KNOWN));
        assertEquals(News.NONE, News.of(AWAKE, GOOD, true, LogWatch.State.NOT_KNOWN, KNOWN));
        assertEquals(News.NONE, News.of(AWAKE, GOOD, true, WORKS, RuleBook.State.LOOK_AGAIN));
    }

    @Test
    public void theWorstComesFirst() {
        assertEquals(News.ASLEEP,
                News.of(GuardianState.Status.ASLEEP, StoreTrouble.GONE, true, STOPPED, LOST));
        assertEquals(News.STORE_TROUBLE, News.of(AWAKE, StoreTrouble.NOT_SURE, true, STOPPED, LOST));
        assertEquals(News.LOG_STOPPED, News.of(AWAKE, GOOD, true, STOPPED, LOST));
        assertEquals(News.RULES_LOST, News.of(AWAKE, GOOD, true, WORKS, LOST));
        assertEquals(News.RULES_NOT_TRUSTED, News.of(AWAKE, GOOD, true, WORKS, RuleBook.State.NOT_TRUSTED));
        assertEquals(News.LISTS_LOST, News.of(AWAKE, GOOD, true, WORKS, RuleBook.State.LISTS_LOST));
    }

    @Test
    public void storageTroubleIsToldAlsoWithoutAccess() {
        assertEquals(News.STORE_TROUBLE, News.of(OFF, StoreTrouble.GONE, true, WORKS, KNOWN));
    }

    @Test
    public void aGuardianWithoutAccessDoesNotAskForItsLogOrRules() {
        assertEquals(News.NONE, News.of(OFF, GOOD, true, STOPPED, LOST));
    }

    @Test
    public void onlyTroubleCanBeTappedAndOnlySleepSaysItselfAtTheGuardiansPlace() {
        for (News each : News.values()) {
            boolean trouble = each != News.NONE && each != News.ALL_QUIET;
            assertEquals(trouble, each.isTrouble());
            assertEquals(trouble && each != News.ASLEEP, each.needsOwner());
        }
        assertFalse(News.ALL_QUIET.needsOwner());
        assertTrue(News.LOG_STOPPED.needsOwner());
    }
}
