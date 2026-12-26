// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * Tells whether a list that is read in the background is still worth something when it arrives. Reading takes
 * time, so a list can arrive after the owner has left home, or after a newer one. Plain Java, for one thread,
 * so it can be tested on a computer.
 */
final class ReadOrder {
    private int asked;
    private int inPlace;
    /** Reads up to this number were asked for before the owner came back. */
    private int before;
    private boolean here;

    /** The owner is at home. From now on changes on the phone are heard. */
    void arrived() {
        here = true;
        before = asked;
    }

    /** The owner left. What changes on the phone from now on is not heard. */
    void left() {
        here = false;
    }

    /** A list is asked for. The number goes with it. */
    int ask() {
        return ++asked;
    }

    /** A list has arrived. False if a newer one is in place, so this one must not be used. */
    boolean arrives(int number) {
        if (number < inPlace) {
            return false;
        }
        inPlace = number;
        return true;
    }

    /** Whether the list in place was asked for since the owner came back, and the owner is still here. */
    boolean isFresh() {
        return here && inPlace > before;
    }
}
