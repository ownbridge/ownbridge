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
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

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
        /** Whether the owner still has the page that asked in front. If not, nothing is asked or opened. */
        boolean stillThere();

        /** The owner passed the check, but the page had gone, so the store did not open. */
        void tooLate();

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
    /** Only the main thread uses it. True until the key store has answered, so a second tap asks nothing. */
    private boolean preparing;
    /**
     * Goes up each time the store is made or erased. What was asked before that and ends after it must not
     * touch the store that is there now.
     */
    private final AtomicInteger edition = new AtomicInteger();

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

    /**
     * Makes the store. Asks the owner once, because Android wants the check to wrap the key. Call it on the
     * main thread. Everything that needs the key store or a file is done on {@code away}, because a key store
     * in trouble may take long to answer, and the page must not freeze meanwhile.
     */
    void turnOn(Activity activity, Executor away, Asked asked) {
        prepare(activity, away, asked, () -> {
            if (state() != State.OFF) {
                return stop(activity.getString(R.string.private_cannot_turn_on));
            }
            int mine = edition.incrementAndGet();
            byte[] dataKey = KeyEnvelope.newDataKey();
            Runnable giveUp = () -> {
                undo(mine);
                Arrays.fill(dataKey, (byte) 0);
            };
            Cipher cipher;
            try {
                SecretKey wrapper = LockedKeys.makePrivate(alias);
                cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, wrapper);
            } catch (GeneralSecurityException | StoreException | RuntimeException failed) {
                giveUp.run();
                return stop(wordsFor(failed));
            }
            return new Ready(mine, cipher, giveUp, checked -> {
                checked.updateAAD(wrapText());
                byte[] wrapped = checked.doFinal(dataKey);
                KeyEnvelope.writeWhole(new File(folder, "data.key"),
                        KeyEnvelope.pack(checked.getIV(), wrapped));
                return dataKey;
            });
        });
    }

    /** Asks the owner, then opens the store for a minute. As {@link #turnOn}, it does not hold up the page. */
    void unlock(Activity activity, Executor away, Asked asked) {
        if (session.isOpen(SystemClock.elapsedRealtime())) {
            asked.opened();
            return;
        }
        prepare(activity, away, asked, () -> {
            int mine = edition.get();
            if (state() != State.LOCKED) {
                return stop(activity.getString(R.string.private_cannot_open));
            }
            try {
                SecretKey wrapper = LockedKeys.find(alias);
                byte[] blob = KeyEnvelope.readWhole(new File(folder, "data.key"));
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, wrapper,
                        new GCMParameterSpec(128, KeyEnvelope.nonceOf(blob)));
                return new Ready(mine, cipher, () -> { }, checked -> {
                    checked.updateAAD(wrapText());
                    return checked.doFinal(KeyEnvelope.wrappedOf(blob));
                });
            } catch (GeneralSecurityException | StoreException | RuntimeException failed) {
                // Android can also say that the key is unusable only now, when the cipher is made ready. Any
                // other fault may pass, and is no reason to tell the owner to erase the store.
                return stop(activity.getString(LockedKeys.madeUnusable(failed)
                        ? R.string.private_key_unusable : R.string.private_busy));
            }
        });
    }

    /**
     * Erases the hardware key first, then the data key and the records. With the hardware key gone
     * the data key cannot be unwrapped, so everything is unreadable at once, even if a file then
     * refuses to delete (security review, A5). If the phone does not say that the key is gone, it stops there,
     * with the files still in place. Asking again finishes the job.
     */
    void erase() throws StoreException {
        edition.incrementAndGet();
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

    /** Gives the data key, once the owner has passed the check. */
    private interface Finish {
        byte[] with(Cipher checked) throws GeneralSecurityException, StoreException;
    }

    /** What the key store gave: a cipher that waits for the owner, or why there is none. */
    private static final class Ready {
        final int edition;
        final Cipher cipher;
        /** Clears up if the owner does not pass the check. Not for the main thread. */
        final Runnable giveUp;
        final Finish finish;
        String why;

        Ready(int edition, Cipher cipher, Runnable giveUp, Finish finish) {
            this.edition = edition;
            this.cipher = cipher;
            this.giveUp = giveUp;
            this.finish = finish;
        }
    }

    private static Ready stop(String why) {
        Ready none = new Ready(0, null, null, null);
        none.why = why;
        return none;
    }

    /** Asks the key store away from the main thread, then the owner on it. */
    private void prepare(Activity activity, Executor away, Asked asked, Supplier<Ready> asking) {
        if (preparing) {
            return; // The first tap still waits for the key store.
        }
        preparing = true;
        Executor main = activity.getMainExecutor();
        away.execute(() -> {
            Ready ready = answerOf(asking);
            main.execute(() -> {
                preparing = false;
                if (ready.cipher == null) {
                    asked.stopped(ready.why);
                } else if (!asked.stillThere()) {
                    away.execute(ready.giveUp);
                } else {
                    askOwner(activity, away, asked, ready);
                }
            });
        });
    }

    /** Whatever goes wrong, there is an answer. Without one, no later tap would do anything. */
    private Ready answerOf(Supplier<Ready> asking) {
        try {
            return asking.get();
        } catch (RuntimeException failed) {
            return stop(context.getString(R.string.private_busy));
        }
    }

    /** Not every fault has words of its own. */
    private String wordsFor(Exception failed) {
        return failed.getMessage() == null ? context.getString(R.string.private_busy) : failed.getMessage();
    }

    private void askOwner(Activity activity, Executor away, Asked asked, Ready ready) {
        Executor main = activity.getMainExecutor();
        Result result = new Result() {
            @Override
            public void passed(Cipher checked) {
                away.execute(() -> {
                    try {
                        if (ready.edition != edition.get()) {
                            throw new StoreException(context.getString(R.string.private_busy));
                        }
                        byte[] dataKey = ready.finish.with(checked);
                        main.execute(() -> open(dataKey, ready.edition, asked));
                    } catch (GeneralSecurityException | StoreException | RuntimeException failed) {
                        stopped(wordsFor(failed));
                    }
                });
            }

            @Override
            public void failed(String why) {
                away.execute(() -> stopped(why));
            }

            private void stopped(String why) {
                ready.giveUp.run();
                main.execute(() -> asked.stopped(why));
            }
        };
        try {
            ask(activity, ready.cipher, result);
        } catch (RuntimeException notAsked) {
            result.failed(wordsFor(notAsked));
        }
    }

    /** Only while the owner is there: the page locks the store when it goes, and this must not come after. */
    private void open(byte[] dataKey, int mine, Asked asked) {
        try {
            if (mine != edition.get()) {
                asked.stopped(context.getString(R.string.private_busy)); // Erased a moment ago.
            } else if (!asked.stillThere()) {
                asked.tooLate();
            } else {
                session.open(dataKey, SystemClock.elapsedRealtime());
                asked.opened();
            }
        } finally {
            Arrays.fill(dataKey, (byte) 0);
        }
    }

    private boolean secure() {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isDeviceSecure();
    }

    /** Throws away a half-made store, so a cancelled turn-on leaves nothing behind. */
    private void undo(int mine) {
        if (mine != edition.get()) {
            return; // It was erased or made again meanwhile. What is there now is not ours.
        }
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
