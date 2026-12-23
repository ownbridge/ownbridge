// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class UsageTest {
    private static final long DAY = 24 * 60 * 60 * 1000L;

    @Test
    public void usedMoreRanksHigherAndSurvivesSaving() {
        Usage usage = Usage.parse("");
        usage.opened("once", 0);
        usage.opened("twice", 0);
        usage.opened("twice", 1);
        assertEquals(Arrays.asList("twice", "once"), Usage.parse(usage.format()).ranked(2));
    }

    @Test
    public void oldHabitsFade() {
        Usage usage = Usage.parse("");
        for (int i = 0; i < 4; i++) {
            usage.opened("old", 0);
        }
        usage.opened("new", 30 * DAY);
        assertEquals("new", usage.ranked(30 * DAY).get(0));
    }

    @Test
    public void searchIgnoresCapitalsAndAccents() {
        assertTrue(Search.matches("Caf\u00e9 Maps", " cafe m"));
    }

    @Test
    public void aDamagedLineIsSkippedAndTheGoodLinesStay() {
        Usage usage = Usage.parse("good\t2.0\t5\nbad\tnot-a-number\t5\nworse\t1.0\tx\nshort\n");
        assertEquals(Arrays.asList("good"), usage.ranked(5));
    }
}
