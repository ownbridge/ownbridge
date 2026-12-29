// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;

/** The owner's two lists, and where a message goes by them. */
public class OwnerListsTest {
    private static final OwnerLists.Verdict WHITE = OwnerLists.Verdict.WHITE;
    private static final OwnerLists.Verdict BLACK = OwnerLists.Verdict.BLACK;
    private static final OwnerLists.Verdict NEITHER = OwnerLists.Verdict.NEITHER;
    private static final OwnerLists.Entry APP = OwnerLists.Entry.app("app");
    private static final OwnerLists.Entry KIND = OwnerLists.Entry.kind("app", 5, "Adverts");
    private static final OwnerLists.Entry CHAT = OwnerLists.Entry.chat("app", 7, "Dads 😀", true);

    static OwnerLists put(OwnerLists lists, OwnerLists.Entry entry, OwnerLists.Verdict where) throws StoreException {
        return where == NEITHER ? lists.without(entry) : lists.with(entry, where == WHITE);
    }

    /** All that the owner can have done for one message: the chat first, then the kind, then the app. */
    @Test
    public void theFirstOfTheThreeThatIsOnAListDecides() throws Exception {
        for (OwnerLists.Verdict chat : new OwnerLists.Verdict[] {WHITE, NEITHER}) {
            for (OwnerLists.Verdict kind : OwnerLists.Verdict.values()) {
                for (OwnerLists.Verdict app : OwnerLists.Verdict.values()) {
                    OwnerLists lists = put(put(put(OwnerLists.NONE, CHAT, chat), KIND, kind), APP, app);
                    OwnerLists.Verdict expected = chat == WHITE ? WHITE : kind != NEITHER ? kind : app;
                    String all = chat + " " + kind + " " + app;
                    assertEquals(all, expected, lists.say("app", 5, 7));
                    assertEquals("another chat, " + all, kind != NEITHER ? kind : app, lists.say("app", 5, 8));
                    assertEquals("another kind, " + all, app, lists.say("app", 6, 8));
                    assertEquals("another app, " + all, NEITHER, lists.say("other", 5, 7));
                    assertEquals("after saving, " + all, expected, OwnerLists.read(lists.bytes()).say("app", 5, 7));
                }
            }
        }
    }

    @Test
    public void nothingIsOnBothListsAndAChatNeverOnTheBlackOne() throws Exception {
        OwnerLists lists = OwnerLists.NONE.with(APP, true).with(APP, false);
        assertEquals(0, lists.white().size());
        assertEquals(1, lists.black().size());
        for (OwnerLists.Entry each : new OwnerLists.Entry[] {CHAT, OwnerLists.Entry.chat("app", 7, "", false)}) {
            try {
                lists.with(each, false);
                fail("a chat on the black list");
            } catch (StoreException right) {
                assertEquals(NEITHER, lists.of(each));
            }
        }
        for (OwnerLists.Entry each : new OwnerLists.Entry[] {OwnerLists.Entry.chat("app", 0, "No id", false),
                OwnerLists.Entry.kind("app", 0, "No id"), OwnerLists.Entry.app("")}) {
            try {
                lists.with(each, true);
                fail("it cannot be known again");
            } catch (StoreException right) {
                assertEquals(1, lists.black().size());
            }
        }
    }

    @Test
    public void aNewNameIsStillTheSameThing() throws Exception {
        OwnerLists lists = OwnerLists.NONE.with(CHAT, true)
                .with(OwnerLists.Entry.chat("app", 7, "New name", true), true);
        assertEquals(1, lists.white().size());
        assertEquals("New name", lists.white().get(0).name);
        assertEquals(0, lists.without(CHAT).white().size());
    }

    @Test
    public void theyComeBackAsTheyWereSaved() throws Exception {
        OwnerLists lists = OwnerLists.NONE.with(CHAT, true).with(KIND, false).with(APP, true).withOfferAnswered();
        OwnerLists back = OwnerLists.read(lists.bytes());
        assertArrayEquals(lists.bytes(), back.bytes());
        assertEquals(2, back.white().size());
        assertEquals("Adverts", back.black().get(0).name);
        assertTrue(back.chosen() && back.offerAnswered());
        OwnerLists.Entry chat = back.white().stream().filter(each -> each.what == OwnerLists.What.CHAT)
                .findFirst().get();
        assertEquals("Dads 😀", chat.name);
        assertTrue(chat.group);
    }

    /** Later, empty on purpose must not look like never chosen. That an old offer was refused is no choice. */
    @Test
    public void emptyOnPurposeIsNotTheSameAsNeverChosen() throws Exception {
        assertFalse(OwnerLists.NONE.chosen());
        assertFalse(OwnerLists.NONE.withOfferAnswered().chosen());
        OwnerLists emptied = OwnerLists.NONE.with(APP, true).without(APP);
        assertEquals(0, emptied.white().size());
        assertTrue(OwnerLists.read(emptied.bytes()).chosen());
    }

    @Test
    public void leavingAnAppOutTakesAllOfItOffAndNothingElse() throws Exception {
        OwnerLists other = OwnerLists.NONE.with(OwnerLists.Entry.app("app2"), true);
        OwnerLists lists = other.with(CHAT, true).with(KIND, false).with(APP, true);
        assertArrayEquals(other.bytes(), lists.withoutApp("app").bytes());
        assertSame("nothing to save then", other, other.withoutApp("app"));
        assertTrue(lists.withoutApp("app").chosen());
        assertFalse("not emptied on purpose", other.withoutApp("app2").chosen());
        assertTrue(lists.hasChatOf("app") && !lists.hasChatOf("app2"));
    }

    @Test
    public void thereIsAMostAndItFitsBesideTheMostRules() throws Exception {
        OwnerLists lists = OwnerLists.NONE;
        for (int i = 1; i <= OwnerLists.MOST; i++) {
            lists = lists.with(OwnerLists.Entry.chat("com.some.chat", i, "A chat with a name", false), true);
        }
        OwnerLists full = lists;
        try {
            full.with(APP, true);
            fail("too many");
        } catch (StoreException right) {
            assertEquals(OwnerLists.MOST, OwnerLists.read(full.bytes()).white().size());
        }
        assertTrue("it can still be emptied", full.without(full.white().get(0)).white().size() < OwnerLists.MOST);
        String wide = new String(new char[200]).replace("\0", "\u6F22");
        String app = new String(new char[200]).replace("\0", "a");
        OwnerLists wider = OwnerLists.NONE;
        try {
            for (int i = 1; i <= OwnerLists.MOST; i++) {
                wider = wider.with(OwnerLists.Entry.chat(app + i, i, wide, false), true);
            }
            fail("too much");
        } catch (StoreException right) {
            assertTrue(wider.bytes().length <= 100_000);
        }
    }

    @Test
    public void damagedListsAreReadOrRefusedAndNeverAnythingElse() throws Exception {
        byte[] good = OwnerLists.NONE.with(CHAT, true).with(KIND, false).with(APP, true).bytes();
        Random random = new Random(3);
        int refused = 0;
        for (int round = 0; round < 20_000; round++) {
            byte[] bad = random.nextInt(3) == 0 ? Arrays.copyOf(good, random.nextInt(good.length + 5)) : good.clone();
            for (int i = random.nextInt(4); i > 0 && bad.length > 0; i--) {
                bad[random.nextInt(bad.length)] = (byte) random.nextInt(256);
            }
            try {
                OwnerLists read = OwnerLists.read(bad);
                read.black().forEach(each -> assertTrue(each.what != OwnerLists.What.CHAT));
                read.bytes();
            } catch (IOException right) {
                refused++;
            }
        }
        assertTrue("" + refused, refused > 5_000);
    }
}
