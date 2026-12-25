// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class NoticeRulesTest {
    static final long NOW = 1_800_000_000_000L;

    static Notice notice(String category, String title, String text) {
        Notice notice = new Notice("com.chat", "key", NOW - 10);
        notice.category = category;
        notice.title = title;
        notice.text = text;
        return notice;
    }

    static Notice chat(boolean group, Notice.Message... messages) {
        Notice notice = notice("msg", "Anna", "the newest one");
        notice.group = group;
        for (Notice.Message each : messages) {
            notice.messages.add(each);
        }
        return notice;
    }

    static Notice.Message from(String sender, String text, long sent) {
        return new Notice.Message(sender, text, sent, false);
    }

    private static List<LogEntry> entries(Notice notice) {
        return NoticeRules.entries(notice, GuardianRules.NONE, NOW);
    }

    private static LogEntry only(Notice notice) {
        List<LogEntry> entries = entries(notice);
        assertEquals(1, entries.size());
        return entries.get(0);
    }

    @Test
    public void aMessageFromAPersonIsShown() {
        LogEntry entry = only(chat(false, from("Anna", "Are you home?\nSecond line", NOW - 15)));
        assertEquals(LogEntry.Level.SHOW, entry.level);
        assertEquals("Anna", entry.who);
        assertEquals("", entry.sender);
        assertEquals("Are you home?", entry.line);
        assertEquals(NOW - 15, entry.sent);
        assertFalse(entry.own);
    }

    @Test
    public void aGroupIsForTheDigestAndSaysWhoWrote() {
        Notice group = chat(true, from("Anna", "one", NOW - 9), from("Bob", "two", NOW - 8));
        group.chat = "Dads";
        List<LogEntry> entries = entries(group);
        assertEquals(2, entries.size());
        assertEquals("Dads", entries.get(1).who);
        assertEquals("Bob", entries.get(1).sender);
        assertEquals(LogEntry.Level.DIGEST, entries.get(1).level);
    }

    @Test
    public void twoOtherPeopleInAChatWithANameMakeAGroupEvenIfTheAppDoesNotSaySo() {
        Notice two = chat(false, from("Anna", "one", NOW), from("Bob", "two", NOW));
        for (LogEntry each : entries(two)) {
            assertEquals("one person with a new name looks the same", LogEntry.Level.SHOW, each.level);
        }
        two.chat = "Dads";
        for (LogEntry each : entries(two)) {
            assertEquals(LogEntry.Level.DIGEST, each.level);
        }
    }

    @Test
    public void theOwnersReplyIsMarkedAndNothingIsDoneWithIt() {
        LogEntry reply = only(chat(false, new Notice.Message("", "On my way", NOW, true)));
        assertTrue(reply.own);
        assertEquals(LogEntry.Level.LEFT_ALONE, reply.level);
        assertEquals("On my way", reply.line);
    }

    @Test
    public void callsAndAlarmsRingAndKeepNoWords() {
        for (Notice.Kind kind : new Notice.Kind[] {Notice.Kind.CALL, Notice.Kind.ALARM}) {
            Notice call = chat(false, from("Anna", "words", NOW));
            call.kind = kind;
            LogEntry entry = only(call);
            assertEquals(LogEntry.Level.RING, entry.level);
            assertFalse(entry.hasWords());
        }
        Notice missed = notice("missed_call", "Anna", "Missed call");
        missed.kind = Notice.Kind.MISSED_CALL;
        assertEquals(LogEntry.Level.LEFT_ALONE, only(missed).level);
        assertFalse(only(missed).hasWords());
    }

    @Test
    public void codesSecretsAndWhatIsNotUnderstoodKeepNoWords() {
        LogEntry code = only(chat(false, from("Bank", "Your code is 482913", NOW)));
        assertEquals(LogEntry.Withheld.CODE, code.withheld);
        assertFalse(code.hasWords());
        assertEquals(LogEntry.Withheld.CODE, only(notice("", "482913 is your code", "")).withheld);

        Notice secret = notice("", "Title", "Text");
        secret.secret = true;
        assertFalse(only(secret).hasWords());
        Notice odd = notice("", "Title", "Text");
        odd.notUnderstood = true;
        assertEquals(LogEntry.Withheld.NOT_UNDERSTOOD, only(odd).withheld);
        assertFalse(only(odd).hasWords());
    }

    @Test
    public void noWordsAreKeptIfTheOwnersChoicesAreNotKnown() {
        for (LogEntry each : NoticeRules.entries(
                chat(false, from("Anna", "one", NOW), from("Anna", "two", NOW - 1)), null, NOW)) {
            assertFalse(each.hasWords());
            assertEquals(LogEntry.Withheld.CHOICES_UNREADABLE, each.withheld);
        }
    }

    @Test
    public void advertsAreForTheDigestAndTheUnknownIsLeftAlone() {
        assertEquals(LogEntry.Level.DIGEST, only(notice("promo", "Sale", "Now")).level);
        assertEquals(LogEntry.Level.DIGEST, only(notice("social", "Sale", "Now")).level);
        assertEquals(LogEntry.Level.LEFT_ALONE, only(notice("email", "Sale", "Now")).level);
        assertEquals(LogEntry.Level.LEFT_ALONE, only(notice("made up", "Sale", "Now")).level);
    }

    @Test
    public void emptyOnesAndOldMessagesAreIgnored() {
        assertTrue(entries(notice("", " \u200B", "\n\u3164\n")).isEmpty());
        assertTrue(entries(chat(false, from("Anna", "old", NOW - NoticeRules.KEEP_MS - 1))).isEmpty());
    }

    @Test
    public void aTimeThatMakesNoSenseIsReplaced() {
        assertEquals(NOW - 10, only(chat(false, from("Anna", "one", 0))).sent);
        assertEquals(NOW - 10, only(chat(false, from("Anna", "one", Long.MAX_VALUE))).sent);
        assertEquals(NOW - 10, only(chat(false, from("Anna", "one", Long.MIN_VALUE))).sent);
    }

    /** What decides whether a message is logged again is its two marks. */
    @Test
    public void aMessageIsKnownAgainWhateverItsAppChangesAroundIt() {
        LogEntry first = only(chat(false, from("Anna", "one", NOW - 5000)));
        Notice again = new Notice("com.chat", "another key", NOW - 1);
        again.title = "Anna (2 new)";
        again.messages.add(from("Anna", "one", NOW - 5000));
        assertEquals(first.mark, only(again).mark);
        assertTrue(first.hasTime());

        assertNotEquals(first.mark, only(chat(false, from("Anna", "one", NOW - 5001))).mark);
        assertNotEquals(first.mark, only(chat(false, from("Bob", "one", NOW - 5000))).mark);
        assertNotEquals(first.mark, only(chat(false, from("Anna", "two", NOW - 5000))).mark);
        assertNotEquals(first.mark, only(chat(false,
                new Notice.Message("Anna", "one", NOW - 5000, true))).mark);
    }

    @Test
    public void aMessageWithoutATrueTimeIsKnownWithoutIt() {
        for (long time : new long[] {0, -1, NOW / 1000, NOW + 2 * NoticeRules.DAY_MS,
                NOW + NoticeRules.DAY_MS / 2}) {
            LogEntry entry = only(chat(false, from("Anna", "one", time)));
            assertFalse("" + time, entry.hasTime());
            assertEquals("when it was posted", NOW - 10, entry.sent);
            Notice later = new Notice("com.chat", "key", NOW);
            later.messages.add(from("Anna", "one", time));
            later.title = "Anna";
            LogEntry again = only(later);
            assertTrue("" + time, again.hasTime() ? again.mark == entry.mark
                    : again.markWithoutTime == entry.markWithoutTime);
        }
    }

    @Test
    public void theSameWordsInAnotherChatWithoutATimeAreAnotherMessage() {
        Notice other = new Notice("com.chat", "another key", NOW - 10);
        other.title = "Bob";
        other.messages.add(from("", "ok", 0));
        assertNotEquals(only(other).markWithoutTime,
                only(chat(false, from("", "ok", 0))).markWithoutTime);
    }

    @Test
    public void anAppCannotWriteAmongOurOwnWords() {
        assertEquals("", only(notice("sent by you", "Title", "Text")).category);
        assertEquals("email", only(notice("email", "Title", "Text")).category);
    }

    @Test
    public void aCodeBehindTheLineThatIsKeptCountsToo() {
        assertEquals(LogEntry.Withheld.CODE,
                only(notice("", "Bank", "Sign in\nYour code is 482913")).withheld);
        LogEntry message = only(chat(false, from("Bank", "Hello\nYour code is 482913", NOW - 20)));
        assertEquals(LogEntry.Withheld.CODE, message.withheld);
        assertFalse(message.hasWords());
    }

    @Test
    public void aCodeAloneInATitleIsFoundButAPhoneNumberAsASenderIsNone() {
        assertEquals(LogEntry.Withheld.CODE, only(notice("", "482913", "Example Bank")).withheld);
        Notice chat = chat(false, from("0612345678", "Dinner?", NOW - 20));
        chat.title = "0612345678";
        assertEquals("Dinner?", only(chat).line);
    }

    @Test
    public void wordsAreCutShortAndMadeOneLine() {
        String wide = new String(new char[3000]).replace("\0", "😀");
        LogEntry entry = only(notice("", wide, "a\u202Eb\tc" + wide));
        assertEquals(LogEntry.LONGEST_NAME, entry.who.codePointCount(0, entry.who.length()));
        assertEquals(LogEntry.LONGEST_LINE, entry.line.codePointCount(0, entry.line.length()));
        assertTrue(entry.line, entry.line.startsWith("ab c"));
    }

    // ---- The owner's rules ---------------------------------------------------------------

    private static final long DADS = Notice.chatIdOf("com.chat", "dads");

    private static Notice group(Notice.Message... messages) {
        Notice group = chat(true, messages);
        group.chatId = DADS;
        return group;
    }

    private static Notice bob() {
        return group(from("Bob", "one", NOW - 9));
    }

    private static GuardianRules hiding() throws StoreException {
        return GuardianRules.NONE.withMayHide("com.chat", true);
    }

    private static GuardianRules hidingWith(LogEntry.Level level) throws StoreException {
        return hiding().withChat(new GuardianRules.Chat("com.chat", DADS, "Dads", true, level));
    }

    private static LogEntry first(Notice notice, GuardianRules rules) {
        return NoticeRules.entries(notice, rules, NOW).get(0);
    }

    private static boolean hidden(Notice notice, GuardianRules rules) {
        List<LogEntry> entries = NoticeRules.entries(notice, rules, NOW);
        boolean any = false;
        for (LogEntry each : entries) {
            assertNotEquals("nothing is hidden yet", LogEntry.Hiding.HIDDEN, each.hiding);
            assertFalse("the owner's own", each.own && each.hiding != LogEntry.Hiding.NO);
            any |= each.hiding == LogEntry.Hiding.WOULD_BE;
        }
        for (LogEntry each : entries) {
            assertTrue("all or nothing", !any || each.own || each.hiding == LogEntry.Hiding.WOULD_BE);
        }
        return any;
    }

    @Test
    public void onlyWhatIsForTheDigestOfAnAppThatMayHideWouldBeHidden() throws Exception {
        assertTrue(hidden(bob(), hiding()));
        assertTrue(hidden(group(from("Bob", "one", NOW - 9), new Notice.Message("", "me", NOW - 8, true)),
                hiding()));
        assertTrue(hidden(notice("promo", "Sale", "Now"), hiding()));
        assertTrue(hidden(notice("social", "Sale", "Now"), hiding()));

        assertFalse("only log", hidden(bob(), GuardianRules.NONE));
        assertFalse("rules not known", hidden(bob(), null));
        assertFalse("one person", hidden(chat(false, from("Anna", "one", NOW - 9)), hiding()));
        assertFalse("not clearly an advert", hidden(notice("recommendation", "Film", "Now"), hiding()));
        assertFalse(hidden(notice("email", "Sale", "Now"), hiding()));
        assertFalse(hidden(notice("", "Sale", "Now"), hiding()));
        assertFalse("only the owner's own", hidden(group(new Notice.Message("", "me", NOW, true)), hiding()));
    }

    @Test
    public void whatMustNeverBeMissedWouldNotBeHidden() throws Exception {
        assertFalse("a code among others", hidden(group(from("Bob", "one", NOW - 9),
                from("Bank", "Your code is 482913", NOW - 8)), hiding()));
        Notice odd = group(from("", "", NOW - 9), from("Bob", "one", NOW - 8));
        odd.title = "";
        assertFalse("something the log cannot show", hidden(odd, hiding()));
        for (Notice.Kind kind : new Notice.Kind[] {Notice.Kind.CALL, Notice.Kind.MISSED_CALL, Notice.Kind.ALARM}) {
            Notice call = bob();
            call.kind = kind;
            assertFalse(hidden(call, hiding()));
        }
        Notice lasting = bob();
        lasting.lasting = true;
        assertFalse(hidden(lasting, hiding()));
        Notice secret = bob();
        secret.secret = true;
        assertFalse(hidden(secret, hiding()));
        assertEquals("not even which chat", 0, first(secret, hiding()).chatId);
        Notice stays = bob();
        stays.mustStay = true;
        assertFalse(hidden(stays, hiding()));
        Notice guessed = chat(false, from("Ann", "one", NOW - 9), from("Bob", "two", NOW - 8));
        guessed.chat = "Dads";
        assertFalse("its app does not say that it is a group", hidden(guessed, hiding()));
        assertFalse("one too old for the log", hidden(group(from("Bob", "old", NOW - NoticeRules.KEEP_MS - 1),
                from("Bob", "one", NOW - 9)), hiding()));
        Notice unfold = notice("social", "Bank", "New message");
        unfold.behind = "Your code is 482913";
        assertFalse(hidden(unfold, hiding()));
        assertEquals(LogEntry.Withheld.CODE, only(unfold).withheld);
        Notice chat = bob();
        chat.behind = "Your code is 482913";
        assertFalse(hidden(chat, hiding()));
        Notice summary = bob();
        summary.summary = true;
        assertFalse(hidden(summary, hiding()));
    }

    @Test
    public void aChatGetsTheLevelTheOwnerChose() throws Exception {
        GuardianRules buzz = hidingWith(LogEntry.Level.BUZZ);
        assertEquals(LogEntry.Level.BUZZ, first(bob(), buzz).level);
        assertEquals(DADS, first(bob(), buzz).chatId);
        assertFalse(hidden(bob(), buzz));

        Notice sameName = bob();
        sameName.chatId = Notice.chatIdOf("com.chat", "someone who calls himself Dads");
        assertEquals("a name proves nothing", LogEntry.Level.DIGEST, first(sameName, buzz).level);
        sameName.chatId = 0;
        assertEquals(LogEntry.Level.DIGEST, first(sameName, buzz).level);

        Notice call = bob();
        call.kind = Notice.Kind.CALL;
        assertEquals(LogEntry.Level.RING, first(call, hidingWith(LogEntry.Level.DIGEST)).level);
    }

    /** A chat with one person has no good place to wait, whatever it was when the owner chose. */
    @Test
    public void aMessageFromOnePersonNeverGetsTheDigest() throws Exception {
        GuardianRules digest = hidingWith(LogEntry.Level.DIGEST);
        Notice person = chat(false, from("Anna", "one", NOW - 9));
        person.chatId = DADS;
        assertEquals(LogEntry.Level.SHOW, first(person, digest).level);
        assertFalse(hidden(person, digest));
        Notice plain = notice("msg", "Anna", "one");
        plain.chatId = DADS;
        assertEquals(LogEntry.Level.SHOW, first(plain, digest).level);
    }

    @Test
    public void aChatIsKnownByItsAppAndIdOnly() {
        assertEquals(0, Notice.chatIdOf("a", null));
        assertEquals(0, Notice.chatIdOf("a", ""));
        assertNotEquals(0, Notice.chatIdOf("a", " "));
        assertEquals(Notice.chatIdOf("a", "1"), Notice.chatIdOf("a", "1"));
        assertNotEquals(Notice.chatIdOf("a", "1"), Notice.chatIdOf("b", "1"));
    }
}
