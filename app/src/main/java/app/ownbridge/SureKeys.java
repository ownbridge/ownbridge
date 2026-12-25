// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.List;

/**
 * Asks Android's key store in a way that never takes "in trouble" for "not there".
 *
 * Android swallows most faults of its key store. A list of the keys is then simply empty, and
 * containsAlias says no. Only fetching a key tells the two apart: it fails if anything but "no such key" is
 * wrong. So a key is looked for by fetching it, and an empty list counts only if a key made a moment ago is
 * in it.
 *
 * Plain Java, so the choices are tested on a computer, with a key store that is in trouble.
 */
final class SureKeys {
    /** A key that is there only for a moment, to see whether the key store works. */
    static final String PROBE = "ownbridge.probe";

    private static final String LATER = "Restart the phone and try again";

    /** What the phone's key store offers. */
    interface Phone {
        /** Whether it can hand us this key. Must fail, and not say no, if it cannot tell. */
        boolean has(String alias) throws StoreException;

        /** The names of all our keys. Can be empty only because the key store is in trouble. */
        List<String> names() throws StoreException;

        /** Makes a key that is there only for its name. */
        void makeMarker(String alias) throws StoreException;

        /** May fail for a key that is not there, and may say nothing if it did not work. */
        void delete(String alias) throws StoreException;
    }

    private final Phone phone;

    SureKeys(Phone phone) {
        this.phone = phone;
    }

    /** Whether there is such a key. Fails if that cannot be told. */
    boolean has(String alias) throws StoreException {
        return phone.has(alias);
    }

    /** Deletes the key if there is one. Fails unless the key is seen to be gone. */
    void delete(String alias) throws StoreException {
        StoreException refused = null;
        try {
            phone.delete(alias);
        } catch (StoreException failed) {
            refused = failed; // Perhaps only because there was no such key.
        }
        boolean there;
        try {
            there = phone.has(alias);
        } catch (StoreException noAnswer) {
            throw new StoreException("The key may still be there. " + LATER, noAnswer);
        }
        if (there) {
            throw new StoreException("The phone did not delete the key. " + LATER, refused);
        }
    }

    /** Makes a key that is there only for its name. */
    void makeMarker(String alias) throws StoreException {
        phone.makeMarker(alias);
    }

    /** The names of all our keys that start like this. Fails if there seem to be none and nobody can be sure. */
    synchronized List<String> startingWith(String start) throws StoreException {
        List<String> found = only(phone.names(), start);
        if (!found.isEmpty()) {
            return found;
        }
        phone.makeMarker(PROBE);
        List<String> all;
        try {
            all = phone.names();
        } finally {
            tidyUp();
        }
        if (!all.contains(PROBE)) {
            throw new StoreException("The phone's key store does not answer. " + LATER);
        }
        return only(all, start);
    }

    /**
     * Whether the key store works at this moment: it can make a key and find it again. This key is in the
     * ordinary secure hardware, so it says nothing about StrongBox.
     */
    synchronized boolean work() throws StoreException {
        phone.makeMarker(PROBE);
        try {
            return phone.has(PROBE);
        } finally {
            tidyUp();
        }
    }

    /** A probe left behind does no harm: the next one takes its place. */
    private void tidyUp() {
        try {
            phone.delete(PROBE);
        } catch (StoreException leftBehind) {
            // What was asked is answered without it.
        }
    }

    private static List<String> only(List<String> names, String start) {
        List<String> found = new ArrayList<>();
        for (String name : names) {
            if (name.startsWith(start)) {
                found.add(name);
            }
        }
        return found;
    }
}
