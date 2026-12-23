// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.os.UserHandle;
import android.os.UserManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;

/** Reads the installed apps from Android and starts them. */
final class AppList {
    private final Context context;
    private final LauncherApps launcherApps;
    private final UserManager users;

    AppList(Context context) {
        this.context = context;
        this.launcherApps = context.getSystemService(LauncherApps.class);
        this.users = context.getSystemService(UserManager.class);
    }

    /** Every app of every profile, in name order (the owner's own names, where they gave any). OwnBridge itself is left out. Slow: not for the main thread. */
    List<AppEntry> load() {
        List<AppEntry> apps = new ArrayList<>();
        AppNames renamed = new PinStore(context).names();
        for (UserHandle user : launcherApps.getProfiles()) {
            long userNumber = users.getSerialNumberForUser(user);
            for (LauncherActivityInfo info : launcherApps.getActivityList(null, user)) {
                if (info.getComponentName().getPackageName().equals(context.getPackageName())) {
                    continue;
                }
                String original = info.getLabel().toString();
                String key = AppEntry.keyOf(info.getComponentName(), userNumber);
                apps.add(new AppEntry(info.getComponentName(), user, userNumber,
                        renamed.get(key, original), original, info.getBadgedIcon(0)));
            }
        }
        Collator byName = Collator.getInstance();
        apps.sort((a, b) -> byName.compare(a.label, b.label));
        return apps;
    }

    void start(AppEntry app) {
        launcherApps.startMainActivity(app.component, app.user, null, null);
    }

    void showInfo(AppEntry app) {
        launcherApps.startAppDetailsActivity(app.component, app.user, null, null);
    }
}
