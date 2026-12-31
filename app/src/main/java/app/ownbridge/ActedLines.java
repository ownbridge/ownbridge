// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * What the owner did on the Summary's page during this visit, so that a line looks acted on and a wrong tap is easy to
 * undo. What deals with the messages themselves (Done, a reminder, Open) leaves a short line where the card was. The
 * rest only stands under the card. Nothing of it is saved: after the visit it is gone. Plain Java, for one thread.
 */
final class ActedLines {
    /** Coming back so soon, say from the chat that was opened, is still the same visit. */
    static final long SAME_VISIT_MS = 5 * 60_000;

    enum What {
        DONE(item -> item.done != 0),
        LATER(SummaryItem::isLater),
        OPENED(item -> item.seen),
        /** Its app is on Quiet. */
        QUIET(null),
        /** It was put on one of the owner's lists, or taken off. */
        LISTED(null);

        /** How the messages are for as long as it holds, or null if it is not about those. */
        private final Predicate<SummaryItem> holds;

        What(Predicate<SummaryItem> holds) {
            this.holds = holds;
        }
    }

    static final class Acted {
        final What what;
        /** Where the line stood, and how it was. */
        final SummaryLines.Part part;
        final SummaryLines.Line line;
        /** The messages that it is about. */
        final List<Long> marks;
        /** What was put on a list, and where it was before and is now. Otherwise null. */
        final OwnerLists.Entry entry;
        final OwnerLists.Verdict before;
        final OwnerLists.Verdict now;

        private Acted(What what, SummaryLines.Part part, SummaryLines.Line line, List<Long> marks,
                OwnerLists.Entry entry, OwnerLists.Verdict before, OwnerLists.Verdict now) {
            this.what = what;
            this.part = part;
            this.line = line;
            this.marks = marks;
            this.entry = entry;
            this.before = before;
            this.now = now;
        }

        /** Takes it back, if it was about the messages themselves. What was in Later goes back there, for the same time. */
        void undo(SummaryBook summary) {
            if (what == What.OPENED) {
                summary.notOpened(marks);
            } else if (what == What.DONE) {
                summary.notDone(marks);
            } else if (what == What.LATER) {
                summary.notLater(marks);
            }
            Map<Long, List<Long>> times = new TreeMap<>();
            line.messages.stream().filter(each -> each.isLater() && marks.contains(each.mark))
                    .filter(each -> summary.waits(each.mark))
                    .forEach(each -> times.computeIfAbsent(each.remindAt, time -> new ArrayList<>()).add(each.mark));
            times.forEach((time, those) -> summary.later(those, time)); // One that is over by now comes at once.
        }
    }

    /** One thing in a part: a line, what was done with it, or both. */
    static final class Shown {
        /** Null if only the short line is left. */
        final SummaryLines.Line line;
        /** Null if nothing was done. */
        final Acted acted;

        private Shown(SummaryLines.Line line, Acted acted) {
            this.line = line;
            this.acted = acted;
        }
    }

    private final List<Acted> all = new ArrayList<>();
    private long leftAt = -1;

    // ---- What was done --------------------------------------------------------------------

    /**
     * Something was done with these messages. Each line that they stood on gets its own.
     *
     * @param before the page as it was when that was done
     */
    void add(What what, Collection<Long> marks, SummaryLines before) {
        for (SummaryLines.Part part : SummaryLines.Part.values()) {
            for (SummaryLines.Line line : before.of(part)) {
                List<Long> on = marksOf(line).stream().filter(marks::contains).collect(Collectors.toList());
                if (!on.isEmpty()) {
                    put(new Acted(what, part, line, on, null, null, null));
                }
            }
        }
    }

    /** Something was done with what this line is about, and the line itself stays as it is. */
    void addTo(SummaryLines.Line line, What what, OwnerLists.Entry entry, OwnerLists.Verdict before,
            OwnerLists.Verdict now) {
        put(new Acted(what, null, line, marksOf(line), entry, before, now));
    }

    private void put(Acted acted) {
        all.removeIf(each -> each.line.key == acted.line.key);
        all.add(acted);
    }

    void remove(Acted acted) {
        all.remove(acted);
    }

    void clear() {
        all.clear();
    }

    // ---- The visit ------------------------------------------------------------------------

    /** @param now by a clock that only goes on */
    void left(long now) {
        leftAt = now;
    }

    void cameBack(long now) {
        if (leftAt >= 0 && now - leftAt > SAME_VISIT_MS) {
            clear();
        }
        leftAt = -1;
    }

    // ---- What to show ---------------------------------------------------------------------

    /**
     * Forgets what does not hold any more: the messages were erased, or are new again, or their reminder came.
     *
     * @param quiet whether an app is on Quiet now
     * @param lists as they are now, or null if they are not known
     */
    void keepWhatHolds(SummaryLines lines, Predicate<String> quiet, OwnerLists lists) {
        Set<Long> there = new HashSet<>();
        lines.all().forEach(part -> part.forEach(line -> line.messages.forEach(item -> all.stream()
                .filter(each -> each.marks.contains(item.mark)
                        && (each.what.holds == null || each.what.holds.test(item)))
                .forEach(each -> there.add(each.line.key)))));
        all.removeIf(each -> !there.contains(each.line.key)
                || each.what == What.QUIET && !quiet.test(each.line.app)
                || each.what == What.LISTED && lists != null && lists.of(each.entry) != each.now);
    }

    /** What stands in this part now, with the short lines where their cards were. */
    List<Shown> in(SummaryLines.Part part, SummaryLines lines) {
        List<Shown> shown = new ArrayList<>();
        for (SummaryLines.Line line : lines.of(part)) {
            shown.add(new Shown(line, all.stream().filter(each -> standsUnder(each, line, part))
                    .reduce((older, newer) -> newer).orElse(null)));
        }
        for (Acted each : all) {
            if (each.what.holds != null && each.part == part && !hasACard(each, lines)) {
                shown.add(new Shown(null, each));
            }
        }
        shown.sort((one, other) -> SummaryLines.orderOf(part).compare(lineOf(one), lineOf(other)));
        return shown;
    }

    private static SummaryLines.Line lineOf(Shown shown) {
        return shown.line != null ? shown.line : shown.acted.line;
    }

    /** The line is still there, or it is back because something new came in. */
    private static boolean hasACard(Acted acted, SummaryLines lines) {
        for (SummaryLines.Part part : SummaryLines.Part.values()) {
            if (lines.of(part).stream().anyMatch(line -> standsUnder(acted, line, part))) {
                return true;
            }
        }
        return false;
    }

    private static boolean standsUnder(Acted acted, SummaryLines.Line line, SummaryLines.Part part) {
        if (acted.what.holds == null) { // On another list it can be on another line, so its messages tell.
            return part != SummaryLines.Part.SEEN && !Collections.disjoint(marksOf(line), acted.marks);
        }
        boolean isOutOfTheWay = part == SummaryLines.Part.LATER || part == SummaryLines.Part.SEEN;
        return line.key == acted.line.key && (!isOutOfTheWay || part == acted.part);
    }

    private static List<Long> marksOf(SummaryLines.Line line) {
        return line.messages.stream().map(each -> each.mark).collect(Collectors.toList());
    }
}
