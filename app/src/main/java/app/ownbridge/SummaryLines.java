// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The Summary as the owner reads it, in groups, the newest first. What came back from Later stands
 * above all else, on lines of its own, until the owner deals with it. A chat has one line, and so has an email. All else of
 * one app stands on one line too, but one for each group that it is in, so that what is important is not among the
 * rest. The {@link OwnerLists} say what is at the top and at the bottom. About what is on neither plain rules decide,
 * without AI: people and apps in the middle, group chats and clear promos at the bottom. A line with nothing new on it
 * is among those for later if the owner wants to be reminded of something on it, or else among those that are seen or
 * done.
 *
 * <p>Plain Java. If the rules here change, the help page must too (see {@link HelpActivity.Subject#SUMMARY}).
 */
final class SummaryLines {
    private enum Place { REMINDER, TOP, MIDDLE, BOTTOM }

    /** The parts of the page, from the top to the bottom. Which are folded is kept by these names. */
    enum Part { REMINDERS, FOR_YOU, PEOPLE, REST, LATER, SEEN }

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
        /** Of the messages of an app that stand here together, the newest that still waits. */
        private SummaryItem newestFresh;
        /** What comes back first of what is in Later, or null. */
        private SummaryItem nextLater;
        /** It stands among the reminders. */
        final boolean isReminder;

        private Line(long key, String app, boolean isReminder) {
            this.key = key;
            this.app = app;
            this.isReminder = isReminder;
        }

        SummaryItem newest() {
            return messages.get(0);
        }

        /**
         * The one to show while the line is shut. In a chat that is the last word. But the messages of an app have
         * little to do with each other, so there one that is seen or done must not stand in front of one that is new or comes back.
         * On a reminder it is what the owner was to be reminded of.
         */
        SummaryItem front() {
            return isReminder && newestFresh != null ? newestFresh
                    : standsAlone(newest()) || newestFresh == null && nextLater == null ? newest()
                    : newestFresh != null ? newestFresh : nextLater;
        }

        boolean isChat() {
            return newest().kind == SummaryItem.Kind.PERSON || newest().kind == SummaryItem.Kind.GROUP;
        }

        /** Android's id for the chat, to open it with, or empty. All messages on such a line are of the same chat. */
        String chatName() {
            for (SummaryItem each : messages) {
                if (isChat() && !each.chatName.isEmpty()) {
                    return each.chatName;
                }
            }
            return "";
        }

        /** The marks of what is new on it. */
        List<Long> waiting() {
            return marks(SummaryItem::waits);
        }

        /** The marks of what is in Later. */
        List<Long> later() {
            return marks(SummaryItem::isLater);
        }

        /** When the first of those comes back, or 0. */
        long remindAt() {
            return nextLater == null ? 0 : nextLater.remindAt;
        }

        /**
         * What Done and Remind me later are about: what is new, or else what is in Later. If something is new, what is
         * in Later stays as it is.
         */
        List<Long> atHand() {
            return fresh > 0 ? waiting() : later();
        }

        /** Whether it stays long enough to remind of it after so many hours. The newest at hand decides. */
        boolean staysFor(int hours, long now) {
            long newest = messages.stream().filter(each -> fresh > 0 ? each.waits() : each.isLater())
                    .mapToLong(each -> each.at).max().orElse(0);
            // With a day to spare, because the reminder can be late.
            return newest + NoticeRules.KEEP_MS >= now + hours * SummaryBook.HOUR_MS + NoticeRules.DAY_MS;
        }

        /** The marks of what the owner put away the last time, all at once. Empty if nothing on it is done. */
        List<Long> lastDone() {
            long last = messages.stream().mapToLong(each -> each.done).max().orElse(0);
            return marks(each -> each.done != 0 && each.done == last);
        }

        private List<Long> marks(Predicate<SummaryItem> which) {
            return messages.stream().filter(which).map(each -> each.mark).collect(Collectors.toList());
        }

        private void add(SummaryItem item) {
            messages.add(item);
            fresh += item.waits() ? 1 : 0;
            newestFresh = newestFresh == null && item.waits() ? item : newestFresh;
            nextLater = item.isLater() && (nextLater == null || item.remindAt < nextLater.remindAt)
                    ? item : nextLater;
            who = who.isEmpty() ? item.who : who;
        }
    }

    /** What came back from Later and is still new. What was due last is on top. */
    final List<Line> reminders = new ArrayList<>();
    /** What is important, by the owner's white list. */
    final List<Line> forYou = new ArrayList<>();
    final List<Line> peopleAndApps = new ArrayList<>();
    final List<Line> theRest = new ArrayList<>();
    /** Nothing new, but something that comes back. What comes back first is on top. */
    final List<Line> later = new ArrayList<>();
    /** Seen or done. */
    final List<Line> seen = new ArrayList<>();

    SummaryLines(List<SummaryItem> newestFirst, OwnerLists lists) {
        Map<Long, Line> alone = new LinkedHashMap<>();
        Map<Place, Map<String, List<SummaryItem>>> together = new LinkedHashMap<>();
        for (SummaryItem each : newestFirst) {
            if (standsAlone(each)) {
                alone.computeIfAbsent(each.thread, thread -> new Line(thread, each.app, false)).add(each);
            } else {
                together.computeIfAbsent(each.isBack() ? Place.REMINDER : placeOf(each, lists), place -> new LinkedHashMap<>())
                        .computeIfAbsent(each.app, app -> new ArrayList<>()).add(each);
            }
        }
        for (Line each : alone.values()) {
            Line line = each;
            List<SummaryItem> back = each.messages.stream().filter(SummaryItem::isBack).collect(Collectors.toList());
            if (!back.isEmpty()) {
                // With nothing else new, all of the chat stands with its reminder. Otherwise what is new has its own line.
                boolean allOfIt = back.size() == each.fresh;
                reminders.add(filled(new Line(LogEntry.markOf("reminder", "" + each.key), each.app, true),
                        allOfIt ? each.messages : back));
                if (allOfIt) {
                    continue;
                }
                line = filled(new Line(each.key, each.app, false), each.messages.stream()
                        .filter(item -> !item.isBack()).collect(Collectors.toList()));
            }
            (line.fresh > 0 ? groupFor(placeOf(line, lists)) : withoutNews(line)).add(line);
        }

        // An app with nothing new in a group goes to the part for later or the seen part, and there it is one line again.
        Map<String, List<SummaryItem>> allSeen = new LinkedHashMap<>();
        together.forEach((place, apps) -> apps.forEach((app, items) -> {
            if (items.stream().noneMatch(SummaryItem::waits)) {
                allSeen.computeIfAbsent(app, name -> new ArrayList<>()).addAll(items);
            } else {
                groupFor(place).add(lineOf(app, place, items));
            }
        }));
        allSeen.forEach((app, items) -> {
            items.sort(SummaryItem.NEWEST_FIRST);
            Line line = lineOf(app, null, items);
            withoutNews(line).add(line);
        });

        for (Part each : Part.values()) {
            of(each).sort(orderOf(each));
        }
    }

    /** What stands first in this part. */
    static Comparator<Line> orderOf(Part part) {
        Comparator<Line> newestFirst = Comparator.comparing(Line::front, SummaryItem.NEWEST_FIRST);
        switch (part) {
            case REMINDERS:
                return Comparator.comparingLong((Line each) -> each.front().backFor).reversed()
                        .thenComparing(newestFirst);
            case LATER:
                return Comparator.comparingLong(Line::remindAt).thenComparing(newestFirst);
            default:
                return newestFirst;
        }
    }

    List<Line> of(Part part) {
        switch (part) {
            case REMINDERS:
                return reminders;
            case FOR_YOU:
                return forYou;
            case PEOPLE:
                return peopleAndApps;
            case REST:
                return theRest;
            case LATER:
                return later;
            case SEEN:
            default:
                return seen;
        }
    }

    private static Line filled(Line line, List<SummaryItem> items) {
        items.forEach(line::add);
        return line;
    }

    private static Line lineOf(String app, Place place, List<SummaryItem> items) {
        return filled(new Line(LogEntry.markOf("line", app, "" + place), app, place == Place.REMINDER), items);
    }

    private List<Line> withoutNews(Line line) {
        return line.remindAt() != 0 ? later : seen;
    }

    private List<Line> groupFor(Place place) {
        return place == Place.REMINDER ? reminders : place == Place.TOP ? forYou : place == Place.MIDDLE ? peopleAndApps : theRest;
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
            if (each.waits()) {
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
        return forTheOwner() + peopleAndApps.size() + theRest.size();
    }

    /** How many lines are for the owner first: a reminder that came, or something important by the lists. */
    int forTheOwner() {
        return reminders.size() + forYou.size();
    }

    /** How many lines have something new that is erased within a day, because it gets too old. */
    int goingSoon(long now) {
        return (int) all().stream().flatMap(List::stream).filter(line -> line.messages.stream().anyMatch(
                each -> each.waits() && each.at < now - NoticeRules.KEEP_MS + NoticeRules.DAY_MS)).count();
    }

    /** All parts, from the top of the page to the bottom. */
    List<List<Line>> all() {
        return Arrays.asList(reminders, forYou, peopleAndApps, theRest, later, seen);
    }

    static SummaryLines none() {
        return new SummaryLines(Collections.emptyList(), OwnerLists.NONE);
    }
}
