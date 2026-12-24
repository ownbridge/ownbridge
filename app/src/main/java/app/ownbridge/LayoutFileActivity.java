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
import android.text.format.DateUtils;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.time.LocalDate;

/**
 * The Layout file page, opened from settings: saves the layout and settings to a file. Android's own
 * screen asks where, so this needs no permission, and the owner's cloud drive does its own sending.
 */
public final class LayoutFileActivity extends LookedActivity {
    static final int SAVE_REQUEST = 4201;

    /** A cloud drive that has not answered by now may never do so. */
    private static final long WAITS_MS = 60_000;

    /** The save that is under way, or null. One at a time. */
    static Object saving;
    /** The page the owner sees now. It may be a newer one than the page that asked, if it was turned. */
    private static WeakReference<LayoutFileActivity> showing = new WeakReference<>(null);
    /** What came of the last save since the app started, or empty. */
    static String outcome = "";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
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
        String now = saving != null ? getString(R.string.layout_saving)
                : outcome.isEmpty() ? getString(R.string.layout_save_summary) : outcome;
        content.addView(rows.action(R.string.layout_save, now, this::askWhere));
        content.addView(rows.note(getString(R.string.layout_file_warning)));
        content.addView(rows.header(R.string.section_layout_load));
        content.addView(rows.comingLater(R.string.layout_load, R.string.layout_load_summary));
        rows.groupIntoCards(content);
    }

    /** Android's own screen lets the owner choose the place and the name. */
    @SuppressWarnings("deprecation")
    private void askWhere() {
        if (saving != null) {
            return; // The row says so.
        }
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

    /**
     * Saves on a thread of its own. The place may belong to a cloud drive that never answers, and that
     * must not hold up the next save, or the page.
     */
    private void save(Uri where) {
        Context app = getApplicationContext();
        String saved = LocalDate.now() + ", OwnBridge " + versionName();
        Object mine = new Object();
        saving = mine;
        render();
        new Thread(() -> {
            String words;
            try {
                words = saveTo(app, where, saved);
            } catch (IOException | LayoutFile.Refused | RuntimeException failed) {
                words = app.getString(R.string.layout_save_failed);
            }
            String told = words;
            MAIN.post(() -> tell(app, mine, told));
        }, "save layout file").start();
        MAIN.postDelayed(() -> tell(app, mine, app.getString(R.string.layout_save_no_answer)), WAITS_MS);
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
        LayoutSaver.ReadBack found = saver.readBack(where, bytes);
        if (found == LayoutSaver.ReadBack.DIFFERENT) {
            return context.getString(R.string.layout_saved_differs);
        }
        String words = context.getString(found == LayoutSaver.ReadBack.SAME ? R.string.layout_saved
                : R.string.layout_saved_unchecked) + " " + context.getString(R.string.layout_saved_holds,
                file.widgets.size(), file.icons.size(), file.pinned.size(), file.tabs.size());
        int leftOut = all.leftOut + file.skipped;
        return leftOut == 0 ? words
                : words + " " + context.getString(R.string.layout_saved_left_out, leftOut);
    }

    /** The first word on a save counts. It is said also when the page is closed or was turned. */
    private static void tell(Context app, Object save, String words) {
        if (saving != save) {
            return;
        }
        saving = null;
        outcome = DateUtils.formatDateTime(app, System.currentTimeMillis(), DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH) + ": " + words;
        LayoutFileActivity page = showing.get();
        if (page != null && !page.isDestroyed()) {
            page.render();
        }
        Toast.makeText(app, words, Toast.LENGTH_LONG).show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException impossible) {
            return ""; // An app can always read its own version.
        }
    }
}
