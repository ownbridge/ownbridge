// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/** What time it is, by two clocks. The owner or the network can change the one, and nobody the other. Plain Java. */
final class Moment {
    /** The time of day, in milliseconds since 1970. */
    final long wall;
    /** How long the phone has been on, also while it slept. It starts again from nothing after a restart. */
    final long up;

    Moment(long wall, long up) {
        this.wall = wall;
        this.up = up;
    }

    /** When the phone started, as the first clock has it. It is only later after a restart, unless that was put back. */
    long started() {
        return wall - up;
    }
}
