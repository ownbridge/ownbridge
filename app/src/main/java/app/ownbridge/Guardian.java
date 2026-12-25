// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Guardian as the rest of the app sees it: is it listening, and wake it if it is not. There is one
 * for the whole app, because Android connects one {@link GuardianListener}.
 *
 * <p>It counts, and keeps whether it ever had access, so the page can tell "switched off" from "not
 * set up". What it logs is in {@link GuardianLog}.
 */
final class Guardian {
    private static final GuardianState STATE = new GuardianState();
    // Asking Android can hang, and must never hold up the home screen.
    private static final ExecutorService ASKING = Executors.newSingleThreadExecutor();
    private static final String SAVED = "guardian";
    private static final String HAD_ACCESS = "had.access";

    /** What Android last said about the access, for when it cannot be asked. */
    private static volatile boolean lastAccess;

    private Guardian() {
    }

    static ComponentName listenerName(Context context) {
        return new ComponentName(context, GuardianListener.class);
    }

    /** Never throws, because the home screen asks this every time it opens. */
    static boolean hasAccess(Context context) {
        try {
            lastAccess = context.getSystemService(NotificationManager.class)
                    .isNotificationListenerAccessGranted(listenerName(context));
        } catch (RuntimeException noAnswer) {
            // Android itself is in trouble. What it said before is the best there is.
        }
        return lastAccess;
    }

    static GuardianState.Status status(Context context) {
        return STATE.status(hasAccess(context), saved(context).getBoolean(HAD_ACCESS, false), now());
    }

    static int seen() {
        return STATE.seen();
    }

    static boolean hasGivenUp() {
        return STATE.hasGivenUp();
    }

    /**
     * Called when the owner comes to the home screen or the Guardian's page. Checks that the listener
     * still answers, and asks Android to connect it if it is not there.
     */
    static void check(Context context) {
        StoreWatch.look(context);
        GuardianLog.tidy(context); // Also without access: what is in the log still gets too old.
        if (!hasAccess(context)) {
            return;
        }
        GuardianListener now = connectedNow();
        if (now == null) {
            if (STATE.wake(now())) {
                askToConnect(context);
            }
        } else if (STATE.ask(now())) {
            Context app = context.getApplicationContext();
            ASKING.execute(() -> now.carefully(() -> {
                if (now.answers()) {
                    STATE.answered();
                } else if (letGo(app, now)) {
                    now.stop(); // Android connects it again only after it was told to stop.
                    askToConnect(app);
                }
            }));
        }
    }

    /** The owner tapped to wake it, also after it gave up. */
    static void startOver(Context context) {
        STATE.startOver(now());
        if (connectedNow() == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                // Asking to connect does nothing unless it was told to stop first. Older versions of
                // Android cannot be told so from here. There, only a restart of the phone helps.
                NotificationListenerService.requestUnbind(listenerName(context));
            } catch (RuntimeException refused) {
                // Then the page goes on saying that it is asleep, and what else to try.
            }
        }
        check(context);
    }

    /** Opens Android's own switch for the access. False if this phone has no such page. */
    static boolean openSwitch(Context context) {
        String name = listenerName(context).flattenToString();
        Intent own = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, name);
        return open(context, own)
                || open(context, new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    static boolean open(Context context, Intent intent) {
        try {
            context.startActivity(intent);
            return true;
        } catch (RuntimeException missing) { // No such page, or one that this phone keeps to itself.
            return false;
        }
    }

    /** The one Android has connected, or null. */
    static GuardianListener connectedNow() {
        return (GuardianListener) STATE.listener();
    }

    // ---- What the listener tells -----------------------------------------------------------

    static void connected(GuardianListener listener) {
        STATE.connected(listener);
        saved(listener).edit().putBoolean(HAD_ACCESS, true).apply();
    }

    static void disconnected(GuardianListener listener) {
        if (letGo(listener, listener) && hasAccess(listener) && STATE.wake(now())) {
            askToConnect(listener);
        }
    }

    static void saw() {
        STATE.saw();
    }

    /**
     * Something went wrong in the listener. It runs inside the home screen, so home must not go down
     * with it. After a few times it stops, and the owner is told that it is asleep.
     */
    static void failed(GuardianListener listener) {
        STATE.fault();
        if (STATE.hasGivenUp()) {
            letGo(listener, listener); // Neither of these can throw, or the fault would still get out.
            listener.stop();
        }
    }

    // ---- Inside ----------------------------------------------------------------------------

    /** False if another one took its place, or it was let go before. */
    static boolean letGo(Context context, GuardianListener listener) {
        boolean access = hasAccess(context); // First, because asking Android takes time.
        return STATE.disconnected(listener, access, now());
    }

    private static void askToConnect(Context context) {
        try {
            NotificationListenerService.requestRebind(listenerName(context));
        } catch (RuntimeException refused) {
            // The access was taken away a moment ago. The next look at the status shows it.
        }
    }

    private static android.content.SharedPreferences saved(Context context) {
        return context.getSharedPreferences(SAVED, Context.MODE_PRIVATE);
    }

    private static long now() {
        return SystemClock.uptimeMillis();
    }
}
