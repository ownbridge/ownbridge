// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * The sign on the home screen that an app is on Quiet, so that nobody forgets it: the app's own icon with "Zzz". For more
 * than one app it is the one that ends first, with how many there are. It stands in the empty strip above the widgets,
 * and a tap opens the page with the time that is left and Stop.
 */
final class QuietIcon {
    private static final long LOOK_AGAIN_MS = 5_000;

    private final Activity home;
    private final View place;
    private final ImageView icon;
    private final TextView sign;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable lookAgain = this::show;
    /** What it was last drawn from. */
    private String drawn = "";

    QuietIcon(Activity home) {
        this.home = home;
        place = home.findViewById(R.id.quiet_icon);
        icon = home.findViewById(R.id.quiet_icon_app);
        sign = home.findViewById(R.id.quiet_icon_sign);
        place.setOnClickListener(view -> home.startActivity(new Intent(home, QuietActivity.class)));
    }

    /** Shows how it is, and looks again while the owner is at home, because Quiet ends by itself. */
    void show() {
        main.removeCallbacks(lookAgain);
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
        main.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    void stop() {
        main.removeCallbacks(lookAgain);
    }

    private void draw(QuietTimes times) {
        if (times.isEmpty()) {
            place.setVisibility(View.GONE);
            drawn = "";
            return;
        }
        String app = times.first();
        int many = times.apps().size();
        String until = QuietWords.clock(home, times.until(app));
        String now = app + " " + many + " " + until;
        if (now.equals(drawn)) {
            return;
        }
        drawn = now;
        try {
            icon.setImageDrawable(home.getPackageManager().getApplicationIcon(app));
        } catch (PackageManager.NameNotFoundException | RuntimeException none) {
            icon.setImageResource(R.drawable.ic_guardian);
        }
        sign.setText(many == 1 ? home.getString(R.string.quiet_sign) : home.getString(R.string.quiet_sign_many, many));
        place.setContentDescription(many == 1 ? home.getString(R.string.quiet_icon_says,
                GuardianLogActivity.nameOf(home.getPackageManager(), app), until) : QuietWords.brief(home, times));
        place.setVisibility(View.VISIBLE);
    }
}
