// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Paint;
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
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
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
import java.util.function.Consumer;

/**
 * The Summary's page, opened from its icon above the pinned apps: what came in, one line for each chat and for each
 * app, the important things first, and as many of them on the screen as can be. Done is on every line. A tap on a line
 * opens it out, with every message that is kept, in full, and with its other buttons. A tap on the name of a part folds
 * that. Tools and settings are behind the three dots at the top, and explanations behind the "?". But whatever is wrong
 * always stands on the page itself. {@link SummaryLines} says what stands where, and {@link ActedLines} what was done
 * during this visit.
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
    /** What the owner did here, until the page is opened anew. */
    private ActedLines acted = new ActedLines();

    private SettingsRows rows;
    private LinearLayout top;
    /** At the top of the page, and always there: how much there is. */
    private TextView count;
    /** Under that, as long as clearing can be stopped. */
    private LinearLayout stopLine;
    private TextView stopWords;
    SummaryMenu menu;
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
    /** When the last reminder comes, for once Android has the owner's answer about notifications. */
    private long askedFor;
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
        if (getLastNonConfigurationInstance() != null) { // The phone was turned, say.
            acted = (ActedLines) getLastNonConfigurationInstance();
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        rows = new SettingsRows(this);
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        page = new ListView(this);
        page.setId(R.id.summary_content);
        page.setClipToPadding(false);
        page.setDivider(null);
        page.setSelector(android.R.color.transparent); // Each row shows a press itself.
        page.setPadding(0, 0, 0, px(12));
        page.addHeaderView(top, null, false);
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
        whole.setId(R.id.summary_page);
        whole.addView(makeTopLine());
        whole.addView(makeStopLine());
        whole.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        whole.addView(undoBar);
        setContentView(whole);
        whole.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        menu = new SummaryMenu(this);
        menu.on(R.id.summary_menu_look, this::refresh);
        menu.on(R.id.summary_menu_lists, () -> startActivity(new Intent(this, GuardianListsActivity.class)));
        menu.on(R.id.summary_menu_clearing, () -> startActivity(new Intent(this, ClearingActivity.class)));
        menu.on(R.id.summary_menu_widgets, () -> HomeActivity.showDrawer(this, Drawer.SUMMARY));
        menu.on(R.id.summary_menu_erase, this::confirmErase);
        goToLater = state == null && getIntent().getBooleanExtra(AT_LATER, false);
        render();
    }

    /** The cross, the name with how much there is, the "?" and the three dots. It stays when the rest scrolls. */
    private View makeTopLine() {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(px(4), 0, px(4), 0);
        ImageButton cross = topButton(R.drawable.ic_close, R.string.close, view -> finish());
        cross.setId(R.id.page_close);
        line.addView(cross, new LinearLayout.LayoutParams(px(48), px(48)));
        LinearLayout words = new LinearLayout(this);
        boolean large = SummaryCard.isLargeText(this);
        words.setOrientation(large ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        TextView name = text(16, R.color.text);
        name.setText(R.string.summary);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.addView(name);
        count = text(13, R.color.hint);
        count.setId(R.id.summary_count);
        count.setPaddingRelative(large ? 0 : px(10), 0, 0, 0);
        words.addView(count);
        line.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(topButton(R.drawable.ic_help, R.string.help,
                view -> HelpActivity.open(this, HelpActivity.Subject.SUMMARY)),
                new LinearLayout.LayoutParams(px(48), px(48)));
        ImageButton dots = topButton(R.drawable.ic_more, R.string.summary_tools, view -> menu.show(view,
                getString(ClearingActivity.wordsFor(InfoStrip.clearingNow(this)))));
        dots.setId(R.id.summary_dots);
        line.addView(dots, new LinearLayout.LayoutParams(px(48), px(48)));
        return line;
    }

    private ImageButton topButton(int drawing, int what, View.OnClickListener pressed) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(drawing);
        button.setContentDescription(getString(what));
        button.setTooltipText(getString(what));
        button.setBackgroundResource(rows.ripple(android.R.attr.selectableItemBackgroundBorderless));
        button.setOnClickListener(pressed);
        return button;
    }

    /** To stop clearing takes one tap, at the top of the page. See {@link ClearingActivity#stopNow} for why it is not guarded. */
    private View makeStopLine() {
        stopLine = new LinearLayout(this);
        stopLine.setGravity(Gravity.CENTER_VERTICAL);
        stopLine.setPaddingRelative(px(14), 0, px(4), 0);
        stopLine.setBackground(SummaryCard.slice(this, true, true));
        stopWords = text(13, R.color.text);
        if (SummaryCard.isLargeText(this)) { // No room beside each other.
            stopLine.setOrientation(LinearLayout.VERTICAL);
            stopLine.setGravity(Gravity.START);
            stopLine.setPaddingRelative(px(14), px(8), px(4), 0);
            stopLine.addView(stopWords);
        } else {
            stopLine.addView(stopWords, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        Button stop = new Button(this, null, android.R.attr.borderlessButtonStyle);
        stop.setId(R.id.summary_stop);
        stop.setText(R.string.clearing_stop);
        stop.setAllCaps(false);
        stop.setTextColor(getColor(R.color.text));
        stop.setPaintFlags(stop.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        stop.setOnClickListener(view -> ClearingActivity.stopNow(this, () -> {
            if (!ClearingActivity.canBeStopped(this)) {
                Toast.makeText(this, R.string.summary_clearing_stopped, Toast.LENGTH_LONG).show();
            }
            refresh();
        }));
        stopLine.addView(stop);
        FrameLayout place = new FrameLayout(this);
        place.setPadding(px(8), 0, px(8), 0);
        place.addView(stopLine);
        return place;
    }

    private TextView text(int size, int colour) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setTextColor(getColor(colour));
        return view;
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return acted;
    }

    /** From one of our own notifications, while the page was open already. What that is about is at the top. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        goToLater = false;
        if (page.isInTouchMode()) {
            page.setSelection(0);
        } else { // With a keyboard only a line can be selected, and what is above it must be seen too.
            page.setSelectionFromTop(page.getHeaderViewsCount(), top.getHeight());
        }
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
        acted.cameBack(SystemClock.elapsedRealtime());
    }

    @Override
    protected void onStop() {
        questions.forgetOwner();
        menu.close();
        acted.left(SystemClock.elapsedRealtime());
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
                QuietTimes quiet = GuardianLog.quietNow(this);
                if (look.wasRead || look.trouble.isEmpty()) { // Otherwise what is not there may only be out of reach.
                    acted.keepWhatHolds(look.lines, app -> quiet != null && quiet.has(app), look.lists);
                }
                if (goToLater) {
                    openWhatIsLater();
                }
                render();
                jumpToLater();
                drawIcons();
            }
        }));
    }

    /**
     * With a keyboard, Android puts the selection back at the top when the page gets the focus. So a jump before that
     * is done again then.
     */
    private void jumpToLater() {
        if (!goToLater || look == null) {
            return;
        }
        goToLater = !hasWindowFocus();
        int row = list.firstLater();
        if (row >= 0) {
            page.setSelection(page.getHeaderViewsCount() + row);
            movedAt = SystemClock.elapsedRealtime(); // A tap was meant for what was there before.
        }
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) {
            page.post(this::jumpToLater); // After the list has heard of it too.
        }
    }

    /** The part with what comes back. If something new came in on that line, it stands in another one. */
    private void openWhatIsLater() {
        for (SummaryLines.Part part : new SummaryLines.Part[] {SummaryLines.Part.LATER, SummaryLines.Part.REMINDERS,
                SummaryLines.Part.FOR_YOU, SummaryLines.Part.PEOPLE, SummaryLines.Part.REST}) {
            if (look.lines.of(part).stream().anyMatch(line -> line.remindAt() != 0)) {
                SummaryFolds.set(this, part, false);
                return;
            }
        }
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
                .setMessage(getString(R.string.summary_erase_message) + "\n\n" + getString(R.string.summary_erase_summary))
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

    /**
     * @param marks only of what was on the page, so that one that just came in stays new
     * @param many whether it is a whole part. Then one Undo at the bottom brings all of it back
     */
    private void putAway(List<Long> marks, boolean many) {
        List<Long> gone = Collections.synchronizedList(new ArrayList<>());
        GuardianLog.putAway(this, marks, gone, noted(ActedLines.What.DONE, gone, () -> {
                    if (!gone.isEmpty()) { // Otherwise it was the second tap of two.
                        String words = getResources().getQuantityString(R.plurals.summary_done_many, gone.size(),
                                gone.size());
                        hideUndo();
                        if (many) {
                            offerUndo(words, gone);
                        } else {
                            page.announceForAccessibility(words);
                        }
                    }
                    refresh();
                }));
    }

    /** Notes it also if the phone was turned meanwhile. Then the page is another one, and it goes on with the same. */
    private Consumer<String> noted(ActedLines.What what, List<Long> changed, Runnable after) {
        Consumer<String> told = GuardianLogActivity.told(this, after);
        return trouble -> {
            main.post(() -> note(what, changed));
            told.accept(trouble);
        };
    }

    /** Remembers for this visit what was done, on the lines as they are on the page now. */
    private void note(ActedLines.What what, List<Long> marks) {
        if (look != null) {
            acted.add(what, marks, look.lines);
        }
    }

    /** Takes back one thing. What stands on the page follows after the next look. */
    private void undo(ActedLines.Acted done) {
        switch (done.what) {
            case DONE:
            case LATER:
            case OPENED:
                change(done::undo);
                break;
            case QUIET:
                GuardianLog.stopQuiet(this, done.line.app, GuardianLogActivity.told(this, this::refresh));
                break;
            case LISTED:
            default:
                questions.put(done.entry, done.before, () -> acted.remove(done));
                break;
        }
    }

    /** What was done, in our own words, or empty if it is over. */
    private String wordsFor(ActedLines.Acted done) {
        switch (done.what) {
            case DONE:
                return getString(R.string.summary_acted_done);
            case LATER:
                long when = done.line.messages.stream().map(each -> each.mark).filter(done.marks::contains)
                        .mapToLong(this::comesBackAt).max().orElse(0);
                return when == 0 ? "" : getString(OwnNotices.mayShow(this, OwnNotices.REMINDER_CHANNEL)
                        ? R.string.summary_acted_later : R.string.summary_acted_later_silent, clock(when));
            case OPENED:
                return getString(R.string.summary_acted_opened);
            case QUIET:
                QuietTimes quiet = GuardianLog.quietNow(this);
                long until = quiet == null ? 0 : quiet.until(done.line.app);
                return until == 0 ? "" : getString(R.string.summary_acted_quiet, clock(until));
            case LISTED:
            default:
                return getString(done.now == OwnerLists.Verdict.WHITE ? R.string.summary_acted_white
                        : done.now == OwnerLists.Verdict.BLACK ? R.string.summary_acted_black
                        : R.string.summary_acted_neither);
        }
    }

    /** As it is now, and not as it was on the line where that was asked. */
    private long comesBackAt(long mark) {
        for (List<SummaryLines.Line> each : look.lines.all()) {
            for (SummaryLines.Line line : each) {
                for (SummaryItem item : line.messages) {
                    if (item.mark == mark) {
                        return item.remindAt;
                    }
                }
            }
        }
        return 0;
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
                noted(ActedLines.What.LATER, put, () -> {
                    if (!put.isEmpty()) {
                        hideUndo();
                        page.announceForAccessibility(getString(R.string.summary_reminder_set, clock(when)));
                        askedFor = when;
                        if (OwnNotices.mayAsk(this)) {
                            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
                        } else {
                            sayIfSilent();
                        }
                    }
                    refresh();
                }));
    }

    /** A reminder without a notification is easy to miss, so that is said each time. */
    private void sayIfSilent() {
        if (askedFor != 0 && !OwnNotices.mayShow(this, OwnNotices.REMINDER_CHANNEL)) {
            Toast.makeText(this, getString(R.string.summary_reminder_silent, clock(askedFor)), Toast.LENGTH_LONG)
                    .show();
        }
        askedFor = 0;
    }

    @Override
    public void onRequestPermissionsResult(int number, String[] asked, int[] answers) {
        if (answers.length > 0) { // Otherwise the question was cut short.
            OwnNotices.answered(this, answers[0] == PackageManager.PERMISSION_GRANTED);
            GuardianLog.noticeSettingsChanged(this);
        }
        sayIfSilent();
        list.notifyDataSetChanged(); // A line can say whether its reminder has a sound.
    }

    private void takeBack(List<Long> marks) {
        change(summary -> summary.notDone(marks));
    }

    private void change(GuardianLog.SummaryChange change) {
        hideUndo();
        GuardianLog.changeSummary(this, change, GuardianLogActivity.told(this, this::refresh));
    }

    /**
     * For a whole part. Stays until the next thing that is done, or until the page is left, so nobody has to be quick.
     *
     * @param marks of what was put away
     */
    private void offerUndo(String words, List<Long> marks) {
        TextView said = new TextView(this);
        said.setText(words);
        said.setTextSize(14);
        said.setTextColor(getColor(R.color.text));
        said.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        undoBar.addView(said, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button undo = new Button(this, null, android.R.attr.borderlessButtonStyle);
        undo.setText(R.string.summary_undo);
        undo.setTextColor(getColor(R.color.text));
        undo.setOnClickListener(view -> takeBack(marks));
        CoveredTaps.guard(undo);
        undoBar.addView(undo);
        undoBar.setVisibility(View.VISIBLE);
    }

    private void hideUndo() {
        undoBar.removeAllViews();
        undoBar.setVisibility(View.GONE);
    }

    /**
     * In a chat all that was on the page is seen once it opens, also on its other line. The messages of an app have little to do with each
     * other, so there it is only the one in front.
     */
    private void open(SummaryLines.Line line) {
        opening = Collections.emptyList();
        SummaryOpener.Opened opened = opener.open(line);
        if (opened == SummaryOpener.Opened.THE_PLACE) {
            opening = line.isChat() ? waitingIn(line) : line.front().waits()
                    ? Collections.singletonList(line.front().mark) : Collections.emptyList();
            openedAt = SystemClock.elapsedRealtime();
        } else {
            Toast.makeText(this, getString(opened == SummaryOpener.Opened.ONLY_THE_APP ? line.fresh > 0
                    ? R.string.summary_only_app_new : R.string.summary_only_app
                    : R.string.summary_cannot_open, nameOf(line.app)), Toast.LENGTH_LONG).show();
        }
    }

    private List<Long> waitingIn(SummaryLines.Line chat) {
        List<Long> marks = new ArrayList<>();
        for (List<SummaryLines.Line> each : look.lines.all()) {
            each.stream().filter(line -> line.isChat() && line.newest().thread == chat.newest().thread)
                    .forEach(line -> marks.addAll(line.waiting()));
        }
        return marks;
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
            GuardianLog.changeSummary(this, summary -> summary.opened(marks),
                    trouble -> main.post(() -> note(ActedLines.What.OPENED, marks)));
        }
    }

    /** What is not done every day: the lists, back from Later, and Android's own page. */
    private void showMore(SummaryLines.Line line) {
        LineMenu more = new LineMenu(this, questions);
        OwnerLists lists = look.lists;
        if (lists != null) {
            LineMenu.Chosen chosen = (entry, place) -> put(line, entry, lists.of(entry), place);
            SummaryItem front = line.front();
            if (!line.chatName().isEmpty()) { // Otherwise nobody can tell which chat it is.
                more.addLists(getString(R.string.summary_this_chat), OwnerLists.Entry.chat(line.app, front.thread,
                        line.who, front.kind == SummaryItem.Kind.GROUP), lists, chosen);
            } else if (front.kindId != 0) {
                OwnerLists.Entry kind = OwnerLists.Entry.kind(line.app, front.kindId, front.kindName);
                more.addLists(getString(R.string.summary_only_kind, questions.nameOf(kind)), kind, lists, chosen);
            }
            more.addLists(getString(R.string.summary_all_of, OneLine.inQuotes(nameOf(line.app))),
                    OwnerLists.Entry.app(line.app), lists, chosen);
        }
        List<Long> later = line.later();
        if (!later.isEmpty()) {
            more.add(getString(R.string.summary_not_later), () -> change(summary -> summary.notLater(later)));
        }
        more.add(getString(R.string.summary_more_notifications), () -> {
            if (!opener.openNotificationsOf(line.app)) {
                Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
            }
        });
        more.show(titleOf(line));
    }

    private void put(SummaryLines.Line line, OwnerLists.Entry entry, OwnerLists.Verdict before,
            OwnerLists.Verdict place) {
        questions.put(entry, place, () -> acted.addTo(line, ActedLines.What.LISTED, entry, before, place));
    }

    // ---- Quiet ----------------------------------------------------------------------------

    /** Not for an app that nobody can open, and not on a phone where it cannot start. */
    private boolean mayBeQuiet(SummaryLines.Line line) {
        return Clearer.canBeOpened(this, line.app) && QuietWords.whyNot(this) == 0;
    }

    private boolean isQuiet(String app) {
        QuietTimes now = GuardianLog.quietNow(this);
        return now != null && now.has(app);
    }

    /** Asks for how long, or shows the page about it if it is on already. */
    private void quiet(SummaryLines.Line line) {
        if (isQuiet(line.app)) {
            startActivity(new Intent(this, QuietActivity.class));
            return;
        }
        QuietTimes known = GuardianLog.quietNow(this);
        QuietWords.ask(this, line.app, OneLine.inQuotes(nameOf(line.app)), known == null ? QuietTimes.NONE : known,
                look.lists, questions::ask, trouble -> {
                    if (trouble.isEmpty()) {
                        main.post(() -> acted.addTo(line, ActedLines.What.QUIET, null, null, null));
                    }
                    GuardianLogActivity.told(this, this::refresh).accept(trouble);
                });
    }

    // ---- Names ----------------------------------------------------------------------------

    /** A chat and an email have the name that their app gave, between quotes, and all else has the name of its app. */
    private String titleOf(SummaryLines.Line line) {
        boolean hasItsOwn = line.isChat() || line.newest().kind == SummaryItem.Kind.EMAIL;
        String own = !hasItsOwn ? "" : quoted(line.isChat() && !line.who.isEmpty() ? line.who : line.front().who);
        return own.isEmpty() ? OneLine.inQuotes(nameOf(line.app)) : own;
    }

    /** Between quotes that the words themselves cannot end. */
    private String quoted(String words) {
        return words.isEmpty() ? "" : getString(R.string.log_quoted, OneLine.inQuotes(words));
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
        int linesBefore = top.getChildCount();
        top.removeAllViews();
        clearingDrawn = ClearingActivity.standing(this);
        int stop = ClearingActivity.canBeStopped(this) ? View.VISIBLE : View.GONE;
        boolean moved = stopLine.getVisibility() != stop;
        stopLine.setVisibility(stop);
        stopWords.setText(wordsFor(InfoStrip.clearingNow(this)));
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
        rows.groupIntoCards(top);
        top.setPadding(px(8), 0, px(8), 0);
        count.setText(howMuch(allKnown));
        List<Object> before = list.standing();
        list.show(look == null ? SummaryLines.none() : look.lines);
        moved |= linesBefore != top.getChildCount(); // Then all that stands under it is in another place.
        if (!before.isEmpty() && (moved || !before.equals(list.standing()))) {
            movedAt = SystemClock.elapsedRealtime();
        }
    }

    /** For the tests: how many lines on the page have something new. */
    int waiting() {
        return look == null ? 0 : look.lines.waiting();
    }

    /** "Nothing new" is good news, so only if everything is known to be well. */
    private String howMuch(boolean allKnown) {
        if (look == null) {
            return "";
        }
        int waiting = waiting();
        int forYou = look.lines.forTheOwner();
        return waiting == 0 ? getString(allKnown ? R.string.summary_count_none : R.string.summary_count_not_known)
                : forYou == 0 ? getString(R.string.summary_count_new, waiting)
                : getString(R.string.summary_count_both, forYou, waiting);
    }

    private static int wordsFor(ClearingState state) {
        switch (state) {
            case ON:
                return R.string.summary_clearing_on;
            case PAUSED:
                return R.string.summary_clearing_paused;
            case NOT_KNOWN:
                return R.string.summary_clearing_not_known;
            case OFF:
            default:
                return R.string.summary_clearing_not_written; // Only then there is still something to stop.
        }
    }

    // ---- The list ------------------------------------------------------------------------

    /** One row on the page: a heading, a card with what was done or either of the two, or a message on an open card. */
    private static final class Row {
        String heading;
        String note = "";
        int count;
        SummaryLines.Part part;
        boolean canBeFolded;
        boolean folded;
        /** What Done on this heading puts away. */
        final List<Long> all = new ArrayList<>();
        SummaryLines.Line line;
        ActedLines.Acted acted;
        SummaryItem message;
        /** The lines of a part stand on one card. This is the first row of it, or the last. */
        boolean first;
        boolean last;
        /** The next row is about another line. */
        boolean endsLine;

        static Row of(SummaryLines.Line line, ActedLines.Acted acted, SummaryItem message) {
            Row row = new Row();
            row.line = line;
            row.acted = acted;
            row.message = message;
            return row;
        }
    }

    private void tap(Row row) {
        if (row.heading != null && !row.canBeFolded) { // An empty part, that says how to fill it.
            startActivity(new Intent(this, GuardianListsActivity.class));
            return;
        } else if (row.canBeFolded) {
            SummaryFolds.set(this, row.part, !row.folded);
        } else if (row.line != null && !opened.remove(row.line.key)) {
            opened.add(row.line.key);
        }
        movedAt = SystemClock.elapsedRealtime(); // Its buttons can come right under the finger.
        list.show(look.lines);
    }

    private static int nameOf(SummaryLines.Part part) {
        switch (part) {
            case REMINDERS:
                return R.string.summary_reminders;
            case FOR_YOU:
                return R.string.summary_for_you;
            case PEOPLE:
                return R.string.summary_people;
            case REST:
                return R.string.summary_rest;
            case LATER:
                return R.string.summary_later;
            case SEEN:
            default:
                return R.string.summary_seen;
        }
    }

    private final class Rows extends BaseAdapter {
        private List<Row> shown = new ArrayList<>();

        void show(SummaryLines lines) {
            shown = new ArrayList<>();
            if (look != null) {
                for (SummaryLines.Part part : SummaryLines.Part.values()) {
                    List<ActedLines.Shown> in = acted.in(part, lines);
                    boolean toBeFilled = part == SummaryLines.Part.FOR_YOU && look.listsKnown && !look.listsChosen;
                    if (!in.isEmpty() || toBeFilled) {
                        Row heading = heading(part, lines.of(part), !in.isEmpty());
                        shown.add(heading);
                        if (!heading.folded) {
                            int from = shown.size();
                            in.forEach(this::add);
                            putOnACard(part, shown.subList(from, shown.size()));
                        }
                    }
                }
            }
            notifyDataSetChanged();
        }

        private Row heading(SummaryLines.Part part, List<SummaryLines.Line> lines, boolean canBeFolded) {
            Row row = new Row();
            row.part = part;
            row.heading = getString(nameOf(part));
            row.count = lines.size();
            row.canBeFolded = canBeFolded;
            row.folded = canBeFolded && SummaryFolds.isFolded(SummaryActivity.this, part);
            row.note = canBeFolded ? "" : getString(R.string.summary_for_you_not_chosen);
            if (!row.folded) { // Nobody should put away what they do not see.
                lines.forEach(each -> row.all.addAll(each.waiting()));
            }
            return row;
        }

        private void putOnACard(SummaryLines.Part part, List<Row> all) {
            for (int i = 0; i < all.size(); i++) {
                Row row = all.get(i);
                row.part = part;
                row.first = i == 0;
                row.last = i == all.size() - 1;
                row.endsLine = !row.last && all.get(i + 1).message == null;
            }
        }

        private String saysCount(Row row) {
            return row.part == SummaryLines.Part.SEEN || row.count == 0 ? Integer.toString(row.count)
                    : getResources().getQuantityString(row.part == SummaryLines.Part.LATER
                            ? R.plurals.summary_folded_later : R.plurals.summary_folded, row.count, row.count);
        }

        private void add(ActedLines.Shown each) {
            shown.add(Row.of(each.line, each.acted, null));
            if (each.line != null && each.line.messages.size() > 1 && opened.contains(each.line.key)) {
                each.line.messages.forEach(message -> shown.add(Row.of(each.line, null, message)));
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
                if (row.part == SummaryLines.Part.LATER) {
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
                } else if (each.line == null && each.acted != null) {
                    standing.add(each.acted.line.key);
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
            return shown.get(position).message == null; // Or with a keyboard the list would not go anywhere.
        }

        @Override
        public int getViewTypeCount() {
            return 4;
        }

        @Override
        public int getItemViewType(int position) {
            Row row = shown.get(position);
            return row.heading != null ? 2 : row.message != null ? 0 : row.line != null ? 1 : 3;
        }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            Row row = shown.get(position);
            switch (getItemViewType(position)) {
                case 1:
                    SummaryCard card = reused != null ? (SummaryCard) reused
                            : new SummaryCard(SummaryActivity.this, rows);
                    showLine(card, row);
                    return card;
                case 2:
                    SummaryHeading heading = reused != null ? (SummaryHeading) reused
                            : new SummaryHeading(SummaryActivity.this, rows);
                    heading.show(row.heading, row.canBeFolded ? Integer.toString(row.count) : "",
                            row.canBeFolded ? saysCount(row) : "",
                            row.note, row.canBeFolded, row.folded, () -> tap(row));
                    int many = row.all.size();
                    SummaryCard.show(heading.done, R.drawable.ic_done_all, getResources().getQuantityString(
                            R.plurals.summary_done_part, many, many, row.heading),
                            many == 0 ? null : button(() -> putAway(row.all, true)));
                    return heading;
                case 3:
                    FrameLayout small = reused != null ? (FrameLayout) reused : makeSmall();
                    onCard(small, row);
                    ((ActedStrip) small.getChildAt(0)).show(titleOf(row.acted.line), wordsFor(row.acted),
                            button(() -> undo(row.acted)));
                    return small;
                case 0:
                default:
                    FrameLayout view = reused != null ? (FrameLayout) reused : makeRow();
                    onCard(view, row);
                    showMessage((LinearLayout) view.getChildAt(0), row.line, row.message);
                    return view;
            }
        }

        /** The slice of the card for this row, with a hair of space under a line. */
        private void onCard(FrameLayout view, Row row) {
            view.setPadding(px(8), 0, px(8), row.endsLine ? px(1) : 0);
            view.getChildAt(0).setBackground(SummaryCard.slice(SummaryActivity.this, row.first, row.last));
        }

        private void showLine(SummaryCard card, Row row) {
            SummaryLines.Line line = row.line;
            boolean open = opened.contains(line.key);
            boolean inFull = open && line.messages.size() == 1; // Otherwise they stand under it, one by one.
            SummaryItem front = line.front();
            onCard(card, row);
            boolean goesFirst = line.isReminder || row.part == SummaryLines.Part.FOR_YOU;
            card.show(copyOf(icons.get(line.app)), OneLine.inQuotes(nameOf(line.app)), titleOf(line),
                    about(line, open), open && !inFull ? "" : wordsOf(line, front, inFull),
                    inFull ? Integer.MAX_VALUE : goesFirst ? 2 : 1, noteOf(line, open, inFull));
            card.card.setStateDescription(getString(open ? R.string.summary_line_open : R.string.summary_line_shut));
            card.card.setOnClickListener(pressed -> tap(row));

            List<Long> lastDone = line.lastDone();
            int atHand = line.atHand().size();
            if (atHand > 0) {
                SummaryCard.show(card.done, R.drawable.ic_done, getResources().getQuantityString(
                        R.plurals.summary_done, atHand, atHand), button(() -> putAway(line.atHand(), false)));
            } else {
                SummaryCard.show(card.done, R.drawable.ic_undo, getString(R.string.summary_not_done),
                        lastDone.isEmpty() ? null : button(() -> takeBack(lastDone)));
            }
            card.showTools(open);
            if (open) {
                showTools(card, line);
            }
            String done = row.acted == null ? "" : wordsFor(row.acted);
            card.acted.setVisibility(done.isEmpty() ? View.GONE : View.VISIBLE);
            if (!done.isEmpty()) {
                card.acted.show("", done, button(() -> undo(row.acted)));
            }
        }

        private void showTools(SummaryCard card, SummaryLines.Line line) {
            boolean place = opener.knowsThePlace(line);
            SummaryCard.show(card.open, R.drawable.ic_open, getString(!place ? R.string.summary_open_app
                    : line.isChat() ? R.string.summary_open_chat : R.string.summary_open), button(() -> open(line)));
            SummaryCard.show(card.later, R.drawable.ic_later, getString(line.fresh > 0 ? R.string.summary_remind
                    : R.string.summary_remind_other), !line.staysFor(HOURS[0], System.currentTimeMillis()) ? null
                    : button(() -> askWhen(line)));
            SummaryCard.show(card.quiet, R.drawable.ic_quiet, getString(isQuiet(line.app)
                    ? R.string.summary_more_quiet_on : R.string.summary_more_quiet,
                    OneLine.inQuotes(nameOf(line.app))), !mayBeQuiet(line) ? null : button(() -> quiet(line)));
            SummaryCard.show(card.more, R.drawable.ic_more, getString(R.string.summary_more),
                    button(() -> showMore(line)));
        }

        /** Beside the name, in our own words: the time, and how much there is. */
        private String about(SummaryLines.Line line, boolean open) {
            SummaryItem front = line.front();
            boolean waitsForLater = line.fresh == 0 && line.remindAt() != 0;
            StringBuilder about = new StringBuilder(line.isReminder ? reminded(front)
                    : waitsForLater ? getString(R.string.summary_back_at, clock(line.remindAt())) : when(front));
            if (line.fresh > 1) {
                about.append(" · ").append(getString(R.string.summary_new, line.fresh));
            }
            if (open && line.messages.size() > Math.max(1, line.fresh)) {
                about.append(" · ").append(getString(R.string.summary_messages, line.messages.size()));
            }
            if (line.fresh == 0 && !waitsForLater && !front.own) {
                about.append(" · ").append(getString(front.seen ? R.string.summary_is_seen : R.string.summary_is_done));
            }
            return about.toString();
        }

        /** Who wrote it or what its app put above it, and the words. Each between quotes of its own. */
        private CharSequence wordsOf(SummaryLines.Line line, SummaryItem item, boolean inFull) {
            String from = line.isChat() ? quoted(item.sender) : from(line, item);
            if (from.equals(titleOf(line))) {
                from = ""; // An email has it as its name.
            }
            String words = quoted(item.text);
            SpannableString both = new SpannableString(from + (from.isEmpty() || words.isEmpty() ? "" : " ") + words);
            both.setSpan(new TypefaceSpan("sans-serif-medium"), 0, from.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return inFull ? striped(both) : both;
        }

        /** What else we have to say about it, on a line under the words, or empty. */
        private String noteOf(SummaryLines.Line line, boolean open, boolean inFull) {
            List<String> all = new ArrayList<>();
            if (icons.containsKey(line.app) && icons.get(line.app) == null
                    && !titleOf(line).equals(OneLine.inQuotes(nameOf(line.app)))) {
                all.add(OneLine.inQuotes(nameOf(line.app))); // Beside a chat nothing else says which app it is.
            }
            if (line.fresh > 0 && line.remindAt() != 0) {
                all.add(getResources().getQuantityString(R.plurals.summary_comes_back, line.later().size(),
                        line.later().size(), clock(line.remindAt())));
            }
            if (inFull && (line.isReminder || line.fresh == 0 && line.remindAt() != 0)) {
                all.add(getString(R.string.summary_sent, when(line.front()))); // Beside the name is the reminder.
            }
            String special = open && !inFull ? "" : special(line.front(), false);
            if (!special.isEmpty()) {
                all.add(special.substring(3));
            }
            return String.join(" · ", all);
        }

        /** When its reminder was due and when it came, which can be later. */
        private String reminded(SummaryItem item) {
            String due = clock(item.backFor);
            String came = clock(item.backAt);
            return due.equals(came) ? getString(R.string.summary_reminded, due)
                    : getString(R.string.summary_reminded_late, due, came);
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
            fill(view, when(message) + special(message, true), from(line, message), quoted(message.text));
            TextView words = (TextView) view.getChildAt(2);
            words.setText(striped(words.getText()));
        }

        /** A stripe beside every line, because in a long message both quotes can be off the screen. */
        private CharSequence striped(CharSequence words) {
            SpannableString striped = new SpannableString(words);
            striped.setSpan(new QuoteSpan(getColor(R.color.hint), px(2), px(10)), 0,
                    striped.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return striped;
        }

        /** Who wrote it, in a group, or the title that an app gave it. */
        private String from(SummaryLines.Line line, SummaryItem item) {
            return quoted(line.isChat() ? item.sender : item.who);
        }

        /** Our own words about it, but for the time. */
        private String special(SummaryItem item, boolean inFull) {
            StringBuilder about = new StringBuilder();
            if (inFull && item.isBack()) {
                about.append(" · ").append(reminded(item));
            } else if (inFull && item.isLater()) {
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

        private void fill(LinearLayout view, String about, String from, String words) {
            String[] all = {about, from, words};
            for (int i = 0; i < all.length; i++) {
                TextView part = (TextView) view.getChildAt(i);
                part.setText(all[i]);
                part.setVisibility(all[i].isEmpty() ? View.GONE : View.VISIBLE);
            }
        }

        /** Where a card was: only what was done, and Undo. */
        private FrameLayout makeSmall() {
            ActedStrip strip = new ActedStrip(SummaryActivity.this);
            strip.setPaddingRelative(px(14), 0, px(4), 0);
            FrameLayout small = new FrameLayout(SummaryActivity.this);
            small.addView(strip);
            return small;
        }

        /** For a message. */
        private FrameLayout makeRow() {
            LinearLayout row = new LinearLayout(SummaryActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPaddingRelative(px(48), px(2), px(16), px(12));
            for (int i = 0; i < 3; i++) {
                row.addView(text(i == 0 ? 12 : 14, i == 0 ? R.color.hint : R.color.text));
            }
            FrameLayout place = new FrameLayout(SummaryActivity.this);
            place.addView(row);
            return place;
        }
    }
}
