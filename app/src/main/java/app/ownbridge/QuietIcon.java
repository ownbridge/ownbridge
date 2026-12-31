// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

/**
 * The sign on the home screen that an app is on Quiet, so that nobody forgets it: the app's own icon with "Zzz". For more
 * than one app it is the one that ends first, with how many there are. A tap opens the page with the time that is left
 * and Stop.
 */
final class QuietIcon {
    private final Activity home;
    private final HomeSign sign;
    private final Handler main = new Handler(Looper.getMainLooper());

    QuietIcon(Activity home) {
        this.home = home;
        sign = new HomeSign(home, R.id.quiet_icon, 0, R.drawable.ic_guardian,
                () -> home.startActivity(new Intent(home, QuietActivity.class)), this::look);
    }

    /** Shows how it is, and looks again while the owner is at home, because Quiet ends by itself. */
    void show() {
        sign.follow();
    }

    void stop() {
        sign.stop();
    }

    private void look() {
        QuietTimes times = GuardianLog.quietNow(home);
        if (times == null) { // As after a restart. The answer comes in a moment.
            GuardianLog.wakeQuiet(home, () -> main.post(() -> {
                if (!home.isDestroyed() && GuardianLog.quietNow(home) != null) {
                    draw(GuardianLog.quietNow(home));
                }
            }));
        } else {
            draw(times);
        }
    }

    private void draw(QuietTimes times) {
        if (times.isEmpty()) {
            sign.hide();
            return;
        }
        String app = times.first();
        int many = times.apps().size();
        sign.draw(app, many == 1 ? home.getString(R.string.quiet_sign) : home.getString(R.string.quiet_sign_many, many),
                many == 1 ? home.getString(R.string.quiet_icon_says,
                        GuardianLogActivity.nameOf(home.getPackageManager(), app),
                        QuietWords.clock(home, times.until(app))) : QuietWords.brief(home, times));
    }
}
