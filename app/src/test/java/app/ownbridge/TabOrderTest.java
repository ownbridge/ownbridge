// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class TabOrderTest {
    private static final List<String> LEFT = Arrays.asList("ASSISTANT", "LIBRARIAN", "GUARDIAN", "MUSIC");

    @Test
    public void nothingSavedKeepsTheUsualOrder() {
        assertEquals(LEFT, TabOrder.apply(LEFT, ""));
    }

    @Test
    public void aSavedOrderIsFollowed() {
        assertEquals(Arrays.asList("GUARDIAN", "ASSISTANT", "MUSIC", "LIBRARIAN"),
                TabOrder.apply(LEFT, "GUARDIAN,ASSISTANT,MUSIC,LIBRARIAN"));
    }

    @Test
    public void aTabMissingFromTheSavedOrderGoesAtTheEnd() {
        assertEquals(Arrays.asList("LIBRARIAN", "ASSISTANT", "GUARDIAN", "MUSIC"),
                TabOrder.apply(LEFT, "LIBRARIAN,ASSISTANT"));
    }

    @Test
    public void aSavedNameNobodyWantsAnyMoreAndRepeatsAreLeftOut() {
        assertEquals(Arrays.asList("LIBRARIAN", "ASSISTANT", "GUARDIAN", "MUSIC"),
                TabOrder.apply(LEFT, "LIBRARIAN,GONE,LIBRARIAN,ASSISTANT"));
    }

    @Test
    public void theOrderSurvivesSavingAndReading() {
        List<String> order = Arrays.asList("MUSIC", "GUARDIAN", "LIBRARIAN", "ASSISTANT");
        assertEquals(order, TabOrder.apply(LEFT, TabOrder.format(order)));
    }

    @Test
    public void anOrderSavedUnderTheOldDogNamesIsKept() {
        assertEquals(Arrays.asList("GUARDIAN", "ASSISTANT", "MUSIC", "LIBRARIAN"),
                TabOrder.apply(LEFT, "LUNA,PLUM,MUSIC,ROSE"));
    }

    @Test
    public void oldAndNewNamesInOneSavedOrderDoNotRepeatATab() {
        assertEquals(Arrays.asList("LIBRARIAN", "ASSISTANT", "GUARDIAN", "MUSIC"),
                TabOrder.apply(LEFT, "ROSE,LIBRARIAN,ASSISTANT"));
    }
}
