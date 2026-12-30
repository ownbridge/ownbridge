// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;

/**
 * What the owner chose about clearing: whether everything that is not important goes from the screen. It is among the
 * guarded settings, in the {@link RuleBook}, so that nobody can switch it on behind the owner's back. Outside the store
 * stands one word more, see {@link QuietNotes}, so that it can always be stopped.
 *
 * <p>An empty white list can be lost, or empty on purpose. The two look the same, and with clearing on nothing would
 * ring any more. So it only counts as meant if the owner said so. Plain Java.
 */
final class Clearing {
    static final Clearing OFF = new Clearing(false, false);
    private static final int FORMAT = 1;

    final boolean on;
    /** The owner said that the white list is empty on purpose. */
    final boolean emptyIsMeant;

    private Clearing(boolean on, boolean emptyIsMeant) {
        this.on = on;
        this.emptyIsMeant = emptyIsMeant;
    }

    static Clearing on(boolean emptyIsMeant) {
        return new Clearing(true, emptyIsMeant);
    }

    /** @param lists null if nobody can tell now what is on them. Then it cannot work */
    boolean worksWith(OwnerLists lists) {
        return on && lists != null && (emptyIsMeant || !lists.white().isEmpty());
    }

    byte[] bytes() {
        return new byte[] {FORMAT, (byte) (on ? 1 : 0), (byte) (emptyIsMeant ? 1 : 0)};
    }

    static Clearing read(byte[] saved) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved))) {
            if (in.readUnsignedByte() != FORMAT) {
                throw new IOException("Damaged, or from a newer OwnBridge");
            }
            Clearing found = new Clearing(in.readBoolean(), in.readBoolean());
            if (in.read() != -1) {
                throw new IOException("There is more in it than there should be");
            }
            return found;
        }
    }
}
