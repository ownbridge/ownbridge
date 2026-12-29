// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The owner's two lists, see {@link OwnerLists}: what is on them, and below that what else can go on them. A tap on a
 * row asks on which list it belongs. What is on a list decides what the owner sees first, so only the owner may change
 * that. It is asked once for each visit to the page.
 *
 * <p>The names of chats and of kinds of notification are other people's words. They stand between quotes, and nobody
 * can take a picture.
 */
public final class GuardianListsActivity extends LookedActivity {
    private static final long NO_ANSWER_AFTER_MS = 5_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Rows list = new Rows();
    private EditText search;
    /** Null until there was an answer. */
    private GuardianLog.ListsLook look;
    /** By package, in the order of the names. */
    private Map<String, String> names = Collections.emptyMap();
    /** Null for an app without one. Made on another thread than the one that shows them. */
    private volatile Map<String, Drawable> icons = Collections.emptyMap();
    private boolean unanswered;
    private final Runnable noAnswer = this::sayNoAnswer;
    /** It was the owner who opened this page, or came back to it. Ends as soon as it is left. */
    private boolean ownerIsHere;
    /** The last question that was asked, so that it does not outlive the page. */
    AlertDialog question;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        SettingsRows rows = new SettingsRows(this);
        LinearLayout page = new LinearLayout(this);
        page.setId(R.id.guardian_lists_page);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(rows.withHelp(rows.title(R.string.lists, this::finish),
                () -> HelpActivity.open(this, HelpActivity.Subject.LISTS)));
        page.addView(searchField(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48)));
        ListView all = new ListView(this);
        all.setId(R.id.guardian_lists_content);
        all.setDivider(null);
        all.setItemsCanFocus(true); // The rows answer a press themselves, so that a covered one can be refused.
        all.setAdapter(list);
        page.addView(all, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(page);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    | WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    private View searchField() {
        search = new EditText(this);
        search.setId(R.id.guardian_lists_search);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        search.setHint(R.string.lists_search);
        search.setTextSize(16);
        search.setTextColor(getColor(R.color.text));
        search.setHintTextColor(getColor(R.color.hint));
        search.setBackground(null);
        search.setPaddingRelative(px(32), 0, px(32), 0);
        search.setSaveEnabled(false); // It can be the name of a person.
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                list.show();
                ((ListView) findViewById(R.id.guardian_lists_content)).setSelection(0);
            }
        });
        return search;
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

    @Override
    protected void onDestroy() {
        main.removeCallbacks(noAnswer);
        if (question != null) {
            question.dismiss();
        }
        super.onDestroy();
    }

    // ---- Looking --------------------------------------------------------------------------

    private void refresh() {
        main.removeCallbacks(noAnswer);
        main.postDelayed(noAnswer, NO_ANSWER_AFTER_MS);
        GuardianLog.lookAtLists(this, found -> {
            Set<String> apps = new HashSet<>();
            if (found.lists != null) {
                found.lists.white().forEach(each -> apps.add(each.app));
                found.lists.black().forEach(each -> apps.add(each.app));
            }
            found.chats.forEach(each -> apps.add(each.app));
            found.kinds.forEach(each -> apps.add(each.app));
            found.offers.forEach(each -> apps.add(each.entry.app));
            GuardianAppsActivity.findNames(this, apps, named -> {
                main.post(() -> show(found, named));
                if (!icons.keySet().containsAll(named.keySet())) {
                    Map<String, Drawable> drawn = iconsOf(named.keySet()); // They come a little later than the words.
                    main.post(() -> {
                        icons = drawn;
                        list.notifyDataSetChanged();
                    });
                }
            });
        });
    }

    private Map<String, Drawable> iconsOf(Set<String> apps) {
        Map<String, Drawable> found = new HashMap<>();
        for (String app : apps) {
            try {
                found.put(app, getPackageManager().getApplicationIcon(app));
            } catch (PackageManager.NameNotFoundException | RuntimeException none) {
                found.put(app, null); // Then its row has a name only.
            }
        }
        return found;
    }

    private void show(GuardianLog.ListsLook found, Map<String, String> named) {
        main.removeCallbacks(noAnswer);
        if (!isDestroyed()) {
            unanswered = false;
            look = found;
            names = named;
            list.show();
        }
    }

    /** The phone's key store can hang, and then nobody else would say why nothing comes. */
    private void sayNoAnswer() {
        unanswered = true;
        list.show();
    }

    // ---- Words ----------------------------------------------------------------------------

    private String appName(String app) {
        return OneLine.inQuotes(names.getOrDefault(app, app));
    }

    /** What stands in bold. The words of others are between quotes, and an app's own name is not. */
    private String nameOf(OwnerLists.Entry entry) {
        if (entry.what == OwnerLists.What.APP) {
            return appName(entry.app);
        }
        if (entry.name.isEmpty()) {
            return getString(entry.what == OwnerLists.What.CHAT ? R.string.rules_chat_unnamed
                    : R.string.lists_kind_unnamed);
        }
        return getString(R.string.log_quoted, OneLine.inQuotes(entry.name));
    }

    private String about(OwnerLists.Entry entry) {
        switch (entry.what) {
            case CHAT:
                return getString(entry.group ? R.string.lists_group_of : R.string.lists_chat_of, appName(entry.app));
            case KIND:
                return getString(R.string.lists_kind_of, appName(entry.app));
            case APP:
            default:
                return getString(R.string.lists_whole_app);
        }
    }

    // ---- What the owner can do ------------------------------------------------------------

    private void askWhere(OwnerLists.Entry entry) {
        List<OwnerLists.Verdict> places = new ArrayList<>();
        places.add(OwnerLists.Verdict.WHITE);
        if (entry.mayBeBlack()) {
            places.add(OwnerLists.Verdict.BLACK);
        }
        places.add(OwnerLists.Verdict.NEITHER);
        String[] words = new String[places.size()];
        for (int i = 0; i < words.length; i++) {
            words[i] = getString(wordFor(places.get(i)));
        }
        int now = places.indexOf(look.lists.of(entry));
        ask(new AlertDialog.Builder(this)
                .setTitle(getString(R.string.lists_ask, nameOf(entry), about(entry)))
                .setSingleChoiceItems(words, now, (dialog, which) -> {
                    dialog.dismiss();
                    if (which != now) {
                        OwnerLists.Verdict chosen = places.get(which);
                        change(lists -> chosen == OwnerLists.Verdict.NEITHER ? lists.without(entry)
                                : lists.with(entry, chosen == OwnerLists.Verdict.WHITE));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null));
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

    /** What was chosen on the page "Rules". Only what the owner leaves ticked goes on a list. */
    private void askAboutOffers(List<ListChoices.Offer> offers) {
        String[] words = new String[offers.size()];
        boolean[] ticked = new boolean[offers.size()];
        for (int i = 0; i < words.length; i++) {
            ListChoices.Offer each = offers.get(i);
            words[i] = getString(each.white ? R.string.lists_offer_white : R.string.lists_offer_black,
                    nameOf(each.entry), about(each.entry));
            ticked[i] = each.white; // The black list is for all of an app, and the old choice was not.
        }
        ask(new AlertDialog.Builder(this)
                .setTitle(R.string.lists_offer_title)
                .setMultiChoiceItems(words, ticked, (dialog, which, on) -> ticked[which] = on)
                .setNegativeButton(R.string.lists_offer_later, null)
                .setNeutralButton(R.string.lists_offer_no, (dialog, which) -> change(OwnerLists::withOfferAnswered))
                .setPositiveButton(R.string.lists_offer_yes, (dialog, which) -> change(lists -> {
                    OwnerLists next = lists;
                    for (int i = 0; i < ticked.length; i++) {
                        next = ticked[i] ? next.with(offers.get(i).entry, offers.get(i).white) : next;
                    }
                    return next.withOfferAnswered();
                })));
    }

    private void confirmStartAgain() {
        ask(new AlertDialog.Builder(this)
                .setTitle(R.string.lists_lost)
                .setMessage(R.string.lists_lost_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.guardian_rules_start_again, (dialog, which) -> asOwner(() ->
                        GuardianLog.startListsAgain(this, GuardianLogActivity.told(this, this::refresh)))));
    }

    private void ask(AlertDialog.Builder made) {
        question = made.create();
        question.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); // It can have a name in it.
        question.show();
        CoveredTaps.guard(question);
    }

    private void change(GuardianLog.ListChange change) {
        asOwner(() -> GuardianLog.changeLists(this, change, GuardianLogActivity.told(this, this::refresh)));
    }

    private void asOwner(Runnable work) {
        if (ownerIsHere) {
            work.run();
            return;
        }
        OwnerCheck.ask(this, R.string.lists, R.string.guarded_prompt_subtitle, () -> {
            ownerIsHere = true;
            work.run();
        }, GuardianLogActivity.told(this, this::refresh));
    }

    private int px(int dips) {
        return Math.round(dips * getResources().getDisplayMetrics().density);
    }

    // ---- The rows -------------------------------------------------------------------------

    /** A heading, a paragraph, or something that can be tapped. */
    private static final class Row {
        final String name;
        final String about;
        final String app;
        final boolean heading;
        final Runnable tapped;

        Row(String name, String about, String app, boolean heading, Runnable tapped) {
            this.name = name;
            this.about = about;
            this.app = app;
            this.heading = heading;
            this.tapped = tapped;
        }
    }

    private final class Rows extends BaseAdapter {
        private final List<Row> shown = new ArrayList<>();

        void show() {
            shown.clear();
            String typed = search.getText().toString().trim();
            if (unanswered) {
                note(R.string.guardian_log_no_answer);
            }
            if (look != null && look.lists == null) {
                sayWhyNot();
            } else if (look != null) {
                if (!look.trouble.isEmpty()) {
                    note(getString(R.string.lists_trouble, look.trouble));
                }
                showAll(typed);
            }
            notifyDataSetChanged();
        }

        private void sayWhyNot() {
            if (look.listsAreLost) {
                action(R.string.lists_lost, R.string.lists_lost_summary,
                        GuardianListsActivity.this::confirmStartAgain);
            } else if (!look.trouble.isEmpty()) {
                note(getString(R.string.lists_trouble, look.trouble));
            } else {
                action(R.string.guardian_rules_unknown, R.string.guardian_rules_unknown_summary, () ->
                        startActivity(new Intent(GuardianListsActivity.this, GuardianLogActivity.class)));
            }
        }

        private void showAll(String typed) {
            if (typed.isEmpty()) {
                note(R.string.lists_intro);
                List<ListChoices.Offer> offers = look.offers;
                if (!offers.isEmpty()) {
                    action(R.string.lists_offer_title, R.string.lists_offer_summary, () -> askAboutOffers(offers));
                }
            }
            int before = shown.size();
            section(R.string.lists_white, R.string.lists_white_note, R.string.lists_white_none,
                    look.lists.white(), typed);
            section(R.string.lists_black, R.string.lists_black_note, R.string.lists_black_none,
                    look.lists.black(), typed);
            section(R.string.lists_chats, R.string.lists_chats_note, R.string.rules_chats_none, look.chats, typed);
            section(R.string.lists_kinds, R.string.lists_kinds_note, R.string.lists_kinds_none, look.kinds, typed);
            List<OwnerLists.Entry> apps = new ArrayList<>();
            for (String app : names.keySet()) {
                OwnerLists.Entry entry = OwnerLists.Entry.app(app);
                if (!look.rules.leavesOut(app) && look.lists.of(entry) == OwnerLists.Verdict.NEITHER) {
                    apps.add(entry);
                }
            }
            section(R.string.lists_apps, R.string.lists_apps_note, R.string.lists_apps_note, apps, typed);
            if (shown.size() == before) {
                note(R.string.lists_found_none);
            }
        }

        /** While the owner searches, a part without a match is not there at all. */
        private void section(int name, int note, int ifEmpty, List<OwnerLists.Entry> entries, String typed) {
            List<OwnerLists.Entry> found = new ArrayList<>();
            for (OwnerLists.Entry each : entries) {
                if (Search.matches(each.name, typed) || Search.matches(names.getOrDefault(each.app, each.app), typed)) {
                    found.add(each);
                }
            }
            if (found.isEmpty() && !typed.isEmpty()) {
                return;
            }
            shown.add(new Row(getString(name), getString(found.isEmpty() ? ifEmpty : note), null, true, null));
            for (OwnerLists.Entry each : found) {
                shown.add(new Row(nameOf(each), about(each), each.app, false, () -> askWhere(each)));
            }
        }

        private void note(int words) {
            note(getString(words));
        }

        private void note(String words) {
            shown.add(new Row("", words, null, false, null));
        }

        private void action(int name, int about, Runnable tapped) {
            shown.add(new Row(getString(name), getString(about), null, false, tapped));
        }

        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Row getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return false; // See setItemsCanFocus above.
        }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            LinearLayout view = reused != null ? (LinearLayout) reused : makeRow();
            Row row = shown.get(position);
            ImageView icon = (ImageView) view.getChildAt(0);
            Drawable drawn = row.app == null ? null : icons.get(row.app);
            // The same app can have many rows, and one drawing cannot be in two places.
            icon.setImageDrawable(drawn == null || drawn.getConstantState() == null ? drawn
                    : drawn.getConstantState().newDrawable(getResources()));
            icon.setVisibility(row.app == null ? View.GONE : View.VISIBLE);
            LinearLayout words = (LinearLayout) view.getChildAt(1);
            fill((TextView) words.getChildAt(0), row.name, row.heading ? 18 : 15);
            fill((TextView) words.getChildAt(1), row.about, 13);
            view.setPaddingRelative(px(32), px(row.heading ? 24 : 10), px(32), px(row.heading ? 6 : 10));
            view.setAccessibilityHeading(row.heading);
            if (row.tapped == null) {
                view.setOnClickListener(null);
                view.setClickable(false);
                view.setBackground(null);
            } else {
                view.setOnClickListener(pressed -> row.tapped.run());
                view.setBackgroundResource(new SettingsRows(GuardianListsActivity.this)
                        .ripple(android.R.attr.selectableItemBackground));
            }
            return view;
        }

        private void fill(TextView view, String words, int size) {
            view.setText(words);
            view.setTextSize(size);
            view.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        }

        private LinearLayout makeRow() {
            LinearLayout row = new LinearLayout(GuardianListsActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(px(48));
            ImageView icon = new ImageView(GuardianListsActivity.this);
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(px(32), px(32));
            place.setMarginEnd(px(16));
            row.addView(icon, place);
            LinearLayout words = new LinearLayout(GuardianListsActivity.this);
            words.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < 2; i++) {
                TextView part = new TextView(GuardianListsActivity.this);
                part.setTextColor(getColor(i == 0 ? R.color.text : R.color.hint));
                if (i == 0) {
                    part.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                }
                words.addView(part);
            }
            row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            CoveredTaps.guard(row);
            return row;
        }
    }
}
