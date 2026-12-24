// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlarmManager;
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
 * built, so the others are grey and say so. If the Guardian is asleep, a line below says so too, because
 * then messages may be missed. Other apps' widgets do not go here. It needs no permission: Android tells
 * any app when the next alarm clock goes off.
 */
final class InfoStrip {
    private static final long LOOK_AGAIN_MS = 1000;

    private final Activity home;
    private final View strip;
    private final TextView alarm;
    private final LinearLayout services;
    private final View warning;
    private final Runnable lookAgain = this::lookAgainIfSeen;
    /** What the Guardian's place says now, or null before the first time. */
    private GuardianState.Status shown;

    InfoStrip(Activity home) {
        this.home = home;
        strip = home.findViewById(R.id.info_strip);
        alarm = home.findViewById(R.id.info_alarm);
        services = home.findViewById(R.id.info_services);
        for (int label : new int[] {R.string.guardian, R.string.assistant, R.string.librarian,
                R.string.spare_place}) {
            View place = home.getLayoutInflater().inflate(R.layout.service_place, services, false);
            ((TextView) place.findViewById(R.id.service_name)).setText(label);
            services.addView(place);
        }
        warning = home.findViewById(R.id.guardian_warning);
        warning.setOnClickListener(view ->
                home.startActivity(new Intent(home, GuardianActivity.class)));
        // In the order of the phone's own region, and short, to stay on one line beside the time.
        String date = ShortDate.shorten(
                DateFormat.getBestDateTimePattern(Locale.getDefault(), ShortDate.PARTS));
        TextClock day = home.findViewById(R.id.info_date);
        day.setFormat12Hour(date);
        day.setFormat24Hour(date);
    }

    /** Shows or hides the strip. The alarm is read again each time it is shown. */
    void show(boolean on) {
        strip.setVisibility(on ? View.VISIBLE : View.GONE);
        services.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            alarm.setText(alarmWords());
            followGuardian();
        } else {
            strip.removeCallbacks(lookAgain);
            warning.setVisibility(View.GONE);
        }
    }

    /** Shows how the Guardian is, and looks again every second while the owner can see it. */
    private void followGuardian() {
        GuardianState.Status now = Guardian.status(home);
        if (now != shown) {
            shown = now;
            View place = services.getChildAt(0);
            ((TextView) place.findViewById(R.id.service_status)).setText(GuardianActivity.words(now));
            ((TextView) place.findViewById(R.id.service_name))
                    .setCompoundDrawablesRelativeWithIntrinsicBounds(light(now), 0, 0, 0);
        }
        warning.setVisibility(now == GuardianState.Status.ASLEEP ? View.VISIBLE : View.GONE);
        strip.removeCallbacks(lookAgain);
        // It stops by itself once the panel is shut or home is left. Showing the strip starts it again.
        strip.postDelayed(lookAgain, LOOK_AGAIN_MS);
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
