// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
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
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.time.LocalDate;

/**
 * The Layout file page, opened from settings: saves the layout and settings to a file, loads them from
 * one, and undoes the last load. Android's own screens ask where the file is, so this needs no
 * permission, and the owner's cloud drive does its own sending.
 *
 * <p>Loading goes in two steps: the file is read and the page says what it would do, and only then can
 * the owner say yes. The home screen puts the layout in place ({@link LayoutSwap}).
 */
public final class LayoutFileActivity extends LookedActivity {
    static final int SAVE_REQUEST = 4201;
    static final int LOAD_REQUEST = 4202;

    /** A cloud drive that has not answered by now may never do so. */
    private static final long WAITS_MS = 60_000;

    /** The save that is under way, or null. One at a time. */
    static Object saving;
    /** The page the owner sees now. It may be a newer one than the page that asked, if it was turned. */
    private static WeakReference<LayoutFileActivity> showing = new WeakReference<>(null);
    /** What came of the last save since the app started, or empty. */
    static String outcome = "";
    /** The read that is under way, or null. */
    static Object reading;
    /** The file that was read and waits for the owner's yes, or null. */
    static LayoutLoader.Preview preview;
    /** Why the last file was not loaded, or empty. */
    static String loadOutcome = "";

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
        if (preview == null) {
            String load = reading != null ? getString(R.string.layout_reading)
                    : loadOutcome.isEmpty() ? getString(R.string.layout_load_summary) : loadOutcome;
            content.addView(rows.action(R.string.layout_load, load, this::askWhich));
        } else {
            addPreview();
        }
        LayoutSwap swap = new LayoutSwap(this);
        if (swap.canUndo()) {
            content.addView(rows.action(R.string.layout_undo, getString(R.string.layout_undo_summary,
                    momentOf(this, swap.loadedAt())), this::askUndo));
        }
        rows.groupIntoCards(content);
    }

    /** What the file would do, as plain text, and then the question. */
    private void addPreview() {
        content.addView(rows.note(preview.words));
        content.addView(rows.note(getString(R.string.layout_load_warning)));
        View yes = rows.action(R.string.layout_load_yes, getString(R.string.layout_load_yes_summary),
                this::load);
        yes.setId(R.id.layout_load_yes);
        CoveredTaps.guard(yes);
        content.addView(yes);
        content.addView(rows.action(R.string.layout_load_no, "", () -> {
            preview = null;
            render();
        }));
    }

    /** Android's own screen lets the owner choose the place and the name. */
    private void askWhere() {
        if (saving != null) {
            return; // The row says so.
        }
        Intent ask = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "OwnBridge layout " + LocalDate.now() + ".txt");
        askAndroid(ask, SAVE_REQUEST);
    }

    /** Any kind of file can be chosen, because some cloud drives forget that this one is text. */
    private void askWhich() {
        if (reading != null) {
            return; // The row says so.
        }
        askAndroid(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), LOAD_REQUEST);
    }

    @SuppressWarnings("deprecation")
    private void askAndroid(Intent ask, int request) {
        try {
            startActivityForResult(ask, request);
        } catch (ActivityNotFoundException noFiles) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        boolean chosen = result == RESULT_OK && data != null && data.getData() != null;
        if (request != SAVE_REQUEST && request != LOAD_REQUEST) {
            super.onActivityResult(request, result, data);
        } else if (chosen && request == SAVE_REQUEST) {
            save(data.getData());
        } else if (chosen) {
            read(data.getData());
        }
    }

    // ---- Loading -------------------------------------------------------------------------

    /** Reads on a thread of its own, for the same reason as {@link #save}. It changes nothing yet. */
    private void read(Uri where) {
        Context app = getApplicationContext();
        Object mine = new Object();
        reading = mine;
        preview = null;
        render();
        new Thread(() -> {
            LayoutLoader.Preview found = null;
            String words = "";
            try {
                found = new LayoutLoader(app).read(where);
            } catch (LayoutFile.Refused refused) {
                words = app.getString(whyRefused(refused.fault));
            } catch (IOException | RuntimeException failed) {
                words = app.getString(R.string.layout_read_failed);
            }
            LayoutLoader.Preview read = found;
            String told = words;
            MAIN.post(() -> hasRead(mine, read, told));
        }, "read layout file").start();
        MAIN.postDelayed(() -> hasRead(mine, null, app.getString(R.string.layout_read_no_answer)), WAITS_MS);
    }

    private static int whyRefused(LayoutFile.Fault fault) {
        switch (fault) {
            case NEWER:
                return R.string.layout_refused_newer;
            case DAMAGED:
                return R.string.layout_refused_damaged;
            default:
                return R.string.layout_refused_not_ours; // Also one that is far too big.
        }
    }

    /** The first word on a read counts. */
    private static void hasRead(Object read, LayoutLoader.Preview found, String words) {
        if (reading != read) {
            return;
        }
        reading = null;
        preview = found;
        loadOutcome = words;
        renderShowing();
    }

    private void load() {
        LayoutLoader.Preview chosen = preview;
        if (chosen == null) {
            return; // A second tap on a row that is on its way out.
        }
        preview = null;
        boolean written;
        try {
            written = new LayoutLoader(this).load(chosen.file, System.currentTimeMillis());
        } catch (RuntimeException failed) {
            written = false; // Nothing was written down, so nothing changes.
        }
        goHomeIf(written);
    }

    private void askUndo() {
        CoveredTaps.guard(new AlertDialog.Builder(this)
                .setTitle(R.string.layout_undo)
                .setMessage(R.string.layout_undo_question)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.layout_undo_yes,
                        (dialog, which) -> goHomeIf(new LayoutSwap(this).undo()))
                .show());
    }

    /** The home screen makes the change, and says so. */
    private void goHomeIf(boolean written) {
        loadOutcome = written ? "" : getString(R.string.layout_load_failed);
        if (written) {
            startActivity(new Intent(this, HomeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        }
        render();
    }

    /** A file that was read and not used is forgotten with the page. Turning the phone keeps it. */
    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            preview = null;
            reading = null;
            loadOutcome = "";
        }
        super.onDestroy();
    }

    // ---- Saving --------------------------------------------------------------------------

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
        outcome = momentOf(app, System.currentTimeMillis()) + ": " + words;
        renderShowing();
        Toast.makeText(app, words, Toast.LENGTH_LONG).show();
    }

    private static void renderShowing() {
        LayoutFileActivity page = showing.get();
        if (page != null && !page.isDestroyed()) {
            page.render();
        }
    }

    private static String momentOf(Context context, long time) {
        return DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException impossible) {
            return ""; // An app can always read its own version.
        }
    }
}
