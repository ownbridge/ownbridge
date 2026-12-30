// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;

/** For how long an app is on Quiet, whatever happens to the clock and the phone. */
public class QuietTimesTest {
    private static final long HOUR = QuietTimes.HOUR_MS;
    private static final long MINUTE = 60_000;
    private static final long WALL = NoticeRulesTest.NOW;
    private static final long UP = 50 * HOUR;
    private static final Moment NOW = new Moment(WALL, UP);
    private static final QuietTimes CHAT = QuietTimes.NONE.with("chat", 4, NOW);

    /** So much later, with nothing strange in between. */
    static Moment later(Moment from, long much) {
        return new Moment(from.wall + much, from.up + much);
    }

    private static boolean quiet(QuietTimes times, Moment when) {
        return times.still(when).has("chat");
    }

    @Test
    public void itEndsByItself() {
        assertTrue(quiet(CHAT, NOW));
        assertTrue(quiet(CHAT, later(NOW, 4 * HOUR - 1)));
        assertFalse(quiet(CHAT, later(NOW, 4 * HOUR)));
        assertFalse(quiet(CHAT, later(NOW, 400 * HOUR)));
        assertEquals(WALL + 4 * HOUR, CHAT.until("chat"));
        assertEquals(0, CHAT.until("mail"));
    }

    @Test
    public void afterARestartOfThePhoneItGoesOnAndEndsInTime() {
        Moment started = new Moment(WALL + HOUR, 10_000);
        assertTrue(quiet(CHAT, started));
        assertTrue(quiet(CHAT, later(started, 2 * HOUR)));
        assertFalse(quiet(CHAT, later(started, 3 * HOUR)));
        assertFalse("on for that long, with a clock that was put back", quiet(CHAT, new Moment(WALL + HOUR, 4 * HOUR)));
    }

    @Test
    public void aClockThatIsPutBackEndsIt() {
        Moment then = later(NOW, HOUR);
        assertTrue("the network does this", quiet(CHAT, new Moment(then.wall - 5 * MINUTE, then.up)));
        assertFalse(quiet(CHAT, new Moment(then.wall - 5 * MINUTE - 1, then.up)));
        assertFalse("to before it began", quiet(CHAT, new Moment(WALL - 6 * MINUTE, 10_000)));
        assertFalse(quiet(CHAT, new Moment(0, 10_000)));
    }

    @Test
    public void aClockThatIsPutForwardEndsItToo() {
        assertFalse(quiet(CHAT, new Moment(WALL + 5 * HOUR, UP + MINUTE)));
    }

    /** Whatever the clock says, it is never longer than was asked while the phone stays on. */
    @Test
    public void aClockThatStandsStillDoesNotKeepItGoing() {
        assertFalse(quiet(CHAT, new Moment(WALL + 4 * HOUR - 4 * MINUTE, UP + 4 * HOUR)));
    }

    @Test
    public void moreTimeComesOnTopButNeverMoreThanEightHours() {
        Moment then = later(NOW, HOUR); // Three hours left.
        assertEquals(WALL + 5 * HOUR, CHAT.with("chat", 1, then).until("chat"));
        assertEquals(then.wall + 8 * HOUR, CHAT.with("chat", 8, then).until("chat"));
        assertEquals(CHAT.untilWith("chat", 4, then), CHAT.with("chat", 4, then).until("chat"));
        QuietTimes more = CHAT.with("chat", 8, then);
        assertTrue(quiet(more, later(then, 8 * HOUR - 1)));
        assertFalse(quiet(more, later(then, 8 * HOUR)));
    }

    @Test
    public void eachAppHasItsOwnTime() {
        QuietTimes two = CHAT.with("mail", 1, NOW);
        assertEquals("mail", two.first());
        assertEquals(WALL + 4 * HOUR, two.lastEnd());
        QuietTimes left = two.still(later(NOW, 2 * HOUR));
        assertTrue(left.has("chat"));
        assertFalse(left.has("mail"));
        assertTrue(two.without("chat").without("mail").isEmpty());
        assertTrue("nothing over, nothing new", two.still(NOW) == two);
        assertTrue("a change makes a new one", CHAT.has("chat") && !CHAT.has("mail"));
    }

    @Test
    public void itIsSavedAsItIs() throws Exception {
        QuietTimes two = CHAT.with("mail", 1, later(NOW, 5));
        QuietTimes again = QuietTimes.read(two.bytes());
        assertEquals(two.apps(), again.apps());
        assertTrue(Arrays.equals(two.bytes(), again.bytes()));
        assertTrue(quiet(again, later(NOW, 4 * HOUR - 1)));
        assertFalse(quiet(again, later(NOW, 4 * HOUR)));
    }

    /** Damaged in any way it is refused or it still ends within the eight hours. */
    @Test
    public void damageNeverMakesItLonger() throws Exception {
        byte[] good = CHAT.bytes();
        Random random = new Random(7);
        for (int i = 0; i < 20_000; i++) {
            byte[] bad = random.nextBoolean() ? good.clone() : Arrays.copyOf(good, random.nextInt(good.length + 5));
            for (int j = random.nextInt(4); j >= 0 && bad.length > 0; j--) {
                bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            }
            QuietTimes read;
            try {
                read = QuietTimes.read(bad);
            } catch (IOException refused) {
                continue;
            }
            assertTrue(read.still(later(NOW, 8 * HOUR + 6 * MINUTE)).isEmpty() || read.lastEnd() > WALL + 8 * HOUR
                    && read.still(NOW).isEmpty());
        }
        try {
            QuietTimes.read(new byte[0]);
            fail();
        } catch (IOException right) {
            // As it should.
        }
    }
}
