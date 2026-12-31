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
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.stream.Collectors;

/**
 * What OwnBridge itself puts among the notifications: a silent line with how much waits in the Summary, and a reminder
 * with a sound. Also the alarm for the next reminder. {@link OpenLog} calls {@link #show} after every change, so
 * nobody else has to think of any of the three.
 *
 * <p>There is never a word of a message in them or the name of who sent it, because anyone can read them on the lock
 * screen. A reminder does say which apps it is about. If the owner lets Android hide sensitive content on the lock
 * screen, those are not there.
 *
 * <p>{@link NoticePlan} decides, and this does it. For the log's own thread, but for the static methods. Android
 * refusing something here must never stop the log.
 */
final class OwnNotices {
    static final int COUNT = 1;
    static final int REMINDER = 2;
    /** Of the apps in a reminder. */
    private static final int MOST_NAMES = 3;
    static final String COUNT_CHANNEL = "summary";
    static final String REMINDER_CHANNEL = "reminders";
    /** So that a busy chat does not have it drawn again for each message. */
    private static final long AT_MOST_EVERY_MS = 5_000;

    // In a file of its own, and not in LookStore: a layout file must not switch notifications on.
    private static final String SAVED = "notices";
    private static final String COUNT_IS_ON = "count.on";
    private static final String SWIPED = "count.swiped";
    private static final String REFUSED = "refused";

    private final ScheduledExecutorService thread;
    /** What to say about Quiet, or empty. */
    private final Function<Context, String> quiet;
    /** Null until it is needed, because it begins with what was saved. */
    private NoticePlan plan;
    private SummaryCount count = SummaryCount.NOT_KNOWN;
    private long lastNumber;
    private boolean mayBeShown = true;
    private long shownAt = -AT_MOST_EVERY_MS;
    private boolean showIsPlanned;
    /** When the alarm goes off, 0 if there is none, or -1 if nobody knows, as after a start. */
    private long alarmAt = -1;

    OwnNotices(ScheduledExecutorService thread, Function<Context, String> quiet) {
        this.thread = thread;
        this.quiet = quiet;
    }

    // ---- After every change ---------------------------------------------------------------

    /**
     * @param newest the number of the last message that came in
     * @param next when the next reminder is due, or 0
     * @param due the reminders that are due now, each with its messages
     * @param waits whether a message is still new
     * @param appOf the app of a message, or empty
     */
    void show(Context app, SummaryCount now, long newest, long next, Map<Long, List<Long>> due, LongPredicate waits,
            LongFunction<String> appOf) {
        boolean another = now != count;
        count = now;
        lastNumber = newest;
        plan(app).storeOpens();
        setAlarm(app, next);
        if (another || !due.isEmpty()) {
            boolean fewer = plan.dropHandled(waits);
            plan.ring(due);
            if (plan.reminders() == 0) {
                if (fewer || now.waiting == 0) { // After a restart nobody knows which it was about.
                    cancel(app, REMINDER);
                }
            } else if (fewer || !due.isEmpty()) {
                remind(app, !due.isEmpty(), plan.apps(waits, appOf));
            }
        }
        showCount(app);
    }

    /** There is nothing to tell any more, and nothing to remind of. */
    void clear(Context app) {
        count = SummaryCount.NOTHING_KEPT;
        plan(app).noReminders();
        setAlarm(app, 0);
        cancel(app, REMINDER);
        removeCount(app);
    }

    private NoticePlan plan(Context app) {
        if (plan == null) {
            plan = new NoticePlan(saved(app).getLong(SWIPED, 0));
        }
        return plan;
    }

    /** So that it stays away after a restart too. */
    private void saveSwipe(Context app) {
        if (saved(app).getLong(SWIPED, 0) != plan(app).swiped()) {
            saved(app).edit().putLong(SWIPED, plan.swiped()).apply();
        }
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
        String words = wordsFor(app, count);
        String under = quiet.apply(app);
        String all = words + "\n" + under;
        NoticePlan.Do what = plan(app).count(count, countIsOn(app), all, lastNumber);
        saveSwipe(app);
        switch (what) {
            case SHOW:
                shownAt = SystemClock.elapsedRealtime();
                mayBeShown = true;
                if (post(app, COUNT, countNotice(app, words, under))) {
                    plan.isShown(all, count.newest);
                } else {
                    plan.isNotShown(); // Tried again after the next change.
                }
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
        plan(app).isNotShown();
    }

    /** The owner swiped it away. This was the newest message when it was drawn. */
    void swiped(Context app, long newest) {
        if (plan(app).isSwiped(newest)) {
            cancel(app, COUNT); // Another one for the same message may have been drawn before we heard of it.
        }
        saveSwipe(app);
        showCount(app); // Something may have come in meanwhile.
    }

    /** The owner changed the switch, or what Android allows. */
    void settingsChanged(Context app) {
        plan(app).forgetSwipe();
        saveSwipe(app);
        mayBeShown = true;
        shownAt = -AT_MOST_EVERY_MS;
        showCount(app);
    }

    static String wordsFor(Context context, SummaryCount count) {
        String words = count.forYou > 0 ? context.getString(R.string.notice_for_you, count.forYou, count.waiting)
                : context.getString(R.string.summary_count_new, count.waiting);
        return count.mayBeMore ? context.getString(R.string.notice_maybe_more, words) : words;
    }

    /** Quiet started or was stopped, so what it says about that must be right at once. */
    void quietChanged(Context app) {
        shownAt = -AT_MOST_EVERY_MS;
        showCount(app);
    }

    private Notification countNotice(Context app, String words, String under) {
        // What Android sends us when it is swiped away. It has only a number in it, the same one as in "newest".
        PendingIntent swiped = PendingIntent.getBroadcast(app, COUNT, NoticeReceiver.swiped(app, count.newest),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return builder(app, COUNT_CHANNEL, words).setDeleteIntent(swiped).setOnlyAlertOnce(true).setShowWhen(false)
                .setContentText(under.isEmpty() ? null : under)
                .setCategory(Notification.CATEGORY_STATUS).build();
    }

    // ---- Reminders ------------------------------------------------------------------------

    /**
     * @param aloud false if there are only fewer than before
     * @param from the apps that they are about
     */
    private void remind(Context app, boolean aloud, List<String> from) {
        int many = plan(app).reminders();
        PendingIntent swiped = PendingIntent.getBroadcast(app, REMINDER, NoticeReceiver.reminderSwiped(app),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String words = app.getResources().getQuantityString(R.plurals.notice_reminders, many, many);
        String apps = namesOf(app, from);
        post(app, REMINDER, builder(app, REMINDER_CHANNEL, words).setAutoCancel(true)
                .setContentText(apps.isEmpty() ? null : apps).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(builder(app, REMINDER_CHANNEL, words).build())
                .setDeleteIntent(swiped).setOnlyAlertOnce(!aloud)
                .setCategory(Notification.CATEGORY_REMINDER).build());
    }

    /** A few of them by name, and how many more there are. An app chooses its own name, so it is cleaned and cut. */
    private static String namesOf(Context app, List<String> from) {
        List<String> names = from.stream().limit(MOST_NAMES)
                .map(each -> GuardianLogActivity.nameOf(app.getPackageManager(), each)).collect(Collectors.toList());
        String all = String.join(", ", names);
        int more = from.size() - names.size();
        return more == 0 ? all : app.getResources().getQuantityString(R.plurals.notice_and_more, more, all, more);
    }

    /** The owner is looking at the Summary or swiped the reminders away, so they did their work. */
    void remindersAreRead(Context app) {
        plan(app).noReminders();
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
        try {
            PendingIntent alarm = PendingIntent.getBroadcast(app, REMINDER, NoticeReceiver.due(app),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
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

    /** The alarm went off, so whatever is next must be set anew. */
    void alarmWentOff() {
        alarmAt = -1;
    }

    /** It went off and the store did not open, so nobody knows what was due. A few times, and not all night. */
    void tryAgainLater(Context app) {
        long after = plan(app).tryAgainAfter();
        if (after > 0) {
            setAlarm(app, System.currentTimeMillis() + after);
        }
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
                .setGroup(channel) // Or Android can put the silent one and the reminder in one bundle.
                .setContentIntent(PendingIntent.getActivity(app, 0, page, PendingIntent.FLAG_IMMUTABLE));
    }

    /** @return whether it shows. If it is not allowed, Android says nothing and drops it */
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
            return mayShow(app, notice.getChannelId());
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
