// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * Which part of the day it is, for the "By time of day" look: dark from when the owner says night
 * starts until day starts, light the rest. Times are minutes since midnight. Plain Java, so it
 * can be tested on a computer.
 */
final class DayNight {
    static final int MINUTES_IN_DAY = 24 * 60;

    private DayNight() {
    }

    /**
     * Whether it is night at this minute of the day. Night may run over midnight (the usual case:
     * from 19:00 to 07:00) or sit inside one day (from 01:00 to 05:00). If both times are the same
     * there is no night.
     */
    static boolean isNight(int now, int dayStarts, int nightStarts) {
        if (dayStarts == nightStarts) {
            return false;
        }
        if (dayStarts < nightStarts) {
            return now < dayStarts || now >= nightStarts;
        }
        return now >= nightStarts && now < dayStarts;
    }

    /**
     * How many whole minutes until the look next changes, 1 to a day, or 0 if it never does. At the
     * very minute of a change the change has already happened, so the next one is counted.
     */
    static int minutesUntilChange(int now, int dayStarts, int nightStarts) {
        if (dayStarts == nightStarts) {
            return 0;
        }
        return Math.min(until(now, dayStarts), until(now, nightStarts));
    }

    private static int until(int now, int at) {
        int minutes = Math.floorMod(at - now, MINUTES_IN_DAY);
        return minutes == 0 ? MINUTES_IN_DAY : minutes;
    }
}
