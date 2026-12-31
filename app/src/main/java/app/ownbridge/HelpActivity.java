// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * Says what our words mean, behind the "?" beside them. Each subject has one page, and every "?" about it
 * opens that page, so the words cannot drift apart. The texts must say what OwnBridge does today.
 */
public final class HelpActivity extends LookedActivity {
    private static final String SUBJECT = "subject";

    /** Titles and texts, two by two, under the name of the page and its first words. */
    enum Subject {
        LEVELS(R.string.help_levels, R.string.help_levels_intro,
                R.string.level_ring, R.string.help_ring,
                R.string.level_buzz, R.string.help_buzz,
                R.string.level_show, R.string.help_show,
                R.string.level_digest, R.string.help_digest,
                R.string.level_left_alone, R.string.help_left_alone),
        STATUS(R.string.help_status, R.string.help_status_intro,
                R.string.awake, R.string.help_awake,
                R.string.waking, R.string.help_waking,
                R.string.asleep, R.string.help_asleep,
                R.string.needs_you, R.string.help_needs_you,
                R.string.switched_off, R.string.help_switched_off,
                R.string.not_set_up, R.string.help_not_set_up),
        STORES(R.string.help_stores, R.string.help_stores_intro,
                R.string.working_store, R.string.help_working_store,
                R.string.guarded, R.string.help_safety_settings,
                R.string.private_store, R.string.help_private_store,
                R.string.help_key_title, R.string.help_key),
        SUMMARY(R.string.help_summary, R.string.help_summary_intro,
                R.string.help_order_title, R.string.help_order,
                R.string.summary_reminders, R.string.help_summary_reminders,
                R.string.summary_for_you, R.string.help_summary_for_you,
                R.string.summary_people, R.string.help_summary_people,
                R.string.summary_rest, R.string.help_summary_rest,
                R.string.help_summary_folds_title, R.string.help_summary_folds,
                R.string.help_summary_lines_title, R.string.help_summary_lines,
                R.string.help_summary_buttons_title, R.string.help_summary_buttons,
                R.string.help_summary_later_title, R.string.help_summary_later,
                R.string.help_summary_notice_title, R.string.help_summary_notice,
                R.string.help_summary_seen_title, R.string.help_summary_seen,
                R.string.help_summary_count_title, R.string.help_summary_count,
                R.string.help_summary_not_title, R.string.help_summary_not,
                R.string.help_summary_kept_title, R.string.help_summary_kept),
        /** What still comes through must be what {@link ClearRules} says. */
        QUIET(R.string.quiet, R.string.help_quiet_intro,
                R.string.help_quiet_through_title, R.string.help_quiet_through,
                R.string.help_quiet_sound_title, R.string.help_quiet_sound,
                R.string.help_quiet_end_title, R.string.help_quiet_end,
                R.string.help_quiet_watch_title, R.string.help_quiet_watch,
                R.string.help_quiet_limits_title, R.string.help_quiet_limits),
        /** Its order is the same words as in {@link #SUMMARY}, so the two cannot say different things. */
        LISTS(R.string.help_lists, R.string.help_lists_intro,
                R.string.help_order_title, R.string.help_order,
                R.string.help_lists_whatsapp_title, R.string.help_lists_whatsapp,
                R.string.help_lists_uber_title, R.string.help_lists_uber,
                R.string.help_lists_chats_title, R.string.help_lists_chats,
                R.string.help_lists_noisy_title, R.string.help_lists_noisy,
                R.string.help_lists_always_title, R.string.help_lists_always,
                R.string.help_lists_now_title, R.string.help_lists_now),
        /** What still comes through must be what {@link ClearRules} says, and in the same order. */
        CLEARING(R.string.clearing, R.string.help_clearing_intro,
                R.string.help_clearing_stays_title, R.string.help_clearing_stays,
                R.string.help_clearing_goes_title, R.string.help_clearing_goes,
                R.string.help_clearing_stop_title, R.string.help_clearing_stop,
                R.string.help_clearing_off_title, R.string.help_clearing_off,
                R.string.help_quiet_sound_title, R.string.help_clearing_sound,
                R.string.help_quiet_watch_title, R.string.help_quiet_watch,
                R.string.help_quiet_limits_title, R.string.help_clearing_limits);

        final int name;
        final int intro;
        final int[] pairs;

        Subject(int name, int intro, int... pairs) {
            this.name = name;
            this.intro = intro;
            this.pairs = pairs;
        }
    }

    static void open(Activity from, Subject subject) {
        from.startActivity(new Intent(from, HelpActivity.class).putExtra(SUBJECT, subject.ordinal()));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        SettingsRows rows;
        LinearLayout content;
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.help_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        Subject[] all = Subject.values();
        int asked = getIntent().getIntExtra(SUBJECT, 0);
        Subject subject = all[asked >= 0 && asked < all.length ? asked : 0];
        content.addView(rows.title(subject.name, this::finish));
        content.addView(rows.note(getString(subject.intro)));
        for (int i = 0; i < subject.pairs.length; i += 2) {
            content.addView(rows.words(subject.pairs[i], subject.pairs[i + 1]));
        }
        rows.groupIntoCards(content);
    }
}
