// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * A date short enough for the line above the pinned apps: Wed, 23 Dec '26. Android knows the order
 * each region puts weekday, day, month and year in, so that is kept, and only the year is made
 * shorter. Plain Java, so it can be tested on a computer.
 */
final class ShortDate {
    /** What to ask Android's best pattern for: short weekday, day, short month and year. */
    static final String PARTS = "EEEdMMMy";

    private ShortDate() {
    }

    /** Behind a letter of the pattern: true only when that letter is not inside quoted words. */
    private static final String NOT_QUOTED = "(?=(?:[^']*'[^']*')*[^']*$)";

    /**
     * The region's pattern with its year cut to two figures, as '26. Only a year that stands by itself
     * at the end is cut. Where it comes first or has a word of its own, as in Chinese or Spanish, a
     * cut year would read wrongly, so there it is shown in full. Android's clock text shows a single y
     * as two figures, so a full year has to be asked for as yyyy. It cannot show an era (G) at all.
     */
    static String shorten(String pattern) {
        String dated = pattern.replaceAll(" ?G+" + NOT_QUOTED, "").trim();
        return dated.matches(".*[Md],? y+")
                ? dated.replaceFirst(",? y+$", " ''yy")
                : dated.replaceAll("y+" + NOT_QUOTED, "yyyy");
    }
}
