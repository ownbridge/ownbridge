// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The name of a part of the Summary, with how many lines there are. A tap folds it, and the arrow in front says how it is now. */
final class SummaryHeading extends LinearLayout {
    /** Puts away all that is new in this part. */
    final ImageButton done;
    private final ImageView arrow;
    private final TextView name;
    private final TextView count;
    private final TextView note;

    SummaryHeading(Context context, SettingsRows rows) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(px(40));
        setPaddingRelative(px(12), 0, px(8), 0); // The tick stands right above those of the lines.
        setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackground));
        setAccessibilityHeading(true);
        arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_fold);
        LayoutParams place = new LayoutParams(px(16), px(16));
        place.setMarginEnd(px(6));
        addView(arrow, place);
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(VERTICAL);
        words.setPaddingRelative(0, px(6), px(8), px(6));
        LinearLayout first = new LinearLayout(context);
        name = text(R.color.text);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        count = text(R.color.hint);
        count.setPaddingRelative(px(6), 0, 0, 0);
        first.addView(name);
        first.addView(count);
        note = text(R.color.hint);
        words.addView(first);
        words.addView(note);
        addView(words, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        done = new ImageButton(context);
        done.setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackgroundBorderless));
        CoveredTaps.guard(done);
        addView(done, new LayoutParams(px(48), px(40)));
    }

    /**
     * @param lines how many there are, or empty
     * @param saysLines the same for a screen reader
     * @param about more to say under it, or empty
     * @param canBeFolded whether there is something to fold. Otherwise there is no arrow
     * @param pressed what a tap does
     */
    void show(String title, String lines, String saysLines, String about, boolean canBeFolded, boolean folded,
            Runnable pressed) {
        name.setText(title);
        count.setText(lines);
        count.setContentDescription(saysLines);
        note.setText(about);
        note.setVisibility(about.isEmpty() ? GONE : VISIBLE);
        arrow.setVisibility(canBeFolded ? VISIBLE : INVISIBLE);
        arrow.setRotation(!folded ? 0 : getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 90 : -90);
        setStateDescription(!canBeFolded ? null : getContext().getString(folded ? R.string.summary_line_shut
                : R.string.summary_line_open));
        setOnClickListener(view -> pressed.run());
    }

    private TextView text(int colour) {
        TextView view = new TextView(getContext());
        view.setTextSize(13);
        view.setTextColor(getContext().getColor(colour));
        return view;
    }

    private int px(int dips) {
        return Math.round(dips * getResources().getDisplayMetrics().density);
    }
}
