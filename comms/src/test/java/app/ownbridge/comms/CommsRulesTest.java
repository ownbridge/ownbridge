// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.comms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import app.ownbridge.link.Answer.Outcome;

public class CommsRulesTest {
    @Test
    public void theDailyLimitHoldsAndStartsAgainTheNextDay() {
        DayCount count = new DayCount(10, 0);
        for (int i = 0; i < DayCount.MOST; i++) {
            assertFalse(count.isFull());
            count = count.on(10).oneMore();
        }
        assertTrue(count.on(10).isFull());
        assertFalse(count.on(11).isFull());
        assertFalse(count.on(9).isFull());
        assertEquals(1, count.on(11).oneMore().used);
    }

    @Test
    public void aKeyMustLookLikeOne() {
        String key = "sk-ant-api03-" + "aB3_-".repeat(18);
        assertTrue(KeyShape.fits(key));
        assertFalse(KeyShape.fits(""));
        assertFalse(KeyShape.fits("sk-ant-"));
        assertFalse(KeyShape.fits(key + " x"));
        assertFalse("a second header line", KeyShape.fits(key + "\r\nother: x"));
        assertFalse(KeyShape.fits("my password"));
        assertFalse(KeyShape.fits(key + "a".repeat(400)));
    }

    @Test
    public void whatTheServerSaysGetsAMeaning() {
        assertEquals(Outcome.KEY_REFUSED, Door.meaning(401));
        assertEquals(Outcome.NO_CREDIT, Door.meaning(402));
        assertEquals(Outcome.SERVICE_BUSY, Door.meaning(429));
        assertEquals(Outcome.SERVICE_BUSY, Door.meaning(529));
        assertEquals("a redirect is not followed", Outcome.ODD_ANSWER, Door.meaning(302));
        assertEquals(Outcome.ODD_ANSWER, Door.meaning(400));
    }
}
