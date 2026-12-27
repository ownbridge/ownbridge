// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import app.ownbridge.link.Answer;
import app.ownbridge.link.PlainLine;
import app.ownbridge.link.Slip;

/** What may be in a slip and an answer. */
public class LinkFormTest {
    @Test
    public void aLineIsShortPlainAndWhole() {
        assertEquals("", PlainLine.of(null, 10));
        assertEquals("a b c", PlainLine.of("  a\nb\tc\u0000 ", 10));
        assertEquals("ab", PlainLine.of("a\u202Eb\u200B", 10)); // Turned round, and a sign nobody sees.
        assertEquals("\uD83D\uDE00\uD83D\uDE00", PlainLine.of("\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00", 2));
        assertEquals("a", PlainLine.of("a\uD83D", 10)); // Half a sign.
    }

    @Test
    public void aHugeTextIsCutToo() {
        Slip slip = new Slip("x".repeat(100_000), "y".repeat(100_000), "z".repeat(100_000));
        assertEquals(80, slip.app.length());
        assertEquals(80, slip.title.length());
        assertEquals(300, slip.line.length());
    }

    @Test
    public void aReasonHasNoLinks() {
        assertEquals("see [link] or [link] now",
                Answer.judged(true, "see https://evil.example/a?b or WWW.evil.example now").reason);
        assertEquals("[link] [link] 5/10 and/or", Answer.judged(true, "bit.ly/x mailto:a@b.c 5/10 and/or").reason);
        assertEquals("[link]", Answer.judged(true, "intent://x#Intent;end").reason);
        assertTrue(Answer.judged(false, "w".repeat(1000)).reason.length() <= 120);
    }

    @Test
    public void onlyAClearAnswerIsSilent() {
        assertTrue(Answer.judged(true, "").silent);
        assertFalse(Answer.judged(false, "").silent);
        for (Answer.Outcome each : Answer.Outcome.values()) {
            assertFalse(Answer.none(each).silent);
            assertFalse(each.name(), Answer.none(each).outcome == Answer.Outcome.ANSWERED);
        }
    }
}
