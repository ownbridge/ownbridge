// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Intent;
import android.widget.TextView;

import java.io.IOException;
import java.util.List;

/** The front page: how things stand, and the way to the other pages. */
public final class MainActivity extends Page {
    private TextView prompts;

    @Override
    protected void onResume() {
        super.onResume();
        page.removeAllViews();
        words("OwnBridge Bench", 24);
        words("Tries AIs on made-up lists. Nothing of yours is in them, and the bench cannot read your notifications. "
                + "Version " + Runner.version(this) + ".", 14);
        List<Lists.Item> items = material.list(Job.NOTIFICATIONS).items;
        words("1. Before any AI runs", 18);
        button("Mark notifications: " + new Marks(this).all(items).size() + " of " + items.size() + " done",
                () -> open(MarkActivity.class));
        button("AI key", () -> open(KeyActivity.class));
        words("2. Prompts", 18);
        prompts = words("Version " + material.prompts().version, 16);
        button("Get new prompts", this::fetchPrompts);
        words("3. Try", 18);
        button("The filter, without AI", () -> open(FilterActivity.class));
        button("Run", () -> open(RunActivity.class));
        button("Results", () -> open(ResultsActivity.class));
        words("4. Tidy up", 18);
        button("Delete the open models", this::deleteModels);
    }

    private void open(Class<?> next) {
        startActivity(new Intent(this, next));
    }

    private void fetchPrompts() {
        prompts.setText("Looking on GitHub…");
        WORK.execute(() -> {
            String said;
            try {
                Prompts fetched = material.fetchPrompts();
                String used = material.prompts().version;
                said = "Version " + used + (used.equals(fetched.version) ? ", fetched just now"
                        : ". GitHub has " + fetched.version + ", which is older");
            } catch (IOException noNetwork) {
                said = "Version " + material.prompts().version + ". Could not reach GitHub, so nothing changed.";
            } catch (RuntimeException damaged) {
                said = "Version " + material.prompts().version + ". The new file was refused: " + damaged.getMessage();
            }
            String words = said;
            onScreen(() -> prompts.setText(words));
        });
    }

    private void deleteModels() {
        ask("Delete the open models?", "They are fetched again when they are needed, over wifi.", "Delete", () ->
                WORK.execute(() -> {
                    long freed = Gemma.deleteAll(this);
                    onScreen(() -> prompts.setText("Freed " + Math.round(freed / 1e8) / 10.0 + " GB."));
                }));
    }
}
