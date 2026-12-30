// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** The Guardian's rules and where they are kept, with every way to stop halfway. */
public class RuleBookTest {
    private static final String GUARDED = "guarded-settings";
    private static final long NOW = NoticeRulesTest.NOW;

    /** A store that can be told to stop at a certain write or removal, before or after doing it. */
    private static final class Store implements Records {
        final Map<String, byte[]> all = new TreeMap<>();
        final TestCounter counter = new TestCounter();
        final GuardedRecords guarded = new GuardedRecords(this, counter, GUARDED);
        /** How many changes still work, or -1 for all. Once it has stopped, everything after it fails too. */
        int stopAfter = -1;
        boolean stopHavingDoneIt;
        /** So many reads fail from now on, as when a file cannot be read for a moment. */
        int badReads;
        /** The same, for the old list only. */
        int badOldList;

        private void change(Runnable change) throws StoreException {
            boolean stop = stopAfter == 0;
            if (stopAfter > 0) {
                stopAfter--;
            }
            if (!stop || stopHavingDoneIt) {
                change.run();
            }
            if (stop) {
                throw new StoreException("stopped");
            }
        }

        @Override
        public void put(String name, byte[] value) throws StoreException {
            change(() -> all.put(name, value.clone()));
        }

        @Override
        public byte[] get(String name) throws StoreException {
            if (badReads > 0) {
                badReads--;
                throw new StoreException("cannot read");
            }
            if (badOldList > 0 && name.equals(RuleBook.OLD_LIST)) {
                badOldList--;
                throw new StoreException("cannot read");
            }
            byte[] value = all.get(name);
            return value == null ? null : value.clone();
        }

        @Override
        public void remove(String name) throws StoreException {
            change(() -> all.remove(name));
        }

        @Override
        public RecordFiles.Listing list() {
            return new RecordFiles.Listing(new ArrayList<>(all.keySet()), 0);
        }

        RuleBook open(boolean isNew) throws StoreException {
            return new RuleBook(this, guarded, isNew);
        }
    }

    private final Store store = new Store();

    static byte[] oldList(String app, long since) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(1);
        out.writeInt(1);
        out.writeUTF(app);
        out.writeLong(since);
        return bytes.toByteArray();
    }

    private static GuardianRules some() throws StoreException {
        return GuardianRules.NONE.withLeftOut("work", true, NOW).withLeftOut("back", false, NOW)
                .withMayHide("chat", true)
                .withChat(new GuardianRules.Chat("chat", 7, "Dads 😀", true, LogEntry.Level.BUZZ));
    }

    // ---- The rules ------------------------------------------------------------------------

    @Test
    public void rulesComeBackAsTheyWereSaved() throws Exception {
        GuardianRules back = GuardianRules.read(some().bytes());
        assertArrayEquals(some().bytes(), back.bytes());
        assertEquals(Collections.singletonList("work"), back.leftOutApps());
        assertEquals(NOW, back.loggedSince("back"));
        assertEquals(0, back.loggedSince("never heard of"));
        assertTrue(back.mayHide("chat"));
        assertFalse(back.mayHide("work"));
        assertEquals("Dads 😀", back.chat(7).name);
        assertEquals(LogEntry.Level.BUZZ, back.levelOf("chat", 7, true, LogEntry.Level.DIGEST));
        assertEquals("of another app", LogEntry.Level.DIGEST,
                back.levelOf("other", 7, true, LogEntry.Level.DIGEST));
    }

    @Test
    public void leavingAnAppOutTakesItsOtherRulesToo() throws Exception {
        GuardianRules out = some().withLeftOut("chat", true, NOW);
        assertFalse(out.mayHide("chat"));
        assertTrue(out.chats().isEmpty());
        GuardianRules again = out.withLeftOut("chat", false, NOW + 1);
        assertFalse("it does not hide again by itself", again.mayHide("chat"));
        try {
            out.withMayHide("chat", true);
            fail("only what is in the log can be hidden");
        } catch (StoreException right) {
            assertFalse(out.mayHide("chat"));
        }
    }

    @Test
    public void makingNewRulesLeavesTheOldOnesAsTheyWere() throws Exception {
        GuardianRules rules = some();
        byte[] before = rules.bytes();
        rules.withLeftOut("chat", true, NOW);
        rules.withMayHide("chat", false);
        rules.withoutChat(7);
        assertArrayEquals(before, rules.bytes());
        assertTrue(GuardianRules.NONE.leftOutApps().isEmpty() && GuardianRules.NONE.chats().isEmpty());
    }

    @Test
    public void aChatOnlyGetsALevelItCanHave() throws Exception {
        for (LogEntry.Level level : LogEntry.Level.values()) {
            for (boolean group : new boolean[] {true, false}) {
                boolean can = level != LogEntry.Level.LEFT_ALONE && (group || level != LogEntry.Level.DIGEST);
                boolean could = true;
                try {
                    GuardianRules.NONE.withChat(new GuardianRules.Chat("a", 1, "", group, level));
                } catch (StoreException refused) {
                    could = false;
                }
                assertEquals(level + " " + group, can, could);
            }
        }
        assertNull(some().withoutChat(7).chat(7));
    }

    @Test
    public void theMostRulesStillFitInOneRecord() throws Exception {
        GuardianRules rules = GuardianRules.NONE;
        String wide = new String(new char[80]).replace("\0", "😀");
        String app = new String(new char[200]).replace("\0", "a");
        for (int i = 0; i < GuardianRules.MOST_CHATS; i++) {
            rules = rules.withChat(new GuardianRules.Chat(app + i, i + 1, wide, true, LogEntry.Level.SHOW));
        }
        boolean refused = false;
        try {
            rules.withChat(new GuardianRules.Chat("a", 9999, "", true, LogEntry.Level.SHOW));
        } catch (StoreException right) {
            refused = true;
        }
        assertTrue("too many", refused);
        store.open(true).change(rules);
        assertTrue(store.all.get(GUARDED).length < RecordFiles.MAX_VALUE_BYTES);
        assertEquals(GuardianRules.MOST_CHATS, store.open(false).rules().chats().size());
    }

    @Test
    public void damagedRulesAreReadOrRefusedAndNeverAnythingElse() throws Exception {
        byte[] good = some().bytes();
        Random random = new Random(3);
        int refused = 0;
        for (int round = 0; round < 20_000; round++) {
            byte[] bad = random.nextInt(3) == 0 ? Arrays.copyOf(good, random.nextInt(good.length + 5))
                    : good.clone();
            for (int i = random.nextInt(4); i > 0 && bad.length > 0; i--) {
                bad[random.nextInt(bad.length)] = (byte) random.nextInt(256);
            }
            try {
                GuardianRules.read(bad).bytes();
            } catch (IOException right) {
                refused++;
            }
        }
        assertTrue("" + refused, refused > 5_000);
    }

    // ---- The owner's lists ----------------------------------------------------------------

    private static final OwnerLists.Entry ANNA = OwnerLists.Entry.chat("chat", 7, "Anna", false);

    private static OwnerLists listed() throws StoreException {
        return OwnerLists.NONE.with(ANNA, true);
    }

    @Test
    public void theListsAndTheRulesLeaveEachOtherAlone() throws Exception {
        RuleBook book = store.open(true);
        assertEquals(0, book.lists().white().size());
        book.changeLists(listed());
        assertEquals("rules came first, or they would look lost", RuleBook.State.KNOWN, store.open(false).state());
        book.change(some());
        assertEquals(1, book.lists().white().size());
        book.changeLists(book.lists().with(OwnerLists.Entry.app("shop"), false));
        assertArrayEquals(some().bytes(), book.rules().bytes());
        RuleBook later = store.open(false);
        assertArrayEquals(some().bytes(), later.rules().bytes());
        assertEquals(1, later.lists().white().size());
        assertEquals(1, later.lists().black().size());
        assertEquals(RuleBook.State.KNOWN, later.standing());
    }

    /** The first thing on a list while the apps to leave out still have to be moved out of their old record. */
    @Test
    public void aListBeforeTheMoveIsDoneLosesNoRules() throws Exception {
        store.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
        store.stopAfter = 0;
        RuleBook book = store.open(false);
        try {
            book.changeLists(listed());
            fail("it is full");
        } catch (StoreException right) {
            assertTrue(book.rules().leavesOut("work"));
            assertEquals(0, book.lists().white().size());
        }
        store.stopAfter = -1;
        book.changeLists(listed());
        RuleBook later = store.open(false);
        assertTrue(later.rules().leavesOut("work"));
        assertEquals(1, later.lists().white().size());
    }

    /** Stopped at each step, before or after it was done: the old lists or the new ones, and the rules always. */
    @Test
    public void aChangeOfTheListsThatIsCutShortIsDoneOrNot() throws Exception {
        for (int way = 0; way < 4; way++) {
            Store each = new Store();
            RuleBook book = each.open(true);
            book.change(some());
            each.stopAfter = way < 2 ? 0 : -1;
            each.stopHavingDoneIt = way == 1;
            each.counter.stopBeforeRaising = way == 2;
            boolean done = true;
            try {
                book.changeLists(listed());
            } catch (StoreException stopped) {
                done = false;
            }
            each.stopAfter = -1;
            each.counter.stopBeforeRaising = false;
            RuleBook later = each.open(false);
            assertArrayEquals("way " + way, some().bytes(), later.rules().bytes());
            assertTrue("way " + way, !done || later.lists().white().size() == 1);
            later.changeLists(listed());
            assertEquals(1, each.open(false).lists().white().size());
        }
    }

    @Test
    public void listsThatMakeNoSenseDoNotTakeTheRulesWithThem() throws Exception {
        RuleBook book = store.open(true);
        book.change(some());
        store.guarded.put(RuleBook.LISTS, new byte[] {99});
        book = store.open(false);
        assertEquals(RuleBook.State.KNOWN, book.state());
        assertEquals(RuleBook.State.LISTS_LOST, book.standing());
        assertNull(book.lists());
        assertTrue(book.rules().mayHide("chat"));
        book.change(book.rules().withMayHide("chat", false));
        assertArrayEquals("they may be from a newer OwnBridge", new byte[] {99}, store.guarded.get(RuleBook.LISTS));
        try {
            book.changeLists(listed());
            fail("only the owner may give them up");
        } catch (StoreException right) {
            assertTrue(book.listsAreLost());
        }
        book.startListsAgain();
        assertEquals(0, store.open(false).lists().white().size());
        assertEquals(RuleBook.State.KNOWN, store.open(false).standing());
    }

    @Test
    public void startingAgainWipesNoListsThatCanBeReadAfterAll() throws Exception {
        RuleBook book = store.open(true);
        book.changeLists(listed());
        book.startListsAgain();
        assertEquals(1, book.lists().white().size());
        store.badReads = 1; // One bad read of the record looks like damage of the whole.
        try {
            book.startListsAgain();
        } catch (StoreException right) {
            assertNull(book.lists());
        }
        assertEquals(1, store.open(false).lists().white().size());
    }

    /** As when an older version left it out, or when it was cut short after the first of the two. */
    @Test
    public void anAppThatIsLeftOutGoesOffTheListsLaterToo() throws Exception {
        RuleBook book = store.open(true);
        book.changeLists(listed().with(OwnerLists.Entry.app("shop"), false));
        book.change(GuardianRules.NONE.withLeftOut("chat", true, NOW));
        book = store.open(false);
        assertEquals(1, book.lists().white().size());
        book.takeLeftOutAppsOffLists();
        assertEquals(0, store.open(false).lists().white().size());
        assertEquals(1, store.open(false).lists().black().size());
        store.stopAfter = 0; // Nothing is written if there is nothing to do.
        book.takeLeftOutAppsOffLists();
        assertTrue(book.rules().leavesOut("chat"));
    }

    @Test
    public void anOldCopyOfTheListsIsNotUsed() throws Exception {
        RuleBook book = store.open(true);
        book.changeLists(listed());
        byte[] before = store.all.get(GUARDED);
        book.changeLists(book.lists().without(ANNA));
        store.all.put(GUARDED, before);
        book = store.open(false);
        assertEquals(RuleBook.State.NOT_TRUSTED, book.standing());
        assertNull(book.lists());
        assertFalse("that is told as trouble with the rules", book.listsAreLost());
    }

    // ---- The move out of the old list -----------------------------------------------------

    @Test
    public void theOldListIsMovedAndThenRemoved() throws Exception {
        store.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
        assertTrue(store.open(false).rules().leavesOut("work"));
        assertEquals(Collections.singleton(GUARDED), store.all.keySet());
        assertEquals(GuardedRecords.State.GOOD, store.guarded.standing().state);
        assertTrue(store.open(false).rules().leavesOut("work"));
    }

    /** Stopped at each step, before or after it was done: the list counts at once and after a restart. */
    @Test
    public void aMoveThatIsCutShortIsDoneAgain() throws Exception {
        for (int step = 0; step < 3; step++) {
            for (int way = 0; way < 4; way++) {
                Store each = new Store();
                each.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
                each.stopAfter = step;
                each.stopHavingDoneIt = way % 2 == 1;
                each.counter.stopBeforeRaising = way >= 2;
                String at = "step " + step + " way " + way;
                assertTrue(at, each.open(false).rules().leavesOut("work"));
                each.stopAfter = -1;
                each.counter.stopBeforeRaising = false;
                assertTrue(at, each.open(false).rules().leavesOut("work"));
                assertEquals(at, Collections.singleton(GUARDED), each.all.keySet());
            }
        }
    }

    @Test
    public void onAFullPhoneTheOldListGoesOnCounting() throws Exception {
        store.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
        store.stopAfter = 0;
        RuleBook book = store.open(false);
        assertTrue(book.rules().leavesOut("work"));
        book.keep(); // It is in the store already, so a page of the log can be written.
        try {
            book.change(book.rules().withMayHide("chat", true));
            fail("it is full");
        } catch (StoreException right) {
            assertTrue(book.rules().leavesOut("work"));
            assertFalse(book.rules().mayHide("chat"));
        }
        store.stopAfter = -1;
        book.change(book.rules().withMayHide("chat", true));
        assertTrue(store.open(false).rules().leavesOut("work"));
        assertTrue(store.open(false).rules().mayHide("chat"));
    }

    @Test
    public void anOldListPutBackLaterChangesNothing() throws Exception {
        store.open(true).change(some());
        store.all.put(RuleBook.OLD_LIST, oldList("other", Long.MAX_VALUE));
        assertEquals(Collections.singletonList("work"), store.open(false).rules().leftOutApps());

        // Also after the owner started the safety settings again.
        store.all.remove(GUARDED);
        store.all.put(RuleBook.OLD_LIST, oldList("other", Long.MAX_VALUE));
        assertEquals(RuleBook.State.NOT_TRUSTED, store.open(false).state());
        assertTrue(store.guarded.startAgain(store.guarded.standing()));
        assertEquals(RuleBook.State.LOST, store.open(false).state());
    }

    @Test
    public void anOldListThatIsDamagedOrGoneIsLost() throws Exception {
        byte[] good = oldList("work", Long.MAX_VALUE);
        for (int cut = 0; cut < good.length; cut++) {
            Store each = new Store();
            each.all.put(RuleBook.OLD_LIST, Arrays.copyOf(good, cut));
            RuleBook book = each.open(false);
            assertEquals(RuleBook.State.LOST, book.state());
            assertNull(book.rules());
            book.startAgain();
            assertEquals(Collections.singleton(GUARDED), each.all.keySet());
            assertEquals(RuleBook.State.KNOWN, each.open(false).state());
        }
        assertEquals(RuleBook.State.LOST, store.open(false).state());
        assertEquals("also once the rest is empty", RuleBook.State.LOST, store.open(true).state());
    }

    /** One bad moment looks like damage. Starting again then must not wipe what is still there. */
    @Test
    public void oneFailedReadCostsTheOwnerNothing() throws Exception {
        store.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
        for (int bad = 1; bad <= 2; bad++) {
            store.badReads = bad;
            RuleBook book = store.open(false);
            assertNull(book.rules());
            store.badReads = 0;
            book.startAgain();
            assertTrue(book.rules().leavesOut("work"));
        }
        assertEquals(Collections.singleton(GUARDED), store.all.keySet());

        store.badReads = 1; // Now it is the guarded settings themselves.
        RuleBook book = store.open(false);
        assertEquals(RuleBook.State.NOT_TRUSTED, book.state());
        book.lookAgainUnlessKnown();
        book.lookIfNeeded();
        assertTrue(book.rules().leavesOut("work"));
    }

    /** The second bad moment is during the tap itself. */
    @Test
    public void aFailedReadDuringStartingAgainWipesNothing() throws Exception {
        RuleBook book = store.open(true);
        book.change(some());
        byte[] good = store.all.get(GUARDED);
        store.badReads = 1; // It is one bad moment, and the next read is fine again.
        try {
            book.startAgain();
            fail("nobody can tell");
        } catch (StoreException right) {
            assertArrayEquals(good, store.all.get(GUARDED));
        }
        assertTrue(store.open(false).rules().leavesOut("work"));
    }

    @Test
    public void anOldListThatCannotBeReadGetsMoreThanOneTry() throws Exception {
        for (int bad = 1; bad <= RuleBook.TRIES_BEFORE_WIPING; bad++) {
            Store each = new Store();
            each.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
            each.badOldList = 1;
            RuleBook book = each.open(false);
            assertEquals(RuleBook.State.LOST, book.state());
            each.badOldList = bad;
            book.startAgain();
            assertEquals("" + bad, bad < RuleBook.TRIES_BEFORE_WIPING, book.rules().leavesOut("work"));
        }
    }

    @Test
    public void anOldListThatWasReadBeforeIsNotWiped() throws Exception {
        store.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
        store.stopAfter = 0; // So it stays in the old list.
        RuleBook book = store.open(false);
        assertTrue(book.rules().leavesOut("work"));
        store.stopAfter = -1;
        store.badOldList = 100;
        try {
            book.startAgain();
            fail("it is there, and cannot be read now");
        } catch (StoreException right) {
            store.badOldList = 0;
            assertTrue(store.open(false).rules().leavesOut("work"));
        }
    }

    @Test
    public void aMoveThatDidNotFitIsFinishedLater() throws Exception {
        store.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
        store.stopAfter = 0;
        RuleBook book = store.open(false);
        store.stopAfter = -1;
        book.finishTheMove();
        assertEquals(Collections.singleton(GUARDED), store.all.keySet());
        assertTrue(book.rules().leavesOut("work"));
    }

    @Test
    public void savedRulesWithALevelAChatCannotHaveAreRefused() throws Exception {
        byte[] good = some().bytes();
        for (LogEntry.Level level : new LogEntry.Level[] {LogEntry.Level.LEFT_ALONE, LogEntry.Level.DIGEST}) {
            byte[] bad = good.clone();
            bad[bad.length - 1] = (byte) level.ordinal();
            bad[bad.length - 2] = 0; // One person.
            boolean refused = false;
            try {
                GuardianRules.read(bad);
            } catch (IOException right) {
                refused = true;
            }
            assertTrue(refused);
        }
    }

    // ---- Trust ----------------------------------------------------------------------------

    @Test
    public void anOldCopyOfTheRulesIsNotUsedUntilTheOwnerSettlesIt() throws Exception {
        RuleBook book = store.open(true);
        book.change(some());
        byte[] before = store.all.get(GUARDED);
        book.change(book.rules().withMayHide("chat", false));
        store.all.put(GUARDED, before);

        RuleBook later = store.open(false);
        assertEquals(RuleBook.State.NOT_TRUSTED, later.state());
        assertNull("nothing may be hidden", later.rules());
        try {
            later.startAgain();
            fail("that is for the Storage page");
        } catch (StoreException right) {
            assertArrayEquals(before, store.all.get(GUARDED));
        }
        assertTrue(store.guarded.accept(store.guarded.standing()));
        later.lookAgain();
        assertNull(later.rules());
        later.lookIfNeeded();
        assertTrue(later.rules().mayHide("chat"));
    }

    /** A key store that is busy for a moment must not cost the owner the rules. */
    @Test
    public void aKeyStoreThatDoesNotAnswerIsNotTakenForLostRules() throws Exception {
        store.open(true).change(some());
        Map<String, byte[]> before = new TreeMap<>(store.all);
        store.counter.busy = true;
        for (boolean isNew : new boolean[] {true, false}) {
            try {
                store.open(isNew);
                fail("nobody can tell");
            } catch (StoreException right) {
                assertEquals(before.keySet(), store.all.keySet());
            }
        }
        store.counter.busy = false;
        RuleBook book = store.open(false);
        assertTrue(book.rules().mayHide("chat"));

        // While it is open: the change fails, nobody knows, and starting again wipes nothing.
        store.counter.busy = true;
        try {
            book.change(GuardianRules.NONE);
            fail("it is busy");
        } catch (StoreException right) {
            assertNull(book.rules());
        }
        try {
            book.startAgain();
            fail("it is busy");
        } catch (StoreException right) {
            assertEquals(RuleBook.State.LOOK_AGAIN, book.state());
        }
        store.counter.busy = false;
        book.startAgain();
        assertTrue("they were known after all", book.rules().mayHide("chat"));
    }

    @Test
    public void aBusyKeyStoreInTheMoveLosesNothing() throws Exception {
        store.all.put(RuleBook.OLD_LIST, oldList("work", Long.MAX_VALUE));
        store.counter.busy = true;
        try {
            store.open(false);
            fail("nobody can tell");
        } catch (StoreException right) {
            assertEquals(Collections.singleton(RuleBook.OLD_LIST), store.all.keySet());
        }
        store.counter.busy = false;
        assertTrue(store.open(false).rules().leavesOut("work"));
    }

    @Test
    public void aChangeThatWasSavedAlthoughItSaidItFailedCounts() throws Exception {
        RuleBook book = store.open(true);
        store.counter.stopBeforeRaising = true;
        book.change(some());
        assertTrue(book.rules().mayHide("chat"));
        assertTrue(store.open(false).rules().mayHide("chat"));
    }

    @Test
    public void rulesFromANewerOwnBridgeAreNotGuessed() throws Exception {
        store.guarded.put(RuleBook.RULES, new byte[] {9});
        RuleBook book = store.open(false);
        assertEquals(RuleBook.State.LOST, book.state());
        book.startAgain();
        assertEquals(RuleBook.State.KNOWN, store.open(false).state());
    }

    // ---- The switch for clearing ----------------------------------------------------------

    private static final OwnerLists.Entry IMPORTANT = OwnerLists.Entry.chat("chat", 5, "Anna", false);

    private RuleBook clearing(boolean emptyIsMeant) throws StoreException {
        RuleBook book = store.open(true);
        if (!emptyIsMeant) {
            book.changeLists(OwnerLists.NONE.with(IMPORTANT, true));
        }
        book.changeClearing(Clearing.on(emptyIsMeant));
        return book;
    }

    @Test
    public void theSwitchForClearingComesBackAndLeavesTheRestAlone() throws Exception {
        RuleBook book = store.open(true);
        assertFalse("off until the owner puts it on", book.clearing().on);
        book.change(some());
        book.changeLists(OwnerLists.NONE.with(IMPORTANT, true));
        book.changeClearing(Clearing.on(false));
        RuleBook again = store.open(false);
        assertTrue(again.clearing().on);
        assertArrayEquals(some().bytes(), again.rules().bytes());
        assertEquals(1, again.lists().white().size());
        again.changeClearing(Clearing.OFF);
        assertFalse(store.open(false).clearing().on);
    }

    @Test
    public void itDoesNotGoOnWithAWhiteListThatIsEmptyByAccident() throws Exception {
        RuleBook book = store.open(true);
        try {
            book.changeClearing(Clearing.on(false));
            throw new AssertionError("the white list is empty");
        } catch (StoreException refused) {
            assertFalse(store.open(true).clearing().on);
        }
        book.changeClearing(Clearing.on(true));
        assertTrue(store.open(false).clearing().on);
    }

    @Test
    public void aWhiteListThatBecomesEmptySwitchesItOff() throws Exception {
        RuleBook book = clearing(false);
        OwnerLists.Entry shop = OwnerLists.Entry.app("shop");
        book.changeLists(book.lists().with(shop, true));
        book.changeLists(book.lists().without(IMPORTANT));
        assertTrue("something is left", book.clearing().on);
        book.changeLists(book.lists().with(shop, false));
        assertFalse("it went to the black list", book.clearing().on);
        assertFalse(store.open(false).clearing().on);
    }

    @Test
    public void emptyOnPurposeStaysOnUntilItIsEmptyByAccident() throws Exception {
        RuleBook book = clearing(true);
        book.changeLists(book.lists().with(OwnerLists.Entry.app("shop"), false));
        assertTrue("it was empty before", book.clearing().on);
        book.changeLists(book.lists().with(IMPORTANT, true));
        assertTrue(book.clearing().on);
        book.changeLists(book.lists().without(IMPORTANT));
        assertFalse("now it became empty", book.clearing().on);
    }

    @Test
    public void leavingOutTheOnlyImportantAppSwitchesItOff() throws Exception {
        RuleBook book = clearing(false);
        book.change(book.rules().withLeftOut("chat", true, NOW));
        assertTrue(book.clearing().on);
        book.takeLeftOutAppsOffLists();
        assertFalse(book.clearing().on);
        assertTrue(book.lists().white().isEmpty());
    }

    @Test
    public void startingTheListsAgainSwitchesItOff() throws Exception {
        clearing(true);
        store.guarded.put(RuleBook.LISTS, new byte[] {99});
        RuleBook book = store.open(false);
        assertTrue(book.listsAreLost());
        assertFalse("nobody knows what is important", book.clearing().worksWith(book.lists()));
        book.startListsAgain();
        assertFalse(book.clearing().on);
        assertTrue(book.lists().white().isEmpty());
    }

    @Test
    public void startingTheRulesAgainSwitchesItOff() throws Exception {
        clearing(false);
        store.guarded.put(RuleBook.RULES, new byte[] {99});
        RuleBook book = store.open(false);
        assertEquals(RuleBook.State.LOST, book.state());
        assertFalse("not known is off", book.clearing().on);
        book.startAgain();
        assertEquals(RuleBook.State.KNOWN, book.state());
        assertFalse(book.clearing().on);
        assertFalse(store.open(false).clearing().on);
    }

    @Test
    public void aSwitchThatMakesNoSenseIsOffAndTakesNothingWithIt() throws Exception {
        clearing(false);
        store.guarded.put(RuleBook.CLEARING, new byte[] {99, 1, 1});
        RuleBook book = store.open(false);
        assertFalse(book.clearing().on);
        assertEquals(1, book.lists().white().size());
        assertEquals(RuleBook.State.KNOWN, book.standing());
    }

    /** Whatever moment the app stops at, it is never on with a white list that was lost. */
    @Test
    public void cutShortItIsNeverOnWithAListThatBecameEmpty() throws Exception {
        for (boolean havingDoneIt : new boolean[] {false, true}) {
            for (int stop = 0; stop < 8; stop++) {
                Store fresh = new Store();
                RuleBook book = fresh.open(true);
                book.changeLists(OwnerLists.NONE.with(IMPORTANT, true));
                book.changeClearing(Clearing.on(false));
                fresh.stopAfter = stop;
                fresh.stopHavingDoneIt = havingDoneIt;
                try {
                    book.changeLists(OwnerLists.NONE);
                } catch (StoreException stopped) {
                    // As when the phone goes off.
                }
                fresh.stopAfter = -1;
                RuleBook after = fresh.open(false);
                assertEquals(RuleBook.State.KNOWN, after.state());
                assertTrue(!after.clearing().on || !after.lists().white().isEmpty());
            }
        }
    }
}
