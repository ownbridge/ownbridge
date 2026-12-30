// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.IOException;
import java.util.Arrays;

/**
 * Keeps which apps are on Quiet, and ends it. The times are in the locked store. Outside it stands one word more: may
 * anything be cleared at all? If that says no, or is missing, nothing is. So Stop always works, also when the store
 * does not open, and nothing that was lost or put back can start Quiet again.
 *
 * <p>Plain Java, so all of it is tested on a computer. {@link #stopAll}, {@link #stopNow} and {@link #known} are for any thread, and never
 * wait for the store. The rest is for the log's own thread.
 */
final class QuietBook {
    static final String RECORD = "guardian.quiet";

    /** The word outside the store. */
    interface Outside {
        boolean mayClear();

        /** @return whether the phone really wrote it down. Either way it counts until the app stops */
        boolean write(boolean may);
    }

    /** Opens the store. */
    interface Store {
        Records records() throws StoreException;
    }

    enum Stopped {
        /** Only what was asked. */
        THAT_ONE,
        /** That one alone could not be written down, so Quiet ended for all. */
        ALL_OF_THEM,
        /** All of them now, but the phone could not write that down. After a restart it can go on until its time is over. */
        NOT_WRITTEN
    }

    private final Outside outside;
    /** Null until somebody looked in the store. */
    private volatile QuietTimes times;
    /** Goes up with each {@link #stopAll}, so that a start that was slow does not undo it. */
    private int stops;

    QuietBook(Outside outside) {
        this.outside = outside;
    }

    /** What is known without the store, or null if somebody has to look first. Quick. */
    QuietTimes known(Moment now) {
        QuietTimes found = times;
        return !outside.mayClear() ? QuietTimes.NONE : found == null ? null : found.still(now);
    }

    /** How often all of it was stopped, for {@link #start}. */
    synchronized int stops() {
        return stops;
    }

    private synchronized void use(QuietTimes found, int asOf) {
        if (stops == asOf) {
            times = found;
        }
    }

    /** Which apps are on Quiet. Ends what is over. If the store does not open or makes no sense, all of it is over. */
    QuietTimes now(Store store, Moment now) {
        int asOf = stops();
        if (!outside.mayClear()) {
            use(QuietTimes.NONE, asOf);
            return QuietTimes.NONE;
        }
        QuietTimes before = times;
        if (before == null) {
            before = read(store);
        }
        QuietTimes left = before.still(now);
        use(left, asOf);
        if (left.isEmpty()) {
            end(asOf);
            forget(store);
        } else if (left != before) {
            try {
                store.records().put(RECORD, left.bytes());
            } catch (StoreException notNow) {
                // What is over stays over, by its own time.
            }
        }
        return left;
    }

    private static QuietTimes read(Store store) {
        try {
            byte[] saved = store.records().get(RECORD);
            return saved == null ? QuietTimes.NONE : QuietTimes.read(saved);
        } catch (StoreException | IOException broken) {
            return QuietTimes.NONE;
        }
    }

    private synchronized void end(int asOf) {
        if (stops == asOf) {
            outside.write(false);
        }
    }

    /** It is of no use any more, and does no harm if it stays: the next start writes a new one. */
    private static boolean forget(Store store) {
        try {
            store.records().remove(RECORD);
            return true;
        } catch (StoreException stays) {
            return false;
        }
    }

    /**
     * Puts an app on Quiet, or gives it more time. If this throws, nothing changed.
     *
     * @param asked {@link #stops} at the moment that the owner asked. If all was stopped since, that counts
     */
    void start(Store store, String app, int hours, Moment now, int asked) throws StoreException {
        // Without the word outside this is empty, so what an old record says does not come back.
        QuietTimes next = now(store, now).with(app, hours, now);
        byte[] bytes = next.bytes();
        Records records = store.records();
        records.put(RECORD, bytes);
        if (!Arrays.equals(bytes, records.get(RECORD))) {
            throw new StoreException("Quiet was not saved");
        }
        synchronized (this) {
            if (stops != asked) {
                throw new StoreException("Quiet did not start, because it was stopped meanwhile. Try again");
            }
            if (!outside.mayClear() && !outside.write(true)) {
                outside.write(false);
                throw new StoreException("Quiet did not start. The phone cannot write, and may be full");
            }
            times = next;
        }
    }

    /** Ends Quiet for one app. If that cannot be written down it ends for all. */
    Stopped stop(Store store, String app, Moment now) {
        stopNow(app);
        int asOf = stops(); // Before the writing, in which the owner can stop another one.
        QuietTimes left = now(store, now).without(app);
        if (!left.isEmpty()) {
            try {
                store.records().put(RECORD, left.bytes());
                use(left, asOf);
                return Stopped.THAT_ONE;
            } catch (StoreException refused) {
                return stopAll() || forget(store) ? Stopped.ALL_OF_THEM : Stopped.NOT_WRITTEN;
            }
        }
        return stopAll() | forget(store) ? Stopped.THAT_ONE : Stopped.NOT_WRITTEN;
    }

    /** Ends it for one app at once, before {@link #stop} writes that down. For any thread. */
    synchronized void stopNow(String app) {
        if (times != null) {
            stops++;
            times = times.without(app);
        }
    }

    /** Ends it for all, at once. @return whether the phone wrote that down */
    synchronized boolean stopAll() {
        stops++;
        times = QuietTimes.NONE;
        return outside.write(false);
    }

    /** After {@link #stopAll}: also takes away the record. @return whether that worked */
    boolean clean(Store store) {
        return !outside.mayClear() && forget(store);
    }
}
