// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongPredicate;

/**
 * What OwnBridge itself puts among the notifications: a silent line with how much waits in the Summary, and a reminder
 * with a sound. Also the alarm for the next reminder. {@link OpenLog} calls {@link #show} after every change, so
 * nobody else has to think of any of the three.
 *
 * <p>There are only our own words and numbers in them, never a name or a word of a message, because anyone can read
 * them on the lock screen.
 *
 * <p>For the log's own thread, but for the static methods. Android refusing something here must never stop the log.
 */
final class OwnNotices {
    static final int COUNT = 1;
    static final int REMINDER = 2;
    static final String COUNT_CHANNEL = "summary";
    static final String REMINDER_CHANNEL = "reminders";
    /** So that a busy chat does not have it drawn again for each message. */
    private static final long AT_MOST_EVERY_MS = 5_000;
    private static final long TRY_AGAIN_AFTER_MS = 15 * 60_000;

    // In a file of its own, and not in LookStore: a layout file must not switch notifications on.
    private static final String SAVED = "notices";
    private static final String COUNT_IS_ON = "count.on";
    private static final String SWIPED = "count.swiped";
    private static final String REFUSED = "refused";

    private final ScheduledExecutorService thread;
    /** The reminders on the screen: the messages of each, by when it was due. */
    private final Map<Long, List<Long>> rung = new TreeMap<>();
    private SummaryCount count = SummaryCount.NOT_KNOWN;
    private long lastNumber;
    /** The words that are on the screen, or null if they are not or if nobody knows. */
    private String shown;
    /** The newest message that those words stand for. They can stay the same while others come in and go. */
    private long shownNewest;
    private boolean mayBeShown = true;
    private long shownAt = -AT_MOST_EVERY_MS;
    private boolean showIsPlanned;
    /** When the alarm goes off, 0 if there is none, or -1 if nobody knows, as after a start. */
    private long alarmAt = -1;

    OwnNotices(ScheduledExecutorService thread) {
        this.thread = thread;
    }

    // ---- After every change ---------------------------------------------------------------

    /**
     * @param newest the number of the last message that came in
     * @param next when the next reminder is due, or 0
     * @param due the reminders that are due now, each with its messages
     * @param waits whether a message is still new
     */
    void show(Context app, SummaryCount now, long newest, long next, Map<Long, List<Long>> due, LongPredicate waits) {
        boolean another = now != count;
        count = now;
        lastNumber = newest;
        if (now.known) { // Otherwise the store may open later, and what was set stays right until then.
            setAlarm(app, next);
        }
        if (!due.isEmpty()) {
            rung.putAll(due);
            ring(app);
        } else if (another && now.known) {
            boolean some = !rung.isEmpty();
            rung.values().removeIf(marks -> marks.stream().noneMatch(waits::test));
            if (rung.isEmpty() && (some || now.waiting == 0)) {
                cancel(app, REMINDER);
            }
        }
        showCount(app);
    }

    /** There is nothing to tell any more, and nothing to remind of. */
    void clear(Context app) {
        count = SummaryCount.NOTHING_KEPT;
        rung.clear();
        setAlarm(app, 0);
        cancel(app, REMINDER);
        removeCount(app);
    }

    // ---- How much waits -------------------------------------------------------------------

    /** Shows what is right now, at once or a little later. The last change always gets there. */
    private void showCount(Context app) {
        if (showIsPlanned) {
            return;
        }
        long wait = shownAt + AT_MOST_EVERY_MS - SystemClock.elapsedRealtime();
        if (wait > 0) {
            showIsPlanned = true;
            thread.schedule(() -> {
                showIsPlanned = false;
                showCount(app);
            }, wait, TimeUnit.MILLISECONDS);
            return;
        }
        switch (CountNotice.what(count, countIsOn(app), saved(app).getLong(SWIPED, 0), lastNumber)) {
            case SHOW:
                String words = wordsFor(app, count);
                if (!words.equals(shown)) {
                    shownAt = SystemClock.elapsedRealtime();
                    mayBeShown = true;
                    shown = post(app, COUNT, countNotice(app, words)) ? words : null;
                }
                shownNewest = count.newest;
                break;
            case REMOVE:
                removeCount(app);
                break;
            case LEAVE:
            default:
                break;
        }
    }

    private void removeCount(Context app) {
        if (mayBeShown) { // Asked after every message, so only once.
            cancel(app, COUNT);
            mayBeShown = false;
        }
        shown = null;
    }

    /** The owner swiped it away. It stood for this message as the newest when it was last drawn. */
    void swiped(Context app, long newest) {
        saved(app).edit().putLong(SWIPED, shown == null ? newest : Math.max(newest, shownNewest)).apply();
        shown = null;
        showCount(app); // Something may have come in meanwhile.
    }

    /** The owner changed the switch, or what Android allows. */
    void settingsChanged(Context app) {
        saved(app).edit().remove(SWIPED).apply();
        shown = null;
        mayBeShown = true;
        shownAt = -AT_MOST_EVERY_MS;
        showCount(app);
    }

    static String wordsFor(Context context, SummaryCount count) {
        String words = count.forYou > 0 ? context.getString(R.string.notice_for_you, count.forYou, count.waiting)
                : context.getString(R.string.summary_count_new, count.waiting);
        return count.mayBeMore ? context.getString(R.string.notice_maybe_more, words) : words;
    }

    private Notification countNotice(Context app, String words) {
        // What Android sends us when it is swiped away. It has only a number in it, the same one as in "newest".
        PendingIntent swiped = PendingIntent.getBroadcast(app, COUNT, NoticeReceiver.swiped(app, count.newest),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return builder(app, COUNT_CHANNEL, words).setDeleteIntent(swiped).setOnlyAlertOnce(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS).build();
    }

    // ---- Reminders ------------------------------------------------------------------------

    private void ring(Context app) {
        String words = app.getResources().getQuantityString(R.plurals.notice_reminders, rung.size(), rung.size());
        post(app, REMINDER, builder(app, REMINDER_CHANNEL, words).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER).build());
    }

    /** The owner is looking at the Summary, so the reminders did their work. */
    void ownerLooks(Context app) {
        rung.clear();
        cancel(app, REMINDER);
    }

    /**
     * One alarm, for the first that is due. Android lets this kind through while the phone sleeps, but it can be an
     * hour late or more. An exact one needs a permission, and this is no alarm clock.
     */
    private void setAlarm(Context app, long next) {
        if (next == alarmAt) {
            return;
        }
        PendingIntent alarm = PendingIntent.getBroadcast(app, REMINDER, NoticeReceiver.due(app),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            AlarmManager alarms = app.getSystemService(AlarmManager.class);
            if (next == 0) {
                alarms.cancel(alarm);
                alarm.cancel();
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm);
            }
            alarmAt = next;
        } catch (RuntimeException refused) {
            alarmAt = -1; // Tried again after the next change, and each time home looks.
        }
    }

    /** The alarm went off, so it is no longer set. */
    void alarmWentOff() {
        alarmAt = 0;
    }

    /** It went off and the store did not open, so nobody knows what was due. */
    void tryAgainLater(Context app) {
        setAlarm(app, System.currentTimeMillis() + TRY_AGAIN_AFTER_MS);
    }

    // ---- What the owner and Android allow -------------------------------------------------

    /** Whether the owner switched the silent line on. Android can still keep it off, see {@link #mayShow}. */
    static boolean countIsOn(Context context) {
        return saved(context).getBoolean(COUNT_IS_ON, false);
    }

    static void setCountIsOn(Context context, boolean on) {
        saved(context).edit().putBoolean(COUNT_IS_ON, on).apply();
    }

    /** Android 12 has no question for this. There it is allowed from the start. */
    static boolean mayAsk(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !saved(context).getBoolean(REFUSED, false);
    }

    /** What the owner answered. After a no Android may not ask again, so then we send them to its settings. */
    static void answered(Context context, boolean yes) {
        saved(context).edit().putBoolean(REFUSED, !yes).apply();
    }

    /** Whether Android shows what is in this channel. The owner can switch each of them off there. */
    static boolean mayShow(Context context, String channel) {
        try {
            NotificationManager notices = context.getSystemService(NotificationManager.class);
            NotificationChannel made = notices.getNotificationChannel(channel);
            return notices.areNotificationsEnabled()
                    && (made == null || made.getImportance() != NotificationManager.IMPORTANCE_NONE);
        } catch (RuntimeException noAnswer) {
            return false;
        }
    }

    // ---- Android --------------------------------------------------------------------------

    private static Notification.Builder builder(Context app, String channel, String words) {
        // The same page again if it is open there already, and not a second one on top of it.
        Intent page = new Intent(app, SummaryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Notification.Builder(app, channel).setSmallIcon(R.drawable.ic_summary).setContentTitle(words)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(PendingIntent.getActivity(app, 0, page, PendingIntent.FLAG_IMMUTABLE));
    }

    /** @return whether Android took it */
    private static boolean post(Context app, int id, Notification notice) {
        try {
            NotificationManager notices = app.getSystemService(NotificationManager.class);
            NotificationChannel silent = new NotificationChannel(COUNT_CHANNEL,
                    app.getString(R.string.notice_count), NotificationManager.IMPORTANCE_LOW);
            silent.setShowBadge(false);
            // Made anew each time. Android keeps what the owner changed about them.
            notices.createNotificationChannels(Arrays.asList(silent, new NotificationChannel(REMINDER_CHANNEL,
                    app.getString(R.string.notice_reminder_channel), NotificationManager.IMPORTANCE_DEFAULT)));
            notices.notify(id, notice);
            return true;
        } catch (RuntimeException refused) {
            return false;
        }
    }

    private static void cancel(Context app, int id) {
        try {
            app.getSystemService(NotificationManager.class).cancel(id);
        } catch (RuntimeException refused) {
            // Then it stays until the owner swipes it away.
        }
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences(SAVED, Context.MODE_PRIVATE);
    }
}
