// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The open models: which are on the phone, how the others get here, and why one did not. */
public final class DownloadsActivity extends Page {
    private static final int LOOK_EVERY_MS = 1000;
    /** Speed is taken over a few looks, or it would jump up and down. */
    private static final int SPEED_LOOKS = 5;
    // From the page of the model, read on 28 December 2026. It gives only the first part of the hash, so the phone
    // asks Hugging Face for the whole of it, and it must begin like this.
    private static final String QWEN = "https://huggingface.co/litert-community/Qwen3.5-4B/blob/main/"
            + "Qwen3.5-4B_mixed_int4_gpu_composite_v0190.litertlm";
    private static final long QWEN_BYTES = 2_712_846_336L;
    private static final String QWEN_HASH_BEGINS = "fd3e26a6";

    /** One model on the page. */
    private final class Row {
        final Models.Model model;
        final TextView state;
        final Button go;
        final Button mobile;
        final TextView log;
        final long[] had = new long[SPEED_LOOKS];
        final long[] at = new long[SPEED_LOOKS];
        int looks;

        Row(Models.Model model) {
            this.model = model;
            words(model.title(), 18);
            state = words("", 15);
            go = button("Start", this::startOrPause);
            mobile = button("Use mobile data this time", this::askMobile);
            button(isOwn(model) ? "Delete, and take it off the list" : "Delete", this::askDelete);
            log = words("", 12);
            button("Copy what happened", () -> ResultsActivity.copy(DownloadsActivity.this,
                    model.title() + "\n" + state.getText() + "\n" + downloads.log(model)));
        }

        private void startOrPause() {
            if (downloads.isWanted(model)) {
                downloads.pause(model);
            } else {
                askToNotify();
                downloads.start(model, false);
            }
            look();
        }

        private void askMobile() {
            ask("Use mobile data?", Fetch.gigabytes(model.bytes() - files.have(model)) + " would come in over any connection, "
                    + "also mobile data. This is for this one download.", "Use it", () -> {
                askToNotify();
                downloads.start(model, true);
                look();
            });
        }

        private void askDelete() {
            ask("Delete " + model.title() + "?", "It would have to be fetched again.", "Delete", () -> {
                downloads.delete(model);
                if (isOwn(model)) {
                    try {
                        material.removeOwnModel(model);
                    } catch (IOException failed) {
                        said.setText("It could not be taken off the list: " + failed.getMessage());
                        return;
                    }
                    recreate();
                } else {
                    look();
                }
            });
        }

        private void look() {
            downloads.noticeLost(model);
            Downloads.State now = downloads.state(model);
            long have = files.have(model);
            int place = looks++ % SPEED_LOOKS;
            long before = had[place];
            long since = at[place];
            had[place] = have;
            at[place] = SystemClock.elapsedRealtime();
            String done = Fetch.gigabytes(have) + " of " + Fetch.gigabytes(model.bytes()) + ", " + downloads.percent(model) + "%";
            state.setText(switch (now) {
                case READY -> "Ready";
                case CHECKING -> "Checking that the file is right";
                case RUNNING -> "Downloading. " + done + (since == 0 ? ""
                        : String.format(java.util.Locale.ROOT, ", %.1f MB a second", Math.max(0, have - before) / 1000.0
                        / Math.max(1, at[place] - since)));
                case WAITING -> waiting() + " " + done;
                case FAILED -> "Failed. " + downloads.why(model) + " " + done;
                case PAUSED -> "Paused. " + done;
                case NONE -> "Not on the phone";
            });
            boolean wanted = downloads.isWanted(model);
            boolean ready = now == Downloads.State.READY;
            go.setText(wanted ? "Pause" : have > 0 ? "Carry on" : "Start");
            go.setEnabled(!ready);
            mobile.setEnabled(!ready && !(wanted && downloads.mayUseMobileData(model)));
            log.setText(downloads.log(model));
        }

        private String waiting() {
            if (!Door.isOnline(DownloadsActivity.this)) {
                return "Waiting for a connection.";
            }
            return Door.isMetered(DownloadsActivity.this) && !downloads.mayUseMobileData(model)
                    ? "Waiting for wifi. The phone is on mobile data, or on wifi that Android counts as paid."
                    : "Waiting for Android to start it.";
        }
    }

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final List<Row> rows = new ArrayList<>();
    private Downloads downloads;
    private ModelFiles files;
    private TextView said;
    private EditText link;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        downloads = new Downloads(this);
        files = new ModelFiles(this);
        words("Downloads", 22);
        words("Open models that run on this phone. A download goes on when you leave this page or the screen is off.", 14);
        List<Models.Model> models = material.models();
        for (Models.Model model : models) {
            if (model.kind() == Models.Kind.OPEN) {
                rows.add(new Row(model));
            }
        }
        words("Add a model", 18);
        words("Paste a link to a model on huggingface.co, to a file that ends in .litertlm. It may still fail to run on "
                + "this phone. The hash shows that it came in whole, not that its maker can be trusted.", 14);
        if (models.stream().noneMatch(model -> model.sha256().startsWith(QWEN_HASH_BEGINS))) {
            button("Look up Qwen3.5 4B", () -> find(QWEN));
        }
        link = field("Paste a link here", false);
        button("Look up", () -> find(link.getText().toString()));
        said = words("", 15);
        words("Tidy up", 18);
        button("Delete all open models", () -> ask("Delete all open models?", "They would have to be fetched again.", "Delete", () -> {
            rows.forEach(row -> downloads.delete(row.model));
            said.setText("Freed " + Fetch.gigabytes(files.deleteAll()) + " more.");
        }));
    }

    @Override
    protected void onResume() {
        super.onResume();
        lookAtAll();
    }

    @Override
    protected void onPause() {
        clock.removeCallbacksAndMessages(null);
        super.onPause();
    }

    private void lookAtAll() {
        rows.forEach(Row::look);
        clock.postDelayed(this::lookAtAll, LOOK_EVERY_MS);
    }

    private static boolean isOwn(Models.Model model) {
        return model.id().startsWith("own-");
    }

    /** Without it a download works too, but nothing shows how far it is. */
    private void askToNotify() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    // ---- Adding a model --------------------------------------------------------------------

    private void find(String text) {
        Finder.Link asked;
        try {
            asked = Finder.read(text);
        } catch (IllegalArgumentException wrong) {
            said.setText(wrong.getMessage());
            return;
        }
        said.setText("Asking Hugging Face…");
        WORK.execute(() -> {
            try {
                List<Models.Model> found = Finder.look(asked);
                if (text.equals(QWEN) && !isExpectedQwen(found.get(0))) {
                    onScreen(() -> said.setText("Hugging Face now has another Qwen file than the one we looked up, so it was not added."));
                    return;
                }
                onScreen(() -> choose(found));
            } catch (IOException failed) {
                onScreen(() -> said.setText(Fetch.words(failed)));
            }
        });
    }

    static boolean isExpectedQwen(Models.Model model) {
        return model.bytes() == QWEN_BYTES && model.sha256().startsWith(QWEN_HASH_BEGINS);
    }

    private void choose(List<Models.Model> found) {
        said.setText("");
        if (found.size() == 1) {
            confirm(found.get(0));
            return;
        }
        String[] titles = found.stream().map(Models.Model::title).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle("Which file?").setItems(titles, (dialog, which) -> confirm(found.get(which)))
                .setNegativeButton("Cancel", null).show();
    }

    private void confirm(Models.Model model) {
        ask("Add this model?", model.title() + "\n\nFrom " + model.name() + "\n\nSHA-256 " + model.sha256()
                + "\n\nIt is put on the list. The download starts when you press Start.", "Add", () -> {
            try {
                if (material.addOwnModel(model)) {
                    recreate();
                } else {
                    said.setText("That one is on the list already.");
                }
            } catch (IOException failed) {
                said.setText("It could not be saved: " + failed.getMessage());
            }
        });
    }
}
