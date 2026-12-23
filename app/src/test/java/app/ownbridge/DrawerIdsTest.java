// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * Drawers were first saved under three dog names. These tests keep what an older build saved
 * readable, because it holds the owner's widgets and the order of their tabs.
 */
public class DrawerIdsTest {
    @Test
    public void everyOldNameIsReadAsItsJob() {
        assertEquals("ASSISTANT", DrawerIds.current("PLUM"));
        assertEquals("LIBRARIAN", DrawerIds.current("ROSE"));
        assertEquals("GUARDIAN", DrawerIds.current("LUNA"));
    }

    @Test
    public void aNameThatWasNeverRenamedStaysAsItIs() {
        assertEquals("MUSIC", DrawerIds.current("MUSIC"));
        assertEquals("desktop", DrawerIds.current("desktop"));
        assertEquals("ASSISTANT", DrawerIds.current("ASSISTANT"));
        assertEquals("", DrawerIds.current(""));
    }

    @Test
    public void theOldNameOfARenamedDrawerIsKnownForTheKeysAnOlderBuildWrote() {
        assertEquals("PLUM", DrawerIds.oldName("ASSISTANT"));
        assertEquals("ROSE", DrawerIds.oldName("LIBRARIAN"));
        assertEquals("LUNA", DrawerIds.oldName("GUARDIAN"));
        assertNull(DrawerIds.oldName("MUSIC"));
        assertNull(DrawerIds.oldName("desktop"));
    }
}
