// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Summary as the owner reads it: one line for each chat or other place, in groups, the newest first. Only plain
 * rules, no AI: people and apps in the middle, groups and clear promos at the bottom. The top is for what the owner
 * puts on the white list, and there is no such list yet. A line with nothing new on it is among the seen ones.
 * Plain Java. If the rules here change, the help page must too (see {@link HelpActivity.Subject#SUMMARY}).
 */
final class SummaryLines {
    /** One chat, or one place among the notifications. */
    static final class Line {
        final long thread;
        final String app;
        /** The name of the chat, from the newest message that has one. Can be empty. */
        String who = "";
        /** Newest first, and never empty. */
        final List<SummaryItem> messages = new ArrayList<>();
        int fresh;

        private Line(SummaryItem newest) {
            thread = newest.thread;
            app = newest.app;
        }

        SummaryItem newest() {
            return messages.get(0);
        }

        SummaryItem.Kind kind() {
            return newest().kind;
        }

        boolean isChat() {
            return kind() == SummaryItem.Kind.PERSON || kind() == SummaryItem.Kind.GROUP;
        }

        private void add(SummaryItem item) {
            messages.add(item);
            fresh += item.seen ? 0 : 1;
            who = who.isEmpty() ? item.who : who;
        }
    }

    /** What is important. Nothing yet: that is for the owner's white list to say. */
    final List<Line> forYou = new ArrayList<>();
    final List<Line> peopleAndApps = new ArrayList<>();
    final List<Line> groupsAndPromos = new ArrayList<>();
    final List<Line> seen = new ArrayList<>();

    SummaryLines(List<SummaryItem> items) {
        List<SummaryItem> newestFirst = new ArrayList<>(items);
        newestFirst.sort(Comparator.comparingLong((SummaryItem each) -> each.sent)
                .thenComparingLong(each -> each.number).reversed());
        Map<Long, Line> byThread = new HashMap<>();
        List<Line> lines = new ArrayList<>();
        for (SummaryItem each : newestFirst) {
            Line line = byThread.get(each.thread);
            if (line == null) {
                line = new Line(each);
                byThread.put(each.thread, line);
                lines.add(line);
            }
            line.add(each);
        }
        lines.forEach(line -> groupFor(line).add(line));
    }

    private List<Line> groupFor(Line line) {
        if (line.fresh == 0) {
            return seen;
        }
        switch (line.kind()) {
            case GROUP:
            case PROMO:
                return groupsAndPromos;
            case PERSON:
            case APP:
            default:
                return peopleAndApps;
        }
    }

    /** How many lines have something new on them. */
    int waiting() {
        return forYou.size() + peopleAndApps.size() + groupsAndPromos.size();
    }

    static SummaryLines none() {
        return new SummaryLines(Collections.emptyList());
    }
}
