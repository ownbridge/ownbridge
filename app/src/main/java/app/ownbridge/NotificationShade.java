// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.annotation.SuppressLint;
import android.content.Context;

/**
 * Pulls the notification shade down. Android has no public call for this, so it goes through
 * reflection on the status bar service. That can stop working on any Android update, which is why
 * the caller must cope with a false answer.
 */
final class NotificationShade {
    private NotificationShade() {
    }

    /**
     * True if Android took the request. Lint does not know the name "statusbar", because Android
     * keeps it out of the public list. That is the very reason for this class.
     */
    @SuppressLint({"WrongConstant", "PrivateApi", "DiscouragedPrivateApi"})
    static boolean pullDown(Context context) {
        try {
            Object statusBar = context.getSystemService("statusbar");
            if (statusBar == null) {
                return false;
            }
            statusBar.getClass().getMethod("expandNotificationsPanel").invoke(statusBar);
            return true;
        } catch (ReflectiveOperationException | RuntimeException refused) {
            return false;
        }
    }
}
