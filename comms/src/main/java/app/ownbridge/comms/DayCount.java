// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.comms;

/** How many slips went out today, so a fault cannot run up a bill. Plain Java. */
final class DayCount {
    /** Each slip costs a small part of a cent, so this is about safety and not about thrift. */
    static final int MOST = 200;

    final long day;
    final int used;

    DayCount(long day, int used) {
        this.day = day;
        this.used = Math.max(0, used);
    }

    /** The count as it is on this day. A clock that was put back also starts a new day. */
    DayCount on(long today) {
        return today == day ? this : new DayCount(today, 0);
    }

    boolean isFull() {
        return used >= MOST;
    }

    DayCount oneMore() {
        return new DayCount(day, used + 1);
    }
}
