// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppNamesTest {
    @Test
    public void anAppWithNoNameKeepsTheOneItCameWith() {
        AppNames names = new AppNames();
        assertEquals("Maps", names.get("a/b#0", "Maps"));
        assertFalse(names.has("a/b#0"));
    }

    @Test
    public void aNameIsKeptAndSurvivesSavingAndReading() {
        AppNames names = new AppNames();
        names.set("a/b#0", "My maps");
        names.set("c/d#10", "Mail");
        AppNames again = AppNames.parse(names.format());
        assertEquals("My maps", again.get("a/b#0", "Maps"));
        assertEquals("Mail", again.get("c/d#10", "Gmail"));
        assertEquals(names.format(), again.format());
    }

    @Test
    public void anEmptyNameGivesTheOldOneBack() {
        AppNames names = new AppNames();
        names.set("a/b#0", "My maps");
        names.set("a/b#0", "   ");
        assertEquals("Maps", names.get("a/b#0", "Maps"));
        assertEquals("", names.format());
    }

    @Test
    public void tabsAndLineBreaksCannotBreakTheSavedList() {
        AppNames names = new AppNames();
        names.set("a/b#0", "My\tmaps\nand more\r\n");
        names.set("c/d#0", "Other");
        AppNames again = AppNames.parse(names.format());
        assertEquals("My maps and more", again.get("a/b#0", "x"));
        assertEquals("Other", again.get("c/d#0", "x"));
    }

    @Test
    public void aLongNameIsCut() {
        AppNames names = new AppNames();
        names.set("a/b#0", "x".repeat(100));
        assertEquals(AppNames.MAX_LENGTH, names.get("a/b#0", "").length());
    }

    @Test
    public void junkLinesAreSkipped() {
        AppNames names = AppNames.parse("\nno tab here\n\tno key\na/b#0\tFine");
        assertEquals("a/b#0\tFine", names.format());
    }

    /** Half an emoji in Android's settings file makes the whole file unreadable. */
    @Test
    public void aLongNameIsNotCutThroughAnEmoji() {
        AppNames names = AppNames.parse("");
        StringBuilder fish = new StringBuilder("a");
        for (int i = 0; i < 60; i++) {
            fish.append("\uD83D\uDC1F");
        }
        names.set("key", fish.toString());
        String kept = names.get("key", "");
        assertEquals(AppNames.MAX_LENGTH, kept.codePointCount(0, kept.length()));
        assertTrue(kept.codePoints().noneMatch(each -> each >= 0xD800 && each <= 0xDFFF));
    }
}
