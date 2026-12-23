// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;

/** The private store's records: nothing may work before opening, after the minute, or after lock. */
public class TimedRecordsTest {
    private static final long MINUTE = 60_000;

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private File folder;
    private byte[] key;
    private SessionKey session;
    private long now;
    private TimedRecords records;

    @Before
    public void setUp() throws Exception {
        folder = temp.newFolder("private");
        key = KeyEnvelope.newDataKey();
        session = new SessionKey(MINUTE);
        now = 1_000;
        records = new TimedRecords(folder, "private", session, () -> now);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private void assertLocked(ThrowingCall call) {
        try {
            call.run();
            fail("a locked store must refuse");
        } catch (StoreException expected) {
            assertEquals(TimedRecords.LOCKED, expected.getMessage());
        }
    }

    private interface ThrowingCall {
        void run() throws StoreException;
    }

    @Test
    public void neverOpenedRefusesEveryCall() {
        assertLocked(() -> records.put("a", bytes("1")));
        assertLocked(() -> records.get("a"));
        assertLocked(() -> records.remove("a"));
        assertLocked(records::list);
    }

    @Test
    public void whileOpenItReadsAndWrites() throws Exception {
        session.open(key, now);
        records.put("mail", bytes("app password"));
        assertArrayEquals(bytes("app password"), records.get("mail"));
        assertEquals(1, records.list().names.size());
        records.remove("mail");
        assertNull(records.get("mail"));
    }

    @Test
    public void aReferenceKeptFromWhileItWasOpenGivesNothingAfterTheMinute() throws Exception {
        session.open(key, now);
        Records kept = records; // what a caller that holds on to it has
        kept.put("mail", bytes("app password"));
        now += MINUTE - 1;
        assertArrayEquals(bytes("app password"), kept.get("mail"));
        now += 1;
        assertLocked(() -> kept.get("mail"));
        assertLocked(() -> kept.put("other", bytes("x")));
        assertLocked(() -> kept.remove("mail"));
        assertLocked(kept::list);
    }

    @Test
    public void lockStopsItAtOnceAndOpeningAgainRestoresIt() throws Exception {
        session.open(key, now);
        records.put("mail", bytes("app password"));
        session.close();
        assertLocked(() -> records.get("mail"));
        session.open(key, now);
        assertArrayEquals(bytes("app password"), records.get("mail"));
    }

    @Test
    public void aDifferentKeyDoesNotSeeWhatAnotherKeyWrote() throws Exception {
        session.open(key, now);
        records.put("mail", bytes("app password"));
        // File names are keyed hashes of the record name, so under another key the record is not
        // even found. Nothing of the first key's records is readable.
        session.open(KeyEnvelope.newDataKey(), now);
        assertNull(records.get("mail"));
    }

    @Test
    public void theKeyHandedOutIsACopyThatTheCallWipes() throws Exception {
        session.open(key, now);
        records.put("mail", bytes("app password"));
        // The session still holds its own key afterwards: the wipe touched only the call's copy.
        assertArrayEquals(key, session.get(now));
    }
}
