// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * The file that holds a store's data key, locked by a key that never leaves the phone's secure
 * hardware. The data key is random and made by us; the hardware key only wraps it.
 *
 * Why two keys: a hardware key cannot be copied to a new phone, so data locked by it alone could
 * never be recovered. A data key we hold can later be wrapped a second time, by recovery words,
 * without touching a single record.
 *
 * File layout: one version byte, then the 12 byte nonce, then the wrapped key with its check tag.
 */
final class KeyEnvelope {
    static final int DATA_KEY_BYTES = 32;
    static final int NONCE_BYTES = 12;
    private static final int VERSION = 1;

    private KeyEnvelope() {
    }

    /** A new random data key. */
    static byte[] newDataKey() {
        byte[] key = new byte[DATA_KEY_BYTES];
        new SecureRandom().nextBytes(key);
        return key;
    }

    /** Joins the nonce and the wrapped key into what goes in the file. */
    static byte[] pack(byte[] nonce, byte[] wrapped) throws StoreException {
        if (nonce.length != NONCE_BYTES) {
            throw new StoreException("Wrong nonce length: " + nonce.length);
        }
        byte[] blob = new byte[1 + NONCE_BYTES + wrapped.length];
        blob[0] = VERSION;
        System.arraycopy(nonce, 0, blob, 1, NONCE_BYTES);
        System.arraycopy(wrapped, 0, blob, 1 + NONCE_BYTES, wrapped.length);
        return blob;
    }

    static byte[] nonceOf(byte[] blob) throws StoreException {
        check(blob);
        return Arrays.copyOfRange(blob, 1, 1 + NONCE_BYTES);
    }

    static byte[] wrappedOf(byte[] blob) throws StoreException {
        check(blob);
        return Arrays.copyOfRange(blob, 1 + NONCE_BYTES, blob.length);
    }

    private static void check(byte[] blob) throws StoreException {
        if (blob.length <= 1 + NONCE_BYTES || blob[0] != VERSION) {
            throw new StoreException("The key file is damaged or from a newer OwnBridge");
        }
    }

    /**
     * Writes a file so a power cut leaves either the old file or the new one, never half of each.
     */
    static void writeWhole(File file, byte[] bytes) throws StoreException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new StoreException("Cannot make the folder " + parent.getName());
        }
        File temporary = new File(parent, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(bytes);
            out.getFD().sync();
        } catch (IOException failed) {
            throw new StoreException("Cannot write " + file.getName(), failed);
        }
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failed) {
            throw new StoreException("Cannot replace " + file.getName(), failed);
        }
    }

    static byte[] readWhole(File file) throws StoreException {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (IOException failed) {
            throw new StoreException("Cannot read " + file.getName(), failed);
        }
    }
}
