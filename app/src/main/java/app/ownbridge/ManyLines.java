// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * A whole message as the Summary keeps it: its lines stay apart, but it is cut to a length, and each line is
 * made as safe as a name is (see {@link OneLine#fromFile}). Never more than one empty line in a row, so nobody
 * can push the rest of the page away. Plain Java.
 */
final class ManyLines {
    static final int MOST_LINES = 100;
    /** Everything that can begin a new line. */
    static final String LINE_ENDS = "\\r\\n|[\\n\\r\\u0085\\u2028\\u2029]";

    final String words;
    /** There was more than what is kept. */
    final boolean cut;

    /** The one with the most in it to see, or the first if they are alike. Empty lines and hidden signs do not count. */
    static String longer(String one, String other) {
        return seen(other) > seen(one) ? other : one;
    }

    private static int seen(String text) {
        return new ManyLines(text, SummaryItem.LONGEST_TEXT).words.length();
    }

    /** @param longest so many signs at most, and the ends of the lines count too */
    ManyLines(String text, int longest) {
        StringBuilder kept = new StringBuilder();
        int signs = 0;
        int lines = 0;
        boolean gap = false;
        boolean more = false;
        for (String each : text.split(LINE_ENDS)) {
            String line = OneLine.fromFile(each, Integer.MAX_VALUE);
            if (line.isEmpty()) {
                gap = lines > 0;
                continue;
            }
            String before = lines == 0 ? "" : gap ? "\n\n" : "\n";
            int room = longest - signs - before.length();
            if (room <= 0 || lines == MOST_LINES) {
                more = true;
                break;
            }
            String fits = OneLine.of(line, room);
            kept.append(before).append(fits);
            signs += before.length() + fits.codePointCount(0, fits.length());
            lines++;
            gap = false;
            if (!fits.equals(line)) {
                more = true;
                break;
            }
        }
        words = kept.toString();
        cut = more;
    }
}
