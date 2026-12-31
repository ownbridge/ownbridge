// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * Where the floating bar is and how its places are shared out: the sums behind {@link FloatingBar}.
 * Everything is in pixels of the space the bar floats in (the screen above the bottom bar of apps).
 * The grip comes first, at the top or the left, then one place for each tab. Plain Java, so it can
 * be tested on a computer.
 */
final class BarPlan {
    private static final float GAP_ABOVE_DP = 4;

    /** The edges the bar can sit on. Not the top: hard to reach, and next to the notifications. */
    enum Edge {
        LEFT, RIGHT, BOTTOM;

        /** The edge saved under this name. Anything else, such as damage, is the usual right edge. */
        static Edge named(String saved) {
            for (Edge each : values()) {
                if (each.name().equals(saved)) {
                    return each;
                }
            }
            return RIGHT;
        }
    }

    /** The fixed sizes of a bar, in pixels. */
    static final class Sizes {
        /** Across the bar, from one long side to the other. */
        final float thick;
        /** Between the bar and the edge of the screen, and the least at its two ends. */
        final float gap;
        /** From the last tab to the bar's round end. */
        final float end;
        /** The grip along the bar, with the round end before it: on a side edge, and on the bottom. */
        final float gripOnSide;
        final float gripOnBottom;
        /** The most one tab takes along the bar. It gets less when the tabs would not fit. */
        final float tab;

        Sizes(float thick, float gap, float end, float gripOnSide, float gripOnBottom, float tab) {
            this.thick = thick;
            this.gap = gap;
            this.end = end;
            this.gripOnSide = gripOnSide;
            this.gripOnBottom = gripOnBottom;
            this.tab = tab;
        }
    }

    /** How the slim bar and the wide one are built, in dp. The wide one has Google's sizes. */
    static Sizes sizes(boolean wide, float dp) {
        return wide ? new Sizes(64 * dp, 16 * dp, 8 * dp, 48 * dp, 34 * dp, 48 * dp)
                : new Sizes(44 * dp, 4 * dp, 8 * dp, 48 * dp, 34 * dp, 48 * dp);
    }

    /** What the desktop leaves free at the bottom for a bar there: the bar, the gap under it and a small one above. */
    static float roomAtBottom(boolean wide, float dp) {
        Sizes sizes = sizes(wide, dp);
        return sizes.gap + sizes.thick + GAP_ABOVE_DP * dp;
    }

    final Edge edge;
    /** The bar itself. */
    final float left;
    final float top;
    final float right;
    final float bottom;
    /** What the grip and one tab take along the bar. */
    final float grip;
    final float tab;

    private final int tabs;
    private final float gap;
    /** Where the bar may start along its edge. */
    private final float first;
    private final float last;

    /**
     * @param along where the bar is along its edge: 0 is as far up or left as it goes, 1 the other end
     * @param spaceWide the space the bar floats in
     */
    BarPlan(Edge edge, float along, int tabs, float spaceWide, float spaceHigh, Sizes sizes) {
        this.edge = edge;
        this.tabs = tabs;
        this.gap = sizes.gap;
        float space = upright(edge) ? spaceHigh : spaceWide;
        grip = upright(edge) ? sizes.gripOnSide : sizes.gripOnBottom;
        float room = space - 2 * gap - grip - sizes.end;
        tab = Math.max(0, Math.min(sizes.tab, room / Math.max(1, tabs)));
        float length = grip + tab * tabs + sizes.end;
        first = gap;
        last = Math.max(first, space - gap - length);
        float start = first + clampShare(along) * (last - first);
        if (upright(edge)) {
            left = edge == Edge.LEFT ? gap : spaceWide - gap - sizes.thick;
            right = left + sizes.thick;
            top = start;
            bottom = start + length;
        } else {
            left = start;
            right = start + length;
            bottom = spaceHigh - gap;
            top = bottom - sizes.thick;
        }
    }

    private static boolean upright(Edge edge) {
        return edge != Edge.BOTTOM;
    }

    boolean isUpright() {
        return upright(edge);
    }

    /** A share of the way along an edge, kept between 0 and 1. Damage (not a number) is the middle. */
    static float clampShare(float along) {
        return Float.isNaN(along) ? 0.5f : Math.max(0, Math.min(1, along));
    }

    /** Where a touch counts as being on the bar: the bar and the sliver between it and its edge. */
    boolean holds(float x, float y) {
        return x >= left - (edge == Edge.LEFT ? gap : 0) && x < right + (edge == Edge.RIGHT ? gap : 0)
                && y >= top && y < bottom + (edge == Edge.BOTTOM ? gap : 0);
    }

    /** Which tab this point is level with, or -1 for the grip. Past the last tab is the last tab. */
    int tabAt(float x, float y) {
        float into = (isUpright() ? y - top : x - left) - grip;
        if (into < 0 || tab <= 0 || tabs == 0) {
            return -1;
        }
        return Math.min(tabs - 1, (int) (into / tab));
    }

    /** Where a tab starts, along the bar. */
    float tabStart(int index) {
        return (isUpright() ? top : left) + grip + index * tab;
    }

    /**
     * The edge a bar carried by its grip belongs on: the nearest one, but only once it is nearer
     * than the present edge by {@code margin}, so the bar does not flicker between two of them.
     */
    static Edge edgeFor(float x, float y, float spaceWide, float spaceHigh, Edge now, float margin) {
        Edge best = now;
        float nearest = away(now, x, y, spaceWide, spaceHigh) - margin;
        for (Edge each : Edge.values()) {
            float distance = away(each, x, y, spaceWide, spaceHigh);
            if (each != now && distance < nearest) {
                best = each;
                nearest = distance;
            }
        }
        return best;
    }

    private static float away(Edge edge, float x, float y, float spaceWide, float spaceHigh) {
        switch (edge) {
            case LEFT:
                return x;
            case RIGHT:
                return spaceWide - x;
            default:
                return spaceHigh - y;
        }
    }

    /** The share of the way along this edge that puts the bar's start here. */
    float alongFor(float start) {
        return last <= first ? 0 : clampShare((start - first) / (last - first));
    }
}
