// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EdgeScrollTest {
    // A list from 200 to 1000 on the screen, scrolling starts 100 in from each edge, 20 px a frame at most.
    private static int step(float fingerY) {
        return EdgeScroll.step(fingerY, 200, 1000, 100, 20);
    }

    @Test
    public void inTheMiddleNothingScrolls() {
        assertEquals(0, step(300));
        assertEquals(0, step(600));
        assertEquals(0, step(900));
    }

    @Test
    public void nearTheTopScrollsUpAndNearTheBottomScrollsDown() {
        assertTrue(step(250) < 0);
        assertTrue(step(950) > 0);
    }

    @Test
    public void theCloserToTheEdgeTheFaster() {
        assertTrue(Math.abs(step(220)) > Math.abs(step(280)));
        assertTrue(step(980) > step(920));
    }

    @Test
    public void atOrPastTheEdgeItIsAsFastAsAllowed() {
        assertEquals(-20, step(200));
        assertEquals(-20, step(50));
        assertEquals(20, step(1000));
        assertEquals(20, step(1500));
    }

    @Test
    public void justInsideTheZoneItStillMovesByAtLeastOnePixel() {
        assertEquals(-1, step(299.9f));
        assertEquals(1, step(900.1f));
    }

    @Test
    public void aShortListDoesNotScrollBothWaysInItsMiddle() {
        // 150 px tall: each zone is capped at a third, 50 px, so the middle third does nothing.
        assertEquals(0, EdgeScroll.step(275, 200, 350, 100, 20));
        assertTrue(EdgeScroll.step(210, 200, 350, 100, 20) < 0);
        assertTrue(EdgeScroll.step(340, 200, 350, 100, 20) > 0);
    }

    @Test
    public void noListOrNoZoneMeansNoScrolling() {
        assertEquals(0, EdgeScroll.step(100, 500, 500, 100, 20));
        assertEquals(0, EdgeScroll.step(210, 200, 1000, 0, 20));
    }
}
