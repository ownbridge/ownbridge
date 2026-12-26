// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Guardian's log in numbers, for sharing: how many lines each app has at each level. It takes nothing
 * else from a line: no words, no name of a person or a chat, and not the kind of notification either, because
 * the app chooses that word. Plain Java, so it can be tested on a computer.
 */
final class LogSummary {
    /** The numbers of one app, or of all together. */
    static final class Counts {
        /** The app's package, or empty for all together. */
        final String app;
        int lines;
        int wouldBeHidden;
        int hidden;
        int codes;
        private final int[] levels = new int[LogEntry.Level.values().length];

        private Counts(String app) {
            this.app = app;
        }

        int at(LogEntry.Level level) {
            return levels[level.ordinal()];
        }

        private void count(LogEntry entry) {
            lines++;
            levels[entry.level.ordinal()]++;
            wouldBeHidden += entry.hiding == LogEntry.Hiding.WOULD_BE ? 1 : 0;
            hidden += entry.hiding == LogEntry.Hiding.HIDDEN ? 1 : 0;
            codes += entry.withheld == LogEntry.Withheld.CODE ? 1 : 0;
        }
    }

    final Counts all = new Counts("");
    /** The app with the most lines first. */
    final List<Counts> apps;
    /** When the first and the last of them were logged. By the phone's clock, not by what a sender says. */
    long first;
    long last;

    LogSummary(List<LogEntry> entries) {
        Map<String, Counts> byApp = new HashMap<>();
        for (LogEntry each : entries) {
            byApp.computeIfAbsent(each.app, Counts::new).count(each);
            all.count(each);
            first = all.lines == 1 ? each.at : Math.min(first, each.at);
            last = all.lines == 1 ? each.at : Math.max(last, each.at);
        }
        apps = new ArrayList<>(byApp.values());
        apps.sort((a, b) -> a.lines != b.lines ? Integer.compare(b.lines, a.lines) : a.app.compareTo(b.app));
    }
}
