// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
import java.util.Arrays;

public class RecordFilesTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private File folder;
    private byte[] key;

    @Before
    public void setUp() throws Exception {
        folder = temp.newFolder("store");
        key = KeyEnvelope.newDataKey();
    }

    private RecordFiles store() throws StoreException {
        return new RecordFiles(folder, "working", key);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private File onlyRecordFile() {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".rec"));
        assertEquals(1, files.length);
        return files[0];
    }

    @Test
    public void aRecordComesBackAsItWasPut() throws Exception {
        store().put("mail.password", bytes("correct horse"));
        assertArrayEquals(bytes("correct horse"), store().get("mail.password"));
    }

    @Test
    public void aMissingRecordIsNull() throws Exception {
        assertNull(store().get("nothing here"));
    }

    @Test
    public void emptyAndLargeValuesWork() throws Exception {
        byte[] large = new byte[RecordFiles.MAX_VALUE_BYTES];
        new java.util.Random(7).nextBytes(large);
        RecordFiles files = store();
        files.put("empty", new byte[0]);
        files.put("large", large);
        assertArrayEquals(new byte[0], files.get("empty"));
        assertArrayEquals(large, files.get("large"));
    }

    @Test
    public void aValueOverTheLimitIsRefused() throws Exception {
        try {
            store().put("too big", new byte[RecordFiles.MAX_VALUE_BYTES + 1]);
            fail("should be refused");
        } catch (StoreException expected) {
            assertTrue(expected.getMessage().contains("at most"));
        }
    }

    @Test
    public void namesWithOddCharactersWork() throws Exception {
        RecordFiles files = store();
        files.put("a/b\\c:d é 日本 \n", bytes("x"));
        assertArrayEquals(bytes("x"), files.get("a/b\\c:d é 日本 \n"));
    }

    @Test
    public void putAgainReplacesTheValue() throws Exception {
        RecordFiles files = store();
        files.put("n", bytes("one"));
        files.put("n", bytes("two"));
        assertArrayEquals(bytes("two"), files.get("n"));
        assertEquals(1, files.list().names.size());
    }

    @Test
    public void removeDeletesTheRecordAndNothingElse() throws Exception {
        RecordFiles files = store();
        files.put("keep", bytes("1"));
        files.put("drop", bytes("2"));
        files.remove("drop");
        files.remove("never existed"); // Not an error.
        assertNull(files.get("drop"));
        assertArrayEquals(bytes("1"), files.get("keep"));
    }

    @Test
    public void theListIsSortedAndHoldsEveryName() throws Exception {
        RecordFiles files = store();
        files.put("zebra", bytes("1"));
        files.put("apple", bytes("2"));
        files.put("mango", bytes("3"));
        RecordFiles.Listing listing = files.list();
        assertEquals(Arrays.asList("apple", "mango", "zebra"), listing.names);
        assertEquals(0, listing.unreadable);
    }

    @Test
    public void theFolderHoldsNeitherNamesNorValues() throws Exception {
        store().put("bank.login.secret-name", bytes("hunter2-value"));
        File file = onlyRecordFile();
        String bytes = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
        assertFalse(file.getName().contains("bank"));
        assertFalse(bytes.contains("hunter2"));
        assertFalse(bytes.contains("bank.login"));
    }

    @Test
    public void theSameValueLooksDifferentEachTime() throws Exception {
        RecordFiles files = store();
        files.put("n", bytes("same"));
        byte[] first = Files.readAllBytes(onlyRecordFile().toPath());
        files.put("n", bytes("same"));
        byte[] second = Files.readAllBytes(onlyRecordFile().toPath());
        assertFalse(Arrays.equals(first, second));
    }

    @Test
    public void aRecordLockedWithAnotherKeyWillNotOpenEvenUnderTheRightName() throws Exception {
        store().put("n", bytes("secret"));
        File mine = onlyRecordFile();
        File otherFolder = temp.newFolder("other");
        RecordFiles other = new RecordFiles(otherFolder, "working", KeyEnvelope.newDataKey());
        other.put("n", bytes("theirs"));
        File theirs = otherFolder.listFiles((dir, name) -> name.endsWith(".rec"))[0];
        Files.copy(mine.toPath(), theirs.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try {
            other.get("n");
            fail("a record locked with another key must not open");
        } catch (StoreException expected) {
            // Good: the check tag does not match.
        }
    }

    @Test
    public void aWrongKeyFindsNoRecordByName() throws Exception {
        store().put("n", bytes("secret"));
        RecordFiles other = new RecordFiles(folder, "working", KeyEnvelope.newDataKey());
        assertNull(other.get("n"));
        RecordFiles.Listing listing = other.list();
        assertTrue(listing.names.isEmpty());
        assertEquals(1, listing.unreadable);
    }

    @Test
    public void everyFlippedByteIsCaught() throws Exception {
        store().put("n", bytes("secret value"));
        File file = onlyRecordFile();
        byte[] original = Files.readAllBytes(file.toPath());
        for (int i = 0; i < original.length; i++) {
            byte[] changed = original.clone();
            changed[i] ^= 0x01;
            Files.write(file.toPath(), changed);
            try {
                byte[] got = store().get("n");
                fail("byte " + i + " changed and the record still opened: " + Arrays.toString(got));
            } catch (StoreException expected) {
                // Good.
            }
        }
    }

    @Test
    public void aTruncatedRecordIsRefused() throws Exception {
        store().put("n", bytes("secret value"));
        File file = onlyRecordFile();
        byte[] original = Files.readAllBytes(file.toPath());
        for (int length : new int[] {0, 1, 13, original.length - 1}) {
            Files.write(file.toPath(), Arrays.copyOf(original, length));
            try {
                store().get("n");
                fail("a record cut to " + length + " bytes still opened");
            } catch (StoreException expected) {
                // Good.
            }
        }
    }

    @Test
    public void aRecordCopiedToAnotherNameIsRefused() throws Exception {
        RecordFiles files = store();
        files.put("small", bytes("1"));
        files.put("other", bytes("2"));
        File[] all = folder.listFiles((dir, name) -> name.endsWith(".rec"));
        File a = all[0];
        File b = all[1];
        Files.copy(a.toPath(), b.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        int failures = 0;
        for (String name : new String[] {"small", "other"}) {
            try {
                files.get(name);
            } catch (StoreException caught) {
                failures++;
            }
        }
        assertEquals("the copied record must fail where it does not belong", 1, failures);
    }

    @Test
    public void aRecordMovedToTheOtherStoreIsRefused() throws Exception {
        store().put("n", bytes("secret"));
        File working = onlyRecordFile();
        File privateFolder = temp.newFolder("private");
        Files.copy(working.toPath(), new File(privateFolder, working.getName()).toPath());
        RecordFiles privateStore = new RecordFiles(privateFolder, "private", key); // Same key.
        try {
            privateStore.get("n");
            fail("a record from the working store must not open in the private store");
        } catch (StoreException expected) {
            // Good: the level is part of the check.
        }
    }

    @Test
    public void aLeftoverTemporaryFileIsIgnored() throws Exception {
        RecordFiles files = store();
        files.put("n", bytes("secret"));
        Files.write(new File(folder, "half-written.rec.tmp").toPath(), new byte[] {1, 2, 3});
        assertEquals(1, files.list().names.size());
        assertEquals(0, files.list().unreadable);
    }

    @Test
    public void eraseAllRemovesRecordsOnly() throws Exception {
        RecordFiles files = store();
        files.put("a", bytes("1"));
        files.put("b", bytes("2"));
        File keep = new File(folder, "data.key");
        Files.write(keep.toPath(), new byte[] {9});
        files.eraseAll();
        assertTrue(files.list().names.isEmpty());
        assertTrue(keep.isFile());
    }

    @Test
    public void aShortKeyIsRefused() throws Exception {
        try {
            new RecordFiles(folder, "working", new byte[16]);
            fail("a 16 byte key must be refused");
        } catch (StoreException expected) {
            assertNotEquals("", expected.getMessage());
        }
    }

    @Test
    public void manyWritersToTheSameRecordNeverLeaveItDamaged() throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        java.util.List<java.util.concurrent.Future<?>> jobs = new java.util.ArrayList<>();
        for (int t = 0; t < 8; t++) {
            final int writer = t;
            jobs.add(pool.submit(() -> {
                // Each writer has its own object over the same folder, as the app does.
                RecordFiles mine = new RecordFiles(folder, "working", key);
                for (int i = 0; i < 25; i++) {
                    mine.put("shared", bytes("writer " + writer + " round " + i));
                }
                return null;
            }));
        }
        for (java.util.concurrent.Future<?> job : jobs) {
            job.get();
        }
        pool.shutdown();
        String last = new String(store().get("shared"), StandardCharsets.UTF_8);
        assertTrue(last, last.startsWith("writer "));
        assertEquals(1, store().list().names.size());
        assertEquals(0, store().list().unreadable);
    }
}
