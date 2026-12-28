// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.genai.common.DownloadCallback;
import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.common.GenAiException;
import com.google.mlkit.genai.prompt.Candidate;
import com.google.mlkit.genai.prompt.GenerateContentRequest;
import com.google.mlkit.genai.prompt.Generation;
import com.google.mlkit.genai.prompt.GenerationConfig;
import com.google.mlkit.genai.prompt.ModelConfig;
import com.google.mlkit.genai.prompt.ModelPreference;
import com.google.mlkit.genai.prompt.ModelReleaseStage;
import com.google.mlkit.genai.prompt.SystemInstruction;
import com.google.mlkit.genai.prompt.TextPart;
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Google's own AI, which Android keeps on the phone. The question stays on the phone, but Google's library sends
 * usage figures to Google. Android allows it only while the app is on the screen, and with a limit for each app.
 */
final class Nano implements Ai {
    private static final int ANSWER_SECONDS = 300;
    private static final int DOWNLOAD_SECONDS = 3600;
    private static final int THINKING_TOKENS = 2000;

    private final Models.Model model;
    private GenerativeModelFutures nano;
    private boolean takesInstructions;
    private boolean canThink;

    Nano(Models.Model model) {
        this.model = model;
    }

    /** A finished model goes before a preview, which Google may change, unless the preview is asked for by name. */
    @Override
    public synchronized String prepare(Consumer<String> progress) throws AiException {
        close();
        AiException problem = null;
        int[] stages = model.name().endsWith("-preview") ? new int[] {ModelReleaseStage.PREVIEW}
                : new int[] {ModelReleaseStage.STABLE, ModelReleaseStage.PREVIEW};
        for (int stage : stages) {
            GenerativeModelFutures link = open(stage);
            boolean keep = false;
            try {
                int status = await(link.checkStatus(), ANSWER_SECONDS);
                if (status == FeatureStatus.DOWNLOADABLE || status == FeatureStatus.DOWNLOADING) {
                    download(link, progress);
                    status = await(link.checkStatus(), ANSWER_SECONDS);
                }
                if (status != FeatureStatus.AVAILABLE) {
                    continue;
                }
                await(link.warmup(), ANSWER_SECONDS);
                takesInstructions = await(link.isSystemPromptAvailable(), ANSWER_SECONDS);
                canThink = await(link.isThinkingModeAvailable(), ANSWER_SECONDS);
                String name = await(link.getBaseModelName(), ANSWER_SECONDS);
                nano = link;
                keep = true;
                return model.title() + " (" + name + (stage == ModelReleaseStage.PREVIEW ? ", preview" : "") + ")";
            } catch (AiException failed) {
                problem = failed;
            } finally {
                if (!keep) {
                    link.getGenerativeModel().close();
                }
            }
        }
        throw problem != null ? problem : new AiException(model.title() + " is not on offer for this app on this phone.", false);
    }

    private GenerativeModelFutures open(int stage) {
        ModelConfig.Builder which = new ModelConfig.Builder();
        which.setReleaseStage(stage);
        which.setPreference(model.name().startsWith("full") ? ModelPreference.FULL : ModelPreference.FAST);
        GenerationConfig.Builder config = new GenerationConfig.Builder();
        config.setModelConfig(which.build());
        return GenerativeModelFutures.from(Generation.INSTANCE.getClient(config.build()));
    }

    private void download(GenerativeModelFutures link, Consumer<String> progress) throws AiException {
        progress.accept("Android is fetching " + model.title());
        await(link.download(new DownloadCallback() {
            @Override
            public void onDownloadProgress(long bytes) {
                progress.accept("Android is fetching " + model.title() + ": " + bytes / 1_000_000 + " MB");
            }
        }), DOWNLOAD_SECONDS);
    }

    @Override
    public synchronized Answer ask(Prompts.Prompt prompt, String question, int maxTokens) throws AiException {
        if (nano == null) {
            throw new AiException("The model is not ready.", false);
        }
        if (prompt.thinking() && !canThink) {
            throw new AiException(model.title() + " cannot think on this phone.", false);
        }
        GenerateContentRequest.Builder ask = takesInstructions
                ? new GenerateContentRequest.Builder(new SystemInstruction(prompt.text()), new TextPart(question))
                : new GenerateContentRequest.Builder(new TextPart(prompt.text() + "\n\n" + question));
        ask.setTemperature(prompt.temperature());
        if (prompt.temperature() == 0) {
            ask.setTopK(1);
        }
        ask.setEnableThinking(prompt.thinking());
        ask.setMaxOutputTokens((prompt.thinking() ? THINKING_TOKENS : 0) + maxTokens);
        List<Candidate> answers = await(nano.generateContent(ask.build()), ANSWER_SECONDS).getCandidates();
        return new Answer(answers.isEmpty() ? "" : answers.get(0).getText(), 0);
    }

    @Override
    public int atOnce() {
        return 1;
    }

    @Override
    public synchronized void close() {
        if (nano != null) {
            nano.getGenerativeModel().close();
        }
        nano = null;
    }

    private static <T> T await(ListenableFuture<T> answer, int seconds) throws AiException {
        try {
            return answer.get(seconds, TimeUnit.SECONDS);
        } catch (ExecutionException failed) {
            throw explain(failed.getCause());
        } catch (TimeoutException slow) {
            answer.cancel(true);
            throw new AiException("Google's AI took too long.", false);
        } catch (InterruptedException stopped) {
            answer.cancel(true); // The model is closed right after this.
            Thread.currentThread().interrupt();
            throw new AiException("Stopped.", false);
        }
    }

    private static AiException explain(Throwable cause) {
        if (!(cause instanceof GenAiException problem)) {
            return new AiException("Google's AI failed: " + cause, false);
        }
        int code = problem.getErrorCode();
        String words = switch (code) {
            case GenAiException.ErrorCode.BUSY -> "Google's AI is busy, or was asked too much too quickly.";
            case GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> "Android's daily limit for this app is reached.";
            case GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> "Google's AI only works while the bench is on the screen.";
            case GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE -> "The phone needs an update first.";
            case GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE -> "There is not enough free storage.";
            default -> "Google's AI failed: " + problem.getMessage();
        };
        return new AiException(words + " (code " + code + ")", code == GenAiException.ErrorCode.BUSY);
    }
}
