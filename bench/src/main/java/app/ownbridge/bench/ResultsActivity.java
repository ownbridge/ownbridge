// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.widget.TextView;

/** The results, to copy into the chat. The only class that uses the clipboard: all that is in here is made up. */
public final class ResultsActivity extends Page {
    private TextView state;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        words("Results", 22);
        state = words("", 14);
        button("Copy results", () -> state.setText(copy(this, material.results(true))));
        button("Erase results", () -> ask("Erase all results?", "Copy them first if you still need them.", "Erase", () -> {
            material.eraseResults();
            recreate();
        }));
        String all = material.results(true);
        words(all.isEmpty() ? "There are no results yet." : all, 13);
        String own = material.results(false);
        if (!own.isEmpty()) {
            words("Only for you: what you must see and the AI put at the bottom", 18);
            words("This is not in the copied text. How bad is each one?", 14);
            words(own, 13);
        }
    }

    /** Returns what to say about it. */
    static String copy(Context context, String text) {
        context.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("OwnBridge Bench", text));
        return "Copied.";
    }
}
