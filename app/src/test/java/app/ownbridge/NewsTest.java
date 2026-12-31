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

    private static News of(GuardianState.Status guardian, StoreTrouble store, boolean looked, LogWatch.State log,
            RuleBook.State rules) {
        return News.of(guardian, store, looked, log, rules, ClearingState.OFF, true);
    }

    @Test
    public void withClearingOnAllIsOnlyQuietIfThatWorksAndAllIsRead() {
        assertEquals(News.ALL_QUIET, News.of(AWAKE, GOOD, true, WORKS, KNOWN, ClearingState.ON, true));
        assertEquals(News.NONE, News.of(AWAKE, GOOD, true, WORKS, KNOWN, ClearingState.ON, false));
        assertEquals(News.NONE, News.of(AWAKE, GOOD, true, WORKS, KNOWN, ClearingState.NOT_KNOWN, true));
        assertEquals(News.CLEARING_PAUSED, News.of(AWAKE, GOOD, true, WORKS, KNOWN, ClearingState.PAUSED, true));
        assertEquals("the reason comes first", News.LISTS_LOST,
                News.of(AWAKE, GOOD, true, WORKS, RuleBook.State.LISTS_LOST, ClearingState.PAUSED, true));
        assertEquals("nothing is cleared, so it does not matter", News.ALL_QUIET,
                News.of(AWAKE, GOOD, true, WORKS, KNOWN, ClearingState.OFF, false));
    }

    @Test
    public void withoutAccessClearingIsPausedAndHomeSaysSo() {
        for (GuardianState.Status each : new GuardianState.Status[] {OFF, GuardianState.Status.NOT_SET_UP}) {
            for (ClearingState state : new ClearingState[] {ClearingState.ON, ClearingState.PAUSED,
                    ClearingState.NOT_KNOWN}) {
                assertEquals(News.CLEARING_WITHOUT_ACCESS, News.of(each, GOOD, true, WORKS, KNOWN, state, true));
            }
            assertEquals(News.NONE, News.of(each, GOOD, true, WORKS, KNOWN, ClearingState.OFF, true));
        }
    }

    /** Whatever is wrong, no page may say that clearing is on. */
    @Test
    public void clearingIsOnlyOnWhileTheGuardianCanWork() {
        for (GuardianState.Status guardian : GuardianState.Status.values()) {
            for (News news : News.values()) {
                ClearingState shown = ClearingState.ON.with(guardian, news);
                assertEquals(guardian == AWAKE && !news.isTrouble(), shown == ClearingState.ON);
                assertTrue(shown != ClearingState.OFF);
                assertEquals(ClearingState.OFF, ClearingState.OFF.with(guardian, news));
            }
        }
        assertEquals("for some seconds after a start", ClearingState.NOT_KNOWN,
                ClearingState.ON.with(GuardianState.Status.WAKING, News.NONE));
        assertEquals(ClearingState.NOT_KNOWN, ClearingState.NOT_KNOWN.with(AWAKE, News.NONE));
    }

    @Test
    public void onlyAGuardianThatIsAwakeCanSayThatAllIsQuiet() {
        for (GuardianState.Status each : GuardianState.Status.values()) {
            News expected = each == AWAKE ? News.ALL_QUIET
                    : each == GuardianState.Status.ASLEEP ? News.ASLEEP : News.NONE;
            assertEquals(expected, of(each, GOOD, true, WORKS, KNOWN));
        }
    }

    @Test
    public void whatNobodyLookedAtIsNotQuiet() {
        assertEquals(News.NONE, of(AWAKE, GOOD, false, WORKS, KNOWN));
        assertEquals(News.NONE, of(AWAKE, GOOD, true, LogWatch.State.NOT_KNOWN, KNOWN));
        assertEquals(News.NONE, of(AWAKE, GOOD, true, WORKS, RuleBook.State.LOOK_AGAIN));
    }

    @Test
    public void theWorstComesFirst() {
        assertEquals(News.ASLEEP,
                of(GuardianState.Status.ASLEEP, StoreTrouble.GONE, true, STOPPED, LOST));
        assertEquals(News.STORE_TROUBLE, of(AWAKE, StoreTrouble.NOT_SURE, true, STOPPED, LOST));
        assertEquals(News.LOG_STOPPED, of(AWAKE, GOOD, true, STOPPED, LOST));
        assertEquals(News.RULES_LOST, of(AWAKE, GOOD, true, WORKS, LOST));
        assertEquals(News.RULES_NOT_TRUSTED, of(AWAKE, GOOD, true, WORKS, RuleBook.State.NOT_TRUSTED));
        assertEquals(News.LISTS_LOST, of(AWAKE, GOOD, true, WORKS, RuleBook.State.LISTS_LOST));
    }

    @Test
    public void storageTroubleIsToldAlsoWithoutAccess() {
        assertEquals(News.STORE_TROUBLE, of(OFF, StoreTrouble.GONE, true, WORKS, KNOWN));
    }

    @Test
    public void aGuardianWithoutAccessDoesNotAskForItsLogOrRules() {
        assertEquals(News.NONE, of(OFF, GOOD, true, STOPPED, LOST));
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
