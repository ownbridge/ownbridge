// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The {@link ShadowLog} while the app runs: opens it when it is needed, saves it, removes what is too old, and
 * remembers what went wrong. A store that refuses is no fault of the Guardian's: a full phone must not put it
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

    /** Null until it is needed, and after the store was erased. */
    private ShadowLog shadow;
    /** The store that {@link #shadow} is in. */
    private Records store;
    /** The marks of the messages that the log of an erased store saw. None of their words. */
    private List<Long> marksBefore = Collections.emptyList();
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

    OpenLog(ScheduledExecutorService thread, RulesSeen rulesSeen, LogWatch watch) {
        this.thread = thread;
        this.rulesSeen = rulesSeen;
        this.watch = watch;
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
        ShadowLog opened = new ShadowLog(in, guarded, LogNotes.rulesWereLost(context));
        opened.rememberMarks(marksBefore);
        marksBefore = Collections.emptyList();
        shadow = opened;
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
        withCare(app, ShadowLog::save);
        saveTrouble = trouble;
    }

    private boolean hasUnsaved() {
        return shadow != null && shadow.hasUnsaved();
    }

    /** Removes what is too old, once an hour at most. */
    void tidy(Context context) {
        long now = System.currentTimeMillis();
        if (LogNotes.wasStarted(context) && Math.abs(now - tidiedAt) >= TIDY_EVERY_MS) {
            tidiedAt = now;
            withCare(context, log -> {
                log.tidy(now);
                log.book().finishTheMove();
            });
            tidyTrouble = trouble;
            watch.oldLinesStay(!tidyTrouble.isEmpty());
            if (!trouble.isEmpty()) {
                tidiedAt = now - TIDY_EVERY_MS + TRY_AGAIN_AFTER_MS;
            }
        }
    }

    // ---- Erasing --------------------------------------------------------------------------

    /** Takes every line out of the log. The store and the rules stay. */
    void erase(Context app) {
        trouble = "";
        if (LogNotes.wasStarted(app)) { // Otherwise there is nothing to erase, and no store need be made.
            withCare(app, log -> {
                log.erase();
                LogNotes.rememberErased(app);
            });
        }
        if (trouble.isEmpty()) {
            saveTrouble = "";
            tidyTrouble = "";
            watch.oldLinesStay(false);
        }
    }

    /** The store is erased, or is about to be. Only the marks of what was logged are remembered. */
    void letGo() {
        marksBefore = shadow == null ? marksBefore : shadow.marks();
        shadow = null;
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
        if (rulesSeen.saw(shadow.book().state())) {
            lookTwice(context.getApplicationContext());
        }
    }
}
