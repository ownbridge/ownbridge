// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.comms;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps the owner's AI key, locked with a key that never leaves the phone's secure hardware. It can be used
 * while the phone is locked, because the Guardian works then too. If the lock is ever lost, the owner types
 * the AI key again, so there is no need for the care that the core takes with its stores.
 */
final class KeyBox {
    enum State { NONE, KEPT, UNREADABLE }

    private static final String PROVIDER = "AndroidKeyStore";
    private static final String LOCK = "comms.lock";
    private static final String FILE = "ai.key";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private KeyBox() {
    }

    static synchronized State state(Context context) {
        if (!file(context).getBaseFile().exists()) {
            return State.NONE;
        }
        try {
            read(context);
            return State.KEPT;
        } catch (IOException | GeneralSecurityException | RuntimeException failed) {
            return State.UNREADABLE;
        }
    }

    /** The key. Fails if there is none or it cannot be read. */
    static synchronized String read(Context context) throws IOException, GeneralSecurityException {
        byte[] kept = file(context).readFully();
        SecretKey lock = lock();
        if (lock == null || kept.length <= NONCE_BYTES) {
            throw new GeneralSecurityException("No lock, or a damaged file");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, lock, new GCMParameterSpec(TAG_BITS, kept, 0, NONCE_BYTES));
        return new String(cipher.doFinal(kept, NONCE_BYTES, kept.length - NONCE_BYTES), StandardCharsets.UTF_8);
    }

    /** Keeps this key in place of the one before. The lock stays, so if this fails the old key still opens. */
    static synchronized void keep(Context context, String key) throws IOException, GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        try {
            SecretKey lock = lock();
            cipher.init(Cipher.ENCRYPT_MODE, lock == null ? newLock() : lock);
        } catch (GeneralSecurityException | RuntimeException broken) { // Then the old key is lost already.
            cipher.init(Cipher.ENCRYPT_MODE, newLock());
        }
        byte[] nonce = cipher.getIV();
        if (nonce.length != NONCE_BYTES) {
            throw new GeneralSecurityException("Wrong nonce length");
        }
        byte[] locked = cipher.doFinal(key.getBytes(StandardCharsets.UTF_8));
        byte[] whole = Arrays.copyOf(nonce, NONCE_BYTES + locked.length);
        System.arraycopy(locked, 0, whole, NONCE_BYTES, locked.length);
        AtomicFile file = file(context);
        FileOutputStream out = file.startWrite();
        try {
            out.write(whole);
            file.finishWrite(out);
        } catch (IOException failed) {
            file.failWrite(out);
            throw failed;
        }
    }

    /** The file goes first: without it the lock opens nothing. */
    static synchronized void forget(Context context) throws IOException, GeneralSecurityException {
        file(context).delete();
        if (file(context).getBaseFile().exists()) {
            throw new IOException("The file is still there");
        }
        store().deleteEntry(LOCK);
    }

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), FILE));
    }

    private static SecretKey lock() throws IOException, GeneralSecurityException {
        return (SecretKey) store().getKey(LOCK, null);
    }

    private static KeyStore store() throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        return store;
    }

    private static SecretKey newLock() throws GeneralSecurityException {
        KeyGenerator maker = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        maker.init(new KeyGenParameterSpec.Builder(LOCK,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return maker.generateKey();
    }
}
