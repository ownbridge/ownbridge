// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * How fast a list should scroll while a finger carries something near its top or bottom edge: not
 * at all away from the edges, faster the closer the finger is, fastest at the edge and beyond it.
 * Plain Java, so it can be tested on a computer.
 */
final class EdgeScroll {
    /** After a hitch the list goes on from where it is, instead of jumping. */
    private static final long LONGEST_FRAME_MS = 50;

    private long lastFrame;
    /** The part of a pixel that is still to be scrolled. */
    private float owed;

    /** The scrolling starts at this moment. */
    void start(long now) {
        lastFrame = now;
        owed = 0;
    }

    /**
     * Whole pixels to scroll in the frame drawn now. It goes by the time since the last frame, so the
     * list is as fast on a screen that draws 120 times a second as on one that draws 60 times.
     */
    int pixels(float speed, long now) {
        long passed = Math.max(0, Math.min(LONGEST_FRAME_MS, now - lastFrame));
        lastFrame = now;
        owed += speed * passed / 1000f;
        int whole = (int) owed;
        owed -= whole;
        return whole;
    }

    /**
     * Pixels to scroll in a second: negative is up, positive is down, 0 is none.
     *
     * @param fingerY where the finger is, in screen pixels
     * @param top the list's top edge, in screen pixels
     * @param bottom the list's bottom edge, in screen pixels
     * @param zone how far in from each edge scrolling starts
     * @param fastest the most pixels to scroll in a second
     */
    static float speed(float fingerY, float top, float bottom, float zone, float fastest) {
        if (zone <= 0 || bottom <= top) {
            return 0;
        }
        // On a short list the two zones may not overlap, or the middle would scroll both ways.
        float reach = Math.min(zone, (bottom - top) / 3f);
        if (fingerY < top + reach) {
            return -fastest * Math.min(1f, (top + reach - fingerY) / reach);
        }
        if (fingerY > bottom - reach) {
            return fastest * Math.min(1f, (fingerY - (bottom - reach)) / reach);
        }
        return 0;
    }
}
