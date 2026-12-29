// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.Person;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

/** The Guardian's log on a virtual phone, with Android's real notifications and real key store. */
@RunWith(AndroidJUnit4.class)
public class GuardianLogTest {
    private static final String SHELL = "com.android.shell";

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    @After
    public void startEmpty() throws Exception {
        access(false);
        until("still connected", () -> Guardian.connectedNow() == null);
        GuardianLog.whileStill(context, LockedStorage.working(context)::erase);
        StoreWatch.look(context);
        until("the store is still in trouble", () -> StoreWatch.last() == StoreTrouble.NONE);
        Guardian.startOver(context);
    }

    @Test
    public void aNotificationIsLoggedOnceHoweverOftenItIsPosted() throws Exception {
        awake();
        for (int i = 0; i < 3; i++) {
            post("A_title", "log-once", "Some_words");
        }
        until("it was not logged", () -> lines("Some_words") == 1);
        SystemClock.sleep(500);
        assertEquals(1, lines("Some_words"));
        LogEntry entry = fromShell().get(0);
        assertEquals("A_title", entry.who);
        assertEquals(LogEntry.Level.LEFT_ALONE, entry.level);
        assertFalse(entry.late);

        // Let go and connected again, it finds the same one still showing.
        access(false);
        until("still connected", () -> Guardian.connectedNow() == null);
        awake();
        SystemClock.sleep(1000);
        assertEquals(1, lines("Some_words"));
    }

    @Test
    public void whatIsShowingWhenItWakesIsLoggedAsLate() throws Exception {
        post("Early", "log-late", "Before_it_woke");
        // The command is done before Android shows it.
        until("it is not showing", () -> shell("cmd notification list").contains("log-late"));
        awake();
        until("it was not found", () -> lines("Before_it_woke") == 1);
        for (LogEntry each : fromShell()) {
            assertTrue(each.late || !each.line.equals("Before_it_woke"));
        }
    }

    @Test
    public void aLoginCodeKeepsNoWords() throws Exception {
        awake();
        post("Bank", "log-code", "Your_code_is_482913");
        until("it was not logged", () -> !fromShell().isEmpty());
        for (LogEntry each : GuardianLog.settled(context)) {
            assertFalse(each.line.contains("482913") || each.who.contains("482913"));
        }
    }

    @Test
    public void anAppThatIsLeftOutLeavesNothing() throws Exception {
        awake();
        assertEquals("", change(done ->
                GuardianLog.leaveOut(context, SHELL, true, true, done)));
        int before = Guardian.seen();
        post("Work", "log-left-out", "Not_for_the_log");
        until("it was not seen", () -> Guardian.seen() > before);
        SystemClock.sleep(500);
        assertTrue(fromShell().isEmpty());
    }

    @Test
    public void whatWasErasedDoesNotComeBackFromTheScreen() throws Exception {
        awake();
        post("Title", "log-erase", "To_be_erased");
        until("it was not logged", () -> lines("To_be_erased") == 1);
        assertEquals("", change(done -> GuardianLog.erase(context, done)));
        assertEquals(0, lines("To_be_erased"));

        access(false);
        until("still connected", () -> Guardian.connectedNow() == null);
        awake();
        post("Title", "log-after", "After_erasing");
        until("it does not go on", () -> lines("After_erasing") == 1);
        assertEquals(0, lines("To_be_erased"));
    }

    @Test
    public void erasingAllLockedStorageTakesTheLogWithItAndANewOneWorks() throws Exception {
        awake();
        post("Title", "log-all", "In_the_old_store");
        until("it was not logged", () -> lines("In_the_old_store") == 1);
        GuardianLog.whileStill(context, LockedStorage.working(context)::erase);
        assertEquals(0, lines("In_the_old_store"));
        post("Title", "log-new", "In_the_new_store");
        until("it does not go on", () -> lines("In_the_new_store") == 1);
        assertEquals(0, LockedStorage.working(context).records().list().unreadable);
    }

    // ---- Android lost the key of the store --------------------------------------------------

    /** As after an update that lost the key: the app starts again and finds it gone. */
    private void loseTheKey() throws Exception {
        GuardianLog.settled(context); // So nothing is still waiting to be saved.
        LockedKeys.delete(LockedStorage.working(context).keyAlias());
        LockedStorage.restart();
        StoreWatch.look(context);
        until("it was not noticed", () -> StoreWatch.last() == StoreTrouble.GONE);
    }

    private GuardianLog.Look look() throws InterruptedException {
        CountDownLatch finished = new CountDownLatch(1);
        GuardianLog.Look[] seen = new GuardianLog.Look[1];
        GuardianLog.look(context, found -> {
            seen[0] = found;
            finished.countDown();
        });
        assertTrue(finished.await(10, java.util.concurrent.TimeUnit.SECONDS));
        return seen[0];
    }

    @Test
    public void afterALostKeyNoWordsAreKeptUntilTheOwnerSettlesTheApps() throws Exception {
        awake();
        assertEquals("", change(done -> GuardianLog.leaveOut(context, SHELL, true, false, done)));
        loseTheKey();
        assertFalse("the page says so", look().trouble.isEmpty());
        assertEquals("a lost key is no fault of the Guardian's", GuardianState.Status.AWAKE,
                Guardian.status(context));

        assertTrue(GuardianLog.startStoreAgain(context));
        assertEquals("the owner is asked at once, not after the first message", RuleBook.State.LOST,
                look().rulesState);
        post("Secret_title", "log-lost", "Of_an_app_left_out");
        until("it does not go on", () -> fromShell().size() == 1);
        LogEntry kept = fromShell().get(0);
        assertEquals(LogEntry.Withheld.CHOICES_UNREADABLE, kept.withheld);
        assertEquals("", kept.line + kept.who + kept.sender);

        LockedStorage.restart();
        assertNull("also when the app starts again", look().rules);
        assertEquals("", change(done -> GuardianLog.startRulesAgain(context, done)));
        post("Title", "log-settled", "After_settling");
        until("words are not kept again", () -> lines("After_settling") == 1);
        LockedStorage.restart();
        assertNotNull(look().rules);
    }

    @Test
    public void startingAgainErasesNothingIfTheStoreOpens() throws Exception {
        awake();
        post("Title", "log-keep", "Still_good");
        until("it was not logged", () -> lines("Still_good") == 1);
        LockedStorage.restart();
        assertFalse(GuardianLog.startStoreAgain(context));
        assertEquals(1, lines("Still_good"));
        assertNotNull(look().rules);
    }

    @Test
    public void homeSaysThatTheStorageIsLostAndLeadsToIt() throws Exception {
        awake();
        GuardianLog.settled(context); // Makes the store.
        loseTheKey();
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            Waits.until(home, "no warning", activity ->
                    activity.findViewById(R.id.news).isShown()
                            && saying(activity.findViewById(R.id.news),
                            activity.getString(R.string.store_trouble_warning)) != null
                            && saying(activity.findViewById(R.id.info_services), "Needs you") != null);
            HelpTest.leadsTo(StorageActivity.class, home, activity -> activity.findViewById(R.id.news));
            assertTrue(GuardianLog.startStoreAgain(context));
            StoreWatch.look(context);
            // The rules went with the store, and that is the next thing to settle.
            Waits.until(home, "it does not say that the rules are lost", activity ->
                    saying(activity.findViewById(R.id.news), activity.getString(R.string.news_rules_lost)) != null
                            && saying(activity.findViewById(R.id.info_services), "Needs you") != null);
            HelpTest.leadsTo(GuardianLogActivity.class, home, activity -> activity.findViewById(R.id.news));
            assertEquals("", change(done -> GuardianLog.startRulesAgain(context, done)));
            Waits.until(home, "the warning stays", activity ->
                    saying(activity.findViewById(R.id.news), activity.getString(R.string.news_all_quiet)) != null
                            && saying(activity.findViewById(R.id.info_services), "Awake") != null);
        }
    }

    @Test
    public void theStoragePageOffersToStartAgainOnlyWhenTheStoreIsLost() throws Exception {
        GuardianLog.settled(context); // Makes the store.
        String offer = context.getString(R.string.store_again);
        try (ActivityScenario<StorageActivity> page = ActivityScenario.launch(StorageActivity.class)) {
            until("the page is not there", () -> says(page, context.getString(R.string.storage_erase)));
            assertFalse(says(page, offer));
            loseTheKey();
            page.recreate();
            until("nothing is offered", () -> says(page, offer)
                    && says(page, context.getString(R.string.working_store_gone)));
        }
    }

    private static boolean says(ActivityScenario<StorageActivity> page, String words) {
        boolean[] there = new boolean[1];
        page.onActivity(activity -> there[0] =
                saying(activity.findViewById(R.id.storage_content), words) != null);
        return there[0];
    }

    // ---- The owner's rules ---------------------------------------------------------------

    private static final String SOMEBODY = "com.somebody";
    private static final long DADS = Notice.chatIdOf(SOMEBODY, "dads@group");

    /** A message in a group, as Android would hand it over. */
    private void inTheGroup(String words) {
        Person bob = new Person.Builder().setName("Bob").setKey("bob").build();
        Notification group = builder().setCategory(Notification.CATEGORY_MESSAGE).setShortcutId("dads@group")
                .setStyle(new Notification.MessagingStyle(new Person.Builder().setName("Me").setKey("me").build())
                        .setConversationTitle("Dads").setGroupConversation(true)
                        .addMessage(words, System.currentTimeMillis(), bob)).build();
        Guardian.connectedNow().onNotificationPosted(posted(group, Process.myUserHandle()));
    }

    private LogEntry lineWith(String words) throws InterruptedException {
        for (LogEntry each : GuardianLog.settled(context)) {
            if (each.line.equals(words)) {
                return each;
            }
        }
        throw new AssertionError("not in the log: " + words);
    }

    private String rule(GuardianLog.RuleChange change) throws InterruptedException {
        return change(done -> GuardianLog.changeRules(context, change, done));
    }

    private static GuardianRules.Chat dads(LogEntry.Level level) {
        return new GuardianRules.Chat(SOMEBODY, DADS, "Dads", true, level);
    }

    @Test
    public void theRulesShowInTheLogAndAreThereAfterARestart() throws Exception {
        awake();
        inTheGroup("before");
        assertEquals(LogEntry.Hiding.NO, lineWith("before").hiding);
        assertEquals(DADS, lineWith("before").chatId);
        assertEquals("", rule(rules -> rules.withMayHide(SOMEBODY, true)));
        inTheGroup("may hide");
        assertEquals(LogEntry.Hiding.WOULD_BE, lineWith("may hide").hiding);
        assertEquals("", rule(rules -> rules.withChat(dads(LogEntry.Level.BUZZ))));

        LockedStorage.restart();
        inTheGroup("buzz");
        assertEquals(LogEntry.Level.BUZZ, lineWith("buzz").level);
        assertEquals(LogEntry.Hiding.NO, lineWith("buzz").hiding);
        assertTrue(look().rules.mayHide(SOMEBODY));
        assertEquals(LogEntry.Hiding.WOULD_BE, lineWith("may hide").hiding);
        assertEquals(GuardedRecords.State.GOOD,
                LockedStorage.working(context).guarded().standing().state);
    }

    /** What a phone has that comes from 0.3.96: a list of its own, and no guarded settings. */
    @Test
    public void theOldListOfAppsIsMovedToTheRules() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
        out.writeByte(1);
        out.writeInt(1);
        out.writeUTF(SHELL);
        out.writeLong(Long.MAX_VALUE);
        LockedStorage.working(context).records().put(RuleBook.OLD_LIST, bytes.toByteArray());
        LockedStorage.restart();
        GuardianLog.settled(context);
        assertEquals(java.util.Collections.singletonList(SHELL), look().rules.leftOutApps());
        assertNull(LockedStorage.working(context).records().get(RuleBook.OLD_LIST));
        assertEquals(GuardedRecords.State.GOOD,
                LockedStorage.working(context).guarded().standing().state);
        awake();
        int before = Guardian.seen();
        post("Work", "log-moved", "Not_for_the_log");
        until("it was not seen", () -> Guardian.seen() > before);
        assertTrue(fromShell().isEmpty());
    }

    @Test
    public void anOldCopyOfTheRulesIsNotUsedUntilTheOwnerSettlesIt() throws Exception {
        awake();
        assertEquals("", rule(rules -> rules.withMayHide(SOMEBODY, true)));
        byte[] before = LockedStorage.working(context).records().get(WorkingStore.GUARDED);
        assertEquals("", rule(rules -> rules.withMayHide(SOMEBODY, false)));
        LockedStorage.working(context).records().put(WorkingStore.GUARDED, before);
        LockedStorage.restart();

        inTheGroup("while it is not settled");
        for (LogEntry each : GuardianLog.settled(context)) {
            assertEquals(LogEntry.Hiding.NO, each.hiding);
            assertFalse(each.hasWords());
        }
        assertEquals(RuleBook.State.NOT_TRUSTED, look().rulesState);
        until("home does not hear of it",
                () -> GuardianLog.rulesNow() == RuleBook.State.NOT_TRUSTED);
        try (ActivityScenario<GuardianLogActivity> page = ActivityScenario.launch(GuardianLogActivity.class)) {
            until("the log does not say so", () -> {
                boolean[] there = new boolean[1];
                page.onActivity(activity -> there[0] = saying(activity.findViewById(R.id.guardian_log_list),
                        activity.getString(R.string.guardian_rules_old)) != null);
                return there[0];
            });
        }

        GuardedRecords guarded = LockedStorage.working(context).guarded();
        assertTrue(guarded.accept(guarded.standing()));
        GuardianLog.rulesWereSettled();
        assertTrue(look().rules.mayHide(SOMEBODY));
        until("home still says so", () -> GuardianLog.rulesNow() == RuleBook.State.KNOWN);
        inTheGroup("settled");
        assertEquals(LogEntry.Hiding.WOULD_BE, lineWith("settled").hiding);
    }

    @Test
    public void thePageOfRulesShowsChatsAndAppsAndChangesThem() throws Exception {
        awake();
        inTheGroup("one");
        GuardianLog.settled(context);
        try (ActivityScenario<GuardianRulesActivity> page =
                ActivityScenario.launch(GuardianRulesActivity.class)) {
            until("the chat is not there", () -> rulesSay(page, "“Dads”"));
            HelpTest.opens(page, R.id.guardian_rules_content, HelpActivity.Subject.LEVELS, 1);
            page.onActivity(activity -> assertTrue((activity.getWindow().getAttributes().flags
                    & WindowManager.LayoutParams.FLAG_SECURE) != 0));
            tapRule(page, SOMEBODY);
            until("the switch did nothing", () -> look().rules.mayHide(SOMEBODY));
            until("the page does not say so",
                    () -> rulesSay(page, context.getString(R.string.rules_may_hide)));
        }
    }

    /** With a screen lock, nothing changes until the owner has shown who it is, and then once is enough. */
    @Test
    public void changingARuleAsksForTheOwnerFirst() throws Exception {
        awake();
        inTheGroup("one");
        GuardianLog.settled(context);
        shell("locksettings set-pin 1234");
        try (ActivityScenario<GuardianRulesActivity> page =
                ActivityScenario.launch(GuardianRulesActivity.class)) {
            until("the chat is not there", () -> rulesSay(page, "“Dads”"));
            tapRule(page, SOMEBODY);
            SystemClock.sleep(3000);
            assertFalse("changed without asking", look().rules.mayHide(SOMEBODY));
            shell("input keyevent KEYCODE_BACK");
            SystemClock.sleep(2000);
            assertFalse("changed although the owner said no", look().rules.mayHide(SOMEBODY));

            tapRule(page, SOMEBODY);
            SystemClock.sleep(3000);
            shell("input text 1234");
            shell("input keyevent KEYCODE_ENTER");
            until("the owner was not believed", () -> look().rules.mayHide(SOMEBODY));
            until("the page does not say so",
                    () -> rulesSay(page, context.getString(R.string.rules_may_hide)));
            tapRule(page, SOMEBODY);
            until("asked twice in one visit", () -> !look().rules.mayHide(SOMEBODY));
        } finally {
            shell("locksettings clear --old 1234");
        }
    }

    private static boolean rulesSay(ActivityScenario<GuardianRulesActivity> page, String words) {
        boolean[] there = new boolean[1];
        page.onActivity(activity -> there[0] =
                saying(activity.findViewById(R.id.guardian_rules_content), words) != null);
        return there[0];
    }

    private static void tapRule(ActivityScenario<GuardianRulesActivity> page, String name) {
        page.onActivity(activity -> {
            // The row holds the words, and the words hold the name.
            View words = (View) saying(activity.findViewById(R.id.guardian_rules_content), name).getParent();
            assertTrue(((View) words.getParent()).performClick());
        });
    }

    // ---- What is read out of a notification ----------------------------------------------

    @Test
    public void aChatIsKnownByAndroidsIdAndOnlyIfItIsAChat() {
        Notice chat = read(builder().setCategory(Notification.CATEGORY_MESSAGE).setShortcutId("x")
                .setContentTitle("Anna").setContentText("Hello").build());
        assertEquals(Notice.chatIdOf(SOMEBODY, "x"), chat.chatId);
        assertEquals(0, read(builder().setCategory(Notification.CATEGORY_MESSAGE)
                .setContentTitle("Anna").setContentText("Hello").build()).chatId);
        assertEquals("an advert is no chat", 0, read(builder().setCategory(Notification.CATEGORY_PROMO)
                .setShortcutId("x").setContentTitle("Sale").setContentText("Now").build()).chatId);
        assertEquals("a call is none either", 0, read(builder().setCategory(Notification.CATEGORY_CALL)
                .setShortcutId("x").setContentTitle("Anna").build()).chatId);
    }


    @Test
    public void everyMessageInAChatIsReadAndTheOwnersAreKnown() {
        long now = System.currentTimeMillis();
        Person me = new Person.Builder().setName("Ben").setKey("me").build();
        Person anna = new Person.Builder().setName("Anna").setKey("anna").build();
        Person alsoBen = new Person.Builder().setName("Ben").setKey("other").build();
        Notification chat = builder().setCategory(Notification.CATEGORY_MESSAGE)
                .setStyle(new Notification.MessagingStyle(me)
                        .setConversationTitle("Dads").setGroupConversation(true)
                        .addMessage("one", now - 5, anna)
                        .addMessage("two", now - 4, (Person) null)
                        .addMessage("three", now - 3, me)
                        .addMessage("four", now - 2, alsoBen)).build();
        Notice notice = read(chat);
        assertTrue(notice.group);
        assertEquals("Dads", notice.chat);
        assertEquals(4, notice.messages.size());
        assertFalse(notice.messages.get(0).own);
        assertTrue(notice.messages.get(1).own);
        assertTrue(notice.messages.get(2).own);
        assertFalse("a name proves nothing", notice.messages.get(3).own);
        assertEquals("Anna", notice.messages.get(0).sender);
        assertEquals(now - 5, notice.messages.get(0).sent);
    }

    @Test
    public void callsAlarmsAndSecretsAreKnownForWhatTheyAre() {
        Notice call = read(builder().setCategory(Notification.CATEGORY_CALL)
                .setContentTitle("Anna").build());
        assertEquals(Notice.Kind.CALL, call.kind);
        assertEquals("not even read", "", call.title);
        assertEquals(Notice.Kind.ALARM,
                read(builder().setCategory(Notification.CATEGORY_ALARM).build()).kind);
        assertTrue(read(builder().setVisibility(Notification.VISIBILITY_SECRET).build()).secret);
        assertTrue(read(builder().setProgress(100, 5, false).build()).lasting);
    }

    @Test
    public void whatIsNotReadInFullOrAsksForAttentionMustStay() {
        assertFalse(read(builder().setContentTitle("Sale").setContentText("Now").build()).mustStay);
        String wide = new String(new char[3000]).replace("\0", "w");
        Person bob = new Person.Builder().setName("Bob").build();
        Notification.MessagingStyle many = new Notification.MessagingStyle(
                new Person.Builder().setName("Me").build());
        for (int i = 0; i < 25; i++) { // Android cuts each to about a thousand signs, so it takes many.
            many.addMessage(wide, i, bob);
        }
        assertTrue("cut short", read(builder().setStyle(many).build()).mustStay);
        Notification noClear = builder().build();
        noClear.flags |= Notification.FLAG_NO_CLEAR;
        assertTrue(read(noClear).mustStay);
        assertTrue(read(builder().setProgress(0, 0, true).build()).mustStay);
        Notice unfold = read(builder().setContentText("New message").setStyle(
                new Notification.BigTextStyle().bigText("Your code is 482913")).build());
        assertTrue(unfold.behind.contains("482913"));
        Notice lines = read(builder().setStyle(new Notification.InboxStyle().addLine("one").addLine("two")).build());
        assertTrue(lines.behind.contains("two"));
    }

    /** Any app can post these. None may cause a fault, or that app could put the Guardian to sleep. */
    @Test
    public void notificationsMadeToCauseAFaultCauseNone() {
        Notification odd = builder().build();
        odd.extras.putParcelableArray(Notification.EXTRA_MESSAGES,
                new Parcelable[] {null, new Bundle(), Process.myUserHandle()});
        odd.extras.putParcelable(Notification.EXTRA_MESSAGING_PERSON, new Bundle());
        read(odd);

        Bundle message = new Bundle();
        message.putInt("text", 5);
        message.putString("time", "never");
        message.putParcelable("sender_person", new Bundle());
        odd.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[] {message});
        read(odd);

        Notification numbers = builder().build();
        for (String each : new String[] {Notification.EXTRA_TITLE, Notification.EXTRA_TEXT,
                Notification.EXTRA_TEXT_LINES, Notification.EXTRA_CONVERSATION_TITLE,
                Notification.EXTRA_TEMPLATE, Notification.EXTRA_IS_GROUP_CONVERSATION,
                Notification.EXTRA_MESSAGES}) {
            numbers.extras.putLongArray(each, new long[] {1, 2});
        }
        read(numbers);
        assertFalse(NoticeReader.read(posted(numbers, Process.myUserHandle()), false).messages.size() > 0);
        numbers.extras = null;
        read(numbers);
    }

    /** All the way: such a one is posted as Android would, and no fault is counted. */
    @Test
    public void aHostileNotificationIsNoFaultOfTheGuardians() throws Exception {
        awake();
        GuardianListener listener = Guardian.connectedNow();
        for (int i = 0; i <= GuardianState.MOST_FAULTS; i++) {
            Notification odd = builder().setCategory("sent by you").build();
            Bundle message = new Bundle();
            message.putParcelable("sender_person", new Bundle());
            message.putCharSequence("text", "words " + i);
            odd.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[] {message, null});
            odd.extras.putParcelable(Notification.EXTRA_MESSAGING_PERSON, new Bundle());
            listener.onNotificationPosted(posted(odd, Process.myUserHandle()));
        }
        GuardianLog.settled(context);
        assertFalse(Guardian.hasGivenUp());
        assertEquals(GuardianState.Status.AWAKE, Guardian.status(context));
        for (LogEntry each : GuardianLog.settled(context)) {
            assertFalse(each.category.equals("sent by you"));
        }
    }

    @Test
    public void aVeryLongChatIsReadUpToALimitAndTheNewestComeFirst() {
        String wide = new String(new char[5000]).replace("\0", "w");
        Notification.MessagingStyle style = new Notification.MessagingStyle(
                new Person.Builder().setName("Me").build());
        for (int i = 0; i < 25; i++) {
            style.addMessage(i + wide, 1_800_000_000_000L + i, new Person.Builder().setName(wide).build());
        }
        Notice notice = read(builder().setStyle(style).build());
        int signs = 0;
        for (Notice.Message each : notice.messages) {
            signs += each.text.length() + each.sender.length();
        }
        assertTrue("" + signs, signs <= 23_000);
        assertTrue(notice.messages.get(notice.messages.size() - 1).text.startsWith("24w"));
    }

    @Test
    public void aWorkProfileIsNotForTheOwner() throws Exception {
        awake();
        GuardianListener listener = Guardian.connectedNow();
        assertTrue(listener.isForTheOwner(posted(builder().build(), Process.myUserHandle())));
        UserHandle other = UserHandle.getUserHandleForUid(10 * 100_000 + 10_123);
        StatusBarNotification work =
                posted(builder().setContentTitle("Work").setContentText("Work words").build(), other);
        assertFalse(listener.isForTheOwner(work));
        int before = Guardian.seen();
        listener.onNotificationPosted(work);
        assertEquals("not even counted", before, Guardian.seen());
        for (LogEntry each : GuardianLog.settled(context)) {
            assertFalse(each.line.contains("Work words"));
        }
    }

    // ---- The pages -----------------------------------------------------------------------

    @Test
    public void thePageShowsItAsPlainTextAndCannotBePictured() throws Exception {
        awake();
        post("A_title", "log-page", "Look_at_www.example.com/now");
        until("it was not logged", () -> lines("Look_at_www.example.com/now") == 1);
        try (ActivityScenario<GuardianLogActivity> page =
                ActivityScenario.launch(GuardianLogActivity.class)) {
            TextView[] found = new TextView[1];
            until("the page does not show it", () -> {
                page.onActivity(activity -> {
                    assertTrue((activity.getWindow().getAttributes().flags
                            & WindowManager.LayoutParams.FLAG_SECURE) != 0);
                    ListView list = activity.findViewById(R.id.guardian_log_list);
                    list.setSelection(1);
                    found[0] = saying(list, "“Look_at_www.example.com/now”");
                });
                return found[0] != null;
            });
            assertEquals("no links", 0, found[0].getUrls().length);
            assertNull(found[0].getMovementMethod());
            assertFalse(found[0].isTextSelectable());
        }
    }

    @Test
    public void thePageOfAppsHasASwitchForEach() throws Exception {
        assertEquals("", change(done ->
                GuardianLog.leaveOut(context, "nobody.made.this", true, false, done)));
        try (ActivityScenario<GuardianAppsActivity> page =
                ActivityScenario.launch(GuardianAppsActivity.class)) {
            until("an app without an icon is missing", () -> {
                boolean[] there = new boolean[1];
                page.onActivity(activity -> there[0] = saying(
                        activity.findViewById(R.id.guardian_apps_content), "nobody.made.this") != null);
                return there[0];
            });
        }
    }

    // ---- A log that stops ------------------------------------------------------------------

    /** The store opens, so {@link StoreWatch} finds nothing wrong, but nobody can tell how the rules stand. */
    @Test
    public void homeSaysThatTheLogStoppedWhenTheCounterFails() throws Exception {
        awake();
        GuardianLog.settled(context); // Makes the store.
        theCounterFails("While_the_counter_failed", () -> { });
    }

    /** There is no log yet, so nothing but the lost line says that something is wrong. */
    @Test
    public void homeSaysSoAlsoWhenTheVeryFirstLineCannotBeKept() throws Exception {
        theCounterFails("The_very_first", this::awake);
    }

    private interface Step {
        void run() throws Exception;
    }

    private void theCounterFails(String words, Step meanwhile) throws Exception {
        AtomicBoolean fails = new AtomicBoolean(true);
        UpCounter real = new KeyStoreCounter("ownbridge." + WorkingStore.LEVEL + ".count.");
        LockedStorage.restartWith(new WorkingStore(context, WorkingStore.LEVEL, new UpCounter() {
            @Override
            public Mark read() throws StoreException {
                if (fails.get()) {
                    throw new StoreException("made by the test");
                }
                return real.read();
            }

            @Override
            public void raise(Mark to) throws StoreException {
                real.raise(to);
            }

            @Override
            public void clear() throws StoreException {
                real.clear();
            }
        }));
        try {
            meanwhile.run();
            stopsAndGoesOn(words, () -> fails.set(false));
        } finally {
            LockedStorage.restart();
        }
    }

    /** As on a full phone: what is there can be read, and nothing can be written. */
    @Test
    public void homeSaysThatTheLogStoppedWhenNothingCanBeSaved() throws Exception {
        awake();
        GuardianLog.settled(context); // Makes the store.
        java.io.File folder = new java.io.File(context.getFilesDir(), "locked/" + WorkingStore.LEVEL);
        assertTrue(folder.setWritable(false));
        try {
            stopsAndGoesOn("While_it_was_full", () -> assertTrue(folder.setWritable(true)));
            until("the line was not saved after all", () -> lines("While_it_was_full") == 1);
        } finally {
            folder.setWritable(true);
        }
    }

    /** A key store that hangs throws nothing, so only the missing answer shows it. */
    @Test
    public void homeSaysThatTheLogStoppedWhenItDoesNotAnswer() throws Exception {
        awake();
        CountDownLatch goOn = new CountDownLatch(1);
        Thread hangs = new Thread(() -> {
            try {
                GuardianLog.whileStill(context, () -> {
                    try {
                        goOn.await();
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (StoreException notHere) {
                throw new IllegalStateException(notHere);
            }
        });
        hangs.start();
        GuardianLog.askSoon();
        try {
            stopsAndGoesOn("While_it_hung", goOn::countDown);
        } finally {
            goOn.countDown();
            hangs.join();
        }
    }

    /**
     * Home warns, a tap leads to the log, and the warning goes when it works again.
     *
     * @param words different for each test, because the log leaves out a message that it saw before
     */
    private void stopsAndGoesOn(String words, Runnable repair) throws Exception {
        post("Title", "log-stops", words);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> activity.findViewById(R.id.app_button).performClick());
            assertTrue("no warning", Waits.within(home, 60_000, activity ->
                    saying(activity.findViewById(R.id.news), activity.getString(R.string.news_log_stopped)) != null
                            && saying(activity.findViewById(R.id.info_services), "Needs you") != null));
            for (int i = 0; i < 2; i++) { // The look of each minute must not take the warning away.
                GuardianLog.askSoon();
                SystemClock.sleep(2_500);
                home.onActivity(activity -> assertNotNull("the warning went away", saying(
                        activity.findViewById(R.id.news), activity.getString(R.string.news_log_stopped))));
            }
            assertEquals("it is the log, not the store", StoreTrouble.NONE, StoreWatch.last());
            HelpTest.leadsTo(GuardianLogActivity.class, home, activity -> activity.findViewById(R.id.news));
            repair.run();
            assertTrue("the warning stays", Waits.within(home, 90_000, activity ->
                    saying(activity.findViewById(R.id.news), activity.getString(R.string.news_all_quiet)) != null
                            && saying(activity.findViewById(R.id.info_services), "Awake") != null));
        }
    }

    /** Home asks often. That must not make a store, and a key, on a phone that has no log. */
    @Test
    public void askingHowTheRulesStandMakesNoStore() throws Exception {
        GuardianLog.rulesWereSettled(); // So that nobody knows, and it has to look.
        assertEquals("", change(done -> GuardianLog.erase(context, done))); // There is no log. This only waits.
        assertEquals(RuleBook.State.LOOK_AGAIN, GuardianLog.rulesNow());
        until("nobody could tell", () -> {
            assertEquals("there is no log to say that of", LogWatch.State.NOT_KNOWN, GuardianLog.follow(context));
            return GuardianLog.rulesNow() == RuleBook.State.KNOWN;
        });
        GuardianLog.whileStill(context, () -> { }); // Waits until what was asked before is done.
        assertFalse(new java.io.File(context.getFilesDir(), "locked/" + WorkingStore.LEVEL + "/data.key").exists());
    }

    /** What is shared must be numbers and names of apps. Nobody's words, whatever they are. */
    @Test
    public void theSummaryHasNobodysWordsOrNames() throws Exception {
        awake();
        post("Secret_title", "sum-1", "Secret_words");
        post("Bank", "sum-2", "Your_code_is_482913");
        inTheGroup("Secret_in_the_group");
        until("they were not logged", () -> fromShell().size() >= 2
                && GuardianLog.settled(context).stream().anyMatch(each -> each.app.equals(SOMEBODY)));
        List<LogEntry> entries = GuardianLog.settled(context);
        LogSummary summary = new LogSummary(entries);
        assertEquals(entries.size(), summary.all.lines);
        assertTrue(summary.all.codes >= 1);
        try (ActivityScenario<GuardianSummaryActivity> page =
                ActivityScenario.launch(GuardianSummaryActivity.class)) {
            String[] text = new String[1];
            until("the text did not come", () -> {
                page.onActivity(activity -> {
                    TextView found = activity.findViewById(R.id.guardian_summary_text);
                    text[0] = found == null ? null : found.getText().toString();
                });
                return text[0] != null;
            });
            page.onActivity(activity -> {
                assertTrue("an app that is not here goes by its package", text[0].contains(SOMEBODY));
                assertTrue(text[0], text[0].contains(activity.getString(R.string.log_summary_codes, 1)));
                assertNotNull(saying(activity.findViewById(R.id.guardian_summary_content),
                        activity.getString(R.string.log_summary_share)));
            });
            for (LogEntry each : entries) {
                if (!each.app.equals(SHELL) && !each.app.equals(SOMEBODY)) {
                    continue; // One of the phone's own, whose title can be the same as its name.
                }
                for (String words : new String[] {each.who, each.sender, each.line}) {
                    assertFalse(words + " is in it", !words.isEmpty() && text[0].contains(words));
                }
            }
            assertFalse(text[0].contains("Secret") || text[0].contains("482913"));
            Intent shared = GuardianSummaryActivity.toShare(text[0]);
            assertEquals("what is shared is what is shown", text[0], shared.getStringExtra(Intent.EXTRA_TEXT));
            assertEquals(1, shared.getExtras().size());
        }
    }

    @Test
    public void anEmptyLogHasNothingToShare() throws Exception {
        try (ActivityScenario<GuardianSummaryActivity> page =
                ActivityScenario.launch(GuardianSummaryActivity.class)) {
            until("it does not say so", () -> {
                boolean[] says = new boolean[1];
                page.onActivity(activity -> says[0] = saying(activity.findViewById(
                        R.id.guardian_summary_content), activity.getString(R.string.guardian_log_empty)) != null);
                return says[0];
            });
            page.onActivity(activity -> assertNull(saying(activity.findViewById(
                    R.id.guardian_summary_content), activity.getString(R.string.log_summary_share))));
        }
    }

    @Test
    public void onlyTheGuardiansDrawerLeadsToTheLog() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            Waits.inFront(home);
            home.onActivity(activity -> {
                activity.findViewById(R.id.tab_guardian).performClick();
                assertEquals(View.VISIBLE, Waits.menuLine(activity, R.id.guardian_log).getVisibility());
                activity.findViewById(R.id.drawer_close).performClick();
                activity.findViewById(R.id.tab_assistant).performClick();
                assertEquals(View.GONE, Waits.menuLine(activity, R.id.guardian_log).getVisibility());
            });
        }
    }

    // ---- Helpers -------------------------------------------------------------------------

    private interface Change {
        void start(java.util.function.Consumer<String> done);
    }

    private static String change(Change change) throws InterruptedException {
        CountDownLatch finished = new CountDownLatch(1);
        String[] trouble = new String[1];
        change.start(said -> {
            trouble[0] = said;
            finished.countDown();
        });
        assertTrue(finished.await(10, java.util.concurrent.TimeUnit.SECONDS));
        return trouble[0];
    }

    private List<LogEntry> fromShell() throws InterruptedException {
        List<LogEntry> entries = new ArrayList<>();
        for (LogEntry each : GuardianLog.settled(context)) {
            if (each.app.equals(SHELL)) {
                entries.add(each);
            }
        }
        return entries;
    }

    private long lines(String words) throws InterruptedException {
        return fromShell().stream().filter(each -> each.line.equals(words)).count();
    }

    private Notification.Builder builder() {
        return new Notification.Builder(context, "test").setSmallIcon(R.drawable.ic_guardian);
    }

    private static Notice read(Notification notification) {
        Notice notice = NoticeReader.read(posted(notification, Process.myUserHandle()), false);
        assertNotNull(notice);
        NoticeRules.entries(notice, GuardianRules.NONE, System.currentTimeMillis());
        return notice;
    }

    private static StatusBarNotification posted(Notification notification, UserHandle user) {
        return new StatusBarNotification("com.somebody", "com.somebody", 1, "tag", 10_123, 1, 0,
                notification, user, System.currentTimeMillis());
    }

    private static TextView saying(View view, String words) {
        if (view instanceof TextView && ((TextView) view).getText().toString().equals(words)) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                TextView found = saying(((ViewGroup) view).getChildAt(i), words);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void awake() throws Exception {
        access(true);
        Guardian.check(context);
        until("it did not wake", () -> Guardian.status(context) == GuardianState.Status.AWAKE);
    }

    private void access(boolean on) throws Exception {
        shell("cmd notification " + (on ? "allow_listener " : "disallow_listener ")
                + Guardian.listenerName(context).flattenToString());
        until("the access did not change", () -> Guardian.hasAccess(context) == on);
    }

    private static void until(String message, Callable<Boolean> holds) throws Exception {
        long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
        while (!holds.call()) {
            assertFalse(message, SystemClock.uptimeMillis() >= end);
            SystemClock.sleep(50);
        }
    }

    /** Without spaces, because a command given in this way is cut at every one, quotes or not. */
    private static void post(String title, String tag, String words) throws IOException {
        shell("cmd notification post -t " + title + " " + tag + " " + words);
    }

    /** Runs a command as Android's shell and waits for it to end. */
    private static String shell(String command) throws IOException {
        try (InputStream out = new ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation().getUiAutomation()
                        .executeShellCommand(command))) {
            byte[] piece = new byte[1024];
            StringBuilder said = new StringBuilder();
            for (int many = out.read(piece); many >= 0; many = out.read(piece)) {
                said.append(new String(piece, 0, many, StandardCharsets.UTF_8));
            }
            return said.toString();
        }
    }
}
