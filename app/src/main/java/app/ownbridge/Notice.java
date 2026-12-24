// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.List;

/**
 * What the Guardian copies out of one notification, before anything is decided. It lives in memory
 * for a moment and is never saved. All of its words are a stranger's. Plain Java: {@link NoticeReader}
 * fills it, {@link NoticeRules} judges it.
 */
final class Notice {
    /** One message inside a chat notification. */
    static final class Message {
        final String sender;
        final String text;
        final long sent;
        final boolean own;

        Message(String sender, String text, long sent, boolean own) {
            this.sender = sender;
            this.text = text;
            this.sent = sent;
            this.own = own;
        }
    }

    /** What it is, where that decides everything. */
    enum Kind { CALL, MISSED_CALL, ALARM, OTHER }

    final String app;
    /** Android's name for this one notification. It stays the same when the app changes it. */
    final String key;
    final long posted;

    Kind kind = Kind.OTHER;
    String category = "";
    /** Android's name for the pack this one is in, or empty. */
    String pack = "";
    /** It only sums up the others in its pack. */
    boolean summary;
    /** It stays for as long as something goes on: a download, music, a route. */
    boolean lasting;
    /** Its app asked not to show it on a locked screen at all. */
    boolean secret;
    /** Its app made it in a way that could not be read. */
    boolean notUnderstood;
    /** It was already there when the Guardian woke. */
    boolean late;

    String title = "";
    String text = "";
    /** The name of the chat, if its app gives one. */
    String chat = "";
    boolean group;
    final List<Message> messages = new ArrayList<>();

    Notice(String app, String key, long posted) {
        this.app = app;
        this.key = key;
        this.posted = posted;
    }
}
