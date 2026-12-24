// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class WidgetReturnsTest {
    private final WidgetReturns returns = new WidgetReturns();
    /** What happened, in order. */
    private final List<String> done = new ArrayList<>();
    private boolean savingWorks = true;

    private static Set<Integer> ids(Integer... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }

    private boolean settle(Set<Integer> before, Set<Integer> now) {
        return returns.settle(before, now, () -> {
            done.add("save now");
            return savingWorks;
        }, () -> done.add("save soon"), id -> done.add("give back " + id));
    }

    @Test
    public void theLayoutIsSavedBeforeAWidgetIsGivenBack() {
        assertTrue(settle(ids(1, 2), ids(2)));
        assertEquals(Arrays.asList("save now", "give back 1"), done);
    }

    @Test
    public void aChangeThatLetsGoOfNothingDoesNotHoldUpTheScreen() {
        assertTrue(settle(ids(1), ids(1, 2)));
        assertEquals(Arrays.asList("save soon"), done);
    }

    @Test
    public void nothingIsGivenBackIfSavingFails() {
        savingWorks = false;
        assertFalse(settle(ids(1, 2), ids(2)));
        assertEquals(Arrays.asList("save now"), done);
    }

    @Test
    public void aWidgetLeftWaitingGoesBackWithTheNextChangeThatIsSaved() {
        savingWorks = false;
        settle(ids(1, 2), ids(2));
        savingWorks = true;
        done.clear();
        assertTrue(settle(ids(2), ids(2, 3)));
        assertEquals(Arrays.asList("save now", "give back 1"), done);
        done.clear();
        settle(ids(2, 3), ids(2, 3));
        assertEquals("only once", Arrays.asList("save soon"), done);
    }

    @Test
    public void aWaitingWidgetThatIsHeldAgainStays() {
        savingWorks = false;
        settle(ids(1), ids());
        savingWorks = true;
        done.clear();
        assertTrue(settle(ids(), ids(1)));
        assertEquals(Arrays.asList("save soon"), done);
    }
}
