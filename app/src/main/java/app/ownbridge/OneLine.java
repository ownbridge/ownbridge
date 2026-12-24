// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/** Makes a name safe to keep as one line of text. Plain Java, so it can be tested on a computer. */
final class OneLine {
    private static final int BLACK_FLAG = 0x1F3F4;
    /** Letters and signs by their kind, but nothing is drawn for them: Korean fillers, empty Braille. */
    private static final String LOOKS_EMPTY = "\u115F\u1160\u3164\uFFA0\u2800";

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
     * the reading direction round, which can make one name look like another. What emoji and some
     * languages need stays. A name with nothing in it to see is empty.
     */
    static String fromFile(String text, int longest) {
        boolean flag = text.codePoints().anyMatch(each -> each == BLACK_FLAG);
        StringBuilder seen = new StringBuilder();
        text.codePoints().filter(each -> Character.getType(each) != Character.FORMAT
                || each == 0x200C || each == 0x200D // The two joiners.
                || flag && each >= 0xE0020 && each <= 0xE007F) // Which flag it is: England, Wales.
                .forEach(seen::appendCodePoint);
        String name = of(seen.toString(), longest);
        return name.codePoints().anyMatch(OneLine::canBeSeen) ? name : "";
    }

    private static boolean canBeSeen(int sign) {
        return Character.getType(sign) != Character.FORMAT && !Character.isSpaceChar(sign)
                && LOOKS_EMPTY.indexOf(sign) < 0;
    }
}
