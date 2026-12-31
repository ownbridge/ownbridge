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
 * One line of the Summary: the icon of its app, the name with the time beside it, the newest words, and Done. Opened
 * out it also has its other buttons. The lines of one part stand together as one card, so each draws its slice of
 * that. It only shows. {@link SummaryActivity} says what.
 *
 * <p>The words of others stand in views of their own, between quotes, so they cannot pass for ours. The buttons are
 * drawings in our own ink, because colour is only for status.
 */
final class SummaryCard extends FrameLayout {
    private static final int CORNER_DP = 16;
    /** From here on the time no longer fits beside the name, so it goes under it. */
    private static final float LARGE_TEXT = 1.3f;
    /** So does a longer one, such as that of a reminder from yesterday, or there would be no room for the name. */
    private static final int LONGEST_BESIDE = 22;

    final ImageButton done;
    final ImageButton open;
    final ImageButton later;
    final ImageButton quiet;
    final ImageButton more;
    /** What answers a tap that is on none of the buttons. */
    final LinearLayout card;
    /** What was done with it during this visit. */
    final ActedStrip acted;
    private final ImageView icon;
    private final LinearLayout nameLine;
    private final TextView name;
    private final TextView about;
    private final TextView words;
    private final TextView note;
    private final LinearLayout tools;

    SummaryCard(Context context, SettingsRows rows) {
        super(context);
        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipToOutline(true); // Keeps the ripple of a press inside the corners.
        card.setForeground(context.getDrawable(rows.ripple(android.R.attr.selectableItemBackground)));
        addView(card);

        LinearLayout head = new LinearLayout(context);
        icon = new ImageView(context);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(px(26), px(26));
        place.setMargins(0, px(11), 0, 0);
        place.setMarginStart(px(12));
        place.setMarginEnd(px(10));
        head.addView(icon, place);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPaddingRelative(0, px(9), px(4), px(9));
        name = text(14, R.color.text, 1);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        about = text(12, R.color.hint, 1);
        nameLine = new LinearLayout(context);
        nameLine.addView(name);
        nameLine.addView(about);
        column.addView(nameLine, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        words = text(13, R.color.text, 1);
        note = text(12, R.color.hint, 2);
        column.addView(words);
        column.addView(note);
        head.addView(column, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        done = button(head, rows);
        card.addView(head);

        tools = new LinearLayout(context);
        tools.setGravity(Gravity.END);
        open = button(tools, rows);
        later = button(tools, rows);
        quiet = button(tools, rows);
        more = button(tools, rows);
        card.addView(tools);
        acted = new ActedStrip(context);
        acted.setPaddingRelative(px(48), 0, px(4), 0);
        card.addView(acted);
        for (View each : new View[] {card, open, done, later, quiet, more}) {
            CoveredTaps.guard(each);
        }
    }

    static boolean isLargeText(Context context) {
        return context.getResources().getConfiguration().fontScale >= LARGE_TEXT;
    }

    /** Beside the name, the name gets shorter if both do not fit: only that has weight, and there is no room left over. */
    private void putTime(boolean under) {
        nameLine.setOrientation(under ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        name.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, under ? 0 : 1));
        about.setMaxLines(under ? 2 : 1);
        about.setPaddingRelative(under ? 0 : px(6), 0, 0, 0);
    }

    /**
     * A slice of the card on which the lines of a part stand together.
     *
     * @param first it has the round corners at the top
     * @param last it has those at the bottom
     */
    static GradientDrawable slice(Context context, boolean first, boolean last) {
        float round = CORNER_DP * context.getResources().getDisplayMetrics().density;
        float top = first ? round : 0;
        float bottom = last ? round : 0;
        GradientDrawable ground = new GradientDrawable();
        ground.setColor(context.getColor(R.color.card));
        ground.setCornerRadii(new float[] {top, top, top, top, bottom, bottom, bottom, bottom});
        return ground;
    }

    /**
     * @param app read out for the drawing, because nothing else may say which app it is
     * @param mostLines of the newest words
     */
    void show(Drawable drawing, String app, String title, String when, CharSequence newest, int mostLines, String more) {
        icon.setImageDrawable(drawing);
        icon.setVisibility(drawing == null ? INVISIBLE : VISIBLE);
        icon.setContentDescription(app.equals(title) ? null : app); // Or it is read out twice.
        name.setText(title);
        about.setText(when);
        putTime(isLargeText(getContext()) || when.length() > LONGEST_BESIDE);
        words.setMaxLines(mostLines);
        fill(words, newest);
        fill(note, more);
    }

    void showTools(boolean on) {
        tools.setVisibility(on ? VISIBLE : GONE);
    }

    /** What a button is now, or that it is not there. The words are for a long press and for a screen reader. */
    static void show(ImageButton button, int drawing, String what, Runnable pressed) {
        button.setVisibility(pressed == null ? GONE : VISIBLE);
        button.setImageResource(drawing);
        button.setContentDescription(what);
        button.setTooltipText(what);
        button.setOnClickListener(pressed == null ? null : view -> pressed.run());
    }

    private static void fill(TextView view, CharSequence text) {
        view.setText(text);
        view.setVisibility(text.length() == 0 ? GONE : VISIBLE);
    }

    private ImageButton button(LinearLayout line, SettingsRows rows) {
        ImageButton button = new ImageButton(getContext());
        button.setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackgroundBorderless));
        line.addView(button, new LinearLayout.LayoutParams(px(48), px(48)));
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
