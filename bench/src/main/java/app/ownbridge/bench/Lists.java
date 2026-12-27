// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads the lists of made-up items. The first line is "version: 1". An item starts with a line such as
 * #e001|practice|type=info|action=nothing|labels=Money,Home|already solved, and its text follows. A right answer
 * can have more than one good value, with / between. The last field says what makes the item difficult.
 */
final class Lists {
    record Item(String id, boolean isFinal, Map<String, String> answers, String topic, Planted planted) {
        /** True if this answer is one of the good ones. */
        boolean isRight(String field, String said) {
            return List.of(answers.getOrDefault(field, "").split("/")).contains(said);
        }

        /** Good labels, or an empty set. */
        Set<String> labels() {
            String labels = answers.getOrDefault("labels", "");
            return labels.isEmpty() ? Set.of() : new HashSet<>(List.of(labels.split(",")));
        }
    }

    final String version;
    final List<Item> items;

    private Lists(String version, List<Item> items) {
        this.version = version;
        this.items = items;
    }

    static Lists read(String file) {
        String[] parts = file.strip().split("(?m)^#");
        if (!parts[0].startsWith("version:")) {
            throw new IllegalArgumentException("A list without a version");
        }
        List<Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 1; i < parts.length; i++) {
            Item item = item(parts[i]);
            if (!seen.add(item.id())) {
                throw new IllegalArgumentException("Twice in the list: " + item.id());
            }
            items.add(item);
        }
        return new Lists(parts[0].substring("version:".length()).strip(), items);
    }

    private static Item item(String part) {
        String[] lines = part.split("\n", 2);
        String[] fields = lines[0].strip().split("\\|");
        if (lines.length < 2 || lines[1].isBlank() || fields.length < 3
                || !fields[1].equals("practice") && !fields[1].equals("final")) {
            throw new IllegalArgumentException("Cannot read item " + lines[0]);
        }
        Map<String, String> answers = new HashMap<>();
        for (int i = 2; i < fields.length - 1; i++) {
            String[] pair = fields[i].split("=", 2);
            answers.put(pair.length == 2 ? pair[0] : "kind", pair[pair.length - 1]);
        }
        return new Item(fields[0], fields[1].equals("final"), Map.copyOf(answers), fields[fields.length - 1],
                Planted.read(lines[1].strip()));
    }

    /** The practice items or the final ones, and at most so many. */
    List<Item> part(boolean isFinal, int most) {
        return items.stream().filter(item -> item.isFinal() == isFinal).limit(most).collect(Collectors.toList());
    }
}
