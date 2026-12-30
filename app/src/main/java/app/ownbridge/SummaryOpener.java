// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.LauncherApps;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;

import java.util.Map;

/**
 * Opens what a line of the Summary is about, in its own app. The app's own link goes to the exact place, but is gone
 * after a restart. Then the chat's shortcut does it, which Android only gives to the home app. If neither works, the
 * app itself opens. OwnBridge puts nothing in any of these: no words go along.
 */
final class SummaryOpener {
    enum Opened {
        /** As far as anybody can tell. Android does not say so if it refuses in silence. */
        THE_PLACE,
        ONLY_THE_APP,
        NOTHING
    }

    private final Activity page;

    SummaryOpener(Activity page) {
        this.page = page;
    }

    /** Whether there is a way to the exact place, and not only to the app. */
    boolean knowsThePlace(SummaryLines.Line line, Map<Long, PendingIntent> links) {
        return links.containsKey(line.front().mark) || !line.chatName().isEmpty() && mayUseShortcuts();
    }

    Opened open(SummaryLines.Line line, Map<Long, PendingIntent> links) {
        PendingIntent link = links.get(line.front().mark);
        if (link != null && openLink(link) || openChat(line)) {
            return Opened.THE_PLACE;
        }
        return openApp(line.app) ? Opened.ONLY_THE_APP : Opened.NOTHING;
    }

    private boolean openLink(PendingIntent link) {
        Bundle options = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Without this, Android 14 and later open nothing, and do not say so.
            options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
        }
        try {
            page.startIntentSender(link.getIntentSender(), null, 0, 0, 0, options);
            return true;
        } catch (IntentSender.SendIntentException | RuntimeException takenBack) {
            return false;
        }
    }

    private boolean openChat(SummaryLines.Line line) {
        String chat = line.chatName();
        if (chat.isEmpty() || !mayUseShortcuts()) {
            return false;
        }
        try {
            page.getSystemService(LauncherApps.class)
                    .startShortcut(line.app, chat, null, null, Process.myUserHandle());
            return true;
        } catch (ActivityNotFoundException | SecurityException | IllegalStateException gone) {
            return false;
        }
    }

    private boolean mayUseShortcuts() {
        try {
            return page.getSystemService(LauncherApps.class).hasShortcutHostPermission();
        } catch (IllegalStateException locked) {
            return false;
        }
    }

    private boolean openApp(String app) {
        return start(page.getPackageManager().getLaunchIntentForPackage(app));
    }

    /** Android's own page with the notifications of this app. */
    boolean openNotificationsOf(String app) {
        return start(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, app));
    }

    private boolean start(Intent intent) {
        try {
            if (intent != null) {
                page.startActivity(intent);
                return true;
            }
        } catch (ActivityNotFoundException | SecurityException refused) {
            // Said by the page.
        }
        return false;
    }
}
