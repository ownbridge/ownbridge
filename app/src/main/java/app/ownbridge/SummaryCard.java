// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One line of the Summary as a card: a small word on top that says which app and when, with the buttons beside it,
 * then the name, the newest words, and how many there are. It only shows. {@link SummaryActivity} says what.
 *
 * <p>The words of others stand in views of their own, between quotes, so they cannot pass for ours. The buttons are
 * drawings in our own ink, because colour is only for status.
 */
final class SummaryCard extends FrameLayout {
    private static final int CORNER_DP = 20;

    final ImageButton open;
    final ImageButton done;
    final ImageButton more;
    /** What answers a tap that is on none of the buttons. */
    final LinearLayout card;
    /** What was done with it during this visit. */
    final ActedStrip acted;
    private final ImageView icon;
    private final TextView tag;
    private final TextView name;
    private final TextView from;
    private final TextView words;
    private final TextView counts;

    SummaryCard(Context context, SettingsRows rows) {
        super(context);
        setPaddingRelative(px(16), px(4), px(16), px(4));
        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPaddingRelative(px(16), px(4), px(4), px(14));
        card.setBackground(ground(context));
        card.setClipToOutline(true); // Keeps the ripple of a press inside the corners.
        card.setForeground(context.getDrawable(rows.ripple(android.R.attr.selectableItemBackground)));
        addView(card);

        LinearLayout top = new LinearLayout(context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        icon = new ImageView(context);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(px(20), px(20));
        place.setMarginEnd(px(8));
        top.addView(icon, place);
        tag = text(12, R.color.hint, 1);
        top.addView(tag, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        open = button(top, rows);
        done = button(top, rows);
        more = button(top, rows);
        card.addView(top);

        name = text(16, R.color.text, 2);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        from = text(14, R.color.text, 1);
        words = text(14, R.color.text, 2);
        counts = text(12, R.color.hint, 2);
        for (TextView each : new TextView[] {name, from, words, counts}) {
            each.setPaddingRelative(0, px(2), px(12), 0);
            card.addView(each);
        }
        acted = new ActedStrip(context);
        card.addView(acted);
        for (View each : new View[] {card, open, done, more}) {
            CoveredTaps.guard(each);
        }
    }

    /** What every card stands on. */
    static GradientDrawable ground(Context context) {
        GradientDrawable ground = new GradientDrawable();
        ground.setColor(context.getColor(R.color.card));
        ground.setCornerRadius(CORNER_DP * context.getResources().getDisplayMetrics().density);
        return ground;
    }

    /** Words that are empty take no room. */
    void show(Drawable drawing, String about, String title, String sender, String newest, String howMany) {
        icon.setImageDrawable(drawing);
        icon.setVisibility(drawing == null ? GONE : VISIBLE);
        fill(tag, about);
        fill(name, title);
        fill(from, sender);
        fill(words, newest);
        fill(counts, howMany);
    }

    /** What a button is now, or that it is not there. The words are for a long press and for a screen reader. */
    static void show(ImageButton button, int drawing, String what, Runnable pressed) {
        button.setVisibility(pressed == null ? GONE : VISIBLE);
        button.setImageResource(drawing);
        button.setContentDescription(what);
        button.setTooltipText(what);
        button.setOnClickListener(pressed == null ? null : view -> pressed.run());
    }

    private static void fill(TextView view, String text) {
        view.setText(text);
        view.setVisibility(text.isEmpty() ? GONE : VISIBLE);
    }

    private ImageButton button(LinearLayout top, SettingsRows rows) {
        ImageButton button = new ImageButton(getContext());
        button.setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackgroundBorderless));
        top.addView(button, new LinearLayout.LayoutParams(px(48), px(48)));
        return button;
    }

    private TextView text(int size, int colour, int mostLines) {
        TextView view = new TextView(getContext());
        view.setTextSize(size);
        view.setTextColor(getContext().getColor(colour));
        view.setMaxLines(mostLines);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private int px(int dips) {
        return Math.round(dips * getResources().getDisplayMetrics().density);
    }
}
