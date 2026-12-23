// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.function.Supplier;

/**
 * The top bin as seen by a carried widget, on the desktop or in a drawer. While the finger carries
 * the widget the bin shows (without the uninstall bin, which is for apps), and letting go over it
 * takes the widget off. What "takes off" does is given by whoever made this, so one carry has one
 * of these. The bins themselves are drawn by {@link DropBins}.
 */
final class WidgetBin implements ColumnDrag.Bin {
    private final Supplier<DropBins> bins;
    private final Runnable remove;

    /**
     * @param bins the bins, which are given to the desktop and the widget desk after they are made
     * @param remove what a drop on the top bin does to the widget
     */
    WidgetBin(Supplier<DropBins> bins, Runnable remove) {
        this.bins = bins;
        this.remove = remove;
    }

    @Override
    public boolean fingerAt(float screenX, float screenY) {
        DropBins shown = bins.get();
        if (shown == null) {
            return false;
        }
        if (!shown.isShown()) {
            shown.show(R.string.remove_widget, false);
        }
        DropBins.Bin over = shown.at(screenX, screenY);
        shown.light(over);
        return over == DropBins.Bin.TOP;
    }

    @Override
    public boolean dropped(float screenX, float screenY) {
        DropBins shown = bins.get();
        if (shown == null || !shown.isShown() || shown.at(screenX, screenY) != DropBins.Bin.TOP) {
            return false;
        }
        remove.run();
        return true;
    }

    @Override
    public void ended() {
        DropBins shown = bins.get();
        if (shown != null) {
            shown.hide();
        }
    }
}
