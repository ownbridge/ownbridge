// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

public class ClearingTest {
    private static final OwnerLists SOME;

    static {
        try {
            SOME = OwnerLists.NONE.with(OwnerLists.Entry.app("a"), true);
        } catch (StoreException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @Test
    public void anEmptyWhiteListOnlyCountsIfTheOwnerMeantIt() throws Exception {
        assertTrue(Clearing.on(false).worksWith(SOME));
        assertFalse(Clearing.on(false).worksWith(OwnerLists.NONE));
        assertFalse("only a black list", Clearing.on(false).worksWith(
                OwnerLists.NONE.with(OwnerLists.Entry.app("a"), false)));
        assertTrue(Clearing.on(true).worksWith(OwnerLists.NONE));
        assertFalse("nobody knows what is on them", Clearing.on(true).worksWith(null));
        assertFalse(Clearing.OFF.worksWith(SOME));
    }

    @Test
    public void whatIsSavedReadsBackAndAnythingElseIsRefused() throws Exception {
        for (Clearing each : new Clearing[] {Clearing.OFF, Clearing.on(false), Clearing.on(true)}) {
            Clearing back = Clearing.read(each.bytes());
            assertEquals(each.on, back.on);
            assertEquals(each.emptyIsMeant, back.emptyIsMeant);
        }
        for (byte[] each : new byte[][] {{}, {1}, {1, 1}, {2, 1, 1}, {1, 1, 1, 1}}) {
            try {
                Clearing.read(each);
                throw new AssertionError("this makes no sense, and was read");
            } catch (IOException refused) {
                assertTrue(true);
            }
        }
    }

    @Test
    public void howItStandsNeedsBothWords() {
        assertEquals(ClearingState.OFF, ClearingState.of(false, null));
        assertEquals("the word outside counts most", ClearingState.OFF, ClearingState.of(false, true));
        assertEquals(ClearingState.NOT_KNOWN, ClearingState.of(true, null));
        assertEquals(ClearingState.ON, ClearingState.of(true, true));
        assertEquals(ClearingState.PAUSED, ClearingState.of(true, false));
    }
}
