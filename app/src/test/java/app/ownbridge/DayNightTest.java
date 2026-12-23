// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DayNightTest {
    private static final int SEVEN = 7 * 60;
    private static final int SEVEN_PM = 19 * 60;

    @Test
    public void nightRunsOverMidnightWhenNightStartsAfterDay() {
        assertTrue(DayNight.isNight(0, SEVEN, SEVEN_PM));
        assertTrue(DayNight.isNight(SEVEN - 1, SEVEN, SEVEN_PM));
        assertTrue(DayNight.isNight(SEVEN_PM, SEVEN, SEVEN_PM));
        assertTrue(DayNight.isNight(23 * 60 + 59, SEVEN, SEVEN_PM));
    }

    @Test
    public void dayIsFromDayStartsUntilNightStarts() {
        assertFalse(DayNight.isNight(SEVEN, SEVEN, SEVEN_PM));
        assertFalse(DayNight.isNight(12 * 60, SEVEN, SEVEN_PM));
        assertFalse(DayNight.isNight(SEVEN_PM - 1, SEVEN, SEVEN_PM));
    }

    @Test
    public void nightInsideOneDayWorksToo() {
        // Night from 01:00 to 05:00 (a night owl who wants light the rest of the time).
        int one = 60;
        int five = 5 * 60;
        assertFalse(DayNight.isNight(0, five, one));
        assertTrue(DayNight.isNight(one, five, one));
        assertTrue(DayNight.isNight(five - 1, five, one));
        assertFalse(DayNight.isNight(five, five, one));
        assertFalse(DayNight.isNight(23 * 60, five, one));
    }

    @Test
    public void sameTimesMeanNoNight() {
        for (int now : new int[] {0, 400, 1439}) {
            assertFalse(DayNight.isNight(now, 420, 420));
        }
        assertEquals(0, DayNight.minutesUntilChange(100, 420, 420));
    }

    @Test
    public void minutesUntilTheNextChangeCountForwardAndAcrossMidnight() {
        assertEquals(60, DayNight.minutesUntilChange(SEVEN - 60, SEVEN, SEVEN_PM));
        assertEquals(1, DayNight.minutesUntilChange(SEVEN_PM - 1, SEVEN, SEVEN_PM));
        // 23:00 at night: day starts at 07:00 the next morning, 8 hours on.
        assertEquals(8 * 60, DayNight.minutesUntilChange(23 * 60, SEVEN, SEVEN_PM));
    }

    @Test
    public void atTheMinuteOfAChangeTheNextOneIsCounted() {
        // At 07:00 day has just started, so the next change is night at 19:00.
        assertEquals(12 * 60, DayNight.minutesUntilChange(SEVEN, SEVEN, SEVEN_PM));
        assertEquals(12 * 60, DayNight.minutesUntilChange(SEVEN_PM, SEVEN, SEVEN_PM));
    }

    @Test
    public void theNextChangeIsNeverMoreThanADayAway() {
        for (int now = 0; now < DayNight.MINUTES_IN_DAY; now += 7) {
            int minutes = DayNight.minutesUntilChange(now, SEVEN, SEVEN_PM);
            assertTrue(minutes >= 1 && minutes <= DayNight.MINUTES_IN_DAY);
            // After exactly that long the look really is the other one.
            int later = (now + minutes) % DayNight.MINUTES_IN_DAY;
            assertTrue(DayNight.isNight(now, SEVEN, SEVEN_PM) != DayNight.isNight(later, SEVEN, SEVEN_PM));
        }
    }
}
