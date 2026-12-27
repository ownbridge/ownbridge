// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The prompts and their settings, read from one text file. That file can be fetched anew from GitHub, so it is
 * checked and not trusted: a file that is not whole is refused and the old one stays.
 *
 * <pre>
 * version: 3
 * == notifications A
 * thinking: no
 * temperature: 0
 * answers: steps
 *
 * The prompt itself.
 * </pre>
 *
 * "answers: steps" stands with the notifications only. It says that the AI is asked for a step from 1 to 5. The first
 * bench asked for show or silent. It cannot read this line, so it refuses these prompts and keeps its own.
 */
final class Prompts {
    static final int MOST_CHARS = 200_000;
    /** A short text added to a prompt when the filter has been over the question. */
    static final String NOTE = "note";
    private static final int MOST_PROMPT_CHARS = 20_000;

    record Prompt(String job, String name, boolean thinking, float temperature, String text) { }

    final String version;
    private final Map<String, Prompt> all;

    private Prompts(String version, Map<String, Prompt> all) {
        this.version = version;
        this.all = all;
    }

    /** Fails with a plain reason if anything is wrong with it. */
    static Prompts read(String file) {
        if (file.length() > MOST_CHARS) {
            throw new IllegalArgumentException("The file is too long.");
        }
        String[] parts = file.replace("\r", "").strip().split("(?m)^== ");
        if (!parts[0].matches("version: [0-9]{1,6}\\s*")) {
            throw new IllegalArgumentException("The file has no version.");
        }
        Map<String, Prompt> all = new LinkedHashMap<>();
        for (int i = 1; i < parts.length; i++) {
            Prompt prompt = prompt(parts[i]);
            if (all.put(prompt.job() + " " + prompt.name(), prompt) != null) {
                throw new IllegalArgumentException("Twice in the file: " + prompt.job() + " " + prompt.name());
            }
        }
        Prompts prompts = new Prompts(parts[0].substring("version:".length()).strip(), all);
        for (Job job : Job.values()) {
            if (prompts.of(job).isEmpty()) {
                throw new IllegalArgumentException("There is no prompt for " + job.file + ".");
            }
        }
        if (prompts.note().isEmpty()) {
            throw new IllegalArgumentException("The note about the filter is missing.");
        }
        return prompts;
    }

    private static Prompt prompt(String part) {
        String[] halves = part.split("\n\\s*\n", 2);
        String[] head = halves[0].split("\n");
        String[] names = head[0].strip().split(" ");
        if (halves.length < 2 || names.length != 2 || !names[1].matches("[A-Za-z0-9]{1,12}")) {
            throw new IllegalArgumentException("Cannot read the prompt " + head[0]);
        }
        boolean thinking = false;
        float temperature = 0;
        boolean steps = false;
        for (int i = 1; i < head.length; i++) {
            String[] setting = head[i].split(":", 2);
            String value = setting.length < 2 ? "" : setting[1].strip();
            if (setting[0].equals("thinking") && value.matches("yes|no")) {
                thinking = value.equals("yes");
            } else if (setting[0].equals("temperature") && value.matches("[01](?:\\.[0-9]{1,2})?")) {
                temperature = Float.parseFloat(value);
            } else if (setting[0].equals("answers") && value.equals("steps")) {
                steps = true;
            } else {
                throw new IllegalArgumentException("Cannot read the setting " + head[i]);
            }
        }
        if (steps != names[0].equals(Job.NOTIFICATIONS.file)) {
            throw new IllegalArgumentException("The prompt " + head[0] + " asks for another kind of answer than this bench reads.");
        }
        String text = halves[1].strip();
        if (text.isEmpty() || text.length() > MOST_PROMPT_CHARS) {
            throw new IllegalArgumentException("The prompt " + head[0] + " is empty or too long.");
        }
        return new Prompt(names[0], names[1], thinking, temperature, text);
    }

    List<Prompt> of(Job job) {
        return all.values().stream().filter(prompt -> prompt.job().equals(job.file)).collect(Collectors.toList());
    }

    String note() {
        return all.values().stream().filter(prompt -> prompt.job().equals(NOTE)).map(Prompt::text).findFirst().orElse("");
    }
}
