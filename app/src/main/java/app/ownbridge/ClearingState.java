// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/** How clearing stands, for the pages and the home screen. */
enum ClearingState {
    OFF,
    ON,
    /** The owner has it on, and it cannot work now. So everything rings and shows as its app does it. */
    PAUSED,
    /** The owner has it on, and nobody has been able to look yet whether it works. */
    NOT_KNOWN;

    /**
     * @param may what stands outside the store
     * @param works what was seen in it the last time, or null
     */
    static ClearingState of(boolean may, Boolean works) {
        return !may ? OFF : works == null ? NOT_KNOWN : works ? ON : PAUSED;
    }
}
