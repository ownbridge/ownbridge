// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * OwnBridge's own space above the pinned and most used apps. It says the time, the date and the next
 * alarm. Below that are the four fixed ways into OwnBridge itself: Summary, Guardian, Assistant and
 * Librarian. They always show, also when a tab or the whole bar is off. A tap on the first two opens
 * their page, and on the other two, which have no page yet, their drawer. Each has its status under it.
 * Only the Guardian's light means something. The Summary's stays grey and says how much waits. Below them is a
 * box for what OwnBridge has to tell, such as that the Guardian is asleep (see {@link News}). When there is
 * nothing it says so in a softer colour, and "All quiet" only if everything is known to be well. Other apps' widgets
 * do not go here. It needs no permission: Android tells any app when the next alarm clock goes off.
 */
final class InfoStrip {
    private static final long LOOK_AGAIN_MS = 1000;

    private final Activity home;
    private final View strip;
    private final TextView alarm;
    private final LinearLayout services;
    private final TextView newsBox;
    private final View guardian;
    private final TextView summaryWords;
    private final Runnable lookAgain = this::lookAgainIfSeen;
    /** What the Guardian's place says now, or null before the first time. */
    private GuardianState.Status shown;
    private News news = News.NONE;
    /** The words for the same trouble differ when the owner stops clearing. */
    private ClearingState clearing = ClearingState.OFF;

    /** @param openDrawer shuts the panel and opens the drawer of one of OwnBridge's own tabs */
    InfoStrip(Activity home, Consumer<Drawer> openDrawer) {
        this.home = home;
        strip = home.findViewById(R.id.info_strip);
        alarm = home.findViewById(R.id.info_alarm);
        services = home.findViewById(R.id.info_services);
        summaryWords = addPlace(R.id.place_summary, Drawer.SUMMARY, R.string.nothing_yet,
                () -> home.startActivity(new Intent(home, SummaryActivity.class)))
                .findViewById(R.id.service_status);
        guardian = addPlace(R.id.place_guardian, Drawer.GUARDIAN, R.string.not_set_up,
                () -> home.startActivity(new Intent(home, GuardianActivity.class)));
        addPlace(R.id.place_assistant, Drawer.ASSISTANT, R.string.comes_later,
                () -> openDrawer.accept(Drawer.ASSISTANT));
        addPlace(R.id.place_librarian, Drawer.LIBRARIAN, R.string.comes_later,
                () -> openDrawer.accept(Drawer.LIBRARIAN));
        newsBox = home.findViewById(R.id.news);
        newsBox.setOnClickListener(view -> {
            if (strip.isShown() && news.isTrouble()) {
                home.startActivity(new Intent(home, pageFor(news)));
            }
        });
        showNews();
        // In the order of the phone's own region, and short, to stay on one line beside the time.
        String date = ShortDate.shorten(
                DateFormat.getBestDateTimePattern(Locale.getDefault(), ShortDate.PARTS));
        TextClock day = home.findViewById(R.id.info_date);
        day.setFormat12Hour(date);
        day.setFormat24Hour(date);
    }

    /** Adds a place with this icon, name and status. Its light is grey until something sets it. */
    private View addPlace(int id, Drawer which, int status, Runnable onTap) {
        View place = home.getLayoutInflater().inflate(R.layout.service_place, services, false);
        place.setId(id);
        ((ImageView) place.findViewById(R.id.service_icon)).setImageResource(which.symbol);
        ((TextView) place.findViewById(R.id.service_name)).setText(which.label);
        ((TextView) place.findViewById(R.id.service_status)).setText(status);
        place.setOnClickListener(view -> {
            if (strip.isShown()) { // Not after a swipe that has just shut the panel.
                onTap.run();
            }
        });
        services.addView(place);
        return place;
    }

    /** The alarm, the four places and the box take touches for their tap, so they hand the panel its swipes. */
    void passSwipesTo(SwipeListener.Gestures panel) {
        newsBox.setOnTouchListener(new SwipeListener(home, false, panel));
        alarm.setOnTouchListener(new SwipeListener(home, false, panel));
        for (int i = 0; i < services.getChildCount(); i++) {
            services.getChildAt(i).setOnTouchListener(new SwipeListener(home, false, panel));
        }
    }

    /** Shows or hides the strip. The alarm is read again each time it is shown. */
    void show(boolean on) {
        strip.setVisibility(on ? View.VISIBLE : View.GONE);
        services.setVisibility(on ? View.VISIBLE : View.GONE);
        newsBox.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            showAlarm();
            followGuardian();
        } else {
            strip.removeCallbacks(lookAgain);
        }
    }

    /** Shows how the Guardian is, and looks again every second while the owner can see it. */
    private void followGuardian() {
        StoreWatch.follow(home);
        GuardianState.Status now = Guardian.status(home);
        News newest = newsNow(home, now);
        ClearingState clearingNow = GuardianLog.clearingNow(home);
        if (now != shown || newest != news || clearingNow != clearing) {
            shown = now;
            clearing = clearingNow;
            news = newest;
            boolean needsOwner = now == GuardianState.Status.AWAKE && news.needsOwner();
            ((TextView) guardian.findViewById(R.id.service_status)).setText(
                    needsOwner ? R.string.needs_you : GuardianActivity.words(now));
            ((TextView) guardian.findViewById(R.id.service_name)).setCompoundDrawablesRelativeWithIntrinsicBounds(
                    needsOwner ? R.drawable.light_attention : light(now), 0, 0, 0);
            showNews();
        }
        showSummary(GuardianLog.summaryCount(), now, newest == News.ALL_QUIET);
        strip.removeCallbacks(lookAgain);
        // It stops by itself once the panel is shut or home is left. Showing the strip starts it again.
        strip.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    private void showSummary(SummaryCount count, GuardianState.Status status, boolean allWell) {
        String words = wordsFor(home, count, status, allWell);
        if (!words.contentEquals(summaryWords.getText())) { // It is asked every second.
            summaryWords.setText(words);
        }
    }

    private static String wordsFor(Context context, SummaryCount count, GuardianState.Status status,
            boolean allWell) {
        switch (count.says(status, allWell)) {
            case FOR_YOU:
                return context.getString(R.string.summary_count_for_you, count.forYou);
            case NEW:
                return context.getString(R.string.summary_count_new, count.waiting);
            case NOTHING_NEW:
                return context.getString(R.string.summary_count_none);
            case NOTHING_YET:
                return context.getString(R.string.nothing_yet);
            case NOT_KNOWN:
            default:
                return context.getString(R.string.summary_count_not_known);
        }
    }

    /** What to tell now. The Guardian's page asks this too, so the two never say different things. */
    static News newsNow(Context context, GuardianState.Status status) {
        LogWatch.State log = GuardianLog.follow(context);
        return News.of(status, StoreWatch.last(), StoreWatch.looked(), log, GuardianLog.rulesNow(),
                GuardianLog.clearingNow(context), GuardianLog.allIsRead());
    }

    /** The words stand on the panel itself, like the status above them. Without trouble they cannot be tapped. */
    private void showNews() {
        boolean trouble = news.isTrouble();
        newsBox.setText(wordsFor(home, news));
        newsBox.setTextColor(home.getColor(trouble ? R.color.text : R.color.hint));
        // Never a box round it, or it looks like a second place to search. Trouble answers a press.
        newsBox.setBackgroundResource(trouble ? R.drawable.place_press : 0);
        newsBox.setCompoundDrawablesRelativeWithIntrinsicBounds(trouble ? R.drawable.light_attention : 0, 0, 0, 0);
        newsBox.setMinimumHeight(Math.round((trouble ? 48 : 32) * home.getResources().getDisplayMetrics().density));
        newsBox.setClickable(trouble);
    }

    /** How clearing really stands, for every page that says so. */
    static ClearingState clearingNow(Context context) {
        GuardianState.Status status = Guardian.status(context);
        return GuardianLog.clearingNow(context).with(status, newsNow(context, status));
    }

    /** Every trouble also pauses clearing, and then the owner must know that everything rings. */
    static String wordsFor(Context context, News news) {
        String words = context.getString(wordsFor(news));
        return news.isTrouble() && news != News.CLEARING_PAUSED && news != News.CLEARING_WITHOUT_ACCESS
                && GuardianLog.clearingNow(context) != ClearingState.OFF
                ? context.getString(R.string.news_with_clearing, words) : words;
    }

    private static int wordsFor(News news) {
        switch (news) {
            case NONE:
                return R.string.news_none;
            case ALL_QUIET:
                return R.string.news_all_quiet;
            case ASLEEP:
                return R.string.guardian_asleep_warning;
            case STORE_TROUBLE:
                return R.string.store_trouble_warning;
            case LOG_STOPPED:
                return R.string.news_log_stopped;
            case RULES_LOST:
                return R.string.news_rules_lost;
            case LISTS_LOST:
                return R.string.news_lists_lost;
            case CLEARING_PAUSED:
                return R.string.news_clearing_paused;
            case CLEARING_WITHOUT_ACCESS:
                return R.string.news_clearing_without_access;
            case RULES_NOT_TRUSTED:
            default:
                return R.string.news_rules_old;
        }
    }

    static Class<? extends Activity> pageFor(News news) {
        switch (news) {
            case ASLEEP:
            case CLEARING_WITHOUT_ACCESS:
                return GuardianActivity.class;
            case LOG_STOPPED:
            case RULES_LOST:
                return GuardianLogActivity.class;
            case LISTS_LOST:
                return GuardianListsActivity.class;
            case CLEARING_PAUSED:
                return ClearingActivity.class;
            case STORE_TROUBLE:
            case RULES_NOT_TRUSTED:
            default:
                return StorageActivity.class;
        }
    }

    private void lookAgainIfSeen() {
        if (strip.isShown() && strip.getWindowVisibility() == View.VISIBLE) {
            followGuardian();
        }
    }

    /** Colour is for status only. Grey, an empty ring, is for what is not running and need not be. */
    private static int light(GuardianState.Status status) {
        switch (status) {
            case AWAKE:
                return R.drawable.light_good;
            case ASLEEP:
                return R.drawable.light_attention;
            default:
                return R.drawable.light_off;
        }
    }

    /**
     * A small alarm clock and the time. A screen reader says "Alarm" instead. A tap opens the app that set it, with the
     * link that this app gave to Android for that. So it needs no permission.
     */
    private void showAlarm() {
        showAlarm(home.getSystemService(AlarmManager.class).getNextAlarmClock());
    }

    /** @param next or null if there is none */
    void showAlarm(AlarmManager.AlarmClockInfo next) {
        PendingIntent itsApp = next == null ? null : next.getShowIntent();
        boolean opens = itsApp != null && itsApp.isActivity();
        alarm.setOnClickListener(!opens ? null : view -> {
            if (strip.isShown() && !LinkOpener.open(home, itsApp)) {
                Toast.makeText(home, R.string.cannot_open, Toast.LENGTH_SHORT).show();
            }
        });
        alarm.setClickable(opens);
        alarm.setBackgroundResource(opens ? R.drawable.place_press : 0);
        if (next == null) {
            alarm.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
            alarm.setText(R.string.no_alarm);
            alarm.setContentDescription(null);
            return;
        }
        long when = next.getTriggerTime();
        String time = DateFormat.getTimeFormat(home).format(new Date(when));
        alarm.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_alarm, 0, 0, 0);
        if (NextAlarm.needsDay(System.currentTimeMillis(), when)) {
            String day = new SimpleDateFormat("EEE", Locale.getDefault()).format(new Date(when));
            alarm.setText(home.getString(R.string.day_and_time, day, time));
            alarm.setContentDescription(home.getString(R.string.alarm_on_day, day, time));
        } else {
            alarm.setText(time);
            alarm.setContentDescription(home.getString(R.string.alarm_at, time));
        }
    }
}
