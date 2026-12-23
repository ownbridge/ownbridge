// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SeeThroughTest {
    @Test
    public void noTransparencyLeavesTheBackgroundAsItWas() {
        assertEquals(255, SeeThrough.alpha(0));
    }

    @Test
    public void moreTransparencyIsLessAlpha() {
        assertEquals(204, SeeThrough.alpha(20));
        assertTrue(SeeThrough.alpha(40) < SeeThrough.alpha(20));
    }

    @Test
    public void theFloorKeepsTheBackgroundFortyPercentSolid() {
        assertEquals(102, SeeThrough.alpha(60));
        assertEquals(102, SeeThrough.alpha(100));
        assertEquals(255, SeeThrough.alpha(-30));
    }
}
