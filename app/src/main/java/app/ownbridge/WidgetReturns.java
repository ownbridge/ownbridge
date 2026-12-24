// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Decides when a widget may be given back to Android: only once the layout without it is safely on
 * the phone. The other way round, an app that stops in between starts again with a saved layout that
 * points at widgets Android has already deleted.
 *
 * Stopping after the save and before the last widget is given back leaves Android holding a widget that
 * nothing uses. That costs a little room and does no harm, so it is not looked for.
 *
 * If saving fails, the widgets are kept, and given back with the next change that does get saved.
 * Plain Java, so the order is tested on a computer.
 */
final class WidgetReturns {
    /** Held by no version any more, but not given back yet, because the layout was not saved. */
    private final Set<Integer> waiting = new HashSet<>();

    /**
     * Saves a change of the layout, then gives back the widgets it let go of.
     *
     * @param before every widget that was held before the change
     * @param now every widget that is held after it
     * @param saveNow saves and waits. True if the change is on the phone. Only used when there is
     *     something to give back, because it holds up the screen for a moment
     * @param saveSoon saves without waiting
     * @param giveBack deletes one widget in Android, for good
     * @return false if the change was not saved
     */
    boolean settle(Set<Integer> before, Set<Integer> now, BooleanSupplier saveNow, Runnable saveSoon,
            IntConsumer giveBack) {
        waiting.addAll(before);
        waiting.removeAll(now); // Also one that came back since, by undo.
        if (waiting.isEmpty()) {
            saveSoon.run();
            return true;
        }
        if (!saveNow.getAsBoolean()) {
            return false;
        }
        for (int id : waiting) {
            giveBack.accept(id);
        }
        waiting.clear();
        return true;
    }
}
