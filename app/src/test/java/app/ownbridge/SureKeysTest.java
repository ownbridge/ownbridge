// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/** A key store in trouble must never pass for an empty one. */
public class SureKeysTest {
    private static final String PREFIX = "ownbridge.working.count.";

    /** Answers as Android's key store does, also when it is in trouble. */
    private static class TestPhone implements SureKeys.Phone {
        final TreeSet<String> keys = new TreeSet<>();
        /** Fetching a key fails. */
        boolean cannotFetch;
        /** The list is empty, without a word. */
        boolean cannotList;
        boolean cannotMake;
        /** Deleting does nothing, without a word. */
        boolean deleteDoesNothing;
        /** Deleting fails for a key that is not there. */
        boolean deleteIsStrict;
        int listed;
        /** After this many lists, listing works again. */
        int listsFrom = Integer.MAX_VALUE;

        @Override
        public boolean has(String alias) throws StoreException {
            failIf(cannotFetch);
            return keys.contains(alias);
        }

        @Override
        public List<String> names() {
            listed++;
            return cannotList && listed < listsFrom ? Collections.emptyList() : new ArrayList<>(keys);
        }

        @Override
        public void makeMarker(String alias) throws StoreException {
            failIf(cannotMake);
            keys.add(alias);
        }

        @Override
        public void delete(String alias) throws StoreException {
            failIf(deleteIsStrict && !keys.contains(alias));
            if (!deleteDoesNothing) {
                keys.remove(alias);
            }
        }

        private static void failIf(boolean trouble) throws StoreException {
            if (trouble) {
                throw new StoreException("busy");
            }
        }
    }

    /** Something that must fail. */
    private interface Doing {
        void run() throws StoreException;
    }

    private static void fails(String why, Doing doing) {
        try {
            doing.run();
        } catch (StoreException expected) {
            return;
        }
        fail(why);
    }

    private final TestPhone phone = new TestPhone();
    private final SureKeys keys = new SureKeys(phone);

    @Test
    public void namesAreFoundByTheirStart() throws Exception {
        phone.keys.addAll(Arrays.asList(PREFIX + "1.a", PREFIX + "2.b", "ownbridge.working.key"));
        assertEquals(Arrays.asList(PREFIX + "1.a", PREFIX + "2.b"), keys.startingWith(PREFIX));
    }

    @Test
    public void noNamesIsBelievedFromAKeyStoreThatWorks() throws Exception {
        phone.keys.add("ownbridge.working.key");
        assertEquals(0, keys.startingWith(PREFIX).size());
        assertFalse("the probe is tidied up", phone.keys.contains(SureKeys.PROBE));
    }

    @Test
    public void anEmptyListFromAKeyStoreInTroubleIsNotBelieved() {
        phone.keys.add(PREFIX + "1.a");
        phone.cannotList = true;
        fails("it said that there were none", () -> keys.startingWith(PREFIX));
        phone.cannotMake = true;
        fails("it said that there were none, without a probe", () -> keys.startingWith(PREFIX));
    }

    @Test
    public void aKeyStoreThatRecoversInBetweenGivesTheRightNames() throws Exception {
        phone.keys.add(PREFIX + "1.a");
        phone.cannotList = true;
        phone.listsFrom = 2;
        assertEquals(Collections.singletonList(PREFIX + "1.a"), keys.startingWith(PREFIX));
    }

    @Test
    public void aDeletedKeyMustBeSeenToBeGone() throws Exception {
        phone.keys.add("a");
        keys.delete("a");
        assertFalse(phone.keys.contains("a"));
        phone.keys.add("b");
        phone.deleteDoesNothing = true;
        fails("the key is still there", () -> keys.delete("b"));
        phone.deleteDoesNothing = false;
        phone.cannotFetch = true;
        fails("nobody can tell", () -> keys.delete("b"));
    }

    @Test
    public void aKeyThatWasNeverThereIsGone() throws Exception {
        phone.deleteIsStrict = true;
        keys.delete("a");
        assertFalse(keys.has("a"));
    }

    @Test
    public void aFaultIsNotANo() {
        phone.cannotFetch = true;
        fails("it said no", () -> keys.has("a"));
        fails("it said that it works", keys::work);
    }

    @Test
    public void aWorkingKeyStoreIsSeenToWork() throws Exception {
        assertTrue(keys.work());
        assertTrue("nothing is left", phone.keys.isEmpty());
    }

    /**
     * The key that is made to see whether the key store works has one name. Without a lock, a second thread
     * takes it away while the first still looks for it, and the first says that the key store does not work.
     */
    @Test
    public void twoThreadsDoNotTakeEachOthersProbeAway() throws Exception {
        boolean[] secondWorks = new boolean[1];
        Thread[] second = new Thread[1];
        TestPhone slow = new TestPhone() {
            @Override
            public void makeMarker(String alias) throws StoreException {
                super.makeMarker(alias);
                if (second[0].getState() == Thread.State.NEW) {
                    second[0].start();
                    waitUntilStuckOrDone(second[0]);
                }
            }
        };
        SureKeys shared = new SureKeys(slow);
        second[0] = new Thread(() -> {
            try {
                secondWorks[0] = shared.work();
            } catch (StoreException failed) {
                secondWorks[0] = false;
            }
        });
        assertTrue("the first", shared.work());
        second[0].join(10_000);
        assertTrue("the second", secondWorks[0]);

        second[0] = new Thread(() -> {
            try {
                shared.work();
            } catch (StoreException failed) {
                secondWorks[0] = false;
            }
        });
        assertEquals("the list is guarded too", 0, shared.startingWith(PREFIX).size());
        second[0].join(10_000);
        assertTrue(secondWorks[0]);
    }

    /** The other thread either waits for the lock, or has done all its work because there is none. */
    private static void waitUntilStuckOrDone(Thread other) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (other.getState() != Thread.State.BLOCKED && other.getState() != Thread.State.TERMINATED) {
            if (System.nanoTime() > end) {
                throw new AssertionError("the other thread is " + other.getState());
            }
            Thread.yield();
        }
    }

    // ---- The counter, which would read as zero ----------------------------------------------

    @Test
    public void theCounterNeverReadsAsZeroWhileTheKeyStoreIsInTrouble() throws Exception {
        KeyStoreCounter counter = new KeyStoreCounter(PREFIX, keys);
        assertEquals(0, counter.read().number);
        counter.raise(new UpCounter.Mark(7, "a"));
        assertEquals(7, counter.read().number);
        phone.cannotList = true;
        fails("it read as zero", counter::read);
        fails("it went on from zero", () -> counter.raise(new UpCounter.Mark(3, "b")));
        fails("it said that it was cleared", counter::clear);
        phone.cannotList = false;
        assertEquals("nothing was lost", 7, counter.read().number);
        counter.clear();
        assertEquals(0, counter.read().number);
    }
}
