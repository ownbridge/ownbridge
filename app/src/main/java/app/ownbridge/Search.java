// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.text.Normalizer;
import java.util.Locale;

/** Matches app names against typed text, ignoring capitals and accents. */
final class Search {
    private Search() {
    }

    static boolean matches(String label, String typed) {
        return plain(label).contains(plain(typed.trim()));
    }

    private static String plain(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }
}
