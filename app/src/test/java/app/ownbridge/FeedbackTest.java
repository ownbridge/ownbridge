// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.URLDecoder;
import org.junit.Test;

public class FeedbackTest {
    private static String bodyOf(String address) throws Exception {
        String body = address.substring(address.indexOf("&body=") + "&body=".length());
        return URLDecoder.decode(body.replace("%20", " "), "UTF-8");
    }

    @Test
    public void theDraftOpensOnTheProjectsOwnIssuePageOnly() {
        String address = Feedback.address("0.3.12", "16", 36);
        assertTrue(address.startsWith("https://github.com/ownbridge/ownbridge/issues/new?title="));
        assertEquals("one address, nothing else added", -1, address.indexOf('#'));
    }

    @Test
    public void theDraftSaysOnlyTheAppAndAndroidVersionAboutThePhone() throws Exception {
        String body = bodyOf(Feedback.address("0.3.12", "16", 36));
        assertTrue(body.contains("OwnBridge 0.3.12\n"));
        assertTrue(body.contains("Android 16 (API 36)\n"));
        // Everything else in the draft is the fixed template: no line is about the phone.
        int about = 0;
        for (String line : body.split("\n")) {
            if (line.startsWith("OwnBridge ") || line.startsWith("Android ")) {
                about++;
            }
        }
        assertEquals(2, about);
    }

    @Test
    public void theDraftWarnsThatItIsPublicAndPointsSecurityProblemsElsewhere() throws Exception {
        String body = bodyOf(Feedback.address("1", "16", 36));
        assertTrue(body.contains("This issue is public."));
        assertTrue(body.contains(Feedback.SECURITY_POLICY));
    }

    @Test
    public void oddCharactersInAVersionAreEncodedNotPassedOn() {
        String address = Feedback.address("1.0&body=x#y z", "16", 36);
        // The only & in the address are the one between the two parameters, and the one before body.
        assertEquals(1, address.length() - address.replace("&", "").length());
        assertFalse(address.contains(" "));
        assertFalse(address.contains("#"));
        assertFalse(address.contains("+"));
    }

    @Test
    public void theAddressStaysShortEnoughForABrowser() {
        assertTrue(Feedback.address("0.3.12", "16", 36).length() < 2000);
    }
}
