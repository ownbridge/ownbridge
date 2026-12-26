// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * OwnBridge's own space above the pinned and most used apps. It says the time, the date and the next
 * alarm. Below that, each of OwnBridge's services has a place for its status. Only the Guardian is
 * built, and a tap on its place opens its page. The Assistant and the Librarian are grey and say that they
 * come later. The last place is a ring without words, kept free. Below them is a box for what OwnBridge has to
 * tell, such as that the Guardian is asleep (see {@link News}). When there is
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
    private final Runnable lookAgain = this::lookAgainIfSeen;
    /** What the Guardian's place says now, or null before the first time. */
    private GuardianState.Status shown;
    private News news = News.NONE;

    InfoStrip(Activity home) {
        this.home = home;
        strip = home.findViewById(R.id.info_strip);
        alarm = home.findViewById(R.id.info_alarm);
        services = home.findViewById(R.id.info_services);
        View guardian = addPlace(R.string.guardian, R.string.not_set_up);
        guardian.setBackgroundResource(R.drawable.place_press);
        guardian.setMinimumHeight(Math.round(48 * home.getResources().getDisplayMetrics().density));
        guardian.setOnClickListener(view -> {
            if (strip.isShown()) { // Not after a swipe that has just shut the panel.
                home.startActivity(new Intent(home, GuardianActivity.class));
            }
        });
        addPlace(R.string.assistant, R.string.comes_later);
        addPlace(R.string.librarian, R.string.comes_later);
        addPlace(0, 0).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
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

    /** Adds a place for a service, grey, with these words. Zero is for none. */
    private View addPlace(int name, int status) {
        View place = home.getLayoutInflater().inflate(R.layout.service_place, services, false);
        ((TextView) place.findViewById(R.id.service_name)).setText(name == 0 ? "" : home.getString(name));
        ((TextView) place.findViewById(R.id.service_status)).setText(
                status == 0 ? "" : home.getString(status));
        services.addView(place);
        return place;
    }

    /** The Guardian's place and the box take touches for their tap, so they hand the panel its swipes. */
    void passSwipesTo(SwipeListener.Gestures panel) {
        newsBox.setOnTouchListener(new SwipeListener(home, false, panel));
        services.getChildAt(0).setOnTouchListener(new SwipeListener(home, false, panel));
    }

    /** Shows or hides the strip. The alarm is read again each time it is shown. */
    void show(boolean on) {
        strip.setVisibility(on ? View.VISIBLE : View.GONE);
        services.setVisibility(on ? View.VISIBLE : View.GONE);
        newsBox.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            alarm.setText(alarmWords());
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
        if (now != shown || newest != news) {
            shown = now;
            news = newest;
            boolean needsOwner = now == GuardianState.Status.AWAKE && news.needsOwner();
            View place = services.getChildAt(0);
            ((TextView) place.findViewById(R.id.service_status)).setText(
                    needsOwner ? R.string.needs_you : GuardianActivity.words(now));
            ((TextView) place.findViewById(R.id.service_name)).setCompoundDrawablesRelativeWithIntrinsicBounds(
                    needsOwner ? R.drawable.light_attention : light(now), 0, 0, 0);
            showNews();
        }
        strip.removeCallbacks(lookAgain);
        // It stops by itself once the panel is shut or home is left. Showing the strip starts it again.
        strip.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    /** What to tell now. The Guardian's page asks this too, so the two never say different things. */
    static News newsNow(Context context, GuardianState.Status status) {
        LogWatch.State log = GuardianLog.follow(context);
        return News.of(status, StoreWatch.last(), StoreWatch.looked(), log, GuardianLog.rulesNow());
    }

    /** The words stand on the panel itself, like the status above them. Without trouble they cannot be tapped. */
    private void showNews() {
        boolean trouble = news.isTrouble();
        newsBox.setText(wordsFor(news));
        newsBox.setTextColor(home.getColor(trouble ? R.color.text : R.color.hint));
        // Never a box round it, or it looks like a second place to search. Trouble answers a press.
        newsBox.setBackgroundResource(trouble ? R.drawable.place_press : 0);
        newsBox.setCompoundDrawablesRelativeWithIntrinsicBounds(trouble ? R.drawable.light_attention : 0, 0, 0, 0);
        newsBox.setMinimumHeight(Math.round((trouble ? 48 : 32) * home.getResources().getDisplayMetrics().density));
        newsBox.setClickable(trouble);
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
            case RULES_NOT_TRUSTED:
            default:
                return R.string.news_rules_old;
        }
    }

    private static Class<? extends Activity> pageFor(News news) {
        switch (news) {
            case ASLEEP:
                return GuardianActivity.class;
            case LOG_STOPPED:
            case RULES_LOST:
                return GuardianLogActivity.class;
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

    private String alarmWords() {
        AlarmManager.AlarmClockInfo next =
                home.getSystemService(AlarmManager.class).getNextAlarmClock();
        if (next == null) {
            return home.getString(R.string.no_alarm);
        }
        long when = next.getTriggerTime();
        String time = DateFormat.getTimeFormat(home).format(new Date(when));
        if (!NextAlarm.needsDay(System.currentTimeMillis(), when)) {
            return home.getString(R.string.alarm_at, time);
        }
        String day = new SimpleDateFormat("EEE", Locale.getDefault()).format(new Date(when));
        return home.getString(R.string.alarm_on_day, day, time);
    }
}
