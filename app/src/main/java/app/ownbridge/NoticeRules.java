// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Decides, by plain rules and without AI, what the Guardian would do with a notification and which of
 * its words may be kept. Plain Java, and it must hold up against anything an app or a stranger makes.
 */
final class NoticeRules {
    static final long DAY_MS = 24 * 60 * 60 * 1000L;
    static final long KEEP_MS = 7 * DAY_MS;

    private NoticeRules() {
    }

    /**
     * The lines for the log: one for each message in it, or one for the whole. None if there is
     * nothing in it to see.
     *
     * @param wordsAllowed false if it is not known which apps the owner wants left out
     */
    static List<LogEntry> entries(Notice notice, boolean wordsAllowed, long now) {
        List<LogEntry> entries = new ArrayList<>();
        LogEntry.Withheld all = withheld(notice, wordsAllowed);
        if (notice.messages.isEmpty() || all == LogEntry.Withheld.CALL
                || all == LogEntry.Withheld.ALARM) {
            LogEntry.Withheld why = all != LogEntry.Withheld.NOTHING ? all
                    : LoginCodes.mayHold(notice.title, notice.text)
                            ? LogEntry.Withheld.CODE : LogEntry.Withheld.NOTHING;
            LogEntry entry = new LogEntry(notice.app, notice.title, "", firstLine(notice.text),
                    notice.category, level(notice), why, false, notice.late, now, notice.posted);
            if (why != LogEntry.Withheld.NOTHING || entry.hasWords()) {
                entries.add(entry);
            }
            return entries;
        }
        boolean group = isGroup(notice);
        for (Notice.Message each : notice.messages) {
            long sent = each.sent > 0 && each.sent <= now + DAY_MS ? each.sent : notice.posted;
            if (sent < now - KEEP_MS) {
                continue; // It would be too old for the log.
            }
            String chat = !notice.chat.isEmpty() ? notice.chat
                    : !notice.title.isEmpty() ? notice.title : each.sender;
            LogEntry.Withheld why = all != LogEntry.Withheld.NOTHING ? all
                    : LoginCodes.mayHold(chat, each.sender, each.text)
                            ? LogEntry.Withheld.CODE : LogEntry.Withheld.NOTHING;
            LogEntry.Level level = each.own ? LogEntry.Level.LEFT_ALONE
                    : group ? LogEntry.Level.DIGEST : LogEntry.Level.SHOW;
            LogEntry entry = new LogEntry(notice.app, chat, group && !each.own ? each.sender : "",
                    firstLine(each.text), notice.category, level, why, each.own, notice.late, now, sent);
            if (why != LogEntry.Withheld.NOTHING || entry.hasWords()) {
                entries.add(entry);
            }
        }
        return entries;
    }

    /** Why none of its words may be kept, whatever they are. */
    private static LogEntry.Withheld withheld(Notice notice, boolean wordsAllowed) {
        if (notice.kind == Notice.Kind.CALL || notice.kind == Notice.Kind.MISSED_CALL) {
            return LogEntry.Withheld.CALL;
        }
        if (notice.kind == Notice.Kind.ALARM) {
            return LogEntry.Withheld.ALARM;
        }
        if (notice.notUnderstood) {
            return LogEntry.Withheld.NOT_UNDERSTOOD;
        }
        if (notice.secret) {
            return LogEntry.Withheld.SECRET;
        }
        return wordsAllowed ? LogEntry.Withheld.NOTHING : LogEntry.Withheld.CHOICES_UNREADABLE;
    }

    /** For one without messages in it. What is not known for sure is left alone. */
    private static LogEntry.Level level(Notice notice) {
        if (notice.kind == Notice.Kind.CALL || notice.kind == Notice.Kind.ALARM) {
            return LogEntry.Level.RING;
        }
        if (notice.kind == Notice.Kind.MISSED_CALL || notice.notUnderstood || notice.lasting) {
            return LogEntry.Level.LEFT_ALONE;
        }
        switch (notice.category) {
            case "msg":
                return notice.group ? LogEntry.Level.DIGEST : LogEntry.Level.SHOW;
            case "promo":
            case "social":
            case "recommendation":
                return LogEntry.Level.DIGEST;
            default:
                return LogEntry.Level.LEFT_ALONE;
        }
    }

    /** Its app says so, or more than one other person wrote in it. */
    private static boolean isGroup(Notice notice) {
        Set<String> others = new HashSet<>();
        for (Notice.Message each : notice.messages) {
            if (!each.own) {
                others.add(each.sender);
            }
        }
        return notice.group || others.size() > 1;
    }

    /** The first line with something on it. */
    static String firstLine(String text) {
        for (String line : text.split("[\\n\\r\\u0085\\u2028\\u2029]")) {
            if (!OneLine.fromFile(line, 1).isEmpty()) {
                return line;
            }
        }
        return "";
    }
}
