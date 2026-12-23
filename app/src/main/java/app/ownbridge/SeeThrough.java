// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * How see-through a drawer or panel is allowed to be. A floor keeps the text readable: even at the
 * most, the background is still 40% solid. Plain Java, so it can be tested on a computer.
 */
final class SeeThrough {
    static final int MIN_PERCENT = 0;
    static final int MAX_PERCENT = 60;
    static final int STEP_PERCENT = 5;
    /** Finer for the floating bar, which starts at 32%. */
    static final int BAR_STEP_PERCENT = 4;

    private SeeThrough() {
    }

    static int clamp(int percent) {
        return Math.max(MIN_PERCENT, Math.min(MAX_PERCENT, percent));
    }

    /**
     * The alpha (0 to 255) to give a background, on top of the alpha its own colour already has.
     * 0% see-through is 255, which leaves the background as it was drawn.
     */
    static int alpha(int percent) {
        return Math.round(255 * (100 - clamp(percent)) / 100f);
    }
}
