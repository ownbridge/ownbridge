// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class ClearForecastTest {
    private static final long NOW = NoticeRulesTest.NOW;

    private final List<LogEntry> log = new ArrayList<>();
    private final List<SummaryItem> summary = new ArrayList<>();

    private void came(String app, String category, String text) {
        Notice notice = new Notice(app, app + text, NOW - 1_000 + log.size());
        notice.title = "Title";
        notice.text = text;
        notice.category = category;
        notice.kind = category.equals("call") ? Notice.Kind.CALL : Notice.Kind.OTHER;
        NoticeRules.Kept kept = NoticeRules.keep(notice, GuardianRules.NONE, NOW + log.size());
        log.addAll(kept.entries);
        if (!kept.withoutWords) {
            summary.addAll(kept.items);
        }
    }

    private void cameInChat(String app, String chat, String... texts) {
        Notice notice = new Notice(app, chat, NOW);
        notice.category = "msg";
        notice.title = chat;
        notice.chatName = chat + "@id";
        notice.chatId = Notice.chatIdOf(app, notice.chatName);
        long sent = NOW - 100;
        for (String each : texts) {
            notice.messages.add(new Notice.Message(chat, each, sent++, false));
        }
        notice.messages.add(new Notice.Message("", "My own", sent, true));
        NoticeRules.Kept kept = NoticeRules.keep(notice, GuardianRules.NONE, NOW);
        log.addAll(kept.entries);
        summary.addAll(kept.items);
    }

    private ClearForecast with(OwnerLists lists) {
        return new ClearForecast(log, summary, lists, app -> !app.equals("system"));
    }

    @Test
    public void itCountsWhatTheRulesWouldDo() throws Exception {
        came("shop", "", "Half price");
        came("shop", "", "Your parcel");
        came("mail", "email", "Letter");
        came("calendar", "event", "Dentist");
        came("phone", "call", "Ringing");
        came("bank", "", "Your login code is 482913");
        came("system", "", "Update");
        cameInChat("chat", "Anna", "One", "Two");
        ClearForecast none = with(OwnerLists.NONE);
        assertEquals("the shop, the mail and Anna", 5, none.cleared);
        assertEquals("the calendar, the call, the code and the phone itself", 4, none.stays);
        assertEquals("the most first, then by name", "chat", none.apps.get(0).app);
        assertEquals(2, none.apps.get(0).cleared);
        assertEquals("shop", none.apps.get(1).app);
        assertEquals("mail", none.apps.get(2).app);
        assertTrue(none.sentCodes.contains("bank") && none.sentCodes.size() == 1);

        OwnerLists lists = OwnerLists.NONE
                .with(OwnerLists.Entry.chat("chat", Notice.chatIdOf("chat", "Anna@id"), "Anna", false), true)
                .with(OwnerLists.Entry.app("calendar"), false);
        ClearForecast some = with(lists);
        assertEquals(4, some.cleared);
        assertEquals(5, some.stays);
        assertFalse(some.apps.stream().anyMatch(each -> each.app.equals("chat")));
        assertTrue(some.apps.stream().anyMatch(each -> each.app.equals("calendar")));
    }

    @Test
    public void codesCountAsTheyWouldGo() throws Exception {
        came("shop", "", "Your login code is 482913");
        cameInChat("chat", "Anna", "One", "Your login code is 604518", "Two");
        assertEquals("the chat stays as a whole", 0, with(OwnerLists.NONE).cleared);
        assertEquals(4, with(OwnerLists.NONE).stays);
        ClearForecast black = with(OwnerLists.NONE.with(OwnerLists.Entry.app("shop"), false)
                .with(OwnerLists.Entry.app("chat"), false));
        assertEquals("only the one from the shop", 1, black.cleared);
        assertEquals("shop", black.apps.get(0).app);
    }

    @Test
    public void ofNothingItSaysNothing() {
        ClearForecast nothing = with(OwnerLists.NONE);
        assertEquals(0, nothing.cleared + nothing.stays + nothing.apps.size() + nothing.sentCodes.size());
    }
}
