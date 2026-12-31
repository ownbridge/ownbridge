// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * What the owner did with a line of the Summary, with Undo beside it. It stands under a card, or alone where the card
 * was, and then the name of the line is in front. That name comes from others, so it has a view of its own.
 */
final class ActedStrip extends LinearLayout {
    private final TextView name;
    private final TextView what;
    private final Button undo;

    ActedStrip(Context context) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        name = text(R.color.text);
        addView(name, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        what = text(R.color.hint);
        addView(what);
        undo = new Button(context, null, android.R.attr.borderlessButtonStyle);
        undo.setText(R.string.summary_undo);
        undo.setTextColor(context.getColor(R.color.text));
        CoveredTaps.guard(undo);
        addView(undo);
    }

    /** @param whose the name of the line between quotes, or empty if its card says that already */
    void show(String whose, String done, Runnable pressed) {
        name.setText(whose);
        what.setText(done);
        undo.setContentDescription(whose.isEmpty() ? getContext().getString(R.string.summary_undo_what, done)
                : getContext().getString(R.string.summary_undo_whose, done, whose));
        undo.setOnClickListener(view -> pressed.run());
    }

    private TextView text(int colour) {
        TextView view = new TextView(getContext());
        view.setTextSize(14);
        view.setTextColor(getContext().getColor(colour));
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setPaddingRelative(0, 0, Math.round(8 * getResources().getDisplayMetrics().density), 0);
        return view;
    }
}
