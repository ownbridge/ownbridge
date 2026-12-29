// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import android.service.notification.NotificationListenerService;

import org.junit.Test;

public class WentAwayTest {
    private final WentAway wentAway = new WentAway();

    private WentAway.By of(int reason) {
        return wentAway.of(reason, "pack", false);
    }

    /** Every reason that Android had up to version 15, by its number. */
    @Test
    public void onlyTheOwnerAndTheAppItselfCountAsSeen() {
        for (int reason = 0; reason <= 30; reason++) {
            WentAway.By expected = reason >= 1 && reason <= 3 ? WentAway.By.OWNER
                    : reason == 8 || reason == 9 ? WentAway.By.APP : WentAway.By.SOMETHING_ELSE;
            assertEquals("reason " + reason, expected, of(reason));
        }
    }

    @Test
    public void aPackGoesTheWayOfItsSummary() {
        int withSummary = NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED;
        assertEquals("nobody said why", WentAway.By.SOMETHING_ELSE, of(withSummary));
        wentAway.of(NotificationListenerService.REASON_CANCEL, "pack", true);
        assertEquals(WentAway.By.OWNER, of(withSummary));
        assertEquals(WentAway.By.SOMETHING_ELSE, wentAway.of(withSummary, "other", false));
        wentAway.of(NotificationListenerService.REASON_APP_CANCEL, "pack", true);
        assertEquals(WentAway.By.APP, of(withSummary));
        wentAway.of(NotificationListenerService.REASON_TIMEOUT, "pack", true);
        assertEquals(WentAway.By.SOMETHING_ELSE, of(withSummary));
    }
}
