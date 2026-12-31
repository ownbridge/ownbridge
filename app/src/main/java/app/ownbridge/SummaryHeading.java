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

/** The name of a part of the Summary. A tap folds it, and the arrow in front says how it is now. */
final class SummaryHeading extends LinearLayout {
    /** Puts away all that is new in this part. */
    final ImageButton done;
    private final ImageView arrow;
    private final TextView name;
    private final TextView note;

    SummaryHeading(Context context, SettingsRows rows) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        // The button stands above the three dots of the cards below it, and not above their Done.
        setPaddingRelative(px(8), 0, px(20), 0);
        setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackground));
        setAccessibilityHeading(true);
        arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_fold);
        LayoutParams place = new LayoutParams(px(20), px(20));
        place.setMarginEnd(px(4));
        addView(arrow, place);
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(VERTICAL);
        words.setPaddingRelative(0, px(10), px(12), px(10));
        name = text(18, R.color.text);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        note = text(12, R.color.hint);
        words.addView(name);
        words.addView(note);
        addView(words, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        done = new ImageButton(context);
        done.setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackgroundBorderless));
        CoveredTaps.guard(done);
        addView(done, new LayoutParams(px(48), px(48)));
    }

    /** @param pressed what a tap does, or null if there is nothing to fold */
    void show(String title, String about, boolean folded, Runnable pressed) {
        name.setText(title);
        note.setText(about);
        note.setVisibility(about.isEmpty() ? GONE : VISIBLE);
        arrow.setVisibility(pressed == null ? INVISIBLE : VISIBLE);
        arrow.setRotation(!folded ? 0 : getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 90 : -90);
        setStateDescription(pressed == null ? null : getContext().getString(folded ? R.string.summary_line_shut
                : R.string.summary_line_open));
        setOnClickListener(pressed == null ? null : view -> pressed.run());
        setClickable(pressed != null);
    }

    private TextView text(int size, int colour) {
        TextView view = new TextView(getContext());
        view.setTextSize(size);
        view.setTextColor(getContext().getColor(colour));
        return view;
    }

    private int px(int dips) {
        return Math.round(dips * getResources().getDisplayMetrics().density);
    }
}
