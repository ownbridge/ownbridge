// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

/** That Quiet always ends when it should, also when nothing can be read or written. */
public class QuietBookTest {
    private static final long HOUR = QuietTimes.HOUR_MS;
    private static final Moment NOW = new Moment(NoticeRulesTest.NOW, 50 * HOUR);

    /** The word outside the store. It outlives a restart only if it was written. */
    private static final class Word implements QuietBook.Outside {
        boolean onPaper;
        boolean inMemory;
        boolean full;

        @Override
        public boolean mayClear() {
            return inMemory;
        }

        @Override
        public boolean write(boolean may) {
            inMemory = may;
            if (!full) {
                onPaper = may;
            }
            return !full;
        }

        void restart() {
            inMemory = onPaper;
        }
    }

    private static final class Memory implements Records {
        final Map<String, byte[]> all = new TreeMap<>();
        boolean full;
        boolean shut;
        int opened;

        Records open() throws StoreException {
            opened++;
            if (shut) {
                throw new StoreException("shut");
            }
            return this;
        }

        @Override
        public void put(String name, byte[] value) throws StoreException {
            if (full) {
                throw new StoreException("full");
            }
            all.put(name, value.clone());
        }

        @Override
        public byte[] get(String name) {
            return all.get(name);
        }

        @Override
        public void remove(String name) throws StoreException {
            if (full) {
                throw new StoreException("full");
            }
            all.remove(name);
        }

        @Override
        public RecordFiles.Listing list() {
            return new RecordFiles.Listing(new ArrayList<>(all.keySet()), 0);
        }
    }

    private Word word;
    private Memory memory;
    private QuietBook book;

    @Before
    public void setUp() {
        word = new Word();
        memory = new Memory();
        book = new QuietBook(word);
    }

    private void restart() {
        word.restart();
        book = new QuietBook(word);
    }

    private void start(String app, int hours) throws StoreException {
        book.start(memory::open, app, hours, NOW, book.stops());
    }

    private QuietTimes now() {
        return book.now(memory::open, NOW);
    }

    private void refuses(String app) {
        try {
            start(app, 1);
            fail("it says that it started");
        } catch (StoreException right) {
            // As it should.
        }
    }

    @Test
    public void nothingIsQuietAndNoStoreIsOpenedForIt() {
        assertTrue(now().isEmpty());
        assertTrue(book.known(NOW).isEmpty());
        assertEquals(0, memory.opened);
    }

    @Test
    public void itHoldsAfterARestartAndEndsByItself() throws Exception {
        start("chat", 1);
        assertTrue(now().has("chat"));
        restart();
        assertNull("nobody has looked yet", book.known(NOW));
        assertTrue(now().has("chat"));
        assertTrue(book.known(NOW).has("chat"));
        Moment then = QuietTimesTest.later(NOW, HOUR);
        assertTrue("also before anybody looks in the store", book.known(then).isEmpty());
        assertTrue(book.now(memory::open, then).isEmpty());
        assertFalse(word.onPaper);
        assertTrue(memory.all.isEmpty());
    }

    @Test
    public void whatIsOverGoesAndTheRestStays() throws Exception {
        start("chat", 4);
        start("mail", 1);
        assertEquals(1, book.now(memory::open, QuietTimesTest.later(NOW, 2 * HOUR)).apps().size());
        restart();
        assertEquals("[chat]", now().apps().toString());
    }

    @Test
    public void aRecordThatCannotBeReadEndsIt() throws Exception {
        start("chat", 8);
        memory.all.put(QuietBook.RECORD, new byte[] {9, 9});
        restart();
        assertTrue(now().isEmpty());
        assertFalse(word.onPaper);

        start("chat", 8);
        memory.all.clear();
        restart();
        assertTrue("it is gone", now().isEmpty());
        assertFalse(word.onPaper);

        start("chat", 8);
        memory.shut = true;
        restart();
        assertTrue("the store does not open", now().isEmpty());
        assertFalse(word.onPaper);
    }

    @Test
    public void stopWorksWhileTheStoreDoesNotOpen() throws Exception {
        start("chat", 8);
        start("mail", 8);
        memory.shut = true;
        assertTrue(book.stopAll());
        assertTrue(now().isEmpty());
        memory.shut = false;
        restart();
        assertTrue("the record is still there, and the word outside says no", now().isEmpty());
    }

    /** The most important one: what an old record says must never come back. */
    @Test
    public void anOldQuietDoesNotComeBackWithANewOne() throws Exception {
        start("chat", 8);
        memory.full = true;
        book.stopAll();
        assertFalse("the record could not go", book.clean(memory::open));
        memory.full = false;
        restart();
        start("mail", 1);
        assertEquals("[mail]", now().apps().toString());
        restart();
        assertEquals("[mail]", now().apps().toString());
    }

    @Test
    public void ofTwoAppsOneCanStopAndIfThatFailsBothDo() throws Exception {
        start("chat", 8);
        start("mail", 8);
        assertEquals(QuietBook.Stopped.THAT_ONE, book.stop(memory::open, "chat", NOW));
        assertEquals("[mail]", now().apps().toString());
        restart();
        assertEquals("[mail]", now().apps().toString());

        start("chat", 8);
        memory.full = true;
        assertEquals(QuietBook.Stopped.ALL_OF_THEM, book.stop(memory::open, "chat", NOW));
        assertTrue(now().isEmpty());
        restart();
        assertTrue(now().isEmpty());
    }

    @Test
    public void oneOfTwoStopsAtOnceAndBeforeItIsWrittenDown() throws Exception {
        start("chat", 8);
        start("mail", 8);
        book.stopNow("chat");
        assertEquals("[mail]", book.known(NOW).apps().toString());
        assertEquals("[mail]", now().apps().toString());
        assertEquals(QuietBook.Stopped.THAT_ONE, book.stop(memory::open, "chat", NOW));
        restart();
        assertEquals("[mail]", now().apps().toString());
    }

    /** The owner stops the second while the first is being written down. */
    @Test
    public void twoStopsAtTheSameTimeBothHold() throws Exception {
        start("chat", 8);
        start("mail", 8);
        start("bank", 8);
        boolean[] did = new boolean[1];
        book.stop(() -> {
            if (!did[0]) {
                did[0] = true;
                book.stopNow("mail");
            }
            return memory;
        }, "chat", NOW);
        assertEquals("[bank]", book.known(NOW).without("chat").apps().toString());
        book.stop(memory::open, "mail", NOW);
        book.stop(memory::open, "chat", NOW);
        restart();
        assertEquals("[bank]", now().apps().toString());
    }

    @Test
    public void ifNothingCanBeWrittenItStopsNowAndSaysSo() throws Exception {
        start("chat", 1);
        memory.full = true;
        word.full = true;
        assertEquals(QuietBook.Stopped.NOT_WRITTEN, book.stop(memory::open, "chat", NOW));
        assertTrue(now().isEmpty());
        restart();
        assertTrue("it goes on", now().has("chat"));
        assertTrue("and still ends", book.now(memory::open, QuietTimesTest.later(NOW, HOUR)).isEmpty());
    }

    @Test
    public void aStartThatFailsChangesNothing() throws Exception {
        memory.full = true;
        refuses("chat");
        assertTrue(now().isEmpty());
        memory.full = false;
        word.full = true;
        refuses("chat");
        assertTrue(now().isEmpty());
        word.full = false;
        assertTrue(now().isEmpty());

        start("chat", 1);
        memory.full = true;
        refuses("mail");
        assertEquals("[chat]", now().apps().toString());
    }

    /** The store was slow, and the owner did not wait for it. */
    @Test
    public void aStopAfterTheTapOnStartCounts() throws Exception {
        int asked = book.stops();
        book.stopAll();
        try {
            book.start(memory::open, "chat", 8, NOW, asked);
            fail("it says that it started");
        } catch (StoreException right) {
            // As it should.
        }
        assertTrue(now().isEmpty());
        assertFalse(word.onPaper);
        restart();
        assertTrue(now().isEmpty());
    }

    @Test
    public void moreTimeIsAddedToWhatIsLeft() throws Exception {
        start("chat", 1);
        start("chat", 1);
        assertEquals(NOW.wall + 2 * HOUR, now().until("chat"));
    }
}
