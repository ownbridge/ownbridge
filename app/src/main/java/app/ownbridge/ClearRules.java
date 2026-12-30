// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.List;
import java.util.Set;

/**
 * Decides whether a notification may be cleared from the screen. Clearing cannot be undone, so all of it must be in the
 * {@link SummaryBook} and saved, and at any doubt it stays. Plain Java, so all of it is tested on a computer.
 * {@link Clearer} does what it says.
 */
final class ClearRules {
    /** How the Summary has a message. */
    enum There {
        /** It came in just now. */
        NEW,
        /** It was here and still waits. */
        WAITS,
        /** It was here, and the owner saw it, put it away, or wants it later. */
        PUT_AWAY,
        /** Not at all, or not with the same words in the same chat. */
        NOT_THERE
    }

    /** One message of a notification, as the Summary has it. */
    static final class Found {
        final There there;
        final boolean own;
        /** Its app gave it a time that can be trusted, so that nobody can mistake it for another one. */
        final boolean hasTime;

        Found(There there, boolean own, boolean hasTime) {
            this.there = there;
            this.own = own;
            this.hasTime = hasTime;
        }
    }

    private ClearRules() {
    }

    /**
     * Whether one like this may ever be cleared, whatever the owner chose. Calls and alarms stay, and so does what is
     * going on, what its app or Android hides, and what was not read in full.
     *
     * @param canBeOpened the owner finds its app in the list of all apps. What is not there belongs to the phone
     * @param hidden what Android writes in the place of words that it hides, see {@link HiddenWords}. Null if nobody
     *     can tell, and then nothing goes
     */
    static boolean mayGo(Notice notice, boolean canBeOpened, Set<String> hidden) {
        return canBeOpened && hidden != null && !isHidden(notice, hidden) && notice.kind == Notice.Kind.OTHER && notice.clearable && !notice.lasting
                && !notice.mustStay && !notice.notUnderstood && !notice.secret && !notice.ownLayout
                && !notice.summary // The whole pack would go with it, also what we have not heard of yet.
                && !notice.late;
    }

    /**
     * Whether Android hides the words from us, as it does with login codes since version 15. For a chat it makes one
     * message without a name, sent at that very moment, so one like that counts too.
     */
    private static boolean isHidden(Notice notice, Set<String> hidden) {
        for (String each : hidden) {
            if (notice.text.contains(each) || notice.full.contains(each) || notice.behind.contains(each)
                    || notice.messages.stream().anyMatch(message -> message.text.contains(each))) {
                return true;
            }
        }
        if (notice.messages.size() != 1) {
            return false;
        }
        Notice.Message only = notice.messages.get(0);
        return !only.own && only.sender.trim().isEmpty() && only.sent >= notice.posted;
    }

    /**
     * Whether the Summary has all of it. A picture is not in there, but then the line says that there was more.
     *
     * @param found what became of each of {@link NoticeRules.Kept#items}, in the same order
     */
    static boolean allIsThere(NoticeRules.Kept kept, List<Found> found) {
        if (kept.withoutWords || kept.incomplete || found.isEmpty() || found.size() != kept.items.size()) {
            return false;
        }
        for (SummaryItem each : kept.items) {
            if (each.withheld != LogEntry.Withheld.NOTHING) {
                return false;
            }
        }
        Found last = null;
        boolean news = false;
        boolean allKnownByTime = true;
        for (Found each : found) {
            if (each.there == There.NOT_THERE) {
                return false;
            }
            if (!each.own) { // What the owner wrote says nothing about whether there is news.
                last = each;
                news |= each.there == There.NEW || each.there == There.WAITS;
                allKnownByTime &= each.hasTime;
            }
        }
        if (last == null) {
            return false;
        }
        // Without a time the last one can be somebody who says the same words again.
        return news ? last.hasTime || last.there != There.PUT_AWAY : allKnownByTime;
    }

    /** Whether it is a chat that brings something new. Then the rules for apps that post again do not count. */
    static boolean bringsNews(NoticeRules.Kept kept, List<Found> found) {
        return !kept.whole && found.stream().anyMatch(each -> !each.own && each.there == There.NEW);
    }
}
