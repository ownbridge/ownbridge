// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.ProviderException;
import java.util.Collections;
import java.util.List;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;

/**
 * The only place that talks to Android's key store, where keys live in the phone's secure hardware
 * and cannot be read out, only used. Everything else asks this class.
 *
 * Two kinds of key, both AES-256 for wrapping a store's data key:
 * - working: usable at any time, so the Guard can work while the phone is locked.
 * - private: needs the owner's fingerprint, face or screen lock for every single use.
 *
 * The key store can also fail with errors that Java does not make us catch. All become a
 * {@link StoreException} here, so a key store in trouble never takes the home screen down. Whether a key is
 * there is asked through {@link SureKeys}, because Android also says no when it is in trouble.
 *
 * Both try the phone's separate security chip (StrongBox) first and fall back to the ordinary
 * secure hardware, and then to software, which is what a virtual phone has.
 */
final class LockedKeys {
    private static final String PROVIDER = "AndroidKeyStore";
    private static final SureKeys SURE = new SureKeys(new ThisPhone());

    private LockedKeys() {
    }

    /**
     * The key under this name, or null if there is none. Any other trouble is an exception, also if only
     * the chip that holds this key does not answer.
     */
    static SecretKey find(String alias) throws StoreException {
        try {
            KeyStore store = open();
            return (SecretKey) store.getKey(alias, null);
        } catch (GeneralSecurityException | IOException | RuntimeException failed) {
            throw new StoreException("Cannot reach the key store", failed);
        }
    }

    /** This phone's key store, asked with care. */
    static SureKeys sure() {
        return SURE;
    }

    /**
     * Whether the phone can still give us this key. Fails if that cannot be told. A key that Android has made
     * unusable for good, as it does when the screen lock goes, counts as not there.
     */
    static boolean have(String alias) throws StoreException {
        return SURE.has(alias);
    }

    /** What is wrong with a store that has this key, as far as the key goes. */
    static StoreTrouble troubleWith(String alias) {
        return StoreTrouble.ofTheKey(asking(alias));
    }

    /** What is wrong with a store that has this key and did not open. */
    static StoreTrouble whyNotOpen(String alias) {
        return StoreTrouble.of(asking(alias));
    }

    /** Deletes the key if there is one. Fails unless it is seen to be gone. */
    static void delete(String alias) throws StoreException {
        SURE.delete(alias);
    }

    /** The names of all our keys that start like this. Fails if nobody can be sure that there are none. */
    static List<String> namesStartingWith(String start) throws StoreException {
        return SURE.startingWith(start);
    }

    /**
     * A key that is there only for its name (see {@link KeyStoreCounter}). It locks nothing, so it
     * goes in the ordinary secure hardware, which is quicker than StrongBox.
     */
    static void makeMarker(String alias) throws StoreException {
        try {
            generate(alias, false, false);
        } catch (GeneralSecurityException | RuntimeException failed) {
            throw new StoreException("Cannot make the key: " + failed.getMessage(), failed);
        }
    }

    /** A key that works whenever the app runs, even with the phone locked. */
    static SecretKey makeWorking(String alias) throws StoreException {
        return make(alias, false);
    }

    /**
     * A key that needs the owner for every use: biometrics, or the screen lock if the owner has
     * no biometrics. Adding a fingerprint does not break it. Taking the screen lock away does:
     * Android then deletes the key for good, and the private store cannot be opened again.
     * Only works if a screen lock is set.
     */
    static SecretKey makePrivate(String alias) throws StoreException {
        return make(alias, true);
    }

    /** Where the key really lives: "StrongBox", "secure hardware" or "software". */
    static String whereItLives(SecretKey key) {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(key.getAlgorithm(), PROVIDER);
            KeyInfo info = (KeyInfo) factory.getKeySpec(key, KeyInfo.class);
            switch (info.getSecurityLevel()) {
                case KeyProperties.SECURITY_LEVEL_STRONGBOX:
                    return "StrongBox";
                case KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT:
                    return "secure hardware";
                case KeyProperties.SECURITY_LEVEL_SOFTWARE:
                    return "software";
                default:
                    return "unknown";
            }
        } catch (GeneralSecurityException | RuntimeException failed) {
            return "unknown";
        }
    }

    // ---- Inside ---------------------------------------------------------------------------

    private static StoreTrouble.Keys asking(String alias) {
        return new StoreTrouble.Keys() {
            @Override
            public boolean work() throws StoreException {
                return SURE.work();
            }

            @Override
            public boolean haveOurs() throws StoreException {
                return have(alias);
            }
        };
    }

    /** Android's own answers, of which some cannot be believed. Only {@link SureKeys} may ask here. */
    private static final class ThisPhone implements SureKeys.Phone {
        @Override
        public boolean has(String alias) throws StoreException {
            try {
                return find(alias) != null;
            } catch (StoreException failed) {
                if (madeUnusable(failed)) {
                    return false;
                }
                throw failed;
            }
        }

        @Override
        public List<String> names() throws StoreException {
            try {
                return Collections.list(open().aliases());
            } catch (GeneralSecurityException | IOException | RuntimeException failed) {
                throw new StoreException("Cannot reach the key store", failed);
            }
        }

        @Override
        public void makeMarker(String alias) throws StoreException {
            LockedKeys.makeMarker(alias);
        }

        @Override
        public void delete(String alias) throws StoreException {
            try {
                open().deleteEntry(alias);
            } catch (GeneralSecurityException | IOException | RuntimeException failed) {
                throw new StoreException("Cannot delete the key", failed);
            }
        }
    }

    /** Whether this fault says that Android has made the key unusable for good. */
    static boolean madeUnusable(Throwable fault) {
        for (Throwable each = fault; each != null; each = each.getCause()) {
            if (each instanceof KeyPermanentlyInvalidatedException) {
                return true;
            }
        }
        return false;
    }

    private static KeyStore open() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        return store;
    }

    private static SecretKey make(String alias, boolean needsOwner) throws StoreException {
        try {
            try {
                return generate(alias, needsOwner, true);
            } catch (ProviderException noStrongBox) {
                // Includes StrongBoxUnavailableException. Not every phone has the chip.
                delete(alias);
                return generate(alias, needsOwner, false);
            }
        } catch (GeneralSecurityException | RuntimeException failed) {
            throw new StoreException("Cannot make the key: " + failed.getMessage(), failed);
        }
    }

    private static SecretKey generate(String alias, boolean needsOwner, boolean strongBox)
            throws GeneralSecurityException {
        KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setIsStrongBoxBacked(strongBox);
        if (needsOwner) {
            spec.setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG
                            | KeyProperties.AUTH_DEVICE_CREDENTIAL)
                    .setInvalidatedByBiometricEnrollment(false);
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,
                PROVIDER);
        generator.init(spec.build());
        return generator.generateKey();
    }
}
