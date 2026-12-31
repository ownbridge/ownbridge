// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Which parts of the Summary the owner folded. It stays so until the owner changes it, but for the reminders: those
 * open by themselves when one comes. Outside the locked store, as it says nothing about anybody. For any thread.
 */
final class SummaryFolds {
    private SummaryFolds() {
    }

    static boolean isFolded(Context context, SummaryLines.Part part) {
        return saved(context).getBoolean(part.name(), part == SummaryLines.Part.SEEN);
    }

    static void set(Context context, SummaryLines.Part part, boolean folded) {
        if (isFolded(context, part) != folded) {
            saved(context).edit().putBoolean(part.name(), folded).apply();
        }
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences("summary.folded", Context.MODE_PRIVATE);
    }
}
