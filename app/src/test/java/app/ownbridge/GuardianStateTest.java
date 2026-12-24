// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static app.ownbridge.GuardianState.Status.ASLEEP;
import static app.ownbridge.GuardianState.Status.AWAKE;
import static app.ownbridge.GuardianState.Status.NOT_SET_UP;
import static app.ownbridge.GuardianState.Status.SWITCHED_OFF;
import static app.ownbridge.GuardianState.Status.WAKING;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GuardianStateTest {
    private static final long LATE = GuardianState.PATIENCE_MS;
    private final GuardianState guardian = new GuardianState();

    private GuardianState.Status at(long now) {
        return guardian.status(true, true, now);
    }

    @Test
    public void withoutAccessItSaysWhetherItEverHadIt() {
        assertEquals(NOT_SET_UP, guardian.status(false, false, 0));
        assertEquals(SWITCHED_OFF, guardian.status(false, true, 0));
    }

    @Test
    public void itIsAsleepOnlyAfterAndroidHadItsTime() {
        assertEquals(WAKING, at(1000));
        assertTrue(guardian.wake(1000));
        assertEquals(WAKING, at(1000 + LATE - 1));
        assertEquals(ASLEEP, at(1000 + LATE));
        guardian.connected();
        assertEquals(AWAKE, at(1000 + LATE));
    }

    @Test
    public void lookingAgainDoesNotStartTheWaitAnew() {
        guardian.wake(0);
        assertTrue("Android is asked again", guardian.wake(LATE - 1));
        assertEquals(ASLEEP, at(LATE));
    }

    @Test
    public void lettingGoStartsTheWait() {
        guardian.connected();
        guardian.disconnected(true, 500);
        assertEquals(WAKING, at(500));
        assertEquals(ASLEEP, at(500 + LATE));
    }

    @Test
    public void accessGivenAgainLongAfterItWasTakenAwayGetsTheFullTime() {
        guardian.connected();
        guardian.disconnected(false, 500);
        assertEquals(WAKING, at(1_000_000));
        guardian.wake(1_000_000);
        assertEquals(WAKING, at(1_000_000 + LATE - 1));

        guardian.disconnected(true, 2_000_000); // Android said it still had access at that moment.
        assertEquals(SWITCHED_OFF, guardian.status(false, true, 2_000_001));
        assertEquals(WAKING, at(9_000_000));
    }

    @Test
    public void noAnswerMeansAsleepAndALateAnswerMeansAwake() {
        guardian.connected();
        assertTrue(guardian.ask(100));
        assertFalse("one question at a time", guardian.ask(200));
        assertEquals(AWAKE, at(100 + GuardianState.ANSWER_MS - 1));
        assertEquals(ASLEEP, at(100 + GuardianState.ANSWER_MS));
        guardian.answered();
        assertEquals(AWAKE, at(100 + GuardianState.ANSWER_MS));
        assertTrue(guardian.ask(9000));
    }

    @Test
    public void aFewFaultsAreForgivenAndThenItStopsUntilTheOwnerWakesIt() {
        guardian.connected();
        for (int i = 1; i < GuardianState.MOST_FAULTS; i++) {
            guardian.fault();
        }
        assertEquals(AWAKE, at(0));
        guardian.fault();
        assertTrue(guardian.hasGivenUp());
        assertEquals("even while Android has it connected", ASLEEP, at(0));
        guardian.disconnected(true, 0);
        assertFalse("nothing but the owner wakes it", guardian.wake(10));
        assertFalse(guardian.ask(10));

        guardian.startOver(1000);
        assertEquals(WAKING, at(1000));
        assertTrue(guardian.wake(1000));
        guardian.connected();
        assertEquals(AWAKE, at(1000));
    }

    @Test
    public void nothingIsAskedOfAListenerThatIsNotConnected() {
        assertFalse(guardian.ask(0));
        guardian.connected();
        assertFalse(guardian.wake(0));
    }

    @Test
    public void itCounts() {
        assertEquals(0, guardian.seen());
        guardian.saw();
        guardian.saw();
        assertEquals(2, guardian.seen());
    }
}
