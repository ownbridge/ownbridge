// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.IntentSender;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import app.ownbridge.link.Answer;

/**
 * The page about Comms, the small app that goes online for OwnBridge: whether it is there, its key, and the
 * two tests with a made-up message.
 */
public final class CommsActivity extends LookedActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private SettingsRows rows;
    private LinearLayout content;
    /** Null until Comms, or its absence, has been looked at. */
    private CommsLink.Status status;
    /** What the last test said, or empty. */
    private String tested = "";
    private boolean testing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.comms_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        look();
    }

    private void look() {
        CommsLink.status(this, found -> onScreen(() -> status = found));
    }

    private void test() {
        if (testing) {
            return;
        }
        testing = true;
        tested = getString(R.string.comms_testing);
        render();
        CommsLink.test(this, answer -> onScreen(() -> {
            testing = false;
            tested = inWords(answer);
            look(); // The count for today went up.
        }));
    }

    /** Does this on the main thread and draws the page again, if it is still there. */
    private void onScreen(Runnable change) {
        main.post(() -> {
            if (!isDestroyed()) {
                change.run();
                render();
            }
        });
    }

    private void render() {
        content.removeAllViews();
        content.addView(rows.title(R.string.comms, this::finish));
        content.addView(rows.note(getString(R.string.comms_intro)));
        content.addView(rows.header(R.string.comms_section_status));
        content.addView(rows.action(R.string.comms_app, statusWords(), this::look));
        boolean ready = status != null && status.outcome == Answer.Outcome.ANSWERED;
        if (ready) {
            content.addView(rows.action(R.string.comms_key, keyWords(), this::openKeyPage));
            content.addView(rows.header(R.string.comms_section_test));
            content.addView(rows.action(R.string.comms_test,
                    tested.isEmpty() ? getString(R.string.comms_test_summary) : tested, this::test));
        }
        // Also without Comms, or a test that waits could not be switched off, nor its result read.
        if (ready || SleepTest.isOn(this) || SleepTest.last(this) != null) {
            content.addView(rows.toggle(R.string.comms_sleep_test, sleepWords(), SleepTest.isOn(this), on -> {
                SleepTest.set(this, on);
                render();
            }));
            content.addView(rows.note(getString(R.string.comms_made_up, getString(R.string.comms_test_app),
                    getString(R.string.comms_test_title), getString(R.string.comms_test_line))));
        }
        rows.groupIntoCards(content);
    }

    private String statusWords() {
        if (status == null) {
            return getString(R.string.comms_looking);
        }
        return status.outcome == Answer.Outcome.ANSWERED
                ? getString(R.string.comms_ready, status.usedToday, status.mostADay)
                : getString(words(status.outcome));
    }

    private String keyWords() {
        switch (status.key) {
            case "KEPT":
                return getString(R.string.comms_key_kept);
            case "UNREADABLE":
                return getString(R.string.comms_key_unreadable);
            default:
                return getString(R.string.comms_key_none);
        }
    }

    private String sleepWords() {
        String how = getString(R.string.comms_sleep_test_summary);
        if (SleepTest.isOn(this)) {
            return how + "\n\n" + getString(Guardian.hasAccess(this)
                    ? R.string.comms_sleep_waits : R.string.comms_sleep_needs_guardian);
        }
        SleepTest.Result last = SleepTest.last(this);
        if (last == null) {
            return how;
        }
        String sent = getString(R.string.comms_sleep_sent, DateUtils.formatDateTime(this, last.sentAt,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME), last.darkMinutes,
                getString(last.deep ? R.string.comms_sleep_deep : R.string.comms_sleep_light));
        String came = last.outcome == null ? getString(R.string.comms_sleep_no_answer_yet)
                : getString(R.string.comms_sleep_took, last.outcome == Answer.Outcome.ANSWERED
                        ? getString(R.string.comms_sleep_works) : getString(words(last.outcome)),
                        last.tookMs / 1000f);
        return how + "\n\n" + sent + " " + came;
    }

    private String inWords(Answer answer) {
        if (answer.outcome != Answer.Outcome.ANSWERED) {
            String why = getString(words(answer.outcome));
            return answer.httpStatus == 0 ? why
                    : why + " " + getString(R.string.comms_http, answer.httpStatus);
        }
        // The reason is an AI's. In quotes, so that it cannot pass for our own words.
        return getString(answer.silent ? R.string.comms_said_silent : R.string.comms_said_show,
                OneLine.inQuotes(answer.reason));
    }

    /** Why there is no answer, in words. */
    static int words(Answer.Outcome outcome) {
        switch (outcome) {
            case NO_KEY:
                return R.string.comms_no_key;
            case KEY_UNREADABLE:
                return R.string.comms_key_unreadable;
            case KEY_REFUSED:
                return R.string.comms_key_refused;
            case NO_CREDIT:
                return R.string.comms_no_credit;
            case DAY_LIMIT:
                return R.string.comms_day_limit;
            case NO_NETWORK:
                return R.string.comms_no_network;
            case TOO_SLOW:
                return R.string.comms_too_slow;
            case SERVICE_BUSY:
                return R.string.comms_service_busy;
            case ODD_ANSWER:
                return R.string.comms_odd_answer;
            case TOO_MANY:
                return R.string.comms_too_many;
            case OTHER_VERSION:
                return R.string.comms_other_version;
            case COMMS_MISSING:
                return R.string.comms_missing;
            case COMMS_NOT_OURS:
                return R.string.comms_not_ours;
            case NO_CONTACT:
                return R.string.comms_no_contact;
            case NO_ANSWER:
                return R.string.comms_no_answer;
            case TOO_LATE:
                return R.string.comms_too_late;
            case FAULT:
            default:
                return R.string.comms_fault;
        }
    }

    /** Comms made this ticket to its own page. From Android 14 the app that uses it must say it may open. */
    private void openKeyPage() {
        PendingIntent ticket = status.ticket;
        try {
            if (ticket != null) {
                Bundle options = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
                }
                startIntentSender(ticket.getIntentSender(), null, 0, 0, 0, options);
                return;
            }
        } catch (IntentSender.SendIntentException | RuntimeException refused) {
            // Said below.
        }
        Toast.makeText(this, R.string.comms_key_no_page, Toast.LENGTH_LONG).show();
    }
}
