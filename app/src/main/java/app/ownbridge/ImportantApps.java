// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Finds apps that an owner may not want to miss once clearing is on: banks, and apps to sign in with. Android does not
 * tell what an app is for, so this goes by its name and by whether it sent a login code. It only suggests, because any
 * app can take any name. The owner decides. Plain Java.
 */
final class ImportantApps {
    enum Reason { NONE, BANK, SIGN_IN, SENT_A_CODE }

    /** Banks and the like without that word in their name. As a whole word, or "ing" would be in half of all names. */
    private static final Set<String> BANKS = new HashSet<>(Arrays.asList("abn", "asn", "barclays", "bbva", "bunq",
            "caixa", "caixabank", "chase", "halifax", "hsbc", "ing", "klarna", "knab", "lloyds", "monese", "monzo", "n26",
            "nationwide", "natwest", "nubank", "openbank", "paypal", "rabo", "regiobank", "revolut", "sabadell",
            "santander", "sns", "starling", "tikkie", "triodos", "tsb", "unicaja", "wise"));
    private static final Set<String> SIGN_IN = new HashSet<>(Arrays.asList("1password", "authenticator", "authy",
            "bitwarden", "clave", "digid", "duo", "itsme", "lastpass", "okta", "verify", "yubico"));

    private ImportantApps() {
    }

    /** As in "CaixaBankNow". A short one would be the start of too many other words. */
    private static boolean startsWithLongName(String word) {
        return BANKS.stream().anyMatch(each -> each.length() >= 6 && word.startsWith(each));
    }

    static Reason of(String name, boolean sentACode) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        boolean signIn = false;
        for (String word : plain.split("[^a-z0-9]+")) {
            if (BANKS.contains(word) || startsWithLongName(word) || word.startsWith("bank") || word.endsWith("bank") || word.startsWith("banc")) {
                return Reason.BANK;
            }
            signIn |= SIGN_IN.contains(word) || word.endsWith("authenticator");
        }
        return signIn ? Reason.SIGN_IN : sentACode ? Reason.SENT_A_CODE : Reason.NONE;
    }
}
