// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the answers of an AI. They come as lines such as "STEP: 2". Anything else around them, such as
 * thoughts that leaked out, is passed over. Plain Java, and meant to move to OwnBridge with the prompts.
 */
final class Reading {
    /** No usable answer. */
    static final String NONE = "?";
    static final List<String> FOLDERS =
            List.of("Money", "Home", "Health", "Family", "Work", "Travel", "Shopping", "Not sure");
    private static final int MOST_LABELS = 3;
    private static final int MOST_NAME_CHARS = 40;
    /** Signs that an AI may put before a line. No line ends: an answer to one question must not be taken for another. */
    private static final String BEFORE = "[ \\t*\\-`>#]*";
    private static final Pattern PLACE = Pattern.compile("(?m)^" + BEFORE + "([0-9]{1,3})[ \\t]*[:.)][ \\t]*(.+?)[ \\t]*$");

    private Reading() {
    }

    /** The one choice that was named in this field. Naming two is not choosing. */
    static String choice(String answer, String field, List<String> choices) {
        String said = field(answer, field).toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", "_");
        List<String> named = choices.stream().filter(each -> ("_" + said + "_").contains("_" + each + "_")).collect(Collectors.toList());
        return named.size() == 1 ? named.get(0) : NONE;
    }

    /** The step from 1 to 5 that was given, or 0. Two numbers, such as "4 or 5", is not choosing. */
    static int step(String answer) {
        Matcher number = Pattern.compile("[0-9]+").matcher(field(answer, "STEP"));
        String said = number.find() ? number.group() : "";
        return said.matches("[1-5]") && !number.find() ? Integer.parseInt(said) : 0;
    }

    /** The labels that were named, in the form of the list. Unknown ones are left out. */
    static Set<String> labels(String answer) {
        String said = field(answer, "LABELS").toLowerCase(Locale.ROOT);
        Set<String> labels = new LinkedHashSet<>();
        for (String each : said.split("[,;/]")) {
            String plain = each.replaceAll("[^a-z ]", "").strip();
            FOLDERS.stream().filter(folder -> folder.toLowerCase(Locale.ROOT).equals(plain)).forEach(labels::add);
        }
        return labels.size() > MOST_LABELS ? new LinkedHashSet<>(new ArrayList<>(labels).subList(0, MOST_LABELS)) : labels;
    }

    /** What stands after the last line with this name. An earlier one can be a thought. */
    static String field(String answer, String field) {
        Matcher line = Pattern.compile("(?mi)^" + BEFORE + Pattern.quote(field) + "[ \\t*]*:[ \\t]*(.*)$").matcher(answer);
        String last = "";
        while (line.find()) {
            last = line.group(1).strip();
        }
        return last;
    }

    /** The folder of each file, by its number in the list. The name of a new folder is a stranger's text: cut and plain. */
    static Map<Integer, String> places(String answer, int files) {
        Map<Integer, String> places = new LinkedHashMap<>();
        Matcher line = PLACE.matcher(answer);
        while (line.find()) {
            int number = Integer.parseInt(line.group(1));
            String name = line.group(2).replaceAll("(?i)^new(?: folder)?\\s*[:\\-]\\s*", "")
                    .replaceAll("[^\\p{L}\\p{N} &'\\-]", "").replaceAll("\\s+", " ").strip();
            if (number >= 1 && number <= files && !name.isEmpty()) {
                String folder = known(name.substring(0, Math.min(name.length(), MOST_NAME_CHARS)));
                // "boat" and "Boat" are one folder.
                places.put(number, places.values().stream().filter(folder::equalsIgnoreCase).findFirst().orElse(folder));
            }
        }
        return places;
    }

    private static String known(String name) {
        return FOLDERS.stream().filter(folder -> folder.equalsIgnoreCase(name)).findFirst().orElse(name);
    }

    /** The pieces of the text that an AI calls private, one on each line, found back in the real text. */
    static List<Mask.Span> privateWords(String answer, String text) {
        List<Mask.Span> found = new ArrayList<>();
        String small = text.toLowerCase(Locale.ROOT);
        if (small.length() != text.length()) {
            return found; // A few signs change length. Then the places no longer fit.
        }
        Matcher line = Pattern.compile("(?mi)^" + BEFORE + "PRIVATE[ \\t*]*:[ \\t]*(.+)$").matcher(answer);
        while (line.find()) {
            // It read the text after the rules, so a piece can have [number] in it.
            for (String piece : line.group(1).toLowerCase(Locale.ROOT).split("\\[[a-z]+\\]")) {
                String words = piece.replaceAll("^[\\s\"'\u201C\u2018]+|[\\s\"'\u201D\u2019.]+$", "");
                if (words.length() < 3 || words.equals("none")) {
                    continue;
                }
                for (int at = small.indexOf(words); at >= 0; at = small.indexOf(words, at + words.length())) {
                    found.add(new Mask.Span(at, at + words.length(), "[private]"));
                }
            }
        }
        return Mask.merge(found);
    }
}
