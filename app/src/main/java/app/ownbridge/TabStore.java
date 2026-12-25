// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Which tabs there are, with their names and icons, kept on the phone. The order they have on the
 * bar is kept apart ({@link LookStore#barOrder}), as ids only. Until the owner changes something,
 * nothing is saved here and the tabs are those of {@link Drawer}.
 *
 * <p>An older build knows none of these keys and shows its eight tabs. It does not know either that a
 * widget can be in the histories of two places, so it may give back one that was carried into a tab.
 */
final class TabStore {
    private static final String OWN = "tabs.own";
    private static final String REMOVED = "tabs.removed";
    private static final String GONE = "tabs.gone";
    private static final String NEXT = "tabs.next";
    private static final String NAME = "tab.name.";
    private static final String ICON = "tab.icon.";

    private final Context context;
    private final LookStore look;
    private final SharedPreferences saved;

    TabStore(Context context, LookStore look) {
        this.context = context;
        this.look = look;
        saved = context.getSharedPreferences("look", Context.MODE_PRIVATE);
    }

    // ---- The list ------------------------------------------------------------------------

    TabBook book() {
        List<TabBook.Own> own = new ArrayList<>();
        String text = saved.getString(OWN, null);
        List<String> ids = text == null ? new ArrayList<>() : TabBook.readIds(text);
        int fixed = 0;
        for (Drawer each : Drawer.values()) {
            if (each.isFixed()) {
                fixed++;
                ids.remove(each.name());
            } else if (text == null || (ids.isEmpty() && !text.isEmpty())) {
                own.add(read(each.name())); // Never changed, or damaged: the tabs of the first day.
            }
        }
        for (String id : ids) {
            own.add(read(id));
        }
        String removed = saved.getString(REMOVED, "");
        boolean isOwn = own.stream().anyMatch(each -> each.id.equals(removed)); // Only by damage.
        return new TabBook(fixed, own, BarOrder.isId(removed) && !isOwn ? read(removed) : null,
                saved.getInt(NEXT, 1));
    }

    private TabBook.Own read(String id) {
        return new TabBook.Own(id, saved.getString(NAME + id, ""), saved.getString(ICON + id, ""));
    }

    /** Saves the list, at once. {@code gone} is a tab that will never come back, or null. */
    void save(TabBook book, TabBook.Own gone) {
        SharedPreferences.Editor edit = saved.edit();
        List<String> ids = new ArrayList<>();
        for (TabBook.Own each : book.own()) {
            ids.add(each.id);
            write(edit, each);
        }
        TabBook.Own removed = book.removed();
        if (removed != null) {
            write(edit, removed);
        }
        edit.putString(OWN, String.join(",", ids))
                .putString(REMOVED, removed == null ? "" : removed.id)
                .putInt(NEXT, book.next());
        if (gone != null) {
            List<String> order = TabBook.readIds(look.barOrder());
            order.remove(gone.id);
            edit.putString(GONE, gone.id).remove(NAME + gone.id).remove(ICON + gone.id)
                    .putString(LookStore.BAR_ORDER, String.join(",", order));
        }
        edit.commit();
    }

    /** A tab that is gone for good, whose widgets were not all given back yet. Usually null. */
    String gone() {
        String id = saved.getString(GONE, "");
        TabBook book = book();
        boolean inUse = Drawer.named(id) != null && Drawer.named(id).isFixed()
                || book.removed() != null && book.removed().id.equals(id)
                || book.own().stream().anyMatch(each -> each.id.equals(id));
        return BarOrder.isId(id) && !inUse ? id : null;
    }

    void goneIsDone() {
        saved.edit().remove(GONE).apply();
    }

    private static void write(SharedPreferences.Editor edit, TabBook.Own tab) {
        edit.putString(NAME + tab.id, tab.name).putString(ICON + tab.id, tab.icon);
    }

    /**
     * The tabs of a layout file as they are saved, for {@link LayoutNext}. The number for the next new
     * tab is past every one in use, because an id is never used twice.
     */
    static void write(Map<String, Object> look, List<TabBook.Own> own) {
        List<String> ids = new ArrayList<>();
        int next = 1;
        for (TabBook.Own each : own) {
            ids.add(each.id);
            look.put(NAME + each.id, each.name);
            look.put(ICON + each.id, each.icon);
            if (each.id.matches("T[0-9]{1,8}")) {
                next = Math.max(next, Integer.parseInt(each.id.substring(1)) + 1);
            }
        }
        look.put(OWN, String.join(",", ids));
        look.put(NEXT, next);
    }

    /** Whether this is saved for the tabs. */
    static boolean isForTabs(String key) {
        return key.startsWith("tabs.") || key.startsWith(NAME) || key.startsWith(ICON);
    }

    // ---- What the bar shows --------------------------------------------------------------

    /** The tabs on the bar, in the owner's order. */
    List<BarTab> shown() {
        List<String> left = new ArrayList<>();
        List<String> right = new ArrayList<>();
        List<TabBook.Own> own = book().own();
        List<String> added = new ArrayList<>();
        for (TabBook.Own each : own) {
            added.add(each.id);
        }
        for (Drawer each : Drawer.values()) {
            if (each.isFixed() || added.remove(each.name())) {
                (each.wasOnRight ? right : left).add(each.name());
            }
        }
        right.addAll(added); // New tabs come after the ones there were.
        List<BarTab> tabs = new ArrayList<>();
        for (String id : BarOrder.of(left, look.tabOrder(false), right, look.tabOrder(true),
                look.barOrder())) {
            tabs.add(tab(id, own));
        }
        return tabs;
    }

    List<String> shownIds() {
        List<String> ids = new ArrayList<>();
        for (BarTab each : shown()) {
            ids.add(each.id);
        }
        return ids;
    }

    private BarTab tab(String id, List<TabBook.Own> own) {
        for (TabBook.Own each : own) {
            if (each.id.equals(id)) {
                Drawer first = Drawer.named(id);
                return new BarTab(id, nameOf(each), "", first == null ? View.NO_ID : first.tab,
                        iconOf(each).symbol, Drawer.LINE_DP, true);
            }
        }
        Drawer fixed = Drawer.valueOf(id);
        return new BarTab(id, context.getString(fixed.label), context.getString(fixed.job), fixed.tab,
                fixed.symbol, Drawer.OWN_DP, false);
    }

    /** What the owner called it, or what it was called at first. */
    String nameOf(TabBook.Own tab) {
        return tab.name.isEmpty() ? firstNameOf(tab) : tab.name;
    }

    /** The name it has when the owner gives it none. */
    String firstNameOf(TabBook.Own tab) {
        Drawer first = Drawer.named(tab.id);
        return context.getString(first == null ? iconOf(tab).label : first.label);
    }

    TabIcon iconOf(TabBook.Own tab) {
        TabIcon chosen = TabIcon.named(tab.icon);
        if (chosen != null) {
            return chosen;
        }
        Drawer first = Drawer.named(tab.id);
        return first == null || first.icon == null ? TabIcon.NOTES : first.icon;
    }
}
