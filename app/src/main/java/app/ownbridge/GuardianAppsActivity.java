// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A switch for each app: whether the Guardian may log it. For Android, a work account inside a
 * personal app looks the same as a private one, so only the owner can say.
 */
public final class GuardianAppsActivity extends LookedActivity {
    private static final ExecutorService NAMES = Executors.newSingleThreadExecutor();

    private final Handler main = new Handler(Looper.getMainLooper());
    private SettingsRows rows;
    private LinearLayout content;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.guardian_apps_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        content.addView(rows.title(R.string.guardian_log_apps, this::finish));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    /** The apps with an icon, and any other that is in the log or was left out. */
    private void refresh() {
        // Finding the names takes a while, and must hold up neither the log nor the screen.
        GuardianLog.look(this, look -> NAMES.execute(() -> {
            Map<String, String> names = new HashMap<>();
            try {
                findNames(look, names);
            } catch (RuntimeException noAnswer) {
                // Then only those that were found are shown. A fault here must not take home down.
            }
            List<String> sorted = new ArrayList<>(names.keySet());
            Collator byName = Collator.getInstance();
            sorted.sort((a, b) -> byName.compare(names.get(a), names.get(b)));
            main.post(() -> {
                if (!isDestroyed()) {
                    render(sorted, names, new HashSet<>(look.leftOutApps), look);
                }
            });
        }));
    }

    private void findNames(GuardianLog.Look look, Map<String, String> names) {
        Set<String> apps = new HashSet<>(look.leftOutApps);
        look.entries.forEach(each -> apps.add(each.app));
        apps.forEach(app -> names.put(app, GuardianLogActivity.nameOf(getPackageManager(), app)));
        for (LauncherActivityInfo each : getSystemService(LauncherApps.class)
                .getActivityList(null, Process.myUserHandle())) {
            String app = each.getComponentName().getPackageName();
            if (!app.equals(getPackageName())) {
                names.computeIfAbsent(app, name ->
                        GuardianLogActivity.nameOf(getPackageManager(), name));
            }
        }
    }

    private void render(List<String> apps, Map<String, String> names, Set<String> leftOut,
            GuardianLog.Look look) {
        content.removeAllViews();
        content.addView(rows.title(R.string.guardian_log_apps, this::finish));
        content.addView(rows.note(getString(R.string.guardian_log_apps_intro)));
        if (!look.trouble.isEmpty()) {
            content.addView(rows.note(getString(R.string.guardian_log_trouble, look.trouble)));
        } else if (!look.choicesAreKnown) {
            content.addView(rows.note(getString(R.string.guardian_log_choices_lost_summary)));
        } else {
            for (String app : apps) {
                content.addView(rows.toggle(names.get(app), !leftOut.contains(app), logged -> {
                    if (logged) {
                        GuardianLog.leaveOut(this, app, false, false,
                                GuardianLogActivity.told(this, this::refresh));
                    } else {
                        GuardianLogActivity.askToLeaveOut(this, app, names.get(app), this::refresh);
                    }
                }));
            }
        }
        rows.groupIntoCards(content);
    }
}
