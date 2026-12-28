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
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * An open model, such as Gemma or Qwen, that the bench keeps and runs itself, on the phone's graphics chip. Android's rule that its own AI
 * only works on screen does not hold for it.
 */
final class OpenModel implements Ai {
    /** For the report. It must be the version in build.gradle. */
    static final String ENGINE = "LiteRT-LM 0.19.0";
    private static final int CONTEXT_TOKENS = 4000;
    /** Thinking counts as output. This also stops a model that thinks in circles. */
    private static final int THINKING_TOKENS = 2000;

    private final Context context;
    private final Models.Model model;
    private final File file;
    private Engine engine;

    OpenModel(Context context, Models.Model model) {
        this.context = context;
        this.model = model;
        this.file = new ModelFiles(context).file(model);
    }

    @Override
    public synchronized String prepare(Consumer<String> progress) throws AiException {
        if (file.length() != model.bytes()) {
            throw new AiException(model.title() + " is not on the phone yet. Start it on the page Downloads.", false);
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
}
