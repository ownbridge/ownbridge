// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** What the page with the lists offers to put on them. */
public class ListChoicesTest {
    private static final long NOW = NoticeRulesTest.NOW;

    private static Notice notice(String app, String key, String title) {
        Notice notice = new Notice(app, key, NOW);
        notice.title = title;
        notice.text = "Words";
        return notice;
    }

    private static LogEntry inChat(String app, long chat, String who, boolean group) {
        return NoticeRules.entries(notice(app, "k", who), GuardianRules.NONE, NOW).get(0).inChat(chat, group);
    }

    private static SummaryItem ofKind(String app, long kind, String name) {
        Notice notice = notice(app, "k", "Title");
        notice.kindId = kind;
        notice.kindName = name;
        return NoticeRules.keep(notice, GuardianRules.NONE, NOW).items.get(0);
    }

    private static List<String> names(List<OwnerLists.Entry> entries) {
        List<String> names = new ArrayList<>();
        entries.forEach(each -> names.add(each.app + " " + each.id + " " + each.name));
        return names;
    }

    @Test
    public void everyChatWithAnIdIsThereOnceUnlessItIsOnTheList() throws Exception {
        List<LogEntry> log = Arrays.asList(inChat("a", 1, "", false), inChat("a", 2, "Dads", true),
                inChat("a", 1, "Anna", false), inChat("a", 0, "No id", false), inChat("out", 3, "Boss", false),
                inChat("a", 4, "Listed", false));
        GuardianRules rules = GuardianRules.NONE.withLeftOut("out", true, NOW);
        OwnerLists lists = OwnerLists.NONE.with(OwnerLists.Entry.chat("a", 4, "Listed", false), true);
        List<OwnerLists.Entry> chats = ListChoices.chats(log, rules, lists);
        assertEquals(Arrays.asList("a 1 Anna", "a 2 Dads"), names(chats));
        assertTrue(chats.get(1).group);
        List<LogEntry> many = new ArrayList<>();
        for (int i = 1; i < 500; i++) {
            many.add(inChat("a", i, "Chat " + i, false));
        }
        assertEquals(ListChoices.MOST_CHATS, ListChoices.chats(many, rules, OwnerLists.NONE).size());
    }

    @Test
    public void everyKindIsThereOnceAndOneAppCannotFillThePage() throws Exception {
        List<SummaryItem> items = new ArrayList<>(Arrays.asList(ofKind("uber", 1, ""), ofKind("uber", 0, "None"),
                ofKind("uber", 1, "Adverts"), ofKind("uber", 2, "Rides")));
        OwnerLists lists = OwnerLists.NONE.with(OwnerLists.Entry.kind("uber", 2, "Rides"), true);
        assertEquals(Arrays.asList("uber 1 Adverts"), names(ListChoices.kinds(items, lists)));
        for (int i = 1; i < 500; i++) {
            items.add(0, ofKind("flood", i, "Kind " + i));
        }
        List<OwnerLists.Entry> kinds = ListChoices.kinds(items, lists);
        assertEquals(ListChoices.MOST_KINDS_OF_ONE_APP + 1, kinds.size());
        assertEquals("uber", kinds.get(kinds.size() - 1).app);
    }

    @Test
    public void oldChoicesAreOfferedUntilTheOwnerHasAnswered() throws Exception {
        GuardianRules rules = GuardianRules.NONE.withMayHide("bolt", true)
                .withChat(new GuardianRules.Chat("a", 1, "Anna", false, LogEntry.Level.BUZZ))
                .withChat(new GuardianRules.Chat("a", 2, "Dads", true, LogEntry.Level.SHOW))
                .withChat(new GuardianRules.Chat("a", 3, "As usual", false, LogEntry.Level.SHOW))
                .withChat(new GuardianRules.Chat("a", 4, "Dull", true, LogEntry.Level.DIGEST))
                .withChat(new GuardianRules.Chat("a", 5, "Loud", true, LogEntry.Level.RING));
        List<String> offered = new ArrayList<>();
        OwnerLists lists = OwnerLists.NONE;
        for (ListChoices.Offer each : ListChoices.offers(rules, lists)) {
            offered.add(each.entry.app + " " + each.entry.name + " " + each.white);
            lists = lists.with(each.entry, each.white); // Each can really go there.
        }
        assertEquals(Arrays.asList("a Anna true", "a Dads true", "a Loud true", "bolt  false"), offered);
        assertEquals("they are there now", Collections.emptyList(), ListChoices.offers(rules, lists));
        assertEquals(Collections.emptyList(), ListChoices.offers(rules, OwnerLists.NONE.withOfferAnswered()));
        assertEquals(Collections.emptyList(), ListChoices.offers(GuardianRules.NONE, OwnerLists.NONE));
        GuardianRules many = GuardianRules.NONE;
        for (int i = 1; i <= OwnerLists.MOST + 50; i++) {
            many = many.withChat(new GuardianRules.Chat("a", i, "", true, LogEntry.Level.BUZZ));
        }
        assertEquals("only what fits", OwnerLists.MOST - 4, ListChoices.offers(many, OwnerLists.NONE
                .with(OwnerLists.Entry.app("b"), true).with(OwnerLists.Entry.app("c"), true)
                .with(OwnerLists.Entry.app("d"), false).with(OwnerLists.Entry.app("e"), false)).size());
    }
}
