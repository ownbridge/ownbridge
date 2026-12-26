// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** An old list of apps must never pass for a new one, because pins are dropped by it. */
public class ReadOrderTest {
    private final ReadOrder order = new ReadOrder();

    @Test
    public void aListAskedForAtHomeIsFreshUntilTheOwnerLeaves() {
        order.arrived();
        int read = order.ask();
        assertFalse("nothing was read yet", order.isFresh());
        assertTrue(order.arrives(read));
        assertTrue(order.isFresh());
        order.left();
        assertFalse(order.isFresh());
        order.arrived();
        assertFalse("it is from the visit before", order.isFresh());
    }

    @Test
    public void aListThatArrivesAfterTheOwnerLeftIsNotFresh() {
        order.arrived();
        int read = order.ask();
        order.left();
        assertTrue("it can be used to draw", order.arrives(read));
        assertFalse(order.isFresh());
        order.arrived();
        assertFalse("not after coming back either", order.isFresh());
    }

    @Test
    public void anOldListThatArrivesInTheNextVisitIsNotFresh() {
        order.arrived();
        int old = order.ask();
        order.left();
        order.arrived();
        int fresh = order.ask();
        assertTrue(order.arrives(old));
        assertFalse(order.isFresh());
        assertTrue(order.arrives(fresh));
        assertTrue(order.isFresh());
    }

    @Test
    public void anOlderListDoesNotTakeThePlaceOfANewerOne() {
        order.arrived();
        int first = order.ask();
        int second = order.ask();
        assertTrue(order.arrives(second));
        assertFalse(order.arrives(first));
        assertTrue(order.isFresh());
    }
}
