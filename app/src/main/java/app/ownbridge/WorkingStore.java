// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The store the Guard uses by itself, with no question asked of the owner, so it works while the
 * phone is locked. Its data key is wrapped by a hardware key that needs nobody present.
 *
 * What it protects against: another app, a copy of the files (a backup, a repair shop), and a
 * stolen switched-off phone. What it cannot protect against: someone who unlocks the phone and
 * runs OwnBridge, or a hacker who is already running as OwnBridge. That is the price of working alone.
 * Anything the owner would not want an unlocked phone to show goes in the private store instead.
 *
 * After a restart the files cannot be read until the phone is unlocked once (Android's rule for
 * app files), so the Guard waits until then.
 */
final class WorkingStore {
    static final String LEVEL = "working";
    /** The record that holds the guarded settings. */
    static final String GUARDED = "guarded-settings";

    private final File folder;
    private final String alias;
    private final UpCounter counter;
    private RecordFiles records;
    private GuardedRecords guarded;
    private String where = "";

    /** {@code name} tells this store from another with a different name, for tests. */
    WorkingStore(Context context, String name) {
        folder = new File(context.getFilesDir(), "locked/" + name);
        alias = "ownbridge." + name + ".key";
        counter = new KeyStoreCounter("ownbridge." + name + ".count.");
    }

    /** The name the hardware key goes by, for tests. */
    String keyAlias() {
        return alias;
    }

    /** The records, made ready on first use. Throws if the store cannot open; see {@link #erase}. */
    synchronized RecordFiles records() throws StoreException {
        if (records == null) {
            records = open();
        }
        return records;
    }

    /**
     * The settings that may not be turned back without the owner knowing, such as the Guardian's
     * rules. They are in one of this store's records, which nothing else may write.
     */
    synchronized GuardedRecords guarded() throws StoreException {
        if (guarded == null) {
            guarded = new GuardedRecords(records(), counter, GUARDED);
        }
        return guarded;
    }

    /** Where the wrapping key lives, for the Storage page. Opens the store if it is not open. */
    synchronized String whereTheKeyLives() throws StoreException {
        records();
        return where;
    }

    /** What is wrong with this store. Makes none if there is none, so it is safe to ask at any time. */
    synchronized StoreTrouble trouble() {
        if (records != null || !keyFile().isFile()) {
            return StoreTrouble.NONE;
        }
        try {
            records();
            return StoreTrouble.NONE;
        } catch (StoreException refused) {
            return StoreTrouble.of(new StoreTrouble.Keys() {
                @Override
                public boolean work() throws StoreException {
                    return LockedKeys.work();
                }

                @Override
                public boolean haveOurs() throws StoreException {
                    return LockedKeys.find(alias) != null; // Not exists(), see there.
                }
            });
        }
    }

    /**
     * Erases this store if it still does not open, so that a new one is made at the next use. The owner
     * must have said so.
     *
     * @return false if it opens after all. Then nothing is erased
     */
    synchronized boolean startAgain() throws StoreException {
        if (trouble() == StoreTrouble.NONE) {
            return false;
        }
        erase();
        return true;
    }

    /**
     * Erases the hardware key first, then the data key and the records. With the hardware key gone
     * the data key cannot be unwrapped, so everything is unreadable at once, even if a file then
     * refuses to delete (security review, A5). The file with the data key goes last. As long as that is
     * there, a store that was only erased in part still counts as one whose key is gone, and not as a new
     * one. Asking again finishes the job.
     */
    synchronized void erase() throws StoreException {
        records = null;
        guarded = null;
        where = "";
        LockedKeys.delete(alias);
        counter.clear(); // Or the empty store would look as if its settings had been taken away.
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) {
                if (!file.equals(keyFile())) {
                    delete(file);
                }
            }
        }
        if (keyFile().exists()) {
            delete(keyFile());
        }
    }

    // ---- Inside ---------------------------------------------------------------------------

    private File keyFile() {
        return new File(folder, "data.key");
    }

    private static void delete(File file) throws StoreException {
        if (!file.delete()) {
            throw new StoreException("Cannot erase " + file.getName());
        }
    }

    private RecordFiles open() throws StoreException {
        File keyFile = keyFile();
        SecretKey wrapper = LockedKeys.find(alias);
        byte[] dataKey = null;
        try {
            if (keyFile.isFile()) {
                if (wrapper == null) {
                    throw new StoreException("The phone's key for the working store is gone, "
                            + "so its records cannot be read");
                }
                dataKey = unwrap(wrapper, KeyEnvelope.readWhole(keyFile));
            } else {
                if (wrapper == null) {
                    wrapper = LockedKeys.makeWorking(alias);
                }
                dataKey = KeyEnvelope.newDataKey();
                KeyEnvelope.writeWhole(keyFile, wrap(wrapper, dataKey));
            }
            where = LockedKeys.whereItLives(wrapper);
            return new RecordFiles(folder, LEVEL, dataKey);
        } finally {
            if (dataKey != null) {
                Arrays.fill(dataKey, (byte) 0);
            }
        }
    }

    private static byte[] wrap(SecretKey wrapper, byte[] dataKey) throws StoreException {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, wrapper);
            cipher.updateAAD(wrapText());
            byte[] wrapped = cipher.doFinal(dataKey);
            return KeyEnvelope.pack(cipher.getIV(), wrapped);
        } catch (GeneralSecurityException | RuntimeException failed) {
            throw new StoreException("Cannot lock the data key", failed);
        }
    }

    private static byte[] unwrap(SecretKey wrapper, byte[] blob) throws StoreException {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, wrapper,
                    new GCMParameterSpec(128, KeyEnvelope.nonceOf(blob)));
            cipher.updateAAD(wrapText());
            return cipher.doFinal(KeyEnvelope.wrappedOf(blob));
        } catch (GeneralSecurityException | RuntimeException failed) {
            throw new StoreException("Cannot unlock the data key", failed);
        }
    }

    private static byte[] wrapText() {
        return ("ownbridge-wrap-v1|" + LEVEL).getBytes(StandardCharsets.UTF_8);
    }
}
