// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.pm.LauncherApps;
import android.os.Process;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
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
 * Takes notifications away from the screen, of the apps that the owner put on Quiet. This is the only place that does.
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

        Attempt(GuardianListener listener, Notice notice, String name, List<Long> marks, List<Long> logMarks) {
            this.listener = listener;
            this.notice = notice;
            this.name = name;
            this.marks = marks;
            this.logMarks = logMarks;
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

    /** Whether the owner wants it cleared and it is of a kind that may be. Asked before the Summary takes it in. */
    boolean wants(GuardianListener listener, Notice notice) {
        if (!GuardianLog.quietAsKept(listener).has(notice.app)
                || notice.messages.isEmpty() && plan.isLeftAlone(notice.key, SystemClock.elapsedRealtime())) {
            return false;
        }
        Set<String> hidden = HiddenWords.now(listener);
        return ClearRules.mayGo(notice, canBeOpened(listener, notice.app), hidden);
    }

    /** The Summary has it. Saves that, and then clears it, now or as soon as it no longer changes all the time. */
    void saveAndClear(GuardianListener listener, Notice notice, String name, NoticeRules.Kept kept,
            SummaryBook.Taken taken) {
        if (!ClearRules.allIsThere(kept, taken.found) || !log.saveNow(listener)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (ClearRules.bringsNews(kept, taken.found)) {
            newsWaits.add(notice.key); // It can be posted once more before it is cleared, and is still news then.
        }
        if (plan.leaveAlone(notice.key, notice.said(), notice.oneSound, newsWaits.contains(notice.key), now)) {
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
        Attempt attempt = new Attempt(listener, notice, name, new ArrayList<>(taken.marks), logMarks);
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
                || !stillShows(attempt)
                || !GuardianLog.quietAsKept(attempt.listener).has(notice.app)) { // Last, for a Stop at this moment.
            return;
        }
        asked.put(notice.key, attempt);
        try {
            attempt.listener.cancelNotification(attempt.name);
        } catch (RuntimeException refused) {
            asked.remove(notice.key); // It stays.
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
