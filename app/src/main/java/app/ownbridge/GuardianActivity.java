// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The Guardian's page: what it does, whether it is awake, how to give it the access it needs, and how
 * to take that away again. Opened from its drawer, from settings and from its place
 * above the pinned apps.
 */
public final class GuardianActivity extends LookedActivity {
    private static final long LOOK_AGAIN_MS = 1000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable lookAgain = this::follow;

    private SettingsRows rows;
    private LinearLayout content;
    /** What the page was last drawn from, so it is drawn again only when something changed. */
    private String drawn = "";
    /** Says how many it saw. Only its words change while the number goes up, so no press is lost. */
    private TextView seen;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.guardian_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        Guardian.check(this);
        StoreWatch.look(this);
        follow();
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(lookAgain);
        super.onPause();
    }

    /** Keeps the page right while it is on the screen. */
    private void follow() {
        GuardianState.Status status = Guardian.status(this);
        String now = status + " " + Guardian.hasGivenUp() + " " + StoreWatch.last()
                + " " + StoreWatch.allWell() + " " + newsNow(status) + " " + quietNow()
                + " " + InfoStrip.clearingNow(this) + " " + ClearingActivity.canBeStopped(this);
        if (!now.equals(drawn)) {
            drawn = now;
            render(status);
        }
        if (seen != null) {
            String words = getString(R.string.guardian_seen, Guardian.seen());
            if (!words.contentEquals(seen.getText())) {
                seen.setText(words);
            }
        }
        main.removeCallbacks(lookAgain);
        main.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    private void render(GuardianState.Status status) {
        content.removeAllViews();
        seen = null;
        content.addView(rows.title(R.string.guardian, this::finish));
        content.addView(rows.note(getString(R.string.guardian_intro)));
        ClearingState clearing = InfoStrip.clearingNow(this);
        if (ClearingActivity.canBeStopped(this)) {
            content.addView(ClearingActivity.stopRow(this, rows, this::follow));
        }
        content.addView(rows.action(R.string.guardian_log, getString(R.string.guardian_log_summary),
                () -> startActivity(new Intent(this, GuardianLogActivity.class))));
        content.addView(rows.action(R.string.lists, getString(R.string.lists_summary),
                () -> startActivity(new Intent(this, GuardianListsActivity.class))));
        content.addView(rows.action(R.string.clearing, getString(ClearingActivity.wordsFor(clearing)),
                () -> startActivity(new Intent(this, ClearingActivity.class))));
        content.addView(rows.action(R.string.quiet, quietNow(),
                () -> startActivity(new Intent(this, QuietActivity.class))));
        content.addView(rows.action(R.string.your_widgets, getString(R.string.your_widgets_summary),
                () -> HomeActivity.showDrawer(this, Drawer.GUARDIAN)));
        content.addView(rows.header(R.string.section_guardian_status,
                () -> HelpActivity.open(this, HelpActivity.Subject.STATUS)));
        boolean hasAccess = status != GuardianState.Status.NOT_SET_UP
                && status != GuardianState.Status.SWITCHED_OFF;
        content.addView(rows.action(words(status), explanation(status), () -> {
            if (status == GuardianState.Status.ASLEEP) {
                Guardian.startOver(this);
                follow();
            }
        }));
        if (StoreWatch.last() != StoreTrouble.NONE) {
            content.addView(rows.action(R.string.store_trouble,
                    getString(R.string.store_trouble_summary),
                    () -> startActivity(new Intent(this, StorageActivity.class))));
        } else if (hasAccess && StoreWatch.allWell()) {
            content.addView(rows.action(R.string.store_good, getString(R.string.store_good_summary),
                    () -> startActivity(new Intent(this, StorageActivity.class))));
        }
        News news = newsNow(status);
        if (news == News.LOG_STOPPED) {
            content.addView(rows.action(R.string.guardian_log_stopped, getString(R.string.news_log_stopped),
                    () -> startActivity(new Intent(this, GuardianLogActivity.class))));
        } else if (news == News.RULES_LOST) {
            content.addView(rows.action(R.string.guardian_rules_lost, getString(R.string.news_rules_lost),
                    () -> startActivity(new Intent(this, GuardianLogActivity.class))));
        } else if (news == News.RULES_NOT_TRUSTED) {
            content.addView(rows.action(R.string.guardian_rules_old, getString(R.string.news_rules_old),
                    () -> startActivity(new Intent(this, StorageActivity.class))));
        } else if (news == News.LISTS_LOST) {
            content.addView(rows.action(R.string.lists_lost, getString(R.string.news_lists_lost),
                    () -> startActivity(new Intent(this, GuardianListsActivity.class))));
        } else if (news == News.CLEARING_PAUSED) {
            content.addView(rows.action(R.string.clearing_paused, getString(R.string.news_clearing_paused),
                    () -> startActivity(new Intent(this, ClearingActivity.class))));
        }
        if (hasAccess) {
            seen = (TextView) rows.note("");
            content.addView(seen);
            content.addView(rows.header(R.string.section_guardian_off));
            content.addView(rows.action(R.string.guardian_switch_off,
                    getString(R.string.guardian_switch_off_summary), this::openSwitch));
        } else {
            content.addView(rows.header(R.string.section_guardian_set_up));
            content.addView(rows.action(R.string.guardian_switch_on,
                    getString(R.string.guardian_switch_on_summary), this::openSwitch));
            content.addView(rows.action(R.string.guardian_unblock,
                    getString(R.string.guardian_unblock_summary), this::openAppInfo));
        }
        rows.groupIntoCards(content);
    }

    private String quietNow() {
        QuietTimes times = GuardianLog.quietNow(this);
        return times == null || times.isEmpty() ? getString(R.string.quiet_summary) : QuietWords.brief(this, times);
    }

    /** The same as the box above the pinned apps, so the two never say different things. */
    private News newsNow(GuardianState.Status status) {
        return InfoStrip.newsNow(this, status);
    }

    /** The word for a status. Used above the pinned apps too. */
    static int words(GuardianState.Status status) {
        switch (status) {
            case AWAKE:
                return R.string.awake;
            case ASLEEP:
                return R.string.asleep;
            case WAKING:
                return R.string.waking;
            case SWITCHED_OFF:
                return R.string.switched_off;
            case NOT_SET_UP:
            default:
                return R.string.not_set_up;
        }
    }

    private String explanation(GuardianState.Status status) {
        switch (status) {
            case AWAKE:
                return getString(R.string.awake_summary);
            case ASLEEP:
                return getString(Guardian.hasGivenUp()
                        ? R.string.asleep_faults_summary : R.string.asleep_summary);
            case WAKING:
                return getString(R.string.waking_summary);
            case SWITCHED_OFF:
                return getString(R.string.switched_off_summary);
            case NOT_SET_UP:
            default:
                return getString(R.string.not_set_up_summary);
        }
    }

    private void openSwitch() {
        if (!Guardian.openSwitch(this)) {
            sayItCannotOpen();
        }
    }

    private void openAppInfo() {
        if (!Guardian.open(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)))) {
            sayItCannotOpen();
        }
    }

    private void sayItCannotOpen() {
        Toast.makeText(this, R.string.guardian_no_page, Toast.LENGTH_LONG).show();
    }
}
