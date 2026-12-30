// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;

/**
 * The sign on the home screen that a reminder is set: the icon of the app whose message comes back first, with a small
 * clock. For more than one reminder there is a number beside the clock. A tap opens the Summary at what waits there.
 *
 * <p>It only shows what {@link GuardianLog#summaryCount} knows already, and never has the store opened for it. So it is
 * not there until somebody could look, and it goes once the reminder has come.
 */
final class ReminderIcon {
    private final Activity home;
    private final HomeSign sign;

    ReminderIcon(Activity home) {
        this.home = home;
        sign = new HomeSign(home, R.id.reminder_icon, R.drawable.ic_clock, R.drawable.ic_summary,
                () -> SummaryActivity.openAtLater(home), this::look);
    }

    void show() {
        sign.follow();
    }

    void stop() {
        sign.stop();
    }

    private void look() {
        SummaryCount count = GuardianLog.summaryCount();
        if (count.reminders == 0) {
            sign.hide();
            return;
        }
        String time = QuietWords.clock(home, count.remindAt);
        sign.draw(count.remindApp, count.reminders == 1 ? "" : Integer.toString(count.reminders),
                home.getResources().getQuantityString(R.plurals.reminder_icon_says, count.reminders, count.reminders,
                        GuardianLogActivity.nameOf(home.getPackageManager(), count.remindApp), time));
    }
}
