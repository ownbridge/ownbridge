// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Context;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Set;
import java.util.function.Consumer;

/** Says how Quiet stands, and asks for how long. The pages, the home screen and our own notification share the words. */
final class QuietWords {
    /** What the owner can choose. */
    private static final int[] HOURS = {1, 4, QuietTimes.MOST_HOURS};

    private QuietWords() {
    }

    /** Only the time if it is today. */
    static String clock(Context context, long time) {
        return DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME | (DateUtils.isToday(time) ? 0
                : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL));
    }

    /** How many, and until when. No names, because this is on the lock screen too. */
    static String brief(Context context, QuietTimes times) {
        int many = times.apps().size();
        return context.getResources().getQuantityString(R.plurals.quiet_apps_until, many, many,
                clock(context, times.lastEnd()));
    }

    /** How long there is left, in whole minutes, and never none. */
    static String left(Context context, long until) {
        int minutes = (int) Math.max(1, (until - System.currentTimeMillis() + 59_999) / 60_000);
        String rest = context.getResources().getQuantityString(R.plurals.quiet_minutes, minutes % 60, minutes % 60);
        if (minutes < 60) {
            return rest;
        }
        String hours = context.getResources().getQuantityString(R.plurals.quiet_hours, minutes / 60, minutes / 60);
        return minutes % 60 == 0 ? hours : context.getString(R.string.quiet_hours_and, hours, rest);
    }

    /** Why Quiet cannot start on this phone now, or 0. */
    static int whyNot(Context context) {
        return !Guardian.hasAccess(context) ? R.string.quiet_no_access
                : HiddenWords.now(context) == null ? R.string.quiet_no_sentence : 0;
    }

    /**
     * Asks for how long, and starts it. The question says what of the owner's own white list goes silent too.
     *
     * @param lists the owner's lists, or null if they are not known
     * @param show puts the question on the screen
     * @param told gets what went wrong, or an empty text
     */
    static void ask(Context page, String app, String name, QuietTimes now, OwnerLists lists,
            Consumer<AlertDialog.Builder> show, Consumer<String> told) {
        boolean more = now.has(app);
        String[] choices = new String[HOURS.length];
        for (int i = 0; i < HOURS.length; i++) {
            long until = now.untilWith(app, HOURS[i], GuardianLog.moment());
            choices[i] = page.getResources().getQuantityString(more ? R.plurals.quiet_more_hours
                    : R.plurals.quiet_for_hours, HOURS[i], HOURS[i], clock(page, until));
        }
        LinearLayout top = new LinearLayout(page);
        top.setOrientation(LinearLayout.VERTICAL);
        int side = px(page, 24);
        top.setPadding(side, px(page, 20), side, px(page, 8));
        top.addView(text(page, page.getString(R.string.quiet_ask, name), 20));
        String about = page.getString(R.string.quiet_ask_about);
        String important = whiteOf(page, app, lists);
        top.addView(text(page, important.isEmpty() ? about : about + "\n\n" + important, 14));
        show.accept(new AlertDialog.Builder(page)
                .setCustomTitle(top)
                .setItems(choices, (dialog, which) -> GuardianLog.startQuiet(page, app, HOURS[which], told))
                .setNegativeButton(android.R.string.cancel, null));
    }

    /** What of this app is on the white list and goes silent too, or empty. */
    static String whiteOf(Context context, String app, OwnerLists lists) {
        if (lists == null) {
            return context.getString(R.string.quiet_lists_unknown);
        }
        int chats = 0;
        boolean rest = false;
        for (OwnerLists.Entry each : lists.white()) {
            if (each.app.equals(app)) {
                chats += each.what == OwnerLists.What.CHAT ? 1 : 0;
                rest |= each.what != OwnerLists.What.CHAT;
            }
        }
        if (chats > 0) {
            return context.getResources().getQuantityString(R.plurals.quiet_also_chats, chats, chats);
        }
        return rest ? context.getString(R.string.quiet_also_white) : "";
    }

    /** Whether something of this app keeps coming back, so that it is left on the screen. */
    static String insists(Context context, String app, Set<String> insisting) {
        return insisting.contains(app) ? " " + context.getString(R.string.quiet_insists) : "";
    }

    private static TextView text(Context context, String words, int size) {
        TextView view = new TextView(context);
        view.setText(words);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(context.getColor(R.color.text));
        view.setPadding(0, 0, 0, px(context, 8));
        return view;
    }

    private static int px(Context context, int dips) {
        return Math.round(dips * context.getResources().getDisplayMetrics().density);
    }
}
