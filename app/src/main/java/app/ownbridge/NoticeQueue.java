// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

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
 * What the listener tells, on its way to the log. Android's calls end here as soon as the
 * notification is copied, and the rest is done on the log's own thread. Only so many can wait. What is over is counted and not looked at, so a flood cannot fill
 * the memory.
 */
final class NoticeQueue {
    private static final int MOST_WAITING = 200;
    /** For one app, so that a flood of one does not keep out the others. */
    private static final int MOST_WAITING_OF_ONE = 50;
    /** A summary can come before what it sums up. */
    private static final long SUMMARY_WAITS_MS = 3_000;

    private final ScheduledExecutorService thread;
    private final OpenLog log;

    // For any thread.
    /** How many notifications of each app are waiting to be looked at. */
    private final Map<String, Integer> waiting = new HashMap<>();
    private final AtomicInteger turnedAway = new AtomicInteger();

    // Only for the log's own thread.
    private final NoticeSorter sorter = new NoticeSorter();
    /** The keys of summaries that wait, with how often, and those that went away meanwhile. */
    private final Map<String, Integer> summaries = new HashMap<>();
    private final Set<String> gone = new HashSet<>();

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
        Notice notice = NoticeReader.read(posted, false);
        thread.execute(() -> {
            noLongerWaits(app);
            listener.carefully(() -> handle(listener, notice));
        });
    }

    void removed(GuardianListener listener, String key) {
        String brief = NoticeReader.brief(key);
        thread.execute(() -> listener.carefully(() -> {
            sorter.gone(brief);
            if (summaries.containsKey(brief)) {
                gone.add(brief);
            }
        }));
    }

    /** The Guardian woke. What is showing already was not seen by it, so it is logged as late. */
    void woke(GuardianListener listener) {
        thread.execute(() -> listener.carefully(() -> {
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

    private void handle(GuardianListener listener, Notice notice) {
        if (!notice.summary) {
            putInLog(listener, notice);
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
            boolean wentAway = last && gone.remove(notice.key);
            listener.carefully(() -> {
                putInLog(listener, notice);
                if (wentAway) {
                    sorter.gone(notice.key);
                }
            });
        }, SUMMARY_WAITS_MS, TimeUnit.MILLISECONDS);
    }

    private void putInLog(GuardianListener listener, Notice notice) {
        long now = System.currentTimeMillis();
        boolean[] opened = new boolean[1];
        log.with(listener, shadow -> {
            opened[0] = true;
            shadow.countOver(turnedAway.getAndSet(0));
            long erasedAt = LogNotes.erasedAt(listener, now);
            shadow.addAll(sorter.sort(notice, shadow.book().rules(), now), erasedAt, now);
        });
        if (!opened[0]) {
            turnedAway.incrementAndGet(); // It is lost, and counted once the store opens again.
        }
        log.saveSoon(listener);
        log.tidy(listener);
    }
}
