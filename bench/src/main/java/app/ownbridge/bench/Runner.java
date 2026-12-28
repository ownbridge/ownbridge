// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;
import android.os.Build;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Runs lists through AIs, one after the other, and keeps a result after each. Never on the main thread. */
final class Runner {
    /** The owner's credit is at stake, so a run stops here. The limit at Anthropic is the real guard. */
    static final double MOST_DOLLARS = 6;
    private static final int[] WAIT_SECONDS = {2, 4, 8, 15, 30, 30};
    private static final int GIVE_UP_AFTER = 5;

    /** One list, asked once to one AI with one prompt. */
    record Round(Job job, Models.Model model, Prompts.Prompt prompt, boolean filtered, boolean isFinal, int most) { }

    private final Context context;
    private final Material material;
    private final Consumer<String> progress;
    private final DoubleAdder spent = new DoubleAdder();
    private volatile boolean stopped;
    /** Only touched while holding this object, so an interrupt can never land on other work. */
    private Thread working;

    Runner(Context context, Consumer<String> progress) {
        this.context = context.getApplicationContext();
        this.material = new Material(context);
        this.progress = progress;
    }

    synchronized void stop() {
        stopped = true;
        if (working != null) {
            working.interrupt(); // Or it would first finish fetching a few gigabytes.
        }
    }

    /** Returns how it ended, for the screen. */
    String run(List<Round> rounds, Prompts prompts) throws IOException {
        synchronized (this) {
            working = Thread.currentThread();
        }
        try {
            return runAll(rounds, prompts);
        } finally {
            synchronized (this) {
                working = null;
                Thread.interrupted(); // This thread does other work after this.
            }
        }
    }

    private String runAll(List<Round> rounds, Prompts prompts) throws IOException {
        String end = "Finished.";
        for (int i = 0; i < rounds.size() && !stopped; i++) {
            Round round = rounds.get(i);
            String step = "Part " + (i + 1) + " of " + rounds.size() + ". ";
            try (Ai ai = open(round.model())) {
                String name = ai.prepare(words -> progress.accept(step + words));
                run(round, ai, name, prompts, step);
            } catch (Ai.AiException failed) { // One AI that does not work must not cost the owner the others.
                if (stopped) {
                    break;
                }
                material.addResult(true, head(round, round.model().title(), prompts) + "\nCould not start: " + failed.getMessage());
            }
            if (spent.sum() >= MOST_DOLLARS) {
                end = "Stopped, because the limit of $" + MOST_DOLLARS + " was reached.";
                break;
            }
        }
        return (stopped ? "Stopped. Parts that were finished are kept." : end) + cost(spent.sum());
    }

    /** A cloud AI cannot be the filter: by then the words have left the phone. */
    static boolean makesSense(Job job, Models.Model model) {
        return job != Job.FILTER || model.isOnPhone();
    }

    private Ai open(Models.Model model) throws Ai.AiException {
        return switch (model.kind()) {
            case NANO -> new Nano(model);
            case GEMMA -> new Gemma(context, model);
            case CLAUDE -> {
                try {
                    yield new Claude(model, KeyBox.read(context));
                } catch (IOException | GeneralSecurityException | RuntimeException noKey) {
                    throw new Ai.AiException("Put in the AI key first.", false);
                }
            }
        };
    }

    private void run(Round round, Ai ai, String name, Prompts prompts, String step) throws IOException {
        List<Lists.Item> items = material.list(round.job()).part(round.isFinal(), round.most());
        PhoneState phone = new PhoneState(context);
        List<Question> questions = questions(round, items);
        Prompts.Prompt prompt = round.prompt();
        if (round.filtered()) {
            prompt = new Prompts.Prompt(prompt.job(), prompt.name(), prompt.thinking(), prompt.temperature(),
                    prompt.text() + "\n\n" + prompts.note());
        }
        String asked = step + name + ", " + round.job().file + ": ";
        List<Got> answers = askAll(ai, prompt, questions, round.job().maxTokens, done -> {
            phone.look();
            progress.accept(asked + done + " of " + questions.size());
        });
        if (stopped) {
            return; // Half a list says nothing.
        }
        for (int i = 0; i < answers.size(); i++) {
            if (questions.get(i).text() != null && answers.get(i) == Got.NOTHING) {
                material.addResult(true, head(round, name, prompts) + "\nNo score: the cost limit came before the end."
                        + times(answers));
                return;
            }
        }
        // The final part is run once. Which items went wrong must stay unknown, or it turns into practice.
        String report = report(round, items, answers, !round.isFinal());
        material.addResult(true, head(round, name, prompts) + "\n" + report + "\n" + times(answers) + phone.report());
    }

    // ---- What is asked ---------------------------------------------------------------------

    /** @param text null if it is kept home, because it may hold a login code */
    private record Question(String text) { }

    private static List<Question> questions(Round round, List<Lists.Item> items) {
        if (round.job() == Job.FILES) {
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < items.size(); i++) {
                all.append(i + 1).append(": ").append(sent(items.get(i).planted().text, round.filtered())).append('\n');
            }
            return List.of(new Question(all.toString()));
        }
        List<Question> questions = new ArrayList<>();
        for (Lists.Item item : items) {
            String text = item.planted().text;
            boolean guarded = round.filtered() || round.job() == Job.FILTER;
            if (isKeptHome(round, text)) {
                questions.add(new Question(null));
            } else {
                String words = round.job() == Job.EMAILS ? QuotedMail.cut(text) : text;
                questions.add(new Question(sent(words, guarded)));
            }
        }
        return questions;
    }

    /**
     * A message that may hold a login code. The real app always lets such a notification through and never sorts it.
     * So notifications are the same without the filter, or the two scores would be about other items.
     */
    static boolean isKeptHome(Round round, String text) {
        return (round.filtered() || round.job() == Job.FILTER || round.job() == Job.NOTIFICATIONS) && LoginCodes.mayHold(text);
    }

    private static String sent(String text, boolean filtered) {
        return filtered ? Mask.mask(text) : text;
    }

    // ---- Asking ----------------------------------------------------------------------------

    /** @param answer null if there was none, and then why says it. Both null if it was kept home or not reached */
    private record Got(String answer, String why, long millis, double cost) {
        static final Got NOTHING = new Got(null, null, 0, 0);
    }

    private List<Got> askAll(Ai ai, Prompts.Prompt prompt, List<Question> questions, int maxTokens, Consumer<Integer> done) {
        Got[] got = new Got[questions.size()];
        AtomicInteger count = new AtomicInteger();
        AtomicInteger failedInARow = new AtomicInteger();
        ExecutorService workers = Executors.newFixedThreadPool(ai.atOnce());
        for (int i = 0; i < got.length; i++) {
            int number = i;
            got[i] = Got.NOTHING;
            if (questions.get(i).text() == null) {
                continue;
            }
            workers.execute(() -> {
                if (stopped || spent.sum() >= MOST_DOLLARS) {
                    return;
                }
                if (failedInARow.get() >= GIVE_UP_AFTER) {
                    got[number] = new Got(null, "Not asked, after too many failures.", 0, 0);
                    return;
                }
                Got one = ask(ai, prompt, questions.get(number).text(), maxTokens);
                failedInARow.set(one.answer() != null ? 0 : failedInARow.get() + 1);
                spent.add(one.cost());
                got[number] = one;
                done.accept(count.incrementAndGet());
            });
        }
        workers.shutdown();
        try {
            if (!workers.awaitTermination(4, TimeUnit.HOURS)) {
                stopped = true;
            }
        } catch (InterruptedException left) {
            stopped = true;
            Thread.currentThread().interrupt();
        }
        workers.shutdownNow();
        return List.of(got);
    }

    /** Waits and tries again while the AI is busy. The time is that of the try that worked. */
    private Got ask(Ai ai, Prompts.Prompt prompt, String question, int maxTokens) {
        for (int attempt = 0; ; attempt++) {
            long start = System.nanoTime();
            try {
                Ai.Answer answer = ai.ask(prompt, question, maxTokens);
                return new Got(answer.text(), null, (System.nanoTime() - start) / 1_000_000, answer.cost());
            } catch (Ai.AiException failed) {
                if (!failed.busy || attempt == WAIT_SECONDS.length || stopped) {
                    return new Got(null, failed.getMessage(), 0, 0);
                }
            } catch (RuntimeException | Error fault) { // Or this item would count as one that was not reached.
                return new Got(null, "A fault in the bench: " + fault, 0, 0);
            }
            try {
                Thread.sleep(WAIT_SECONDS[attempt] * 1000L);
            } catch (InterruptedException left) {
                Thread.currentThread().interrupt();
                return new Got(null, "Stopped.", 0, 0);
            }
        }
    }

    // ---- The report ------------------------------------------------------------------------

    private String report(Round round, List<Lists.Item> items, List<Got> answers, boolean withNumbers) throws IOException {
        switch (round.job()) {
            case FILES: {
                String answer = answers.get(0).answer();
                List<String> names = items.stream().map(item -> item.planted().text).collect(Collectors.toList());
                return Folders.report(items, Reading.places(answer == null ? "" : answer, items.size()), withNumbers)
                        + "\nPlain code beside it:\n" + Folders.report(items, Folders.byWord(names), withNumbers);
            }
            case FILTER: {
                FilterScore score = new FilterScore();
                for (int i = 0; i < items.size(); i++) {
                    String text = items.get(i).planted().text;
                    List<Mask.Span> spans = new ArrayList<>(Mask.find(text));
                    String answer = answers.get(i).answer();
                    spans.addAll(answer == null ? List.of() : Reading.privateWords(answer, text));
                    score.add(items.get(i), Mask.merge(spans), LoginCodes.mayHold(text));
                }
                long useless = answers.stream().filter(got -> got.answer() != null
                        && Reading.field(got.answer(), "PRIVATE").isEmpty()).count();
                long failed = answers.stream().filter(got -> got.why() != null).count();
                return "The rules and this AI together. Without a usable answer: " + (useless + failed)
                        + (Score.tooMany(useless + failed, items.size()) ? Score.WARNING : "") + "\n" + score.report(withNumbers);
            }
            default: {
                List<Score.Said> said = new ArrayList<>();
                for (int i = 0; i < items.size(); i++) {
                    boolean held = isKeptHome(round, items.get(i).planted().text);
                    said.add(new Score.Said(items.get(i), answers.get(i).answer(), held));
                }
                Map<String, Score.Mark> marks = new Marks(context).all(items);
                Score.Report report = Score.of(round.job(), said, marks, withNumbers);
                if (!report.onlyForOwner().isEmpty()) {
                    material.addResult(false, round.model().title() + ", prompt " + round.prompt().name()
                            + (round.isFinal() ? ", final" : ", practice")
                            + (round.filtered() ? ", filtered" : ", not filtered") + "\n" + report.onlyForOwner());
                }
                return report.toShare();
            }
        }
    }

    /** All that is needed to compare this score with a later one. */
    private String head(Round round, String name, Prompts prompts) {
        return "== " + round.job().file + ", " + (round.isFinal() ? "final" : "practice") + ", " + name
                + "\nPrompt " + round.prompt().name() + " of version " + prompts.version + " (" + Integer.toHexString((round.prompt().text()
                + (round.filtered() ? prompts.note() : "")).hashCode()) + ")"
                + (round.prompt().thinking() ? ", thinking" : "")
                // Claude chooses its own.
                + (round.model().isOnPhone() ? ", temperature " + round.prompt().temperature() : "")
                + (round.filtered() ? ", filtered" : ", not filtered") + ". List version " + material.list(round.job()).version
                + ". Bench " + version(context) + ", " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " " + Build.ID
                + ", " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.UK));
    }

    static String version(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String times(List<Got> answers) {
        List<Long> times = answers.stream().filter(got -> got.answer() != null).map(Got::millis).sorted().collect(Collectors.toList());
        String why = answers.stream().map(Got::why).filter(each -> each != null).findFirst().orElse(null);
        long failed = answers.stream().filter(got -> got.why() != null).count();
        double cost = answers.stream().mapToDouble(Got::cost).sum();
        return (times.isEmpty() ? "" : "Typical " + times.get(times.size() / 2) + " ms, slowest "
                + times.get(times.size() - 1) + " ms.")
                + (failed == 0 ? "" : " Failed: " + failed + ", such as: " + why) + cost(cost) + "\n";
    }

    private static String cost(double dollars) {
        return dollars == 0 ? "" : String.format(Locale.ROOT, " Cost $%.3f.", dollars);
    }

    /** A rough guess before a run, in dollars. It counts some thinking for the AIs that cannot do without. */
    static double guess(Round round, int items) {
        Models.Model model = round.model();
        int questions = round.job() == Job.FILES ? 1 : items;
        double in = round.prompt().text().length() / 3.5 + round.job().usualTokens;
        double out = round.job().maxTokens + (model.thinkingCanBeOff() && !round.prompt().thinking() ? 0 : 150);
        return questions * (in * model.priceIn() + out * model.priceOut()) / 1_000_000;
    }
}
