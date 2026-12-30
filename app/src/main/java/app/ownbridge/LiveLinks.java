// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.PendingIntent;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongPredicate;

/**
 * The links that the apps put in their notifications, for the messages in the Summary. A link goes to the exact chat
 * or email, but Android has no way to save one, so they are only in memory and gone after a restart. Each stands under
 * the mark of the newest message in its notification, because that is where the link goes.
 *
 * <p>Only for the log's own thread. {@link #all} gives a copy for others.
 */
final class LiveLinks {
    private static final int MOST = 200;

    private static final class Held {
        final PendingIntent link;
        /** It came with a notification that only sums up others, so it may go to the list and not to the chat. */
        final boolean ofSummary;

        Held(PendingIntent link, boolean ofSummary) {
            this.link = link;
            this.ofSummary = ofSummary;
        }
    }

    private final Map<Long, Held> held = new LinkedHashMap<Long, Held>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Held> eldest) {
            return size() > MOST;
        }
    };

    /**
     * Keeps the link of a notification that just came in. An app can use one link for all its notifications and only
     * change where it goes. Then it goes to the newest, so whatever had it before loses it.
     *
     * @param mark of the newest message in it, or 0 if that is not in the Summary
     * @param link can be null. One that opens no screen is not kept, because nobody could tell what it did
     */
    void put(long mark, PendingIntent link, boolean ofSummary) {
        if (link == null) {
            return;
        }
        Held before = held.get(mark);
        if (before != null && !before.ofSummary && ofSummary) {
            return;
        }
        held.values().removeIf(each -> each.link.equals(link));
        if (mark != 0 && link.isActivity()) {
            held.remove(mark); // So that it counts as the newest.
            held.put(mark, new Held(link, ofSummary));
        }
    }

    /** Forgets those of messages that are no longer there. */
    void keepOnly(LongPredicate isThere) {
        held.keySet().removeIf(mark -> !isThere.test(mark));
    }

    void clear() {
        held.clear();
    }

    Map<Long, PendingIntent> all() {
        Map<Long, PendingIntent> found = new HashMap<>();
        held.forEach((mark, each) -> found.put(mark, each.link));
        return found;
    }
}
