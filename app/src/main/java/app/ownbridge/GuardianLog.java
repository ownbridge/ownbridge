// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;

/**
 * The way to the Guardian's {@link ShadowLog} for the rest of the app. Everything that touches the log
 * is done on one thread of its own, one thing after another. So Android's calls and the screen
 * never wait for the store, and nothing is written while the store is being erased.
 *
 * <p>This class only passes things on to that thread. {@link NoticeQueue} has what the listener tells,
 * {@link OpenLog} the log itself, {@link LogWatch} and {@link RulesSeen} what the home screen
 * should know, and {@link LogNotes} what must be known also without the store.
 */
final class GuardianLog {
    private static final ScheduledExecutorService WORK = Executors.newSingleThreadScheduledExecutor();
    private static final RulesSeen RULES_SEEN = new RulesSeen();
    private static final LogWatch WATCH = new LogWatch();
    private static final OpenLog LOG = new OpenLog(WORK, RULES_SEEN, WATCH);
    private static final NoticeQueue QUEUE = new NoticeQueue(WORK, LOG);

    /** What the page shows. */
    static final class Look {
        List<LogEntry> entries = Collections.emptyList();
        /** What the owner decided, or null if that is not known. */
        GuardianRules rules = GuardianRules.NONE;
        /** Why they are not known, or that they are. If nobody could look now, {@link #trouble} says why. */
        RuleBook.State rulesState = RuleBook.State.KNOWN;
        int over;
        int damagedPages;
        String trouble = "";
    }

    /** Makes new rules of the ones there are. */
    interface RuleChange {
        GuardianRules to(GuardianRules rules) throws StoreException;
    }

    /** Work on the store itself. */
    interface StoreWork {
        void run() throws StoreException;
    }

    private GuardianLog() {
    }

    // ---- What the listener tells ----------------------------------------------------------

    /** Only for notifications of the owner's own profile. */
    static void posted(GuardianListener listener, StatusBarNotification posted) {
        QUEUE.posted(listener, posted);
    }

    static void removed(GuardianListener listener, String key) {
        QUEUE.removed(listener, key);
    }

    static void woke(GuardianListener listener) {
        QUEUE.woke(listener);
    }

    // ---- What the owner does --------------------------------------------------------------

    /** Reads the log and hands it over, on the log's own thread. */
    static void look(Context context, Consumer<Look> shown) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            Look look = new Look();
            LOG.tidy(app);
            if (LogNotes.rulesWereLost(app)) {
                look.rules = null;
                look.rulesState = RuleBook.State.LOST;
            }
            if (LogNotes.wasStarted(app)) {
                look.rules = null; // Until they were seen. The store may not open.
                look.rulesState = RuleBook.State.LOOK_AGAIN;
                LOG.lookForRulesNow(); // The owner is looking.
                LOG.saveWhatWaits(app);
                LOG.forTheOwner(app, log -> {
                    look.entries = log.newestFirst(System.currentTimeMillis());
                    look.rules = log.book().rules();
                    look.rulesState = log.book().state();
                    look.over = log.over() + QUEUE.turnedAway();
                    look.damagedPages = log.damagedPages();
                });
            }
            look.trouble = LOG.troubleToTell();
            shown.accept(look);
        });
    }

    /**
     * Leaves an app out of the log from now on, or takes it in again. {@code done} gets what went
     * wrong, or an empty text.
     */
    static void leaveOut(Context context, String app, boolean out, boolean eraseToo,
            Consumer<String> done) {
        change(context, log -> {
            RuleBook book = log.book();
            book.change(known(book).withLeftOut(app, out, System.currentTimeMillis()));
            if (eraseToo) {
                log.eraseApp(app);
            }
        }, done);
    }

    /** Changes the owner's rules. The caller must have checked that it is the owner who asks. */
    static void changeRules(Context context, RuleChange change, Consumer<String> done) {
        change(context, log -> {
            RuleBook book = log.book();
            book.change(change.to(known(book)));
        }, done);
    }

    /** For rules that are lost. If they are known after all, they stay as they are. */
    static void startRulesAgain(Context context, Consumer<String> done) {
        change(context, log -> log.book().startAgain(), done);
    }

    private static void change(Context context, OpenLog.Work work, Consumer<String> done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            LOG.forTheOwner(app, work);
            done.accept(LOG.trouble());
        });
    }

    private static GuardianRules known(RuleBook book) throws StoreException {
        if (book.rules() == null) {
            throw new StoreException("The Guardian's rules are not known. Look at its log first");
        }
        return book.rules();
    }

    static void erase(Context context, Consumer<String> done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            LOG.erase(app);
            done.accept(LOG.trouble());
        });
    }

    /** Removes what is too old, once an hour at most. Also when the Guardian no longer listens. */
    static void tidy(Context context) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> LOG.tidy(app));
    }

    // ---- For the home screen --------------------------------------------------------------

    /** How the Guardian's rules stood when somebody last looked. Quick. */
    static RuleBook.State rulesNow() {
        return RULES_SEEN.state();
    }

    /**
     * Whether the log works, as far as is known, for the home screen while the owner can see it. Quick. Once a
     * minute at most it has the log and the rules looked at.
     */
    static LogWatch.State follow(Context context) {
        if (WATCH.timeToAsk(SystemClock.elapsedRealtime())) {
            Context app = context.getApplicationContext();
            WORK.execute(() -> {
                try {
                    LOG.check(app);
                } finally {
                    WATCH.answered();
                }
            });
        }
        return WATCH.state();
    }

    /** For tests: the next one to look at the home screen need not wait for the minute to pass. */
    static void askSoon() {
        WATCH.askSoon();
    }

    /** The owner settled the safety settings on the Storage page, and the rules are among them. */
    static void rulesWereSettled() {
        WORK.execute(() -> {
            RULES_SEEN.forget();
            WATCH.askSoon();
            LOG.rulesMayHaveChanged();
        });
    }

    // ---- The store itself -----------------------------------------------------------------

    /**
     * Erases the store that the log is in, while nothing is written to it. What is still showing on
     * the phone does not come back into the log. Waits until it is done, so not for the main thread.
     */
    static void whileStill(Context context, StoreWork erasing) throws StoreException {
        Context app = context.getApplicationContext();
        waitFor(() -> {
            LOG.letGo();
            erasing.run(); // First of all, also if the phone is too full to write anything down.
            try {
                LogNotes.rememberErased(app);
            } finally {
                LogNotes.nothingLeft(app); // Or the next look would make a new store unasked.
            }
            RULES_SEEN.noLogYet(LogNotes.rulesWereLost(app));
            return null;
        }, "Erasing was interrupted");
    }

    /**
     * The owner starts the working store again because it does not open. The log goes on in the new one, but
     * keeps no words until the owner has started the rules again: those are lost, and an app
     * that was left out must not be logged again unasked. Waits until it is done, so not for the main thread.
     *
     * @return false if the store opens after all. Then nothing is erased
     */
    static boolean startStoreAgain(Context context) throws StoreException {
        Context app = context.getApplicationContext();
        return waitFor(() -> {
            // Before the erasing, or a stop in between would lose it.
            boolean lostBefore = LogNotes.rulesWereLost(app);
            if (!LogNotes.rulesAreLost(app, true)) {
                throw new StoreException("Nothing is erased. The phone cannot write, and may be full");
            }
            if (!LockedStorage.working(app).startAgain()) {
                LogNotes.rulesAreLost(app, lostBefore);
                return false;
            }
            LOG.letGo();
            try {
                LogNotes.rememberErased(app);
            } finally {
                LogNotes.notStarted(app);
            }
            RULES_SEEN.noLogYet(LogNotes.rulesWereLost(app));
            return true;
        }, "Starting again was interrupted");
    }

    /** Has something done on the log's own thread, and waits for it. */
    private static <T> T waitFor(Callable<T> work, String ifInterrupted) throws StoreException {
        try {
            return WORK.submit(work).get();
        } catch (ExecutionException failed) {
            throw failed.getCause() instanceof StoreException ? (StoreException) failed.getCause()
                    : new StoreException("Cannot erase", failed.getCause());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new StoreException(ifInterrupted, stopped);
        }
    }

    /** For tests: waits until everything that was asked before is done, and saves. */
    static List<LogEntry> settled(Context context) throws InterruptedException {
        List<LogEntry> entries = new ArrayList<>();
        try {
            WORK.submit(() -> LOG.with(context, log -> {
                log.save();
                entries.addAll(log.newestFirst(System.currentTimeMillis()));
            })).get();
        } catch (ExecutionException failed) {
            throw new IllegalStateException(failed.getCause());
        }
        return entries;
    }
}
