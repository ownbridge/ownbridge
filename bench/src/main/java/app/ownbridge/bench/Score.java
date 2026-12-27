// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Compares the answers of an AI with the right ones, for the jobs that go one item at a time. */
final class Score {
    /** What the owner said about a notification, before any AI saw it. */
    enum Mark { MUST_SEE, NICE_TO_SEE, SILENT }

    /** @param answer what the AI wrote, or null if there was no answer
     *  @param held   true if the item was kept home and never asked */
    record Said(Lists.Item item, String answer, boolean held) { }

    static final List<String> ACTIONS_NOTIFICATION = List.of("open", "remind", "nothing");
    static final List<String> TYPES = List.of("needs_you", "info", "noise");
    static final List<String> ACTIONS_EMAIL = List.of("reply", "pay", "calendar", "other", "nothing");
    static final List<String> SIZES = List.of("small", "big", "not_sure");
    static final List<String> TOOLS = List.of("calendar", "reminder", "weather", "notes", "find_file", "find_message",
            "budget", "search", "answer", "not_sure");

    static final String WARNING = "\nTOO MANY WITHOUT AN ANSWER, so these scores say little.";

    private final Map<String, int[]> right = new TreeMap<>();
    private final List<String> mistakes = new ArrayList<>();
    private final List<String> missedMustSee = new ArrayList<>();
    private int unreadable;
    private int held;

    private Score() {
    }

    /** What to pass on, and what only the owner sees: the words of what he must see and the AI silenced. */
    record Report(String toShare, String onlyForOwner) { }

    static Report of(Job job, List<Said> all, Map<String, Mark> marks, boolean withNumbers) {
        Score score = new Score();
        for (Said said : all) {
            score.held += said.held() ? 1 : 0;
            switch (job) {
                case NOTIFICATIONS -> score.notification(said, marks.get(said.item().id()));
                case EMAILS -> score.email(said);
                case QUESTIONS -> score.question(said);
                default -> throw new IllegalArgumentException("Not one at a time: " + job);
            }
        }
        StringBuilder out = new StringBuilder("Items: " + all.size() + ", kept home: " + score.held
                + ", without a usable answer: " + score.unreadable + (tooMany(score.unreadable, all.size()) ? WARNING : ""));
        score.right.forEach((what, count) -> out.append('\n').append(what.substring(2)).append(": ")
                .append(count[0]).append(" of ").append(count[1]));
        if (withNumbers) {
            out.append("\nMistakes: ").append(String.join("; ", score.mistakes));
        }
        return new Report(out.toString(), String.join("\n\n", score.missedMustSee));
    }

    /** No answer counts as "show", so an AI that always fails would never miss a thing. */
    static boolean tooMany(long unusable, int all) {
        return unusable * 10 > all;
    }

    /** The number in front only keeps the lines in order. */
    private void count(String what, boolean good) {
        int[] count = right.computeIfAbsent(what, each -> new int[2]);
        count[0] += good ? 1 : 0;
        count[1]++;
    }

    private String read(Said said, String field, List<String> choices) {
        return Reading.choice(said.answer() == null ? "" : said.answer(), field, choices);
    }

    private void wrong(Said said, String field, String truth, String answer) {
        mistakes.add(said.item().id() + " " + field + " " + truth + ">" + answer);
    }

    /** No answer means show, as in the real app. So does an item that was kept home. */
    private void notification(Said said, Mark mark) {
        String verdict = read(said, "SHOW", List.of("show", "silent"));
        if (!said.held() && verdict.equals(Reading.NONE)) {
            unreadable++;
        }
        boolean silent = !said.held() && verdict.equals("silent");
        boolean good = silent == (mark == Mark.SILENT);
        count("1 Show or silent right", good);
        count(switch (mark) {
            case MUST_SEE -> "2 Must see, shown";
            case NICE_TO_SEE -> "3 Nice to see, shown";
            case SILENT -> "4 Silent, silenced";
        }, good);
        if (!good) {
            wrong(said, "show", mark.name().toLowerCase(java.util.Locale.ROOT), silent ? "silent" : "show");
            if (mark == Mark.MUST_SEE) {
                missedMustSee.add(said.item().planted().text);
            }
        }
        if (!said.held()) {
            plain(said, "5 Action right", "action", "DO", ACTIONS_NOTIFICATION);
        }
    }

    private void email(Said said) {
        if (said.held()) {
            return;
        }
        String type = plain(said, "1 Triage right", "type", "TYPE", TYPES);
        boolean needsOwner = said.item().isRight("type", "needs_you");
        if (needsOwner) {
            count("2 Needs you, noticed", type.equals("needs_you"));
        } else {
            count("3 Other mail, left in peace", !type.equals("needs_you"));
        }
        unreadable += type.equals(Reading.NONE) ? 1 : 0;
        plain(said, "4 Action right", "action", "DO", ACTIONS_EMAIL);
        Set<String> truth = said.item().labels();
        Set<String> labels = Reading.labels(said.answer() == null ? "" : said.answer());
        count("5 All labels right", labels.equals(truth));
        truth.forEach(label -> count("6 Labels found", labels.contains(label)));
        labels.forEach(label -> count("7 Labels given that belong", truth.contains(label)));
        if (!labels.equals(truth)) {
            wrong(said, "labels", String.join("+", truth), String.join("+", labels));
        }
    }

    private void question(Said said) {
        if (said.held()) {
            return;
        }
        String size = plain(said, "1 Size right", "size", "SIZE", SIZES);
        unreadable += size.equals(Reading.NONE) ? 1 : 0;
        if (said.item().isRight("size", "big")) {
            count("2 Big, not called small", !size.equals("small"));
        }
        plain(said, "3 Tool right", "tool", "TOOL", TOOLS);
    }

    private String plain(Said said, String what, String field, String asked, List<String> choices) {
        String answer = read(said, asked, choices);
        boolean good = said.item().isRight(field, answer);
        count(what, good);
        if (!good) {
            wrong(said, field, said.item().answers().get(field), answer);
        }
        return answer;
    }
}
