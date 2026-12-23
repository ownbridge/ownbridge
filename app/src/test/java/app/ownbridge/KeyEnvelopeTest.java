// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

public class KeyEnvelopeTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void newKeysAreTheRightLengthAndDiffer() {
        byte[] a = KeyEnvelope.newDataKey();
        byte[] b = KeyEnvelope.newDataKey();
        assertEquals(KeyEnvelope.DATA_KEY_BYTES, a.length);
        assertFalse(Arrays.equals(a, b));
    }

    @Test
    public void packAndUnpackGiveBackTheParts() throws Exception {
        byte[] nonce = new byte[KeyEnvelope.NONCE_BYTES];
        Arrays.fill(nonce, (byte) 3);
        byte[] wrapped = {1, 2, 3, 4, 5};
        byte[] blob = KeyEnvelope.pack(nonce, wrapped);
        assertArrayEquals(nonce, KeyEnvelope.nonceOf(blob));
        assertArrayEquals(wrapped, KeyEnvelope.wrappedOf(blob));
    }

    @Test
    public void aWrongNonceLengthIsRefused() {
        try {
            KeyEnvelope.pack(new byte[5], new byte[40]);
            fail("a short nonce must be refused");
        } catch (StoreException expected) {
            // Good.
        }
    }

    @Test
    public void aDamagedOrNewerBlobIsRefused() throws Exception {
        byte[] blob = KeyEnvelope.pack(new byte[KeyEnvelope.NONCE_BYTES], new byte[48]);
        byte[] newer = blob.clone();
        newer[0] = 2;
        for (byte[] bad : new byte[][] {new byte[0], new byte[5], newer}) {
            try {
                KeyEnvelope.nonceOf(bad);
                fail("a bad key file must be refused");
            } catch (StoreException expected) {
                // Good.
            }
        }
    }

    @Test
    public void aWholeFileWriteReplacesTheOldOneAndLeavesNoTemporary() throws Exception {
        File file = new File(temp.getRoot(), "inner/data.key");
        KeyEnvelope.writeWhole(file, new byte[] {1, 2, 3});
        KeyEnvelope.writeWhole(file, new byte[] {4, 5});
        assertArrayEquals(new byte[] {4, 5}, KeyEnvelope.readWhole(file));
        assertEquals(1, file.getParentFile().list().length);
        assertFalse(new File(file.getParentFile(), "data.key.tmp").exists());
        assertEquals(2, Files.size(file.toPath()));
    }
}
