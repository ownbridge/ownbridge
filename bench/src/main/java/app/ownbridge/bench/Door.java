// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

import javax.net.ssl.HttpsURLConnection;

/**
 * The only place in the bench's own code that goes online, and it knows four addresses: Claude for answers, GitHub
 * for the prompts, Hugging Face for the open models and Gmail for the trial of its sign-in. Google's libraries have
 * internet code of their own.
 */
final class Door {
    private static final String CLAUDE = "https://api.anthropic.com/v1/messages";
    private static final String PROMPTS =
            "https://raw.githubusercontent.com/ownbridge/ownbridge/bench-prompts/prompts.txt";
    private static final String MODELS = "https://huggingface.co/";
    private static final String MAILBOX = "https://gmail.googleapis.com/gmail/v1/users/me/";
    private static final int CONNECT_MS = 15_000;
    private static final int READ_MS = 60_000;
    /** Opus can think for a while before the first word. */
    private static final int THINK_MS = 180_000;
    private static final int MOST_ANSWER_BYTES = 512 * 1024;
    private static final int MOST_ABOUT_BYTES = 4 * 1024 * 1024;
    private static final long TELL_EVERY = 20_000_000;

    private Door() {
    }

    /** @param status what the server said, 200 if all went well */
    record Reply(int status, String body) { }

    static Reply claude(String key, String question) throws IOException {
        HttpsURLConnection line = open(CLAUDE, THINK_MS);
        try {
            line.setInstanceFollowRedirects(false); // It would take the key along to another address.
            line.setRequestMethod("POST");
            line.setRequestProperty("content-type", "application/json");
            line.setRequestProperty("anthropic-version", "2026-10-21");
            line.setRequestProperty("authorization", "Bearer " + key);
            line.setDoOutput(true);
            byte[] bytes = question.getBytes(StandardCharsets.UTF_8);
            line.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = line.getOutputStream()) {
                out.write(bytes);
            }
            int status = line.getResponseCode();
            try (InputStream in = status == HttpsURLConnection.HTTP_OK ? line.getInputStream() : line.getErrorStream()) {
                return new Reply(status, in == null ? "" : readAll(in, MOST_ANSWER_BYTES));
            }
        } finally {
            line.disconnect();
        }
    }

    /** Gmail, for the trial. It can look for one subject, read the head and first words of a mail, and archive it. */
    static final TestMail.Gmail GMAIL = new TestMail.Gmail() {
        @Override
        public Reply find(String token) throws IOException {
            return gmail(token, "messages?maxResults=20&q=" + URLEncoder.encode(
                    "subject:\"" + TestMail.SUBJECT + "\" in:inbox", StandardCharsets.UTF_8), null);
        }

        @Override
        public Reply read(String token, String id) throws IOException {
            return gmail(token, "messages/" + checked(id) + "?format=metadata&metadataHeaders=Subject", null);
        }

        @Override
        public Reply archive(String token, String id) throws IOException {
            return gmail(token, "messages/" + checked(id) + "/modify", "{\"removeLabelIds\":[\"INBOX\"]}");
        }

        private String checked(String id) throws IOException {
            if (!TestMail.isId(id)) {
                throw new IOException("Not the number of a mail.");
            }
            return id;
        }
    };

    /** The address of the mailbox, which Google asks for when the owner signs out. Null if Gmail does not say. */
    static String gmailAddress(String token) {
        try {
            Reply reply = gmail(token, "profile", null);
            String address = reply.status() == HttpsURLConnection.HTTP_OK
                    ? new JSONObject(reply.body()).optString("emailAddress") : "";
            return address.isEmpty() ? null : address;
        } catch (IOException | JSONException | RuntimeException noAnswer) {
            return null;
        }
    }

    /** @param change what to change, or null to only read */
    private static Reply gmail(String token, String what, String change) throws IOException {
        HttpsURLConnection line = open(MAILBOX + what, READ_MS);
        try {
            line.setInstanceFollowRedirects(false); // It would take the pass along to another address.
            line.setRequestProperty("authorization", "Bearer " + token);
            if (change != null) {
                line.setRequestMethod("POST");
                line.setRequestProperty("content-type", "application/json");
                line.setDoOutput(true);
                try (OutputStream out = line.getOutputStream()) {
                    out.write(change.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = line.getResponseCode();
            try (InputStream in = status == HttpsURLConnection.HTTP_OK ? line.getInputStream() : line.getErrorStream()) {
                return new Reply(status, in == null ? "" : readAll(in, MOST_ANSWER_BYTES));
            }
        } finally {
            line.disconnect();
        }
    }

    static String prompts() throws IOException {
        HttpsURLConnection line = open(PROMPTS, READ_MS);
        try {
            line.setInstanceFollowRedirects(false);
            if (line.getResponseCode() != HttpsURLConnection.HTTP_OK) {
                throw new IOException("GitHub answered " + line.getResponseCode() + ".");
            }
            try (InputStream in = line.getInputStream()) {
                return readAll(in, 4 * Prompts.MOST_CHARS);
            }
        } finally {
            line.disconnect();
        }
    }

    /**
     * Fetches a model into this file, and carries on where an earlier try stopped. Hugging Face sends us on to
     * another server for big files, so here a redirect is followed. What comes in is checked by its hash, not here.
     *
     * @param given     the connection that Android gives for this. It is asked again and again, because it can change
     * @param mobileToo false if it may only come in over a connection that Android counts as free, such as most wifi
     */
    static void model(Context context, Supplier<Network> given, boolean mobileToo, String place, long bytes, File part,
                      LongConsumer progress) throws IOException {
        Network network = given.get();
        if (network == null) {
            throw new IOException("Android gave no connection.");
        }
        NetworkCapabilities can = context.getSystemService(ConnectivityManager.class).getNetworkCapabilities(network);
        if (!mobileToo && (can == null || !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))) {
            throw new IOException("The connection is gone or counts as paid.");
        }
        long have = part.length();
        HttpsURLConnection line = ready((HttpsURLConnection) network.openConnection(new URL(MODELS + place)), READ_MS);
        try {
            if (have > 0) {
                line.setRequestProperty("Range", "bytes=" + have + "-");
            }
            int status = line.getResponseCode();
            boolean carriesOn = status == HttpsURLConnection.HTTP_PARTIAL;
            if (!carriesOn && status != HttpsURLConnection.HTTP_OK) {
                throw Fetch.Refused.by(status);
            }
            if (!carriesOn) {
                have = 0;
            }
            try (InputStream in = line.getInputStream(); FileOutputStream out = new FileOutputStream(part, carriesOn)) {
                byte[] piece = new byte[1 << 20];
                long told = have;
                for (int read = in.read(piece); read >= 0; read = in.read(piece)) {
                    if (Thread.interrupted()) {
                        throw new IOException("Stopped.");
                    }
                    if (!network.equals(given.get())) {
                        throw new IOException("The phone moved to another connection.");
                    }
                    out.write(piece, 0, read);
                    have += read;
                    if (have > bytes) {
                        throw new IOException("The file is larger than expected.");
                    }
                    if (have - told >= TELL_EVERY) {
                        told = have;
                        progress.accept(have);
                    }
                }
            }
        } finally {
            line.disconnect();
        }
    }

    /** What Hugging Face says of a model: its exact version, and the size and hash of each file. */
    static String aboutModel(String repo, String version) throws IOException {
        HttpsURLConnection line = open(MODELS + "api/models/" + repo + "/revision/" + version + "?blobs=true", READ_MS);
        try {
            int status = line.getResponseCode();
            if (status != HttpsURLConnection.HTTP_OK) {
                throw Fetch.Refused.by(status);
            }
            try (InputStream in = line.getInputStream()) {
                return readAll(in, MOST_ABOUT_BYTES);
            }
        } finally {
            line.disconnect();
        }
    }

    static boolean isOnline(Context context) {
        return context.getSystemService(ConnectivityManager.class).getActiveNetwork() != null;
    }

    /** True on mobile data, where a model of a few gigabytes is not welcome. */
    static boolean isMetered(Context context) {
        return context.getSystemService(ConnectivityManager.class).isActiveNetworkMetered();
    }

    private static HttpsURLConnection open(String address, int readMs) throws IOException {
        return ready((HttpsURLConnection) new URL(address).openConnection(), readMs);
    }

    private static HttpsURLConnection ready(HttpsURLConnection line, int readMs) {
        line.setConnectTimeout(CONNECT_MS);
        line.setReadTimeout(readMs);
        line.setUseCaches(false);
        line.setRequestProperty("User-Agent", "OwnBridge-Bench"); // Android's own one tells which phone this is.
        return line;
    }

    private static String readAll(InputStream in, int most) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] piece = new byte[8192];
        for (int read = in.read(piece); read >= 0; read = in.read(piece)) {
            all.write(piece, 0, read);
            if (all.size() > most) {
                throw new IOException("Far more came back than was asked for.");
            }
        }
        return new String(all.toByteArray(), StandardCharsets.UTF_8);
    }
}
