// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.List;

/**
 * The order of the tabs on the floating bar. Plain Java, so it can be tested on a computer.
 *
 * <p>What is saved is the tabs' ids with commas between them, and nothing else. An id is letters,
 * digits and underscores only ({@link #isId}). It never changes once made, because widgets are saved
 * under it. The owner may call a tab anything, so a name must never be part of this text: a tab that
 * the owner adds (the next build) keeps its name and icon under keys of its own.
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
     * What to save for this order. Ids in the old text that this build does not know, such as a tab
     * added by a later one, are kept at the end, so that going back a version loses nobody's place.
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

    static boolean isId(String text) {
        return text.matches("[A-Za-z0-9_]+");
    }

    /** The order after the tab at one place is carried to another. */
    static List<String> moved(List<String> order, int from, int to) {
        List<String> next = new ArrayList<>(order);
        next.add(to, next.remove(from));
        return next;
    }
}
