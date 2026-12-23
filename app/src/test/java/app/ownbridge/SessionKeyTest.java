// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SessionKeyTest {
    private static final byte[] KEY = {1, 2, 3, 4};

    @Test
    public void neverOpenedGivesNothing() {
        assertNull(new SessionKey(1000).get(0));
    }

    @Test
    public void theKeyIsThereUntilTheTimeRunsOut() {
        SessionKey session = new SessionKey(1000);
        session.open(KEY, 5000);
        assertArrayEquals(KEY, session.get(5000));
        assertArrayEquals(KEY, session.get(5999));
        assertNull(session.get(6000));
    }

    @Test
    public void onceRunOutItStaysGoneEvenIfTheClockGoesBack() {
        SessionKey session = new SessionKey(1000);
        session.open(KEY, 0);
        assertNull(session.get(1000));
        assertNull(session.get(10));
    }

    @Test
    public void closeForgetsAtOnce() {
        SessionKey session = new SessionKey(1000);
        session.open(KEY, 0);
        session.close();
        assertNull(session.get(1));
    }

    @Test
    public void openingAgainRestartsTheTime() {
        SessionKey session = new SessionKey(1000);
        session.open(KEY, 0);
        session.open(KEY, 900);
        assertArrayEquals(KEY, session.get(1800));
    }

    @Test
    public void whatTheCallerGetsIsACopy() {
        SessionKey session = new SessionKey(1000);
        session.open(KEY, 0);
        session.get(1)[0] = 99;
        assertArrayEquals(KEY, session.get(2));
    }

    @Test
    public void theSourceArrayCanBeWipedWithoutLosingTheKey() {
        byte[] source = KEY.clone();
        SessionKey session = new SessionKey(1000);
        session.open(source, 0);
        source[0] = 0;
        assertArrayEquals(KEY, session.get(1));
    }

    @Test
    public void isOpenFollowsTheSameTimeAsGet() {
        SessionKey session = new SessionKey(1000);
        assertFalse(session.isOpen(0));
        session.open(KEY, 5000);
        assertTrue(session.isOpen(5999));
        assertFalse(session.isOpen(6000));
        assertNull(session.get(5000));
    }
}
