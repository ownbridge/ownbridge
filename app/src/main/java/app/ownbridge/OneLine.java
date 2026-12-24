// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/** Makes a name safe to keep as one line of text. Plain Java, so it can be tested on a computer. */
final class OneLine {
    private OneLine() {
    }

    /**
     * One line, at most this long, and without the characters that Android's settings file cannot
     * hold. One of those would make the whole file unreadable.
     */
    static String of(String typed, int longest) {
        StringBuilder clean = new StringBuilder();
        typed.codePoints().forEach(each -> {
            boolean half = each >= 0xD800 && each <= 0xDFFF;
            boolean none = (each & 0xFFFE) == 0xFFFE;
            if (Character.isWhitespace(each) || Character.isISOControl(each)) {
                clean.append(' ');
            } else if (!half && !none) {
                clean.appendCodePoint(each);
            }
        });
        String name = clean.toString().trim();
        if (name.codePointCount(0, name.length()) <= longest) {
            return name;
        }
        return name.substring(0, name.offsetByCodePoints(0, longest)).trim();
    }

    /**
     * The same, for a name that came in a file: also without signs that nobody can see or that turn
     * the reading direction round, which can make one name look like another. The two joiners stay,
     * because emoji and some languages need them, but a name of nothing else is empty.
     */
    static String fromFile(String text, int longest) {
        StringBuilder seen = new StringBuilder();
        text.codePoints().filter(each -> Character.getType(each) != Character.FORMAT || isJoiner(each))
                .forEach(seen::appendCodePoint);
        String name = of(seen.toString(), longest);
        return name.codePoints().allMatch(each -> isJoiner(each) || each == ' ') ? "" : name;
    }

    private static boolean isJoiner(int sign) {
        return sign == 0x200C || sign == 0x200D;
    }
}
