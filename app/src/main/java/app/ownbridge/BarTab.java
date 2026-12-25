// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/** One tab as the bar and its drawer show it, whether it is OwnBridge's own or the owner's. */
final class BarTab {
    /** What its widgets are saved under. */
    final String id;
    final String name;
    /** The line under the name in the drawer. Often empty. */
    final String job;
    final int viewId;
    final int symbol;
    /** How big the symbol's file is drawn. */
    final int symbolDp;
    /** Whether it is the owner's, to change or remove. */
    final boolean isOwners;

    BarTab(String id, String name, String job, int viewId, int symbol, int symbolDp,
            boolean isOwners) {
        this.id = id;
        this.name = name;
        this.job = job;
        this.viewId = viewId;
        this.symbol = symbol;
        this.symbolDp = symbolDp;
        this.isOwners = isOwners;
    }

    /** Whether both would be drawn the same on the bar. */
    boolean looksLike(BarTab other) {
        return id.equals(other.id) && name.equals(other.name) && symbol == other.symbol;
    }
}
