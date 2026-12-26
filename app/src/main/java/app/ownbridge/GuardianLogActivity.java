// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Guardian's log: what came in, and what the Guardian would have done with it. It shows strangers'
 * words, so nobody can take a picture of this page and it is not seen among the recent apps. Those
 * words stand between quotes in lines of their own, as plain text, so they cannot pass for ours.
 */
public final class GuardianLogActivity extends LookedActivity {
    private static final long NO_ANSWER_AFTER_MS = 5_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> appNames = new HashMap<>();

    private SettingsRows rows;
    private LinearLayout top;
    private Lines lines;
    private GuardianLog.Look look = new GuardianLog.Look();
    private final Runnable noAnswer = this::sayNoAnswer;
    private boolean unanswered;
    /** Only this level is shown, or null for all. */
    private LogEntry.Level only;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        rows = new SettingsRows(this);
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        lines = new Lines();
        ListView list = new ListView(this);
        list.setId(R.id.guardian_log_list);
        list.setClipToPadding(false);
        list.setDivider(null);
        list.addHeaderView(top, null, false);
        list.setAdapter(lines);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object tapped = parent.getItemAtPosition(position);
            if (tapped instanceof LogEntry) {
                askAbout(((LogEntry) tapped).app);
            }
        });
        setContentView(list);
        list.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        main.removeCallbacks(noAnswer);
        main.postDelayed(noAnswer, NO_ANSWER_AFTER_MS);
        GuardianLog.look(this, found -> main.post(() -> {
            main.removeCallbacks(noAnswer);
            unanswered = false;
            if (!isDestroyed()) {
                look = found;
                render();
            }
        }));
    }

    /** The phone's key store can hang, and then nobody else would say why nothing comes. */
    private void sayNoAnswer() {
        if (!isDestroyed()) {
            unanswered = true;
            render();
        }
    }

    // ---- The top of the page --------------------------------------------------------------

    private void render() {
        top.removeAllViews();
        top.addView(rows.title(R.string.guardian_log, this::finish));
        top.addView(rows.note(getString(R.string.guardian_log_intro)));
        if (unanswered) {
            top.addView(rows.note(getString(R.string.guardian_log_no_answer)));
        }
        if (!look.trouble.isEmpty()) {
            top.addView(rows.note(getString(R.string.guardian_log_trouble, look.trouble)));
        }
        if (look.damagedPages > 0) {
            top.addView(rows.note(getString(R.string.guardian_log_damaged, look.damagedPages)));
        }
        if (look.over > 0) {
            top.addView(rows.note(getString(R.string.guardian_log_over, look.over)));
        }
        if (look.rulesState == RuleBook.State.NOT_TRUSTED) {
            top.addView(rows.action(R.string.guardian_rules_old, getString(R.string.guardian_rules_old_summary),
                    () -> startActivity(new Intent(this, StorageActivity.class))));
        } else if (look.rulesState == RuleBook.State.LOST) {
            top.addView(rows.action(R.string.guardian_rules_lost,
                    getString(R.string.guardian_rules_lost_summary), this::confirmStartAgain));
        }
        String[] filters = new String[LogEntry.Level.values().length + 1];
        filters[0] = getString(R.string.guardian_log_all);
        for (LogEntry.Level each : LogEntry.Level.values()) {
            filters[each.ordinal() + 1] = getString(wordFor(each));
        }
        int chosen = only == null ? 0 : only.ordinal() + 1;
        top.addView(rows.withHelp(rows.choice(R.string.guardian_log_filter, filters[chosen], filters, chosen,
                picked -> {
                    only = picked == 0 ? null : LogEntry.Level.values()[picked - 1];
                    render();
                }), () -> HelpActivity.open(this, HelpActivity.Subject.LEVELS)));
        top.addView(rows.action(R.string.guardian_rules, getString(R.string.guardian_rules_summary),
                () -> startActivity(new Intent(this, GuardianRulesActivity.class))));
        top.addView(rows.action(R.string.guardian_log_apps, getString(R.string.guardian_log_apps_summary),
                () -> startActivity(new Intent(this, GuardianAppsActivity.class))));
        top.addView(rows.action(R.string.log_summary, getString(R.string.log_summary_summary),
                () -> startActivity(new Intent(this, GuardianSummaryActivity.class))));
        top.addView(rows.action(R.string.guardian_log_refresh, "", this::refresh));
        top.addView(rows.action(R.string.guardian_log_erase,
                getString(R.string.guardian_log_erase_summary), this::confirmErase));
        lines.show(look.entries, only);
        if (!unanswered) { // Or it would say that there is nothing, and nobody knows.
            top.addView(rows.note(lines.getCount() == 0 ? getString(R.string.guardian_log_empty)
                    : getString(R.string.guardian_log_count, lines.getCount())));
        }
        rows.groupIntoCards(top);
    }

    static int wordFor(LogEntry.Level level) {
        switch (level) {
            case RING:
                return R.string.level_ring;
            case BUZZ:
                return R.string.level_buzz;
            case SHOW:
                return R.string.level_show;
            case DIGEST:
                return R.string.level_digest;
            case LEFT_ALONE:
            default:
                return R.string.level_left_alone;
        }
    }

    private static int wordFor(LogEntry.Withheld why) {
        switch (why) {
            case CALL:
                return R.string.withheld_call;
            case ALARM:
                return R.string.withheld_alarm;
            case CODE:
                return R.string.withheld_code;
            case SECRET:
                return R.string.withheld_secret;
            case CHOICES_UNREADABLE:
                return R.string.withheld_choices;
            case NOT_UNDERSTOOD:
            default:
                return R.string.withheld_not_understood;
        }
    }

    // ---- What the owner can do ------------------------------------------------------------

    private void askAbout(String app) {
        askToLeaveOut(this, app, nameOf(app), this::refresh);
    }

    /** Offers to leave an app out of the log, with or without what is in it already. */
    static void askToLeaveOut(LookedActivity page, String app, String name, Runnable after) {
        CoveredTaps.guard(new AlertDialog.Builder(page)
                .setTitle(page.getString(R.string.leave_out_title, OneLine.inQuotes(name)))
                .setMessage(R.string.leave_out_message)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> after.run())
                .setOnCancelListener(dialog -> after.run())
                .setNeutralButton(R.string.leave_out_keep, (dialog, which) ->
                        GuardianLog.leaveOut(page, app, true, false, told(page, after)))
                .setPositiveButton(R.string.leave_out_erase, (dialog, which) ->
                        GuardianLog.leaveOut(page, app, true, true, told(page, after)))
                .show());
    }

    /** Says what went wrong, if anything did, and then goes on. */
    static java.util.function.Consumer<String> told(LookedActivity page, Runnable after) {
        return trouble -> new Handler(Looper.getMainLooper()).post(() -> {
            if (!page.isDestroyed()) {
                if (!trouble.isEmpty()) {
                    Toast.makeText(page, page.getString(R.string.storage_check_failed, trouble),
                            Toast.LENGTH_LONG).show();
                }
                after.run();
            }
        });
    }

    private void confirmErase() {
        CoveredTaps.guard(new AlertDialog.Builder(this)
                .setTitle(R.string.guardian_log_erase_title)
                .setMessage(R.string.guardian_log_erase_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.storage_erase_button, (dialog, which) ->
                        GuardianLog.erase(this, told(this, this::refresh)))
                .show());
    }

    private void confirmStartAgain() {
        CoveredTaps.guard(new AlertDialog.Builder(this)
                .setTitle(R.string.guardian_rules_lost)
                .setMessage(R.string.guardian_rules_lost_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.guardian_rules_start_again, (dialog, which) ->
                        OwnerCheck.ask(this, R.string.guardian_rules, R.string.guarded_prompt_subtitle,
                                () -> GuardianLog.startRulesAgain(this, told(this, this::refresh)),
                                told(this, this::refresh)))
                .show());
    }

    private String nameOf(String app) {
        return appNames.computeIfAbsent(app, each -> nameOf(getPackageManager(), each));
    }

    /** The app's own name, or its package if the phone does not have it or will not say. */
    static String nameOf(PackageManager apps, String app) {
        try {
            String name = OneLine.fromFile(
                    apps.getApplicationLabel(apps.getApplicationInfo(app, 0)).toString(),
                    LogEntry.LONGEST_NAME);
            return name.isEmpty() ? app : name;
        } catch (PackageManager.NameNotFoundException | RuntimeException noAnswer) {
            return app;
        }
    }

    // ---- The lines ------------------------------------------------------------------------

    private final class Lines extends BaseAdapter {
        private List<LogEntry> shown = new ArrayList<>();

        void show(List<LogEntry> all, LogEntry.Level level) {
            shown = new ArrayList<>();
            for (LogEntry each : all) {
                if (level == null || each.level == level) {
                    shown.add(each);
                }
            }
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public LogEntry getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            LinearLayout row = reused != null ? (LinearLayout) reused : makeRow();
            LogEntry entry = shown.get(position);
            words(row, 0).setText(getString(R.string.log_line, quoted(nameOf(entry.app)),
                    getString(wordFor(entry.level))));
            words(row, 1).setText(about(entry));
            show(words(row, 2), entry.sender.isEmpty() ? quoted(entry.who)
                    : getString(R.string.log_in_group, quoted(entry.sender), quoted(entry.who)));
            show(words(row, 3), quoted(entry.line));
            return row;
        }

        private TextView words(LinearLayout row, int which) {
            return (TextView) row.getChildAt(which);
        }

        private void show(TextView view, String words) {
            view.setText(words);
            view.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        }

        /** Our own words about it: when, and what is special. */
        private String about(LogEntry entry) {
            StringBuilder about = new StringBuilder(DateUtils.formatDateTime(GuardianLogActivity.this,
                    entry.sent, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
                            | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL));
            if (!entry.category.isEmpty()) {
                about.append(" · ").append(entry.category);
            }
            if (entry.own) {
                about.append(" · ").append(getString(R.string.log_sent_by_you));
            }
            if (entry.late) {
                about.append(" · ").append(getString(R.string.log_late));
            }
            if (entry.hiding != LogEntry.Hiding.NO) {
                about.append(" · ").append(getString(entry.hiding == LogEntry.Hiding.HIDDEN
                        ? R.string.log_hidden : R.string.log_would_be_hidden));
            }
            if (entry.withheld != LogEntry.Withheld.NOTHING) {
                about.append(" · ").append(getString(wordFor(entry.withheld)));
            }
            return about.toString();
        }

        /** Between quotes that the words themselves cannot end. */
        private String quoted(String words) {
            return words.isEmpty() ? "" : getString(R.string.log_quoted, OneLine.inQuotes(words));
        }

        private LinearLayout makeRow() {
            float dp = getResources().getDisplayMetrics().density;
            LinearLayout row = new LinearLayout(GuardianLogActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.START);
            int side = Math.round(32 * dp);
            row.setPadding(side, Math.round(10 * dp), side, Math.round(10 * dp));
            for (int i = 0; i < 4; i++) {
                TextView line = new TextView(GuardianLogActivity.this);
                line.setTextSize(i == 1 ? 12 : i == 3 ? 15 : 14);
                line.setTextColor(getColor(i == 1 ? R.color.hint : R.color.text));
                if (i == 0) {
                    line.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                }
                row.addView(line);
            }
            return row;
        }
    }
}
