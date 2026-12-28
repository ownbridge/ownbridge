// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The questions with which the owner adds, changes, removes and brings back tabs: from the menu of
 * the floating bar, by holding a tab, or from its drawer. What may be done is up to {@link TabBook}.
 */
final class TabEditor {
    private static final int ICONS_IN_A_ROW = 5;
    private static final int ICON_PLACE_DP = 48;
    private static final int ICON_PAD_DP = 12;
    private static final int SIDE_DP = 24;
    private static final int TOP_DP = 8;

    private final Activity home;
    private final TabStore tabs;
    private final WidgetDesk desk;
    private final Runnable changed;
    private final float dp;

    /** The runnable is called after any change to the tabs. */
    TabEditor(Activity home, TabStore tabs, WidgetDesk desk, Runnable changed) {
        this.home = home;
        this.tabs = tabs;
        this.desk = desk;
        this.changed = changed;
        dp = home.getResources().getDisplayMetrics().density;
        letGoOfGone();
    }

    /** Puts what can be done with the tabs in the bar's menu. */
    void addChoices(List<String> labels, List<Boolean> enabled, List<Runnable> actions) {
        TabBook book = tabs.book();
        boolean room = book.hasRoom();
        labels.add(home.getString(room ? R.string.add_tab : book.own().size() < TabBook.MOST_OWN
                ? R.string.add_tab_full : R.string.add_tab_most));
        enabled.add(room);
        actions.add(this::askNew);

        labels.add(home.getString(R.string.edit_tab));
        enabled.add(!book.own().isEmpty());
        actions.add(this::askWhich);

        TabBook.Own removed = book.removed();
        if (removed != null) {
            // Never the advice to remove one: that is how the waiting tab goes for good.
            labels.add(home.getString(room ? R.string.bring_back_tab
                    : book.own().size() < TabBook.MOST_OWN ? R.string.bring_back_full : R.string.bring_back_most,
                    tabs.nameOf(removed)));
            enabled.add(room);
            actions.add(this::bringBack);
        }
    }

    // ---- What the owner decided ----------------------------------------------------------

    void add(String name, TabIcon icon) {
        TabBook book = tabs.book();
        if (book.add(name, icon.name(), desk::knows) != null) {
            tabs.save(book, null);
            changed.run();
        }
    }

    void change(TabBook.Own tab, String name, TabIcon icon) {
        TabBook book = tabs.book();
        String clean = TabBook.cleanName(name);
        // The first name of a tab we named is not saved, so that it follows the phone's language.
        boolean first = Drawer.named(tab.id) != null && clean.equals(tabs.firstNameOf(tab));
        book.change(tab.id, first ? "" : clean, icon.name());
        tabs.save(book, null);
        changed.run();
    }

    /**
     * The list is saved before any widget is let go, so a stop in between can lose none in use. The
     * next start then lets go of the rest.
     */
    void remove(TabBook.Own tab) {
        TabBook book = tabs.book();
        TabBook.Own gone = book.remove(tab.id);
        List<String> before = tabs.shownIds();
        tabs.save(book, gone);
        letGoOfGone();
        for (BarTab each : tabs.shown()) {
            if (!before.contains(each.id)) { // The bar never has fewer than three.
                Toast.makeText(home, home.getString(R.string.tab_is_back_on, TabsOff.LEAST, each.name),
                        Toast.LENGTH_LONG).show();
            }
        }
        changed.run();
    }

    private void letGoOfGone() {
        String gone = tabs.gone();
        if (gone != null && desk.forget(gone)) {
            tabs.goneIsDone(); // Not before it is saved. Otherwise the next start tries again.
        }
    }

    void bringBack() {
        TabBook book = tabs.book();
        if (book.bringBack()) {
            tabs.save(book, null);
            changed.run();
        }
    }

    // ---- The questions -------------------------------------------------------------------

    private void askNew() {
        ask(R.string.add_tab, R.string.add, "", "", firstUnusedIcon(), null, this::add);
    }

    private TabIcon firstUnusedIcon() {
        List<TabIcon> used = new ArrayList<>();
        for (TabBook.Own each : tabs.book().own()) {
            used.add(tabs.iconOf(each));
        }
        for (TabIcon each : TabIcon.values()) {
            if (!used.contains(each)) {
                return each;
            }
        }
        return TabIcon.NOTES;
    }

    private void askWhich() {
        List<TabBook.Own> own = new ArrayList<>();
        for (BarTab shown : tabs.all()) { // In the order of the bar, with those that are off.
            for (TabBook.Own each : tabs.book().own()) {
                if (each.id.equals(shown.id)) {
                    own.add(each);
                }
            }
        }
        List<String> off = tabs.offIds();
        String[] labels = new String[own.size()];
        Drawable[] icons = new Drawable[own.size()];
        boolean[] enabled = new boolean[own.size()];
        for (int i = 0; i < labels.length; i++) {
            String name = tabs.nameOf(own.get(i));
            labels[i] = off.contains(own.get(i).id) ? home.getString(R.string.tab_that_is_off, name) : name;
            icons[i] = home.getDrawable(tabs.iconOf(own.get(i)).symbol);
            enabled[i] = true;
        }
        ChoiceDialog.show(home, home.getString(R.string.which_tab), labels, enabled, icons,
                Drawer.LINE_DP, which -> askChange(own.get(which)));
    }

    /** What the owner can do with the tab that was held. */
    void askAbout(String id) {
        TabBook.Own tab = own(id);
        if (tab == null) {
            return;
        }
        String[] labels = {home.getString(R.string.tab_name_and_icon), home.getString(R.string.remove_tab)};
        ChoiceDialog.show(home, tabs.nameOf(tab), labels, new boolean[] {true, true}, which -> {
            if (which == 0) {
                askChange(tab);
            } else {
                askRemove(tab);
            }
        });
    }

    /** Asks for another name and icon, or to remove the tab. */
    void askChange(String id) {
        TabBook.Own tab = own(id);
        if (tab != null) {
            askChange(tab);
        }
    }

    private TabBook.Own own(String id) {
        for (TabBook.Own each : tabs.book().own()) {
            if (each.id.equals(id)) {
                return each;
            }
        }
        return null;
    }

    private void askChange(TabBook.Own tab) {
        ask(R.string.edit_tab, R.string.save, tabs.nameOf(tab), tabs.firstNameOf(tab), tabs.iconOf(tab),
                () -> askRemove(tab), (name, icon) -> change(tab, name, icon));
    }

    private void askRemove(TabBook.Own tab) {
        int held = desk.widgetCount(tab.id);
        StringBuilder text = new StringBuilder(held == 0 ? home.getString(R.string.tab_holds_none)
                : home.getResources().getQuantityString(R.plurals.tab_holds, held, held));
        text.append(' ').append(home.getString(R.string.tab_can_come_back));
        TabBook.Own removed = tabs.book().removed();
        if (removed != null) {
            text.append("\n\n").append(home.getString(R.string.tab_gone_for_good, tabs.nameOf(removed)));
        }
        CoveredTaps.guard(new AlertDialog.Builder(home)
                .setTitle(home.getString(R.string.remove_tab_title, tabs.nameOf(tab)))
                .setMessage(text)
                .setPositiveButton(R.string.remove_short, (shown, which) -> remove(tab))
                .setNegativeButton(android.R.string.cancel, null)
                .show());
    }

    /** A name and one of the icons. {@code remove} may be null, and then is not offered. */
    private void ask(int title, int yes, String name, String hint, TabIcon icon, Runnable remove,
            BiConsumer<String, TabIcon> done) {
        LinearLayout content = new LinearLayout(home);
        content.setOrientation(LinearLayout.VERTICAL);
        int side = Math.round(SIDE_DP * dp);
        content.setPadding(side, Math.round(TOP_DP * dp), side, 0);

        EditText field = new EditText(home);
        field.setId(R.id.tab_name_field);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setSingleLine(true);
        field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(TabBook.LONGEST_NAME)});
        field.setText(name);
        field.setHint(hint.isEmpty() ? home.getString(R.string.tab_name) : hint);
        content.addView(field);

        TabIcon[] chosen = {icon};
        List<ImageButton> buttons = new ArrayList<>();
        LinearLayout row = null;
        for (TabIcon each : TabIcon.values()) {
            if (each.ordinal() % ICONS_IN_A_ROW == 0) {
                row = new LinearLayout(home);
                content.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.round(ICON_PLACE_DP * dp)));
            }
            ImageButton button = new ImageButton(home);
            button.setImageResource(each.symbol);
            button.setContentDescription(home.getString(each.label));
            button.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = Math.round(ICON_PAD_DP * dp);
            button.setPadding(pad, pad, pad, pad);
            button.setOnClickListener(view -> {
                chosen[0] = each;
                mark(buttons, each);
            });
            buttons.add(button);
            row.addView(button, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        mark(buttons, icon);

        ScrollView scroll = new ScrollView(home); // For a low screen, or with the keyboard up.
        scroll.addView(content);
        AlertDialog.Builder dialog = new AlertDialog.Builder(home)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton(yes, (shown, which) ->
                        done.accept(field.getText().toString(), chosen[0]))
                .setNegativeButton(android.R.string.cancel, null);
        if (remove != null) {
            dialog.setNeutralButton(R.string.remove_tab, (shown, which) -> remove.run());
        }
        dialog.show();
    }

    /** A ring round the chosen icon. A screen reader is told too. */
    private void mark(List<ImageButton> buttons, TabIcon chosen) {
        for (int i = 0; i < buttons.size(); i++) {
            boolean on = i == chosen.ordinal();
            GradientDrawable round = new GradientDrawable();
            round.setCornerRadius(100 * dp);
            round.setStroke(Math.round(2 * dp), home.getColor(on ? R.color.art_line
                    : android.R.color.transparent));
            buttons.get(i).setBackground(round);
            buttons.get(i).setSelected(on);
        }
    }
}
