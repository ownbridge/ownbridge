// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.os.SystemClock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The store that opens only for the owner: fingerprint, face or, failing those, the screen lock,
 * each time it is opened. Its data key is wrapped by a hardware key that demands that check for
 * every use, so even code running as OwnBridge cannot read it without the owner there.
 *
 * Once opened it stays open for {@link #OPEN_SECONDS}, then forgets the key and asks again.
 *
 * The records are reached only through {@link #records()}, which holds no key and checks the
 * minute on every call. Nothing here hands out the key or an object that keeps it, so nothing
 * that holds on to the records can read or write after the minute is up (security review, A1).
 *
 * Not for the Guard, which must work while nobody is there: that is the working store.
 *
 * Needs a screen lock. If the owner later removes it, Android deletes the hardware key for good
 * and this store cannot be opened any more (state BROKEN). Recovery words, a later stage, are
 * what will make that survivable. Until then, only things that can be entered again belong here.
 */
final class PrivateStore {
    static final String LEVEL = "private";
    static final int OPEN_SECONDS = 60;

    /** Where the private store stands, for the Storage page. */
    enum State {
        /** No screen lock is set, so it cannot be made. */
        NEEDS_SCREEN_LOCK,
        /** Possible but not made yet. */
        OFF,
        /** Made, and needs the owner to open. */
        LOCKED,
        /** Made, and open for the rest of its minute. */
        OPEN,
        /** Made, but its key is gone or unusable. It can only be erased and made again. */
        BROKEN,
        /** Made, but the phone cannot say whether the key is there. That may pass. */
        NOT_SURE
    }

    /** What happens when the owner is asked. Always called on the main thread. */
    interface Asked {
        /** The store is open now. Use {@link #records()}, which checks the minute on every call. */
        void opened();

        /** The owner cancelled, the check failed, or something broke. {@code why} is for the owner. */
        void stopped(String why);
    }

    private final Context context;
    private final File folder;
    private final String alias;
    private final SessionKey session = new SessionKey(OPEN_SECONDS * 1000L);
    private final TimedRecords records;

    PrivateStore(Context context, String name) {
        this.context = context.getApplicationContext();
        folder = new File(context.getFilesDir(), "locked/" + name);
        alias = "ownbridge." + name + ".key";
        records = new TimedRecords(folder, LEVEL, session, SystemClock::elapsedRealtime);
    }

    State state() {
        boolean made = new File(folder, "data.key").isFile();
        if (!made) {
            return secure() ? State.OFF : State.NEEDS_SCREEN_LOCK;
        }
        switch (LockedKeys.troubleWith(alias)) {
            case GONE:
                return State.BROKEN;
            case NOT_SURE:
                return State.NOT_SURE;
            case NONE:
            default:
                return session.isOpen(SystemClock.elapsedRealtime()) ? State.OPEN : State.LOCKED;
        }
    }

    /**
     * The records. Safe to keep and pass around: every call checks that the store is open and
     * throws if it is not, so this gives nothing before the owner opens the store or after the
     * minute ends.
     */
    Records records() {
        return records;
    }

    /** Forgets the key now. The store stays made. */
    void lock() {
        session.close();
    }

    /** Makes the store. Asks the owner once, because Android wants the check to wrap the key. */
    void turnOn(Activity activity, Asked asked) {
        if (state() != State.OFF) {
            asked.stopped(activity.getString(R.string.private_cannot_turn_on));
            return;
        }
        byte[] dataKey = KeyEnvelope.newDataKey();
        try {
            SecretKey wrapper = LockedKeys.makePrivate(alias);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, wrapper);
            ask(activity, cipher, new Result() {
                @Override
                public void passed(Cipher checked) {
                    try {
                        checked.updateAAD(wrapText());
                        byte[] wrapped = checked.doFinal(dataKey);
                        KeyEnvelope.writeWhole(new File(folder, "data.key"),
                                KeyEnvelope.pack(checked.getIV(), wrapped));
                        session.open(dataKey, SystemClock.elapsedRealtime());
                        asked.opened();
                    } catch (GeneralSecurityException | StoreException failed) {
                        undo();
                        asked.stopped(failed.getMessage());
                    } finally {
                        Arrays.fill(dataKey, (byte) 0);
                    }
                }

                @Override
                public void failed(String why) {
                    undo();
                    Arrays.fill(dataKey, (byte) 0);
                    asked.stopped(why);
                }
            });
        } catch (GeneralSecurityException | StoreException | RuntimeException failed) {
            undo();
            Arrays.fill(dataKey, (byte) 0);
            asked.stopped(failed.getMessage());
        }
    }

    /** Asks the owner, then opens the store for a minute. */
    void unlock(Activity activity, Asked asked) {
        if (session.isOpen(SystemClock.elapsedRealtime())) {
            asked.opened();
            return;
        }
        if (state() != State.LOCKED) {
            asked.stopped(activity.getString(R.string.private_cannot_open));
            return;
        }
        try {
            SecretKey wrapper = LockedKeys.find(alias);
            byte[] blob = KeyEnvelope.readWhole(new File(folder, "data.key"));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, wrapper,
                    new GCMParameterSpec(128, KeyEnvelope.nonceOf(blob)));
            ask(activity, cipher, new Result() {
                @Override
                public void passed(Cipher checked) {
                    byte[] dataKey = null;
                    try {
                        checked.updateAAD(wrapText());
                        dataKey = checked.doFinal(KeyEnvelope.wrappedOf(blob));
                        session.open(dataKey, SystemClock.elapsedRealtime());
                        asked.opened();
                    } catch (GeneralSecurityException | StoreException failed) {
                        asked.stopped(failed.getMessage());
                    } finally {
                        if (dataKey != null) {
                            Arrays.fill(dataKey, (byte) 0);
                        }
                    }
                }

                @Override
                public void failed(String why) {
                    asked.stopped(why);
                }
            });
        } catch (GeneralSecurityException | StoreException | RuntimeException failed) {
            // Android can also say that the key is unusable only now, when the cipher is made ready. Any
            // other fault may pass, and is no reason to tell the owner to erase the store.
            asked.stopped(activity.getString(LockedKeys.madeUnusable(failed)
                    ? R.string.private_key_unusable : R.string.private_not_sure));
        }
    }

    /**
     * Erases the hardware key first, then the data key and the records. With the hardware key gone
     * the data key cannot be unwrapped, so everything is unreadable at once, even if a file then
     * refuses to delete (security review, A5). If the phone does not say that the key is gone, it stops there,
     * with the files still in place. Asking again finishes the job.
     */
    void erase() throws StoreException {
        session.close();
        LockedKeys.delete(alias);
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) {
                if (!file.delete()) {
                    throw new StoreException("Cannot erase " + file.getName());
                }
            }
        }
    }

    // ---- Inside ---------------------------------------------------------------------------

    private interface Result {
        void passed(Cipher checked);

        void failed(String why);
    }

    private boolean secure() {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isDeviceSecure();
    }

    /** Throws away a half-made store, so a cancelled turn-on leaves nothing behind. */
    private void undo() {
        try {
            File file = new File(folder, "data.key");
            if (file.exists() && !file.delete()) {
                return; // Leave the key too: a file without its key is worse than both gone.
            }
            LockedKeys.delete(alias);
        } catch (StoreException ignored) {
            // Nothing more can be done here. The Storage page shows what is wrong.
        }
    }

    private void ask(Activity activity, Cipher cipher, Result result) {
        BiometricPrompt prompt = new BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(R.string.private_prompt_title))
                .setSubtitle(activity.getString(R.string.private_prompt_subtitle))
                // The same pair the key was made with. No negative button: Android refuses one
                // when the screen lock is allowed, and the screen lock is the way back.
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build();
        prompt.authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(),
                activity.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(
                            BiometricPrompt.AuthenticationResult checked) {
                        result.passed(checked.getCryptoObject().getCipher());
                    }

                    @Override
                    public void onAuthenticationError(int code, CharSequence message) {
                        result.failed(message.toString());
                    }
                });
    }

    private static byte[] wrapText() {
        return ("ownbridge-wrap-v1|" + LEVEL).getBytes(StandardCharsets.UTF_8);
    }
}
