// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/** Stands in for the key store. Can be told to fail once, as if the app was stopped there, or to be busy. */
final class TestCounter implements UpCounter {
    Mark mark = Mark.NONE;
    boolean stopBeforeRaising;
    /** Every call fails, until it is told otherwise. */
    boolean busy;

    @Override
    public Mark read() throws StoreException {
        if (busy) {
            throw new StoreException("busy");
        }
        return mark;
    }

    @Override
    public void raise(Mark to) throws StoreException {
        if (stopBeforeRaising) {
            stopBeforeRaising = false;
            throw new StoreException("stopped");
        }
        if (to.number <= read().number) {
            throw new StoreException("only up");
        }
        mark = to;
    }

    @Override
    public void clear() {
        mark = Mark.NONE;
    }
}
