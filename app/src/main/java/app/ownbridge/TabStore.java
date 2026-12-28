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
 * Which tabs there are, with their names and icons, and which of them are off the bar, kept on the
 * phone. The order is kept apart ({@link LookStore#barOrder}), as ids only. Until the owner changes
 * something, only what is off is saved here and the tabs are those of {@link Drawer}.
 *
 * <p>"All" is every tab there is. "Shown" is those on the bar. Whatever keeps, saves or brings back
 * widgets must use all of them, or the widgets of a tab that is off are lost.
 *
 * <p>0.3.134 and before do not know what is off, and show all of the owner's tabs. 0.3.52 and before know
 * none of these keys, nor that a widget can be in the histories of two places, so they may give back one
 * that was carried into a tab.
 */
final class TabStore {
    private static final String OWN = "tabs.own";
    private static final String REMOVED = "tabs.removed";
    private static final String GONE = "tabs.gone";
    private static final String NEXT = "tabs.next";
    private static final String OFF = "tabs.off";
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
        List<TabBook.Own> own = own();
        List<String> off = offIds(own, saved.getString(OFF, null));
        int fixedOn = 0;
        for (Drawer each : Drawer.values()) {
            fixedOn += each.isFixed() && !off.contains(each.name()) ? 1 : 0;
        }
        String removed = saved.getString(REMOVED, "");
        boolean isOwn = own.stream().anyMatch(each -> each.id.equals(removed)); // Only by damage.
        return new TabBook(fixedOn, own, off,
                BarOrder.isId(removed) && !isOwn && !Drawer.isFixed(removed) ? read(removed) : null,
                saved.getInt(NEXT, 1));
    }

    private List<TabBook.Own> own() {
        List<TabBook.Own> own = new ArrayList<>();
        String text = saved.getString(OWN, null);
        List<String> ids = text == null ? new ArrayList<>() : TabBook.readIds(text);
        for (Drawer each : Drawer.values()) {
            if (each.isFixed()) {
                ids.remove(each.name());
            } else if (text == null || (ids.isEmpty() && !text.isEmpty())) {
                own.add(read(each.name())); // Never changed, or damaged: the tabs of the first day.
            }
        }
        for (String id : ids) {
            own.add(read(id));
        }
        return own;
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
        List<String> off = offIds();
        off.remove(removed == null ? "" : removed.id);
        edit.putString(OFF, String.join(",", offIds(book.own(), String.join(",", off))));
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
        boolean inUse = Drawer.isFixed(id)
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
     *
     * @param off the tabs that are off, or null for a file of an older build, which does not say. The
     *     home screen then decides, as on the first start after an update
     */
    static void write(Map<String, Object> look, List<TabBook.Own> own, List<String> off) {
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
        if (off != null) {
            look.put(OFF, String.join(",", off));
        }
    }

    /** Whether this is saved for the tabs. */
    static boolean isForTabs(String key) {
        return key.startsWith("tabs.") || key.startsWith(NAME) || key.startsWith(ICON);
    }

    // ---- On the bar and off it -----------------------------------------------------------

    /** The tabs that are off the bar. */
    List<String> offIds() {
        return offIds(own(), saved.getString(OFF, null));
    }

    private List<String> offIds(List<TabBook.Own> own, String savedOff) {
        return TabsOff.of(order(own), Drawer::isFixed, savedOff);
    }

    /**
     * Writes down which tabs are off, if that was never done or is not possible any more. The home
     * screen does this before it draws, so that moving tabs later does not change which one it was.
     *
     * @return the tabs that went off by this, for the owner to know. Usually none
     */
    List<BarTab> settleOff() {
        String old = saved.getString(OFF, null);
        List<String> off = offIds();
        if (!String.join(",", off).equals(old)) {
            saved.edit().putString(OFF, String.join(",", off)).commit();
        }
        off.removeAll(TabBook.readIds(old == null ? "" : old));
        List<BarTab> gone = all();
        gone.removeIf(each -> !off.contains(each.id));
        return gone;
    }

    /** Whether the owner may switch a tab on now, or off. */
    boolean maySwitch(boolean on) {
        return TabsOff.maySwitch(on, shownIds().size());
    }

    /** Puts a tab on the bar or takes it off. Nothing else about it changes. */
    void switchTo(String id, boolean on) {
        List<String> off = offIds();
        if (on != off.contains(id) || !allIds().contains(id) || !maySwitch(on)) {
            return;
        }
        if (on) {
            off.remove(id);
        } else {
            off.add(id);
        }
        saved.edit().putString(OFF, String.join(",", off)).apply();
    }

    // ---- What the bar shows --------------------------------------------------------------

    /** The ids of all tabs, on the bar and off it, in the owner's order. */
    private List<String> order(List<TabBook.Own> own) {
        List<String> left = new ArrayList<>();
        List<String> right = new ArrayList<>();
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
        return BarOrder.newcomerFirst(BarOrder.of(left, look.tabOrder(false), right, look.tabOrder(true),
                look.barOrder()), Drawer.SUMMARY.name(), look.barOrder());
    }

    /** Every tab there is, on the bar and off it, in the owner's order. */
    List<BarTab> all() {
        List<TabBook.Own> own = own();
        List<BarTab> tabs = new ArrayList<>();
        for (String id : order(own)) {
            tabs.add(tab(id, own));
        }
        return tabs;
    }

    List<String> allIds() {
        return order(own());
    }

    /** The tabs on the bar, in the owner's order. */
    List<BarTab> shown() {
        List<BarTab> tabs = all();
        List<String> off = offIds();
        tabs.removeIf(each -> off.contains(each.id));
        return tabs;
    }

    List<String> shownIds() {
        List<String> ids = allIds();
        ids.removeAll(offIds());
        return ids;
    }

    /**
     * The tabs whose drawer the owner can open now, for something new to land in. OwnBridge's own also
     * open from above the pinned apps, so they count when they are off, or the whole bar is.
     */
    List<BarTab> withinReach() {
        List<BarTab> tabs = all();
        List<String> off = offIds();
        tabs.removeIf(each -> each.isOwners && (!look.barIsOn() || off.contains(each.id)));
        return tabs;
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
