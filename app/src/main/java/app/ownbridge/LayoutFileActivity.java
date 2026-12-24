// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Layout file page, opened from settings: saves the layout and settings to a file. Android's own
 * screen asks where, so this needs no permission, and the owner's cloud drive does its own sending.
 */
public final class LayoutFileActivity extends LookedActivity {
    static final int SAVE_REQUEST = 4201;

    // One for the app, and never shut down, so a save is finished also if the page is closed or turned.
    private static final ExecutorService BACKGROUND = Executors.newSingleThreadExecutor();
    /** The page the owner sees now. It may be a newer one than the page that asked, if it was turned. */
    private static WeakReference<LayoutFileActivity> showing = new WeakReference<>(null);
    /** What came of the last save since the app started, or empty. */
    private static String outcome = "";

    private final Handler main = new Handler(Looper.getMainLooper());
    private SettingsRows rows;
    private LinearLayout content;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rows = new SettingsRows(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.layout_file_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        showing = new WeakReference<>(this);
        render();
    }

    private void render() {
        content.removeAllViews();
        content.addView(rows.title(R.string.layout_file, this::finish));
        content.addView(rows.note(getString(R.string.layout_file_intro)));
        content.addView(rows.header(R.string.section_layout_save));
        content.addView(rows.action(R.string.layout_save, outcome.isEmpty()
                ? getString(R.string.layout_save_summary) : outcome, this::askWhere));
        content.addView(rows.note(getString(R.string.layout_file_warning)));
        content.addView(rows.header(R.string.section_layout_load));
        content.addView(rows.comingLater(R.string.layout_load, R.string.layout_load_summary));
        rows.groupIntoCards(content);
    }

    /** Android's own screen lets the owner choose the place and the name. */
    @SuppressWarnings("deprecation")
    private void askWhere() {
        Intent ask = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "OwnBridge layout " + LocalDate.now() + ".txt");
        try {
            startActivityForResult(ask, SAVE_REQUEST);
        } catch (ActivityNotFoundException noFiles) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != SAVE_REQUEST) {
            super.onActivityResult(request, result, data);
        } else if (result == RESULT_OK && data != null && data.getData() != null) {
            save(data.getData());
        }
    }

    private void save(Uri where) {
        Context app = getApplicationContext();
        String saved = LocalDate.now() + ", OwnBridge " + versionName();
        BACKGROUND.execute(() -> {
            String words;
            try {
                words = saveTo(app, where, saved);
            } catch (IOException | LayoutFile.Refused | RuntimeException failed) {
                words = app.getString(R.string.layout_save_failed);
            }
            String told = words;
            main.post(() -> tell(told));
        });
    }

    /** Saves, and says in words what is in the file. */
    private static String saveTo(Context context, Uri where, String saved)
            throws IOException, LayoutFile.Refused {
        LayoutSaver saver = new LayoutSaver(context);
        LayoutSaver.Gathered all = saver.gather(saved);
        byte[] bytes = all.file.format();
        // Read as a stranger's file would be, so that what a load would leave out is known now.
        LayoutFile file = LayoutFile.parse(bytes);
        saver.write(where, bytes);
        int leftOut = all.leftOut + file.skipped;
        String words = context.getString(R.string.layout_saved, file.widgets.size(), file.icons.size(),
                file.pinned.size(), file.tabs.size());
        return leftOut == 0 ? words
                : words + " " + context.getString(R.string.layout_saved_left_out, leftOut);
    }

    /** On the page now showing, which may not be this one. */
    private static void tell(String words) {
        outcome = words;
        LayoutFileActivity page = showing.get();
        if (page != null && !page.isDestroyed()) {
            page.render();
            Toast.makeText(page, words, Toast.LENGTH_LONG).show();
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException impossible) {
            return ""; // An app can always read its own version.
        }
    }
}
