// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * What is wrong with a locked store, as far as anyone can tell. It matters which: what is in a store
 * whose key is gone is lost, but a phone that is only busy will open it again later. Erasing it then would
 * throw away what was still good.
 *
 * Plain Java, so the choice is tested on a computer.
 */
enum StoreTrouble {
    /** It opens, or there never was one. */
    NONE,
    /** The key store works and does not have the key. The store cannot be opened again. */
    GONE,
    /** It does not open, and nobody can say whether that will pass. */
    NOT_SURE;

    /** The two things to ask the phone's key store. */
    interface Keys {
        /** Whether it really works now: it can make a key and find it again. */
        boolean work() throws StoreException;

        /** Whether it has the store's key. Must fail, and not say no, if it cannot tell. */
        boolean haveOurs() throws StoreException;
    }

    /** For a store that has not been opened yet: all is well as long as its key is there. */
    static StoreTrouble ofTheKey(Keys keys) {
        try {
            if (keys.haveOurs()) {
                return NONE;
            }
        } catch (StoreException noAnswer) {
            return NOT_SURE;
        }
        return of(keys);
    }

    /** For a store that did not open. */
    static StoreTrouble of(Keys keys) {
        try {
            // Owners erase their store on this answer. So a no counts only while the key store is also seen
            // to work, before and after.
            boolean gone = keys.work() && !keys.haveOurs() && keys.work();
            return gone ? GONE : NOT_SURE;
        } catch (StoreException noAnswer) {
            return NOT_SURE;
        }
    }
}
