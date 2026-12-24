// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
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
import java.util.Random;

/** The old copy alarm, on real encrypted files and a counter that stands in for the key store. */
public class GuardedRecordsTest {
    private static final String NAME = "guarded-settings";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    /** Stands in for the key store. Can be told to fail once, as if the app was stopped there. */
    private static final class TestCounter implements UpCounter {
        long number;
        boolean stopBeforeRaising;

        @Override
        public long read() {
            return number;
        }

        @Override
        public void raise(long to) throws StoreException {
            if (stopBeforeRaising) {
                stopBeforeRaising = false;
                throw new StoreException("stopped");
            }
            if (to <= number) {
                throw new StoreException("only up");
            }
            number = to;
        }

        @Override
        public void clear() {
            number = 0;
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
        assertEquals(GuardedRecords.State.EMPTY, guarded.state());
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
        assertEquals(4, counter.number);
        assertEquals(GuardedRecords.State.GOOD, guarded.state());
    }

    @Test
    public void removingWhatIsNotThereChangesNothing() throws Exception {
        guarded.remove("rule");
        assertEquals(GuardedRecords.State.EMPTY, guarded.state());
        assertEquals(0, counter.number);
    }

    @Test
    public void anOldCopyIsNoticedAndNotUsed() throws Exception {
        guarded.put("rule", bytes("strict"));
        byte[] old = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("stricter"));
        Files.write(onlyFile().toPath(), old);
        assertEquals(GuardedRecords.State.OLDER, guarded.state());
        assertRefused();
        assertEquals("looking must not settle it", GuardedRecords.State.OLDER, guarded.state());
    }

    @Test
    public void theOwnerCanAcceptAnOldCopy() throws Exception {
        guarded.put("rule", bytes("backup"));
        byte[] old = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("later"));
        byte[] later = Files.readAllBytes(onlyFile().toPath());
        Files.write(onlyFile().toPath(), old);
        guarded.accept();
        assertEquals(GuardedRecords.State.GOOD, guarded.state());
        assertArrayEquals(bytes("backup"), guarded.get("rule"));
        // Both copies from before are old now, also the one that was the latest.
        Files.write(onlyFile().toPath(), later);
        assertEquals(GuardedRecords.State.OLDER, guarded.state());
        Files.write(onlyFile().toPath(), old);
        assertEquals(GuardedRecords.State.OLDER, guarded.state());
    }

    @Test
    public void theOwnerCanStartAgainInsteadOfUsingAnOldCopy() throws Exception {
        guarded.put("rule", bytes("old"));
        byte[] old = Files.readAllBytes(onlyFile().toPath());
        guarded.put("rule", bytes("new"));
        Files.write(onlyFile().toPath(), old);
        guarded.startAgain();
        assertEquals(GuardedRecords.State.GOOD, guarded.state());
        assertNull(guarded.get("rule"));
        Files.write(onlyFile().toPath(), old);
        assertEquals(GuardedRecords.State.OLDER, guarded.state());
    }

    @Test
    public void aRemovedRecordIsNoticed() throws Exception {
        guarded.put("rule", bytes("a"));
        assertTrue(onlyFile().delete());
        assertEquals(GuardedRecords.State.MISSING, guarded.state());
        assertRefused();
        guarded.accept();
        assertNull(guarded.get("rule"));
        assertEquals(GuardedRecords.State.GOOD, guarded.state());
    }

    @Test
    public void aDamagedRecordIsNoticed() throws Exception {
        guarded.put("rule", bytes("a"));
        Files.write(onlyFile().toPath(), new byte[] {1, 2, 3});
        assertEquals(GuardedRecords.State.DAMAGED, guarded.state());
        assertRefused();
        guarded.accept();
        assertEquals(GuardedRecords.State.GOOD, guarded.state());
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
        assertEquals(1, counter.number);
        GuardedRecords restarted = new GuardedRecords(files, counter, NAME);
        assertEquals(GuardedRecords.State.GOOD, restarted.state());
        assertArrayEquals(bytes("b"), restarted.get("rule"));
        assertEquals(2, counter.number);
    }

    @Test
    public void stoppingInTheVeryFirstChangeIsRepairedToo() throws Exception {
        counter.stopBeforeRaising = true;
        try {
            guarded.put("rule", bytes("a"));
            fail();
        } catch (StoreException expected) {
            assertEquals(0, counter.number);
        }
        assertArrayEquals(bytes("a"), guarded.get("rule"));
        assertEquals(1, counter.number);
    }

    @Test
    public void aLostCounterAsksTheOwnerAndDoesNotLockAnyoneOut() throws Exception {
        for (String each : new String[] {"a", "b", "c"}) {
            guarded.put("rule", bytes(each));
        }
        counter.clear();
        assertEquals(GuardedRecords.State.COUNTER_LOST, guarded.state());
        assertRefused();
        guarded.accept();
        assertArrayEquals(bytes("c"), guarded.get("rule"));
        assertEquals(4, counter.number);
    }

    @Test
    public void aCounterAtItsVeryEndRefusesAndDoesNotGoRound() throws Exception {
        counter.number = Long.MAX_VALUE - 1;
        guarded.accept(); // The record is missing, so this starts again, with the last number there is.
        assertEquals(Long.MAX_VALUE, counter.number);
        assertEquals(GuardedRecords.State.GOOD, guarded.state());
        try {
            guarded.put("rule", bytes("a"));
            fail("going round to a low number would switch the alarm off");
        } catch (StoreException expected) {
            assertTrue(expected.getMessage().contains("full"));
        }
        assertEquals(GuardedRecords.State.GOOD, guarded.state());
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
            guarded.state(); // Must not throw.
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
            for (int step = 0; step < 60; step++) {
                switch (random.nextInt(6)) {
                    case 0:
                    case 1:
                        if (guarded.state() == GuardedRecords.State.GOOD
                                || guarded.state() == GuardedRecords.State.EMPTY) {
                            latest = phone + "." + step;
                            guarded.put("rule", bytes(latest));
                        }
                        break;
                    case 2:
                        copies[random.nextInt(8)] = files.get(NAME);
                        break;
                    case 3:
                        byte[] copy = copies[random.nextInt(8)];
                        if (copy != null) {
                            files.put(NAME, copy);
                        }
                        break;
                    case 4:
                        files.remove(NAME);
                        break;
                    default:
                        if (guarded.state() != GuardedRecords.State.GOOD
                                && guarded.state() != GuardedRecords.State.EMPTY) {
                            guarded.accept();
                            byte[] accepted = guarded.get("rule");
                            latest = accepted == null ? null
                                    : new String(accepted, StandardCharsets.UTF_8);
                        }
                        break;
                }
                GuardedRecords.State state = guarded.state();
                if (state == GuardedRecords.State.GOOD || state == GuardedRecords.State.EMPTY) {
                    byte[] given = guarded.get("rule");
                    assertEquals(latest, given == null ? null
                            : new String(given, StandardCharsets.UTF_8));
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
        assertEquals(0, counter.number);
        assertEquals(0, files.list().names.size());
    }

    @Test
    public void theOwnersCheckFailsIfTheCounterDoesNotCount() throws Exception {
        UpCounter stuck = new UpCounter() {
            @Override
            public long read() {
                return 1;
            }

            @Override
            public void raise(long to) {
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
