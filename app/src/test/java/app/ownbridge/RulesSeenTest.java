// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RulesSeenTest {
    private static final RuleBook.State KNOWN = RuleBook.State.KNOWN;
    private static final RuleBook.State LOST = RuleBook.State.LOST;
    private static final RuleBook.State LOOK_AGAIN = RuleBook.State.LOOK_AGAIN;

    private final RulesSeen seen = new RulesSeen();

    @Test
    public void troubleIsToldOnlyAfterASecondLook() {
        assertTrue("it asks for a second look", seen.saw(LOST));
        assertEquals(LOOK_AGAIN, seen.state());
        assertFalse("one second look is enough", seen.saw(LOST));
        assertEquals("the same look does not confirm itself", LOOK_AGAIN, seen.state());

        seen.lookBegins();
        assertFalse(seen.saw(LOST));
        seen.lookEnds();
        assertEquals(LOST, seen.state());
    }

    /** Trouble with the owner's lists is told in the same way, and gives way to worse. */
    @Test
    public void listsThatAreLostNeedASecondLookToo() {
        assertTrue(seen.saw(RuleBook.State.LISTS_LOST));
        assertEquals(LOOK_AGAIN, seen.state());
        seen.lookBegins();
        seen.saw(RuleBook.State.LISTS_LOST);
        seen.lookEnds();
        assertEquals(RuleBook.State.LISTS_LOST, seen.state());
        assertFalse(seen.saw(LOST));
        assertEquals(LOST, seen.state());
    }

    @Test
    public void aFirstLookIsNoSecondLook() {
        seen.lookBegins();
        assertTrue(seen.saw(LOST));
        seen.lookEnds();
        assertEquals(LOOK_AGAIN, seen.state());
    }

    @Test
    public void rulesThatAreKnownTakeTheDoubtAway() {
        seen.saw(LOST);
        seen.saw(KNOWN);
        assertEquals(KNOWN, seen.state());
        assertTrue("so the next trouble needs two looks again", seen.saw(LOST));
        assertEquals("no trouble yet, but not known either", LOOK_AGAIN, seen.state());
    }

    @Test
    public void aSecondLookEndsWhenItIsOver() {
        seen.saw(LOST);
        seen.lookBegins();
        seen.saw(KNOWN);
        seen.lookEnds();
        assertTrue("this is a first look again", seen.saw(LOST));
        assertEquals(LOOK_AGAIN, seen.state());
    }

    @Test
    public void aDoubtIsForgottenWithTheRest() {
        seen.saw(LOST);
        seen.forget();
        assertTrue("a new doubt", seen.saw(LOST));
        seen.noLogYet(false);
        assertTrue("a new doubt", seen.saw(LOST));
        assertEquals(LOOK_AGAIN, seen.state());
    }

    /** Otherwise lost rules would never be told: the doubt stays, and nobody looks a second time. */
    @Test
    public void aSecondLookThatSawNothingIsFollowedByANewOne() {
        seen.saw(KNOWN);
        seen.saw(LOST);
        seen.lookBegins();
        seen.lookEnds(); // The store did not answer.
        assertTrue("it asks for a second look again", seen.saw(LOST));
        seen.lookBegins();
        seen.saw(LOST);
        seen.lookEnds();
        assertEquals(LOST, seen.state());
    }

    @Test
    public void onceToldAChangeOfTroubleNeedsNoSecondLook() {
        seen.noLogYet(true);
        assertEquals(LOST, seen.state());
        assertFalse(seen.saw(RuleBook.State.NOT_TRUSTED));
        assertEquals(RuleBook.State.NOT_TRUSTED, seen.state());
        assertFalse(seen.saw(LOST));
        assertEquals(LOST, seen.state());
    }

    @Test
    public void whatWasSeenIsForgottenWhenSomethingElseChangedThem() {
        seen.saw(KNOWN);
        seen.forget();
        assertEquals(LOOK_AGAIN, seen.state());
    }
}
