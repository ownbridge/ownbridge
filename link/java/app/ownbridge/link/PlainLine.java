// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.link;

import java.util.regex.Pattern;

/** Makes one short line of plain words out of a stranger's text. Plain Java, so it is tested on a computer. */
public final class PlainLine {
    private static final Pattern LINK = Pattern.compile("(?i)(?:[a-z][a-z0-9+.-]*://|www\\.|mailto:)\\S*"
            + "|(?i)\\b(?:[a-z0-9-]+\\.)+[a-z]{2,}/\\S*");

    private PlainLine() {
    }

    /** One line of at most this many signs, without signs that nobody can see. Nothing at all becomes empty. */
    public static String of(String text, int longest) {
        if (text == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder();
        // Every sign is one or two chars. So a huge text is not walked through to its end.
        String start = text.substring(0, Math.min(text.length(), longest * 4));
        start.codePoints().forEach(each -> {
            int kind = Character.getType(each);
            if (Character.isWhitespace(each) || Character.isSpaceChar(each) || Character.isISOControl(each)) {
                clean.append(' ');
            } else if (kind != Character.FORMAT && kind != Character.SURROGATE && kind != Character.UNASSIGNED) {
                clean.appendCodePoint(each);
            }
        });
        String line = clean.toString().trim();
        return line.codePointCount(0, line.length()) <= longest ? line
                : line.substring(0, line.offsetByCodePoints(0, longest)).trim();
    }

    /**
     * The same, with what is clearly a link taken out. For what an AI wrote after reading a stranger's words. A
     * bare name such as example.com can stay, so this text must also never be shown as something to tap.
     */
    public static String withoutLinks(String text, int longest) {
        String line = of(text, longest * 2);
        return of(LINK.matcher(line).replaceAll("[link]"), longest);
    }
}
