// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** Tick lists, AIs and prompts, press Run, and leave the page open until it is finished. */
public final class RunActivity extends Page {
    private static final int SHORT = 5;

    private final Map<Job, CheckBox> jobs = new LinkedHashMap<>();
    private final Map<Models.Model, CheckBox> models = new LinkedHashMap<>();
    private final Map<String, CheckBox> names = new LinkedHashMap<>();
    private Prompts prompts;
    private CheckBox plain;
    private CheckBox filtered;
    private CheckBox shortRun;
    private CheckBox finalPart;
    private Button run;
    private Button stop;
    private TextView progress;
    private Runner runner;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prompts = material.prompts();
        words("Run", 22);
        words("Lists", 18);
        for (Job job : Job.values()) {
            jobs.put(job, tick(job.title, job == Job.EMAILS));
        }
        words("AIs", 18);
        ModelFiles files = new ModelFiles(this);
        for (Models.Model model : material.models()) {
            boolean missing = model.kind() == Models.Kind.OPEN && !files.isReady(model);
            models.put(model, tick(model.title() + (missing ? ", not on the phone yet" : ""), model.id().equals("haiku")));
        }
        words("Prompts, version " + prompts.version, 18);
        TreeSet<String> all = new TreeSet<>();
        for (Job job : Job.values()) {
            prompts.of(job).forEach(prompt -> all.add(prompt.name()));
        }
        for (String name : all) {
            boolean thinks = prompts.of(Job.EMAILS).stream().anyMatch(p -> p.name().equals(name) && p.thinking());
            names.put(name, tick(name + (thinks ? ", with thinking" : ""), name.equals(all.first())));
        }
        words("Text", 18);
        plain = tick("As it is", true);
        filtered = tick("After the filter", false);
        words("How much", 18);
        shortRun = tick("A short run of " + SHORT, true);
        finalPart = tick("The final part. Only once, at the very end", false);
        run = button("Run", this::confirm);
        stop = button("Stop", () -> {
            if (runner != null) {
                runner.stop();
            }
            progress.setText("Stopping…");
        });
        stop.setEnabled(false);
        progress = words("", 15);
    }

    /** Google's AI only works on the screen, and a run in the background is for version 2 of the bench. */
    @Override
    protected void onStop() {
        if (runner != null) {
            runner.stop();
        }
        super.onStop();
    }

    private CheckBox tick(String text, boolean on) {
        CheckBox box = new CheckBox(this);
        box.setText(text);
        box.setChecked(on);
        box.setSaveEnabled(false);
        page.addView(box);
        return box;
    }

    private List<Runner.Round> chosen() {
        List<Runner.Round> rounds = new ArrayList<>();
        // By AI, so that a model of gigabytes is loaded for all its lists in a row.
        models.forEach((model, modelBox) -> jobs.forEach((job, jobBox) -> prompts.of(job).forEach(prompt -> {
            if (!modelBox.isChecked() || !jobBox.isChecked() || !names.get(prompt.name()).isChecked()
                    || !Runner.makesSense(job, model)) {
                return;
            }
            // Files only make sense as a whole list.
            int most = shortRun.isChecked() && job != Job.FILES ? SHORT : Integer.MAX_VALUE;
            if (plain.isChecked() && job != Job.FILTER) {
                rounds.add(new Runner.Round(job, model, prompt, false, finalPart.isChecked(), most));
            }
            if (filtered.isChecked() || job == Job.FILTER) {
                rounds.add(new Runner.Round(job, model, prompt, true, finalPart.isChecked(), most));
            }
        })));
        return rounds;
    }

    private void confirm() {
        List<Runner.Round> rounds = chosen();
        if (rounds.isEmpty()) {
            progress.setText("Tick at least one list, one AI, one prompt and one kind of text.");
            return;
        }
        List<Lists.Item> toMark = material.list(Job.NOTIFICATIONS).items;
        if (jobs.get(Job.NOTIFICATIONS).isChecked() && new Marks(this).all(toMark).size() < toMark.size()) {
            progress.setText("Mark all " + toMark.size() + " notifications first. Otherwise what an AI says could change your mind.");
            return;
        }
        ModelFiles files = new ModelFiles(this);
        for (Runner.Round round : rounds) { // Or the final part would count as run.
            if (round.model().kind() == Models.Kind.OPEN && !files.isReady(round.model())) {
                progress.setText(round.model().title() + " is not on the phone yet. Start it on the page Downloads, or untick it.");
                return;
            }
        }
        if (finalPart.isChecked() && shortRun.isChecked()) {
            progress.setText("The final part is run whole or not at all. Untick one of the two.");
            return;
        }
        double guess = 0;
        int questions = 0;
        for (Runner.Round round : rounds) {
            int items = material.list(round.job()).part(round.isFinal(), round.most()).size();
            guess += Runner.guess(round, items);
            questions += round.job() == Job.FILES ? 1 : items;
        }
        String before = finalPart.isChecked() ? finalsBefore(rounds) : "";
        ask("Ask " + questions + " questions?", before + String.format(Locale.ROOT, "Claude costs about $%.2f, a rough guess. "
                + "The run stops at $%.0f.\n\nOpen models must be on the phone already, see Downloads. Keep this page "
                + "open until it is finished.", guess, Runner.MOST_DOLLARS), "Run", () -> start(rounds));
    }

    private void start(List<Runner.Round> rounds) {
        if (runner != null && !run.isEnabled()) {
            return; // Two taps can open two questions. Only one run at a time, or Stop would miss the other.
        }
        busy(true);
        rememberFinals(rounds);
        Runner mine = new Runner(this, words -> onScreen(() -> progress.setText(words)));
        runner = mine;
        WORK.execute(() -> {
            String end;
            try {
                end = mine.run(rounds, prompts);
            } catch (IOException | RuntimeException fault) {
                end = "Stopped by a fault in the bench: " + fault.getMessage();
            }
            String words = end + " See Results.";
            onScreen(() -> {
                busy(false);
                progress.setText(words);
            });
        });
    }

    private void busy(boolean on) {
        run.setEnabled(!on);
        stop.setEnabled(on);
        if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    // ---- The final part is run once ----------------------------------------------------------

    private String finalsBefore(List<Runner.Round> rounds) {
        SharedPreferences done = getSharedPreferences("finals", MODE_PRIVATE);
        long before = rounds.stream().filter(round -> done.contains(name(round))).count();
        return before == 0 ? "This is the final part. It is meant to be run once.\n\n"
                : "Careful: " + before + " of these were run on the final part before. A second time proves less.\n\n";
    }

    private void rememberFinals(List<Runner.Round> rounds) {
        SharedPreferences.Editor done = getSharedPreferences("finals", MODE_PRIVATE).edit();
        rounds.stream().filter(Runner.Round::isFinal).forEach(round -> done.putBoolean(name(round), true));
        done.apply();
    }

    private static String name(Runner.Round round) {
        return round.job() + " " + round.model().id() + " " + round.filtered();
    }
}
