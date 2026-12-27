// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;

import app.ownbridge.link.Answer;

/**
 * Shows whether the way to the AI works while the phone sleeps. That is when most messages come in, and when
 * Android may hold back the internet. Once the owner has switched it on, the first notification after 30
 * minutes with the screen off sends the made-up slip of {@link CommsLink#test}, once. Nothing is read from
 * that notification: only that one came in.
 *
 * <p>A timer would not do, as it stands still while the phone sleeps.
 */
final class SleepTest {
    private static final String SAVED = "sleep_test";
    private static final String ON = "on";
    private static final String SENT_AT = "sent.at";
    private static final String DARK_MINUTES = "dark.minutes";
    private static final String DEEP = "deep";
    private static final String OUTCOME = "outcome";
    private static final String TOOK_MS = "took.ms";

    /** How the last one went. */
    static final class Result {
        final long sentAt;
        final int darkMinutes;
        /** Whether Android said that the phone was in deep sleep. */
        final boolean deep;
        /** Null while there is no answer yet, or if the phone was restarted before it came. */
        final Answer.Outcome outcome;
        final long tookMs;

        private Result(SharedPreferences saved) {
            sentAt = saved.getLong(SENT_AT, 0);
            darkMinutes = saved.getInt(DARK_MINUTES, 0);
            deep = saved.getBoolean(DEEP, false);
            int place = saved.getInt(OUTCOME, -1);
            outcome = place < 0 || place >= Answer.Outcome.values().length ? null
                    : Answer.Outcome.values()[place];
            tookMs = saved.getLong(TOOK_MS, 0);
        }
    }

    /** Known without reading a file, because the listener asks with every notification. */
    private static volatile boolean on;
    private static volatile long darkSince = SleepRule.NOT_DARK;
    private static BroadcastReceiver screen;

    private SleepTest() {
    }

    static boolean isOn(Context context) {
        return saved(context).getBoolean(ON, false);
    }

    /** The last result, or null if there is none. */
    static Result last(Context context) {
        SharedPreferences saved = saved(context);
        return saved.contains(SENT_AT) ? new Result(saved) : null;
    }

    static void set(Context context, boolean wanted) {
        SharedPreferences.Editor edit = saved(context).edit();
        if (wanted) {
            edit.clear(); // The result before would look like the new one.
        }
        edit.putBoolean(ON, wanted).apply();
        follow(context);
    }

    /** So that the test goes on after OwnBridge was restarted. A fault here is not the Guardian's. */
    static void listenerWoke(Context context) {
        try {
            follow(context);
        } catch (RuntimeException fault) {
            on = false;
        }
    }

    /** Starts or stops looking at the screen, as the owner has set it. */
    static synchronized void follow(Context context) {
        Context app = context.getApplicationContext();
        on = isOn(app);
        if (on && screen == null) {
            screen = new BroadcastReceiver() {
                @Override
                public void onReceive(Context from, Intent what) {
                    darkSince = Intent.ACTION_SCREEN_OFF.equals(what.getAction())
                            ? SystemClock.elapsedRealtime() : SleepRule.NOT_DARK;
                }
            };
            IntentFilter both = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            both.addAction(Intent.ACTION_SCREEN_ON);
            app.registerReceiver(screen, both); // Only Android itself can send these two.
            darkSince = isScreenOn(app) ? SleepRule.NOT_DARK : SystemClock.elapsedRealtime();
        } else if (!on && screen != null) {
            app.unregisterReceiver(screen);
            screen = null;
            darkSince = SleepRule.NOT_DARK;
        }
    }

    /** The listener saw a notification. A fault here is not the Guardian's, so it is not counted as one. */
    static void somethingCameIn(Context context) {
        if (!on) {
            return;
        }
        try {
            long now = SystemClock.elapsedRealtime();
            if (SleepRule.isTime(isScreenOn(context), darkSince, now)) {
                send(context, now - darkSince);
            }
        } catch (RuntimeException fault) {
            on = false; // Until OwnBridge starts again. The page still says that it waits.
        }
    }

    /** Sends the made-up slip and keeps how it went. */
    static synchronized void send(Context context, long darkMs) {
        if (!on) {
            return; // Another one was just before it.
        }
        on = false;
        Context app = context.getApplicationContext();
        saved(app).edit().clear()
                .putLong(SENT_AT, System.currentTimeMillis())
                .putInt(DARK_MINUTES, (int) (darkMs / 60_000))
                .putBoolean(DEEP, app.getSystemService(PowerManager.class).isDeviceIdleMode())
                .apply();
        follow(app);
        long start = SystemClock.elapsedRealtime();
        CommsLink.test(app, answer -> saved(app).edit()
                .putInt(OUTCOME, answer.outcome.ordinal())
                .putLong(TOOK_MS, SystemClock.elapsedRealtime() - start)
                .apply());
    }

    private static boolean isScreenOn(Context context) {
        return context.getSystemService(PowerManager.class).isInteractive();
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences(SAVED, Context.MODE_PRIVATE);
    }
}
