// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.KeyguardManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;

import java.util.function.Consumer;

/**
 * Asks for the owner's fingerprint, face or screen lock before something that only the owner may
 * decide. It says yes or no, and opens nothing. Opening the private store is {@link PrivateStore}'s
 * own question, because there the answer also has to unlock a key.
 */
final class OwnerCheck {
    private OwnerCheck() {
    }

    /** On a phone without a screen lock there is nothing to check, so the answer is yes. */
    static void ask(Activity activity, int title, int subtitle, Runnable passed,
            Consumer<String> stopped) {
        KeyguardManager keyguard = activity.getSystemService(KeyguardManager.class);
        if (keyguard == null || !keyguard.isDeviceSecure()) {
            passed.run();
            return;
        }
        new BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(title))
                .setSubtitle(activity.getString(subtitle))
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build()
                .authenticate(new CancellationSignal(), activity.getMainExecutor(),
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(
                                    BiometricPrompt.AuthenticationResult checked) {
                                passed.run();
                            }

                            @Override
                            public void onAuthenticationError(int code, CharSequence message) {
                                stopped.accept(message.toString());
                            }
                        });
    }
}
