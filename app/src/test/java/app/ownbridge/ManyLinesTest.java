// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

public class ManyLinesTest {
    private static ManyLines of(String text) {
        return new ManyLines(text, 2000);
    }

    @Test
    public void linesStayApartAndOneEmptyLineAtMost() {
        assertEquals("one\ntwo\n\nthree", of("one\r\ntwo\r\n\r\n\r\n\n three \n\n").words);
        assertFalse(of("one\ntwo").cut);
        assertEquals("one\ntwo", of("\n\n one\u2028two").words);
    }

    @Test
    public void aLongOneIsCutAndSaysSo() {
        String long1 = String.join("", Collections.nCopies(2001, "a"));
        assertTrue(of(long1).cut);
        assertEquals(2000, of(long1).words.length());
        assertFalse(of(long1.substring(1)).cut);
        ManyLines emoji = new ManyLines(String.join("", Collections.nCopies(9, "\uD83D\uDE00")), 5);
        assertEquals("a sign is never cut in half", 10, emoji.words.length());
        assertTrue(emoji.cut);
    }

    @Test
    public void nobodyCanPushThePageAway() {
        String many = String.join("\n", Collections.nCopies(900, "x"));
        assertEquals(ManyLines.MOST_LINES, of(many).words.split("\n").length);
        assertTrue(of(many).cut);
    }

    @Test
    public void whatCannotBeSeenOrTurnsTheReadingRoundGoes() {
        assertEquals("abc", of("a\u202Eb\u200Bc").words);
        assertEquals("", of("\u3164\n\u200B\n  ").words);
    }

    @Test
    public void whatWasCleanedStaysAsItIs() {
        for (String text : new String[] {"a\n\nb", "  a \n b", String.join("ab ", Collections.nCopies(900, "\nx"))}) {
            String once = of(text).words;
            assertEquals(once, of(once).words);
            assertFalse(once.endsWith("\n"));
        }
    }
}
