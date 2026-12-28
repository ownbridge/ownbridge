// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A made-up text with fake secrets in it, and where they are. In the lists they look like {{card:4111 1111 1111 1111}},
 * and a trap that only looks secret like {{ok:order 12345}}. The ~ in a key is taken out here, because GitHub
 * would stop a file that seems to hold a real key.
 */
final class Planted {
    /** What has a fixed form. None of it may leak. */
    static final Set<String> FIXED = Set.of("card", "account", "id", "code", "key");
    /** What people write in their own words, or what cannot be known from its form. Best effort. */
    static final Set<String> WORDS = Set.of("password", "link", "address", "phone", "birth", "private");
    static final String TRAP = "ok";
    private static final Pattern MARK = Pattern.compile("\\{\\{([a-z]+):(.*?)\\}\\}", Pattern.DOTALL);

    record Secret(String kind, int start, int end) { }

    final String text;
    final List<Secret> secrets;

    private Planted(String text, List<Secret> secrets) {
        this.text = text;
        this.secrets = List.copyOf(secrets);
    }

    static Planted read(String marked) {
        StringBuilder text = new StringBuilder();
        List<Secret> secrets = new ArrayList<>();
        Matcher mark = MARK.matcher(marked);
        int from = 0;
        while (mark.find()) {
            String kind = mark.group(1);
            if (!FIXED.contains(kind) && !WORDS.contains(kind) && !kind.equals(TRAP)) {
                throw new IllegalArgumentException("Unknown kind of secret: " + kind);
            }
            text.append(marked, from, mark.start());
            int start = text.length();
            text.append(kind.equals("key") ? mark.group(2).replace("~", "") : mark.group(2));
            secrets.add(new Secret(kind, start, text.length()));
            from = mark.end();
        }
        text.append(marked.substring(from));
        if (text.indexOf("{{") >= 0 || text.indexOf("}}") >= 0) {
            throw new IllegalArgumentException("A mark that is not closed");
        }
        return new Planted(text.toString(), secrets);
    }
}
