// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * A small sign in the empty strip above the widgets of the home screen: an app's own icon with something at its top
 * right. It says that something of that app waits or is silent, and never what or from whom, because others can see
 * the home screen. {@link QuietIcon} and {@link ReminderIcon} are the two there are. What a sign says can change by
 * itself, so it is looked at again while the owner is at home.
 */
final class HomeSign {
    private static final long LOOK_AGAIN_MS = 5_000;

    private final Activity home;
    private final View place;
    private final ImageView icon;
    private final TextView sign;
    private final int withoutIcon;
    private final Runnable look;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable lookAgain = this::follow;
    /** What it was last drawn from, or empty if it is not there. */
    private String drawn = "";

    /**
     * @param drawing beside the words, or 0
     * @param withoutIcon what to show for an app that is gone
     * @param onTap what a tap does
     * @param look draws the sign as it should be now
     */
    HomeSign(Activity home, int id, int drawing, int withoutIcon, Runnable onTap, Runnable look) {
        this.home = home;
        this.withoutIcon = withoutIcon;
        this.look = look;
        place = home.findViewById(id);
        icon = place.findViewById(R.id.sign_app);
        sign = place.findViewById(R.id.sign_words);
        sign.setCompoundDrawablesRelativeWithIntrinsicBounds(drawing, 0, 0, 0);
        place.setOnClickListener(view -> onTap.run());
    }

    /** Looks now, and again until {@link #stop}. */
    void follow() {
        main.removeCallbacks(lookAgain);
        look.run();
        main.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    void stop() {
        main.removeCallbacks(lookAgain);
    }

    /**
     * @param words beside the icon. Can be empty if there is a drawing
     * @param says what is read out to who cannot see it
     */
    void draw(String app, String words, String says) {
        String now = app + "\n" + words + "\n" + says;
        if (now.equals(drawn)) {
            return;
        }
        drawn = now;
        try {
            icon.setImageDrawable(home.getPackageManager().getApplicationIcon(app));
        } catch (PackageManager.NameNotFoundException | RuntimeException none) {
            icon.setImageResource(withoutIcon);
        }
        sign.setText(words);
        sign.setCompoundDrawablePadding(words.isEmpty() ? 0
                : Math.round(2 * home.getResources().getDisplayMetrics().density));
        place.setContentDescription(says);
        place.setVisibility(View.VISIBLE);
    }

    void hide() {
        place.setVisibility(View.GONE);
        drawn = "";
    }
}
