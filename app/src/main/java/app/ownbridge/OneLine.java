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
}
