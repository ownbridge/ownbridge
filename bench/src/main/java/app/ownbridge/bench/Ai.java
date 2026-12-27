// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.function.Consumer;

/**
 * Any AI that answers one question and forgets it again. All methods except atOnce may take long, so never on the
 * main thread.
 */
interface Ai extends AutoCloseable {
    /** @param cost in US dollars, 0 on the phone itself */
    record Answer(String text, double cost) { }

    /** Gets ready, and returns the exact name of what will answer. */
    String prepare(Consumer<String> progress) throws AiException;

    Answer ask(Prompts.Prompt prompt, String question, int maxTokens) throws AiException;

    /** How many questions may be asked at the same moment. */
    int atOnce();

    /** Lets go of the memory of the model. */
    @Override
    void close();

    /** The message is for the person who uses the bench. */
    final class AiException extends Exception {
        /** True if the same question may well work a little later. */
        final boolean busy;

        AiException(String message, boolean busy) {
            super(message);
            this.busy = busy;
        }
    }
}
