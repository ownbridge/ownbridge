// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * A number that only goes up, kept outside the folder of the records it counts for. Whoever puts an
 * old copy of the folder back does not put this back with it.
 */
interface UpCounter {
    /** The number now, or 0 if there is none. */
    long read() throws StoreException;

    /** Sets the number. Refuses one that is not higher than the number now. */
    void raise(long to) throws StoreException;

    /** Forgets the number. Only for erasing the records it counts for as well. */
    void clear() throws StoreException;
}
