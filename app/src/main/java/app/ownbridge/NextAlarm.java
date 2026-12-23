// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.concurrent.TimeUnit;

/** Plain Java, so it can be tested on a computer. */
final class NextAlarm {
    private NextAlarm() {
    }

    /** A time alone is only clear for the next 24 hours. Later than that, the day is said too. */
    static boolean needsDay(long now, long alarm) {
        return alarm - now >= TimeUnit.HOURS.toMillis(24);
    }
}
