// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.regex.Pattern;

/** Cuts older quoted mail off. The phone's AI takes it for new, also when it is told not to (tried in December 2026). */
final class QuotedMail {
    private static final Pattern START = Pattern.compile(">.*"
            + "|(?:On|Op|El|Em|Le|Am) .*(?:wrote|schreef|escribi\u00f3|escreveu|a \u00e9crit|schrieb).*:\\s*"
            + "|-{2,} ?(?:Original Message|Oorspronkelijk bericht|Mensaje original|Mensagem original) ?-{2,}\\s*",
            Pattern.CASE_INSENSITIVE);

    private QuotedMail() {
    }

    static String cut(String mail) {
        StringBuilder newest = new StringBuilder();
        for (String line : mail.split("\n", -1)) {
            if (START.matcher(line).matches()) {
                break;
            }
            newest.append(line).append('\n');
        }
        String kept = newest.toString().strip();
        return kept.isEmpty() ? mail.strip() : kept; // One that only quotes is better read whole than not at all.
    }
}
