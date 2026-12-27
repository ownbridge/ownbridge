// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.comms;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.HttpsURLConnection;

import app.ownbridge.link.Answer;
import app.ownbridge.link.Answer.Outcome;
import app.ownbridge.link.Slip;

/**
 * The only place in OwnBridge that goes online, and it knows one address. The build looks for
 * network code anywhere else and fails on the usual kinds of it. Nothing that goes through is saved or logged.
 */
final class Door {
    private static final String ADDRESS = "https://api.anthropic.com/v1/messages";
    private static final int CONNECT_MS = 6_000;
    private static final int READ_MS = 10_000;
    /** For all of it together. The limits above are for one step, and there can be many. */
    static final long WHOLE_MS = 15_000;
    private static final int MOST_BYTES = 64 * 1024;
    private static final String SAVED = "door";
    private static final String DAY = "day";
    private static final String USED = "used";
    // A step that hangs, such as looking up the address, cannot be broken off. So it is left behind.
    private static final ExecutorService SENDING = Executors.newCachedThreadPool();

    private Door() {
    }

    /** Waits for the answer, so never on the main thread. */
    static Answer ask(Context context, Slip slip) {
        String key;
        try {
            if (KeyBox.state(context) == KeyBox.State.NONE) {
                return Answer.none(Outcome.NO_KEY);
            }
            key = KeyBox.read(context);
        } catch (IOException | GeneralSecurityException | RuntimeException failed) {
            return Answer.none(Outcome.KEY_UNREADABLE);
        }
        try {
            String question = HaikuForm.question(slip);
            if (!countOne(context)) {
                return Answer.none(Outcome.DAY_LIMIT);
            }
            return sendInTime(key, question);
        } catch (JSONException | RuntimeException fault) {
            return Answer.none(Outcome.FAULT);
        }
    }

    private static Answer sendInTime(String key, String question) {
        Future<Answer> sending = SENDING.submit(() -> send(key, question));
        try {
            return sending.get(WHOLE_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException slow) {
            sending.cancel(true);
            return Answer.none(Outcome.TOO_SLOW);
        } catch (ExecutionException failed) {
            Throwable why = failed.getCause();
            return Answer.none(why instanceof SocketTimeoutException ? Outcome.TOO_SLOW
                    : why instanceof IOException ? Outcome.NO_NETWORK : Outcome.FAULT);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Answer.none(Outcome.FAULT);
        }
    }

    private static Answer send(String key, String question) throws IOException {
        HttpsURLConnection line = (HttpsURLConnection) new URL(ADDRESS).openConnection();
        try {
            line.setConnectTimeout(CONNECT_MS);
            line.setReadTimeout(READ_MS);
            line.setInstanceFollowRedirects(false); // It would take the key along to another address.
            line.setUseCaches(false);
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
            if (status != HttpsURLConnection.HTTP_OK) {
                return Answer.none(meaning(status), status);
            }
            try (InputStream in = line.getInputStream()) {
                return HaikuForm.read(readAll(in));
            }
        } finally {
            line.disconnect();
        }
    }

    static Outcome meaning(int status) {
        switch (status) {
            case 401:
            case 403:
                return Outcome.KEY_REFUSED;
            case 402:
                return Outcome.NO_CREDIT;
            case 429:
                return Outcome.SERVICE_BUSY;
            default:
                return status >= 500 ? Outcome.SERVICE_BUSY : Outcome.ODD_ANSWER;
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] piece = new byte[4096];
        for (int read = in.read(piece); read >= 0; read = in.read(piece)) {
            all.write(piece, 0, read);
            if (Thread.interrupted()) {
                throw new SocketTimeoutException("The whole answer took too long");
            }
            if (all.size() > MOST_BYTES) {
                return ""; // Far more than was asked for, so it is not an answer.
            }
        }
        return new String(all.toByteArray(), StandardCharsets.UTF_8);
    }

    // ---- The daily limit -------------------------------------------------------------------

    static synchronized DayCount today(Context context) {
        SharedPreferences saved = saved(context);
        return new DayCount(saved.getLong(DAY, 0), saved.getInt(USED, 0)).on(LocalDate.now().toEpochDay());
    }

    /** Counts one before it goes. If it cannot be counted, it does not go. */
    static synchronized boolean countOne(Context context) {
        DayCount now = today(context);
        if (now.isFull()) {
            return false;
        }
        DayCount next = now.oneMore();
        return saved(context).edit().putLong(DAY, next.day).putInt(USED, next.used).commit();
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences(SAVED, Context.MODE_PRIVATE);
    }
}
