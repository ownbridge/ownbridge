// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Adding, changing, removing and bringing back the owner's own tabs. */
public class TabBookTest {
    private static TabBook book(String... ids) {
        List<TabBook.Own> own = new ArrayList<>();
        for (String id : ids) {
            own.add(new TabBook.Own(id, "", ""));
        }
        return new TabBook(3, own, null, 1);
    }

    private static String ids(TabBook book) {
        List<String> ids = new ArrayList<>();
        for (TabBook.Own each : book.own()) {
            ids.add(each.id);
        }
        return String.join(",", ids);
    }

    @Test
    public void eightTabsAreFullAndRemovingOneMakesRoom() {
        TabBook book = book("MUSIC", "CALENDAR", "HEALTH", "BUDGET", "NOTEPAD");
        assertFalse(book.hasRoom());
        assertNull(book.add("Fishing", "FISH", id -> false));
        assertNull("nothing is gone for good yet", book.remove("HEALTH"));
        assertEquals("T1", book.add("Fishing", "FISH", id -> false).id);
        assertEquals("MUSIC,CALENDAR,BUDGET,NOTEPAD,T1", ids(book));
    }

    @Test
    public void onlyTheTabRemovedBeforeIsGoneForGood() {
        TabBook book = book("MUSIC", "CALENDAR", "HEALTH");
        assertNull(book.remove("MUSIC"));
        assertEquals("MUSIC", book.remove("HEALTH").id);
        assertEquals("HEALTH", book.removed().id);
        assertEquals("CALENDAR", ids(book));
    }

    @Test
    public void removingATabThatIsNotThereLetsNothingGo() {
        TabBook book = book("MUSIC", "CALENDAR");
        book.remove("MUSIC");
        assertNull(book.remove("ASSISTANT"));
        assertNull(book.remove("MUSIC"));
        assertEquals("MUSIC", book.removed().id);
    }

    @Test
    public void aRemovedTabComesBackWithItsNameAndIcon() {
        TabBook book = book("MUSIC", "CALENDAR");
        book.change("MUSIC", "Radio", "HOME");
        book.remove("MUSIC");
        assertTrue(book.bringBack());
        assertEquals("CALENDAR,MUSIC", ids(book));
        assertEquals("Radio", book.own().get(1).name);
        assertEquals("HOME", book.own().get(1).icon);
        assertNull(book.removed());
        assertFalse("only once", book.bringBack());
    }

    @Test
    public void aRemovedTabCannotComeBackToAFullBarAndIsNotLost() {
        TabBook book = book("MUSIC", "CALENDAR", "HEALTH", "BUDGET", "NOTEPAD");
        book.remove("MUSIC");
        book.add("", "FISH", id -> false);
        assertFalse(book.bringBack());
        assertEquals("MUSIC", book.removed().id);
    }

    @Test
    public void anIdIsNeverUsedTwice() {
        TabBook book = book();
        assertEquals("T1", book.add("", "FISH", id -> false).id);
        book.remove("T1");
        assertEquals("T2", book.add("", "FISH", id -> false).id);
        assertEquals("an id with something saved is passed over", "T5",
                book.add("", "FISH", id -> id.equals("T3") || id.equals("T4")).id);
        assertEquals(6, book.next());
    }

    @Test
    public void aNameIsOneShortLineThatAndroidCanSave() {
        assertEquals("a b", TabBook.cleanName("  a\nb\u0000 "));
        assertEquals("Rock, pop; \u201cjazz\u201d", TabBook.cleanName("Rock, pop; \u201cjazz\u201d"));
        assertEquals("", TabBook.cleanName(" \t"));
        assertEquals("half a pair is dropped", "ab", TabBook.cleanName("a\uD83Db"));
        assertEquals("ab", TabBook.cleanName("a\uFFFFb"));
        String fish = "\uD83D\uDC1F";
        assertEquals("cut between signs, not inside one", TabBook.LONGEST_NAME,
                TabBook.cleanName(fish.repeat(40)).length() / 2);
    }

    @Test
    public void damagedIdsAreLeftOut() {
        assertEquals(Arrays.asList("MUSIC", "T1"), TabBook.readIds("MUSIC,,T1,a b,MUSIC,;"));
        assertTrue(TabBook.readIds("").isEmpty());
    }

    @Test
    public void aNewTabIsNamed() {
        TabBook.Own added = book().add(" Fishing ", "FISH", id -> false);
        assertNotNull(added);
        assertEquals("Fishing", added.name);
    }
}
