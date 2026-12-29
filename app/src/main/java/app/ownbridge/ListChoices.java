// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the owner can put on the {@link OwnerLists}, made of what came in this week: chats from the log and kinds of
 * notification from the Summary. Also what the owner chose on the page "Rules", that was there before the lists.
 * Plain Java.
 */
final class ListChoices {
    /** The newest ones. What is on a list already does not count. */
    static final int MOST_CHATS = 100;
    static final int MOST_KINDS = 300;
    /** So that an app that makes up a new kind each time cannot push out the others. */
    static final int MOST_KINDS_OF_ONE_APP = 30;

    /** One thing from the page "Rules", and the list that it could go on. */
    static final class Offer {
        final OwnerLists.Entry entry;
        final boolean white;

        Offer(OwnerLists.Entry entry, boolean white) {
            this.entry = entry;
            this.white = white;
        }
    }

    private ListChoices() {
    }

    /** The chats that are on no list, the newest first. A chat without an id is not among them. */
    static List<OwnerLists.Entry> chats(List<LogEntry> newestFirst, GuardianRules rules, OwnerLists lists) {
        Map<Long, OwnerLists.Entry> chats = new LinkedHashMap<>();
        for (LogEntry each : newestFirst) {
            if (each.chatId == 0 || rules.leavesOut(each.app)) {
                continue;
            }
            OwnerLists.Entry before = chats.get(each.chatId);
            OwnerLists.Entry entry = OwnerLists.Entry.chat(each.app, each.chatId, each.who,
                    each.group || before != null && before.group);
            if (lists.of(entry) != OwnerLists.Verdict.NEITHER) {
                continue;
            }
            boolean better = before == null ? chats.size() < MOST_CHATS
                    : before.name.isEmpty() && !entry.name.isEmpty(); // Its newest line may have kept no words.
            if (better) {
                chats.put(each.chatId, entry);
            }
        }
        return new ArrayList<>(chats.values());
    }

    /** The kinds of notification that are on no list, the newest first. */
    static List<OwnerLists.Entry> kinds(List<SummaryItem> newestFirst, OwnerLists lists) {
        Map<String, OwnerLists.Entry> kinds = new LinkedHashMap<>();
        Map<String, Integer> ofApp = new HashMap<>();
        for (SummaryItem each : newestFirst) {
            OwnerLists.Entry entry = OwnerLists.Entry.kind(each.app, each.kindId, each.kindName);
            if (each.kindId == 0 || lists.of(entry) != OwnerLists.Verdict.NEITHER) {
                continue;
            }
            OwnerLists.Entry before = kinds.get(entry.key());
            if (before != null) {
                if (before.name.isEmpty() && !entry.name.isEmpty()) {
                    kinds.put(entry.key(), entry);
                }
            } else if (kinds.size() < MOST_KINDS
                    && ofApp.getOrDefault(each.app, 0) < MOST_KINDS_OF_ONE_APP) {
                ofApp.merge(each.app, 1, Integer::sum);
                kinds.put(entry.key(), entry);
            }
        }
        return new ArrayList<>(kinds.values());
    }

    /**
     * What the old choices could mean for the lists. A chat that was to ring or buzz, or a group that was not to be
     * hidden, was important. An app that could have something hidden was perhaps not, but the black list is for all of
     * the app, so that is for the owner to say. Nothing if the owner has answered already.
     */
    static List<Offer> offers(GuardianRules rules, OwnerLists lists) {
        List<Offer> offers = new ArrayList<>();
        if (lists.offerAnswered()) {
            return offers;
        }
        for (GuardianRules.Chat each : rules.chats()) {
            boolean important = each.level == LogEntry.Level.RING || each.level == LogEntry.Level.BUZZ
                    || each.group && each.level == LogEntry.Level.SHOW;
            if (important) {
                offers.add(new Offer(OwnerLists.Entry.chat(each.app, each.id, each.name, each.group), true));
            }
        }
        for (String app : rules.appsThatMayHide()) {
            offers.add(new Offer(OwnerLists.Entry.app(app), false));
        }
        offers.removeIf(each -> rules.leavesOut(each.entry.app)
                || lists.of(each.entry) != OwnerLists.Verdict.NEITHER);
        int room = Math.max(0, OwnerLists.MOST - lists.white().size() - lists.black().size());
        return offers.size() <= room ? offers : new ArrayList<>(offers.subList(0, room));
    }
}
