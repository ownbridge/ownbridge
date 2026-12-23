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
        assertEquals("British", "Wed, 23 Dec '26", shown("EEE, d MMM y"));
        assertEquals("Dutch", "Wed 23 Dec '26", shown("EEE d MMM y"));
        assertEquals("American", "Wed, Dec 23 '26", shown("EEE, MMM d, y"));
    }

    @Test
    public void aYearThatIsNotByItselfAtTheEndIsLeftAlone() {
        assertEquals("2026 Dec 23", shown("y MMM d"));
        assertEquals("23 de Dec de 2026", shown("d 'de' MMM 'de' y").replace("  ", " "));
        assertEquals("23. Dec 2026.", shown("d. MMM y."));
    }

    @Test
    public void aFullYearIsAskedForInTheWayAndroidsClockTextNeeds() {
        assertEquals("yyyy MMM d", ShortDate.shorten("y MMM d"));
        assertEquals("d 'de' MMM 'de' yyyy", ShortDate.shorten("d 'de' MMM 'de' y"));
        assertEquals("A y in words stays", "d MMM 'y' yyyy.", ShortDate.shorten("d MMM 'y' y."));
    }

    @Test
    public void anEraIsLeftOutBecauseAndroidsClockTextCannotShowIt() {
        assertEquals("d MMM ''yy", ShortDate.shorten("d MMM G y"));
        assertEquals("yyyy MMM d", ShortDate.shorten("G y MMM d"));
    }
}
