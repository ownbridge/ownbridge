// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What Android calls when a reminder is due, or when the owner swiped one of our notifications away. Only we can
 * send these, and there is nothing in them but a number. The work is done on the log's own thread, and the phone is kept
 * awake for it, but not for long: the key store can hang.
 */
public final class NoticeReceiver extends BroadcastReceiver {
    private static final long LONGEST_MS = 8_000;
    private static final String DUE = "due";
    private static final String SWIPED = "swiped";
    private static final String REMINDER_SWIPED = "reminder.swiped";
    private static final String NEWEST = "newest";

    static Intent due(Context context) {
        return new Intent(context, NoticeReceiver.class).setAction(DUE);
    }

    static Intent swiped(Context context, long newest) {
        return new Intent(context, NoticeReceiver.class).setAction(SWIPED).putExtra(NEWEST, newest);
    }

    static Intent reminderSwiped(Context context) {
        return new Intent(context, NoticeReceiver.class).setAction(REMINDER_SWIPED);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult answer = goAsync();
        AtomicBoolean finished = new AtomicBoolean();
        Runnable finish = () -> {
            if (answer != null && !finished.getAndSet(true)) {
                answer.finish();
            }
        };
        new Handler(Looper.getMainLooper()).postDelayed(finish, LONGEST_MS);
        if (DUE.equals(intent.getAction())) {
            GuardianLog.reminderIsDue(context, finish);
        } else if (SWIPED.equals(intent.getAction())) {
            GuardianLog.countWasSwiped(context, intent.getLongExtra(NEWEST, 0), finish);
        } else if (REMINDER_SWIPED.equals(intent.getAction())) {
            GuardianLog.remindersAreRead(context, finish);
        } else {
            finish.run();
        }
    }
}
