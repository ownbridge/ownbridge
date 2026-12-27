// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import java.io.IOException;
import java.security.GeneralSecurityException;

/** Where the bench's own AI key goes in. It is never shown again. KeyBox is the same code as in Comms. */
public final class KeyActivity extends Page {
    private interface Work {
        void run(Context app) throws IOException, GeneralSecurityException;
    }

    private TextView state;
    private EditText field;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        words("AI key", 20);
        words("A key for the bench alone, from a workspace of its own in Anthropic's console with a low monthly limit. "
                + "It stays on this phone and goes only to Anthropic.", 14);
        state = words("Looking…", 16);
        field = field("Paste a key here", true);
        button("Save", this::save);
        button("Remove the key", () -> change(KeyBox::forget));
        change(null);
    }

    private void save() {
        String key = field.getText().toString().trim();
        if (!KeyShape.fits(key)) {
            state.setText("That does not look like a key from Anthropic. Nothing was changed.");
            return;
        }
        field.setText("");
        change(app -> KeyBox.keep(app, key));
    }

    private void change(Work work) {
        Context app = getApplicationContext();
        WORK.execute(() -> {
            String said;
            try {
                if (work != null) {
                    work.run(app);
                }
                said = switch (KeyBox.state(app)) {
                    case KEPT -> "A key is kept.";
                    case UNREADABLE -> "The key can no longer be read. Put it in again.";
                    case NONE -> "There is no key yet.";
                };
            } catch (IOException | GeneralSecurityException | RuntimeException fault) {
                said = "That did not work. Restart the phone and try again.";
            }
            String words = said;
            onScreen(() -> state.setText(words));
        });
    }
}
