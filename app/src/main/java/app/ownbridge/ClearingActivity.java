// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The page about clearing, with its switch. Before the owner switches it on, it shows what would have gone from the
 * screen in the last week, and which apps the owner may not want to miss. Nothing is cleared by looking. To switch it on
 * takes the owner's fingerprint, and to stop it never asks for anything.
 */
public final class ClearingActivity extends LookedActivity {
    private static final long NO_ANSWER_AFTER_MS = 5_000;
    static final long LOOK_AGAIN_MS = 1_000;
    /** After a change the rows can stand elsewhere, and a second tap can land on another one. */
    private static final long NO_TAPS_AFTER_MOVE_MS = 500;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable noAnswer = this::sayNoAnswer;
    private SettingsRows rows;
    private LinearLayout content;
    private Map<String, String> names = Collections.emptyMap();
    /** Null until there was an answer. */
    private GuardianLog.ClearingLook look;
    private boolean unanswered;
    /** How clearing stood when the page was last drawn. */
    private String drawn = "";
    private final Runnable lookAgain = this::follow;
    private long movedAt = -NO_TAPS_AFTER_MOVE_MS;
    final ListQuestions questions = new ListQuestions(this, this::nameOf, this::refresh);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.clearing_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        render(); // So that Stop is there also if the store never answers.
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        follow();
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(lookAgain);
        super.onPause();
    }

    /** It can pause or go on while the owner is looking. */
    private void follow() {
        if (!standing(this).equals(drawn)) {
            movedAt = SystemClock.elapsedRealtime();
            renderIfThere();
        }
        main.removeCallbacks(lookAgain);
        main.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    @Override
    protected void onStart() {
        super.onStart();
        questions.forgetOwner();
    }

    @Override
    protected void onStop() {
        questions.forgetOwner();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(noAnswer);
        questions.close();
        super.onDestroy();
    }

    private void refresh() {
        main.removeCallbacks(noAnswer);
        main.postDelayed(noAnswer, NO_ANSWER_AFTER_MS);
        GuardianLog.lookAtClearing(this, found -> {
            Set<String> apps = new HashSet<>();
            if (found.forecast != null) {
                found.forecast.apps.forEach(each -> apps.add(each.app));
                apps.addAll(found.forecast.sentCodes);
            }
            GuardianAppsActivity.findNames(this, apps, named -> main.post(() -> {
                main.removeCallbacks(noAnswer);
                unanswered = false;
                if (look != null) {
                    movedAt = SystemClock.elapsedRealtime();
                }
                look = found;
                names = named;
                renderIfThere();
            }));
        });
    }

    /** The phone's key store can hang, and then nobody else would say why nothing comes. */
    private void sayNoAnswer() {
        unanswered = true;
        renderIfThere();
    }

    private void renderIfThere() {
        if (!isDestroyed()) {
            render();
        }
    }

    // ---- What it shows --------------------------------------------------------------------

    /** In a few words, for the rows that lead here. */
    static int wordsFor(ClearingState state) {
        switch (state) {
            case ON:
                return R.string.clearing_on;
            case PAUSED:
                return R.string.clearing_paused;
            case NOT_KNOWN:
                return R.string.clearing_not_known;
            case OFF:
            default:
                return R.string.clearing_off;
        }
    }

    /** Also if it has stopped, and the phone could not write that down. Then the owner can try again. */
    static boolean canBeStopped(Context page) {
        return GuardianLog.clearingNow(page) != ClearingState.OFF || QuietNotes.stopIsNotWritten();
    }

    /** All that a page says about it, to know when to draw that again. */
    static String standing(Context page) {
        return InfoStrip.clearingNow(page) + " " + canBeStopped(page);
    }

    /**
     * The row to stop it, for every page that has one. Not guarded against a window that covers it, unlike the switch:
     * to stop must always work, and whoever tricks the owner into it only makes the phone ring.
     */
    static View stopRow(LookedActivity page, SettingsRows rows, Runnable after) {
        return rows.action(R.string.clearing_stop, page.getString(R.string.clearing_stop_summary),
                () -> stopNow(page, after));
    }

    static void stopNow(LookedActivity page, Runnable after) {
        GuardianLog.stopClearing(page, GuardianLogActivity.told(page, after));
    }

    private void render() {
        ClearingState state = InfoStrip.clearingNow(this);
        drawn = standing(this);
        content.removeAllViews();
        content.addView(rows.withHelp(rows.title(R.string.clearing, this::finish),
                () -> HelpActivity.open(this, HelpActivity.Subject.CLEARING)));
        if (canBeStopped(this)) {
            content.addView(rows.headline(getString(wordsFor(state))));
            if (QuietNotes.stopIsNotWritten()) {
                content.addView(rows.note(getString(R.string.clearing_not_written)));
            }
            content.addView(stopRow(this, rows, this::refresh));
        }
        content.addView(rows.note(getString(R.string.clearing_intro)));
        if (unanswered) {
            content.addView(rows.note(getString(R.string.guardian_log_no_answer)));
        }
        if (look != null && look.forecast != null) {
            ClearForecast forecast = look.forecast;
            content.addView(rows.header(R.string.clearing_would));
            content.addView(rows.note(getString(R.string.clearing_would_note,
                    getResources().getQuantityString(R.plurals.clearing_would_go, forecast.cleared, forecast.cleared),
                    getResources().getQuantityString(R.plurals.clearing_would_stay, forecast.stays, forecast.stays))));
            suggest(forecast);
            content.addView(rows.header(R.string.clearing_by_app));
            content.addView(rows.note(getString(forecast.apps.isEmpty() ? R.string.clearing_by_app_none
                    : R.string.clearing_by_app_note)));
            for (ClearForecast.App each : forecast.apps) {
                addSwitchFor(each.app, getResources().getQuantityString(R.plurals.clearing_would_go, each.cleared,
                        each.cleared));
            }
        }
        if (state == ClearingState.OFF && look != null) {
            content.addView(rows.header(R.string.clearing_switch));
            int whyNot = whyNot();
            if (whyNot != 0) {
                content.addView(rows.note(getString(whyNot)));
            } else {
                View row = rows.action(R.string.clearing_start, getString(R.string.clearing_start_summary),
                        this::askToStart);
                CoveredTaps.guard(row);
                content.addView(row);
            }
        }
        rows.groupIntoCards(content);
    }

    /** Why it cannot be switched on now, or 0. */
    private int whyNot() {
        if (Guardian.status(this) == GuardianState.Status.NOT_SET_UP
                || Guardian.status(this) == GuardianState.Status.SWITCHED_OFF) {
            return R.string.clearing_no_access;
        }
        if (HiddenWords.now(this) == null) {
            return R.string.clearing_no_sentence;
        }
        return look.forecast == null ? R.string.clearing_not_ready : 0;
    }

    private void suggest(ClearForecast forecast) {
        content.addView(rows.header(R.string.clearing_suggest));
        content.addView(rows.note(getString(R.string.clearing_suggest_note)));
        names.forEach((app, name) -> {
            if (look.rules.leavesOut(app) || !Clearer.canBeOpened(this, app)) {
                return;
            }
            switch (ImportantApps.of(name, forecast.sentCodes.contains(app))) {
                case BANK:
                    addSwitchFor(app, getString(R.string.clearing_bank));
                    break;
                case SIGN_IN:
                    addSwitchFor(app, getString(R.string.clearing_sign_in));
                    break;
                case SENT_A_CODE:
                    addSwitchFor(app, getString(R.string.clearing_sent_code));
                    break;
                case NONE:
                default:
                    break;
            }
        });
        content.addView(rows.note(getString(R.string.clearing_think_of)));
    }

    /** One tap puts all of an app on the white list, or takes it off. */
    private void addSwitchFor(String app, String about) {
        OwnerLists.Entry entry = OwnerLists.Entry.app(app);
        boolean white = look.lists.of(entry) == OwnerLists.Verdict.WHITE;
        View row = rows.toggle(nameOf(app), about, white, on -> {
            if (SystemClock.elapsedRealtime() - movedAt >= NO_TAPS_AFTER_MOVE_MS) { // Else it may be for another one.
                questions.change(lists -> on ? lists.with(entry, true) : lists.without(entry));
            }
        });
        CoveredTaps.guard(row);
        content.addView(row);
    }

    private String nameOf(String app) {
        String name = names.get(app);
        return name != null ? name : GuardianLogActivity.nameOf(getPackageManager(), app);
    }

    // ---- Switching it on ------------------------------------------------------------------

    private void askToStart() {
        boolean empty = look.lists.white().isEmpty();
        List<String> words = new ArrayList<>();
        words.add(getString(R.string.clearing_ask));
        if (empty) {
            words.add(getString(R.string.clearing_ask_empty));
        }
        questions.ask(new AlertDialog.Builder(this)
                .setTitle(R.string.clearing_start)
                .setMessage(String.join("\n\n", words))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(empty ? R.string.clearing_start_empty : R.string.clearing_start_yes,
                        (dialog, which) -> OwnerCheck.ask(this, R.string.clearing, R.string.guarded_prompt_subtitle,
                                () -> GuardianLog.startClearing(this, empty,
                                        GuardianLogActivity.told(this, this::refresh)),
                                GuardianLogActivity.told(this, this::refresh))));
    }
}
