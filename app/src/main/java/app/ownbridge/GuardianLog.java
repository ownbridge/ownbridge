// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The way to the Guardian's {@link ShadowLog} for the rest of the app. Everything that touches the log
 * is done here on one thread of its own, one thing after another. So Android's calls and the screen
 * never wait for the store, and nothing is written while the store is being erased.
 */
final class GuardianLog {
    /** More than this at once is counted and not looked at, so a flood cannot fill the memory. */
    private static final int MOST_WAITING = 200;
    /** For one app, so that a flood of one does not keep out the others. */
    private static final int MOST_WAITING_OF_ONE = 50;
    /** Messages come in bunches, and the page is written once for the bunch. */
    private static final long SAVE_AFTER_MS = 2_000;
    private static final long TRY_AGAIN_AFTER_MS = 60_000;
    /** A summary can come before what it sums up. */
    private static final long SUMMARY_WAITS_MS = 3_000;
    private static final long TIDY_EVERY_MS = 60 * 60 * 1000L;
    private static final long LOOK_TWICE_AFTER_MS = 2_000;
    private static final String SAVED = "guardian";
    private static final String STARTED = "log.started";
    private static final String ERASED_AT = "log.erased.at";
    /** The owner started the store again because it did not open. The Guardian's rules went with it. */
    private static final String RULES_LOST = "log.choices.lost";

    private static final ScheduledExecutorService WORK = Executors.newSingleThreadScheduledExecutor();
    /** How many notifications of each app are waiting to be looked at. */
    private static final Map<String, Integer> WAITING = new HashMap<>();
    private static final AtomicInteger TURNED_AWAY = new AtomicInteger();

    // Only the thread above touches these.
    private static NoticeSorter sorter = new NoticeSorter();
    private static ShadowLog log;
    private static Records store;
    /** The marks of the messages that the log of an erased store saw. None of their words. */
    private static List<Long> before = Collections.emptyList();
    private static long tidiedAt;
    /** When the owner's rules were last looked for while they were not known. */
    private static long lookedForRulesAt;
    private static boolean saveIsPlanned;
    /** The keys of summaries that wait, with how often, and those that went away meanwhile. */
    private static final Map<String, Integer> SUMMARIES = new HashMap<>();
    private static final Set<String> GONE = new HashSet<>();
    /** What went wrong with the store the last time, or empty. */
    private static String trouble = "";
    /** What went wrong with saving, until saving works again. */
    private static String saveTrouble = "";
    /** What went wrong with removing what is too old, until that works again. */
    private static String tidyTrouble = "";

    /** How the rules stood when somebody last looked. {@code LOOK_AGAIN}: nobody has been able to yet. */
    private static volatile RuleBook.State rulesSeen = RuleBook.State.LOOK_AGAIN;
    private static volatile long rulesAskedAt = -TRY_AGAIN_AFTER_MS;
    /** Whether such a look still waits for its turn. If the key store hangs, no more are added. */
    private static final AtomicBoolean ASKING = new AtomicBoolean();
    // Only the log's own thread touches these two.
    /** Something seems wrong with the rules, but it was seen only once. */
    private static boolean rulesDoubted;
    /** What is going on now is a new look, after the one that gave the doubt. */
    private static boolean secondLook;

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

    /** Work on the log that the store can refuse. */
    private interface Work {
        void on(ShadowLog log) throws StoreException;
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
        String app = posted.getPackageName();
        if (!mayWait(app)) {
            TURNED_AWAY.incrementAndGet();
            return;
        }
        Notice notice = NoticeReader.read(posted, false);
        WORK.execute(() -> {
            noLongerWaits(app);
            listener.carefully(() -> handle(listener, notice));
        });
    }

    static void removed(GuardianListener listener, String key) {
        String brief = NoticeReader.brief(key);
        WORK.execute(() -> listener.carefully(() -> {
            sorter.gone(brief);
            if (SUMMARIES.containsKey(brief)) {
                GONE.add(brief);
            }
        }));
    }

    private static boolean mayWait(String app) {
        synchronized (WAITING) {
            int all = 0;
            for (int each : WAITING.values()) {
                all += each;
            }
            int own = WAITING.getOrDefault(app, 0);
            if (all >= MOST_WAITING || own >= MOST_WAITING_OF_ONE) {
                return false;
            }
            WAITING.put(app, own + 1);
            return true;
        }
    }

    private static void noLongerWaits(String app) {
        synchronized (WAITING) {
            WAITING.computeIfPresent(app, (name, many) -> many > 1 ? many - 1 : null);
        }
    }

    /** The Guardian woke. What is showing already was not seen by it, so it is logged as late. */
    static void woke(GuardianListener listener) {
        WORK.execute(() -> listener.carefully(() -> {
            StatusBarNotification[] showing;
            try {
                showing = listener.getActiveNotifications();
            } catch (RuntimeException noAnswer) { // Too much for one answer, or it was let go again.
                return;
            }
            if (showing == null) {
                return;
            }
            Set<String> keys = new HashSet<>();
            for (StatusBarNotification each : showing) {
                keys.add(NoticeReader.brief(each.getKey()));
            }
            sorter.keepOnly(keys);
            Arrays.sort(showing, Comparator.comparingLong(StatusBarNotification::getPostTime));
            for (StatusBarNotification each : showing) {
                if (listener.isForTheOwner(each)) {
                    handle(listener, NoticeReader.read(each, true));
                }
            }
        }));
    }

    private static void handle(GuardianListener listener, Notice notice) {
        if (!notice.summary) {
            log(listener, notice);
            return;
        }
        if (!mayWait(notice.app)) {
            TURNED_AWAY.incrementAndGet();
            return;
        }
        SUMMARIES.merge(notice.key, 1, Integer::sum);
        GONE.remove(notice.key);
        WORK.schedule(() -> {
            noLongerWaits(notice.app);
            boolean last = SUMMARIES.merge(notice.key, -1, Integer::sum) == 0;
            if (last) {
                SUMMARIES.remove(notice.key);
            }
            boolean gone = last && GONE.remove(notice.key);
            listener.carefully(() -> {
                log(listener, notice);
                if (gone) {
                    sorter.gone(notice.key);
                }
            });
        }, SUMMARY_WAITS_MS, TimeUnit.MILLISECONDS);
    }

    private static void log(Context context, Notice notice) {
        long now = System.currentTimeMillis();
        boolean[] opened = new boolean[1];
        with(context, log -> {
            opened[0] = true;
            log.countOver(TURNED_AWAY.getAndSet(0));
            long erasedAt = erasedAt(context, now);
            log.addAll(sorter.sort(notice, log.book().rules(), now), erasedAt, now);
        });
        if (!opened[0]) {
            TURNED_AWAY.incrementAndGet(); // It is lost, and counted once the store opens again.
        }
        if (!trouble.isEmpty()) {
            saveTrouble = trouble;
        }
        if (log != null && log.hasUnsaved()) {
            planSave(context.getApplicationContext(), SAVE_AFTER_MS);
        }
        tidyNow(context);
    }

    private static void planSave(Context app, long after) {
        if (saveIsPlanned) {
            return;
        }
        saveIsPlanned = true;
        WORK.schedule(() -> {
            saveIsPlanned = false;
            save(app);
            if (log != null && log.hasUnsaved()) {
                planSave(app, TRY_AGAIN_AFTER_MS); // The phone may be full. The lines wait in memory.
            }
        }, after, TimeUnit.MILLISECONDS);
    }

    /** Reading the log from memory works also on a full phone, so this trouble is kept apart. */
    private static void save(Context app) {
        if (log == null || !log.hasUnsaved()) { // Then no store need be opened, or even made, for it.
            saveTrouble = "";
            return;
        }
        withCare(app, ShadowLog::save);
        saveTrouble = trouble;
    }

    // ---- What the owner does --------------------------------------------------------------

    /** Reads the log and hands it over, on the log's own thread. */
    static void look(Context context, Consumer<Look> shown) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            Look look = new Look();
            tidyNow(app);
            if (rulesWereLost(app)) {
                look.rules = null;
                look.rulesState = RuleBook.State.LOST;
            }
            if (wasStarted(app)) {
                look.rules = null; // Until they were seen. The store may not open.
                look.rulesState = RuleBook.State.LOOK_AGAIN;
                lookedForRulesAt = 0; // The owner is looking, so look now.
                if (log != null && log.hasUnsaved() || !saveTrouble.isEmpty()) {
                    save(app);
                }
                withCare(app, log -> {
                    look.entries = log.newestFirst(System.currentTimeMillis());
                    look.rules = log.book().rules();
                    look.rulesState = log.book().state();
                    look.over = log.over() + TURNED_AWAY.get();
                    look.damagedPages = log.damagedPages();
                });
            }
            look.trouble = !saveTrouble.isEmpty() ? saveTrouble
                    : !trouble.isEmpty() ? trouble : tidyTrouble;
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

    /**
     * How the Guardian's rules stand, as far as is known, for the home screen while the owner can see it.
     * Quick. If nobody has looked yet, or something was wrong, it has them looked at now and then.
     */
    static RuleBook.State followRules(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (rulesSeen != RuleBook.State.KNOWN && now - rulesAskedAt >= TRY_AGAIN_AFTER_MS
                && ASKING.compareAndSet(false, true)) {
            rulesAskedAt = now;
            Context app = context.getApplicationContext();
            WORK.execute(() -> {
                try {
                    lookAtRules(app);
                } finally {
                    ASKING.set(false);
                }
            });
        }
        return rulesSeen;
    }

    private static void lookAtRules(Context app) {
        if (wasStarted(app)) {
            lookedForRulesAt = 0; // So that rules that are not known are looked for again.
            secondLook = rulesDoubted;
            try {
                withCare(app, log -> { });
            } finally {
                secondLook = false;
            }
        } else {
            noLogYet(app);
        }
    }

    /** One failed read of a file is no reason for a warning, so trouble only counts if a second look finds it too. */
    private static void sawRules(Context context, RuleBook.State state) {
        boolean toldAlready = rulesSeen == RuleBook.State.LOST || rulesSeen == RuleBook.State.NOT_TRUSTED;
        if (state == RuleBook.State.KNOWN) {
            rulesDoubted = false;
            rulesSeen = state;
        } else if (secondLook || toldAlready) {
            rulesSeen = state;
        } else if (!rulesDoubted) {
            rulesDoubted = true;
            Context app = context.getApplicationContext();
            WORK.schedule(() -> lookAtRules(app), LOOK_TWICE_AFTER_MS, TimeUnit.MILLISECONDS);
        }
    }

    /** Without a log no store need be opened, or even made, to tell. */
    private static void noLogYet(Context context) {
        rulesDoubted = false;
        rulesSeen = rulesWereLost(context) ? RuleBook.State.LOST : RuleBook.State.KNOWN;
    }

    /** The owner settled the safety settings on the Storage page, and the rules are among them. */
    static void rulesWereSettled() {
        WORK.execute(() -> {
            rulesSeen = RuleBook.State.LOOK_AGAIN;
            rulesDoubted = false;
            rulesAskedAt = -TRY_AGAIN_AFTER_MS;
            if (log != null) {
                log.book().lookAgain();
            }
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
            trouble = "";
            if (wasStarted(app)) { // Otherwise there is nothing to erase, and no store need be made.
                withCare(app, log -> {
                    log.erase();
                    rememberErased(app);
                });
            }
            if (trouble.isEmpty()) {
                saveTrouble = "";
                tidyTrouble = "";
            }
            done.accept(trouble);
        });
    }

    private static void change(Context context, Work work, Consumer<String> done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            withCare(app, work);
            done.accept(trouble);
        });
    }

    /**
     * Erases the store that the log is in, while nothing is written to it. What is still showing on
     * the phone does not come back into the log. Waits until it is done, so not for the main thread.
     */
    static void whileStill(Context context, StoreWork erasing) throws StoreException {
        Context app = context.getApplicationContext();
        try {
            WORK.submit(() -> {
                before = log == null ? before : log.marks();
                log = null;
                store = null;
                trouble = "";
                saveTrouble = "";
                tidyTrouble = "";
                erasing.run(); // First of all, also if the phone is too full to write anything down.
                rememberErased(app);
                saved(app).edit().putBoolean(STARTED, false).putBoolean(RULES_LOST, false).commit();
                noLogYet(app);
                return null;
            }).get();
        } catch (ExecutionException failed) {
            throw asStoreException(failed);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new StoreException("Erasing was interrupted", stopped);
        }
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
        try {
            return WORK.submit(() -> {
                // Before the erasing, or a stop in between would lose it.
                boolean lostBefore = rulesWereLost(app);
                if (!saved(app).edit().putBoolean(RULES_LOST, true).commit()) {
                    throw new StoreException("Nothing is erased. The phone cannot write, and may be full");
                }
                if (!LockedStorage.working(app).startAgain()) {
                    saved(app).edit().putBoolean(RULES_LOST, lostBefore).commit();
                    return false;
                }
                before = log == null ? before : log.marks();
                log = null;
                store = null;
                trouble = "";
                saveTrouble = "";
                tidyTrouble = "";
                rememberErased(app);
                saved(app).edit().putBoolean(STARTED, false).commit();
                noLogYet(app);
                return true;
            }).get();
        } catch (ExecutionException failed) {
            throw asStoreException(failed);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new StoreException("Starting again was interrupted", stopped);
        }
    }

    private static StoreException asStoreException(ExecutionException failed) {
        return failed.getCause() instanceof StoreException ? (StoreException) failed.getCause()
                : new StoreException("Cannot erase", failed.getCause());
    }

    /** Removes what is too old, once an hour at most. Also when the Guardian no longer listens. */
    static void tidy(Context context) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> tidyNow(app));
    }

    // ---- On the log's own thread ----------------------------------------------------------

    private static void tidyNow(Context context) {
        long now = System.currentTimeMillis();
        if (wasStarted(context) && Math.abs(now - tidiedAt) >= TIDY_EVERY_MS) {
            tidiedAt = now;
            withCare(context, log -> {
                log.tidy(now);
                log.book().finishTheMove();
            });
            tidyTrouble = trouble;
            if (!trouble.isEmpty()) {
                tidiedAt = now - TIDY_EVERY_MS + TRY_AGAIN_AFTER_MS;
            }
        }
    }

    /**
     * Does something with the log. A store that refuses is remembered for the page to tell, and is no
     * fault of the Guardian's: a full phone must not put it to sleep.
     */
    private static void with(Context context, Work work) {
        try {
            // Asked for anew each time, because after erasing there is another store.
            WorkingStore working = LockedStorage.working(context);
            Records now = working.records();
            if (log == null || store != now) {
                ShadowLog opened = new ShadowLog(now, working.guarded(), rulesWereLost(context));
                opened.rememberMarks(before);
                before = Collections.emptyList();
                log = opened;
                store = now;
                saved(context).edit().putBoolean(STARTED, true).commit();
            }
            if (log.book().rules() == null
                    && Math.abs(System.currentTimeMillis() - lookedForRulesAt) >= TRY_AGAIN_AFTER_MS) {
                lookedForRulesAt = System.currentTimeMillis();
                log.book().lookAgainUnlessKnown();
            }
            log.book().lookIfNeeded(); // If nobody can tell how the rules stand, nothing is done at all.
            sawRules(context, log.book().state());
            work.on(log);
            sawRules(context, log.book().state()); // The work may have changed them.
            trouble = "";
            if (log.book().rules() != null && rulesWereLost(context)) {
                saved(context).edit().putBoolean(RULES_LOST, false).apply(); // The owner settled it.
            }
        } catch (StoreException refused) {
            trouble = refused.getMessage();
        }
    }

    /**
     * The same for what no notification asked for, so that the listener does not see to its faults. The
     * page then says that something went wrong, and does not wait for ever.
     */
    private static void withCare(Context context, Work work) {
        try {
            with(context, work);
        } catch (RuntimeException fault) {
            trouble = fault.getClass().getSimpleName();
        }
    }

    /** Whether there ever was a log. Looking for one would otherwise make the store and its key. */
    private static boolean wasStarted(Context context) {
        return saved(context).getBoolean(STARTED, false);
    }

    private static boolean rulesWereLost(Context context) {
        return saved(context).getBoolean(RULES_LOST, false);
    }

    private static void rememberErased(Context context) throws StoreException {
        if (!saved(context).edit().putLong(ERASED_AT, System.currentTimeMillis()).commit()) {
            throw new StoreException("It is erased, but what still shows on the phone may come back into the log");
        }
    }

    /** Nothing sent before this goes into the log. A time that is still to come is from a wrong clock. */
    private static long erasedAt(Context context, long now) {
        long at = saved(context).getLong(ERASED_AT, 0);
        return at <= now ? at : 0;
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences(SAVED, Context.MODE_PRIVATE);
    }

    /** For tests: waits until everything that was asked before is done, and saves. */
    static List<LogEntry> settled(Context context) throws InterruptedException {
        List<LogEntry> entries = new ArrayList<>();
        try {
            WORK.submit(() -> with(context, log -> {
                log.save();
                entries.addAll(log.newestFirst(System.currentTimeMillis()));
            })).get();
        } catch (ExecutionException failed) {
            throw new IllegalStateException(failed.getCause());
        }
        return entries;
    }
}
