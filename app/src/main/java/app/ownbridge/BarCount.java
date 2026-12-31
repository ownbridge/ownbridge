// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.os.Handler;
import android.os.Looper;

/**
 * Keeps the number on the Summary's icon in the bar up to date while the owner is at home: how many lines have
 * something new. It only shows what {@link GuardianLog#summaryCount} knows already, and never has the store opened for
 * it. If nobody knows, there is no number. The word above the pinned apps then says that it is not known.
 */
final class BarCount {
    private static final long LOOK_AGAIN_MS = 1_000;

    private final FloatingBar bar;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable lookAgain = this::show;

    BarCount(FloatingBar bar) {
        this.bar = bar;
    }

    /** Looks now, and again until {@link #stop}. */
    void show() {
        main.removeCallbacks(lookAgain);
        bar.setCount(Drawer.SUMMARY.name(), GuardianLog.summaryCount().waiting);
        main.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    void stop() {
        main.removeCallbacks(lookAgain);
    }
}
