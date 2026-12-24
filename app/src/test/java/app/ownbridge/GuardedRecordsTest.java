// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** The old copy alarm, on real encrypted files and a counter that stands in for the key store. */
public class GuardedRecordsTest {
    private static final String NAME = "guarded-settings";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    /** Stands in for the key store. Can be told to fail once, as if the app was stopped there. */
    private static final class TestCounter implements UpCounter {
        Mark mark = Mark.NONE;
        boolean stopBeforeRaising;

        @Override
        public Mark read() {
            return mark;
        }

        @Override
        public void raise(Mark to) throws StoreException {
            if (stopBeforeRaising) {
                stopBeforeRaising = false;
                throw new StoreException("stopped");
            }
            if (to.number <= mark.number) {
                throw new StoreException("only up");
            }
            mark = to;
        }

        @Override
        public void clear() {
            mark = Mark.NONE;
        }
    }

    private final TestCounter counter = new TestCounter();
    private File folder;
    private RecordFiles files;
    private GuardedRecords guarded;

    @Before
    public void setUp() throws Exception {
        folder = temp.newFolder("store");
        files = new RecordFiles(folder, "working", KeyEnvelope.newDataKey());
        guarded = new GuardedRecords(files, counter, NAME);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private GuardedRecords.State stateNow() throws StoreException {
        return guarded.standing().state;
    }

    private File onlyFile() {
        File[] found = folder.listFiles((dir, name) -> name.endsWith(".rec"));
        assertEquals(1, found.length);
        return found[0];
    }

    private void assertRefused() {
        try {
            guarded.get("rule");
            fail("settings that are not trusted must not be given out");
        } catch (StoreException expected) {
            assertTrue(expected.getMessage().contains("not the latest"));
        }
        try {
            guarded.put("rule", bytes("x"));
            fail("a change must not hide that something was wrong");
        } catch (StoreException expected) {
            assertTrue(expected.getMessage().contains("not the latest"));
        }
        try {
            guarded.remove("rule");
            fail("a removal must not hide it either");
        } catch (StoreException expected) {
            assertTrue(expected.getMessage().contains("not the latest"));
        }
    }

    @Test
    public void nothingStoredIsEmptyAndTrusted() throws Exception {
        assertEquals(GuardedRecords.State.EMPTY, stateNow());
        assertNull(guarded.get("rule"));
    }

    @Test
    public void settingsComeBackAndEachChangeCounts() throws Exception {
        guarded.put("rule", bytes("a"));
        guarded.put("other", bytes(""));
        guarded.put("rule", bytes("b"));
        assertArrayEquals(bytes("b"), guarded.get("rule"));
        assertArrayEquals(bytes(""), guarded.get("other"));
        guarded.remove("other");
        assertNull(guarded.get("other"));
        assertEquals(4, counter.mark.number);
        assertEquals(GuardedRecords.State.GOOD, stateNow());
    }

    @Test
    public void removingWhatIsNotThereChangesNothing() throws Exception {
        guarded.remove("rule");
        assertEquals(GuardedRecords.State.EMPTY, stateNow());
        assertEquals(0, counter.mark.number);
    }

    @Test
    public void anOldCopyIsNoticedAndNotUsed() throws Exception {
        guarded.put("rule", bytes("strict"));
        byte[] old = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("stricter"));
        Files.write(onlyFile().toPath(), old);
        assertEquals(GuardedRecords.State.OLDER, stateNow());
        assertRefused();
        assertEquals("looking must not settle it", GuardedRecords.State.OLDER, stateNow());
    }

    @Test
    public void theOwnerCanAcceptAnOldCopy() throws Exception {
        guarded.put("rule", bytes("backup"));
        byte[] old = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("later"));
        byte[] later = Files.readAllBytes(onlyFile().toPath());
        Files.write(onlyFile().toPath(), old);
        guarded.accept(guarded.standing());
        assertEquals(GuardedRecords.State.GOOD, stateNow());
        assertArrayEquals(bytes("backup"), guarded.get("rule"));
        // Both copies from before are old now, also the one that was the latest.
        Files.write(onlyFile().toPath(), later);
        assertEquals(GuardedRecords.State.OLDER, stateNow());
        Files.write(onlyFile().toPath(), old);
        assertEquals(GuardedRecords.State.OLDER, stateNow());
    }

    @Test
    public void theOwnerCanStartAgainInsteadOfUsingAnOldCopy() throws Exception {
        guarded.put("rule", bytes("old"));
        byte[] old = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("new"));
        Files.write(onlyFile().toPath(), old);
        guarded.startAgain(guarded.standing());
        assertEquals(GuardedRecords.State.GOOD, stateNow());
        assertNull(guarded.get("rule"));
        Files.write(onlyFile().toPath(), old);
        assertEquals(GuardedRecords.State.OLDER, stateNow());
    }

    @Test
    public void aRemovedRecordIsNoticed() throws Exception {
        guarded.put("rule", bytes("a"));
        assertTrue(onlyFile().delete());
        assertEquals(GuardedRecords.State.MISSING, stateNow());
        assertRefused();
        guarded.accept(guarded.standing());
        assertNull(guarded.get("rule"));
        assertEquals(GuardedRecords.State.GOOD, stateNow());
    }

    @Test
    public void aDamagedRecordIsNoticed() throws Exception {
        guarded.put("rule", bytes("a"));
        Files.write(onlyFile().toPath(), new byte[] {1, 2, 3});
        assertEquals(GuardedRecords.State.DAMAGED, stateNow());
        assertRefused();
        guarded.accept(guarded.standing());
        assertEquals(GuardedRecords.State.GOOD, stateNow());
    }

    @Test
    public void stoppingBetweenTheRecordAndTheCounterIsRepaired() throws Exception {
        guarded.put("rule", bytes("a"));
        counter.stopBeforeRaising = true;
        try {
            guarded.put("rule", bytes("b"));
            fail("the counter was not raised, so this must be said");
        } catch (StoreException expected) {
            assertEquals("stopped", expected.getMessage());
        }
        assertEquals(1, counter.mark.number);
        GuardedRecords restarted = new GuardedRecords(files, counter, NAME);
        assertEquals(GuardedRecords.State.GOOD, restarted.standing().state);
        assertArrayEquals(bytes("b"), restarted.get("rule"));
        assertEquals(2, counter.mark.number);
    }

    @Test
    public void stoppingInTheVeryFirstChangeIsRepairedToo() throws Exception {
        counter.stopBeforeRaising = true;
        try {
            guarded.put("rule", bytes("a"));
            fail();
        } catch (StoreException expected) {
            assertEquals(0, counter.mark.number);
        }
        assertArrayEquals(bytes("a"), guarded.get("rule"));
        assertEquals(1, counter.mark.number);
    }

    /** Found by the second review: two versions with the same number, of which one was cut short. */
    @Test
    public void aChangeThatWasCutShortCannotComeBackInPlaceOfALaterOne() throws Exception {
        guarded.put("rule", bytes("normal"));
        byte[] normal = Files.readAllBytes(onlyFile().toPath());
        counter.stopBeforeRaising = true;
        try {
            guarded.put("rule", bytes("loose"));
            fail();
        } catch (StoreException expected) {
            assertEquals(1, counter.mark.number);
        }
        byte[] loose = Files.readAllBytes(onlyFile().toPath());
        Files.write(onlyFile().toPath(), normal);
        guarded.put("rule", bytes("strict"));
        Files.write(onlyFile().toPath(), loose);
        assertEquals(GuardedRecords.State.OLDER, stateNow());
        assertRefused();
    }

    @Test
    public void aRecordOneAheadThatDoesNotFollowIsNotTrusted() throws Exception {
        guarded.put("rule", bytes("a"));
        guarded.put("rule", bytes("b"));
        counter.mark = new UpCounter.Mark(1, "another tag");
        assertEquals(GuardedRecords.State.COUNTER_LOST, stateNow());
    }

    @Test
    public void onlyWhatTheOwnerWasShownIsAccepted() throws Exception {
        guarded.put("rule", bytes("a"));
        byte[] first = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("b"));
        byte[] second = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("c"));
        Files.write(onlyFile().toPath(), first);
        GuardedRecords.Standing shown = guarded.standing();
        Files.write(onlyFile().toPath(), second);
        assertFalse("another old copy took its place", guarded.accept(shown));
        assertFalse(guarded.startAgain(shown));
        assertEquals(GuardedRecords.State.OLDER, stateNow());
        assertTrue(guarded.accept(guarded.standing()));
        assertArrayEquals(bytes("b"), guarded.get("rule"));
        assertFalse("nothing to settle when all is well", guarded.startAgain(guarded.standing()));
        assertArrayEquals(bytes("b"), guarded.get("rule"));
    }

    @Test
    public void twoObjectsOverOneRecordDoNotLoseEachOthersChanges() throws Exception {
        GuardedRecords other = new GuardedRecords(files, counter, NAME);
        List<Throwable> failed = Collections.synchronizedList(new ArrayList<>());
        Thread[] writers = new Thread[2];
        for (int i = 0; i < 2; i++) {
            GuardedRecords mine = i == 0 ? guarded : other;
            String name = "writer" + i + ".";
            writers[i] = new Thread(() -> {
                try {
                    for (int n = 0; n < 40; n++) {
                        mine.put(name + n, bytes("x"));
                    }
                } catch (StoreException | RuntimeException error) {
                    failed.add(error);
                }
            });
            writers[i].start();
        }
        for (Thread each : writers) {
            each.join();
        }
        assertEquals(Collections.emptyList(), failed);
        for (int n = 0; n < 40; n++) {
            assertArrayEquals(bytes("x"), guarded.get("writer0." + n));
            assertArrayEquals(bytes("x"), guarded.get("writer1." + n));
        }
    }

    @Test
    public void aLostCounterAsksTheOwnerAndDoesNotLockAnyoneOut() throws Exception {
        for (String each : new String[] {"a", "b", "c"}) {
            guarded.put("rule", bytes(each));
        }
        counter.clear();
        assertEquals(GuardedRecords.State.COUNTER_LOST, stateNow());
        assertRefused();
        guarded.accept(guarded.standing());
        assertArrayEquals(bytes("c"), guarded.get("rule"));
        assertEquals(4, counter.mark.number);
    }

    @Test
    public void aCounterAtItsVeryEndRefusesAndDoesNotGoRound() throws Exception {
        counter.mark = new UpCounter.Mark(Long.MAX_VALUE - 1, "t");
        guarded.accept(guarded.standing()); // The record is missing, so this starts again, with the last number there is.
        assertEquals(Long.MAX_VALUE, counter.mark.number);
        assertEquals(GuardedRecords.State.GOOD, stateNow());
        try {
            guarded.put("rule", bytes("a"));
            fail("going round to a low number would switch the alarm off");
        } catch (StoreException expected) {
            assertTrue(expected.getMessage().contains("full"));
        }
        assertEquals(GuardedRecords.State.GOOD, stateNow());
        assertNull(guarded.get("rule"));
    }

    @Test
    public void bytesThatMakeNoSenseAreDamagedAndNeverACrash() throws Exception {
        Random random = new Random(45);
        for (int round = 0; round < 5000; round++) {
            byte[] junk = new byte[random.nextInt(60)];
            random.nextBytes(junk);
            if (junk.length > 0 && random.nextBoolean()) {
                junk[0] = 1; // Past the format check, to the lengths.
                for (int i = 1; i < Math.min(12, junk.length); i++) {
                    junk[i] = 0;
                }
            }
            files.put(NAME, junk);
            stateNow(); // Must not throw.
        }
    }

    /** Every order of changes, stops, old copies and answers: an older setting is never given out unasked. */
    @Test
    public void whateverHappensAnOldSettingIsNeverGivenOutUnasked() throws Exception {
        Random random = new Random(24);
        for (int phone = 0; phone < 60; phone++) {
            setUpAgain();
            byte[][] copies = new byte[8][];
            String latest = null;
            // Changes the owner made that were cut short. Until the next change that counts, any one
            // of them may still turn up as the latest. After that, none of them may.
            Set<String> cutShort = new HashSet<>();
            for (int step = 0; step < 60; step++) {
                switch (random.nextInt(6)) {
                    case 0:
                    case 1:
                        if (stateNow() == GuardedRecords.State.GOOD
                                || stateNow() == GuardedRecords.State.EMPTY) {
                            String next = phone + "." + step;
                            counter.stopBeforeRaising = random.nextInt(4) == 0;
                            try {
                                guarded.put("rule", bytes(next));
                                latest = next;
                                cutShort.clear();
                            } catch (StoreException stopped) {
                                cutShort.add(next);
                                byte[] copy = copies[random.nextInt(8)];
                                copies[random.nextInt(8)] = files.get(NAME);
                                if (copy != null && random.nextBoolean()) {
                                    files.put(NAME, copy); // Before anything can look and repair.
                                }
                            }
                        }
                        break;
                    case 2:
                        copies[random.nextInt(8)] = files.get(NAME);
                        break;
                    case 3:
                        byte[] back = copies[random.nextInt(8)];
                        if (back != null) {
                            files.put(NAME, back);
                        }
                        break;
                    case 4:
                        files.remove(NAME);
                        break;
                    default:
                        if (stateNow() != GuardedRecords.State.GOOD
                                && stateNow() != GuardedRecords.State.EMPTY) {
                            guarded.accept(guarded.standing());
                            byte[] accepted = guarded.get("rule");
                            latest = accepted == null ? null
                                    : new String(accepted, StandardCharsets.UTF_8);
                            cutShort.clear();
                        }
                        break;
                }
                GuardedRecords.State state = stateNow();
                if (state == GuardedRecords.State.GOOD || state == GuardedRecords.State.EMPTY) {
                    byte[] given = guarded.get("rule");
                    String text = given == null ? null : new String(given, StandardCharsets.UTF_8);
                    if (cutShort.contains(text)) {
                        latest = text;
                        cutShort.clear();
                    }
                    assertEquals(latest, text);
                }
            }
        }
    }

    private void setUpAgain() throws Exception {
        files.eraseAll();
        counter.clear();
    }

    @Test
    public void theOwnersCheckPassesAndLeavesNothingBehind() throws Exception {
        OldCopyCheck.run(files, counter);
        assertEquals(0, counter.mark.number);
        assertEquals(0, files.list().names.size());
    }

    @Test
    public void theOwnersCheckFailsIfTheCounterDoesNotCount() throws Exception {
        UpCounter stuck = new UpCounter() {
            @Override
            public Mark read() {
                return new Mark(1, "t");
            }

            @Override
            public void raise(Mark to) {
            }

            @Override
            public void clear() {
            }
        };
        try {
            OldCopyCheck.run(files, stuck);
            fail("a counter that does not count must fail the check");
        } catch (StoreException expected) {
            assertEquals(0, files.list().names.size());
        }
    }
}
