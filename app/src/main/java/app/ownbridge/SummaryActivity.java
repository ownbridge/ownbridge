// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.style.QuoteSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Summary's page, opened from its icon above the pinned apps: what came in, one line for each chat and for each
 * app, the important things first. A tap on a line opens it out, with every message that is kept, in full.
 * {@link SummaryLines} says what stands where.
 *
 * <p>It shows strangers' words, so nobody can take a picture of this page and it is not seen among the recent apps.
 * Those words stand between quotes in lines of their own, as plain text, so they cannot pass for ours. An empty page
 * must never look like good news when nobody can tell, so whatever is wrong is said at the top.
 */
public final class SummaryActivity extends LookedActivity {
    private static final long NO_ANSWER_AFTER_MS = 5_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> appNames = new HashMap<>();
    /** The lines that are opened out, by their key. */
    private final Set<Long> opened = new HashSet<>();
    private boolean seenIsOpen;

    private SettingsRows rows;
    private LinearLayout top;
    private LinearLayout bottom;
    private final Rows list = new Rows();
    /** Null until there was an answer. */
    private GuardianLog.SummaryLook look;
    private boolean unanswered;
    private final Runnable noAnswer = this::sayNoAnswer;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        rows = new SettingsRows(this);
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        ListView page = new ListView(this);
        page.setId(R.id.summary_content);
        page.setClipToPadding(false);
        page.setDivider(null);
        page.addHeaderView(top, null, false);
        page.addFooterView(bottom, null, false);
        page.setAdapter(list);
        page.setOnItemClickListener((parent, view, position, id) -> {
            Object tapped = parent.getItemAtPosition(position);
            if (tapped instanceof Row) {
                tap((Row) tapped);
            }
        });
        setContentView(page);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        bottom.addView(rows.action(R.string.guardian_log_refresh, "", this::refresh));
        bottom.addView(rows.action(R.string.lists, getString(R.string.lists_summary),
                () -> startActivity(new Intent(this, GuardianListsActivity.class))));
        bottom.addView(rows.action(R.string.your_widgets, getString(R.string.your_widgets_summary),
                () -> HomeActivity.showDrawer(this, Drawer.SUMMARY)));
        bottom.addView(rows.action(R.string.summary_erase, getString(R.string.summary_erase_summary),
                this::confirmErase));
        rows.groupIntoCards(bottom);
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
        GuardianLog.lookAtSummary(this, found -> main.post(() -> {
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

    private void confirmErase() {
        CoveredTaps.guard(new AlertDialog.Builder(this)
                .setTitle(R.string.summary_erase_title)
                .setMessage(R.string.summary_erase_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.storage_erase_button, (dialog, which) ->
                        GuardianLog.eraseSummary(this, GuardianLogActivity.told(this, this::refresh)))
                .show());
    }

    // ---- The top of the page --------------------------------------------------------------

    private void render() {
        top.removeAllViews();
        top.addView(rows.withHelp(rows.title(R.string.summary, this::finish),
                () -> HelpActivity.open(this, HelpActivity.Subject.SUMMARY)));
        top.addView(rows.note(getString(R.string.summary_intro)));
        GuardianState.Status guardian = Guardian.status(this);
        News news = InfoStrip.newsNow(this, guardian);
        if (guardian == GuardianState.Status.NOT_SET_UP || guardian == GuardianState.Status.SWITCHED_OFF) {
            top.addView(rows.action(R.string.summary_no_access, getString(R.string.summary_no_access_summary),
                    () -> startActivity(new Intent(this, GuardianActivity.class))));
        } else if (news == News.LISTS_LOST) {
            top.addView(rows.action(R.string.lists_lost, getString(R.string.news_lists_lost),
                    () -> startActivity(new Intent(this, GuardianListsActivity.class))));
        } else if (news.isTrouble()) {
            top.addView(rows.action(R.string.summary_not_all, getString(InfoStrip.wordsFor(news)),
                    () -> startActivity(new Intent(this, InfoStrip.pageFor(news)))));
        }
        boolean allKnown = guardian == GuardianState.Status.AWAKE && !news.isTrouble() && !unanswered;
        if (unanswered) {
            top.addView(rows.note(getString(R.string.summary_no_answer)));
        }
        if (look != null) {
            allKnown &= look.trouble.isEmpty() && !look.mayMissSome;
            if (!look.trouble.isEmpty()) {
                top.addView(rows.note(getString(R.string.summary_trouble, look.trouble)));
            }
            if (look.damagedPages > 0) {
                top.addView(rows.note(getString(R.string.summary_damaged, look.damagedPages)));
            }
            if (look.over > 0) {
                top.addView(rows.note(getString(R.string.summary_over, look.over)));
            }
            if (look.lines.waiting() == 0) {
                top.addView(rows.note(getString(allKnown ? R.string.summary_nothing_new
                        : R.string.summary_nothing_known)));
            }
        }
        rows.groupIntoCards(top);
        list.show(look == null ? SummaryLines.none() : look.lines);
    }

    // ---- The list ------------------------------------------------------------------------

    /** One row on the page: a heading, a chat, or a message in a chat that is opened out. */
    private static final class Row {
        String heading;
        String note = "";
        boolean foldsSeen;
        SummaryLines.Line line;
        SummaryItem message;

        static Row heading(String words, String note) {
            Row row = new Row();
            row.heading = words;
            row.note = note;
            return row;
        }

        static Row of(SummaryLines.Line line, SummaryItem message) {
            Row row = new Row();
            row.line = line;
            row.message = message;
            return row;
        }

        boolean canBeTapped() {
            return foldsSeen || line != null && message == null;
        }
    }

    private void tap(Row row) {
        if (row.foldsSeen) {
            seenIsOpen = !seenIsOpen;
        } else if (row.canBeTapped() && !opened.remove(row.line.key)) {
            opened.add(row.line.key);
        }
        list.show(look.lines);
    }

    private final class Rows extends BaseAdapter {
        private List<Row> shown = new ArrayList<>();

        void show(SummaryLines lines) {
            shown = new ArrayList<>();
            if (look != null) {
                boolean nothingToSay = !lines.forYou.isEmpty() || !look.listsKnown;
                shown.add(Row.heading(getString(R.string.summary_for_you), nothingToSay ? ""
                        : getString(look.listsChosen ? R.string.summary_for_you_none
                                : R.string.summary_for_you_not_chosen)));
                lines.forYou.forEach(this::add);
                group(R.string.summary_people, "", lines.peopleAndApps);
                group(R.string.summary_rest, getString(R.string.summary_rest_note), lines.theRest);
            }
            if (!lines.seen.isEmpty()) {
                Row fold = Row.heading(getString(R.string.summary_seen, lines.seen.size()),
                        getString(seenIsOpen ? R.string.summary_seen_close : R.string.summary_seen_open));
                fold.foldsSeen = true;
                shown.add(fold);
                if (seenIsOpen) {
                    lines.seen.forEach(this::add);
                }
            }
            notifyDataSetChanged();
        }

        private void group(int name, String note, List<SummaryLines.Line> lines) {
            if (!lines.isEmpty()) {
                shown.add(Row.heading(getString(name), note));
                lines.forEach(this::add);
            }
        }

        private void add(SummaryLines.Line line) {
            shown.add(Row.of(line, null));
            if (opened.contains(line.key)) {
                line.messages.forEach(each -> shown.add(Row.of(line, each)));
            }
        }

        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Row getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return shown.get(position).canBeTapped();
        }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            LinearLayout view = reused != null ? (LinearLayout) reused : makeRow();
            Row row = shown.get(position);
            view.setStateDescription(null);
            if (row.heading != null) {
                fill(view, 32, row.heading, row.note, "", "", Integer.MAX_VALUE);
                ((TextView) view.getChildAt(0)).setTextSize(18); // Or it looks like one more chat.
            } else if (row.message == null) {
                showLine(view, row.line);
            } else {
                showMessage(view, row.line, row.message);
            }
            return view;
        }

        private void showLine(LinearLayout view, SummaryLines.Line line) {
            boolean open = opened.contains(line.key);
            String app = quoted(nameOf(line.app));
            String name = line.isChat() && !line.who.isEmpty()
                    ? getString(R.string.log_line, app, quoted(line.who)) : app;
            StringBuilder about = new StringBuilder(when(line.front()));
            if (line.fresh > 0) {
                about.append(" · ").append(getString(R.string.summary_new, line.fresh));
            }
            if (line.messages.size() > 1) {
                about.append(" · ").append(getString(R.string.summary_messages, line.messages.size()));
            }
            SummaryItem front = line.front();
            if (!open) {
                about.append(special(front, false));
            }
            fill(view, 32, name, about.toString(), open ? "" : from(line, front),
                    open ? "" : quoted(front.text), 2);
            view.setStateDescription(getString(open ? R.string.summary_line_open : R.string.summary_line_shut));
        }

        private void showMessage(LinearLayout view, SummaryLines.Line line, SummaryItem message) {
            fill(view, 48, "", when(message) + special(message, true), from(line, message), quoted(message.text),
                    Integer.MAX_VALUE);
            // A stripe beside every line, because in a long message both quotes can be off the screen.
            float dp = getResources().getDisplayMetrics().density;
            TextView words = (TextView) view.getChildAt(3);
            SpannableString striped = new SpannableString(words.getText());
            striped.setSpan(new QuoteSpan(getColor(R.color.hint), Math.round(2 * dp), Math.round(10 * dp)), 0,
                    striped.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            words.setText(striped);
        }

        /** Who wrote it, in a group, or the title that an app gave it. */
        private String from(SummaryLines.Line line, SummaryItem item) {
            return quoted(line.isChat() ? item.sender : item.who);
        }

        /** Our own words about it, but for the time. */
        private String special(SummaryItem item, boolean inFull) {
            StringBuilder about = new StringBuilder();
            if (inFull && item.seen && !item.own) {
                about.append(" · ").append(getString(R.string.summary_is_seen));
            }
            if (item.own) {
                about.append(" · ").append(getString(R.string.log_sent_by_you));
            }
            if (inFull && item.cut) {
                about.append(" · ").append(getString(R.string.summary_cut));
            }
            if (item.withheld != LogEntry.Withheld.NOTHING) {
                about.append(" · ").append(getString(GuardianLogActivity.wordFor(item.withheld)));
            }
            return about.toString();
        }

        private String when(SummaryItem item) {
            return DateUtils.formatDateTime(SummaryActivity.this, item.sent, DateUtils.FORMAT_SHOW_DATE
                    | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL);
        }

        private String nameOf(String app) {
            return appNames.computeIfAbsent(app, each -> GuardianLogActivity.nameOf(getPackageManager(), each));
        }

        /** Between quotes that the words themselves cannot end. */
        private String quoted(String words) {
            return words.isEmpty() ? "" : getString(R.string.log_quoted, OneLine.inQuotes(words));
        }

        private void fill(LinearLayout view, int startDp, String name, String about, String from, String words,
                int mostLines) {
            float dp = getResources().getDisplayMetrics().density;
            view.setPaddingRelative(Math.round(startDp * dp), Math.round(10 * dp), Math.round(32 * dp),
                    Math.round(10 * dp));
            String[] all = {name, about, from, words};
            for (int i = 0; i < all.length; i++) {
                TextView part = (TextView) view.getChildAt(i);
                part.setText(all[i]);
                part.setVisibility(all[i].isEmpty() ? View.GONE : View.VISIBLE);
            }
            ((TextView) view.getChildAt(0)).setTextSize(14);
            ((TextView) view.getChildAt(3)).setMaxLines(mostLines);
        }

        private LinearLayout makeRow() {
            LinearLayout row = new LinearLayout(SummaryActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < 4; i++) {
                TextView part = new TextView(SummaryActivity.this);
                part.setTextSize(i == 1 ? 12 : i == 3 ? 15 : 14);
                part.setTextColor(getColor(i == 1 ? R.color.hint : R.color.text));
                if (i == 0) {
                    part.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                }
                if (i == 3) {
                    part.setEllipsize(TextUtils.TruncateAt.END);
                }
                row.addView(part);
            }
            return row;
        }
    }
}
