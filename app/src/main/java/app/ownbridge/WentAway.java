// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.service.notification.NotificationListenerService;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tells from Android's reason whether a notification went away because it was seen. A restart of the phone, an update
 * of its app or a time limit says nothing about that, and then it stays new: one too many is better than one missed.
 * For one thread.
 */
final class WentAway {
    private static final int MOST_PACKS = 200;

    enum By {
        /** The owner opened it or swiped it away. */
        OWNER,
        /** Its app took it back, mostly because it was read. Some apps do so only to post it again at once. */
        APP,
        /** Anything else, so nobody knows whether it was seen. */
        SOMETHING_ELSE
    }

    /** Who took away the summary of each pack, because the rest of the pack goes with it. */
    private final Map<String, By> packs = new LinkedHashMap<String, By>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, By> eldest) {
            return size() > MOST_PACKS;
        }
    };

    /**
     * @param pack Android's name for the pack it was in, or empty
     * @param summary it summed up that pack. Android tells of that one before the others
     */
    By of(int reason, String pack, boolean summary) {
        By by = reason == NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED
                ? packs.getOrDefault(pack, By.SOMETHING_ELSE) : of(reason);
        if (summary) {
            packs.put(pack, by);
        }
        return by;
    }

    private static By of(int reason) {
        switch (reason) {
            case NotificationListenerService.REASON_CLICK:
            case NotificationListenerService.REASON_CANCEL:
            case NotificationListenerService.REASON_CANCEL_ALL:
                return By.OWNER;
            case NotificationListenerService.REASON_APP_CANCEL:
            case NotificationListenerService.REASON_APP_CANCEL_ALL:
                return By.APP;
            default:
                return By.SOMETHING_ELSE;
        }
    }
}
