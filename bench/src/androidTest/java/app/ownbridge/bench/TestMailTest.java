// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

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
        String labelsAfter = "\"SENT\"";

        void put(String id, String subject, String labels) {
            mails.put(id, new String[] {subject, labels});
        }

        @Override
        public Door.Reply find(String token) {
            if (always != null) {
                return always;
            }
            StringBuilder all = new StringBuilder();
            mails.keySet().forEach(id -> all.append(all.length() == 0 ? "" : ",").append("{\"id\":\"").append(id).append("\"}"));
            return new Door.Reply(200, all.length() == 0 ? "{\"resultSizeEstimate\":0}" : "{\"messages\":[" + all + "]}");
        }

        @Override
        public Door.Reply read(String token, String id) {
            String[] mail = mails.get(id);
            return new Door.Reply(200, "{\"id\":\"" + id + "\",\"snippet\":\"Hello from " + id + "\",\"labelIds\":["
                    + mail[1] + "],\"payload\":{\"headers\":[{\"name\":\"Subject\",\"value\":\"" + mail[0] + "\"}]}}");
        }

        @Override
        public Door.Reply archive(String token, String id) {
            archived.add(id);
            mails.get(id)[1] = labelsAfter;
            return new Door.Reply(200, "{}");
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
