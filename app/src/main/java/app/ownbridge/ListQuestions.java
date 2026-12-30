// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Asks on which of the owner's lists something belongs, and puts it there. The page with the lists and the Summary
 * both ask it, in the same words. What is on a list decides what the owner sees first, so only the owner may change
 * that. It is asked once for each visit to the page.
 */
final class ListQuestions {
    private final LookedActivity page;
    private final UnaryOperator<String> appName;
    private final Runnable changed;
    /** It was the owner who opened this page, or came back to it. Ends as soon as it is left. */
    private boolean ownerIsHere;
    /** The last question that was asked, so that it does not outlive the page. */
    AlertDialog question;

    /**
     * @param appName the name of an app, by its package
     * @param changed what to do after a change, or after one that did not work
     */
    ListQuestions(LookedActivity page, UnaryOperator<String> appName, Runnable changed) {
        this.page = page;
        this.appName = appName;
        this.changed = changed;
    }

    /** Call it when the page comes and when it goes. An answer can come after it was left. */
    void forgetOwner() {
        ownerIsHere = false;
    }

    void close() {
        if (question != null) {
            question.dismiss();
        }
    }

    // ---- Words ----------------------------------------------------------------------------

    /** What stands in bold. The words of others are between quotes, and an app's own name is not. */
    String nameOf(OwnerLists.Entry entry) {
        if (entry.what == OwnerLists.What.APP) {
            return appName.apply(entry.app);
        }
        if (entry.name.isEmpty()) {
            return page.getString(entry.what == OwnerLists.What.CHAT ? R.string.rules_chat_unnamed
                    : R.string.lists_kind_unnamed);
        }
        return page.getString(R.string.log_quoted, OneLine.inQuotes(entry.name));
    }

    String about(OwnerLists.Entry entry) {
        switch (entry.what) {
            case CHAT:
                return page.getString(entry.group ? R.string.lists_group_of : R.string.lists_chat_of,
                        appName.apply(entry.app));
            case KIND:
                return page.getString(R.string.lists_kind_of, appName.apply(entry.app));
            case APP:
            default:
                return page.getString(R.string.lists_whole_app);
        }
    }

    private static int wordFor(OwnerLists.Verdict place) {
        switch (place) {
            case WHITE:
                return R.string.lists_white;
            case BLACK:
                return R.string.lists_black;
            case NEITHER:
            default:
                return R.string.lists_neither;
        }
    }

    // ---- Questions ------------------------------------------------------------------------

    /** @param lists as they are now */
    void askWhere(OwnerLists.Entry entry, OwnerLists lists) {
        List<OwnerLists.Verdict> places = new ArrayList<>();
        places.add(OwnerLists.Verdict.WHITE);
        if (entry.mayBeBlack()) {
            places.add(OwnerLists.Verdict.BLACK);
        }
        places.add(OwnerLists.Verdict.NEITHER);
        String[] words = new String[places.size()];
        for (int i = 0; i < words.length; i++) {
            words[i] = page.getString(wordFor(places.get(i)));
        }
        int now = places.indexOf(lists.of(entry));
        ask(new AlertDialog.Builder(page)
                .setTitle(page.getString(R.string.lists_ask, nameOf(entry), about(entry)))
                .setSingleChoiceItems(words, now, (dialog, which) -> {
                    dialog.dismiss();
                    if (which != now) {
                        OwnerLists.Verdict chosen = places.get(which);
                        change(all -> chosen == OwnerLists.Verdict.NEITHER ? all.without(entry)
                                : all.with(entry, chosen == OwnerLists.Verdict.WHITE));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null));
    }

    void ask(AlertDialog.Builder made) {
        question = made.create();
        question.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); // It can have a name in it.
        question.show();
        CoveredTaps.guard(question);
    }

    void change(GuardianLog.ListChange change) {
        asOwner(() -> GuardianLog.changeLists(page, change, GuardianLogActivity.told(page, changed)));
    }

    void asOwner(Runnable work) {
        if (ownerIsHere) {
            work.run();
            return;
        }
        OwnerCheck.ask(page, R.string.lists, R.string.guarded_prompt_subtitle, () -> {
            ownerIsHere = true;
            work.run();
        }, GuardianLogActivity.told(page, changed));
    }
}
