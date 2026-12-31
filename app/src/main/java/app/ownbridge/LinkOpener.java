// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.IntentSender;
import android.os.Build;
import android.os.Bundle;

/** Follows a link that another app made and gave to Android, such as that of a notification. We put nothing in it. */
final class LinkOpener {
    private LinkOpener() {
    }

    /** @return false if its app took it back. If Android refuses to open it, nobody tells us */
    static boolean open(Activity from, PendingIntent link) {
        Bundle options = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Without this, Android 14 and later open nothing, and do not say so.
            options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
        }
        try {
            from.startIntentSender(link.getIntentSender(), null, 0, 0, 0, options);
            return true;
        } catch (IntentSender.SendIntentException | RuntimeException takenBack) {
            return false;
        }
    }
}
