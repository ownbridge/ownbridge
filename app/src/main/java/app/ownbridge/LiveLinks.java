// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.PendingIntent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongPredicate;

/**
 * The links that the apps put in their notifications, for the messages in the Summary. A link goes to the exact chat
 * or email, but Android has no way to save one, so they are only in memory and gone after a restart. Each stands under
 * the mark of the newest message in its notification, because that is where the link goes.
 *
 * <p>For any thread, and quick. So the page asks at the moment of the tap, and not a while before: by then the link
 * may go somewhere else.
 */
final class LiveLinks {
    private static final int MOST = 200;

    private final Map<Long, PendingIntent> held = new LinkedHashMap<Long, PendingIntent>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, PendingIntent> eldest) {
            return size() > MOST;
        }
    };

    /**
     * Keeps the link of a notification that just came in. An app can use one link for all its notifications and only
     * change where it goes. Then it goes to the newest, so whatever had it before loses it.
     *
     * @param mark of the newest message in it, or 0 if that is not in the Summary
     * @param link can be null. One that opens no screen is not kept, because nobody could tell what it did
     * @param ofSummary it only sums up others, so its link may go to a list of chats. That is not kept either
     */
    synchronized void put(long mark, PendingIntent link, boolean ofSummary) {
        if (link == null) {
            return;
        }
        held.entrySet().removeIf(each -> each.getKey() != mark && each.getValue().equals(link));
        if (mark != 0 && !ofSummary && link.isActivity()) {
            held.remove(mark); // So that it counts as the newest.
            held.put(mark, link);
        }
    }

    /** The link to this message, or null. */
    synchronized PendingIntent to(long mark) {
        return held.get(mark);
    }

    /** Forgets those of messages that are no longer there. */
    synchronized void keepOnly(LongPredicate isThere) {
        held.keySet().removeIf(mark -> !isThere.test(mark));
    }

    synchronized void clear() {
        held.clear();
    }

    synchronized int size() {
        return held.size();
    }
}
