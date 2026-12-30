// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * The sentence that Android puts in the place of words that it hides from apps like ours, such as those with a login
 * code. It does so since version 15, and says "Sensitive notification content hidden" in the language of the phone.
 * There is no other sign of it that an app can see. Without this sentence we would take it for ordinary words.
 */
final class HiddenWords {
    /** Android's own name for it. It is not promised to apps, so it can go in a later version. */
    private static final String NAME = "redacted_notification_message";

    private HiddenWords() {
    }

    /**
     * @return empty if this Android does not hide words. Null if it does, and does not tell how. Then nobody can tell a
     *     login code from ordinary words, and nothing may be cleared
     */
    static Set<String> now(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return Collections.emptySet();
        }
        Set<String> found = new HashSet<>();
        try {
            int id = Resources.getSystem().getIdentifier(NAME, "string", "android");
            if (id != 0) {
                found.add(Resources.getSystem().getString(id).trim());
                // The owner can give OwnBridge another language than the phone has, and it is the phone's that counts.
                Configuration phone = new Configuration(context.getResources().getConfiguration());
                phone.setLocales(context.getSystemService(LocaleManager.class).getSystemLocales());
                found.add(context.createConfigurationContext(phone).getResources().getString(id).trim());
            }
        } catch (RuntimeException noAnswer) {
            return null;
        }
        found.remove("");
        return found.isEmpty() ? null : found;
    }
}
