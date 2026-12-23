// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlarmManager;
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
 * alarm. Below that, each of OwnBridge's services has a place for its status. None is built yet, so
 * all are grey and say so. Other apps' widgets do not go here. It needs no permission: Android tells any app
 * when the next alarm clock goes off.
 */
final class InfoStrip {
    private final Activity home;
    private final View strip;
    private final TextView alarm;
    private final LinearLayout services;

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
