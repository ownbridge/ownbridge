// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** The numbers must be right, because the owner judges the Guardian by them. */
public class LogSummaryTest {
    private static LogEntry line(String app, LogEntry.Level level, LogEntry.Withheld withheld, long at) {
        return new LogEntry(app, "Somebody", "Someone", "Words", "msg", level, withheld, false, false, at,
                at - 5, at, 0);
    }

    @Test
    public void linesAreCountedPerAppAndLevel() {
        LogSummary summary = new LogSummary(Arrays.asList(
                line("com.chat", LogEntry.Level.DIGEST, LogEntry.Withheld.NOTHING, 300)
                        .with(LogEntry.Hiding.WOULD_BE),
                line("com.bank", LogEntry.Level.LEFT_ALONE, LogEntry.Withheld.CODE, 100),
                line("com.chat", LogEntry.Level.SHOW, LogEntry.Withheld.NOTHING, 200),
                line("com.chat", LogEntry.Level.DIGEST, LogEntry.Withheld.NOTHING, 250)
                        .with(LogEntry.Hiding.HIDDEN),
                line("com.chat", LogEntry.Level.DIGEST, LogEntry.Withheld.NOTHING, 260)
                        .with(LogEntry.Hiding.WOULD_BE)));
        assertEquals(5, summary.all.lines);
        assertEquals(3, summary.all.at(LogEntry.Level.DIGEST));
        assertEquals(1, summary.all.at(LogEntry.Level.SHOW));
        assertEquals(1, summary.all.at(LogEntry.Level.LEFT_ALONE));
        assertEquals(0, summary.all.at(LogEntry.Level.RING));
        assertEquals(2, summary.all.wouldBeHidden);
        assertEquals(1, summary.all.hidden);
        assertEquals(1, summary.all.codes);
        assertEquals(100, summary.first);
        assertEquals(300, summary.last);

        assertEquals("the one with the most lines comes first", "com.chat", summary.apps.get(0).app);
        assertEquals(4, summary.apps.get(0).lines);
        assertEquals(0, summary.apps.get(0).codes);
        assertEquals("com.bank", summary.apps.get(1).app);
        assertEquals(1, summary.apps.get(1).codes);
        assertEquals(0, summary.apps.get(1).wouldBeHidden);
    }

    @Test
    public void anEmptyLogGivesNothing() {
        LogSummary summary = new LogSummary(Collections.emptyList());
        assertEquals(0, summary.all.lines);
        assertEquals(0, summary.apps.size());
    }
}
