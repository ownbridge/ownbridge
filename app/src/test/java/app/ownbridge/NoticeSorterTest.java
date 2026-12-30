// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NoticeSorterTest {
    private static final long NOW = NoticeRulesTest.NOW;
    private final NoticeSorter sorter = new NoticeSorter(new ClearPlan());

    private int lines(Notice notice) {
        return sorter.sort(notice, GuardianRules.NONE, NOW).entries.size();
    }

    @Test
    public void anUpdateWithTheSameWordsComesOnce() {
        assertEquals(1, lines(NoticeRulesTest.notice("", "Mail", "One new")));
        assertEquals(0, lines(NoticeRulesTest.notice("", "Mail", "One new")));
        assertEquals(1, lines(NoticeRulesTest.notice("", "Mail", "Two new")));
        sorter.gone("key");
        assertEquals(1, lines(NoticeRulesTest.notice("", "Mail", "Two new")));
    }

    @Test
    public void aDownloadComesOnceHoweverItsWordsChange() {
        for (int i = 0; i < 100; i++) {
            Notice download = NoticeRulesTest.notice("progress", "File", i + " per cent");
            download.lasting = true;
            assertEquals(i == 0 ? 1 : 0, lines(download));
        }
    }

    @Test
    public void aCallThatKeepsCountingComesOnce() {
        for (int i = 0; i < 100; i++) {
            Notice call = NoticeRulesTest.notice("call", "Anna", "0:" + i);
            call.kind = Notice.Kind.CALL;
            assertEquals(i == 0 ? 1 : 0, lines(call));
        }
    }

    @Test
    public void wordsAfterACodeInTheSamePlaceAreNotMissed() {
        assertEquals(1, lines(NoticeRulesTest.notice("", "Bank", "Your code is 482913")));
        assertEquals(1, lines(NoticeRulesTest.notice("", "Bank", "You paid in the shop")));
    }

    @Test
    public void whatWentAwayWhileNobodyListenedIsNewWhenItComesBack() {
        assertEquals(1, lines(NoticeRulesTest.notice("", "Mail", "One new")));
        sorter.keepOnly(java.util.Collections.singleton("key"));
        assertEquals(0, lines(NoticeRulesTest.notice("", "Mail", "One new")));
        sorter.keepOnly(java.util.Collections.emptySet());
        assertEquals(1, lines(NoticeRulesTest.notice("", "Mail", "One new")));
    }

    /** Without its chats, "5 messages from 3 chats" would look like something new. */
    @Test
    public void aSummaryIsLeftOutAfterTheOthersWereCleared() {
        ClearPlan plan = new ClearPlan();
        NoticeSorter after = new NoticeSorter(plan);
        plan.cleared("child", "pack", 1, NOW);
        Notice summary = NoticeRulesTest.notice("msg", "WhatsApp", "3 messages");
        summary.summary = true;
        summary.pack = "pack";
        NoticeRules.Kept kept = after.sort(summary, GuardianRules.NONE, NOW);
        assertEquals(0, kept.entries.size() + kept.items.size());
        summary.pack = "other";
        assertEquals(1, after.sort(summary, GuardianRules.NONE, NOW).entries.size());
    }

    @Test
    public void aSummaryIsLeftOutOnlyIfTheOthersAreThere() {
        Notice summary = NoticeRulesTest.notice("msg", "WhatsApp", "3 messages");
        summary.pack = "pack";
        summary.summary = true;
        assertEquals(1, lines(summary));

        Notice child = new Notice("com.chat", "child", NOW);
        child.title = "Anna";
        child.pack = "pack";
        assertEquals(1, lines(child));
        summary.text = "4 messages";
        assertEquals(0, lines(summary));
        sorter.gone("child");
        assertEquals(1, lines(summary));
    }
}
