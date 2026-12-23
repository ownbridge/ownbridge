// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * A date short enough for the line above the pinned apps: 23 Dec '26. Android knows the order each
 * region puts day, month and year in, so that is kept, and only the year is made shorter. Plain Java,
 * so it can be tested on a computer.
 */
final class ShortDate {
    /** What to ask Android's best pattern for: day, short month and year. */
    static final String PARTS = "dMMMy";

    private ShortDate() {
    }

    /**
     * The region's pattern with its year cut to two figures, as '26. Only a year that stands by itself
     * at the end is cut. Where it comes first or has a word of its own, as in Chinese or Spanish, a
     * cut year would read wrongly, so the pattern stays as it is.
     */
    static String shorten(String pattern) {
        return pattern.matches(".*[Md],? y+") ? pattern.replaceFirst(",? y+$", " ''yy") : pattern;
    }
}
