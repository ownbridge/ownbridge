// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Arrays;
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
    /** A time before this, in 2001, is no time in milliseconds. */
    private static final long EARLIEST = 1_000_000_000_000L;
    private static final long CLOCKS_DIFFER_MS = 5 * 60 * 1000L;
    private static final Set<String> KNOWN = new HashSet<>(Arrays.asList("alarm", "call", "email",
            "err", "event", "location_sharing", "missed_call", "msg", "navigation", "progress", "promo",
            "recommendation", "reminder", "service", "social", "status", "stopwatch", "sys", "transport",
            "workout"));

    /** What is kept of one notification: by the log, and by the Summary. */
    static final class Kept {
        /** For the log: one line for each message in it, or one for the whole. */
        List<LogEntry> entries = new ArrayList<>();
        /** The same for the Summary, with the words in full. None if it is not something to read later. */
        final List<SummaryItem> items = new ArrayList<>();
        /** They are the notification itself, and not messages in it. */
        boolean whole;
        /** It says what it said before, and never went away meanwhile. Only the {@link NoticeSorter} can tell. */
        boolean again;
        /** Not all of it is in {@link #items}, or not in full. A picture does not count, because its line says so. */
        boolean incomplete;
        /** No words of it may be kept, so there is nothing to read later. It stays on the screen. */
        boolean withoutWords;
        /** It was not showing a moment ago. Only the {@link NoticeSorter} can tell. */
        boolean appeared;
    }

    private NoticeRules() {
    }

    /** Only the lines for the log. */
    static List<LogEntry> entries(Notice notice, GuardianRules rules, long now) {
        return keep(notice, rules, now).entries;
    }

    /**
     * What is kept of it. Nothing if there is nothing in it to see.
     *
     * @param rules what the owner decided, or null if that is not known. Then no words are kept, because
     *     nobody can tell which apps the owner wants left out, and nothing may be hidden
     */
    static Kept keep(Notice notice, GuardianRules rules, long now) {
        Kept kept = new Kept();
        List<LogEntry> entries = kept.entries;
        boolean toReadLater = isToReadLater(notice);
        LogEntry.Withheld all = withheld(notice, rules != null);
        if (notice.messages.isEmpty() || all == LogEntry.Withheld.CALL
                || all == LogEntry.Withheld.ALARM) {
            LogEntry.Withheld why = all != LogEntry.Withheld.NOTHING ? all
                    : LoginCodes.mayHold(notice.text, notice.title)
                            || LoginCodes.mayHold(notice.behind, notice.title)
                            || LoginCodes.mayHold(notice.full, notice.title)
                            || LoginCodes.mayHold(notice.title) // Here the title may be the code.
                            ? LogEntry.Withheld.CODE : LogEntry.Withheld.NOTHING;
            String line = why == LogEntry.Withheld.NOTHING ? firstLine(notice.text) : "";
            LogEntry entry = new LogEntry(notice.app, notice.title, "", line, category(notice),
                    level(notice, rules), why, false, notice.late, now, notice.posted,
                    LogEntry.markOf(notice.app, "whole", line, "" + notice.posted), 0)
                    .inChat(chatOf(notice, all), notice.group);
            if (why != LogEntry.Withheld.NOTHING || entry.hasWords()) {
                entries.add(entry);
                if (toReadLater) {
                    kept.items.add(SummaryItem.ofWhole(notice, entry));
                }
            }
            kept.withoutWords = why != LogEntry.Withheld.NOTHING;
            kept.incomplete = entries.isEmpty() || notice.fullIsCut || !holdsAll(notice.fullest(), notice.more)
                    || isCut(notice.title);
            kept.whole = true;
            kept.entries = marked(notice, entries, rules, entries.isEmpty());
            return kept;
        }
        boolean somethingIsMissing = LoginCodes.mayHold(notice.behind, notice.title);
        boolean group = isGroup(notice);
        for (Notice.Message each : notice.messages) {
            if (each.sent >= EARLIEST && each.sent < now - KEEP_MS) {
                somethingIsMissing = true;
                continue; // It would be too old for the log.
            }
            LogEntry entry = entryOf(notice, each, group, all, rules, now);
            if (entry.withheld != LogEntry.Withheld.NOTHING || entry.hasWords()) {
                entries.add(entry);
                if (toReadLater) {
                    kept.items.add(SummaryItem.ofMessage(notice, each, entry));
                }
                kept.incomplete |= each.cut || !holdsAll(each.text, each.more);
            } else {
                somethingIsMissing = true;
            }
        }
        kept.incomplete |= somethingIsMissing;
        kept.entries = marked(notice, entries, rules, somethingIsMissing);
        return kept;
    }

    /** Whether the Summary can hold all of this text. Without any words there must be a picture instead. */
    private static boolean holdsAll(String text, boolean more) {
        ManyLines kept = new ManyLines(text, SummaryItem.LONGEST_TEXT);
        return !kept.cut && (more || !kept.words.isEmpty());
    }

    private static boolean isCut(String title) {
        return !OneLine.fromFile(title, Integer.MAX_VALUE).equals(OneLine.fromFile(title, LogEntry.LONGEST_NAME));
    }

    /**
     * Whether it goes in the Summary. Not a call or an alarm, and not what is going on, such as music or a download:
     * those stay on the screen. Messages always do, whatever else their app says about them.
     */
    private static boolean isToReadLater(Notice notice) {
        return notice.kind == Notice.Kind.OTHER && (!notice.lasting || !notice.messages.isEmpty());
    }

    /**
     * Marks the lines if the notification would be hidden by the owner's rules. It can only be hidden as a
     * whole, so all that others wrote in it must be for the digest, and all of it must be in the log. If
     * there is any doubt it is not hidden. Whether the log really keeps all of it is for the log to say,
     * see {@link ShadowLog#addAll}.
     */
    private static List<LogEntry> marked(Notice notice, List<LogEntry> entries, GuardianRules rules,
            boolean somethingIsMissing) {
        if (rules == null || somethingIsMissing || !rules.mayHide(notice.app) || !isOfAKindToHide(notice)) {
            return entries;
        }
        boolean fromOthers = false;
        for (LogEntry each : entries) {
            fromOthers |= !each.own;
            if (each.withheld != LogEntry.Withheld.NOTHING
                    || !each.own && each.level != LogEntry.Level.DIGEST) {
                return entries;
            }
        }
        if (fromOthers) {
            entries.replaceAll(each -> each.own ? each : each.with(LogEntry.Hiding.WOULD_BE));
        }
        return entries;
    }

    /** Clearly a chat, an advert or a social notice, and by itself: no summary, and nothing that lasts. */
    private static boolean isOfAKindToHide(Notice notice) {
        boolean chat = !notice.messages.isEmpty() || notice.category.equals("msg");
        return notice.kind == Notice.Kind.OTHER && !notice.summary && !notice.lasting && !notice.notUnderstood
                && !notice.secret && !notice.mustStay
                // Only if its app says that it is a group. What we make of it ourselves can be wrong.
                && (chat ? notice.group
                        : notice.category.equals("promo") || notice.category.equals("social"));
    }

    /**
     * Not even a number is kept about the chat if its app wants none of it seen. While the owner's rules are not known
     * it is, or that message could not find its place once they are known again.
     */
    private static long chatOf(Notice notice, LogEntry.Withheld all) {
        return all == LogEntry.Withheld.NOTHING || all == LogEntry.Withheld.CHOICES_UNREADABLE ? notice.chatId : 0;
    }

    private static LogEntry entryOf(Notice notice, Notice.Message message, boolean group,
            LogEntry.Withheld all, GuardianRules rules, long now) {
        String chat = !notice.chat.isEmpty() ? notice.chat
                : !notice.title.isEmpty() ? notice.title : message.sender;
        LogEntry.Withheld why = all != LogEntry.Withheld.NOTHING ? all
                : LoginCodes.mayHold(message.text, chat, message.sender)
                        ? LogEntry.Withheld.CODE : LogEntry.Withheld.NOTHING;
        boolean keep = why == LogEntry.Withheld.NOTHING;
        String line = keep ? firstLine(message.text) : "";
        String sender = keep ? message.sender : "";
        String own = message.own ? "own" : "other";

        // Not the name of the chat, because some apps put a count of new messages in it. A message can
        // be a little ahead of its own notification, as no two clocks agree. But where Android hides
        // words from us, it puts one message without a name in their place, with a new time at every
        // change. That time says nothing.
        boolean usable = message.sent >= EARLIEST && message.sent <= now + DAY_MS;
        long withoutTime = LogEntry.markOf(notice.app, "no time", notice.key, sender, line, own);
        long mark = usable ? LogEntry.markOf(notice.app, "message", sender, line, own, "" + message.sent)
                : withoutTime;
        boolean hidden = message.sent >= notice.posted && !message.own
                && message.sender.trim().isEmpty() && notice.messages.size() == 1;
        boolean trusted = usable && !hidden && message.sent <= notice.posted + CLOCKS_DIFFER_MS;
        LogEntry.Level level = message.own ? LogEntry.Level.LEFT_ALONE
                : chatLevel(notice, group, rules);
        // In a chat with one person the name is above it already. If it is not, nobody would know who wrote this.
        boolean named = group || !isNameOf(chat, sender.trim());
        return new LogEntry(notice.app, chat, named && !message.own ? sender : "", line,
                category(notice), level, why, message.own, notice.late, now,
                trusted ? Math.min(message.sent, notice.posted) : notice.posted, mark, trusted ? 0 : withoutTime)
                .inChat(chatOf(notice, all), group);
    }

    /** Whether the chat is called after this person. Some apps put a count behind that, such as "Anna (2 messages)". */
    private static boolean isNameOf(String chat, String person) {
        String title = chat.trim();
        if (!title.startsWith(person)) {
            return false;
        }
        String rest = title.substring(person.length()).trim();
        return rest.isEmpty() || rest.startsWith("(");
    }

    /** What the owner chose for this chat, or else what is usual. */
    private static LogEntry.Level chatLevel(Notice notice, boolean group, GuardianRules rules) {
        LogEntry.Level usual = usualLevel(group);
        return rules == null ? usual : rules.levelOf(notice.app, notice.chatId, group, usual);
    }

    static LogEntry.Level usualLevel(boolean group) {
        return group ? LogEntry.Level.DIGEST : LogEntry.Level.SHOW;
    }

    /** Only Android's own words, because the page shows it among ours and an app can write anything. */
    private static String category(Notice notice) {
        return KNOWN.contains(notice.category) ? notice.category : "";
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
    private static LogEntry.Level level(Notice notice, GuardianRules rules) {
        if (notice.kind == Notice.Kind.CALL || notice.kind == Notice.Kind.ALARM) {
            return LogEntry.Level.RING;
        }
        if (notice.kind == Notice.Kind.MISSED_CALL || notice.notUnderstood || notice.lasting) {
            return LogEntry.Level.LEFT_ALONE;
        }
        switch (notice.category) {
            case "msg":
                return chatLevel(notice, notice.group, rules);
            case "promo":
            case "social":
            case "recommendation":
                return LogEntry.Level.DIGEST;
            default:
                return LogEntry.Level.LEFT_ALONE;
        }
    }

    /**
     * Its app says so, or the chat has a name of its own and more than one other person wrote in it.
     * Without such a name it can be one person, whose name was changed between two messages.
     */
    private static boolean isGroup(Notice notice) {
        Set<String> others = new HashSet<>();
        for (Notice.Message each : notice.messages) {
            if (!each.own) {
                others.add(each.sender);
            }
        }
        return notice.group || !notice.chat.trim().isEmpty() && others.size() > 1;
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
