// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Notification;
import android.app.PendingIntent;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * What the listener tells, on its way to the log. Android's calls end here as soon as the notification is
 * copied, and the rest is done on the log's own thread. Only so many can wait. What is over is counted and not
 * looked at, so a flood cannot fill the memory.
 */
final class NoticeQueue {
    private static final int MOST_WAITING = 200;
    /** For one app, so that a flood of one does not keep out the others. */
    private static final int MOST_WAITING_OF_ONE = 50;
    /** A summary can come before what it sums up. */
    private static final long SUMMARY_WAITS_MS = 3_000;
    /** Some apps take a notification back and post it again, only to change it. */
    private static final long BACK_WITHIN_MS = 3_000;

    /** What came in too fast to be read is looked for on the screen, once the rest is done. */
    private static final long CATCH_UP_AFTER_MS = 1_000;
    /** Each time twice as long. After that the next notification of the app that can be kept begins it anew. */
    private static final long CATCH_UP_AGAIN_AFTER_MS = 10_000;
    private static final int MOST_CATCH_UPS = 5;

    /** A notification as it is handed on: what was read of it, and what only Android understands. */
    private static final class Arrived {
        final Notice notice;
        /** Android's own name for it, which can be longer than ours. */
        final String name;
        /** Where a tap on it goes, or null. */
        final PendingIntent link;
        final long when = SystemClock.elapsedRealtime();

        Arrived(StatusBarNotification posted, Notice notice) {
            this.notice = notice;
            Notification inside = posted.getNotification();
            name = posted.getKey();
            link = inside == null ? null : inside.contentIntent;
        }
    }

    private final ScheduledExecutorService thread;
    private final OpenLog log;

    // For any thread.
    /** How many notifications of each app are waiting to be looked at. */
    private final Map<String, Integer> waiting = new HashMap<>();
    private final AtomicInteger turnedAway = new AtomicInteger();
    /** The apps of which something was turned away, and how often. Nothing of them is cleared until that is read. */
    private final Map<String, Integer> behind = new HashMap<>();

    // Only for the log's own thread.
    private final ClearPlan plan = new ClearPlan();
    private final NoticeSorter sorter = new NoticeSorter(plan);
    private final Clearer clearer;
    private boolean catchUpIsPlanned;
    private int catchUps;
    /** The keys of summaries that wait, with how often, and those that went away meanwhile, with by whom. */
    private final Map<String, Integer> summaries = new HashMap<>();
    private final Map<String, WentAway.By> gone = new HashMap<>();
    private final WentAway wentAway = new WentAway();
    /** The keys of those that their app took back a moment ago. If it posts one again, that was no sign of reading. */
    private final Map<String, Object> takenBack = new HashMap<>();

    NoticeQueue(ScheduledExecutorService thread, OpenLog log) {
        this.thread = thread;
        this.log = log;
        this.clearer = new Clearer(thread, log, plan, this::isBehind);
    }

    /** What the pages ask about it. */
    Clearer clearer() {
        return clearer;
    }

    /** How many were not looked at since the log last counted them. */
    int turnedAway() {
        return turnedAway.get();
    }

    // ---- What the listener tells ----------------------------------------------------------

    /** Only for notifications of the owner's own profile. */
    void posted(GuardianListener listener, StatusBarNotification posted) {
        String app = posted.getPackageName();
        if (!mayWait(app)) {
            turnedAway.incrementAndGet();
            fallsBehind(listener, app);
            return;
        }
        Arrived arrived = new Arrived(posted, NoticeReader.read(posted, false, listener.getCurrentRanking()));
        thread.execute(() -> {
            noLongerWaits(app);
            listener.carefully(() -> handle(listener, arrived));
        });
    }

    /** @param reason Android's own number for why */
    void removed(GuardianListener listener, StatusBarNotification removed, int reason) {
        String app = removed.getPackageName();
        String key = NoticeReader.brief(removed.getKey());
        String pack = NoticeReader.brief(removed.getGroupKey());
        boolean summary = NoticeReader.isSummary(removed);
        thread.execute(() -> listener.carefully(() -> {
            sorter.gone(key);
            WentAway.By by = wentAway.of(reason, pack, summary);
            if (reason == NotificationListenerService.REASON_LISTENER_CANCEL && clearer.isCleared(listener, key)) {
                return; // Nobody saw it, so it stays new.
            }
            clearer.gone(key);
            if (summaries.containsKey(key)) {
                gone.put(key, by);
            } else if (by == WentAway.By.OWNER) {
                markSeen(listener, app, key);
            } else if (by == WentAway.By.APP) {
                markSeenUnlessItComesBack(listener, app, key);
            }
        }));
    }

    /** The Guardian woke. What is showing already was not seen by it, so it is logged as late. */
    void woke(GuardianListener listener) {
        thread.execute(() -> listener.carefully(() -> {
            if (LogNotes.wasStarted(listener)) {
                log.withCare(listener, shadow -> { }); // Sets the reminders again, also if nothing is showing.
            }
            readWhatShows(listener, app -> true);
        }));
    }

    /**
     * Reads what is on the screen, all of it as late. So nothing of it is cleared.
     *
     * @return false if Android did not answer or it could not be saved
     */
    private boolean readWhatShows(GuardianListener listener, Predicate<String> which) {
        Map<String, Integer> before = copyOfBehind();
        StatusBarNotification[] showing;
        try {
            showing = listener.getActiveNotifications();
        } catch (RuntimeException noAnswer) { // Too much for one answer, or it was let go again.
            return false;
        }
        if (showing == null) {
            return false;
        }
        Set<String> keys = new HashSet<>();
        for (StatusBarNotification each : showing) {
            keys.add(NoticeReader.brief(each.getKey()));
        }
        sorter.keepOnly(keys);
        NotificationListenerService.RankingMap ranking = listener.getCurrentRanking();
        Arrays.sort(showing, Comparator.comparingLong(StatusBarNotification::getPostTime));
        for (StatusBarNotification each : showing) {
            if (listener.isForTheOwner(each) && which.test(each.getPackageName())) {
                handle(listener, new Arrived(each, NoticeReader.read(each, true, ranking)));
            }
        }
        if (before.isEmpty()) {
            return true;
        }
        if (!log.saveNow(listener)) {
            return false;
        }
        synchronized (waiting) { // Unless more was turned away meanwhile.
            before.forEach((app, many) -> behind.computeIfPresent(app, (name, now) ->
                    now.equals(many) && which.test(app) ? null : now));
        }
        return true;
    }

    // ---- Behind ---------------------------------------------------------------------------

    /** Whether something of any app came in that nobody has read yet. For any thread. */
    boolean isBehind() {
        synchronized (waiting) {
            return !behind.isEmpty();
        }
    }

    private boolean isBehind(String app) {
        synchronized (waiting) {
            return behind.containsKey(app);
        }
    }

    private Map<String, Integer> copyOfBehind() {
        synchronized (waiting) {
            return new HashMap<>(behind);
        }
    }

    private void fallsBehind(GuardianListener listener, String app) {
        synchronized (waiting) {
            behind.merge(app, 1, Integer::sum);
        }
        planToCatchUp(listener, CATCH_UP_AFTER_MS);
    }

    private void planToCatchUp(GuardianListener listener, long after) {
        synchronized (waiting) {
            if (catchUpIsPlanned) {
                return;
            }
            catchUpIsPlanned = true;
        }
        thread.schedule(() -> {
            synchronized (waiting) {
                catchUpIsPlanned = false;
            }
            listener.carefully(() -> {
                Set<String> apps = copyOfBehind().keySet();
                // If this listener is no longer the one, the next one reads all when it wakes.
                if (!apps.isEmpty() && Guardian.connectedNow() == listener) {
                    readWhatShows(listener, apps::contains);
                    if (copyOfBehind().isEmpty()) {
                        catchUps = 0;
                    } else if (catchUps < MOST_CATCH_UPS) {
                        planToCatchUp(listener, CATCH_UP_AGAIN_AFTER_MS << catchUps++);
                    }
                }
            });
        }, after, TimeUnit.MILLISECONDS);
    }

    // ---- Waiting --------------------------------------------------------------------------

    private boolean mayWait(String app) {
        synchronized (waiting) {
            int all = 0;
            for (int each : waiting.values()) {
                all += each;
            }
            int own = waiting.getOrDefault(app, 0);
            if (all >= MOST_WAITING || own >= MOST_WAITING_OF_ONE) {
                return false;
            }
            waiting.put(app, own + 1);
            return true;
        }
    }

    private void noLongerWaits(String app) {
        synchronized (waiting) {
            waiting.computeIfPresent(app, (name, many) -> many > 1 ? many - 1 : null);
        }
    }

    // ---- On the log's own thread ----------------------------------------------------------

    private void handle(GuardianListener listener, Arrived arrived) {
        Notice notice = arrived.notice;
        takenBack.remove(notice.key);
        clearer.posted(notice, arrived.when);
        if (!notice.summary) {
            putInLog(listener, arrived);
            return;
        }
        if (!mayWait(notice.app)) {
            turnedAway.incrementAndGet();
            return; // It always stays on the screen, and what it sums up is read by itself.
        }
        summaries.merge(notice.key, 1, Integer::sum);
        gone.remove(notice.key);
        thread.schedule(() -> {
            noLongerWaits(notice.app);
            boolean last = summaries.merge(notice.key, -1, Integer::sum) == 0;
            if (last) {
                summaries.remove(notice.key);
            }
            WentAway.By goneBy = last ? gone.remove(notice.key) : null;
            listener.carefully(() -> {
                putInLog(listener, arrived);
                if (goneBy != null) {
                    sorter.gone(notice.key);
                    if (goneBy != WentAway.By.SOMETHING_ELSE) {
                        markSeen(listener, notice.app, notice.key);
                    }
                }
            });
        }, SUMMARY_WAITS_MS, TimeUnit.MILLISECONDS);
    }

    private void putInLog(GuardianListener listener, Arrived arrived) {
        Notice notice = arrived.notice;
        long now = System.currentTimeMillis();
        ClearRules.Why[] why = {ClearRules.Why.STAYS};
        boolean[] withoutWords = new boolean[1];
        NoticeRules.Kept[] read = new NoticeRules.Kept[1];
        SummaryBook.Taken[] taken = new SummaryBook.Taken[1];
        boolean[] opened = new boolean[1];
        log.with(listener, shadow -> {
            opened[0] = true;
            int missed = turnedAway.getAndSet(0);
            why[0] = isBehind(notice.app) ? ClearRules.Why.STAYS : clearer.wants(listener, notice, shadow.book());
            boolean toClear = why[0] != ClearRules.Why.STAYS;
            notice.toClear = toClear;
            NoticeRules.Kept kept = sorter.sort(notice, shadow.book().rules(), now);
            // The Summary first. That is only in memory until it is saved, so a full phone cannot stop it here.
            SummaryBook summary = log.summary();
            long summaryErasedAt = LogNotes.summaryErasedAt(listener, now);
            summary.countOver(missed, now);
            withoutWords[0] = toClear && kept.withoutWords
                    && clearer.mayGoWithoutWords(listener, notice, shadow.book());
            if (kept.withoutWords && !withoutWords[0]) { // It stays on the screen, and a line without words is of no use to anybody.
                log.links().put(0, arrived.link, notice.summary);
            } else {
                read[0] = kept;
                taken[0] = summary.take(kept, toClear && (!kept.incomplete || withoutWords[0]),
                        item -> shadow.mayKeep(item, summaryErasedAt, now));
                if (!kept.items.isEmpty() || !notice.summary) { // Else the others in its pack said it all.
                    log.links().put(taken[0].last, arrived.link, notice.summary);
                }
            }
            shadow.countOver(missed);
            shadow.addAll(kept.entries, LogNotes.erasedAt(listener, now), now);
        });
        if (!opened[0]) {
            turnedAway.incrementAndGet(); // It is lost, and counted once the store opens again.
        } else if (!notice.late && isBehind(notice.app)) {
            catchUps = 0;
            planToCatchUp(listener, CATCH_UP_AFTER_MS);
        } else if (why[0] != ClearRules.Why.STAYS && taken[0] != null) {
            clearer.saveAndClear(listener, notice, arrived.name, read[0], taken[0], why[0], withoutWords[0]);
        }
        log.saveSoon(listener);
        log.tidy(listener);
    }

    private void markSeenUnlessItComesBack(GuardianListener listener, String app, String key) {
        Object thisTime = new Object();
        takenBack.put(key, thisTime);
        thread.schedule(() -> listener.carefully(() -> {
            if (takenBack.remove(key, thisTime)) {
                markSeen(listener, app, key);
            }
        }), BACK_WITHIN_MS, TimeUnit.MILLISECONDS);
    }

    /** If the store does not open now it stays new. One too many is better than one missed. */
    private void markSeen(GuardianListener listener, String app, String key) {
        if (LogNotes.wasStarted(listener)) { // Otherwise nothing was kept, and no store need be made for it.
            log.with(listener, shadow -> log.summary().seen(SummaryItem.placeOf(app, key)));
            log.saveSoon(listener);
        }
    }
}
