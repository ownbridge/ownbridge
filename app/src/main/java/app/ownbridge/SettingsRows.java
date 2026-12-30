// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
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
    private static final int CARD_DP = 20;
    private static final int INNER_DP = 4;
    /** Marks what stands on the page itself and not on a card: the title, headings and notes. */
    private static final Object NOT_A_ROW = new Object();

    private final Context context;
    private final float dp;

    SettingsRows(Context context) {
        this.context = context;
        this.dp = context.getResources().getDisplayMetrics().density;
    }

    /** The top of a page: the cross that closes it, and its name. */
    View title(int text, Runnable onClose) {
        LinearLayout line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, px(8), 0, px(4));
        ImageButton cross = new ImageButton(context);
        cross.setId(R.id.page_close);
        cross.setImageResource(R.drawable.ic_close);
        cross.setContentDescription(context.getString(R.string.close));
        cross.setBackgroundResource(ripple(android.R.attr.selectableItemBackgroundBorderless));
        cross.setOnClickListener(view -> onClose.run());
        line.addView(cross, new LinearLayout.LayoutParams(px(48), px(48)));
        TextView name = text(context.getString(text), 20, android.R.attr.textColorPrimary);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setPadding(px(4), 0, px(16), 0);
        line.addView(name);
        line.setTag(NOT_A_ROW);
        return line;
    }

    /** What the page has to say before all else, big. */
    View headline(String words) {
        TextView line = text(words, 26, android.R.attr.textColorPrimary);
        line.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        line.setPadding(px(16), px(4), px(16), 0);
        line.setTag(NOT_A_ROW);
        return line;
    }

    /** A heading above a group of rows. */
    View header(int text) {
        TextView header = text(context.getString(text), 14, android.R.attr.textColorSecondary);
        header.setPadding(px(16), px(20), px(16), px(8));
        header.setTag(NOT_A_ROW);
        return header;
    }

    /** A heading with a "?" at its end, for what its words mean. */
    View header(int text, Runnable help) {
        LinearLayout line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(header(text), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(helpButton(help), new LinearLayout.LayoutParams(px(48), px(48)));
        line.setTag(NOT_A_ROW);
        return line;
    }

    /** Puts a "?" at the end of a row that was made here. The rest of the row works as before. */
    View withHelp(View row, Runnable help) {
        ((LinearLayout) row).addView(helpButton(help), new LinearLayout.LayoutParams(px(48), px(48)));
        return row;
    }

    private View helpButton(Runnable help) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(R.drawable.ic_help);
        button.setContentDescription(context.getString(R.string.help));
        button.setBackgroundResource(ripple(android.R.attr.selectableItemBackgroundBorderless));
        button.setOnClickListener(view -> help.run());
        return button;
    }

    /** A name and what it means. It does nothing, so a press does not show either. */
    View words(int name, int meaning) {
        LinearLayout row = row(context.getString(name), context.getString(meaning));
        row.setForeground(null);
        return row;
    }

    /** A paragraph of plain words between rows. */
    View note(String words) {
        TextView note = text(words, 13, android.R.attr.textColorSecondary);
        note.setPadding(px(16), px(8), px(16), px(8));
        note.setTag(NOT_A_ROW);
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
        return action(context.getString(title), summary, onTap);
    }

    /** The same, for a name that is not one of our own words. */
    View action(String title, String summary, Runnable onTap) {
        LinearLayout row = row(title, summary);
        row.setOnClickListener(view -> onTap.run());
        return row;
    }

    /** A row with a switch on its right. Tapping anywhere on the row flips it. */
    View toggle(int title, String summary, boolean on, Consumer<Boolean> changed) {
        return toggle(context.getString(title), summary, on, changed);
    }

    /** The same, for a name that is not one of our own words. */
    View toggle(String name, boolean on, Consumer<Boolean> changed) {
        return toggle(name, "", on, changed);
    }

    View toggle(String title, String summary, boolean on, Consumer<Boolean> changed) {
        LinearLayout row = row(title, summary);
        Switch flip = new Switch(context);
        flip.setChecked(on);
        // The row handles the tap, so the switch must not also take it.
        flip.setClickable(false);
        row.addView(flip);
        row.setOnClickListener(view -> changed.accept(!flip.isChecked()));
        return row;
    }

    /** A switch that cannot be flipped now. The words under its name have to say why. */
    View fixedToggle(String title, String why, boolean on) {
        LinearLayout row = (LinearLayout) toggle(title, why, on, flipped -> { });
        row.setOnClickListener(null);
        row.setClickable(false);
        row.setEnabled(false);
        row.setForeground(null);
        row.getChildAt(1).setAlpha(GREYED);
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
        row.setPadding(px(16), px(12), px(16), px(12));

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
        row.setPadding(px(16), px(12), px(16), px(12));
        row.setMinimumHeight(px(56));

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(title, 16, android.R.attr.textColorPrimary));
        if (summary != null && !summary.isEmpty()) {
            words.addView(text(summary, 13, android.R.attr.textColorSecondary));
        }
        row.addView(words, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // In front, because behind the row is its card (see groupIntoCards).
        row.setForeground(context.getDrawable(ripple(android.R.attr.selectableItemBackground)));
        return row;
    }

    int ripple(int attribute) {
        TypedValue found = new TypedValue();
        context.getTheme().resolveAttribute(attribute, found, true);
        return found.resourceId;
    }

    /**
     * Gives every run of rows between two headings one card, cut into a slice for each row: round
     * corners at the top of the first and the bottom of the last, and a hair of space between.
     */
    void groupIntoCards(LinearLayout page) {
        page.setPadding(px(16), 0, px(16), px(24));
        for (int i = 0; i < page.getChildCount(); i++) {
            View row = page.getChildAt(i);
            if (row.getTag() == NOT_A_ROW) {
                continue;
            }
            float top = isRow(page, i - 1) ? px(INNER_DP) : px(CARD_DP);
            float bottom = isRow(page, i + 1) ? px(INNER_DP) : px(CARD_DP);
            GradientDrawable slice = new GradientDrawable();
            slice.setColor(context.getColor(R.color.card));
            slice.setCornerRadii(new float[] {top, top, top, top, bottom, bottom, bottom, bottom});
            row.setBackground(slice);
            row.setClipToOutline(true); // Keeps the ripple of a press inside the corners.
            if (isRow(page, i + 1)) {
                LinearLayout.LayoutParams place = (LinearLayout.LayoutParams) row.getLayoutParams();
                place.bottomMargin = px(2);
                row.setLayoutParams(place);
            }
        }
    }

    private static boolean isRow(LinearLayout page, int index) {
        return index >= 0 && index < page.getChildCount()
                && page.getChildAt(index).getTag() != NOT_A_ROW;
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
