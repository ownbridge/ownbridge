// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * How fast a list should scroll while a finger carries something near its top or bottom edge: not
 * at all away from the edges, faster the closer the finger is, fastest at the edge and beyond it.
 * Plain Java, so it can be tested on a computer.
 */
final class EdgeScroll {
    private EdgeScroll() {
    }

    /**
     * Pixels to scroll in one frame: negative is up, positive is down, 0 is none.
     *
     * @param fingerY where the finger is, in screen pixels
     * @param top the list's top edge, in screen pixels
     * @param bottom the list's bottom edge, in screen pixels
     * @param zone how far in from each edge scrolling starts
     * @param fastest the most pixels one frame may scroll
     */
    static int step(float fingerY, float top, float bottom, float zone, float fastest) {
        if (zone <= 0 || bottom <= top) {
            return 0;
        }
        // On a short list the two zones may not overlap, or the middle would scroll both ways.
        float reach = Math.min(zone, (bottom - top) / 3f);
        if (fingerY < top + reach) {
            return -pixels(fastest, (top + reach - fingerY) / reach);
        }
        if (fingerY > bottom - reach) {
            return pixels(fastest, (fingerY - (bottom - reach)) / reach);
        }
        return 0;
    }

    private static int pixels(float fastest, float near) {
        return Math.max(1, Math.round(fastest * Math.min(1f, near)));
    }
}
