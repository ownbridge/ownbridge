// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The few things about the Guardian's log that are written down outside the locked store, because they must
 * be known also when that store does not open or was erased. Nobody's words and no names, so they are not locked.
 */
final class LogNotes {
    private static final String SAVED = "guardian";
    private static final String STARTED = "log.started";
    private static final String ERASED_AT = "log.erased.at";
    private static final String SUMMARY_ERASED_AT = "summary.erased.at";
    /** The owner started the store again because it did not open. The Guardian's rules went with it. */
    private static final String RULES_LOST = "log.choices.lost";

    private LogNotes() {
    }

    /** Whether there ever was a log. Looking for one would otherwise make the store and its key. */
    static boolean wasStarted(Context context) {
        return saved(context).getBoolean(STARTED, false);
    }

    static void started(Context context) {
        saved(context).edit().putBoolean(STARTED, true).commit();
    }

    /** There is no log any more. Whether its rules were lost stays as it is. */
    static void notStarted(Context context) {
        saved(context).edit().putBoolean(STARTED, false).commit();
    }

    /** There is no log any more, and no rules that anybody misses. */
    static void nothingLeft(Context context) {
        saved(context).edit().putBoolean(STARTED, false).putBoolean(RULES_LOST, false).commit();
    }

    static boolean rulesWereLost(Context context) {
        return saved(context).getBoolean(RULES_LOST, false);
    }

    /** @return whether the phone really wrote it down */
    static boolean rulesAreLost(Context context, boolean lost) {
        return saved(context).edit().putBoolean(RULES_LOST, lost).commit();
    }

    /** The owner settled it. If this is not written down in time, it is found out again. */
    static void rulesAreSettled(Context context) {
        saved(context).edit().putBoolean(RULES_LOST, false).apply();
    }

    static void rememberErased(Context context) throws StoreException {
        if (!saved(context).edit().putLong(ERASED_AT, System.currentTimeMillis()).commit()) {
            throw new StoreException("It is erased, but what still shows on the phone may come back into the log");
        }
    }

    /** Only the Summary was erased, and the log was not. */
    static void rememberSummaryErased(Context context) throws StoreException {
        if (!saved(context).edit().putLong(SUMMARY_ERASED_AT, System.currentTimeMillis()).commit()) {
            throw new StoreException("It is erased, but what still shows on the phone may come back into the Summary");
        }
    }

    /** Nothing sent before this goes into the Summary. Erasing the log erases the Summary too. */
    static long summaryErasedAt(Context context, long now) {
        return Math.max(erasedAt(context, now), timeOf(SUMMARY_ERASED_AT, context, now));
    }

    /** Nothing sent before this goes into the log. A time that is still to come is from a wrong clock. */
    static long erasedAt(Context context, long now) {
        return timeOf(ERASED_AT, context, now);
    }

    /**
     * When that was, or 0. A time that is still to come is forgotten and not only passed over. Otherwise it would
     * count after all once that time has come, and what came in meanwhile would go.
     */
    private static long timeOf(String name, Context context, long now) {
        long at = saved(context).getLong(name, 0);
        if (at <= now) {
            return at;
        }
        if (now >= ShadowLog.CLOCK_IS_RIGHT) { // Or it is this clock that is wrong.
            saved(context).edit().remove(name).apply();
        }
        return 0;
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences(SAVED, Context.MODE_PRIVATE);
    }
}
