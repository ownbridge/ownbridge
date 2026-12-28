// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The one mail that the Gmail trial may read and archive: the only one in the inbox with exactly this subject. The
 * sign-in itself allows far more, so this limit is ours. Nothing of the mailbox is kept.
 */
final class TestMail {
    static final String SUBJECT = "OwnBridge trial";
    private static final String INBOX = "INBOX";

    /** The way to Gmail. The real one is {@link Door}, and the tests have a pretend one. */
    interface Gmail {
        Door.Reply find(String token) throws IOException;

        Door.Reply read(String token, String id) throws IOException;

        Door.Reply archive(String token, String id) throws IOException;
    }

    /** What went wrong, in words for the page. */
    static final class Trouble extends Exception {
        Trouble(String words) {
            super(words);
        }
    }

    /** @param start the first words of the mail, as Gmail gives them */
    record Mail(String id, String start) { }

    private TestMail() {
    }

    /** Finds the mail. Fails, and changes nothing, if there is none or more than one. */
    static Mail find(Gmail gmail, String token) throws IOException, Trouble {
        try {
            JSONArray hits = fine(gmail.find(token)).optJSONArray("messages");
            List<Mail> same = new ArrayList<>();
            for (int i = 0; hits != null && i < hits.length(); i++) {
                String id = hits.getJSONObject(i).getString("id");
                if (!isId(id)) {
                    throw new Trouble("Gmail gave something that is not the number of a mail.");
                }
                JSONObject mail = fine(gmail.read(token, id));
                // Gmail searches loosely, so "Re: OwnBridge trial" is found too.
                if (subjectOf(mail).equals(SUBJECT) && isInInbox(mail)) {
                    same.add(new Mail(id, mail.optString("snippet")));
                }
            }
            if (same.isEmpty()) {
                throw new Trouble("There is no mail in your inbox with exactly the subject \"" + SUBJECT
                        + "\". Send it to yourself, wait a minute and try again.");
            }
            if (same.size() > 1) {
                throw new Trouble(same.size() + " mails in your inbox have that subject. Keep one there and try again. "
                        + "Nothing was changed.");
            }
            return same.get(0);
        } catch (JSONException strange) {
            throw new Trouble("Gmail's answer could not be read.");
        }
    }

    /** Takes the mail out of the inbox, and looks if that is what happened. */
    static void archive(Gmail gmail, String token) throws IOException, Trouble {
        Mail mail = find(gmail, token);
        fine(gmail.archive(token, mail.id()));
        JSONObject after = fine(gmail.read(token, mail.id()));
        if (isInInbox(after)) {
            throw new Trouble("Gmail said yes, but the mail is still in the inbox.");
        }
        if (has(after, "TRASH")) {
            throw new Trouble("The mail is in the bin. That should not happen.");
        }
    }

    static boolean isId(String id) {
        return id.matches("[A-Za-z0-9_-]{1,64}");
    }

    private static JSONObject fine(Door.Reply reply) throws Trouble {
        if (reply.status() != 200) {
            throw new Trouble("Gmail said no (" + reply.status() + "). " + why(reply.body()));
        }
        try {
            return new JSONObject(reply.body());
        } catch (JSONException strange) {
            throw new Trouble("Gmail's answer could not be read.");
        }
    }

    private static String why(String body) {
        try {
            String words = new JSONObject(body).getJSONObject("error").getString("message");
            return words.substring(0, Math.min(300, words.length()));
        } catch (JSONException none) {
            return "It gave no reason.";
        }
    }

    private static String subjectOf(JSONObject mail) throws JSONException {
        JSONArray headers = mail.getJSONObject("payload").optJSONArray("headers");
        for (int i = 0; headers != null && i < headers.length(); i++) {
            if (headers.getJSONObject(i).getString("name").equalsIgnoreCase("Subject")) {
                return headers.getJSONObject(i).getString("value").trim();
            }
        }
        return "";
    }

    private static boolean isInInbox(JSONObject mail) {
        return has(mail, INBOX);
    }

    private static boolean has(JSONObject mail, String label) {
        JSONArray labels = mail.optJSONArray("labelIds");
        for (int i = 0; labels != null && i < labels.length(); i++) {
            if (label.equals(labels.optString(i))) {
                return true;
            }
        }
        return false;
    }
}
