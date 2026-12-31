// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.QuoteSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Summary's page, opened from its icon above the pinned apps: what came in, one line for each chat and for each
 * app, the important things first. A tap on a line opens it out, with every message that is kept, in full. Its buttons
 * open the chat or the app, put the line away, and offer more. {@link SummaryLines} says what stands where.
 *
 * <p>Done, Open and Remind me later only touch the messages that were on the page, by their marks. One that comes in at that moment
 * stays new.
 *
 * <p>It shows strangers' words, so nobody can take a picture of this page and it is not seen among the recent apps.
 * Those words stand between quotes in lines of their own, as plain text, so they cannot pass for ours. An empty page
 * must never look like good news when nobody can tell, so whatever is wrong is said at the top.
 */
public final class SummaryActivity extends LookedActivity {
    private static final long NO_ANSWER_AFTER_MS = 5_000;
    /** What the owner can choose for a reminder. The last is {@link SummaryBook#MOST_HOURS}. */
    private static final int[] HOURS = {1, 4, SummaryBook.MOST_HOURS};
    /** After the lines moved, a second tap can land on another line, which nobody has read. */
    private static final long NO_TAPS_AFTER_MOVE_MS = 500;
    /** What was opened counts as seen if this page left the screen so soon after the tap. */
    private static final long OPENS_WITHIN_MS = 5_000;
    static final String AT_LATER = "at.later";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> appNames = new HashMap<>();
    /** The lines that are opened out, by their key. */
    private final Set<Long> opened = new HashSet<>();
    private boolean seenIsOpen;

    private SettingsRows rows;
    private LinearLayout top;
    private LinearLayout bottom;
    private LinearLayout undoBar;
    private ListView page;
    /** The owner came for what is in Later, and has not seen it yet. */
    private boolean goToLater;
    private final Rows list = new Rows();
    private final SummaryOpener opener = new SummaryOpener(this);
    final ListQuestions questions = new ListQuestions(this,
            app -> OneLine.inQuotes(nameOf(app)), this::refresh);
    private final ExecutorService drawer = Executors.newSingleThreadExecutor();
    private Map<String, Drawable> icons = Collections.emptyMap();
    /** When the lines last changed under the owner's finger. */
    long movedAt = -NO_TAPS_AFTER_MOVE_MS;
    /** What was just opened, and when, until it is known whether that worked. */
    private List<Long> opening = Collections.emptyList();
    private long openedAt;
    /** Says again when the last reminder comes, once Android has the owner's answer about notifications. */
    private Runnable sayReminder;
    /** Null until there was an answer. */
    private GuardianLog.SummaryLook look;
    private boolean unanswered;
    /** How clearing stood when the page was last drawn. */
    private String clearingDrawn = "";
    private final Runnable lookAtClearing = this::followClearing;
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
        page = new ListView(this);
        page.setId(R.id.summary_content);
        page.setClipToPadding(false);
        page.setDivider(null);
        page.addHeaderView(top, null, false);
        page.addFooterView(bottom, null, false);
        page.setItemsCanFocus(true); // The rows answer a press themselves, because they have buttons in them.
        page.setAdapter(list);
        undoBar = new LinearLayout(this);
        undoBar.setId(R.id.summary_undo);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setPaddingRelative(px(32), px(4), px(16), px(4));
        undoBar.setBackgroundColor(getColor(R.color.card));
        undoBar.setVisibility(View.GONE);
        LinearLayout whole = new LinearLayout(this);
        whole.setOrientation(LinearLayout.VERTICAL);
        whole.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        whole.addView(undoBar);
        setContentView(whole);
        whole.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        bottom.addView(rows.action(R.string.guardian_log_refresh, "", this::refresh));
        bottom.addView(rows.action(R.string.lists, getString(R.string.lists_summary),
                () -> startActivity(new Intent(this, GuardianListsActivity.class))));
        bottom.addView(rows.action(R.string.clearing, getString(R.string.clearing_summary),
                () -> startActivity(new Intent(this, ClearingActivity.class))));
        bottom.addView(rows.action(R.string.your_widgets, getString(R.string.your_widgets_summary),
                () -> HomeActivity.showDrawer(this, Drawer.SUMMARY)));
        bottom.addView(rows.action(R.string.summary_erase, getString(R.string.summary_erase_summary),
                this::confirmErase));
        rows.groupIntoCards(bottom);
        goToLater = state == null && getIntent().getBooleanExtra(AT_LATER, false);
        render();
    }

    /** Opens the page at the part with what comes back later. */
    static void openAtLater(Activity from) {
        from.startActivity(new Intent(from, SummaryActivity.class).putExtra(AT_LATER, true));
    }

    @Override
    protected void onResume() {
        super.onResume();
        GuardianLog.remindersAreRead(this, () -> { });
        GuardianLog.whenReminderIsDue(() -> main.post(this::refreshIfThere));
        refresh();
        followClearing();
    }

    /** It can pause or go on while the owner is looking, and the top of the page says how it is. */
    private void followClearing() {
        if (!ClearingActivity.standing(this).equals(clearingDrawn)) {
            movedAt = SystemClock.elapsedRealtime();
            render();
        }
        main.removeCallbacks(lookAtClearing);
        main.postDelayed(lookAtClearing, ClearingActivity.LOOK_AGAIN_MS);
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(lookAtClearing);
        GuardianLog.whenReminderIsDue(null);
        GuardianLog.remindersAreRead(this, () -> { }); // Also for one that came while the page was open.
        super.onPause();
    }

    private void refreshIfThere() {
        if (!isDestroyed()) {
            refresh();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        questions.forgetOwner(); // Also if an answer came after the page was left.
        opening = Collections.emptyList();
    }

    @Override
    protected void onStop() {
        questions.forgetOwner();
        sayWhatWasOpened();
        hideUndo();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(noAnswer);
        questions.close();
        drawer.shutdownNow();
        super.onDestroy();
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
                if (goToLater) {
                    goToLater = false;
                    int row = list.firstLater();
                    if (row >= 0) {
                        page.setSelection(page.getHeaderViewsCount() + row);
                        movedAt = SystemClock.elapsedRealtime(); // A tap was meant for what was there before.
                    }
                }
                drawIcons();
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

    /** Away from the main thread, and a little later than the words. */
    private void drawIcons() {
        Set<String> apps = new HashSet<>();
        for (List<SummaryLines.Line> each : look.lines.all()) {
            each.forEach(line -> apps.add(line.app));
        }
        if (icons.keySet().containsAll(apps)) {
            return;
        }
        drawer.execute(() -> {
            Map<String, Drawable> drawn = new HashMap<>();
            for (String app : apps) {
                try {
                    drawn.put(app, getPackageManager().getApplicationIcon(app));
                } catch (PackageManager.NameNotFoundException | RuntimeException none) {
                    drawn.put(app, null); // Then its line has a name only.
                }
            }
            main.post(() -> {
                icons = drawn;
                list.notifyDataSetChanged();
            });
        });
    }

    // ---- What the owner can do with a line ------------------------------------------------

    /** Whether the lines moved a moment ago, so that this tap may be meant for another one. */
    private boolean isTooSoon() {
        return SystemClock.elapsedRealtime() - movedAt < NO_TAPS_AFTER_MOVE_MS;
    }

    /** @param marks only of what was on the page, so that one that just came in stays new */
    private void putAway(List<Long> marks) {
        List<Long> gone = Collections.synchronizedList(new ArrayList<>());
        GuardianLog.putAway(this, marks, gone, GuardianLogActivity.told(this, () -> {
                    offerUndo(getResources().getQuantityString(R.plurals.summary_done_many, gone.size(),
                            gone.size()), gone, summary -> summary.notDone(gone));
                    refresh();
                }));
    }

    /** Asks when. Only what was on the page then is put in Later, whatever comes in meanwhile. */
    private void askWhen(SummaryLines.Line line) {
        List<Long> marks = line.atHand();
        long now = System.currentTimeMillis();
        List<String> words = new ArrayList<>();
        List<Integer> hours = new ArrayList<>();
        for (int each : HOURS) {
            if (line.staysFor(each, now)) {
                hours.add(each);
                words.add(getResources().getQuantityString(R.plurals.summary_in_hours, each, each,
                        clock(now + each * SummaryBook.HOUR_MS)));
            }
        }
        questions.ask(new AlertDialog.Builder(this)
                .setTitle(R.string.summary_remind_title)
                .setItems(words.toArray(new String[0]), (dialog, which) -> remind(marks,
                        System.currentTimeMillis() + hours.get(which) * SummaryBook.HOUR_MS))
                .setNegativeButton(android.R.string.cancel, null));
    }

    private void remind(List<Long> marks, long when) {
        List<Long> put = Collections.synchronizedList(new ArrayList<>());
        GuardianLog.changeSummary(this, summary -> put.addAll(summary.later(marks, when)),
                GuardianLogActivity.told(this, () -> {
                    Runnable say = () -> offerUndo(getString(OwnNotices.mayShow(this, OwnNotices.REMINDER_CHANNEL)
                            ? R.string.summary_reminder_set : R.string.summary_reminder_silent, clock(when)), put,
                            summary -> summary.notLater(put));
                    say.run();
                    refresh();
                    if (!put.isEmpty() && OwnNotices.mayAsk(this)) {
                        sayReminder = say;
                        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
                    }
                }));
    }

    @Override
    public void onRequestPermissionsResult(int number, String[] asked, int[] answers) {
        if (answers.length > 0) { // Otherwise the question was cut short.
            OwnNotices.answered(this, answers[0] == PackageManager.PERMISSION_GRANTED);
            GuardianLog.noticeSettingsChanged(this);
        }
        if (sayReminder != null) {
            sayReminder.run();
        }
    }

    private void takeBack(List<Long> marks) {
        change(summary -> summary.notDone(marks));
    }

    private void change(GuardianLog.SummaryChange change) {
        hideUndo();
        GuardianLog.changeSummary(this, change, GuardianLogActivity.told(this, this::refresh));
    }

    /**
     * Stays until the next Done or reminder, or until the page is left, so nobody has to be quick.
     *
     * @param marks of what was changed. If nothing was, there is nothing to undo
     */
    private void offerUndo(String words, List<Long> marks, GuardianLog.SummaryChange back) {
        if (marks.isEmpty()) {
            return; // The second tap of two. The bar of the first one stays.
        }
        hideUndo();
        TextView said = new TextView(this);
        said.setText(words);
        said.setTextSize(14);
        said.setTextColor(getColor(R.color.text));
        said.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        undoBar.addView(said, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button undo = new Button(this, null, android.R.attr.borderlessButtonStyle);
        undo.setText(R.string.summary_undo);
        undo.setTextColor(getColor(R.color.text));
        undo.setOnClickListener(view -> change(back));
        undoBar.addView(undo);
        undoBar.setVisibility(View.VISIBLE);
    }

    private void hideUndo() {
        sayReminder = null;
        undoBar.removeAllViews();
        undoBar.setVisibility(View.GONE);
    }

    /**
     * In a chat all that was on the line is seen once it opens. The messages of an app have little to do with each
     * other, so there it is only the one in front.
     */
    private void open(SummaryLines.Line line) {
        opening = Collections.emptyList();
        SummaryOpener.Opened opened = opener.open(line);
        if (opened == SummaryOpener.Opened.THE_PLACE) {
            opening = line.isChat() ? line.waiting() : Collections.singletonList(line.front().mark);
            openedAt = SystemClock.elapsedRealtime();
        } else {
            Toast.makeText(this, getString(opened == SummaryOpener.Opened.ONLY_THE_APP ? line.fresh > 0
                    ? R.string.summary_only_app_new : R.string.summary_only_app
                    : R.string.summary_cannot_open, nameOf(line.app)), Toast.LENGTH_LONG).show();
        }
    }

    /** Whatever is touched next, if this page goes after that it need not be because something opened. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            opening = Collections.emptyList();
        }
        return super.dispatchTouchEvent(event);
    }

    /**
     * Android can refuse to open something without a word. So it only counts if this page really went, and not because
     * the owner went home or the screen went off. If in doubt it stays new.
     */
    private void sayWhatWasOpened() {
        List<Long> marks = opening;
        opening = Collections.emptyList();
        if (!marks.isEmpty() && SystemClock.elapsedRealtime() - openedAt <= OPENS_WITHIN_MS && !isFinishing()
                && !isChangingConfigurations() && !HomeActivity.isInFront()
                && getSystemService(PowerManager.class).isInteractive()) {
            GuardianLog.changeSummary(this, summary -> summary.opened(marks), trouble -> { });
        }
    }

    private void showMore(SummaryLines.Line line) {
        List<String> words = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (line.staysFor(HOURS[0], System.currentTimeMillis())) {
            words.add(getString(line.fresh > 0 ? R.string.summary_remind : R.string.summary_remind_other));
            actions.add(() -> askWhen(line));
        }
        List<Long> later = line.later();
        if (!later.isEmpty()) {
            words.add(getString(R.string.summary_not_later));
            actions.add(() -> change(summary -> summary.notLater(later)));
        }
        OwnerLists lists = look.lists;
        if (lists != null) {
            SummaryItem front = line.front();
            if (!line.chatName().isEmpty()) { // Otherwise nobody can tell which chat it is.
                words.add(getString(R.string.summary_more_chat));
                actions.add(() -> questions.askWhere(OwnerLists.Entry.chat(line.app, front.thread, line.who,
                        front.kind == SummaryItem.Kind.GROUP), lists));
            } else if (front.kindId != 0) {
                OwnerLists.Entry kind = OwnerLists.Entry.kind(line.app, front.kindId, front.kindName);
                words.add(getString(R.string.summary_more_kind, questions.nameOf(kind)));
                actions.add(() -> questions.askWhere(kind, lists));
            }
            words.add(getString(R.string.summary_more_app, OneLine.inQuotes(nameOf(line.app))));
            actions.add(() -> questions.askWhere(OwnerLists.Entry.app(line.app), lists));
        }
        if (Clearer.canBeOpened(this, line.app) && QuietWords.whyNot(this) == 0) {
            QuietTimes known = GuardianLog.quietNow(this);
            QuietTimes now = known == null ? QuietTimes.NONE : known;
            words.add(getString(now.has(line.app) ? R.string.summary_more_quiet_on : R.string.summary_more_quiet,
                    OneLine.inQuotes(nameOf(line.app))));
            actions.add(now.has(line.app) ? () -> startActivity(new Intent(this, QuietActivity.class))
                    : () -> QuietWords.ask(this, line.app, OneLine.inQuotes(nameOf(line.app)), now, lists,
                            questions::ask, GuardianLogActivity.told(this, this::refresh)));
        }
        words.add(getString(R.string.summary_more_notifications));
        actions.add(() -> {
            if (!opener.openNotificationsOf(line.app)) {
                Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
            }
        });
        questions.ask(new AlertDialog.Builder(this)
                .setTitle(OneLine.inQuotes(nameOf(line.app)))
                .setItems(words.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(android.R.string.cancel, null));
    }

    /** Only the time if it is today. */
    private String clock(long time) {
        return QuietWords.clock(this, time);
    }

    private String nameOf(String app) {
        return appNames.computeIfAbsent(app, each -> GuardianLogActivity.nameOf(getPackageManager(), each));
    }

    private int px(int dips) {
        return Math.round(dips * getResources().getDisplayMetrics().density);
    }

    // ---- The top of the page --------------------------------------------------------------

    private void render() {
        top.removeAllViews();
        top.addView(rows.withHelp(rows.title(R.string.summary, this::finish),
                () -> HelpActivity.open(this, HelpActivity.Subject.SUMMARY)));
        ClearingState clearing = InfoStrip.clearingNow(this);
        clearingDrawn = ClearingActivity.standing(this);
        if (ClearingActivity.canBeStopped(this)) {
            top.addView(ClearingActivity.stopRow(this, rows, this::refresh));
        }
        int waiting = look == null ? 0 : look.lines.waiting();
        if (waiting > 0) {
            int forYou = look.lines.forYou.size();
            top.addView(rows.headline(getString(forYou > 0 ? R.string.summary_count_for_you
                    : R.string.summary_count_new, forYou > 0 ? forYou : waiting)));
            if (forYou > 0) {
                top.addView(rows.note(getResources().getQuantityString(R.plurals.summary_waiting, waiting, waiting)));
            }
        }
        GuardianState.Status guardian = Guardian.status(this);
        News news = InfoStrip.newsNow(this, guardian);
        if (guardian == GuardianState.Status.NOT_SET_UP || guardian == GuardianState.Status.SWITCHED_OFF) {
            top.addView(rows.action(R.string.summary_no_access, getString(R.string.summary_no_access_summary),
                    () -> startActivity(new Intent(this, GuardianActivity.class))));
        } else if (news == News.LISTS_LOST) {
            top.addView(rows.action(R.string.lists_lost, getString(R.string.news_lists_lost),
                    () -> startActivity(new Intent(this, GuardianListsActivity.class))));
        } else if (news.isTrouble()) {
            top.addView(rows.action(R.string.summary_not_all, InfoStrip.wordsFor(this, news),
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
            if (!look.cleared.isEmpty()) {
                List<String> each = new ArrayList<>();
                look.cleared.forEach((app, many) -> each.add(getString(R.string.log_summary_count,
                        OneLine.inQuotes(nameOf(app)), many)));
                top.addView(rows.note(getString(R.string.summary_cleared_meanwhile, String.join(", ", each))));
            }
            if (look.over > 0) {
                top.addView(rows.note(getString(R.string.summary_over, look.over)));
            }
            int going = look.lines.goingSoon(System.currentTimeMillis());
            if (going > 0) {
                top.addView(rows.note(getResources().getQuantityString(R.plurals.summary_going, going, going)));
            }
            if (look.lines.waiting() == 0) {
                top.addView(rows.note(getString(allKnown ? R.string.summary_nothing_new
                        : R.string.summary_nothing_known)));
            }
        }
        top.addView(rows.note(getString(clearing == ClearingState.ON ? R.string.summary_intro_clearing
                : R.string.summary_intro)));
        rows.groupIntoCards(top);
        List<Object> before = list.standing();
        list.show(look == null ? SummaryLines.none() : look.lines);
        if (!before.isEmpty() && !before.equals(list.standing())) {
            movedAt = SystemClock.elapsedRealtime();
        }
    }

    // ---- The list ------------------------------------------------------------------------

    /** One row on the page: a heading, a chat, or a message in a chat that is opened out. */
    private static final class Row {
        String heading;
        String note = "";
        /** What Done on this heading puts away, or null. */
        List<Long> all;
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

        /** Puts a Done beside it, for all that is new on these lines. */
        Row withDone(List<SummaryLines.Line> lines) {
            all = new ArrayList<>();
            lines.forEach(each -> all.addAll(each.waiting()));
            return this;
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
                                : R.string.summary_for_you_not_chosen)).withDone(lines.forYou));
                lines.forYou.forEach(this::add);
                group(R.string.summary_people, "", lines.peopleAndApps, true);
                group(R.string.summary_rest, getString(R.string.summary_rest_note), lines.theRest, true);
            }
            group(R.string.summary_later, getString(R.string.summary_later_note), lines.later, false);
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

        private void group(int name, String note, List<SummaryLines.Line> lines, boolean withDone) {
            if (!lines.isEmpty()) {
                Row heading = Row.heading(getString(name), note);
                shown.add(withDone ? heading.withDone(lines) : heading);
                lines.forEach(this::add);
            }
        }

        private void add(SummaryLines.Line line) {
            shown.add(Row.of(line, null));
            if (opened.contains(line.key)) {
                line.messages.forEach(each -> shown.add(Row.of(line, each)));
            }
        }

        /**
         * Where the part for later begins, or else the first line with something that comes back, or -1. If something new
         * came in on that line it stands higher up.
         */
        int firstLater() {
            int line = -1;
            for (int i = 0; i < shown.size(); i++) {
                Row row = shown.get(i);
                if (getString(R.string.summary_later).equals(row.heading)) {
                    return i;
                }
                line = line < 0 && row.line != null && row.line.remindAt() != 0 ? i : line;
            }
            return line;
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

        /** Which lines there are, in order, and what is new on each, to see whether a second tap means the same. */
        List<Object> standing() {
            List<Object> standing = new ArrayList<>();
            for (Row each : shown) {
                if (each.line != null && each.message == null) {
                    standing.add(each.line.key);
                    standing.add(each.line.atHand());
                }
            }
            return standing;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return false; // See setItemsCanFocus above.
        }

        @Override
        public int getViewTypeCount() {
            return 3;
        }

        /** A card has other views than a heading or a message, and so has a heading with a button. */
        @Override
        public int getItemViewType(int position) {
            Row row = shown.get(position);
            return row.line != null && row.message == null ? 1 : row.all != null && !row.all.isEmpty() ? 2 : 0;
        }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            Row row = shown.get(position);
            if (getItemViewType(position) == 1) {
                SummaryCard card = reused != null ? (SummaryCard) reused : new SummaryCard(SummaryActivity.this, rows);
                showLine(card, row);
                return card;
            }
            if (getItemViewType(position) == 2) {
                LinearLayout heading = reused != null ? (LinearLayout) reused : makeHeadingWithDone();
                LinearLayout words = (LinearLayout) heading.getChildAt(0);
                words.setAccessibilityHeading(true);
                fill(words, 32, row.heading, row.note, "", "");
                int many = row.all.size();
                SummaryCard.show((ImageButton) heading.getChildAt(1), R.drawable.ic_done, getResources()
                        .getQuantityString(R.plurals.summary_done_part, many, many, row.heading),
                        button(() -> putAway(row.all)));
                return heading;
            }
            LinearLayout view = reused != null ? (LinearLayout) reused : makeRow();
            view.setAccessibilityHeading(row.heading != null);
            if (row.heading != null) {
                fill(view, 32, row.heading, row.note, "", "");
                view.setOnClickListener(row.foldsSeen ? pressed -> tap(row) : null);
            } else {
                showMessage(view, row.line, row.message);
                view.setOnClickListener(null);
            }
            view.setClickable(row.foldsSeen);
            return view;
        }

        private void showLine(SummaryCard card, Row row) {
            SummaryLines.Line line = row.line;
            boolean open = opened.contains(line.key);
            SummaryItem front = line.front();
            String app = OneLine.inQuotes(nameOf(line.app));
            // In a chat its name is the title, and for an app what it put above its words.
            String title = quoted(line.isChat() && !line.who.isEmpty() ? line.who : front.who);
            StringBuilder counts = new StringBuilder();
            if (line.fresh > 0) {
                counts.append(getString(R.string.summary_new, line.fresh));
            }
            if (line.messages.size() > 1) {
                counts.append(counts.length() > 0 ? " · " : "")
                        .append(getString(R.string.summary_messages, line.messages.size()));
            }
            if (line.remindAt() != 0) {
                counts.append(counts.length() > 0 ? " · " : "").append(getResources().getQuantityString(
                        R.plurals.summary_comes_back, line.later().size(), line.later().size(),
                        clock(line.remindAt())));
            }
            String special = open ? "" : special(front, false);
            counts.append(counts.length() > 0 || special.isEmpty() ? special : special.substring(3));
            card.show(copyOf(icons.get(line.app)), getString(R.string.log_line, app, when(front)),
                    title.isEmpty() ? app : title, open || !line.isChat() ? "" : quoted(front.sender),
                    open ? "" : quoted(front.text), counts.toString());
            card.card.setStateDescription(getString(open ? R.string.summary_line_open : R.string.summary_line_shut));
            card.card.setOnClickListener(pressed -> tap(row));

            boolean place = opener.knowsThePlace(line);
            SummaryCard.show(card.open, R.drawable.ic_open, getString(!place ? R.string.summary_open_app
                    : line.isChat() ? R.string.summary_open_chat : R.string.summary_open), button(() -> open(line)));
            List<Long> lastDone = line.lastDone();
            int atHand = line.atHand().size();
            if (atHand > 0) {
                SummaryCard.show(card.done, R.drawable.ic_done, getResources().getQuantityString(
                        R.plurals.summary_done, atHand, atHand), button(() -> putAway(line.atHand())));
            } else {
                SummaryCard.show(card.done, R.drawable.ic_undo, getString(R.string.summary_not_done),
                        lastDone.isEmpty() ? null : button(() -> takeBack(lastDone)));
            }
            SummaryCard.show(card.more, R.drawable.ic_more, getString(R.string.summary_more),
                    button(() -> showMore(line)));
        }

        private Runnable button(Runnable action) {
            return () -> {
                if (!isTooSoon()) {
                    action.run();
                }
            };
        }

        /** The same app can have many lines, and one drawing cannot be in two places. */
        private Drawable copyOf(Drawable drawn) {
            return drawn == null || drawn.getConstantState() == null ? drawn
                    : drawn.getConstantState().newDrawable(getResources());
        }

        private void showMessage(LinearLayout view, SummaryLines.Line line, SummaryItem message) {
            fill(view, 48, "", when(message) + special(message, true), from(line, message), quoted(message.text));
            // A stripe beside every line, because in a long message both quotes can be off the screen.
            TextView words = (TextView) view.getChildAt(3);
            SpannableString striped = new SpannableString(words.getText());
            striped.setSpan(new QuoteSpan(getColor(R.color.hint), px(2), px(10)), 0,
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
            if (inFull && item.isLater()) {
                about.append(" · ").append(getString(R.string.summary_is_later, clock(item.remindAt)));
            } else if (inFull && !item.waits() && !item.own) {
                about.append(" · ").append(getString(item.seen ? R.string.summary_is_seen : R.string.summary_is_done));
            }
            if (item.own) {
                about.append(" · ").append(getString(R.string.log_sent_by_you));
            }
            if (item.cut) {
                about.append(" · ").append(getString(R.string.summary_cut));
            }
            if (item.withheld != LogEntry.Withheld.NOTHING) {
                about.append(" · ").append(getString(GuardianLogActivity.wordFor(item.withheld)));
            }
            return about.toString();
        }

        private String when(SummaryItem item) {
            return clock(item.sent);
        }

        /** Between quotes that the words themselves cannot end. */
        private String quoted(String words) {
            return words.isEmpty() ? "" : getString(R.string.log_quoted, OneLine.inQuotes(words));
        }

        private void fill(LinearLayout view, int startDp, String name, String about, String from, String words) {
            view.setPaddingRelative(px(startDp), px(10), px(32), px(10));
            String[] all = {name, about, from, words};
            for (int i = 0; i < all.length; i++) {
                TextView part = (TextView) view.getChildAt(i);
                part.setText(all[i]);
                part.setVisibility(all[i].isEmpty() ? View.GONE : View.VISIBLE);
            }
        }

        /** The button stands above the three dots of the cards below it, and not above their Done. */
        private LinearLayout makeHeadingWithDone() {
            LinearLayout heading = new LinearLayout(SummaryActivity.this);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.setPaddingRelative(0, 0, px(20), 0);
            heading.addView(makeRow(), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            ImageButton done = new ImageButton(SummaryActivity.this);
            done.setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackgroundBorderless));
            CoveredTaps.guard(done);
            heading.addView(done, new LinearLayout.LayoutParams(px(48), px(48)));
            return heading;
        }

        /** For a heading or a message. */
        private LinearLayout makeRow() {
            LinearLayout row = new LinearLayout(SummaryActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < 4; i++) {
                TextView part = new TextView(SummaryActivity.this);
                part.setTextSize(i == 0 ? 18 : i == 1 ? 12 : i == 3 ? 15 : 14);
                part.setTextColor(getColor(i == 1 ? R.color.hint : R.color.text));
                if (i == 0) {
                    part.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                }
                row.addView(part);
            }
            return row;
        }
    }
}
