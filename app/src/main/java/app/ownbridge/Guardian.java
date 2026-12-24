// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Guardian as the rest of the app sees it: is it listening, and wake it if it is not. There is one
 * for the whole app, because Android connects one {@link GuardianListener}.
 *
 * <p>For now it only counts. It keeps nothing but whether it ever had access, so the page can tell
 * "switched off" from "not set up".
 */
final class Guardian {
    private static final GuardianState STATE = new GuardianState();
    // Asking Android can hang, and must never hold up the home screen.
    private static final ExecutorService ASKING = Executors.newSingleThreadExecutor();
    private static final String SAVED = "guardian";
    private static final String HAD_ACCESS = "had.access";

    /** The one Android has connected, or null. */
    private static GuardianListener listening;

    private Guardian() {
    }

    static ComponentName listenerName(Context context) {
        return new ComponentName(context, GuardianListener.class);
    }

    static boolean hasAccess(Context context) {
        return context.getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(listenerName(context));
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
        if (!hasAccess(context)) {
            return;
        }
        GuardianListener now = listening();
        if (now == null) {
            if (STATE.wake(now())) {
                askToConnect(context);
            }
        } else if (STATE.ask(now())) {
            Context app = context.getApplicationContext();
            ASKING.execute(() -> {
                if (now.answers()) {
                    STATE.answered();
                } else if (letGo(app, now)) {
                    askToConnect(app);
                }
            });
        }
    }

    /** The owner tapped to wake it, also after it gave up. */
    static void startOver(Context context) {
        STATE.startOver(now());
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

    /** For the tests on the virtual phone. */
    static GuardianListener connectedNow() {
        return listening();
    }

    // ---- What the listener tells -----------------------------------------------------------

    static void connected(GuardianListener listener) {
        synchronized (Guardian.class) {
            listening = listener;
        }
        STATE.connected();
        saved(listener).edit().putBoolean(HAD_ACCESS, true).apply();
    }

    static void disconnected(GuardianListener listener) {
        if (letGo(listener, listener) && STATE.wake(now()) && hasAccess(listener)) {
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
            letGo(listener, listener);
            listener.stop();
        }
    }

    // ---- Inside ----------------------------------------------------------------------------

    private static synchronized GuardianListener listening() {
        return listening;
    }

    /** False if another one took its place, or it was let go before. */
    private static boolean letGo(Context context, GuardianListener listener) {
        synchronized (Guardian.class) {
            if (listening != listener) {
                return false;
            }
            listening = null;
        }
        STATE.disconnected(hasAccess(context), now());
        return true;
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
