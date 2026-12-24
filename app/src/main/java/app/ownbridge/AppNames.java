// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The names the owner gave to apps, by app key. An app with no entry shows the name it came with.
 * Plain Java, so it can be tested on a computer.
 */
final class AppNames {
    /** Long enough for any real name, short enough that nothing can fill the saved list. */
    static final int MAX_LENGTH = 40;

    private final Map<String, String> names = new LinkedHashMap<>();

    /** Reads what {@link #format} wrote. A line that is not a key, a tab and a name is skipped. */
    static AppNames parse(String saved) {
        AppNames found = new AppNames();
        for (String line : saved.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0) {
                found.set(line.substring(0, tab), line.substring(tab + 1));
            }
        }
        return found;
    }

    /** One line a name: the key, a tab, the name. Keys and names never hold a tab or a line break. */
    String format() {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> each : names.entrySet()) {
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(each.getKey()).append('\t').append(each.getValue());
        }
        return text.toString();
    }

    /** The owner's name for this app, or {@code original} if there is none. */
    String get(String key, String original) {
        String own = names.get(key);
        return own == null ? original : own;
    }

    /** Every name the owner gave, by app key. */
    Map<String, String> all() {
        return new LinkedHashMap<>(names);
    }

    boolean has(String key) {
        return names.containsKey(key);
    }

    /**
     * Gives the app this name. Tabs and line breaks become spaces, the ends are trimmed and the
     * name is cut to {@link #MAX_LENGTH}. A name that is then empty takes the entry away, so the
     * app shows the name it came with again.
     */
    void set(String key, String name) {
        String clean = name.replaceAll("[\\t\\r\\n]+", " ").trim();
        if (clean.length() > MAX_LENGTH) {
            clean = clean.substring(0, MAX_LENGTH).trim();
        }
        if (clean.isEmpty()) {
            names.remove(key);
        } else {
            names.put(key, clean);
        }
    }
}
