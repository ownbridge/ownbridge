// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Gmail trial against a pretend mailbox: it may touch one mail, and only that one. */
@RunWith(AndroidJUnit4.class)
public class TestMailTest {
    private static final class Pretend implements TestMail.Gmail {
        final Map<String, String[]> mails = new LinkedHashMap<>();
        final List<String> archived = new ArrayList<>();
        Door.Reply always;
        boolean lineBreaks;
        final List<String> asked = new ArrayList<>();
        String labelsAfter = "\"SENT\"";

        void put(String id, String subject, String labels) {
            mails.put(id, new String[] {subject, labels});
        }

        /** Knows only the questions that the trial may ask. Any other one fails the test. */
        @Override
        public Door.Reply ask(String token, String what, String change) throws IOException {
            asked.add(what);
            if (what.equals("messages?maxResults=20&fields=messages/id,nextPageToken"
                    + "&q=subject%3A%22OwnBridge+trial%22+in%3Ainbox")) {
                assertNull(change);
                StringBuilder all = new StringBuilder();
                mails.keySet().forEach(id -> all.append(all.length() == 0 ? "" : ",").append("{\"id\":\"").append(id).append("\"}"));
                return always != null ? always : new Door.Reply(200, all.length() == 0 ? "{}" : "{\"messages\":[" + all + "]}");
            }
            String[] parts = what.split("[/?]", 3);
            String[] mail = mails.get(parts[1]);
            if (what.equals("messages/" + parts[1] + "/modify")) {
                assertEquals("{\"removeLabelIds\":[\"INBOX\"]}", change);
                archived.add(parts[1]);
                mail[1] = labelsAfter;
                if (lineBreaks) {
                    throw new IOException("The line broke.");
                }
                return new Door.Reply(200, "{}");
            }
            assertNull(change);
            if (what.equals("messages/" + parts[1] + "?format=minimal&fields=snippet")) {
                return new Door.Reply(200, "{\"snippet\":\"Hello from " + parts[1] + "\"}");
            }
            assertEquals("messages/" + parts[1]
                    + "?format=metadata&metadataHeaders=Subject&fields=id,labelIds,payload/headers", what);
            return new Door.Reply(200, "{\"id\":\"" + parts[1] + "\",\"labelIds\":[" + mail[1]
                    + "],\"payload\":{\"headers\":[{\"name\":\"Subject\",\"value\":\"" + mail[0] + "\"}]}}");
        }
    }

    private final Pretend gmail = new Pretend();

    @Test
    public void onlyTheMailWithExactlyTheSubjectIsReadAndArchived() throws Exception {
        gmail.put("a1", "Re: OwnBridge trial", "\"INBOX\"");
        gmail.put("b2", "OwnBridge trial", "\"INBOX\",\"SENT\"");
        gmail.put("c3", "OwnBridge trial", "\"SENT\"");
        assertEquals("Hello from b2", TestMail.find(gmail, "pass").start());
        assertTrue(gmail.archived.isEmpty());
        assertFalse("read of another mail", gmail.asked.contains("messages/a1?format=minimal&fields=snippet"));
        TestMail.archive(gmail, "pass");
        assertEquals(List.of("b2"), gmail.archived);
    }

    @Test
    public void withNoneOrTwoNothingIsChanged() {
        assertThrows(TestMail.Trouble.class, () -> TestMail.archive(gmail, "pass"));
        gmail.put("a1", "OwnBridge trial", "\"INBOX\"");
        gmail.put("b2", "OwnBridge trial", "\"INBOX\"");
        assertThrows(TestMail.Trouble.class, () -> TestMail.archive(gmail, "pass"));
        assertTrue(gmail.archived.isEmpty());
    }

    @Test
    public void itSaysSoIfTheMailStayedOrWentToTheBin() {
        gmail.put("a1", "OwnBridge trial", "\"INBOX\"");
        gmail.labelsAfter = "\"INBOX\"";
        assertThrows(TestMail.Trouble.class, () -> TestMail.archive(gmail, "pass"));
        gmail.labelsAfter = "\"TRASH\"";
        assertThrows(TestMail.Trouble.class, () -> TestMail.archive(gmail, "pass"));
    }

    @Test
    public void ifItBreaksHalfwayItDoesNotSayThatNothingChanged() {
        gmail.put("a1", "OwnBridge trial", "\"INBOX\"");
        gmail.lineBreaks = true;
        TestMail.Trouble half = assertThrows(TestMail.Trouble.class, () -> TestMail.archive(gmail, "pass"));
        assertTrue(half.getMessage(), half.getMessage().contains("may be archived or not"));
        assertFalse("must not be tried again", half instanceof TestMail.OldPass);
    }

    @Test
    public void anOldPassAndTooManyMailsAreTold() {
        gmail.always = new Door.Reply(401, "");
        assertThrows(TestMail.OldPass.class, () -> TestMail.find(gmail, "pass"));
        gmail.always = new Door.Reply(200, "{\"messages\":[],\"nextPageToken\":\"2\"}");
        assertThrows(TestMail.Trouble.class, () -> TestMail.archive(gmail, "pass"));
        assertTrue(gmail.archived.isEmpty());
    }

    @Test
    public void aStrangeOrRefusingAnswerIsToldAndNotFollowed() {
        for (String body : new String[] {"", "[]", "<html>", "{\"messages\":[{}]}", "{\"messages\":[{\"id\":\"../profile\"}]}"}) {
            gmail.always = new Door.Reply(200, body);
            assertThrows(body, TestMail.Trouble.class, () -> TestMail.archive(gmail, "pass"));
        }
        gmail.always = new Door.Reply(403, "{\"error\":{\"message\":\"Gmail API has not been used\"}}");
        TestMail.Trouble no = assertThrows(TestMail.Trouble.class, () -> TestMail.find(gmail, "pass"));
        assertTrue(no.getMessage(), no.getMessage().contains("Gmail API has not been used"));
        assertTrue(gmail.archived.isEmpty());
        assertFalse(TestMail.isId("a/b"));
        assertFalse(TestMail.isId("a?b"));
    }
}
