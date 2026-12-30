// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.Collections;
import java.util.Map;

/**
 * The page about Quiet: which apps are on it and for how long, how to stop it, and where to put an app on it. Opened
 * from the Guardian's page and from the icon with "Zzz" on the home screen. To stop never asks for anything, and works
 * also when nothing else does.
 */
public final class QuietActivity extends LookedActivity {
    private static final long LOOK_AGAIN_MS = 15_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable lookAgain = this::refresh;
    private SettingsRows rows;
    private LinearLayout content;
    private Map<String, String> names = Collections.emptyMap();
    private GuardianLog.QuietLook look;
    AlertDialog question;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.quiet_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        render(); // What is known at once, so that Stop is there also if the store never answers.
        GuardianAppsActivity.findNames(this, Collections.emptySet(), found -> main.post(() -> {
            names = found;
            renderIfThere();
        }));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(lookAgain);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (question != null) {
            question.dismiss();
        }
        super.onDestroy();
    }

    private void refresh() {
        main.removeCallbacks(lookAgain);
        main.postDelayed(lookAgain, LOOK_AGAIN_MS); // For the time that is left.
        renderIfThere();
        GuardianLog.lookAtQuiet(this, found -> main.post(() -> {
            look = found;
            renderIfThere();
        }));
    }

    private void renderIfThere() {
        if (!isDestroyed()) {
            render();
        }
    }

    private void render() {
        QuietTimes times = GuardianLog.quietNow(this);
        content.removeAllViews();
        content.addView(rows.withHelp(rows.title(R.string.quiet, this::finish),
                () -> HelpActivity.open(this, HelpActivity.Subject.QUIET)));
        content.addView(rows.note(getString(R.string.quiet_intro)));
        if (times == null) {
            // Something is on Quiet by the word outside the store, and nobody has read yet what.
            content.addView(rows.action(R.string.quiet_stop_all, getString(R.string.quiet_not_read),
                    () -> stop(null)));
        } else if (!times.isEmpty()) {
            for (String app : times.apps()) {
                content.addView(rows.action(getString(R.string.quiet_stop, nameOf(app)),
                        getString(R.string.quiet_until, QuietWords.clock(this, times.until(app)),
                                QuietWords.left(this, times.until(app)))
                                + (look == null ? "" : QuietWords.insists(this, app, look.insisting)),
                        () -> stop(app)));
            }
            if (times.apps().size() > 1) {
                content.addView(rows.action(R.string.quiet_stop_all, "", () -> stop(null)));
            }
        }
        if (look != null && look.lastTook >= 0) {
            content.addView(rows.note(getString(R.string.quiet_took, look.lastTook / 1000f)));
        }
        content.addView(rows.header(R.string.quiet_start));
        int whyNot = QuietWords.whyNot(this);
        if (whyNot != 0) {
            content.addView(rows.note(getString(whyNot)));
        } else if (look != null && look.rules == null) {
            content.addView(rows.note(getString(R.string.quiet_rules_unknown)));
        } else if (look != null) {
            QuietTimes now = times == null ? QuietTimes.NONE : times;
            names.forEach((app, name) -> {
                if (!look.rules.leavesOut(app)) {
                    content.addView(rows.action(name, now.has(app) ? getString(R.string.quiet_more) : "",
                            () -> QuietWords.ask(this, app, name, now, look.lists, this::show,
                                    GuardianLogActivity.told(this, this::refresh))));
                }
            });
            content.addView(rows.note(getString(R.string.quiet_left_out)));
        }
        rows.groupIntoCards(content);
    }

    private void show(AlertDialog.Builder made) {
        question = CoveredTaps.guard(made.show());
    }

    private void stop(String app) {
        GuardianLog.stopQuiet(this, app, GuardianLogActivity.told(this, this::refresh));
        renderIfThere();
    }

    private String nameOf(String app) {
        String name = names.get(app);
        return name != null ? name : GuardianLogActivity.nameOf(getPackageManager(), app);
    }
}
