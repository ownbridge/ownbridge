// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.function.UnaryOperator;

/**
 * The Guardian's log in numbers, to read and then to share if the owner wants. What is shared is exactly the
 * text on this page. It has nobody's words or names in it (see {@link LogSummary}), so unlike the log it does
 * not block pictures. It does name the owner's apps, and says so.
 */
public final class GuardianSummaryActivity extends LookedActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private SettingsRows rows;
    private LinearLayout content;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.guardian_summary_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        content.addView(rows.title(R.string.log_summary, this::finish));
    }

    @Override
    protected void onResume() {
        super.onResume();
        GuardianAppsActivity.findApps(this, (look, names) -> {
            String words = "";
            try {
                LogSummary summary = new LogSummary(look.entries);
                if (summary.all.lines > 0) {
                    words = inWords(this, summary, look, app -> names.getOrDefault(app, app));
                }
            } catch (RuntimeException fault) {
                look.trouble = fault.getClass().getSimpleName(); // It must not take home down.
            }
            String text = words;
            main.post(() -> {
                if (!isDestroyed()) {
                    render(look, text);
                }
            });
        });
    }

    private void render(GuardianLog.Look look, String words) {
        content.removeAllViews();
        content.addView(rows.title(R.string.log_summary, this::finish));
        content.addView(rows.note(getString(R.string.log_summary_intro)));
        if (!look.trouble.isEmpty()) {
            content.addView(rows.note(getString(R.string.guardian_log_trouble, look.trouble)));
        }
        if (words.isEmpty()) {
            String missing = missing(this, look);
            content.addView(rows.note(getString(R.string.guardian_log_empty)
                    + (missing.isEmpty() ? "" : "\n" + missing)));
            return;
        }
        View share = rows.action(R.string.log_summary_share, getString(R.string.log_summary_share_summary),
                () -> share(words));
        CoveredTaps.guard(share);
        content.addView(share);
        content.addView(rows.header(R.string.log_summary_text));
        View text = rows.note(words);
        text.setId(R.id.guardian_summary_text);
        content.addView(text);
        rows.groupIntoCards(content);
    }

    private void share(String words) {
        startActivity(Intent.createChooser(toShare(words), getString(R.string.log_summary_share)));
    }

    /** Only the text, and nothing about where it comes from. */
    static Intent toShare(String words) {
        return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words);
    }

    /** What the numbers leave out, or empty. */
    private static String missing(Context context, GuardianLog.Look look) {
        StringBuilder text = new StringBuilder();
        add(context, text, R.string.log_summary_over, look.over);
        add(context, text, R.string.log_summary_damaged, look.damagedPages);
        return text.toString().trim();
    }

    /** The whole text, as it is shown and shared. */
    static String inWords(Context context, LogSummary summary, GuardianLog.Look look,
            UnaryOperator<String> nameOf) {
        StringBuilder text = new StringBuilder(context.getString(R.string.log_summary_top,
                day(context, summary.first), day(context, summary.last)));
        text.append("\n\n").append(context.getString(R.string.log_summary_all)).append('\n');
        add(context, text, summary.all);
        add(context, text, R.string.log_summary_over, look.over);
        add(context, text, R.string.log_summary_damaged, look.damagedPages);
        for (LogSummary.Counts each : summary.apps) {
            text.append("\n\n").append(context.getString(R.string.log_quoted,
                    OneLine.inQuotes(nameOf.apply(each.app)))).append('\n');
            add(context, text, each);
        }
        return text.toString();
    }

    /** Only what there is any of, so that a long list stays readable. */
    private static void add(Context context, StringBuilder text, LogSummary.Counts counts) {
        text.append(context.getString(R.string.log_summary_lines, counts.lines));
        for (LogEntry.Level level : LogEntry.Level.values()) {
            if (counts.at(level) > 0) {
                text.append(" · ").append(context.getString(R.string.log_summary_count,
                        context.getString(GuardianLogActivity.wordFor(level)), counts.at(level)));
            }
        }
        add(context, text, R.string.log_summary_would, counts.wouldBeHidden);
        add(context, text, R.string.log_summary_hidden, counts.hidden);
        add(context, text, R.string.log_summary_codes, counts.codes);
    }

    private static void add(Context context, StringBuilder text, int words, int count) {
        if (count > 0) {
            text.append('\n').append(context.getString(words, count));
        }
    }

    private static String day(Context context, long time) {
        return DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL);
    }
}
