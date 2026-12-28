// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Compares the answers of an AI with the right ones, for the jobs that go one item at a time. */
final class Score {
    /** What the owner said about a notification, before any AI saw it. */
    enum Mark { MUST_SEE, NICE_TO_SEE, SILENT }

    /** @param answer what the AI wrote, or null if there was no answer
     *  @param held   true if the item was kept home and never asked */
    record Said(Lists.Item item, String answer, boolean held) { }

    /** The steps go from 1, junk, to 5, act now. These two and up are the middle and the top of the summary. */
    private static final int MIDDLE = 3;
    private static final int TOP = 4;
    private static final int MOST_STEPS = 5;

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
    /** How often each step was given, for each mark. Place 0 is for no usable answer. */
    private final Map<Mark, int[]> steps = new EnumMap<>(Mark.class);
    /** The end of an answer is shown: thoughts come first. */
    private static final int MOST_SHOWN_CHARS = 200;
    /** The answers that could not be read, as they came. */
    private final List<String> unreadableWords = new ArrayList<>();
    private int unreadable;
    private int held;

    private Score() {
    }

    /** What to pass on, and what only the owner sees: the words of what he must see and the AI put at the bottom. */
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
                + ", without a usable answer: " + score.unreadable + (tooMany(score.unreadable, all.size() - score.held) ? WARNING : ""));
        score.right.forEach((what, count) -> out.append('\n').append(what.substring(2)).append(": ")
                .append(count[0]).append(" of ").append(count[1]));
        score.steps.forEach((mark, given) -> out.append("\nSteps 1 to 5 for ").append(name(mark)).append(": ")
                .append(Arrays.stream(given, 1, given.length).mapToObj(String::valueOf).collect(Collectors.joining(" ")))
                .append(given[0] == 0 ? "" : ", no answer: " + given[0]));
        if (withNumbers) {
            out.append("\nMistakes: ").append(String.join("; ", score.mistakes));
            if (!score.unreadableWords.isEmpty()) {
                out.append("\nAnswers that could not be read:\n").append(String.join("\n", score.unreadableWords));
            }
        }
        return new Report(out.toString(), String.join("\n\n", score.missedMustSee));
    }

    /** No answer goes in the middle, so an AI that always fails would never lose a thing. */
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

    /** An item without any answer is counted too, but there is nothing to show of it. */
    private void countUnreadable(Said said, boolean isUnreadable) {
        if (!isUnreadable) {
            return;
        }
        unreadable++;
        if (said.answer() != null) {
            String words = Arrays.stream(said.answer().split("\n")).map(String::trim).filter(line -> !line.isEmpty())
                    .collect(Collectors.joining(" / "));
            unreadableWords.add(said.item().id() + ": " + (words.isEmpty() ? "(empty)"
                    : words.substring(Math.max(0, words.length() - MOST_SHOWN_CHARS))));
        }
    }

    private static String name(Mark mark) {
        return mark.name().toLowerCase(Locale.ROOT);
    }

    /** What was kept home is left out: a login code always comes through and is never sorted. */
    private void notification(Said said, Mark mark) {
        if (said.held()) {
            return;
        }
        int given = Reading.step(said.answer() == null ? "" : said.answer());
        countUnreadable(said, given == 0);
        steps.computeIfAbsent(mark, each -> new int[MOST_STEPS + 1])[given]++;
        int step = given == 0 ? MIDDLE : given; // As in the real app: not sorted yet.
        boolean good = switch (mark) {
            case MUST_SEE -> step >= TOP;
            case NICE_TO_SEE -> step == MIDDLE || step == TOP;
            case SILENT -> step < MIDDLE;
        };
        count("1 Step fits the mark", good);
        count(switch (mark) {
            case MUST_SEE -> "2 Must see, on top (4 or 5)";
            case NICE_TO_SEE -> "4 Nice to see, 3 or 4";
            case SILENT -> "5 Silent, at the bottom (1 or 2)";
        }, good);
        if (!good) {
            wrong(said, "step", name(mark), given == 0 ? Reading.NONE : String.valueOf(given));
        }
        if (mark == Mark.MUST_SEE) {
            count("3 Must see, not lost at the bottom", step >= MIDDLE);
            if (step < MIDDLE) {
                missedMustSee.add(said.item().planted().text);
            }
        }
        plain(said, "6 Action right", "action", "DO", ACTIONS_NOTIFICATION);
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
        countUnreadable(said, type.equals(Reading.NONE));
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
        countUnreadable(said, size.equals(Reading.NONE));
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
