// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.GregorianCalendar;
import java.util.Locale;

public class ShortDateTest {
    private static String shown(String pattern) {
        return new SimpleDateFormat(ShortDate.shorten(pattern), Locale.ENGLISH)
                .format(new GregorianCalendar(2026, 11, 23).getTime());
    }

    @Test
    public void theRegionsOwnOrderIsKeptAndTheYearIsShort() {
        assertEquals("British and Dutch", "23 Dec '26", shown("d MMM y"));
        assertEquals("American", "Dec 23 '26", shown("MMM d, y"));
    }

    @Test
    public void aYearThatIsNotByItselfAtTheEndIsLeftAlone() {
        assertEquals("2026 Dec 23", shown("y MMM d"));
        assertEquals("23 de Dec de 2026", shown("d 'de' MMM 'de' y").replace("  ", " "));
        assertEquals("23. Dec 2026.", shown("d. MMM y."));
    }
}
