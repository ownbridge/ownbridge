// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Only a key store that is seen to work may say that a key is gone. */
public class StoreTroubleTest {
    /** Answers "does it work" with each of these in turn. Null is a fault. */
    private static StoreTrouble judge(Boolean hasOurs, Boolean... works) {
        int[] asked = new int[1];
        return StoreTrouble.of(new StoreTrouble.Keys() {
            @Override
            public boolean work() throws StoreException {
                return answer(works[asked[0]++]);
            }

            @Override
            public boolean haveOurs() throws StoreException {
                return answer(hasOurs);
            }
        });
    }

    private static boolean answer(Boolean said) throws StoreException {
        if (said == null) {
            throw new StoreException("busy");
        }
        return said;
    }

    @Test
    public void aKeyThatAWorkingKeyStoreDoesNotHaveIsGone() {
        assertEquals(StoreTrouble.GONE, judge(false, true, true));
    }

    @Test
    public void aKeyThatIsThereButDoesNotFitIsNotGone() {
        assertEquals(StoreTrouble.NOT_SURE, judge(true, true, true));
    }

    /** For a store that nobody has tried to open yet. */
    private static StoreTrouble judgeTheKey(Boolean hasOurs, boolean works) {
        return StoreTrouble.ofTheKey(new StoreTrouble.Keys() {
            @Override
            public boolean work() {
                return works;
            }

            @Override
            public boolean haveOurs() throws StoreException {
                return answer(hasOurs);
            }
        });
    }

    @Test
    public void aStoreThatWasNotTriedIsWellAsLongAsItsKeyIsThere() {
        assertEquals(StoreTrouble.NONE, judgeTheKey(true, true));
        assertEquals("the key itself is proof enough", StoreTrouble.NONE, judgeTheKey(true, false));
        assertEquals(StoreTrouble.GONE, judgeTheKey(false, true));
        assertEquals("busy", StoreTrouble.NOT_SURE, judgeTheKey(false, false));
        assertEquals("no answer", StoreTrouble.NOT_SURE, judgeTheKey(null, true));
    }

    @Test
    public void aBusyKeyStoreIsNeverBelieved() {
        assertEquals("before", StoreTrouble.NOT_SURE, judge(false, false, true));
        assertEquals("after", StoreTrouble.NOT_SURE, judge(false, true, false));
        assertEquals("a fault before", StoreTrouble.NOT_SURE, judge(false, null, true));
        assertEquals("a fault after", StoreTrouble.NOT_SURE, judge(false, true, null));
        assertEquals("a fault in between", StoreTrouble.NOT_SURE, judge(null, true, true));
    }
}
