// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Summary as the owner reads it, in groups, the newest first. A chat has one line, and so has an email. All else of
 * one app stands on one line too, but one for each group that it is in, so that what is important is not among the
 * rest. The {@link OwnerLists} say what is at the top and at the bottom. About what is on neither plain rules decide,
 * without AI: people and apps in the middle, group chats and clear promos at the bottom. A line with nothing new on it
 * is among the seen ones.
 *
 * <p>Plain Java. If the rules here change, the help page must too (see {@link HelpActivity.Subject#SUMMARY}).
 */
final class SummaryLines {
    private enum Place { TOP, MIDDLE, BOTTOM }

    /** One chat, one email, or what one app has in one group. */
    static final class Line {
        /** To know the same line again after a new look. */
        final long key;
        final String app;
        /** The name of the chat, from the newest message that has one. Can be empty. */
        String who = "";
        /** Newest first, and never empty. */
        final List<SummaryItem> messages = new ArrayList<>();
        int fresh;
        /** Of the messages of an app that stand here together, the newest that is not seen. */
        private SummaryItem newestFresh;

        private Line(long key, String app) {
            this.key = key;
            this.app = app;
        }

        SummaryItem newest() {
            return messages.get(0);
        }

        /**
         * The one to show while the line is shut. In a chat that is the last word. But the messages of an app have
         * little to do with each other, so there one that is seen must not stand in front of one that is new.
         */
        SummaryItem front() {
            return newestFresh == null || standsAlone(newest()) ? newest() : newestFresh;
        }

        boolean isChat() {
            return newest().kind == SummaryItem.Kind.PERSON || newest().kind == SummaryItem.Kind.GROUP;
        }

        private void add(SummaryItem item) {
            messages.add(item);
            fresh += item.seen ? 0 : 1;
            newestFresh = newestFresh == null && !item.seen ? item : newestFresh;
            who = who.isEmpty() ? item.who : who;
        }
    }

    /** What is important, by the owner's white list. */
    final List<Line> forYou = new ArrayList<>();
    final List<Line> peopleAndApps = new ArrayList<>();
    final List<Line> theRest = new ArrayList<>();
    final List<Line> seen = new ArrayList<>();

    SummaryLines(List<SummaryItem> newestFirst, OwnerLists lists) {
        Map<Long, Line> alone = new LinkedHashMap<>();
        Map<Place, Map<String, List<SummaryItem>>> together = new LinkedHashMap<>();
        for (SummaryItem each : newestFirst) {
            if (standsAlone(each)) {
                alone.computeIfAbsent(each.thread, thread -> new Line(thread, each.app)).add(each);
            } else {
                together.computeIfAbsent(placeOf(each, lists), place -> new LinkedHashMap<>())
                        .computeIfAbsent(each.app, app -> new ArrayList<>()).add(each);
            }
        }
        alone.values().forEach(line -> groupFor(line.fresh == 0 ? null : placeOf(line, lists)).add(line));

        // What an app has only seen ones of in a group goes to the seen part, and there it is one line again.
        Map<String, List<SummaryItem>> allSeen = new LinkedHashMap<>();
        together.forEach((place, apps) -> apps.forEach((app, items) -> {
            if (items.stream().allMatch(each -> each.seen)) {
                allSeen.computeIfAbsent(app, name -> new ArrayList<>()).addAll(items);
            } else {
                groupFor(place).add(lineOf(app, place, items));
            }
        }));
        allSeen.forEach((app, items) -> {
            items.sort(SummaryItem.NEWEST_FIRST);
            seen.add(lineOf(app, null, items));
        });

        Comparator<Line> newestLineFirst = Comparator.comparing(Line::front, SummaryItem.NEWEST_FIRST);
        forYou.sort(newestLineFirst);
        peopleAndApps.sort(newestLineFirst);
        theRest.sort(newestLineFirst);
        seen.sort(newestLineFirst);
    }

    private static Line lineOf(String app, Place place, List<SummaryItem> items) {
        Line line = new Line(LogEntry.markOf("line", app, "" + place), app);
        items.forEach(line::add);
        return line;
    }

    /** @param place null if all of it is seen */
    private List<Line> groupFor(Place place) {
        return place == null ? seen : place == Place.TOP ? forYou : place == Place.MIDDLE ? peopleAndApps : theRest;
    }

    private static boolean standsAlone(SummaryItem item) {
        return item.kind == SummaryItem.Kind.PERSON || item.kind == SummaryItem.Kind.GROUP
                || item.kind == SummaryItem.Kind.EMAIL;
    }

    /**
     * A chat or an email is one line, but its messages can be of different kinds. One new message that is important
     * puts it at the top, and it is only at the bottom by the black list if that goes for all that is new.
     */
    private static Place placeOf(Line line, OwnerLists lists) {
        boolean allBlack = true;
        boolean unsure = false;
        for (SummaryItem each : line.messages) {
            if (!each.seen) {
                OwnerLists.Verdict verdict = lists.say(each.app, each.kindId, each.thread);
                if (verdict == OwnerLists.Verdict.WHITE) {
                    return Place.TOP;
                }
                allBlack &= verdict == OwnerLists.Verdict.BLACK;
                unsure |= mayBeAnImportantChat(each, lists);
            }
        }
        return unsure ? Place.MIDDLE : allBlack ? Place.BOTTOM : usualPlace(line.newest().kind);
    }

    private static Place placeOf(SummaryItem item, OwnerLists lists) {
        if (mayBeAnImportantChat(item, lists)) {
            return Place.MIDDLE;
        }
        switch (lists.say(item.app, item.kindId, item.thread)) {
            case WHITE:
                return Place.TOP;
            case BLACK:
                return Place.BOTTOM;
            case NEITHER:
            default:
                return usualPlace(item.kind);
        }
    }

    /**
     * Its app hides which chat it is, or made it in a way that could not be read, and another chat of that app is on
     * the white list. Then nobody can tell whether it is that one, so it must not sink to the bottom.
     */
    private static boolean mayBeAnImportantChat(SummaryItem item, OwnerLists lists) {
        boolean chatIsNotKnown = item.withheld == LogEntry.Withheld.NOT_UNDERSTOOD
                || item.withheld == LogEntry.Withheld.SECRET && item.kind != SummaryItem.Kind.PROMO;
        return chatIsNotKnown && lists.hasChatOf(item.app)
                && lists.say(item.app, item.kindId, item.thread) != OwnerLists.Verdict.WHITE;
    }

    /** By plain rules, for what is on neither list. */
    private static Place usualPlace(SummaryItem.Kind kind) {
        return kind == SummaryItem.Kind.GROUP || kind == SummaryItem.Kind.PROMO ? Place.BOTTOM : Place.MIDDLE;
    }

    /** How many lines have something new on them. */
    int waiting() {
        return forYou.size() + peopleAndApps.size() + theRest.size();
    }

    static SummaryLines none() {
        return new SummaryLines(Collections.emptyList(), OwnerLists.NONE);
    }
}
