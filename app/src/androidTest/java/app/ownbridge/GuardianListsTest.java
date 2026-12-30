// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The page with the owner's two lists. The things on it are put in the store without the listener, so nothing here
 * waits for Android's own notifications.
 */
@RunWith(AndroidJUnit4.class)
public class GuardianListsTest {
    private static final String CHAT = "com.somebody.chat";
    private static final OwnerLists.Entry DADS =
            OwnerLists.Entry.chat(CHAT, Notice.chatIdOf(CHAT, "dads"), "Dads", true);

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    @After
    public void startAndEndEmpty() throws Exception {
        GuardianLog.whileStill(context, LockedStorage.working(context)::erase);
        StoreWatch.look(context);
        GuardianLogTest.until("the store is still in trouble", () -> StoreWatch.last() == StoreTrouble.NONE);
    }

    static GuardianLog.ListsLook look(Context context) throws InterruptedException {
        CountDownLatch finished = new CountDownLatch(1);
        GuardianLog.ListsLook[] seen = new GuardianLog.ListsLook[1];
        GuardianLog.lookAtLists(context, found -> {
            seen[0] = found;
            finished.countDown();
        });
        assertTrue(finished.await(10, TimeUnit.SECONDS));
        assertEquals("", seen[0].trouble);
        return seen[0];
    }

    private OwnerLists.Verdict where(OwnerLists.Entry entry) throws InterruptedException {
        return look(context).lists.of(entry);
    }

    /** What the page "Rules" of an older version left behind: a group that may buzz, and an app that may hide. */
    private void chooseAsBefore() throws Exception {
        assertEquals("", GuardianLogTest.change(done -> GuardianLog.changeRules(context, rules -> rules
                .withMayHide("com.android.shell", true)
                .withChat(new GuardianRules.Chat(CHAT, DADS.id, "Dads", true, LogEntry.Level.BUZZ)), done)));
    }

    private void list(OwnerLists.Entry entry, boolean white) throws Exception {
        assertEquals("", GuardianLogTest.change(done ->
                GuardianLog.changeLists(context, lists -> lists.with(entry, white), done)));
    }

    // ---- The page -------------------------------------------------------------------------

    @Test
    public void aTapPutsAnAppOnAListAndSearchFindsIt() throws Exception {
        list(DADS, true);
        OwnerLists.Entry shell = OwnerLists.Entry.app("com.android.shell");
        list(shell, true);
        String name = GuardianLogActivity.nameOf(context.getPackageManager(), "com.android.shell");
        try (ActivityScenario<GuardianListsActivity> page = ActivityScenario.launch(GuardianListsActivity.class)) {
            shows(page, "“Dads”");
            HelpTest.opens(page, R.id.guardian_lists_page, HelpActivity.Subject.LISTS, 1);
            page.onActivity(activity -> assertTrue((activity.getWindow().getAttributes().flags
                    & WindowManager.LayoutParams.FLAG_SECURE) != 0));

            search(page, "dAd");
            assertNotNull(shows(page, "“Dads”"));
            assertFalse("it does not match", isThere(page, name));
            tap(page, "“Dads”");
            choose(page, R.string.lists_neither, 2);
            GuardianLogTest.until("it is still on the list", () -> where(DADS) == OwnerLists.Verdict.NEITHER);

            search(page, name);
            tap(page, name);
            choose(page, R.string.lists_black, 3);
            GuardianLogTest.until("it did not go", () -> where(shell) == OwnerLists.Verdict.BLACK);
            search(page, "no such thing");
            shows(page, context.getString(R.string.lists_found_none));
        }
    }

    @Test
    public void oldChoicesAreOfferedAndOnlyWhatIsTickedIsTaken() throws Exception {
        chooseAsBefore();
        assertFalse(look(context).lists.chosen());
        String offer = context.getString(R.string.lists_offer_title);
        try (ActivityScenario<GuardianListsActivity> page = ActivityScenario.launch(GuardianListsActivity.class)) {
            tap(page, offer);
            press(page, AlertDialog.BUTTON_NEGATIVE);
            assertEquals("later means later", 2, look(context).offers.size());
            tap(page, offer);
            press(page, AlertDialog.BUTTON_POSITIVE);
            GuardianLogTest.until("it was not taken", () -> where(DADS) == OwnerLists.Verdict.WHITE);
            assertEquals("not ticked, so not taken", 0, look(context).lists.black().size());
            GuardianLogTest.until("it is offered again", () -> !isThere(page, offer));
            assertTrue(look(context).lists.offerAnswered());
        }
    }

    @Test
    public void sayingNoToTheOldChoicesPutsNothingOnAList() throws Exception {
        chooseAsBefore();
        try (ActivityScenario<GuardianListsActivity> page = ActivityScenario.launch(GuardianListsActivity.class)) {
            tap(page, context.getString(R.string.lists_offer_title));
            press(page, AlertDialog.BUTTON_NEUTRAL);
            GuardianLogTest.until("it is offered again", () -> look(context).lists.offerAnswered());
            assertFalse(look(context).lists.chosen());
        }
    }

    /** With a screen lock, nothing changes until the owner has shown who it is, and then once is enough. */
    @Test
    public void aChangeAsksForTheOwnerFirst() throws Exception {
        OwnerLists.Entry shell = OwnerLists.Entry.app("com.android.shell");
        String name = GuardianLogActivity.nameOf(context.getPackageManager(), shell.app);
        list(DADS, true);
        list(shell, true);
        GuardianLogTest.shell("locksettings set-pin 1234");
        try (ActivityScenario<GuardianListsActivity> page = ActivityScenario.launch(GuardianListsActivity.class)) {
            tap(page, "“Dads”");
            choose(page, R.string.lists_neither, 2);
            SystemClock.sleep(3000);
            assertEquals("changed without asking", OwnerLists.Verdict.WHITE, where(DADS));
            GuardianLogTest.shell("input keyevent KEYCODE_BACK");
            SystemClock.sleep(2000);
            assertEquals("changed although the owner said no", OwnerLists.Verdict.WHITE, where(DADS));

            tap(page, "“Dads”");
            choose(page, R.string.lists_neither, 2);
            SystemClock.sleep(3000);
            GuardianLogTest.shell("input text 1234");
            GuardianLogTest.shell("input keyevent KEYCODE_ENTER");
            GuardianLogTest.until("the owner was not believed", () -> where(DADS) == OwnerLists.Verdict.NEITHER);
            tap(page, name);
            choose(page, R.string.lists_black, 3);
            GuardianLogTest.until("asked twice in one visit", () -> where(shell) == OwnerLists.Verdict.BLACK);

            page.recreate(); // A new visit.
            tap(page, name);
            choose(page, R.string.lists_neither, 3);
            SystemClock.sleep(3000);
            assertEquals("a new visit did not ask", OwnerLists.Verdict.BLACK, where(shell));
            GuardianLogTest.shell("input keyevent KEYCODE_BACK");
            SystemClock.sleep(1000);
        } finally {
            GuardianLogTest.shell("locksettings clear --old 1234");
        }
    }

    // ---- Helpers --------------------------------------------------------------------------

    /** The words on the page once they are there, wherever that is. */
    private static TextView shows(ActivityScenario<GuardianListsActivity> page, String words) throws Exception {
        TextView[] found = new TextView[1];
        GuardianLogTest.until("the page does not show " + words, () -> {
            found[0] = find(page, words);
            return found[0] != null;
        });
        return found[0];
    }

    private static boolean isThere(ActivityScenario<GuardianListsActivity> page, String words) {
        return find(page, words) != null;
    }

    /** Looks through the whole list, screen by screen. */
    private static TextView find(ActivityScenario<GuardianListsActivity> page, String words) {
        TextView[] found = new TextView[1];
        int[] rows = new int[1];
        page.onActivity(activity -> rows[0] = list(activity).getCount());
        for (int i = 0; i < rows[0] && found[0] == null; i++) {
            int row = i;
            page.onActivity(activity -> list(activity).setSelection(row));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            page.onActivity(activity -> found[0] = GuardianLogTest.saying(list(activity), words));
        }
        return found[0];
    }

    private static ListView list(GuardianListsActivity activity) {
        return activity.findViewById(R.id.guardian_lists_content);
    }

    private static void search(ActivityScenario<GuardianListsActivity> page, String words) {
        page.onActivity(activity ->
                ((EditText) activity.findViewById(R.id.guardian_lists_search)).setText(words));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** Taps the row with these words, and waits for its question. */
    private static void tap(ActivityScenario<GuardianListsActivity> page, String words) throws Exception {
        GuardianLogTest.until("no question about " + words, () -> {
            boolean[] asked = new boolean[1];
            if (find(page, words) != null) {
                page.onActivity(activity -> {
                    TextView name = GuardianLogTest.saying(list(activity), words);
                    if (name != null) { // The words are in a column, and that is in the row.
                        asked[0] = ((View) name.getParent().getParent()).performClick();
                    }
                });
            }
            return asked[0];
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** Picks the place with this name out of so many. */
    private void choose(ActivityScenario<GuardianListsActivity> page, int place, int ofSoMany) {
        page.onActivity(activity -> {
            ListView places = activity.questions.question.getListView();
            assertEquals("a chat cannot go on the black list", ofSoMany, places.getCount());
            for (int i = 0; i < ofSoMany; i++) {
                if (context.getString(place).equals(places.getItemAtPosition(i))) {
                    places.performItemClick(places.getChildAt(i), i, i);
                    return;
                }
            }
            throw new AssertionError("no such place");
        });
    }

    private static void press(ActivityScenario<GuardianListsActivity> page, int button) {
        page.onActivity(activity -> assertTrue(activity.questions.question.getButton(button).performClick()));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }
}
