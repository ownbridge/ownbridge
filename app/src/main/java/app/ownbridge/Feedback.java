// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * The address of a ready-filled GitHub issue, which the owner's browser opens. Nothing is sent from
 * the phone: the owner reads the draft, writes in it and submits it on GitHub, or closes it.
 *
 * <p>What goes into the draft is fixed here and is all there is: the app version and the Android
 * version, which many phones share, and a warning that the issue is public. No device number,
 * account, setting, app list or text from the phone goes in (gap check G22). Issues are in English
 * on purpose, as they are read by the project's maintainers.
 */
final class Feedback {
    static final String NEW_ISSUE = "https://github.com/ownbridge/ownbridge/issues/new";
    static final String SECURITY_POLICY = "https://github.com/ownbridge/ownbridge/security/policy";

    private Feedback() {
    }

    /** The draft's address for this version of the app and of Android. */
    static String address(String appVersion, String androidRelease, int androidApi) {
        String body = "**What happened, or what would you like?**\n\n\n"
                + "**What did you expect?**\n\n\n"
                + "---\n"
                + "This issue is public. Please do not paste private messages, mail, account numbers,"
                + " keys or anything else you would not post in public.\n"
                + "A security problem does not belong here: " + SECURITY_POLICY + "\n\n"
                + "OwnBridge " + appVersion + "\n"
                + "Android " + androidRelease + " (API " + androidApi + ")\n";
        return NEW_ISSUE + "?title=" + encode("Feedback") + "&body=" + encode(body);
    }

    private static String encode(String text) {
        try {
            // URLEncoder writes a space as a plus, which GitHub would show as a plus in a draft.
            return URLEncoder.encode(text, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible); // Every Java has UTF-8.
        }
    }
}
