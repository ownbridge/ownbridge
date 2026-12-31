// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The {@link ShadowLog} and the {@link SummaryBook} while the app runs: opens the two when they are needed, saves
 * them, removes what is too old, and remembers what went wrong. Trouble with the one counts as trouble with both.
 * A store that refuses is no fault of the Guardian's: a full phone must not put it
 * to sleep. All of it is only for the log's own thread, which {@link GuardianLog} has.
 */
final class OpenLog {
    /** Messages come in bunches, and the page is written once for the bunch. */
    private static final long SAVE_AFTER_MS = 2_000;
    private static final long TRY_AGAIN_AFTER_MS = 60_000;
    private static final long TIDY_EVERY_MS = 60 * 60 * 1000L;
    private static final long LOOK_TWICE_AFTER_MS = 2_000;

    /** Work on the log that the store can refuse. */
    interface Work {
        void on(ShadowLog shadow) throws StoreException;
    }

    private final ScheduledExecutorService thread;
    private final RulesSeen rulesSeen;
    private final LogWatch watch;
    private final OwnNotices notices;
    /** Told on the log's own thread when a reminder is due. Null while nobody wants to know. */
    private volatile Runnable whenDue;

    /** Null until it is needed, and after the store was erased. */
    private ShadowLog shadow;
    /** What the Summary shows. There if {@link #shadow} is. */
    private SummaryBook summary;
    /** The apps' own links to what is in {@link #summary}. */
    private final LiveLinks links = new LiveLinks();
    /** The last count that was given out, and the {@link SummaryBook#changes} it was made of. */
    private volatile SummaryCount count = SummaryCount.NOT_KNOWN;
    private int countedAt;
    /** Whether clearing can work, if the owner has it on. Null while nobody has looked. */
    private volatile Boolean clearingWorks;
    /** When the next reminder is due, or 0. As of the last count. */
    private long nextReminder;
    /** The owner's lists of that moment. They never change, a change makes new ones. */
    private OwnerLists countedWith;
    /** The store that {@link #shadow} is in. */
    private Records store;
    /** The marks of the messages that the log of an erased store saw. None of their words. */
    private List<Long> marksBefore = Collections.emptyList();
    private List<Long> summaryMarksBefore = Collections.emptyList();
    private long tidiedAt;
    /** When the owner's rules were last looked for while they were not known. */
    private long lookedForRulesAt;
    private boolean saveIsPlanned;
    /** Somebody needed the log, and it did not open. Then there is trouble, also if there never was a log. */
    private boolean couldNotOpen;
    /** What went wrong with the store the last time, or empty. */
    private String trouble = "";
    /** What went wrong with saving, until saving works again. */
    private String saveTrouble = "";
    /** What went wrong with removing what is too old, until that works again. */
    private String tidyTrouble = "";

    OpenLog(ScheduledExecutorService thread, RulesSeen rulesSeen, LogWatch watch, OwnNotices notices) {
        this.thread = thread;
        this.rulesSeen = rulesSeen;
        this.watch = watch;
        this.notices = notices;
    }

    // ---- Doing something with it ----------------------------------------------------------

    /** Does something with the log. What the store refuses is remembered, see {@link #trouble}. */
    void with(Context context, Work work) {
        couldNotOpen = shadow == null; // Until it did.
        try {
            // Asked for anew each time, because after erasing there is another store.
            WorkingStore working = LockedStorage.working(context);
            Records now = working.records();
            if (shadow == null || store != now) {
                open(context, now, working.guarded());
            }
            if (shadow.book().rules() == null
                    && Math.abs(System.currentTimeMillis() - lookedForRulesAt) >= TRY_AGAIN_AFTER_MS) {
                lookedForRulesAt = System.currentTimeMillis();
                shadow.book().lookAgainUnlessKnown();
            }
            shadow.book().lookIfNeeded(); // If nobody can tell how the rules stand, nothing is done at all.
            sawRules(context);
            work.on(shadow);
            sawRules(context); // The work may have changed them.
            trouble = "";
            if (shadow.book().rules() != null && LogNotes.rulesWereLost(context)) {
                LogNotes.rulesAreSettled(context);
            }
        } catch (StoreException refused) {
            trouble = refused.getMessage();
        } finally {
            countAgain(context.getApplicationContext());
        }
    }

    /** The Summary. Only for work that {@link #with} does, because before that it may not be there. */
    SummaryBook summary() {
        return summary;
    }

    /** The links to what is in it. For any thread, and quick. */
    LiveLinks links() {
        return links;
    }

    /** How much waits in the Summary. For any thread, and quick. */
    SummaryCount count() {
        return count;
    }

    /** Whether clearing can work, as far as is known. Null if nobody has looked. For any thread, and quick. */
    Boolean clearingWorks() {
        return clearingWorks;
    }

    /** Who wants to know when a reminder is due, or null for nobody. For any thread. */
    void whenDue(Runnable told) {
        whenDue = told;
    }

    /** All that changes something ends here, so here the rest is set right: links, reminders, count, notifications. */
    private void countAgain(Context app) {
        if (summary == null) {
            count = SummaryCount.NOT_KNOWN;
            return; // What is on the screen, and the alarm, stay as they are.
        }
        links.keepOnly(summary::holds);
        long now = System.currentTimeMillis();
        Map<Long, List<Long>> due = Collections.emptyMap();
        if (count == SummaryCount.NOT_KNOWN || countedAt != summary.changes()
                || countedWith != shadow.book().lists() || SummaryBook.isDue(nextReminder, now)) {
            due = summary.due(now);
            nextReminder = summary.nextReminder();
            countedAt = summary.changes();
            countedWith = shadow.book().lists();
            count = SummaryCount.of(summary.lines(now, shadow.book().rules(), countedWith), summary.mayMissSome());
        }
        notices.show(app, count, summary.lastNumber(), nextReminder, due, summary::waits, summary::appOf);
        if (!due.isEmpty()) {
            SummaryFolds.set(app, SummaryLines.Part.REMINDERS, false);
            planSave(app, SAVE_AFTER_MS); // After the sound: twice is better than never.
            Runnable told = whenDue;
            if (told != null) {
                told.run();
            }
        }
    }

    /**
     * The same for what no notification asked for, so that the listener does not see to its faults. The
     * page then says that something went wrong, and does not wait for ever.
     */
    void withCare(Context context, Work work) {
        try {
            with(context, work);
        } catch (RuntimeException fault) {
            trouble = fault.getClass().getSimpleName();
        }
    }

    /**
     * The same for what the owner asks. If it works, the home screen hears so at once. If not, that says nothing
     * about the log: it can also refuse because of what was asked.
     */
    void forTheOwner(Context app, Work work) {
        withCare(app, work);
        if (trouble.isEmpty() && saveTrouble.isEmpty()) {
            watch.saw(true);
        }
    }

    private void open(Context context, Records in, GuardedRecords guarded) throws StoreException {
        SummaryBook openedToo = new SummaryBook(in);
        // With something in the Summary there were rules once, also if the log is empty.
        ShadowLog opened = new ShadowLog(in, guarded, LogNotes.rulesWereLost(context) || !openedToo.isEmpty());
        opened.rememberMarks(marksBefore);
        openedToo.rememberMarks(summaryMarksBefore);
        marksBefore = Collections.emptyList();
        summaryMarksBefore = Collections.emptyList();
        shadow = opened;
        summary = openedToo;
        count = SummaryCount.NOT_KNOWN;
        store = in;
        couldNotOpen = false;
        LogNotes.started(context);
    }

    // ---- What went wrong ------------------------------------------------------------------

    /** What went wrong with the last thing that was done, or empty. */
    String trouble() {
        return trouble;
    }

    /** What the owner should know of: what is not saved first, as it can get lost. Empty if all is well. */
    String troubleToTell() {
        return !saveTrouble.isEmpty() ? saveTrouble : !trouble.isEmpty() ? trouble : tidyTrouble;
    }

    // ---- Saving and removing --------------------------------------------------------------

    /** After a line was added. Also remembers if that did not work. */
    void saveSoon(Context context) {
        if (!trouble.isEmpty()) {
            saveTrouble = trouble;
        }
        Context app = context.getApplicationContext();
        tellWatch(app, saveTrouble.isEmpty());
        if (hasUnsaved()) {
            planSave(app, SAVE_AFTER_MS);
        }
    }

    /** For the owner who is looking: saves what waits, and tries again if saving went wrong before. */
    void saveWhatWaits(Context app) {
        if (hasUnsaved() || !saveTrouble.isEmpty()) {
            save(app);
        }
    }

    /**
     * Saves all of it at once, because something may only go from the screen once it is written down.
     *
     * @return whether that worked
     */
    boolean saveNow(Context context) {
        save(context.getApplicationContext());
        return shadow != null && trouble.isEmpty() && saveTrouble.isEmpty() && !hasUnsaved();
    }

    private void planSave(Context app, long after) {
        if (saveIsPlanned) {
            return;
        }
        saveIsPlanned = true;
        thread.schedule(() -> {
            saveIsPlanned = false;
            save(app);
            tellWatch(app, saveTrouble.isEmpty());
            if (hasUnsaved()) {
                planSave(app, TRY_AGAIN_AFTER_MS); // The phone may be full. The lines wait in memory.
            }
        }, after, TimeUnit.MILLISECONDS);
    }

    /** Reading the log from memory works also on a full phone, so this trouble is kept apart. */
    private void save(Context app) {
        if (!hasUnsaved()) { // Then no store need be opened, or even made, for it.
            saveTrouble = "";
            return;
        }
        withCare(app, log -> saveBoth());
        saveTrouble = trouble;
    }

    /** Only for work that {@link #with} does. */
    void saveBoth() throws StoreException {
        try {
            shadow.save();
        } finally { // Trouble with the one must not hold up the other.
            saveSummary();
        }
    }

    private void saveSummary() throws StoreException {
        if (summary.hasUnsaved()) {
            shadow.book().keep(); // Always before the first page, as for the log.
            summary.save();
        }
    }

    private boolean hasUnsaved() {
        return shadow != null && (shadow.hasUnsaved() || summary.hasUnsaved());
    }

    /** Removes what is too old, once an hour at most. */
    void tidy(Context context) {
        long now = System.currentTimeMillis();
        if (LogNotes.wasStarted(context) && Math.abs(now - tidiedAt) >= TIDY_EVERY_MS) {
            tidiedAt = now;
            withCare(context, log -> {
                try {
                    log.tidy(now);
                    log.book().finishTheMove();
                    log.book().takeLeftOutAppsOffLists();
                } finally {
                    summary.tidy(now, log.book().rules(), LogNotes.summaryErasedAt(context, now));
                    saveSummary();
                }
            });
            tidyTrouble = trouble;
            watch.oldLinesStay(!tidyTrouble.isEmpty());
            if (!trouble.isEmpty()) {
                tidiedAt = now - TIDY_EVERY_MS + TRY_AGAIN_AFTER_MS;
            }
        }
    }

    // ---- Erasing --------------------------------------------------------------------------

    /** Takes every line out of the log and out of the Summary. The store and the rules stay. */
    void erase(Context app) {
        trouble = "";
        if (LogNotes.wasStarted(app)) { // Otherwise there is nothing to erase, and no store need be made.
            withCare(app, log -> {
                // Each is written down by itself, or what still shows on the phone would come back into it.
                try {
                    summary.erase();
                    LogNotes.rememberSummaryErased(app);
                } finally {
                    log.erase();
                    LogNotes.rememberErased(app);
                }
            });
        }
        if (trouble.isEmpty()) {
            saveTrouble = "";
            tidyTrouble = "";
            watch.oldLinesStay(false);
        }
    }

    /** Takes every line out of the Summary only. */
    void eraseSummary(Context app) {
        trouble = "";
        if (LogNotes.wasStarted(app)) {
            withCare(app, log -> {
                summary.erase();
                LogNotes.rememberSummaryErased(app);
            });
        }
    }

    /** The store is erased, or is about to be. Only the marks of what was logged are remembered. */
    void letGo(Context app) {
        marksBefore = shadow == null ? marksBefore : shadow.marks();
        summaryMarksBefore = summary == null ? summaryMarksBefore : summary.marks();
        shadow = null;
        summary = null;
        links.clear();
        clearingWorks = null;
        count = SummaryCount.NOTHING_KEPT;
        notices.clear(app);
        store = null;
        trouble = "";
        saveTrouble = "";
        tidyTrouble = "";
        couldNotOpen = false;
        watch.oldLinesStay(false);
        watch.noLogYet(); // What was wrong was wrong with the old one, and nobody has tried a new one.
    }

    // ---- How things stand, for the home screen --------------------------------------------

    /** Rules that are not known are looked for again at the next use, and not only after a while. */
    void lookForRulesNow() {
        lookedForRulesAt = 0;
    }

    /** Looks whether the log works and how the rules stand, for {@link LogWatch} and {@link RulesSeen}. */
    void check(Context app) {
        check(app, false);
    }

    /** @param second whether it was planned because of a doubt. Another look can come too soon to settle that */
    private void check(Context app, boolean second) {
        if (QuietNotes.stopIsNotWritten()) {
            QuietNotes.writeByLists(app, false); // There may be room by now.
        }
        // If the very first line could not be kept there is no log yet, but there is trouble.
        if (LogNotes.wasStarted(app) || couldNotOpen) {
            lookForRulesNow();
            if (second) {
                rulesSeen.lookBegins();
                watch.lookBegins();
            }
            try {
                if (!tidyTrouble.isEmpty()) {
                    tidy(app); // Nobody else may try again for hours.
                }
                saveWhatWaits(app);
                withCare(app, log -> { });
                tellWatch(app, trouble.isEmpty() && saveTrouble.isEmpty());
            } finally {
                rulesSeen.lookEnds();
                watch.lookEnds();
            }
        } else {
            // Without a log no store need be opened, or even made, to tell.
            rulesSeen.noLogYet(LogNotes.rulesWereLost(app));
            watch.noLogYet();
            count = SummaryCount.NOTHING_KEPT;
            notices.clear(app);
        }
    }

    private void tellWatch(Context app, boolean works) {
        if (watch.saw(works)) {
            lookTwice(app);
        }
    }

    private void lookTwice(Context app) {
        thread.schedule(() -> check(app, true), LOOK_TWICE_AFTER_MS, TimeUnit.MILLISECONDS);
    }

    /** Something else changed the guarded settings, and the rules are among them. */
    void rulesMayHaveChanged() {
        if (shadow != null) {
            shadow.book().lookAgain();
        }
    }

    private void sawRules(Context context) {
        if (rulesSeen.saw(shadow.book().standing())) {
            lookTwice(context.getApplicationContext());
        }
        sawClearing(context);
    }

    /**
     * The word outside the store and the switch in it must agree. If the switch is known to be off, or the white list
     * is empty without the owner meaning that, the word goes too, so that nothing can start it again.
     */
    private void sawClearing(Context context) {
        RuleBook book = shadow.book();
        if (!QuietNotes.mayClearByLists(context)) {
            clearingWorks = null;
        } else if (book.lists() == null) {
            clearingWorks = false; // Nobody can tell now what is important.
        } else if (!book.clearing().worksWith(book.lists())) {
            QuietNotes.writeByLists(context, false);
            clearingWorks = null;
            GuardianLog.tellThatClearingEnded(context);
        } else {
            clearingWorks = HiddenWords.now(context) != null;
        }
    }
}
