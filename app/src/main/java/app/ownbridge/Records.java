// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * What anything that keeps records offers: put, get, remove and list. Plain Java.
 *
 * Why an interface: the working store hands out a {@link RecordFiles} that is good for as long as
 * the app runs. The private store must not. It hands out a {@link TimedRecords}, which holds no key
 * and asks the store's timer on every single call, so keeping a reference to it gains nothing.
 */
interface Records {
    void put(String name, byte[] value) throws StoreException;

    /** The value, or null if there is no record of that name. A damaged record throws. */
    byte[] get(String name) throws StoreException;

    void remove(String name) throws StoreException;

    /** Every record's name, in order. A record that will not open is counted, not hidden. */
    RecordFiles.Listing list() throws StoreException;
}
