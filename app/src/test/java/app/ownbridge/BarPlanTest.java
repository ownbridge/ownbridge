// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BarPlanTest {
    private static final float NEAR = 0.01f;
    /** A phone 412 dp wide with 780 dp above the bottom bar, at one pixel to the dp. */
    private static final float WIDE = 412;
    private static final float HIGH = 780;
    private static final BarPlan.Sizes SLIM = BarPlan.sizes(false, 1);
    private static final BarPlan.Sizes GOOGLE = BarPlan.sizes(true, 1);

    private static BarPlan slim(BarPlan.Edge edge, float along) {
        return new BarPlan(edge, along, 8, WIDE, HIGH, SLIM);
    }

    @Test
    public void theSlimBarStaysInTheRoomTheDesktopLeaves() {
        // The desktop leaves 52 dp free on each side (home.xml).
        assertTrue(slim(BarPlan.Edge.LEFT, 0.5f).right <= 52);
        assertTrue(slim(BarPlan.Edge.RIGHT, 0.5f).left >= WIDE - 52);
    }

    @Test
    public void atTheBottomTheDesktopEndsAboveBothBars() {
        assertEquals("the same as in home.xml", 52, BarPlan.roomAtBottom(false, 1), NEAR);
        assertTrue(slim(BarPlan.Edge.BOTTOM, 0.5f).top >= HIGH - BarPlan.roomAtBottom(false, 1));
        BarPlan wide = new BarPlan(BarPlan.Edge.BOTTOM, 0.5f, 8, WIDE, HIGH, GOOGLE);
        assertTrue(wide.top >= HIGH - BarPlan.roomAtBottom(true, 1));
    }

    @Test
    public void everyPlaceOnASideIsAtLeast48() {
        for (BarPlan.Edge edge : new BarPlan.Edge[] {BarPlan.Edge.LEFT, BarPlan.Edge.RIGHT}) {
            BarPlan plan = slim(edge, 0.5f);
            assertEquals(48, plan.tab, NEAR);
            assertEquals(48, plan.grip, NEAR);
        }
        // Across, a touch between the bar and the edge of the screen counts too.
        assertTrue(slim(BarPlan.Edge.LEFT, 0).holds(0, 100));
        assertTrue(slim(BarPlan.Edge.LEFT, 0).holds(47.9f, 100));
        assertTrue(slim(BarPlan.Edge.RIGHT, 0).holds(WIDE - 0.1f, 100));
    }

    @Test
    public void alongTheBottomEightTabsStillFit() {
        BarPlan plan = slim(BarPlan.Edge.BOTTOM, 1);
        assertTrue("about 45 dp each, was " + plan.tab, plan.tab > 44.9f && plan.tab < 46);
        assertTrue(plan.left >= 4 && plan.right <= WIDE - 4 + NEAR);
        assertEquals(HIGH - 4, plan.bottom, NEAR);
    }

    @Test
    public void bothEndsOfEveryEdgeAreOnTheScreen() {
        for (BarPlan.Sizes sizes : new BarPlan.Sizes[] {SLIM, GOOGLE}) {
            for (BarPlan.Edge edge : BarPlan.Edge.values()) {
                for (float along : new float[] {-3, 0, 0.5f, 1, 7, Float.NaN}) {
                    BarPlan plan = new BarPlan(edge, along, 8, WIDE, HIGH, sizes);
                    assertTrue(edge + " " + along, plan.left >= 0 && plan.top >= 0
                            && plan.right <= WIDE + NEAR && plan.bottom <= HIGH + NEAR);
                }
            }
        }
    }

    @Test
    public void inALowSpaceTheTabsShrinkInsteadOfLeavingTheScreen() {
        BarPlan plan = new BarPlan(BarPlan.Edge.LEFT, 1, 8, 800, 300, SLIM);
        assertTrue(plan.bottom <= 300);
        assertTrue(plan.tab > 0);
        // No space at all, as before the first layout, must not break the sums.
        assertEquals(0, new BarPlan(BarPlan.Edge.LEFT, 1, 8, 0, 0, SLIM).tab, NEAR);
        assertEquals(-1, new BarPlan(BarPlan.Edge.LEFT, 1, 8, 0, 0, SLIM).tabAt(10, 100));
    }

    @Test
    public void aPointIsMatchedToTheGripOrItsTab() {
        for (BarPlan.Edge edge : BarPlan.Edge.values()) {
            BarPlan plan = slim(edge, 0.3f);
            float across = plan.isUpright() ? plan.left + 5 : plan.top + 5;
            assertEquals(-1, at(plan, (plan.isUpright() ? plan.top : plan.left) + 1, across));
            for (int i = 0; i < 8; i++) {
                assertEquals(i, at(plan, plan.tabStart(i) + plan.tab / 2, across));
            }
            assertEquals("the round end belongs to the last tab", 7,
                    at(plan, (plan.isUpright() ? plan.bottom : plan.right) - 1, across));
        }
    }

    private static int at(BarPlan plan, float along, float across) {
        return plan.isUpright() ? plan.tabAt(across, along) : plan.tabAt(along, across);
    }

    @Test
    public void aTouchBesideTheBarIsNotOnIt() {
        BarPlan plan = slim(BarPlan.Edge.RIGHT, 0.5f);
        assertFalse(plan.holds(plan.left - 1, plan.top + 60));
        assertFalse(plan.holds(plan.left + 5, plan.top - 1));
        assertFalse(plan.holds(5, plan.top + 60));
    }

    @Test
    public void theBarGoesToTheNearestEdgeButNotTheTop() {
        assertEquals(BarPlan.Edge.LEFT, edge(30, 300, BarPlan.Edge.RIGHT));
        assertEquals(BarPlan.Edge.RIGHT, edge(380, 300, BarPlan.Edge.LEFT));
        assertEquals(BarPlan.Edge.BOTTOM, edge(200, 770, BarPlan.Edge.LEFT));
        assertEquals("near the top it keeps to a side", BarPlan.Edge.LEFT,
                edge(150, 2, BarPlan.Edge.LEFT));
    }

    @Test
    public void halfwayBetweenTwoEdgesItStaysWhereItWas() {
        assertEquals(BarPlan.Edge.LEFT, edge(210, 300, BarPlan.Edge.LEFT));
        assertEquals(BarPlan.Edge.RIGHT, edge(202, 300, BarPlan.Edge.RIGHT));
    }

    private static BarPlan.Edge edge(float x, float y, BarPlan.Edge now) {
        return BarPlan.edgeFor(x, y, WIDE, HIGH, now, 24);
    }

    @Test
    public void thePlaceAlongAnEdgeSurvivesBeingSaved() {
        for (BarPlan.Edge edge : BarPlan.Edge.values()) {
            BarPlan plan = new BarPlan(edge, 0.25f, 5, WIDE, HIGH, SLIM);
            assertEquals(0.25f, plan.alongFor(plan.isUpright() ? plan.top : plan.left), NEAR);
            assertEquals(0, plan.alongFor(-500), NEAR);
            assertEquals(1, plan.alongFor(5000), NEAR);
        }
    }

    @Test
    public void aDamagedEdgeIsTheRight() {
        assertEquals(BarPlan.Edge.BOTTOM, BarPlan.Edge.named("BOTTOM"));
        assertEquals(BarPlan.Edge.RIGHT, BarPlan.Edge.named("TOP"));
        assertEquals(BarPlan.Edge.RIGHT, BarPlan.Edge.named(""));
        assertEquals(BarPlan.Edge.RIGHT, BarPlan.Edge.named(null));
    }
}
