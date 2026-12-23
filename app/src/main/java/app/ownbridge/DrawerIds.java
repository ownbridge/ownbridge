// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.Arrays;
import java.util.List;

/**
 * The names the phone saves drawers under. The first builds named three drawers after dogs; they
 * are now called by their jobs. Anything saved under an old name is still read, and is written back
 * under the new one. Plain Java, so it can be tested on a computer.
 */
final class DrawerIds {
    private static final List<String> OLD = Arrays.asList("PLUM", "ROSE", "LUNA");
    private static final List<String> NEW = Arrays.asList("ASSISTANT", "LIBRARIAN", "GUARDIAN");

    private DrawerIds() {
    }

    /** The name a drawer goes by now. Any name that was never renamed comes back as it is. */
    static String current(String saved) {
        int at = OLD.indexOf(saved);
        return at < 0 ? saved : NEW.get(at);
    }

    /** The name an older build saved this drawer under, or null if it was never renamed. */
    static String oldName(String current) {
        int at = NEW.indexOf(current);
        return at < 0 ? null : OLD.get(at);
    }
}
