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

import java.lang.ref.WeakReference;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Storage page, opened from settings: what state the two locked stores are in, a test of each
 * that writes a record, reads it back and removes it, and a way to erase both and start again. If only the
 * working store does not open, that one can be started again by itself.
 *
 * The Guardian's log is in the working store. Nothing is kept in the private store yet. This page is
 * how the owner can see that both work, before email relies on them.
 */
public final class StorageActivity extends LookedActivity {
    // One for the app, and never shut down. What the owner decided is finished also if the page is
    // closed or turned meanwhile, and nothing is handed to a thread that is gone.
    private static final ExecutorService BACKGROUND = Executors.newSingleThreadExecutor();

    /** The page the owner sees now. It may be a newer one than the page that asked, if it was turned. */
    private static WeakReference<StorageActivity> showing = new WeakReference<>(null);

    private final Handler main = new Handler(Looper.getMainLooper());

    private SettingsRows rows;
    private LinearLayout content;
    private WorkingStore working;
    private PrivateStore owner;
    /** Whether the page is in sight. */
    private boolean inSight;

    /** What the page shows, worked out away from the main thread. */
    private static final class Snapshot {
        String workingSummary;
        StoreTrouble trouble = StoreTrouble.NONE;
        /** Null if the working store does not open. */
        GuardedRecords.Standing guarded;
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
        showing = new WeakReference<>(this);
        inSight = true;
        refresh();
    }

    @Override
    protected void onStop() {
        inSight = false;
        owner.lock(); // The private store does not stay open behind the owner's back.
        super.onStop();
    }

    // ---- What is shown --------------------------------------------------------------------

    private void refresh() {
        BACKGROUND.execute(() -> {
            Snapshot found = new Snapshot();
            try {
                RecordFiles.Listing listing = working.records().list();
                found.workingSummary = getString(R.string.working_store_ready,
                        working.whereTheKeyLives(), listing.names.size());
                if (listing.unreadable > 0) {
                    found.workingSummary += " "
                            + getString(R.string.working_store_unreadable, listing.unreadable);
                }
                try {
                    found.guarded = working.guarded().standing();
                } catch (StoreException noCounter) {
                    // The store itself opens, so only the line about the safety settings stays away.
                    found.workingSummary += " " + noCounter.getMessage();
                }
            } catch (StoreException broken) {
                found.workingSummary = getString(R.string.working_store_failed,
                        broken.getMessage());
                found.trouble = working.trouble();
            }
            StoreWatch.look(this); // So that the home screen says the same.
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

        content.addView(rows.header(R.string.section_storage_working, this::openHelp));
        content.addView(rows.action(R.string.working_store, workingWords(shown), this::checkWorking));
        if (shown.trouble != StoreTrouble.NONE) {
            content.addView(rows.action(R.string.store_again, getString(R.string.store_again_summary),
                    () -> confirmStartAgain(shown.trouble)));
        }
        if (shown.guarded != null) {
            content.addView(rows.action(R.string.guarded,
                    getString(guardedText(shown.guarded.state)), shown.guarded.trusted()
                            ? this::tryOldCopy : () -> confirmAccept(shown.guarded)));
        }

        content.addView(rows.header(R.string.section_storage_private, this::openHelp));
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
            case NOT_SURE:
                content.addView(rows.action(R.string.private_store,
                        getString(R.string.private_not_sure), this::refresh));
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

    private String workingWords(Snapshot shown) {
        switch (shown.trouble) {
            case GONE:
                return getString(R.string.working_store_gone);
            case NOT_SURE:
                return shown.workingSummary + "\n" + getString(R.string.working_store_not_sure);
            case NONE:
            default:
                return shown.workingSummary;
        }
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
        BACKGROUND.execute(() -> {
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
    private void confirmAccept(GuardedRecords.Standing shown) {
        boolean something = shown.state == GuardedRecords.State.OLDER
                || shown.state == GuardedRecords.State.COUNTER_LOST;
        AlertDialog.Builder question = new AlertDialog.Builder(this)
                .setTitle(R.string.guarded)
                .setMessage(something ? R.string.guarded_accept_message
                        : R.string.guarded_restart_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.guarded_restart,
                        (dialog, which) -> askThenSettle(shown, false));
        if (something) {
            question.setPositiveButton(R.string.guarded_accept,
                    (dialog, which) -> askThenSettle(shown, true));
        }
        CoveredTaps.guard(question.show());
    }

    private void askThenSettle(GuardedRecords.Standing shown, boolean use) {
        OwnerCheck.ask(this, R.string.guarded_prompt_title, R.string.guarded_prompt_subtitle,
                () -> settleGuarded(shown, use), this::tell);
    }

    /** Settles only what the owner was shown. If it changed in the meantime, the page shows that. */
    private void settleGuarded(GuardedRecords.Standing shown, boolean use) {
        BACKGROUND.execute(() -> {
            try {
                GuardedRecords guarded = working.guarded();
                boolean done = use ? guarded.accept(shown) : guarded.startAgain(shown);
                showOutcome(!done ? getString(R.string.guarded_changed)
                        : use ? null : getString(R.string.guarded_restarted));
            } catch (StoreException failed) {
                showOutcome(getString(R.string.storage_check_failed, failed.getMessage()));
            } finally {
                GuardianLog.rulesWereSettled(); // Its rules are among these settings.
            }
        });
    }

    /** Says what came of the owner's decision, if there is something to say, on the page now showing. */
    private void showOutcome(String words) {
        main.post(() -> {
            StorageActivity page = showing.get();
            if (page != null && !page.isDestroyed()) {
                if (words != null) {
                    page.tell(words);
                }
                page.refresh();
            }
        });
    }

    /** Only for a store that does not open. The private store is left as it is. */
    private void confirmStartAgain(StoreTrouble trouble) {
        CoveredTaps.guard(new AlertDialog.Builder(this)
                .setTitle(R.string.store_again_title)
                .setMessage(trouble == StoreTrouble.GONE
                        ? R.string.store_again_message : R.string.store_again_not_sure_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.store_again_button, (dialog, which) ->
                        OwnerCheck.ask(this, R.string.store_again_title,
                                R.string.guarded_prompt_subtitle, this::startAgain, this::tell))
                .show());
    }

    private void startAgain() {
        BACKGROUND.execute(() -> {
            try {
                showOutcome(getString(GuardianLog.startStoreAgain(this)
                        ? R.string.store_again_done : R.string.store_again_not_needed));
            } catch (StoreException failed) {
                showOutcome(getString(R.string.storage_check_failed, failed.getMessage()));
            }
            StoreWatch.look(this); // Also if this page is gone by now.
        });
    }

    private void checkWorking() {
        BACKGROUND.execute(() -> {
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
        owner.turnOn(this, BACKGROUND, new PrivateStore.Asked() {
            @Override
            public boolean stillThere() {
                return inSight;
            }

            @Override
            public void tooLate() {
                showOutcome(null); // The page may have been turned, and the new one must show how it is.
            }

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
        owner.unlock(this, BACKGROUND, new PrivateStore.Asked() {
            @Override
            public boolean stillThere() {
                return inSight;
            }

            @Override
            public void tooLate() {
                showOutcome(null); // The page may have been turned, and the new one must show how it is.
            }

            @Override
            public void opened() {
                BACKGROUND.execute(() -> {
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
                .setPositiveButton(R.string.storage_erase_button, (dialog, which) ->
                        OwnerCheck.ask(this, R.string.storage_erase_title,
                                R.string.guarded_prompt_subtitle, this::erase, this::tell))
                .show());
    }

    private void erase() {
        BACKGROUND.execute(() -> {
            // Each on its own, so that trouble with one store does not keep the other.
            StoreException trouble = null;
            try {
                GuardianLog.whileStill(this, working::erase);
            } catch (StoreException failed) {
                trouble = failed;
            }
            try {
                owner.erase();
            } catch (StoreException failed) {
                trouble = trouble == null ? failed : trouble;
            }
            showOutcome(trouble == null ? getString(R.string.storage_erased)
                    : getString(R.string.storage_check_failed, trouble.getMessage()));
            StoreWatch.look(this); // Also if this page is gone by now.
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

    /** For the tests on the virtual phone: does this once all that was asked before is done. */
    static void afterwards(Runnable work) {
        BACKGROUND.execute(work);
    }

    private void openHelp() {
        HelpActivity.open(this, HelpActivity.Subject.STORES);
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }
}
