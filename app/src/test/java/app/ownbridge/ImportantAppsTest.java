// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ImportantAppsTest {
    private static ImportantApps.Reason of(String name) {
        return ImportantApps.of(name, false);
    }

    @Test
    public void banksAreFoundByTheirName() {
        for (String each : new String[] {"ING Bankieren", "Rabobank", "ABN AMRO", "bunq", "Barclays", "Deutsche Bank",
                "CaixaBankNow", "Banco Santander", "N26", "Revolut", "Bank of Scotland", "Wise"}) {
            assertEquals(each, ImportantApps.Reason.BANK, of(each));
        }
    }

    @Test
    public void appsToSignInWithAreFoundToo() {
        for (String each : new String[] {"DigiD", "Authenticator", "Microsoft Authenticator", "Duo Mobile", "Okta Verify"}) {
            assertEquals(each, ImportantApps.Reason.SIGN_IN, of(each));
        }
    }

    @Test
    public void ordinaryAppsAreNot() {
        for (String each : new String[] {"Shopping", "WhatsApp", "Parking", "Running", "Otherwise", "Duolingo", "", "\u6f22\u5b57"}) {
            assertEquals(each, ImportantApps.Reason.NONE, of(each));
        }
        assertEquals(ImportantApps.Reason.SENT_A_CODE, ImportantApps.of("Shopping", true));
        assertEquals("the better reason", ImportantApps.Reason.BANK, ImportantApps.of("bunq", true));
    }
}
