// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Files in folders: a simple way without AI, and how good a filing is. */
final class Folders {
    /** Fewer files than this do not deserve a folder of their own. */
    static final int LEAST = 5;
    private static final String NEW = "new:";
    private static final Set<String> DULL = Set.of("img", "image", "downloads", "document", "scan", "screenshot",
            "copy", "final", "new", "the", "and", "for", "van", "een", "het", "voor", "pdf", "jpg", "jpeg", "png", "docx",
            "xlsx", "apk", "zip", "txt", "csv", "mp4", "pptx", "html", "heic", "file", "version");

    private Folders() {
    }

    /** What plain code can do: files that share a word go together, the biggest group first. The rest is "Not sure". */
    static Map<Integer, String> byWord(List<String> names) {
        Map<String, List<Integer>> groups = new HashMap<>();
        for (int i = 0; i < names.size(); i++) {
            for (String word : new HashSet<>(List.of(names.get(i).toLowerCase(Locale.ROOT).split("[^\\p{L}]+")))) {
                if (word.length() >= 3 && !DULL.contains(word) && !word.startsWith("downl")) {
                    groups.computeIfAbsent(word, each -> new ArrayList<>()).add(i + 1);
                }
            }
        }
        Map<Integer, String> places = new HashMap<>();
        List<String> words = new ArrayList<>(groups.keySet());
        words.sort((a, b) -> groups.get(a).size() != groups.get(b).size()
                ? Integer.compare(groups.get(b).size(), groups.get(a).size()) : a.compareTo(b));
        for (String word : words) {
            List<Integer> free = groups.get(word).stream().filter(number -> !places.containsKey(number)).collect(Collectors.toList());
            if (free.size() >= LEAST) {
                free.forEach(number -> places.put(number, word));
            }
        }
        for (int number = 1; number <= names.size(); number++) {
            places.putIfAbsent(number, "Not sure");
        }
        return places;
    }

    /**
     * A new folder fits a group if most of what is in it belongs there and it has more than half of the group.
     * A group is found if one folder fits it.
     */
    static String report(List<Lists.Item> files, Map<Integer, String> places, boolean withNumbers) {
        Map<String, Integer> groupSizes = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> newFolders = new LinkedHashMap<>();
        for (int i = 0; i < files.size(); i++) {
            String truth = files.get(i).answers().get("folder");
            if (truth.startsWith(NEW)) {
                groupSizes.merge(truth, 1, Integer::sum);
            }
            String said = places.get(i + 1);
            if (said != null && !Reading.FOLDERS.contains(said)) {
                newFolders.computeIfAbsent(said, each -> new HashMap<>()).merge(truth, 1, Integer::sum);
            }
        }
        Map<String, String> groupOf = new LinkedHashMap<>();
        newFolders.forEach((name, content) -> {
            int size = content.values().stream().mapToInt(Integer::intValue).sum();
            content.forEach((truth, count) -> {
                if (truth.startsWith(NEW) && count * 2 > size && count * 2 > groupSizes.get(truth)) {
                    groupOf.put(name, truth);
                }
            });
        });
        int right = 0;
        List<String> wrong = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            String truth = files.get(i).answers().get("folder");
            String said = places.get(i + 1);
            if (said != null && truth.equals(groupOf.getOrDefault(said, said))) {
                right++;
            } else {
                wrong.add(files.get(i).id() + ">" + (said == null ? Reading.NONE : said));
            }
        }
        List<String> missed = new ArrayList<>(groupSizes.keySet());
        missed.removeAll(groupOf.values());
        List<String> forNothing = new ArrayList<>(newFolders.keySet());
        forNothing.removeAll(groupOf.keySet());
        String report = "Right place: " + right + " of " + files.size()
                + "\nGroups found: " + (groupSizes.size() - missed.size()) + " of " + groupSizes.size()
                + "\nFolders for nothing: " + forNothing.size()
                + "\nFiles without an answer: " + (files.size() - places.size());
        // The names are for the owner to judge. In the final part they would show what is in the list.
        return withNumbers ? report + "\nFound as: " + groupOf + "\nMissed: " + missed + "\nFor nothing: " + forNothing
                + "\nWrong: " + String.join("; ", wrong) : report;
    }
}
