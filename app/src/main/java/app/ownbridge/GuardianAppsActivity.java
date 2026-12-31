// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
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
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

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

    private void refresh() {
        findApps(this, (look, names) -> main.post(() -> {
            if (!isDestroyed()) {
                render(names, look);
            }
        }));
    }

    /**
     * Looks at the log, and finds the apps with an icon and any other that is in the log or has a rule.
     * They are given by their package, in the order of their names, on a thread of its own.
     */
    static void findApps(Context context, BiConsumer<GuardianLog.Look, Map<String, String>> found) {
        GuardianLog.look(context, look -> {
            Set<String> apps = new HashSet<>();
            if (look.rules != null) {
                apps.addAll(look.rules.leftOutApps());
                apps.addAll(look.rules.appsThatMayHide());
                look.rules.chats().forEach(each -> apps.add(each.app));
            }
            look.entries.forEach(each -> apps.add(each.app));
            findNames(context, apps, names -> found.accept(look, names));
        });
    }

    /**
     * Finds the names of these apps and of all that have an icon. They are given by their package, in the order of
     * their names, on a thread of its own: it takes a while, and must hold up neither the log nor the screen.
     */
    static void findNames(Context context, Set<String> apps, Consumer<Map<String, String>> found) {
        NAMES.execute(() -> {
            Map<String, String> names = new HashMap<>();
            try {
                findNames(context, apps, names);
            } catch (RuntimeException noAnswer) {
                // Then only those that were found are shown. A fault here must not take home down.
            }
            List<String> sorted = new ArrayList<>(names.keySet());
            Collator byName = Collator.getInstance();
            sorted.sort((a, b) -> byName.compare(names.get(a), names.get(b)));
            Map<String, String> inOrder = new LinkedHashMap<>();
            sorted.forEach(app -> inOrder.put(app, names.get(app)));
            found.accept(inOrder);
        });
    }

    private static void findNames(Context context, Set<String> apps, Map<String, String> names) {
        apps.forEach(app -> names.put(app, GuardianLogActivity.nameOf(context.getPackageManager(), app)));
        for (LauncherActivityInfo each : context.getSystemService(LauncherApps.class)
                .getActivityList(null, Process.myUserHandle())) {
            String app = each.getComponentName().getPackageName();
            if (!app.equals(context.getPackageName())) {
                names.computeIfAbsent(app, name ->
                        GuardianLogActivity.nameOf(context.getPackageManager(), name));
            }
        }
    }

    private void render(Map<String, String> names, GuardianLog.Look look) {
        content.removeAllViews();
        content.addView(rows.title(R.string.guardian_log_apps, this::finish));
        content.addView(rows.note(getString(R.string.guardian_log_apps_intro)));
        if (!look.trouble.isEmpty()) {
            content.addView(rows.note(getString(R.string.guardian_log_trouble, look.trouble)));
        } else if (look.rules == null) {
            content.addView(rows.note(getString(R.string.guardian_rules_unknown_summary)));
        }
        if (look.rules != null) {
            names.forEach((app, name) ->
                content.addView(rows.toggle(name, !look.rules.leavesOut(app), logged -> {
                    if (logged) {
                        // Its words are kept from now on, so only the owner may say so.
                        OwnerCheck.ask(this, R.string.guardian_log_apps, R.string.guarded_prompt_subtitle,
                                () -> GuardianLog.leaveOut(this, app, false, false,
                                        GuardianLogActivity.told(this, () -> {
                                            Toast.makeText(this, R.string.log_apps_lists_again, Toast.LENGTH_LONG)
                                                    .show();
                                            refresh();
                                        })),
                                GuardianLogActivity.told(this, this::refresh));
                    } else {
                        GuardianLogActivity.askToLeaveOut(this, app, name, this::refresh);
                    }
                })));
        }
        rows.groupIntoCards(content);
    }
}
