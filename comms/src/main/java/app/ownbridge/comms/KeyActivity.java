// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.comms;

import android.app.Activity;
import android.content.Context;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where the owner puts in the AI key, or takes it away. Only the core can open it, with a ticket from
 * {@link LinkService}. It blocks pictures of the screen and never shows a key that was kept, not even in part.
 */
public final class KeyActivity extends Activity {
    // Android's key store can hang, so never on the main thread.
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    private interface Work {
        void run(Context app) throws IOException, GeneralSecurityException;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView state;
    private EditText field;
    private View save;
    private View remove;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int edge = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(edge, edge, edge, edge);
        page.addView(words(R.string.key_title, 20));
        page.addView(words(R.string.key_intro, 14));
        state = words(R.string.key_looking, 16);
        state.setId(R.id.key_state);
        page.addView(state);
        page.addView(makeField());
        save = button(R.string.key_save, this::save);
        save.setId(R.id.key_save);
        page.addView(save);
        remove = button(R.string.key_remove, () -> change(KeyBox::forget));
        remove.setId(R.id.key_remove);
        page.addView(remove);
        page.addView(button(R.string.key_close, this::finish));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        change(null);
    }

    private EditText makeField() {
        field = new EditText(this);
        field.setId(R.id.key_field);
        field.setHint(R.string.key_hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false); // Or Android keeps what was typed when the page is left.
        return field;
    }

    private void save() {
        String key = field.getText().toString().trim();
        if (!KeyShape.fits(key)) {
            state.setText(R.string.key_wrong_shape);
            return;
        }
        field.setText("");
        change(app -> KeyBox.keep(app, key));
    }

    /** Does this, if anything, and then shows how it stands. */
    private void change(Work work) {
        Context app = getApplicationContext();
        save.setEnabled(false);
        remove.setEnabled(false);
        WORK.execute(() -> {
            boolean failed = false;
            if (work != null) {
                try {
                    work.run(app);
                } catch (IOException | GeneralSecurityException | RuntimeException fault) {
                    failed = true;
                }
            }
            KeyBox.State now = KeyBox.state(app);
            int words = failed ? R.string.key_failed : words(now);
            main.post(() -> {
                state.setText(words);
                save.setEnabled(true);
                remove.setEnabled(now != KeyBox.State.NONE);
            });
        });
    }

    private static int words(KeyBox.State state) {
        switch (state) {
            case KEPT:
                return R.string.key_kept;
            case UNREADABLE:
                return R.string.key_unreadable;
            case NONE:
            default:
                return R.string.key_none;
        }
    }

    private TextView words(int text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(getColor(R.color.text));
        int space = Math.round(8 * getResources().getDisplayMetrics().density);
        view.setPadding(0, space, 0, space);
        return view;
    }

    private View button(int text, Runnable onTap) {
        Button button = new Button(this);
        button.setText(text);
        button.setFilterTouchesWhenObscured(true); // Not while another app's window lies over it.
        button.setOnClickListener(view -> onTap.run());
        return button;
    }
}
