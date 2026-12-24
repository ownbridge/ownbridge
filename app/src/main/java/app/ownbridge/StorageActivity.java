// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Storage page, opened from settings: what state the two locked stores are in, a test of each
 * that writes a record, reads it back and removes it, and a way to erase both and start again.
 *
 * Nothing in OwnBridge keeps anything in the stores yet. This page is how the owner can see they
 * work, before the Guard and email rely on them.
 */
public final class StorageActivity extends LookedActivity {
    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private SettingsRows rows;
    private LinearLayout content;
    private WorkingStore working;
    private PrivateStore owner;

    /** What the page shows, worked out away from the main thread. */
    private static final class Snapshot {
        String workingSummary;
        /** Null if the working store does not open. */
        GuardedRecords.State guardedState;
        PrivateStore.State privateState;
        int privateRecords;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rows = new SettingsRows(this);
        working = LockedStorage.working(this);
        owner = LockedStorage.owner(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.storage_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        content.addView(rows.title(R.string.storage, this::finish));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onStop() {
        owner.lock(); // The private store does not stay open behind the owner's back.
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        background.shutdown();
        super.onDestroy();
    }

    // ---- What is shown --------------------------------------------------------------------

    private void refresh() {
        background.execute(() -> {
            Snapshot found = new Snapshot();
            try {
                RecordFiles.Listing listing = working.records().list();
                found.workingSummary = getString(R.string.working_store_ready,
                        working.whereTheKeyLives(), listing.names.size());
                if (listing.unreadable > 0) {
                    found.workingSummary += " "
                            + getString(R.string.working_store_unreadable, listing.unreadable);
                }
                found.guardedState = working.guarded().state();
            } catch (StoreException broken) {
                found.workingSummary = getString(R.string.working_store_failed,
                        broken.getMessage());
            }
            found.privateState = owner.state();
            found.privateRecords = 0;
            if (found.privateState == PrivateStore.State.OPEN) {
                try {
                    found.privateRecords = owner.records().list().names.size();
                } catch (StoreException closedInTheMeantime) {
                    // The minute ended between asking the state and listing. Shown as zero records.
                }
            }
            main.post(() -> {
                if (!isDestroyed()) {
                    render(found);
                }
            });
        });
    }

    private void render(Snapshot shown) {
        content.removeAllViews();
        content.addView(rows.title(R.string.storage, this::finish));
        content.addView(rows.note(getString(R.string.storage_intro)));

        content.addView(rows.header(R.string.section_storage_working));
        content.addView(rows.action(R.string.working_store, shown.workingSummary,
                this::checkWorking));
        if (shown.guardedState != null) {
            boolean trusted = shown.guardedState == GuardedRecords.State.EMPTY
                    || shown.guardedState == GuardedRecords.State.GOOD;
            content.addView(rows.action(R.string.guarded, getString(guardedText(shown.guardedState)),
                    trusted ? this::tryOldCopy : () -> confirmAccept(shown.guardedState)));
        }

        content.addView(rows.header(R.string.section_storage_private));
        switch (shown.privateState) {
            case NEEDS_SCREEN_LOCK:
                content.addView(rows.action(R.string.private_store,
                        getString(R.string.private_needs_lock),
                        () -> open(new Intent(Settings.ACTION_SECURITY_SETTINGS))));
                break;
            case OFF:
                content.addView(rows.action(R.string.private_turn_on,
                        getString(R.string.private_turn_on_summary), this::turnOnPrivate));
                break;
            case LOCKED:
                content.addView(rows.action(R.string.private_store,
                        getString(R.string.private_locked), this::checkPrivate));
                break;
            case OPEN:
                content.addView(rows.action(R.string.private_store,
                        getString(R.string.private_open, shown.privateRecords),
                        this::checkPrivate));
                content.addView(rows.action(R.string.private_lock_now, "", () -> {
                    owner.lock();
                    refresh();
                }));
                break;
            case BROKEN:
            default:
                content.addView(rows.note(getString(R.string.private_broken)));
                break;
        }

        content.addView(rows.header(R.string.section_storage_erase));
        content.addView(rows.action(R.string.storage_erase,
                getString(R.string.storage_erase_summary), this::confirmErase));
        rows.groupIntoCards(content);
    }

    private static int guardedText(GuardedRecords.State state) {
        switch (state) {
            case EMPTY:
                return R.string.guarded_empty;
            case GOOD:
                return R.string.guarded_good;
            case OLDER:
                return R.string.guarded_older;
            case COUNTER_LOST:
                return R.string.guarded_counter_lost;
            case MISSING:
                return R.string.guarded_missing;
            case DAMAGED:
            default:
                return R.string.guarded_damaged;
        }
    }

    // ---- What the rows do -----------------------------------------------------------------

    private void tryOldCopy() {
        background.execute(() -> {
            try {
                OldCopyCheck.run(working.records(),
                        new KeyStoreCounter("ownbridge.old-copy-check."));
                tell(getString(R.string.old_copy_check_ok));
            } catch (StoreException failed) {
                tell(getString(R.string.storage_check_failed, failed.getMessage()));
            }
            refresh();
        });
    }

    /** Something is wrong with the safety settings, and only the owner can say what to do. */
    private void confirmAccept(GuardedRecords.State state) {
        boolean something = state == GuardedRecords.State.OLDER
                || state == GuardedRecords.State.COUNTER_LOST;
        AlertDialog.Builder question = new AlertDialog.Builder(this)
                .setTitle(R.string.guarded)
                .setMessage(something ? R.string.guarded_accept_message
                        : R.string.guarded_restart_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.guarded_restart,
                        (dialog, which) -> askThenSettle(state, false));
        if (something) {
            question.setPositiveButton(R.string.guarded_accept,
                    (dialog, which) -> askThenSettle(state, true));
        }
        CoveredTaps.guard(question.show());
    }

    private void askThenSettle(GuardedRecords.State shown, boolean use) {
        OwnerCheck.ask(this, R.string.guarded_prompt_title, R.string.guarded_prompt_subtitle,
                () -> settleGuarded(shown, use), this::tell);
    }

    /** Settles only what the owner was shown. If it changed in the meantime, the page shows that. */
    private void settleGuarded(GuardedRecords.State shown, boolean use) {
        background.execute(() -> {
            try {
                GuardedRecords guarded = working.guarded();
                if (guarded.state() == shown) {
                    if (use) {
                        guarded.accept();
                    } else {
                        guarded.startAgain();
                    }
                }
            } catch (StoreException failed) {
                tell(getString(R.string.storage_check_failed, failed.getMessage()));
            }
            refresh();
        });
    }

    private void checkWorking() {
        background.execute(() -> {
            try {
                roundTrip(working.records());
                tell(getString(R.string.storage_check_ok));
            } catch (StoreException failed) {
                tell(getString(R.string.storage_check_failed, failed.getMessage()));
            }
            refresh();
        });
    }

    private void turnOnPrivate() {
        owner.turnOn(this, new PrivateStore.Asked() {
            @Override
            public void opened() {
                tell(getString(R.string.private_turned_on));
                refresh();
            }

            @Override
            public void stopped(String why) {
                tell(getString(R.string.private_stopped, why));
                refresh();
            }
        });
    }

    private void checkPrivate() {
        owner.unlock(this, new PrivateStore.Asked() {
            @Override
            public void opened() {
                background.execute(() -> {
                    try {
                        roundTrip(owner.records());
                        tell(getString(R.string.storage_check_ok));
                    } catch (StoreException failed) {
                        tell(getString(R.string.storage_check_failed, failed.getMessage()));
                    }
                    refresh();
                });
            }

            @Override
            public void stopped(String why) {
                tell(getString(R.string.private_stopped, why));
                refresh();
            }
        });
    }

    private void confirmErase() {
        CoveredTaps.guard(new AlertDialog.Builder(this)
                .setTitle(R.string.storage_erase_title)
                .setMessage(R.string.storage_erase_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.storage_erase_button, (dialog, which) -> erase())
                .show());
    }

    private void erase() {
        background.execute(() -> {
            try {
                working.erase();
                owner.erase();
                tell(getString(R.string.storage_erased));
            } catch (StoreException failed) {
                tell(getString(R.string.storage_check_failed, failed.getMessage()));
            }
            refresh();
        });
    }

    /** Writes a record, reads it back, checks it is the same, removes it. */
    private static void roundTrip(Records records) throws StoreException {
        byte[] probe = new byte[16];
        new SecureRandom().nextBytes(probe);
        records.put("storage-check", probe);
        byte[] back = records.get("storage-check");
        records.remove("storage-check");
        if (back == null || !Arrays.equals(probe, back)) {
            throw new StoreException("What was read back is not what was written");
        }
    }

    private void tell(String words) {
        main.post(() -> {
            if (!isDestroyed()) {
                Toast.makeText(this, words, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }
}
