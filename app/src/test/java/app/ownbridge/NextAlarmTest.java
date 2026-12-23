// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NextAlarmTest {
    private static final long HOUR = 60 * 60 * 1000L;
    private static final long NOW = 1_800_000_000_000L;

    @Test
    public void anAlarmWithinADayNeedsNoDay() {
        assertFalse(NextAlarm.needsDay(NOW, NOW + 1));
        assertFalse(NextAlarm.needsDay(NOW, NOW + 24 * HOUR - 1));
    }

    @Test
    public void theSameTimeTomorrowOrLaterSaysTheDay() {
        assertTrue(NextAlarm.needsDay(NOW, NOW + 24 * HOUR));
        assertTrue(NextAlarm.needsDay(NOW, NOW + 100 * HOUR));
    }
}
