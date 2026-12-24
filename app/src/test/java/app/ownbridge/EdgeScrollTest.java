// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EdgeScrollTest {
    // A list from 200 to 1000 on the screen, scrolling starts 100 in from each edge, 20 px a second at most.
    private static float speed(float fingerY) {
        return EdgeScroll.speed(fingerY, 200, 1000, 100, 20);
    }

    @Test
    public void inTheMiddleNothingScrolls() {
        assertEquals(0, speed(300), 0.001f);
        assertEquals(0, speed(600), 0.001f);
        assertEquals(0, speed(900), 0.001f);
    }

    @Test
    public void nearTheTopScrollsUpAndNearTheBottomScrollsDown() {
        assertTrue(speed(250) < 0);
        assertTrue(speed(950) > 0);
    }

    @Test
    public void theCloserToTheEdgeTheFaster() {
        assertTrue(Math.abs(speed(220)) > Math.abs(speed(280)));
        assertTrue(speed(980) > speed(920));
    }

    @Test
    public void atOrPastTheEdgeItIsAsFastAsAllowed() {
        assertEquals(-20, speed(200), 0.001f);
        assertEquals(-20, speed(50), 0.001f);
        assertEquals(20, speed(1000), 0.001f);
        assertEquals(20, speed(1500), 0.001f);
    }

    @Test
    public void justInsideTheZoneItCreeps() {
        assertTrue(speed(299) < 0 && speed(299) > -1);
        assertTrue(speed(901) > 0 && speed(901) < 1);
    }

    /** Small fix 41: it went by frames, so a 120 Hz screen scrolled twice as fast. */
    @Test
    public void aFasterScreenDoesNotScrollFaster() {
        assertEquals(700, scrolledInASecond(700, 60), 1);
        assertEquals(700, scrolledInASecond(700, 120), 1);
        assertEquals(-700, scrolledInASecond(-700, 120), 1);
        assertEquals("less than a pixel a frame still adds up", 30, scrolledInASecond(30, 120), 1);
    }

    @Test
    public void aHitchDoesNotMakeItJump() {
        EdgeScroll pace = new EdgeScroll();
        pace.start(1000);
        assertEquals(50, pace.pixels(1000, 9000));
        assertEquals("a clock that goes back", 0, pace.pixels(1000, 8000));
    }

    private static int scrolledInASecond(float speed, int frames) {
        EdgeScroll pace = new EdgeScroll();
        pace.start(5000);
        int all = 0;
        for (int i = 1; i <= frames; i++) {
            all += pace.pixels(speed, 5000 + 1000L * i / frames);
        }
        return all;
    }

    @Test
    public void aShortListDoesNotScrollBothWaysInItsMiddle() {
        // 150 px tall: each zone is capped at a third, 50 px, so the middle third does nothing.
        assertEquals(0, EdgeScroll.speed(275, 200, 350, 100, 20), 0.001f);
        assertTrue(EdgeScroll.speed(210, 200, 350, 100, 20) < 0);
        assertTrue(EdgeScroll.speed(340, 200, 350, 100, 20) > 0);
    }

    @Test
    public void noListOrNoZoneMeansNoScrolling() {
        assertEquals(0, EdgeScroll.speed(100, 500, 500, 100, 20), 0.001f);
        assertEquals(0, EdgeScroll.speed(210, 200, 1000, 0, 20), 0.001f);
    }
}
