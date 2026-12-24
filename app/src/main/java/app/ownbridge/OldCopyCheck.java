// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.Arrays;

/**
 * Tries the old copy alarm of {@link GuardedRecords} for real: it saves a made-up setting, changes it,
 * puts the old copy back and looks whether that is noticed. The owner starts it from the Storage page.
 * It uses a record and a counter of its own, and clears both, so real settings are never touched.
 */
final class OldCopyCheck {
    private static final String RECORD = "old-copy-check";
    private static final String SETTING = "rule";

    private OldCopyCheck() {
    }

    /** Does nothing if all works, and otherwise throws with what did not. */
    static void run(Records records, UpCounter counter) throws StoreException {
        clear(records, counter); // Anything a check that was cut short left behind.
        try {
            GuardedRecords guarded = new GuardedRecords(records, counter, RECORD);
            guarded.put(SETTING, new byte[] {1});
            byte[] old = records.get(RECORD);
            guarded.put(SETTING, new byte[] {2});
            check(Arrays.equals(new byte[] {2}, guarded.get(SETTING)), "the change was not kept");

            records.put(RECORD, old);
            GuardedRecords.Standing older = guarded.standing();
            check(older.state == GuardedRecords.State.OLDER, "an old copy was not noticed");
            guarded.accept(older);
            check(Arrays.equals(new byte[] {1}, guarded.get(SETTING)), "an accepted copy did not open");

            records.remove(RECORD);
            check(guarded.standing().state == GuardedRecords.State.MISSING, "a missing copy was not noticed");
        } finally {
            clear(records, counter);
        }
    }

    private static void clear(Records records, UpCounter counter) throws StoreException {
        records.remove(RECORD);
        counter.clear();
    }

    private static void check(boolean good, String otherwise) throws StoreException {
        if (!good) {
            throw new StoreException(otherwise);
        }
    }
}
