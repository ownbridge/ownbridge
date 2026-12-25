// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** What each setting in a layout file may be. */
public class LookSettingsTest {
    private static Object read(String name, String text) {
        return LookSettings.ALL.get(name).read(text);
    }

    @Test
    public void aValueInsideItsLimitsIsRead() {
        assertEquals(8, read("columns", "8"));
        assertEquals(true, read("showNames", "on"));
        assertEquals(false, read("showNames", "off"));
        assertEquals("BOTTOM", read("bar.edge", "BOTTOM"));
        assertEquals(0.25f, read("bar.along", "0.2500"));
    }

    @Test
    public void aValueOutsideItsLimitsOrOfTheWrongKindIsNot() {
        for (String bad : new String[] {"2", "9", "-3", "6.5", "999999999999", "six", "", " 6", "on", "٦"}) {
            assertNull(bad, read("columns", bad));
        }
        for (String bad : new String[] {"NaN", "Infinity", "1e9", "1.01", "-0.1", "0x1p3", "1f"}) {
            assertNull(bad, read("bar.along", bad));
        }
        for (String bad : new String[] {"true", "ON", "1", ""}) {
            assertNull(bad, read("showNames", bad));
        }
        assertNull(read("bar.edge", "TOP"));
    }

    @Test
    public void noRowsIsAChoiceThatGoesThroughTheFile() {
        for (String rows : new String[] {"pinnedRows", "mostUsedRows"}) {
            assertEquals("0", LookSettings.ALL.get(rows).write(0));
            assertEquals(0, read(rows, "0"));
            assertNull(read(rows, "-1"));
            assertNull(read(rows, "4"));
        }
    }

    @Test
    public void whatIsWrittenIsReadAsTheSame() {
        assertEquals("on", LookSettings.ALL.get("bar.wide").write(true));
        assertEquals("0.6000", LookSettings.ALL.get("bar.along").write(0.6f));
        assertEquals("120", LookSettings.ALL.get("iconPercent").write(120));
    }

    /** As the phone itself shows it. */
    @Test
    public void aSavedNumberPastItsLimitsIsWrittenAsTheNearestOne() {
        assertEquals("8", LookSettings.ALL.get("columns").write(99));
        assertEquals("3", LookSettings.ALL.get("columns").write(-1));
    }

    @Test
    public void aSavedValueThatIsDamagedOrOfAnotherKindIsNotWritten() {
        assertNull(LookSettings.ALL.get("theme").write(99));
        assertNull(LookSettings.ALL.get("columns").write(true));
        assertNull(LookSettings.ALL.get("bar.along").write(Float.NaN));
        assertNull(LookSettings.ALL.get("bar.edge").write("TOP"));
    }
}
