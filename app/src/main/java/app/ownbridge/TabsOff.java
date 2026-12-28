// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Which tabs are off the floating bar. Plain Java, so it can be tested on a computer.
 *
 * <p>Off is not removed: a tab that is off keeps its widgets, name, icon and place. At most
 * {@link TabBook#MOST} tabs are on the bar, and at least {@link #LEAST}. For fewer, the owner switches
 * the whole bar off.
 */
final class TabsOff {
    static final int LEAST = 3;

    private TabsOff() {
    }

    /**
     * The tabs that are off. What was saved is followed as far as the limits allow. With too many on
     * the bar, the last of the owner's own go off. With too few, the first come back on.
     *
     * @param order every tab there is, in the order of the bar
     * @param isFixed whether a tab is one of OwnBridge's own
     * @param saved ids with commas between them, or null if none were ever saved. That is so on a
     *     fresh install, on the first start after an update, and after loading a file of an older build
     */
    static List<String> of(List<String> order, Predicate<String> isFixed, String saved) {
        List<String> off = saved == null ? new ArrayList<>() : TabBook.readIds(saved);
        off.retainAll(order);
        for (int i = order.size() - 1; i >= 0 && order.size() - off.size() > TabBook.MOST; i--) {
            String each = order.get(i);
            if (!isFixed.test(each) && !off.contains(each)) {
                off.add(each);
            }
        }
        for (String each : order) {
            if (order.size() - off.size() >= LEAST) {
                break;
            }
            off.remove(each);
        }
        return off;
    }

    /** Whether one more tab may be switched on, or off, with this many on the bar now. */
    static boolean maySwitch(boolean on, int onTheBar) {
        return on ? onTheBar < TabBook.MOST : onTheBar > LEAST;
    }
}
