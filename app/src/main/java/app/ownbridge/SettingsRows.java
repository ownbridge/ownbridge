// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * The kinds of row the settings page is made of: a heading, a switch, a choice, a slider, a plain
 * button, and a greyed-out row for something that is not built yet. They take their colours from
 * the theme, so they follow dark and light.
 */
final class SettingsRows {
    private static final float GREYED = 0.4f;

    private final Context context;
    private final float dp;

    SettingsRows(Context context) {
        this.context = context;
        this.dp = context.getResources().getDisplayMetrics().density;
    }

    /** The big title at the top of the page. */
    View title(int text) {
        TextView title = text(context.getString(text), 26, android.R.attr.textColorPrimary);
        title.setPadding(px(20), px(16), px(20), px(8));
        return title;
    }

    /** A heading above a group of rows. */
    View header(int text) {
        TextView header = text(context.getString(text), 13, android.R.attr.colorAccent);
        header.setAllCaps(true);
        header.setPadding(px(20), px(24), px(20), px(4));
        return header;
    }

    /** A paragraph of plain words between rows. */
    View note(String words) {
        TextView note = text(words, 13, android.R.attr.textColorSecondary);
        note.setPadding(px(20), px(8), px(20), px(8));
        return note;
    }

    /** A row for something not built yet. It does nothing, and looks it. */
    View comingLater(int title, int summary) {
        LinearLayout row = row(context.getString(title), context.getString(summary));
        row.setAlpha(GREYED);
        return row;
    }

    /** A row that does something when tapped. */
    View action(int title, String summary, Runnable onTap) {
        LinearLayout row = row(context.getString(title), summary);
        row.setOnClickListener(view -> onTap.run());
        return row;
    }

    /** A row with a switch on its right. Tapping anywhere on the row flips it. */
    View toggle(int title, String summary, boolean on, Consumer<Boolean> changed) {
        LinearLayout row = row(context.getString(title), summary);
        Switch flip = new Switch(context);
        flip.setChecked(on);
        // The row handles the tap, so the switch must not also take it.
        flip.setClickable(false);
        row.addView(flip);
        row.setOnClickListener(view -> changed.accept(!flip.isChecked()));
        return row;
    }

    /** A row that opens a list of choices. The summary says what is chosen now. */
    View choice(int title, String summary, String[] options, int selected, IntConsumer picked) {
        LinearLayout row = row(context.getString(title), summary);
        row.setOnClickListener(view -> new AlertDialog.Builder(context)
                .setTitle(title)
                .setSingleChoiceItems(options, selected, (dialog, which) -> {
                    dialog.dismiss();
                    picked.accept(which);
                })
                .show());
        return row;
    }

    /**
     * A row with a slider from {@code min} to {@code max} in steps. {@code changing} is called all
     * the time the finger moves, so a preview can follow. {@code released} once it lets go.
     */
    View slider(int title, int min, int max, int step, int value, IntFunction<String> shown,
            IntConsumer changing, Runnable released) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(px(20), px(12), px(20), px(12));

        LinearLayout line = new LinearLayout(context);
        line.setOrientation(LinearLayout.HORIZONTAL);
        TextView name = text(context.getString(title), 16, android.R.attr.textColorPrimary);
        TextView now = text(shown.apply(value), 14, android.R.attr.textColorSecondary);
        line.addView(name, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(now);
        row.addView(line);

        SeekBar bar = new SeekBar(context);
        bar.setMax((max - min) / step);
        bar.setProgress((value - min) / step);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seek, int progress, boolean fromUser) {
                int chosen = min + progress * step;
                now.setText(shown.apply(chosen));
                if (fromUser) {
                    changing.accept(chosen);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seek) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seek) {
                released.run();
            }
        });
        row.addView(bar);
        return row;
    }

    /**
     * A plain row: the words on the left, a name and under it a smaller line if there is one, with
     * room on the right for a switch or the like.
     */
    private LinearLayout row(String title, String summary) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(20), px(12), px(20), px(12));
        row.setMinimumHeight(px(56));

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(title, 16, android.R.attr.textColorPrimary));
        if (summary != null && !summary.isEmpty()) {
            words.addView(text(summary, 13, android.R.attr.textColorSecondary));
        }
        row.addView(words, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            row.setBackgroundResource(ripple.resourceId);
        }
        return row;
    }

    private TextView text(String words, int sp, int colourAttribute) {
        TextView view = new TextView(context);
        view.setText(words);
        view.setTextSize(sp);
        view.setTextColor(colour(colourAttribute));
        return view;
    }

    int colour(int attribute) {
        TypedValue found = new TypedValue();
        context.getTheme().resolveAttribute(attribute, found, true);
        return found.resourceId != 0 ? context.getColor(found.resourceId) : found.data;
    }

    private int px(int dips) {
        return Math.round(dips * dp);
    }
}
