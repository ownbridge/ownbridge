// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LogWatchTest {
    private static final long MINUTE = 60_000;
    private static final long SECOND = 1_000;

    private final LogWatch watch = new LogWatch();

    @Test
    public void untilSomebodyLookedNothingIsKnown() {
        assertEquals(LogWatch.State.NOT_KNOWN, watch.state());
    }

    @Test
    public void oneBadMomentIsNoWarning() {
        watch.saw(true);
        assertTrue("it asks for a second look", watch.saw(false));
        assertFalse("one second look is enough", watch.saw(false));
        assertEquals(LogWatch.State.NOT_KNOWN, watch.state());
        watch.lookBegins();
        assertFalse(watch.saw(true));
        watch.lookEnds();
        assertEquals(LogWatch.State.WORKS, watch.state());
        assertTrue("so the next failure needs two looks again", watch.saw(false));
    }

    @Test
    public void aFirstLookIsNoSecondLook() {
        watch.saw(true);
        watch.lookBegins();
        assertTrue(watch.saw(false));
        watch.lookEnds();
        assertEquals("no warning, but not all well either", LogWatch.State.NOT_KNOWN, watch.state());
    }

    @Test
    public void withoutALogNobodySaysThatItWorks() {
        watch.saw(true);
        watch.noLogYet();
        assertEquals(LogWatch.State.NOT_KNOWN, watch.state());
        assertTrue("and there is no doubt left", watch.saw(false));
    }

    @Test
    public void oldLinesThatStayAreNoWarningButNotAllWell() {
        watch.saw(true);
        watch.oldLinesStay(true);
        assertEquals(LogWatch.State.NOT_KNOWN, watch.state());
        watch.oldLinesStay(false);
        assertEquals(LogWatch.State.WORKS, watch.state());
    }

    @Test
    public void aSecondLookThatFailsTooIsAWarningUntilItWorksAgain() {
        watch.saw(false);
        watch.lookBegins();
        watch.saw(false);
        watch.lookEnds();
        assertEquals(LogWatch.State.STOPPED, watch.state());
        watch.saw(false);
        assertEquals(LogWatch.State.STOPPED, watch.state());
        watch.saw(true);
        assertEquals(LogWatch.State.WORKS, watch.state());
    }

    @Test
    public void aLogThatDoesNotAnswerHasStopped() {
        watch.saw(true);
        assertTrue(watch.timeToAsk(0));
        for (int look = 1; look < LogWatch.LOOKS_WITHOUT_ANSWER; look++) {
            assertFalse(watch.timeToAsk(look * SECOND));
            assertEquals(look < LogWatch.LOOKS_BEFORE_DOUBT ? LogWatch.State.WORKS : LogWatch.State.NOT_KNOWN,
                    watch.state());
        }
        watch.timeToAsk(LogWatch.LOOKS_WITHOUT_ANSWER * SECOND);
        assertEquals(LogWatch.State.STOPPED, watch.state());
        watch.answered();
        assertEquals("it answered after all", LogWatch.State.WORKS, watch.state());
    }

    /** The phone slept in between, so a lot of time went by and nobody waited. */
    @Test
    public void timeThatNobodyWaitedDoesNotCount() {
        watch.saw(true);
        watch.timeToAsk(0);
        watch.timeToAsk(500 * MINUTE);
        assertEquals(LogWatch.State.WORKS, watch.state());
    }

    @Test
    public void manyLooksInOneSecondAreOne() {
        watch.saw(true);
        watch.timeToAsk(0);
        for (int i = 0; i < 1000; i++) {
            watch.timeToAsk(SECOND);
        }
        assertEquals(LogWatch.State.WORKS, watch.state());
    }

    @Test
    public void itIsAskedOnceAMinuteOrWhenSomethingChanged() {
        assertTrue(watch.timeToAsk(0));
        assertFalse("the first has not been answered", watch.timeToAsk(2 * MINUTE));
        watch.answered();
        assertTrue(watch.timeToAsk(2 * MINUTE));
        watch.answered();
        assertFalse("too soon", watch.timeToAsk(3 * MINUTE - 1));
        watch.askSoon();
        assertTrue(watch.timeToAsk(3 * MINUTE - 1));
    }
}
