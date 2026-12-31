// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupWindow;
import android.widget.TextView;

/**
 * What the three dots at the top of the Summary open: the tools and settings that are not used every day, so the
 * messages have the rest of the page. Each line closes it. A tap beside it or back only closes the menu.
 */
final class SummaryMenu {
    private static final int WIDTH_DP = 280;
    private static final int HEIGHT_OFF_PAGE_DP = 6;

    private final Activity page;
    private final View lines;
    /** The menu that is open, or null. */
    private PopupWindow shown;

    SummaryMenu(Activity page) {
        this.page = page;
        lines = page.getLayoutInflater().inflate(R.layout.summary_menu, null);
    }

    void on(int line, Runnable action) {
        lines.findViewById(line).setOnClickListener(view -> {
            close();
            action.run();
        });
    }

    /** @param clearing how clearing stands now, in words */
    void show(View dots, String clearing) {
        close();
        ((TextView) lines.findViewById(R.id.summary_menu_clearing)).setText(
                page.getString(R.string.log_line, page.getString(R.string.clearing), clearing));
        float dp = page.getResources().getDisplayMetrics().density;
        PopupWindow menu = new PopupWindow(lines, Math.round(WIDTH_DP * dp),
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        menu.setBackgroundDrawable(page.getDrawable(R.drawable.drawer_menu));
        menu.setElevation(HEIGHT_OFF_PAGE_DP * dp);
        menu.setOnDismissListener(() -> shown = null);
        shown = menu;
        menu.showAsDropDown(dots, 0, 0, Gravity.END);
    }

    void close() {
        if (shown != null) {
            shown.dismiss();
        }
    }

    /** A line of the open menu, or null while it is shut. For the tests. */
    View line(int id) {
        return shown == null ? null : lines.findViewById(id);
    }
}
