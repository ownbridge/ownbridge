// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.pm.LauncherApps;
import android.os.Process;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Takes notifications away from the screen: of the apps that the owner put on Quiet, while clearing is on all that is
 * not important by the owner's lists, and what the owner put away with Done. This is the only place that does.
 * Whether one may go is up to {@link ClearRules}, and when is up to {@link ClearPlan}. Nothing goes before the
 * {@link SummaryBook} has all of it and is saved, and at any doubt or fault it stays.
 *
 * <p>For the log's own thread, but for what the pages ask.
 *
 * <p>Known limit: Android holds a new version of a notification for a fifth of a second before it tells us. If the one
 * before it is cleared in that time, the new one goes with it, and nobody can know.
 */
final class Clearer {
    /** For tests, which cannot post as an app that the owner can open. */
    static volatile String countsAsAnApp = "";

    /** One that is to go, and what must be there when it does. */
    private static final class Attempt {
        final GuardianListener listener;
        final Notice notice;
        /** Android's own name for it. Ours can be shorter. */
        final String name;
        /** Its lines in the Summary. */
        final List<Long> marks;
        /** What is new in the log. */
        final List<Long> logMarks;
        /** The owner put away all that is in it. So it was seen, and does not count as cleared. */
        final boolean isDone;
        /** None of its words are kept, so it may only go while its app is on the black list. */
        final boolean withoutWords;

        Attempt(GuardianListener listener, Notice notice, String name, List<Long> marks, List<Long> logMarks,
                boolean isDone, boolean withoutWords) {
            this.listener = listener;
            this.notice = notice;
            this.name = name;
            this.marks = marks;
            this.logMarks = logMarks;
            this.isDone = isDone;
            this.withoutWords = withoutWords;
        }
    }

    private final ScheduledExecutorService thread;
    private final OpenLog log;
    private final ClearPlan plan;
    private final Predicate<String> isBehind;
    /** Those that wait a moment, by our name for them. */
    private final Map<String, Attempt> waiting = new HashMap<>();
    /** The chats with something new in them that is not cleared yet, by our name for their notification. */
    private final Set<String> newsWaits = new HashSet<>();
    /** Those that Android was asked to take away, and that it did not answer yet. */
    private final Map<String, Attempt> asked = new HashMap<>();

    /** From when Android had the last one until it was gone, in milliseconds. That is how long it could be heard. */
    private volatile long lastTook = -1;
    /** The apps that put back what is cleared, and until when they are left alone. */
    private final Map<String, Long> insisting = new ConcurrentHashMap<>();

    /** @param isBehind whether something of this app came in that nobody has read yet */
    Clearer(ScheduledExecutorService thread, OpenLog log, ClearPlan plan, Predicate<String> isBehind) {
        this.thread = thread;
        this.log = log;
        this.plan = plan;
        this.isBehind = isBehind;
    }

    long lastTook() {
        return lastTook;
    }

    boolean insists(String app) {
        Long until = insisting.get(app);
        return until != null && SystemClock.elapsedRealtime() < until;
    }

    /** Whether the owner finds it in the list of all apps. Those that are not there belong to the phone itself. */
    static boolean canBeOpened(Context context, String app) {
        try {
            return app.equals(countsAsAnApp) || !context.getSystemService(LauncherApps.class)
                    .getActivityList(app, Process.myUserHandle()).isEmpty();
        } catch (RuntimeException noAnswer) {
            return false;
        }
    }

    // ---- What comes in --------------------------------------------------------------------

    /** Something was posted. Whatever was to go under this name has changed, and is looked at anew. */
    void posted(Notice notice, long when) {
        waiting.remove(notice.key); // What Android was asked before this can still be on its way, so that stays.
        plan.posted(notice.key, when);
    }

    /**
     * Whether the owner wants it cleared, and why. Asked before the Summary takes it in.
     *
     * @param book how the owner's lists and the switch for clearing stand now
     */
    ClearRules.Why wants(GuardianListener listener, Notice notice, RuleBook book) {
        return notice.messages.isEmpty() && plan.isLeftAlone(notice.key, SystemClock.elapsedRealtime())
                ? ClearRules.Why.STAYS : decide(listener, notice, book);
    }

    private static ClearRules.Why decide(GuardianListener listener, Notice notice, RuleBook book) {
        boolean onQuiet = GuardianLog.quietAsKept(listener).has(notice.app);
        boolean clearing = isClearing(listener, book);
        return !onQuiet && !clearing ? ClearRules.Why.STAYS : ClearRules.decide(notice,
                canBeOpened(listener, notice.app), HiddenWords.now(listener), onQuiet, clearing, book.lists());
    }

    private static boolean isClearing(Context context, RuleBook book) {
        return QuietNotes.mayClearByLists(context) && book.clearing().worksWith(book.lists());
    }

    /** See {@link ClearRules#mayGoWithoutWords}. */
    boolean mayGoWithoutWords(GuardianListener listener, Notice notice, RuleBook book) {
        return ClearRules.mayGoWithoutWords(notice, isClearing(listener, book), book.lists());
    }

    /**
     * The Summary has it. Saves that, and then clears it, now or as soon as it no longer changes all the time.
     *
     * @param why what {@link #wants} said
     * @param withoutWords what {@link #mayGoWithoutWords} said
     */
    void saveAndClear(GuardianListener listener, Notice notice, String name, NoticeRules.Kept kept,
            SummaryBook.Taken taken, ClearRules.Why why, boolean withoutWords) {
        if (!ClearRules.allIsThere(kept, taken.found, withoutWords) || !log.saveNow(listener)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (ClearRules.bringsNews(kept, taken.found)) {
            newsWaits.add(notice.key); // It can be posted once more before it is cleared, and is still news then.
        }
        if (plan.leaveAlone(notice.key, notice.said(), notice.oneSound, newsWaits.contains(notice.key),
                why == ClearRules.Why.QUIET ? ClearPlan.BACK_WITHIN_MS : ClearPlan.BACK_WITHIN_ON_LISTS_MS, now)) {
            if (plan.insists(notice.key, now)) {
                insisting.put(notice.app, now + ClearPlan.HOUR_MS);
            }
            return;
        }
        List<Long> logMarks = new ArrayList<>();
        for (int i = 0; i < kept.entries.size() && kept.entries.size() == taken.found.size(); i++) {
            if (taken.found.get(i).there == ClearRules.There.NEW) {
                logMarks.add(kept.entries.get(i).mark);
            }
        }
        Attempt attempt = new Attempt(listener, notice, name, new ArrayList<>(taken.marks), logMarks, false, withoutWords);
        long wait = plan.waitFor(notice.key, now);
        if (wait == 0) {
            clear(attempt);
            return;
        }
        waiting.put(notice.key, attempt);
        thread.schedule(() -> listener.carefully(() -> {
            if (waiting.remove(notice.key, attempt)) {
                clear(attempt);
            }
        }), wait, TimeUnit.MILLISECONDS);
    }

    // ---- Clearing -------------------------------------------------------------------------

    private void clear(Attempt attempt) {
        Notice notice = attempt.notice;
        SummaryBook summary = log.summary();
        if (summary == null || !summary.holdsAll(attempt.marks) || isBehind.test(notice.app)
                || !stillShows(attempt) || !isStillWanted(attempt)) { // Last, for a Stop at this moment.
            return;
        }
        ask(attempt);
    }

    private void ask(Attempt attempt) {
        Notice notice = attempt.notice;
        asked.put(notice.key, attempt);
        try {
            attempt.listener.cancelNotification(attempt.name);
        } catch (RuntimeException refused) {
            asked.remove(notice.key); // It stays.
        }
    }

    /** The owner can have stopped it, or changed a list, while it waited. */
    private boolean isStillWanted(Attempt attempt) {
        boolean[] wanted = new boolean[1];
        log.with(attempt.listener, shadow -> wanted[0] =
                decide(attempt.listener, attempt.notice, shadow.book()) != ClearRules.Why.STAYS
                        && (!attempt.withoutWords
                        || mayGoWithoutWords(attempt.listener, attempt.notice, shadow.book())));
        return wanted[0];
    }

    /**
     * The owner put these messages away, and that is saved. So a notification that still shows, and of which all is
     * done now, can go too. What may never go stays, and so does one with something in it that is not in the Summary.
     *
     * @param marks of the messages
     */
    void takeAwayDone(GuardianListener listener, Collection<Long> marks) {
        StatusBarNotification[] showing;
        try {
            showing = listener.getActiveNotifications();
        } catch (RuntimeException noAnswer) {
            return;
        }
        if (showing == null) {
            return;
        }
        List<Attempt> done = new ArrayList<>();
        log.with(listener, shadow -> {
            Set<Long> places = log.summary().placesOf(marks);
            Set<String> hidden = HiddenWords.now(listener);
            for (StatusBarNotification each : showing) {
                String app = each.getPackageName();
                if (!listener.isForTheOwner(each)
                        || !places.contains(SummaryItem.placeOf(app, NoticeReader.brief(each.getKey())))) {
                    continue;
                }
                Notice notice = NoticeReader.read(each, false);
                if (ClearRules.mayGo(notice, canBeOpened(listener, app), hidden) && !isBehind.test(app)
                        && log.summary().isDone(NoticeRules.keep(notice, shadow.book().rules(),
                        System.currentTimeMillis()))) {
                    done.add(new Attempt(listener, notice, each.getKey(), new ArrayList<>(), new ArrayList<>(), true,
                            false));
                }
            }
        });
        for (Attempt each : done) {
            if (stillShows(each)) {
                waiting.remove(each.notice.key);
                ask(each);
            }
        }
    }

    /** Whether Android still shows exactly what was read. If not, the newer one comes in by itself. */
    private static boolean stillShows(Attempt attempt) {
        try {
            StatusBarNotification[] showing =
                    attempt.listener.getActiveNotifications(new String[] {attempt.name});
            if (showing == null || showing.length != 1 || showing[0] == null) {
                return false;
            }
            Notice now = NoticeReader.read(showing[0], false);
            return now.posted == attempt.notice.posted && !now.notUnderstood
                    && now.said() == attempt.notice.said();
        } catch (RuntimeException noAnswer) {
            return false;
        }
    }

    /**
     * Something went away because an app like ours asked for that.
     *
     * @return whether it was us. Only now is it sure, because Android can refuse without a word
     */
    boolean isCleared(GuardianListener listener, String key) {
        Attempt attempt = asked.remove(key);
        if (attempt == null) {
            return false;
        }
        Notice notice = attempt.notice;
        plan.cleared(key, notice.pack, notice.said(), SystemClock.elapsedRealtime());
        if (attempt.isDone) {
            waiting.remove(key);
            newsWaits.remove(key);
            // Something new can have come in at the last moment and have gone with it, and nobody saw that.
            log.with(listener, shadow -> log.summary().cleared(attempt.marks, SummaryItem.placeOf(notice.app, key)));
            log.saveSoon(listener);
            return true;
        }
        lastTook = Math.max(0, System.currentTimeMillis() - notice.posted);
        QuietNotes.countCleared(listener, notice.app);
        newsWaits.remove(key);
        log.with(listener, shadow -> {
            log.summary().cleared(attempt.marks, SummaryItem.placeOf(notice.app, key));
            shadow.cleared(attempt.logMarks);
        });
        log.saveSoon(listener);
        return true;
    }

    /** It went away for another reason. */
    void gone(String key) {
        waiting.remove(key);
        asked.remove(key);
        newsWaits.remove(key);
        plan.gone(key);
    }
}
