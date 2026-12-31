// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The way to the Guardian's {@link ShadowLog}, and to the {@link SummaryBook} beside it, for the rest of the app.
 * Everything that touches the two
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
    private static final OwnNotices NOTICES = new OwnNotices(WORK, GuardianLog::quietWords);
    private static final OpenLog LOG = new OpenLog(WORK, RULES_SEEN, WATCH, NOTICES);
    private static final NoticeQueue QUEUE = new NoticeQueue(WORK, LOG);
    /** Made at the first use, because it needs a context. See {@link #quiet}. */
    private static QuietBook quiet;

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

    /** What the Summary's page shows. */
    static final class SummaryLook {
        SummaryLines lines = SummaryLines.none();
        /** Those lines were really read. Something else can still be in trouble. */
        boolean wasRead;
        int over;
        int damagedPages;
        /** Something may have come in that is not here. */
        boolean mayMissSome;
        String trouble = "";
        /** How much was cleared of each app since the owner last saw all of this. Only if there is trouble now. */
        Map<String, Integer> cleared = Collections.emptyMap();
        /** Null if nobody can tell now what is on them. */
        OwnerLists lists = OwnerLists.NONE;
        /** False if nobody can tell now what is on the owner's lists. */
        boolean listsKnown;
        /** The owner put something on a list once. */
        boolean listsChosen;
    }

    /** What the page with the owner's lists shows. */
    static final class ListsLook {
        /** Null if they are not known. */
        OwnerLists lists = OwnerLists.NONE;
        /** The rules are known, and the lists are not. */
        boolean listsAreLost;
        GuardianRules rules = GuardianRules.NONE;
        /** What else can go on a list, but for the apps. */
        List<OwnerLists.Entry> chats = Collections.emptyList();
        List<OwnerLists.Entry> kinds = Collections.emptyList();
        List<ListChoices.Offer> offers = Collections.emptyList();
        String trouble = "";
    }

    /** What the page about Quiet shows. */
    static final class QuietLook {
        QuietTimes times = QuietTimes.NONE;
        /** The owner's lists, or null if nobody can tell now what is on them. */
        OwnerLists lists = OwnerLists.NONE;
        /** Null if nobody can tell now what the owner decided. Then Quiet cannot start. */
        GuardianRules rules = GuardianRules.NONE;
        /** How long the last one that was cleared could be heard, in milliseconds, or -1. */
        long lastTook;
        /** The apps on Quiet that keep putting back what is cleared. */
        Set<String> insisting = Collections.emptySet();
        String trouble = "";
    }

    /** What the page about clearing shows. */
    static final class ClearingLook {
        /** Null if nobody can tell now. */
        ClearForecast forecast;
        /** Null if they are not known. */
        OwnerLists lists;
        GuardianRules rules;
        String trouble = "";
    }

    /** Makes new rules of the ones there are. */
    interface RuleChange {
        GuardianRules to(GuardianRules rules) throws StoreException;
    }

    /** Makes new lists of the ones there are. */
    interface ListChange {
        OwnerLists to(OwnerLists lists) throws StoreException;
    }

    /** Changes something about messages in the Summary. */
    interface SummaryChange {
        void on(SummaryBook summary);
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

    /** @param reason Android's own number for why */
    static void removed(GuardianListener listener, StatusBarNotification removed, int reason) {
        QUEUE.removed(listener, removed, reason);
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

    /** Reads the Summary and hands it over, on the log's own thread. */
    static void lookAtSummary(Context context, Consumer<SummaryLook> shown) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            SummaryLook look = new SummaryLook();
            LOG.tidy(app);
            look.listsKnown = !LogNotes.wasStarted(app) && !LogNotes.rulesWereLost(app); // Then there are none yet.
            look.lists = look.listsKnown ? OwnerLists.NONE : null;
            if (LogNotes.wasStarted(app)) {
                LOG.saveWhatWaits(app);
                LOG.forTheOwner(app, log -> {
                    SummaryBook summary = LOG.summary();
                    look.lists = log.book().lists();
                    look.lines = summary.lines(System.currentTimeMillis(), log.book().rules(),
                            log.book().lists());
                    look.wasRead = true;
                    look.listsKnown = log.book().lists() != null;
                    look.listsChosen = look.listsKnown && log.book().lists().chosen();
                    look.over = summary.over() + QUEUE.turnedAway();
                    look.damagedPages = summary.damagedPages();
                    look.mayMissSome = summary.mayMissSome() || QUEUE.turnedAway() > 0;
                });
            }
            look.trouble = LOG.troubleToTell();
            if (look.trouble.isEmpty() && look.damagedPages == 0) {
                QuietNotes.forgetCleared(app);
            } else {
                look.cleared = QuietNotes.cleared(app);
            }
            shown.accept(look);
        });
    }

    /**
     * Changes something in the Summary, such as what is done, and saves it at once. {@code done} gets what went wrong,
     * or an empty text. If only the saving went wrong, the change holds until the app stops and is saved later.
     */
    static void changeSummary(Context context, SummaryChange change, Consumer<String> done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            LOG.forTheOwner(app, log -> {
                change.on(LOG.summary());
                LOG.saveBoth();
            });
            String trouble = LOG.trouble();
            LOG.saveSoon(app);
            done.accept(trouble);
        });
    }

    /**
     * The owner puts these messages away. Once that is saved, a notification of which all is done goes from the screen
     * too, if it still shows.
     *
     * @param gone gets the marks of those that did wait, before {@code done} is called
     * @param done as in {@link #changeSummary}
     */
    static void putAway(Context context, Collection<Long> marks, Collection<Long> gone, Consumer<String> done) {
        changeSummary(context, summary -> gone.addAll(summary.done(marks, System.currentTimeMillis())), trouble -> {
            done.accept(trouble);
            GuardianListener listener = Guardian.connectedNow();
            if (trouble.isEmpty() && !gone.isEmpty() && listener != null) {
                listener.carefully(() -> QUEUE.clearer().takeAwayDone(listener, gone));
            }
        });
    }

    // ---- Our own notifications ------------------------------------------------------------

    /** The alarm of a reminder went off. {@code done} is always called, also if the store does not open. */
    static void reminderIsDue(Context context, Runnable done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            try {
                NOTICES.alarmWentOff();
                if (LogNotes.wasStarted(app)) { // Otherwise all of it was erased.
                    LOG.withCare(app, log -> { }); // Whatever is due comes back with any work on the log.
                    if (LOG.summary() == null) {
                        NOTICES.tryAgainLater(app);
                    }
                    LOG.saveWhatWaits(app); // At once, as the app can be stopped as soon as this is done.
                }
            } finally {
                done.run();
            }
        });
    }

    /** The owner swiped the silent notification away. See {@link SummaryCount#newest} for the number. */
    static void countWasSwiped(Context context, long newest, Runnable done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            try {
                NOTICES.swiped(app, newest);
            } finally {
                done.run();
            }
        });
    }

    /** The owner looks at the Summary, or did until now, or swiped the reminders away. */
    static void remindersAreRead(Context context, Runnable done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            try {
                NOTICES.remindersAreRead(app);
            } finally {
                done.run();
            }
        });
    }

    /** The owner changed the switch of the silent notification, or what Android allows. */
    static void noticeSettingsChanged(Context context) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> NOTICES.settingsChanged(app));
    }

    /** Who to tell, on the log's own thread, when a reminder is due. Null for nobody. */
    static void whenReminderIsDue(Runnable told) {
        LOG.whenDue(told);
    }

    // ---- Quiet ----------------------------------------------------------------------------

    private static synchronized QuietBook quiet(Context context) {
        if (quiet == null) {
            quiet = new QuietBook(new QuietNotes(context.getApplicationContext()));
        }
        return quiet;
    }

    private static QuietBook.Store storeOf(Context context) {
        return () -> LockedStorage.working(context).records();
    }

    static Moment moment() {
        return new Moment(System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    /** Which apps are on Quiet, as far as is known without the store. Null if somebody has to look first. Quick. */
    static QuietTimes quietNow(Context context) {
        return quiet(context).known(moment());
    }

    /** The same, and looks in the store if need be. Only for the log's own thread. */
    static QuietTimes quietAsKept(Context context) {
        return quiet(context).now(storeOf(context), moment());
    }

    /** Has somebody look in the store, and then calls {@code done} on the log's own thread. */
    static void wakeQuiet(Context context, Runnable done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            quietAsKept(app);
            done.run();
        });
    }

    /** For our own silent notification. */
    private static String quietWords(Context context) {
        QuietTimes times = quietNow(context);
        return times == null || times.isEmpty() ? "" : QuietWords.brief(context, times);
    }

    static void lookAtQuiet(Context context, Consumer<QuietLook> shown) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            QuietLook look = new QuietLook();
            look.times = quietAsKept(app);
            look.lastTook = QUEUE.clearer().lastTook();
            look.insisting = new HashSet<>(look.times.apps());
            look.insisting.removeIf(each -> !QUEUE.clearer().insists(each));
            if (LogNotes.wasStarted(app) || LogNotes.rulesWereLost(app)) {
                look.rules = null; // Until they were seen. The store may not open.
                look.lists = null;
            }
            if (LogNotes.wasStarted(app)) {
                LOG.lookForRulesNow(); // The owner is looking.
                LOG.forTheOwner(app, log -> {
                    look.rules = log.book().rules();
                    look.lists = log.book().lists();
                });
            }
            look.trouble = LOG.trouble();
            shown.accept(look);
        });
    }

    /**
     * Puts an app on Quiet for so many hours, or gives it so many more. It ends by itself, so nobody is asked for a
     * fingerprint. {@code done} gets what went wrong, or an empty text.
     */
    static void startQuiet(Context context, String app, int hours, Consumer<String> done) {
        int asked = quiet(context).stops();
        change(context, log -> {
            if (known(log.book()).leavesOut(app)) {
                throw new StoreException("This app is left out of the log, so nothing of it can be cleared");
            }
            if (HiddenWords.now(context) == null || !Clearer.canBeOpened(context, app)) {
                throw new StoreException("Quiet does not work for this app on this phone");
            }
            log.book().keep(); // Always before something else goes in the store, or the rules would look lost.
            quiet(context).start(storeOf(context), app, hours, moment(), asked);
            NOTICES.quietChanged(context.getApplicationContext());
        }, done);
    }

    /**
     * Ends Quiet, for one app or for all if {@code app} is null. If that leaves none it is done at once, also while the
     * store does not open or the log's own thread waits for it. {@code done} gets what went wrong, or an empty text.
     */
    static void stopQuiet(Context context, String app, Consumer<String> done) {
        Context whole = context.getApplicationContext();
        QuietBook book = quiet(whole);
        QuietTimes now = book.known(moment());
        if (app == null || now != null && now.without(app).isEmpty()) {
            boolean written = book.stopAll();
            if (written) {
                done.accept("");
            }
            WORK.execute(() -> {
                boolean cleaned = book.clean(storeOf(whole));
                NOTICES.quietChanged(whole);
                if (!written) {
                    done.accept(cleaned ? "" : whole.getString(R.string.quiet_stop_not_written));
                }
            });
            return;
        }
        book.stopNow(app);
        WORK.execute(() -> {
            QuietBook.Stopped how = book.stop(storeOf(whole), app, moment());
            NOTICES.quietChanged(whole);
            done.accept(how == QuietBook.Stopped.THAT_ONE ? "" : whole.getString(
                    how == QuietBook.Stopped.ALL_OF_THEM ? R.string.quiet_stopped_all : R.string.quiet_stop_not_written));
        });
    }

    // ---- Clearing by the owner's lists ----------------------------------------------------

    /** Goes up each time that the owner stops it, so that a start that was slow does not undo that. */
    private static final AtomicInteger CLEARING_STOPS = new AtomicInteger();

    /**
     * How clearing stands by the two words for it, as far as is known. Quick, and for any thread. Whether the Guardian
     * can work now is not in it. For what the owner gets to see there is {@link InfoStrip#clearingNow}.
     */
    static ClearingState clearingNow(Context context) {
        return ClearingState.of(QuietNotes.mayClearByLists(context), LOG.clearingWorks());
    }

    /** Nothing waits that came in too fast to be read. Quick. */
    static boolean allIsRead() {
        return !QUEUE.isBehind();
    }

    /** Works out what clearing would have done, on the log's own thread. Nothing is cleared by it. */
    static void lookAtClearing(Context context, Consumer<ClearingLook> shown) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            ClearingLook look = new ClearingLook();
            LOG.tidy(app);
            if (LogNotes.wasStarted(app)) {
                LOG.lookForRulesNow(); // The owner is looking.
                LOG.forTheOwner(app, log -> {
                    look.rules = log.book().rules();
                    look.lists = log.book().lists();
                    if (look.lists != null) {
                        long now = System.currentTimeMillis();
                        look.forecast = new ClearForecast(log.newestFirst(now),
                                LOG.summary().newestFirst(now, look.rules), look.lists,
                                each -> Clearer.canBeOpened(app, each));
                    }
                });
            }
            look.trouble = LOG.trouble();
            shown.accept(look);
        });
    }

    /**
     * Switches clearing on. The caller must have checked that it is the owner who asks. {@code done} gets what went
     * wrong, or an empty text.
     *
     * @param emptyIsMeant the owner said that the white list is empty on purpose
     */
    static void startClearing(Context context, boolean emptyIsMeant, Consumer<String> done) {
        Context app = context.getApplicationContext();
        int asked = CLEARING_STOPS.get();
        change(app, log -> {
            if (HiddenWords.now(app) == null) {
                throw new StoreException("Clearing does not work on this phone");
            }
            // First in the store, and the word outside it last. If it ends in between, it is off.
            log.book().changeClearing(Clearing.on(emptyIsMeant));
            synchronized (CLEARING_STOPS) {
                if (CLEARING_STOPS.get() != asked) {
                    throw new StoreException("Clearing did not start, because it was stopped meanwhile. Try again");
                }
                if (!QuietNotes.writeByLists(app, true)) {
                    QuietNotes.writeByLists(app, false);
                    throw new StoreException("Clearing did not start. The phone cannot write, and may be full");
                }
            }
        }, done);
    }

    /** At once, for any thread. @return whether the phone wrote it down */
    private static boolean stopClearingNow(Context app) {
        synchronized (CLEARING_STOPS) {
            CLEARING_STOPS.incrementAndGet();
            return QuietNotes.writeByLists(app, false);
        }
    }

    /**
     * Stops clearing, and ends Quiet too. It holds at once, also while the store does not open or the log's own thread
     * waits for it. {@code done} gets what went wrong, or an empty text.
     */
    static void stopClearing(Context context, Consumer<String> done) {
        Context app = context.getApplicationContext();
        boolean written = stopClearingNow(app) & quiet(app).stopAll();
        if (written) {
            done.accept("");
        }
        WORK.execute(() -> {
            boolean[] off = new boolean[1];
            if (LogNotes.wasStarted(app)) {
                LOG.withCare(app, log -> {
                    if (log.book().clearing().on) {
                        log.book().changeClearing(Clearing.OFF);
                    }
                    off[0] = log.book().state() == RuleBook.State.KNOWN;
                });
            }
            boolean cleaned = quiet(app).clean(storeOf(app));
            NOTICES.quietChanged(app);
            if (!written) {
                done.accept(off[0] && cleaned ? "" : app.getString(R.string.clearing_stop_not_written));
            }
        });
    }

    /** It was not the owner who stopped it, and then the owner must hear why everything rings again. */
    static void tellThatClearingEnded(Context context) {
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(app, R.string.clearing_ended, Toast.LENGTH_LONG).show());
    }

    // ---- The owner's lists and rules ------------------------------------------------------

    /** Reads the owner's lists and what could go on them, and hands that over on the log's own thread. */
    static void lookAtLists(Context context, Consumer<ListsLook> shown) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            ListsLook look = new ListsLook();
            LOG.tidy(app);
            if (LogNotes.wasStarted(app) || LogNotes.rulesWereLost(app)) {
                look.lists = null; // Until they were seen. The store may not open.
                look.rules = null;
            }
            if (LogNotes.wasStarted(app)) {
                LOG.lookForRulesNow(); // The owner is looking.
                LOG.forTheOwner(app, log -> {
                    RuleBook book = log.book();
                    look.listsAreLost = book.listsAreLost();
                    look.rules = book.rules();
                    look.lists = book.lists();
                    if (look.lists != null) {
                        long now = System.currentTimeMillis();
                        look.chats = ListChoices.chats(log.newestFirst(now), look.rules, look.lists);
                        look.kinds = ListChoices.kinds(LOG.summary().newestFirst(now, look.rules), look.lists);
                        look.offers = ListChoices.offers(look.rules, look.lists);
                    }
                });
            }
            look.trouble = LOG.trouble(); // Only of this look. That the log cannot be saved is told elsewhere.
            shown.accept(look);
        });
    }

    /**
     * Leaves an app out of the log from now on, or takes it in again. Left out, it goes from the Summary at once, and
     * from the log only if {@code eraseToo}. {@code done} gets what went wrong, or an empty text.
     */
    static void leaveOut(Context context, String app, boolean out, boolean eraseToo,
            Consumer<String> done) {
        change(context, log -> {
            RuleBook book = log.book();
            book.change(known(book).withLeftOut(app, out, System.currentTimeMillis()));
            try {
                if (eraseToo) {
                    log.eraseApp(app);
                }
            } finally { // Whatever went wrong with the log, this must not be left.
                if (out) {
                    if (quietAsKept(context).has(app)) { // Nothing of it can be cleared any more.
                        quiet(context).stop(storeOf(context), app, moment());
                        NOTICES.quietChanged(context.getApplicationContext());
                    }
                    try {
                        LOG.summary().eraseApp(app);
                    } finally {
                        book.takeLeftOutAppsOffLists();
                    }
                }
            }
        }, done);
    }

    /**
     * Changes the owner's rules. The caller must have checked that it is the owner who asks. Only tests use it since
     * the page for it is gone, but the log still goes by what was chosen there.
     */
    static void changeRules(Context context, RuleChange change, Consumer<String> done) {
        change(context, log -> {
            RuleBook book = log.book();
            book.change(change.to(known(book)));
        }, done);
    }

    /** Changes the owner's lists. The caller must have checked that it is the owner who asks. */
    static void changeLists(Context context, ListChange change, Consumer<String> done) {
        change(context, log -> {
            RuleBook book = log.book();
            known(book);
            if (book.lists() == null) {
                throw new StoreException("Your lists cannot be read. Start them again first");
            }
            book.changeLists(change.to(book.lists()));
        }, done);
    }

    /** For lists that cannot be read. If they can after all, they stay as they are. */
    static void startListsAgain(Context context, Consumer<String> done) {
        change(context, log -> log.book().startListsAgain(), done);
    }

    /** For rules that are lost. If they are known after all, they stay as they are. */
    static void startRulesAgain(Context context, Consumer<String> done) {
        change(context, log -> {
            if (log.book().rules() == null && QuietNotes.mayClearByLists(context)) {
                // Before anything else, or it could go on without the apps that were left out.
                QuietNotes.writeByLists(context, false);
                tellThatClearingEnded(context);
            }
            log.book().startAgain();
        }, done);
    }

    private static void change(Context context, OpenLog.Work work, Consumer<String> done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            LOG.forTheOwner(app, work);
            String trouble = LOG.trouble();
            if (!trouble.isEmpty() && QuietNotes.mayClearByLists(app)) {
                LOG.withCare(app, log -> { }); // The first half can be done, and then the switch may be off.
            }
            done.accept(trouble);
        });
    }

    private static GuardianRules known(RuleBook book) throws StoreException {
        if (book.rules() == null) {
            throw new StoreException("The Guardian's rules are not known. Look at its log first");
        }
        return book.rules();
    }

    /** The log, and the Summary with it. */
    static void erase(Context context, Consumer<String> done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            LOG.erase(app);
            done.accept(LOG.trouble());
        });
    }

    /** Only the Summary. The log stays. */
    static void eraseSummary(Context context, Consumer<String> done) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            LOG.eraseSummary(app);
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

    /** How much waits in the Summary, as far as is known. Quick. {@link #follow} sees to it that somebody looks. */
    static SummaryCount summaryCount() {
        return LOG.count();
    }

    /** The apps' own links to what is in the Summary, as they are now. Quick. */
    static LiveLinks links() {
        return LOG.links();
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
            quiet(app).stopAll();
            stopClearingNow(app);
            LOG.letGo(app);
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
            quiet(app).stopAll();
            if (!LockedStorage.working(app).startAgain()) {
                LogNotes.rulesAreLost(app, lostBefore);
                return false;
            }
            stopClearingNow(app); // If this does not come to pass, the switch is gone with the store all the same.
            LOG.letGo(app);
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
                LOG.saveBoth();
                entries.addAll(log.newestFirst(System.currentTimeMillis()));
            })).get();
        } catch (ExecutionException failed) {
            throw new IllegalStateException(failed.getCause());
        }
        return entries;
    }
}
