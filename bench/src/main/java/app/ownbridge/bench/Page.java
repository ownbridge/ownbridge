// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Insets;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What the pages of the bench share. The words are in the code and in English only: the bench is a tool for the
 * makers of OwnBridge and its pages never go into the app itself.
 */
abstract class Page extends Activity {
    /** For everything that can take a while. One at a time. */
    static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    LinearLayout page;
    Material material;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        material = new Material(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int edge = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(edge, edge, edge, edge);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(scroll);
    }

    final TextView words(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        int space = Math.round(6 * getResources().getDisplayMetrics().density);
        view.setPadding(0, space, 0, space);
        page.addView(view);
        return view;
    }

    final Button button(String text, Runnable onTap) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(view -> onTap.run());
        page.addView(button);
        return button;
    }

    /** Not kept by the keyboard, by autofill or by Android when the page is left. */
    final EditText field(String hint, boolean secret) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT
                | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        page.addView(field);
        return field;
    }

    final void ask(String title, String text, String yes, Runnable onYes) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text)
                .setPositiveButton(yes, (dialog, which) -> onYes.run())
                .setNegativeButton("Cancel", null).show();
    }

    final void onScreen(Runnable action) {
        runOnUiThread(() -> {
            if (!isDestroyed()) {
                action.run();
            }
        });
    }
}
