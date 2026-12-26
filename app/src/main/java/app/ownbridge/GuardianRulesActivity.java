// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Guardian's rules: in which apps it may hide something one day, and which chats get another level
 * than usual. A rule decides what the owner does not get to see, so only the owner may change one. That is
 * asked once for each visit to the page.
 *
 * <p>The names of chats are strangers' words. They stand between quotes, and nobody can take a picture.
 */
public final class GuardianRulesActivity extends LookedActivity {
    /** The newest ones. Those with a rule are always there too. */
    private static final int MOST_CHATS = 100;

    /** A chat from the log, or one that has a rule. */
    private static final class Chat {
        final String app;
        final long id;
        final String name;
        final boolean group;

        Chat(String app, long id, String name, boolean group) {
            this.app = app;
            this.id = id;
            this.name = name;
            this.group = group;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private SettingsRows rows;
    private LinearLayout content;
    /** It was the owner who opened this page, or came back to it. Ends as soon as it is left. */
    private boolean ownerIsHere;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.guardian_rules_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        content.addView(rows.title(R.string.guardian_rules, this::finish));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onStart() {
        super.onStart();
        ownerIsHere = false; // Also if an answer came after the page was left.
    }

    @Override
    protected void onStop() {
        ownerIsHere = false;
        super.onStop();
    }

    // ---- What is shown --------------------------------------------------------------------

    private void refresh() {
        GuardianAppsActivity.findApps(this, (look, names) -> main.post(() -> {
            if (!isDestroyed()) {
                render(look, names);
            }
        }));
    }

    /** @param names the apps by their package, in the order of their names */
    private void render(GuardianLog.Look look, Map<String, String> names) {
        content.removeAllViews();
        content.addView(rows.title(R.string.guardian_rules, this::finish));
        content.addView(rows.note(getString(R.string.guardian_rules_intro)));
        if (!look.trouble.isEmpty()) {
            content.addView(rows.note(getString(R.string.guardian_log_trouble, look.trouble)));
        } else if (look.rules == null) {
            content.addView(rows.action(R.string.guardian_rules_unknown,
                    getString(R.string.guardian_rules_unknown_summary),
                    () -> startActivity(new Intent(this, GuardianLogActivity.class))));
        }
        if (look.rules != null) {
            showChats(look, names);
            showApps(look.rules, names);
        }
        rows.groupIntoCards(content);
    }

    private void showChats(GuardianLog.Look look, Map<String, String> names) {
        content.addView(rows.header(R.string.section_rules_chats,
                () -> HelpActivity.open(this, HelpActivity.Subject.LEVELS)));
        List<Chat> chats = chatsOf(look);
        content.addView(rows.note(getString(chats.isEmpty()
                ? R.string.rules_chats_none : R.string.rules_chats_note)));
        for (Chat chat : chats) {
            GuardianRules.Chat chosen = look.rules.chat(chat.id);
            LogEntry.Level now = look.rules.levelOf(chat.app, chat.id, chat.group,
                    NoticeRules.usualLevel(chat.group));
            String name = chat.name.isEmpty() ? getString(R.string.rules_chat_unnamed)
                    : getString(R.string.log_quoted, OneLine.inQuotes(chat.name));
            String app = OneLine.inQuotes(names.getOrDefault(chat.app, chat.app));
            View row = rows.action(name, getString(chosen == null
                    ? R.string.rules_chat_usual : R.string.rules_chat_chosen, app,
                    getString(GuardianLogActivity.wordFor(now))), () -> askLevel(chat, name, chosen));
            CoveredTaps.guard(row);
            content.addView(row);
        }
    }

    /** One for each chat, the newest first, and then those that have a rule and are not in the log. */
    private static List<Chat> chatsOf(GuardianLog.Look look) {
        Map<Long, Chat> chats = new LinkedHashMap<>();
        for (LogEntry each : look.entries) {
            Chat before = chats.get(each.chatId);
            boolean better = before == null ? chats.size() < MOST_CHATS || look.rules.chat(each.chatId) != null
                    : before.name.isEmpty() && !each.who.isEmpty(); // Its newest line may have kept no words.
            if (each.chatId != 0 && better && !look.rules.leavesOut(each.app)) {
                chats.put(each.chatId, new Chat(each.app, each.chatId, each.who,
                        each.group || before != null && before.group));
            }
        }
        for (GuardianRules.Chat each : look.rules.chats()) {
            chats.putIfAbsent(each.id, new Chat(each.app, each.id, each.name, each.group));
        }
        return new ArrayList<>(chats.values());
    }

    private void showApps(GuardianRules rules, Map<String, String> names) {
        content.addView(rows.header(R.string.section_rules_apps));
        content.addView(rows.note(getString(R.string.rules_apps_note)));
        names.forEach((app, name) -> {
            if (!rules.leavesOut(app)) {
                View row = rows.toggle(name, getString(rules.mayHide(app)
                        ? R.string.rules_may_hide : R.string.rules_only_log), rules.mayHide(app),
                        may -> change(now -> now.withMayHide(app, may)));
                CoveredTaps.guard(row);
                content.addView(row);
            }
        });
    }

    // ---- What the owner can do ------------------------------------------------------------

    private void askLevel(Chat chat, String name, GuardianRules.Chat chosen) {
        List<LogEntry.Level> levels = GuardianRules.levelsFor(chat.group);
        String[] words = new String[levels.size() + 1];
        words[0] = getString(R.string.rules_level_usual,
                getString(GuardianLogActivity.wordFor(NoticeRules.usualLevel(chat.group))));
        for (int i = 0; i < levels.size(); i++) {
            words[i + 1] = getString(GuardianLogActivity.wordFor(levels.get(i)));
        }
        // None is marked if the chat has a level that it could not get now, so any choice still counts.
        int now = chosen == null ? 0 : levels.contains(chosen.level) ? levels.indexOf(chosen.level) + 1 : -1;
        AlertDialog question = new AlertDialog.Builder(this)
                .setTitle(name)
                .setSingleChoiceItems(words, now, (dialog, which) -> {
                    dialog.dismiss();
                    if (which != now) {
                        change(rules -> which == 0 ? rules.withoutChat(chat.id)
                                : rules.withChat(new GuardianRules.Chat(chat.app, chat.id, chat.name,
                                        chat.group, levels.get(which - 1))));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        question.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); // It has the name in it.
        question.show();
        CoveredTaps.guard(question);
    }

    private void change(GuardianLog.RuleChange change) {
        if (ownerIsHere) {
            GuardianLog.changeRules(this, change, GuardianLogActivity.told(this, this::refresh));
            return;
        }
        OwnerCheck.ask(this, R.string.guardian_rules, R.string.guarded_prompt_subtitle, () -> {
            ownerIsHere = true;
            GuardianLog.changeRules(this, change, GuardianLogActivity.told(this, this::refresh));
        }, GuardianLogActivity.told(this, this::refresh));
    }
}
