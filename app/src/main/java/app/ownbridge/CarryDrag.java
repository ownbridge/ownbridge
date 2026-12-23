// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.view.View;

/**
 * A finger carrying a widget or an icon about the desktop after a long press. While the finger
 * moves, the thing follows it and floats above the rest. When the finger lets go, the thing is put
 * back where it was, and the desktop is told which cell the finger chose. If the choice is
 * allowed, the desktop is drawn again with the thing in its new place.
 */
final class CarryDrag implements LongPressFrame.Drag {
    /** What the desktop does with the end of a carry. */
    interface Drop {
        /** The finger let go over this cell, as the top left cell of the thing. */
        void dropped(int col, int row);

        /** The finger lifted without having carried it anywhere. */
        void notCarried();

        /** The finger is over this point of the screen while carrying. */
        default void fingerAt(float screenX, float screenY) {
        }

        /**
         * The finger let go over this point of the screen. True if that was somewhere that takes
         * the thing in another way (a bin), and the cell is not to be looked at.
         */
        default boolean dropInBin(float screenX, float screenY) {
            return false;
        }

        /** The carry is over, however it ended. */
        default void ended() {
        }

        /** The finger has moved far enough that the thing is being carried, not just pressed. */
        default void carrying() {
        }
    }

    private static final int LIFT_DP = 24;

    private final View thing;
    private final DesktopGrid grid;
    private final DesktopPlan.Cells cells;
    private final Drop drop;
    private final float lift;
    private boolean started;
    private float fingerX;
    private float fingerY;

    CarryDrag(View thing, DesktopGrid grid, DesktopPlan.Cells cells, Drop drop) {
        this.thing = thing;
        this.grid = grid;
        this.cells = cells;
        this.drop = drop;
        lift = LIFT_DP * thing.getResources().getDisplayMetrics().density;
    }

    @Override
    public void fingerAt(float screenX, float screenY) {
        fingerX = screenX;
        fingerY = screenY;
        drop.fingerAt(screenX, screenY);
    }

    @Override
    public void moved(float dx, float dy) {
        if (!started) {
            started = true;
            drop.carrying();
        }
        thing.setTranslationX(dx);
        thing.setTranslationY(dy);
        // Raised, not reordered: the parent is in the middle of handing out this touch.
        thing.setTranslationZ(lift);
    }

    @Override
    public void dropped(float dx, float dy, boolean carried) {
        started = false;
        putBack();
        if (!carried) {
            drop.ended();
            drop.notCarried();
            return;
        }
        boolean inBin = drop.dropInBin(fingerX, fingerY);
        drop.ended();
        if (inBin) {
            return;
        }
        drop.dropped(cells.col + Math.round(dx / grid.cellWidthPx()),
                cells.row + Math.round(dy / grid.cellHeightPx()));
    }

    @Override
    public void cancelled() {
        started = false;
        putBack();
        drop.ended();
    }

    private void putBack() {
        thing.setTranslationX(0);
        thing.setTranslationY(0);
        thing.setTranslationZ(0);
    }
}
