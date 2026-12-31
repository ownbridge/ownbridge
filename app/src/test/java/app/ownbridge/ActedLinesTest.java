// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** What stays visible of what the owner did on the Summary's page. */
public class ActedLinesTest {
    private static final SummaryLines.Part PEOPLE = SummaryLines.Part.PEOPLE;

    private final List<SummaryItem> newestFirst = new ArrayList<>();
    private final ActedLines acted = new ActedLines();

    /** Each app has one line, and what comes in last is on top. */
    private SummaryItem comesIn(String app) {
        SummaryItem item = SummaryBookTest.item(app, "Words", newestFirst.size() + 1);
        newestFirst.add(0, item);
        return item;
    }

    private void becomes(SummaryItem item, SummaryItem other) {
        newestFirst.set(newestFirst.indexOf(item), other);
    }

    private SummaryLines lines() {
        return new SummaryLines(newestFirst, OwnerLists.NONE);
    }

    /** As the page does it: it is done, noted on the old page, and then there is a new look. */
    private void act(ActedLines.What what, SummaryItem item, SummaryItem after) {
        SummaryLines before = lines();
        becomes(item, after);
        acted.add(what, Collections.singletonList(item.mark), before);
        acted.keepWhatHolds(lines(), app -> true, null);
    }

    /** What stands in a part: the app, a star if there is a card, and what was done. */
    private String in(SummaryLines.Part part) {
        StringBuilder all = new StringBuilder();
        for (ActedLines.Shown each : acted.in(part, lines())) {
            all.append(all.length() > 0 ? ", " : "")
                    .append(each.line != null ? each.line.app + "*" : each.acted.line.app)
                    .append(each.acted == null ? "" : " " + each.acted.what);
        }
        return all.toString();
    }

    @Test
    public void whatIsDoneLeavesAShortLineWhereItsCardWas() {
        comesIn("a");
        SummaryItem b = comesIn("b");
        comesIn("c");
        act(ActedLines.What.DONE, b, b.asDone(5));
        assertEquals("c*, b DONE, a*", in(PEOPLE));
        assertEquals("the line itself is where it belongs, without it", "b*", in(SummaryLines.Part.SEEN));
        becomes(newestFirst.get(1), b);
        acted.keepWhatHolds(lines(), app -> true, null);
        assertEquals("after Undo", "c*, b*, a*", in(PEOPLE));
    }

    @Test
    public void somethingNewMakesItACardAgainAndUndoStays() {
        SummaryItem b = comesIn("b");
        act(ActedLines.What.OPENED, b, b.asSeen());
        assertEquals("b OPENED", in(PEOPLE));
        comesIn("b");
        assertEquals("b* OPENED", in(PEOPLE));
        assertEquals("one line in all", 1, acted.in(PEOPLE, lines()).size());
    }

    @Test
    public void aReminderLeavesOneTooAndGoesOnceItCame() {
        SummaryItem b = comesIn("b");
        act(ActedLines.What.LATER, b, b.asLater(1_000));
        assertEquals("b LATER", in(PEOPLE));
        assertEquals("b*", in(SummaryLines.Part.LATER));
        becomes(newestFirst.get(0), b.asLater(1_000).asBack(1_001));
        acted.keepWhatHolds(lines(), app -> true, null);
        assertEquals("", in(PEOPLE));
        assertEquals("b*", in(SummaryLines.Part.REMINDERS));
    }

    @Test
    public void anotherTimeForWhatIsInLaterStandsUnderItsCard() {
        SummaryItem b = comesIn("b").asLater(1_000);
        newestFirst.set(0, b);
        act(ActedLines.What.LATER, b, b.asLater(2_000));
        assertEquals("b* LATER", in(SummaryLines.Part.LATER));
        act(ActedLines.What.DONE, newestFirst.get(0), b.asDone(5));
        assertEquals("only the last thing", "b DONE", in(SummaryLines.Part.LATER));
    }

    @Test
    public void quietAndTheListsStandUnderTheCardAlsoInAnotherPart() throws Exception {
        comesIn("b");
        SummaryLines.Line line = lines().peopleAndApps.get(0);
        acted.addTo(line, ActedLines.What.LISTED, OwnerLists.Entry.app("b"), OwnerLists.Verdict.NEITHER,
                OwnerLists.Verdict.WHITE);
        SummaryLines moved = new SummaryLines(newestFirst, OwnerLists.NONE.with(OwnerLists.Entry.app("b"), true));
        acted.keepWhatHolds(moved, app -> false, null);
        assertEquals(0, acted.in(PEOPLE, moved).size());
        ActedLines.Shown shown = acted.in(SummaryLines.Part.FOR_YOU, moved).get(0);
        assertSame(moved.forYou.get(0), shown.line);
        assertEquals(OwnerLists.Verdict.NEITHER, shown.acted.before);

        acted.addTo(line, ActedLines.What.QUIET, null, null, null);
        acted.keepWhatHolds(lines(), app -> true, null);
        assertEquals("b* QUIET", in(PEOPLE));
        acted.keepWhatHolds(lines(), app -> false, null);
        assertEquals("Quiet is over", "b*", in(PEOPLE));
    }

    @Test
    public void aWholePartLeavesALineForEach() {
        SummaryItem a = comesIn("a");
        SummaryItem b = comesIn("b");
        SummaryLines before = lines();
        becomes(a, a.asDone(5));
        becomes(b, b.asDone(5));
        List<Long> marks = new ArrayList<>();
        marks.add(a.mark);
        marks.add(b.mark);
        acted.add(ActedLines.What.DONE, marks, before);
        assertEquals("b DONE, a DONE", in(PEOPLE));
    }

    @Test
    public void whatIsErasedLeavesNothingBehind() {
        SummaryItem b = comesIn("b");
        act(ActedLines.What.DONE, b, b.asDone(5));
        newestFirst.clear();
        acted.keepWhatHolds(lines(), app -> true, null);
        assertEquals("", in(PEOPLE));
    }

    @Test
    public void itIsGoneAfterTheVisitAndNotAfterAShortWayOut() {
        SummaryItem b = comesIn("b");
        act(ActedLines.What.OPENED, b, b.asSeen());
        acted.cameBack(1);
        acted.left(1_000);
        acted.cameBack(1_000 + ActedLines.SAME_VISIT_MS);
        assertNotNull(acted.in(PEOPLE, lines()).get(0).acted);
        acted.left(2_000_000);
        acted.cameBack(2_000_001 + ActedLines.SAME_VISIT_MS);
        assertEquals("", in(PEOPLE));
        assertNull(acted.in(SummaryLines.Part.SEEN, lines()).get(0).acted);
    }

    // ---- Two things on one line, and what does not hold any more ----------------------------

    @Test
    public void theLastThingThatWasDoneStandsUnderTheCard() throws Exception {
        SummaryItem b = comesIn("b");
        OwnerLists white = OwnerLists.NONE.with(OwnerLists.Entry.app("b"), true);
        acted.addTo(lines().peopleAndApps.get(0), ActedLines.What.LISTED, OwnerLists.Entry.app("b"),
                OwnerLists.Verdict.NEITHER, OwnerLists.Verdict.WHITE);
        SummaryLines before = new SummaryLines(newestFirst, white);
        becomes(b, b.asDone(5));
        acted.add(ActedLines.What.DONE, Collections.singletonList(b.mark), before);
        comesIn("b");
        SummaryLines now = new SummaryLines(newestFirst, white);
        acted.keepWhatHolds(now, app -> false, white);
        assertEquals(ActedLines.What.DONE, acted.in(SummaryLines.Part.FOR_YOU, now).get(0).acted.what);
    }

    @Test
    public void aListThatWasChangedElsewhereIsNotSaidAnyMore() {
        comesIn("b");
        acted.addTo(lines().peopleAndApps.get(0), ActedLines.What.LISTED, OwnerLists.Entry.app("b"),
                OwnerLists.Verdict.NEITHER, OwnerLists.Verdict.WHITE);
        acted.keepWhatHolds(lines(), app -> false, null);
        assertEquals("nobody knows", "b* LISTED", in(PEOPLE));
        acted.keepWhatHolds(lines(), app -> false, OwnerLists.NONE);
        assertEquals("b*", in(PEOPLE));
    }
}
