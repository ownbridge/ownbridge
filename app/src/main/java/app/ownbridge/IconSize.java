// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * How big app icons are drawn, as a percentage of the standard size, and what that comes to in
 * pixels. Plain Java, so it can be tested on a computer.
 */
final class IconSize {
    static final int MIN_PERCENT = 50;
    static final int MAX_PERCENT = 200;
    static final int STEP_PERCENT = 10;
    static final int STANDARD_PERCENT = 100;

    private static final int STANDARD_DP = 48;
    /** Room kept between neighbouring icons, so a large icon never touches the next one. */
    private static final int CELL_SPARE_DP = 8;
    /** However narrow the columns are, an icon is never drawn smaller than this. */
    private static final int SMALLEST_DP = 24;

    /** The bottom bar is never lower than this. */
    private static final int BAR_LEAST_DP = 80;
    private static final int BAR_PLACE_LEAST_DP = 56;
    /** Space above and below the icons in the bar. */
    private static final int BAR_SPACE_DP = 16;

    private IconSize() {
    }

    /** The nearest size the settings allow. */
    static int clamp(int percent) {
        int stepped = Math.round(percent / (float) STEP_PERCENT) * STEP_PERCENT;
        return Math.max(MIN_PERCENT, Math.min(MAX_PERCENT, stepped));
    }

    /** The three sizes of the first launcher builds: 0 small, 1 medium, 2 large. */
    static int fromOldChoice(int choice) {
        if (choice == 0) {
            return 80;
        }
        return choice == 2 ? 120 : STANDARD_PERCENT;
    }

    /**
     * The icon's side in pixels. A column that is too narrow for the wanted size makes the icon
     * smaller, so a high percentage with many apps per row still looks tidy. Pass 0 as the cell
     * width when it is not known yet.
     */
    static int pixels(int percent, float density, int cellWidthPx) {
        int wanted = Math.round(STANDARD_DP * clamp(percent) / 100f * density);
        if (cellWidthPx <= 0) {
            return wanted;
        }
        int room = cellWidthPx - Math.round(CELL_SPARE_DP * density);
        int floor = Math.round(SMALLEST_DP * density);
        return Math.min(wanted, Math.max(room, floor));
    }

    /** A one-line name at 12 sp, and a little air. */
    private static final int NAME_DP = 16;

    /**
     * The icon's side on the desktop. Like {@link #pixels}, but the height of the cell counts too,
     * and room is kept for the name only when names are shown. Without that, a cell about 72 dp
     * tall gave every icon about 40 dp even with names off.
     */
    static int onDesktop(int percent, float density, int cellWidthPx, int cellHeightPx,
            boolean showNames) {
        int byWidth = pixels(percent, density, cellWidthPx);
        int reserved = Math.round((showNames ? NAME_DP : 0) * density);
        int floor = Math.round(SMALLEST_DP * density);
        return Math.min(byWidth, Math.max(cellHeightPx - reserved, floor));
    }

    /** The height of the bottom bar in pixels for an icon this many pixels high. */
    static int barHeight(int iconPixels, float density) {
        return Math.max(Math.round(BAR_LEAST_DP * density),
                iconPixels + Math.round(BAR_SPACE_DP * density));
    }

    /**
     * The gap that is the same everywhere along the bar: at both ends, and between its four icons
     * and the app button in the middle. That makes six gaps.
     */
    static int barGap(int barWidthPx, int iconPixels, int buttonPixels) {
        return Math.max(0, (barWidthPx - 4 * iconPixels - buttonPixels) / 6);
    }

    /** The height of one place in the bar, which the icon is centred in. */
    static int barPlaceHeight(int iconPixels, float density) {
        return Math.max(Math.round(BAR_PLACE_LEAST_DP * density),
                iconPixels + Math.round(BAR_SPACE_DP / 2f * density));
    }
}
