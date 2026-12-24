// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.os.Process;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Android calls this for every notification on the phone, once the owner has given the access. It only
 * counts them. It reads no words, keeps nothing and hides nothing.
 *
 * <p>It runs inside the home screen's own process, so nothing may escape from it: every call from
 * Android goes through {@link #carefully}. A process of its own would keep home safe too, but two
 * processes cannot safely share the locked store that it will write to later.
 */
public final class GuardianListener extends NotificationListenerService {
    /** Android tells of "connected" and "destroyed" by two routes, so the first can come last. */
    private boolean destroyed;

    @Override
    public void onListenerConnected() {
        carefully(() -> {
            if (!destroyed) {
                Guardian.connected(this);
            }
        });
    }

    @Override
    public void onListenerDisconnected() {
        carefully(() -> Guardian.disconnected(this));
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        carefully(() -> Guardian.disconnected(this));
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification posted) {
        carefully(() -> {
            if (isTheOwners(posted) && !posted.getPackageName().equals(getPackageName())) {
                Guardian.saw();
            }
        });
    }

    /** Asks Android for nothing at all, only to see whether it still knows this listener. */
    boolean answers() {
        try {
            return getActiveNotifications(new String[0]) != null;
        } catch (RuntimeException notKnown) {
            return false;
        }
    }

    /** Stops listening until Android is asked to connect it again. */
    void stop() {
        try {
            requestUnbind();
        } catch (RuntimeException alreadyGone) {
            // Then there is nothing left to stop.
        }
    }

    /** Not from a work profile or another person on this phone. Those are left out of everything. */
    private static boolean isTheOwners(StatusBarNotification posted) {
        return Process.myUserHandle().equals(posted.getUser());
    }

    /**
     * Runs one call from Android. A fault in it is counted, and does not take the home screen down. Not
     * for running out of memory: that is the whole app's trouble, and hiding it would make it worse.
     */
    void carefully(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException | StackOverflowError | LinkageError fault) {
            Guardian.failed(this);
        }
    }
}
