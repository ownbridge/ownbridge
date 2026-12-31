// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * What the three dots on a line of the Summary open: the owner's two lists, for all that this line can be put on them
 * for, and what is needed less often. Where something is on a list now, that button is filled, and a tap takes it off.
 */
final class LineMenu {
    /** Puts something on a list, or takes it off. */
    interface Chosen {
        void put(OwnerLists.Entry entry, OwnerLists.Verdict place);
    }

    private final Context page;
    private final ListQuestions questions;
    private final LinearLayout lines;
    private boolean hasAChat;

    LineMenu(Context page, ListQuestions questions) {
        this.page = page;
        this.questions = questions;
        lines = new LinearLayout(page);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setPadding(0, px(4), 0, 0);
    }

    /** The lists for one thing: its name with a button for each list that it may be on. */
    void addLists(String name, OwnerLists.Entry entry, OwnerLists lists, Chosen chosen) {
        LinearLayout row = new LinearLayout(page);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPaddingRelative(px(24), px(8), px(24), px(4));
        TextView words = text(name, 14);
        words.setTextColor(page.getColor(R.color.hint));
        row.addView(words);
        LinearLayout both = new LinearLayout(page);
        both.setOrientation(SummaryCard.isLargeText(page) ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        OwnerLists.Verdict now = lists.of(entry);
        addList(both, R.string.lists_white, name, OwnerLists.Verdict.WHITE, now, entry, chosen);
        if (entry.mayBeBlack()) {
            addList(both, R.string.lists_black, name, OwnerLists.Verdict.BLACK, now, entry, chosen);
        } else {
            hasAChat = true;
        }
        row.addView(both);
        lines.addView(row);
    }

    private void addList(LinearLayout both, int word, String name, OwnerLists.Verdict which, OwnerLists.Verdict now,
            OwnerLists.Entry entry, Chosen chosen) {
        boolean on = which == now;
        Button button = new Button(page, null, android.R.attr.borderlessButtonStyle);
        button.setText(word);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(page.getColor(on ? R.color.art_ground : R.color.text));
        GradientDrawable ground = new GradientDrawable();
        ground.setCornerRadius(px(24));
        ground.setColor(page.getColor(on ? R.color.text : android.R.color.transparent));
        ground.setStroke(px(1), page.getColor(R.color.faint_line));
        button.setBackground(ground);
        button.setPadding(px(16), 0, px(16), 0);
        button.setSelected(on);
        button.setContentDescription(page.getString(R.string.log_line, page.getString(word), name));
        button.setStateDescription(page.getString(on ? R.string.lists_on_it : R.string.lists_not_on_it));
        button.setOnClickListener(view -> {
            questions.close();
            chosen.put(entry, on ? OwnerLists.Verdict.NEITHER : which);
        });
        CoveredTaps.guard(button);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        place.setMarginEnd(px(8));
        both.addView(button, place);
    }

    /** A line of words that does something. */
    void add(String words, Runnable action) {
        TextView line = text(words, 16);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinHeight(px(52));
        line.setPaddingRelative(px(24), px(6), px(24), px(6));
        line.setBackgroundResource(R.drawable.place_press);
        line.setOnClickListener(view -> {
            questions.close();
            action.run();
        });
        CoveredTaps.guard(line);
        lines.addView(line);
    }

    /** @param title the name of the line. Can be a stranger's words, so it comes between quotes */
    void show(String title) {
        if (hasAChat) {
            TextView why = text(page.getString(R.string.lists_chat_only_white), 12);
            why.setTextColor(page.getColor(R.color.hint));
            why.setPaddingRelative(px(24), 0, px(24), px(8));
            lines.addView(why, 1);
        }
        ScrollView all = new ScrollView(page);
        all.addView(lines);
        questions.ask(new AlertDialog.Builder(page)
                .setTitle(title)
                .setView(all)
                .setNegativeButton(android.R.string.cancel, null));
    }

    private TextView text(String words, int size) {
        TextView view = new TextView(page);
        view.setText(words);
        view.setTextSize(size);
        view.setTextColor(page.getColor(R.color.text));
        return view;
    }

    private int px(int dips) {
        return Math.round(dips * page.getResources().getDisplayMetrics().density);
    }
}
