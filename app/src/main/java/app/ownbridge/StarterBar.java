// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.provider.MediaStore;

import java.util.List;

/** Fills the bottom bar on first run with the phone, messages, browser and camera apps. */
final class StarterBar {
    private StarterBar() {
    }

    static void fill(Context context, List<AppEntry> apps, PinStore store) {
        Intent[] wanted = {
                new Intent(Intent.ACTION_DIAL),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        };
        BarPlaces bar = store.bar();
        for (Intent intent : wanted) {
            ResolveInfo found = context.getPackageManager()
                    .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (found == null) {
                continue;
            }
            for (AppEntry app : apps) {
                if (app.user.equals(Process.myUserHandle())
                        && app.component.getPackageName().equals(found.activityInfo.packageName)) {
                    bar.add(app.key);
                    break;
                }
            }
        }
        store.saveBar(bar);
    }
}
