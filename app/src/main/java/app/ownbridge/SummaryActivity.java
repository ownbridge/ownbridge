// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.graphics.Insets;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * The Summary's page, opened from its icon above the pinned apps. What came in will be listed here, the
 * important things first. For now it only says so, and leads to the owner's widgets.
 */
public final class SummaryActivity extends LookedActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        SettingsRows rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setId(R.id.summary_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        content.addView(rows.title(R.string.summary, this::finish));
        content.addView(rows.note(getString(R.string.summary_empty)));
        content.addView(rows.action(R.string.your_widgets, getString(R.string.your_widgets_summary),
                () -> HomeActivity.showDrawer(this, Drawer.SUMMARY)));
        rows.groupIntoCards(content);
    }
}
