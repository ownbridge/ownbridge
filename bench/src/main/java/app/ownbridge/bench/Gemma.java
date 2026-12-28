// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;

import com.google.ai.edge.litertlm.Backend;
import com.google.ai.edge.litertlm.Contents;
import com.google.ai.edge.litertlm.Conversation;
import com.google.ai.edge.litertlm.ConversationConfig;
import com.google.ai.edge.litertlm.Engine;
import com.google.ai.edge.litertlm.EngineConfig;
import com.google.ai.edge.litertlm.SamplerConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * An open model that the bench keeps and runs itself, on the phone's graphics chip. Android's rule that its own AI
 * only works on screen does not hold for it.
 */
final class Gemma implements Ai {
    /** For the report. It must be the version in build.gradle. */
    static final String ENGINE = "LiteRT-LM 0.19.0";
    private static final int CONTEXT_TOKENS = 4000;
    /** Thinking counts as output. This also stops a model that thinks in circles. */
    private static final int THINKING_TOKENS = 2000;
    private static final long SPARE_BYTES = 1_000_000_000L;

    private final Context context;
    private final Models.Model model;
    private final File file;
    private Engine engine;

    Gemma(Context context, Models.Model model) {
        this.context = context;
        this.model = model;
        // Named after its hash, so a new version of a model never meets the file of the old one.
        this.file = new File(folder(context), model.sha256() + ".litertlm");
    }

    static File folder(Context context) {
        return new File(context.getNoBackupFilesDir(), "models");
    }

    /** Returns how many bytes that freed. */
    static long deleteAll(Context context) {
        long freed = 0;
        File[] files = folder(context).listFiles();
        for (File each : files == null ? new File[0] : files) {
            long size = each.length();
            freed += each.delete() ? size : 0;
        }
        return freed;
    }

    @Override
    public synchronized String prepare(Consumer<String> progress) throws AiException {
        if (file.length() != model.bytes()) {
            fetch(progress);
        }
        close();
        progress.accept("Loading " + model.title());
        load(file);
        return model.title() + " on the graphics chip, " + ENGINE + ", file " + model.sha256().substring(0, 8);
    }

    /** Not private, so a test can see that a damaged file gives a message and not a crash. */
    void load(File from) throws AiException {
        Engine next = null;
        try {
            next = new Engine(new EngineConfig(from.getPath(), new Backend.GPU(), null, null, CONTEXT_TOKENS, null,
                    context.getCacheDir().getPath()));
            next.initialize();
            engine = next;
        } catch (RuntimeException | LinkageError fault) {
            if (next != null && next.isInitialized()) {
                next.close();
            }
            throw new AiException("The model could not be loaded: " + fault.getMessage(), false);
        }
    }

    @Override
    public synchronized Answer ask(Prompts.Prompt prompt, String question, int maxTokens) throws AiException {
        if (engine == null) {
            throw new AiException("The model is not loaded.", false);
        }
        // Without temperature always the likeliest word, so the same question gets the same answer.
        SamplerConfig sampler = prompt.temperature() == 0 ? new SamplerConfig(1, 1.0, 0.0, 0)
                : new SamplerConfig(40, 0.95, prompt.temperature(), 0);
        // A new conversation for each question, so that one item cannot steer the next.
        ConversationConfig config = new ConversationConfig(Contents.Companion.of(prompt.text()), List.of(), List.of(), sampler);
        try (Conversation talk = engine.createConversation(config)) {
            int most = (prompt.thinking() ? THINKING_TOKENS : 0) + maxTokens;
            return new Answer(talk.sendMessage(question, Map.of("enable_thinking", prompt.thinking()), null, null, null,
                    most).toString(), 0);
        } catch (RuntimeException fault) {
            throw new AiException("The model failed: " + fault.getMessage(), false);
        }
    }

    @Override
    public int atOnce() {
        return 1;
    }

    @Override
    public synchronized void close() {
        if (engine != null) {
            engine.close();
        }
        engine = null;
    }

    // ---- Fetching the model ----------------------------------------------------------------

    private void fetch(Consumer<String> progress) throws AiException {
        File part = new File(folder(context), model.sha256() + ".part");
        folder(context).mkdirs();
        if (part.length() > model.bytes()) {
            part.delete();
        }
        if (Door.isMetered(context)) {
            throw new AiException(model.title() + " must be fetched first. Connect to wifi and run again.", false);
        }
        if (folder(context).getUsableSpace() < model.bytes() - part.length() + SPARE_BYTES) {
            throw new AiException("There is not enough free storage for " + model.title() + ".", false);
        }
        try {
            if (part.length() < model.bytes()) {
                Door.model(model.name(), model.bytes(), part, have -> progress.accept(
                        "Fetching " + model.title() + ": " + have * 100 / model.bytes() + "%"));
            }
            progress.accept("Checking " + model.title());
            if (!hash(part).equals(model.sha256())) {
                part.delete();
                throw new AiException(model.title() + " is not the file that was expected, so it was thrown away. "
                        + "Run again.", false);
            }
        } catch (IOException stopped) {
            throw new AiException("Fetching " + model.title() + " stopped. Run again to carry on. "
                    + stopped.getMessage(), false);
        }
        if (!part.renameTo(file)) {
            throw new AiException("The file could not be put in its place.", false);
        }
    }

    static String hash(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        byte[] piece = new byte[1 << 20];
        try (InputStream in = new DigestInputStream(new FileInputStream(file), digest)) {
            while (in.read(piece) >= 0) {
                if (Thread.interrupted()) {
                    throw new IOException("Stopped.");
                }
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte each : digest.digest()) {
            hex.append(String.format(java.util.Locale.ROOT, "%02x", each));
        }
        return hex.toString();
    }
}
