// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SleepRuleTest {
    private static final long LONG = SleepRule.DARK_FOR_MS;

    @Test
    public void onlyAfterHalfAnHourInTheDark() {
        assertTrue(SleepRule.isTime(false, 1000, 1000 + LONG));
        assertFalse(SleepRule.isTime(false, 1000, 999 + LONG));
        assertFalse(SleepRule.isTime(true, 1000, 1000 + LONG));
        assertFalse("nobody saw it go off", SleepRule.isTime(false, SleepRule.NOT_DARK, 10 * LONG));
        assertTrue("dark since the phone started", SleepRule.isTime(false, 0, LONG));
    }
}
