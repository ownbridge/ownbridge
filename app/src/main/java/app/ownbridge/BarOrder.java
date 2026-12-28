// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The order of the tabs on the floating bar. Plain Java, so it can be tested on a computer.
 *
 * <p>What is saved is the tabs' ids with commas between them, and nothing else. An id is letters,
 * digits and underscores only ({@link #isId}). It never changes once made, because widgets are saved
 * under it. The owner may call a tab anything, so a name must never be part of this text: names and
 * icons are kept under keys of their own (see {@link TabStore}).
 *
 * <p>Before the bar, tabs were saved as two orders, one for each side of the screen. The first start
 * puts the left ones first and then the right ones. Those two old orders are only read.
 */
final class BarOrder {
    private BarOrder() {
    }

    /** The tabs to show, in order. {@code saved} is empty until the owner first moves a tab on the bar. */
    static List<String> of(List<String> left, String savedLeft, List<String> right, String savedRight,
            String saved) {
        List<String> usual = new ArrayList<>(TabOrder.apply(left, savedLeft));
        usual.addAll(TabOrder.apply(right, savedRight));
        return TabOrder.apply(usual, saved);
    }

    /**
     * What to save for this order. Ids in the old text that are not on the bar, such as a tab that
     * was removed and may come back, or one from a later build, are kept at the end.
     */
    static String format(List<String> shown, String saved) {
        List<String> all = new ArrayList<>(shown);
        for (String each : saved.split(",")) {
            String id = DrawerIds.current(each);
            if (isId(id) && !all.contains(id)) {
                all.add(id);
            }
        }
        return TabOrder.format(all);
    }

    /**
     * A tab that came with an update stands first until the owner moves a tab. After that its place is
     * in {@code saved}, like that of any other.
     */
    static List<String> newcomerFirst(List<String> order, String id, String saved) {
        List<String> next = new ArrayList<>(order);
        if (!TabBook.readIds(saved).contains(id) && next.remove(id)) {
            next.add(0, id);
        }
        return next;
    }

    /**
     * The order of all tabs after the owner changed that of the ones on the bar. A tab that is off
     * keeps its place between the others, for when it is switched on again.
     */
    static List<String> merged(List<String> all, List<String> onTheBar) {
        List<String> next = new ArrayList<>();
        Iterator<String> moved = onTheBar.iterator();
        for (String each : all) {
            next.add(onTheBar.contains(each) && moved.hasNext() ? moved.next() : each);
        }
        moved.forEachRemaining(next::add);
        return next;
    }

    static boolean isId(String text) {
        return text.matches("[A-Za-z0-9_]+");
    }

    /** The order after the tab at one place is carried to another. */
    static <T> List<T> moved(List<T> order, int from, int to) {
        List<T> next = new ArrayList<>(order);
        next.add(to, next.remove(from));
        return next;
    }
}
