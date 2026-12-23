// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class IconSizeTest {
    @Test
    public void sizesStayBetweenHalfAndDoubleInTens() {
        assertEquals(50, IconSize.clamp(0));
        assertEquals(200, IconSize.clamp(900));
        assertEquals(100, IconSize.clamp(100));
        assertEquals(110, IconSize.clamp(107));
        assertEquals(60, IconSize.clamp(56));
    }

    @Test
    public void theThreeOldChoicesBecomeNearbyPercentages() {
        assertEquals(80, IconSize.fromOldChoice(0));
        assertEquals(100, IconSize.fromOldChoice(1));
        assertEquals(120, IconSize.fromOldChoice(2));
        assertEquals("a damaged value is the standard size", 100, IconSize.fromOldChoice(7));
    }

    @Test
    public void theStandardSizeIsFortyEightDp() {
        assertEquals(48, IconSize.pixels(100, 1f, 0));
        assertEquals(144, IconSize.pixels(100, 3f, 0));
        assertEquals(96, IconSize.pixels(200, 1f, 0));
        assertEquals(24, IconSize.pixels(50, 1f, 0));
    }

    @Test
    public void aNarrowColumnMakesTheIconSmallerButNotTinier() {
        // A 56 dp column leaves 48 dp for the icon, after 8 dp of space.
        assertEquals(48, IconSize.pixels(200, 1f, 56));
        assertEquals("room is enough, so no change", 48, IconSize.pixels(100, 1f, 80));
        assertEquals("never under 24 dp", 24, IconSize.pixels(200, 1f, 20));
        assertTrue(IconSize.pixels(200, 3f, 150) <= 150);
    }

    @Test
    public void namesOffGivesTheIconTheRoomTheNameWouldTake() {
        // A square cell, 60 dp each way, at density 1.
        assertEquals("names on: 60 - 16 = 44", 44, IconSize.onDesktop(100, 1f, 60, 60, true));
        assertEquals("names off: 48 fits (60 - 8 across), so the wanted size", 48,
                IconSize.onDesktop(100, 1f, 60, 60, false));
        assertEquals("names off, big wish, capped by the 8 dp of space across: 52", 52,
                IconSize.onDesktop(200, 1f, 60, 60, false));
    }

    @Test
    public void desktopIconsStillObeyTheWidthAndTheFloor() {
        assertEquals("width caps first", 48, IconSize.onDesktop(200, 1f, 56, 200, false));
        assertEquals("never under 24 dp", 24, IconSize.onDesktop(200, 1f, 80, 20, true));
    }

    @Test
    public void theBottomBarGrowsWithBigIconsAndNeverShrinksBelowItsOldHeight() {
        assertEquals("standard icon: the old 80 dp bar", 80, IconSize.barHeight(48, 1f));
        assertEquals("96 dp icon: 96 + 16", 112, IconSize.barHeight(96, 1f));
        assertEquals("standard icon: the old 56 dp place", 56, IconSize.barPlaceHeight(48, 1f));
        assertEquals("96 dp icon: 96 + 8", 104, IconSize.barPlaceHeight(96, 1f));
        assertEquals("small icon keeps the old size", 80, IconSize.barHeight(24, 1f));
    }

    @Test
    public void theBarsGapsAreAllTheSameAndNeverBelowNothing() {
        assertEquals("412 - 4 x 48 - 70 = 150, in six gaps", 25, IconSize.barGap(412, 48, 70));
        assertEquals("no room left", 0, IconSize.barGap(300, 96, 70));
    }
}
