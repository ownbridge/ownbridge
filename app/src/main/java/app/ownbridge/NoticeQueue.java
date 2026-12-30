// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Notification;
import android.app.PendingIntent;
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

    private final ScheduledExecutorService thread;
    private final OpenLog log;

    // For any thread.
    /** How many notifications of each app are waiting to be looked at. */
    private final Map<String, Integer> waiting = new HashMap<>();
    private final AtomicInteger turnedAway = new AtomicInteger();

    // Only for the log's own thread.
    private final NoticeSorter sorter = new NoticeSorter();
    /** The keys of summaries that wait, with how often, and those that went away meanwhile, with by whom. */
    private final Map<String, Integer> summaries = new HashMap<>();
    private final Map<String, WentAway.By> gone = new HashMap<>();
    private final WentAway wentAway = new WentAway();
    /** The keys of those that their app took back a moment ago. If it posts one again, that was no sign of reading. */
    private final Map<String, Object> takenBack = new HashMap<>();

    NoticeQueue(ScheduledExecutorService thread, OpenLog log) {
        this.thread = thread;
        this.log = log;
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
            return;
        }
        Notice notice = NoticeReader.read(posted, false, listener.getCurrentRanking());
        PendingIntent link = linkOf(posted);
        thread.execute(() -> {
            noLongerWaits(app);
            listener.carefully(() -> handle(listener, notice, link));
        });
    }

    /** Where a tap on it goes, or null. It is an Android thing, so it stays beside the plain {@link Notice}. */
    private static PendingIntent linkOf(StatusBarNotification posted) {
        Notification inside = posted.getNotification();
        return inside == null ? null : inside.contentIntent;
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
            NotificationListenerService.RankingMap ranking = listener.getCurrentRanking();
            Arrays.sort(showing, Comparator.comparingLong(StatusBarNotification::getPostTime));
            for (StatusBarNotification each : showing) {
                if (listener.isForTheOwner(each)) {
                    handle(listener, NoticeReader.read(each, true, ranking), linkOf(each));
                }
            }
        }));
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

    private void handle(GuardianListener listener, Notice notice, PendingIntent link) {
        takenBack.remove(notice.key);
        if (!notice.summary) {
            putInLog(listener, notice, link);
            return;
        }
        if (!mayWait(notice.app)) {
            turnedAway.incrementAndGet();
            return;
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
                putInLog(listener, notice, link);
                if (goneBy != null) {
                    sorter.gone(notice.key);
                    if (goneBy != WentAway.By.SOMETHING_ELSE) {
                        markSeen(listener, notice.app, notice.key);
                    }
                }
            });
        }, SUMMARY_WAITS_MS, TimeUnit.MILLISECONDS);
    }

    private void putInLog(GuardianListener listener, Notice notice, PendingIntent link) {
        long now = System.currentTimeMillis();
        boolean[] opened = new boolean[1];
        log.with(listener, shadow -> {
            opened[0] = true;
            int missed = turnedAway.getAndSet(0);
            NoticeRules.Kept kept = sorter.sort(notice, shadow.book().rules(), now);
            // The Summary first. That is only in memory until it is saved, so a full phone cannot stop it here.
            SummaryBook summary = log.summary();
            long summaryErasedAt = LogNotes.summaryErasedAt(listener, now);
            summary.countOver(missed, now);
            long newest = summary.take(kept, item -> shadow.mayKeep(item, summaryErasedAt, now));
            if (!kept.items.isEmpty() || !notice.summary) { // Else the others in its pack said it all.
                log.links().put(newest, link, notice.summary);
            }
            shadow.countOver(missed);
            shadow.addAll(kept.entries, LogNotes.erasedAt(listener, now), now);
        });
        if (!opened[0]) {
            turnedAway.incrementAndGet(); // It is lost, and counted once the store opens again.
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
