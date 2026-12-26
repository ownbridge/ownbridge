// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/** When the test with a sleeping phone goes off. Plain Java, so it is tested on a computer. */
final class SleepRule {
    static final long DARK_FOR_MS = 30 * 60_000L;
    /** The screen is on, or nobody saw it go off. */
    static final long NOT_DARK = -1;

    private SleepRule() {
    }

    /** Both times are on the clock that also runs while the phone sleeps. */
    static boolean isTime(boolean screenOn, long darkSince, long now) {
        return !screenOn && darkSince != NOT_DARK && now - darkSince >= DARK_FOR_MS;
    }
}
