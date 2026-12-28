// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

/** The jobs that the AIs are tried on. Each has a list and prompts with the same name. */
enum Job {
    NOTIFICATIONS("notifications", "Notifications: how much it matters, 1 to 5, and what to do", 40, 60),
    EMAILS("emails", "Emails: triage, action and labels", 80, 90),
    QUESTIONS("questions", "Questions: size and tool", 40, 20),
    FILES("files", "Files: folders for a whole list at once", 1200, 1200),
    FILTER("secrets", "Filter: private words that the rules miss (phone only)", 200, 150);

    final String file;
    final String title;
    /** Room for the answer, without any thinking. */
    final int maxTokens;
    /** About how long each question is, in tokens, to guess the cost before a run. */
    final int usualTokens;

    Job(String file, String title, int maxTokens, int usualTokens) {
        this.file = file;
        this.title = title;
        this.maxTokens = maxTokens;
        this.usualTokens = usualTokens;
    }
}
