// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * A number that only goes up, kept outside the folder of the records it counts for. Whoever puts an
 * old copy of the folder back does not put this back with it.
 *
 * With the number goes a random tag. A change that was cut short can leave two versions with the same
 * number, and the tag says which of the two is meant.
 */
interface UpCounter {
    /** A number and the tag that belongs to it. */
    final class Mark {
        /** What there is before anything was counted. */
        static final Mark NONE = new Mark(0, "");
        final long number;
        final String tag;

        Mark(long number, String tag) {
            this.number = number;
            this.tag = tag;
        }

        boolean same(Mark other) {
            return number == other.number && tag.equals(other.tag);
        }
    }

    /** The mark now, or {@link Mark#NONE}. */
    Mark read() throws StoreException;

    /** Sets the mark. Refuses a number that is not higher than the one now. */
    void raise(Mark to) throws StoreException;

    /** Forgets the mark. Only for erasing the records it counts for as well. */
    void clear() throws StoreException;
}
