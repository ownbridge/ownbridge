// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.function.Consumer;

/** Claude, as a yardstick for the AIs on the phone. */
final class Claude implements Ai {
    /** Thinking counts as output, so this is also a limit on the cost of one question. */
    private static final int THINKING_TOKENS = 4000;
    private static final int AT_ONCE = 4;

    private final Models.Model model;
    private final String key;

    Claude(Models.Model model, String key) {
        this.model = model;
        this.key = key;
    }

    @Override
    public String prepare(Consumer<String> progress) {
        return model.title() + " (" + model.name() + ")";
    }

    @Override
    public int atOnce() {
        return AT_ONCE;
    }

    @Override
    public Answer ask(Prompts.Prompt prompt, String question, int maxTokens) throws AiException {
        try {
            Door.Reply reply = Door.claude(key, body(prompt, question, maxTokens));
            JSONObject said = new JSONObject(reply.body());
            if (reply.status() != 200) {
                throw refused(reply.status(), said);
            }
            if (said.optString("stop_reason").equals("max_tokens")) {
                throw new AiException("The answer did not fit in the room for it.", false);
            }
            JSONObject used = said.getJSONObject("usage");
            return new Answer(words(said), (used.getInt("input_tokens") * model.priceIn()
                    + used.getInt("output_tokens") * model.priceOut()) / 1_000_000);
        } catch (IOException noNetwork) {
            throw new AiException("Could not reach Claude. Is there internet?", true);
        } catch (JSONException odd) {
            throw new AiException("Claude's answer could not be read.", true);
        }
    }

    /** No temperature: the newer models do not take it. Sonnet and Opus always think, so they get the least effort. */
    private String body(Prompts.Prompt prompt, String question, int maxTokens) throws JSONException {
        JSONObject body = new JSONObject()
                .put("model", model.name())
                .put("max_tokens", THINKING_TOKENS + maxTokens)
                .put("system", prompt.text())
                .put("output_config", new JSONObject().put("effort", "low"))
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", question)));
        if (model.thinkingCanBeOff() && !prompt.thinking()) {
            body.put("thinking", new JSONObject().put("type", "disabled"));
        }
        return body.toString();
    }

    /** Only the words. Thinking comes in pieces of its own. */
    private static String words(JSONObject said) throws JSONException {
        StringBuilder words = new StringBuilder();
        JSONArray pieces = said.getJSONArray("content");
        for (int i = 0; i < pieces.length(); i++) {
            JSONObject piece = pieces.getJSONObject(i);
            if (piece.getString("type").equals("text")) {
                words.append(piece.getString("text"));
            }
        }
        return words.toString();
    }

    private static AiException refused(int status, JSONObject said) {
        JSONObject error = said.optJSONObject("error");
        String detail = error == null ? "" : " " + error.optString("message");
        return switch (status) {
            case 401, 403 -> new AiException("Anthropic does not accept the key." + detail, false);
            case 402 -> new AiException("There is no credit left." + detail, false);
            case 429 -> new AiException("Too many questions, or the spending limit is reached." + detail, true);
            default -> new AiException("Claude said no (" + status + ")." + detail, status >= 500);
        };
    }

    @Override
    public void close() {
        // Nothing is kept open.
    }
}
