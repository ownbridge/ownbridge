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
        /** Its text was longer than what was read. */
        final boolean cut;
        /** There is something else with it, such as a picture. */
        final boolean more;

        Message(String sender, String text, long sent, boolean own) {
            this(sender, text, sent, own, false);
        }

        Message(String sender, String text, long sent, boolean own, boolean cut) {
            this(sender, text, sent, own, cut, false);
        }

        Message(String sender, String text, long sent, boolean own, boolean cut, boolean more) {
            this.sender = sender;
            this.text = text;
            this.sent = sent;
            this.own = own;
            this.cut = cut;
            this.more = more;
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
    /** Not all of it was read, or it asks for attention in a special way. So it must not be hidden. */
    boolean mustStay;
    /** Android lets another app take it away. */
    boolean clearable = true;
    /** Its app draws it itself, so nobody can tell what is in it. */
    boolean ownLayout;
    /** Its app asked for a sound only the first time that it shows. */
    boolean oneSound;
    /** Its app put a small text above it, which is not kept. */
    boolean smallText;
    /** It is to go from the screen, so then the line must say what was not kept. */
    boolean toClear;
    /** There is more in it than words that are read, such as a picture. */
    boolean more;
    /** Words in it that are not in the log, but that may give away a login code. */
    String behind = "";
    /** It was already there when the Guardian woke. */
    boolean late;

    String title = "";
    String text = "";
    /** The longest text in it, which the owner sees when it is unfolded. If empty, {@link #text} is all. */
    String full = "";
    boolean fullIsCut;
    /** The name of the chat, if its app gives one. */
    String chat = "";
    boolean group;
    /**
     * Made of the app and Android's id for the chat, or 0 if its app gives none. The app chooses that id,
     * and someone who writes in the chat cannot. So a chat is known by this, and never by its name.
     */
    long chatId;
    /**
     * That id itself, which Android needs to open the chat, or empty. It can hold a phone number, so it goes nowhere
     * but in the Summary, see {@link SummaryItem#chatName}.
     */
    String chatName = "";
    /**
     * Made of the app and its own id for this kind of notification, such as its adverts, or 0. Android calls a kind
     * a channel.
     */
    long kindId;
    /** What its app calls that kind, or empty. */
    String kindName = "";
    final List<Message> messages = new ArrayList<>();

    /** A number, so that an id with a phone number in it is not kept as it is. */
    static long chatIdOf(String app, String id) {
        return id == null || id.isEmpty() ? 0 : LogEntry.markOf(app, "chat", id);
    }

    /** The same for a kind. */
    static long kindIdOf(String app, String id) {
        return id == null || id.isEmpty() ? 0 : LogEntry.markOf(app, "kind", id);
    }

    String fullest() {
        return ManyLines.longer(text, full);
    }

    /** One number for all of its words, to know whether it still says the same. */
    long said() {
        StringBuilder all = new StringBuilder();
        for (Message each : messages) {
            all.append(each.sent).append(' ').append(each.own).append(each.more).append('\n')
                    .append(LogEntry.markOf(each.sender, each.text)).append('\n');
        }
        return LogEntry.markOf(title, text, full, behind, chat, all.toString(), "" + more);
    }

    Notice(String app, String key, long posted) {
        this.app = app;
        this.key = key;
        this.posted = posted;
    }
}
