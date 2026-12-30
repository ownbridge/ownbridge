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

    /** Why a notification may go, or that it stays. */
    enum Why {
        STAYS,
        /** The owner put its app on Quiet. */
        QUIET,
        /** Clearing is on, and by the owner's lists it is not important. */
        LISTS
    }

    private ClearRules() {
    }

    /**
     * What the owner wants with it. The first that fits counts: what may never go stays, then Quiet, and then the
     * lists. If this order changes, the help pages must too.
     *
     * @param onQuiet its app is on Quiet now
     * @param clearing the owner has clearing on, and it can work
     * @param lists the owner's lists, or null if nobody can tell now what is on them. Then only Quiet clears
     */
    static Why decide(Notice notice, boolean canBeOpened, Set<String> hidden, boolean onQuiet, boolean clearing,
            OwnerLists lists) {
        if (!isOfAKindToGo(notice, canBeOpened, hidden)) {
            return Why.STAYS;
        }
        if (notice.secret) {
            return mayGoWithoutWords(notice, clearing, lists) ? Why.LISTS : Why.STAYS;
        }
        if (onQuiet) {
            return Why.QUIET;
        }
        return clearing && lists != null && !isWanted(notice.app, notice.kindId, notice.chatId, isChat(notice),
                notice.category, lists) ? Why.LISTS : Why.STAYS;
    }

    /**
     * Whether it is one that still shows and makes its sound while clearing is on.
     *
     * @param chat the id of its chat, or 0 if its app gives none
     */
    static boolean isWanted(String app, long kind, long chat, boolean isChat, String category, OwnerLists lists) {
        OwnerLists.Verdict verdict = lists.say(app, kind, chat);
        if (verdict == OwnerLists.Verdict.WHITE || isChat && chat == 0 && lists.hasChatOf(app)) {
            return true; // Without an id nobody can tell whether it is the chat that is on the white list.
        }
        // Or a calendar would tell of a meeting in silence.
        return isReminder(category) && verdict != OwnerLists.Verdict.BLACK;
    }

    /** That is what its app calls it. */
    static boolean isReminder(String category) {
        return category.equals("reminder") || category.equals("event");
    }

    /**
     * Whether it may go although none of its words may be kept, such as those of a login code. Then the Summary says
     * only which app it was, and when. That is for an app or a kind that the owner put on the black list, and never
     * for a chat.
     */
    static boolean mayGoWithoutWords(Notice notice, boolean clearing, OwnerLists lists) {
        return clearing && lists != null && !isChat(notice) && !lists.hasChatOf(notice.app)
                && lists.say(notice.app, notice.kindId, notice.chatId) == OwnerLists.Verdict.BLACK;
    }

    private static boolean isChat(Notice notice) {
        return !notice.messages.isEmpty() || notice.category.equals("msg");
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
        return isOfAKindToGo(notice, canBeOpened, hidden) && !notice.secret;
    }

    private static boolean isOfAKindToGo(Notice notice, boolean canBeOpened, Set<String> hidden) {
        return canBeOpened && hidden != null && !isHidden(notice, hidden) && notice.kind == Notice.Kind.OTHER
                && notice.clearable && !notice.lasting
                && !notice.mustStay && !notice.notUnderstood && !notice.ownLayout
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
     * @param withoutWords what {@link #mayGoWithoutWords} says about it
     */
    static boolean allIsThere(NoticeRules.Kept kept, List<Found> found, boolean withoutWords) {
        if (kept.withoutWords && withoutWords) { // Then a line that says so is all there is to have.
            return found.size() == 1 && (found.get(0).there == There.NEW || found.get(0).there == There.WAITS);
        }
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
