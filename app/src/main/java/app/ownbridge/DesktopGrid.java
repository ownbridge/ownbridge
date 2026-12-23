// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

/**
 * The desktop: a grid of equal cells. Widgets and app icons are placed on it by cell and sized in
 * whole cells. This view knows the size of a cell and puts a child on the cells it is told to; what
 * goes where is {@link DesktopPlan}'s business and what is drawn is {@link Desktop}'s.
 */
public final class DesktopGrid extends FrameLayout {
    /** Room left round a child inside its cells, so neighbours do not touch. */
    private static final int INSET_DP = 2;

    private final float dp;
    private int columns = 6;
    private Runnable onResized = () -> { };
    /** Shows which cell a carried app would land on. Lives in the overlay, so a redraw keeps it. */
    private View marker;
    private boolean markerAllowed;

    public DesktopGrid(Context context, AttributeSet attributes) {
        super(context, attributes);
        dp = context.getResources().getDisplayMetrics().density;
        // A widget being moved may pass over the edge of its cell.
        setClipChildren(false);
    }

    /** Told when the grid gets its size, or a new one, so the desktop can be drawn to fit. */
    void setOnResized(Runnable action) {
        onResized = action;
    }

    void setColumns(int newColumns) {
        columns = Math.max(1, newColumns);
    }

    int columns() {
        return columns;
    }

    /** False until the screen has given this view its size. */
    boolean isMeasured() {
        return getWidth() > 0 && getHeight() > 0;
    }

    int cellWidthPx() {
        return getWidth() / columns;
    }

    int cellHeightPx() {
        return cellWidthPx(); // Cells are square.
    }

    int cellWidthDp() {
        return Math.round(cellWidthPx() / dp);
    }

    int cellHeightDp() {
        return Math.round(cellHeightPx() / dp);
    }

    /** How many whole rows of cells the grid has room for. Zero until it is measured. */
    int rows() {
        int cell = cellHeightPx();
        return cell <= 0 ? 0 : getHeight() / cell;
    }

    /**
     * The space left over under the last whole row is shared between the top and the bottom, so
     * the cells sit in the middle of the grid. This is how far down the first row starts.
     */
    int topOffsetPx() {
        int cell = cellHeightPx();
        return cell <= 0 ? 0 : (getHeight() - rows() * cell) / 2;
    }

    /** Puts a view on these cells, with its size set to fill them. */
    void place(View child, DesktopPlan.Cells cells) {
        int inset = Math.round(INSET_DP * dp);
        LayoutParams size = new LayoutParams(cells.cols * cellWidthPx() - 2 * inset,
                cells.rows * cellHeightPx() - 2 * inset);
        size.leftMargin = cells.col * cellWidthPx() + inset;
        size.topMargin = topOffsetPx() + cells.row * cellHeightPx() + inset;
        child.setLayoutParams(size);
    }

    /** The size in pixels of a block this many cells wide, to match what {@link #place} gives. */
    int widthOf(int cells) {
        return cells * cellWidthPx() - 2 * Math.round(INSET_DP * dp);
    }

    int heightOf(int cells) {
        return cells * cellHeightPx() - 2 * Math.round(INSET_DP * dp);
    }

    /** The whole cells that a size in pixels comes nearest to. At least one. */
    int cellsWide(float widthPx) {
        return Math.max(1, Math.round((widthPx + 2 * INSET_DP * dp) / cellWidthPx()));
    }

    int cellsTall(float heightPx) {
        return Math.max(1, Math.round((heightPx + 2 * INSET_DP * dp) / cellHeightPx()));
    }

    /**
     * The cell under a point on the screen, as a block one cell big, or null if the point is not
     * over a whole cell of the grid (outside it, or in the strips left over above and below).
     */
    DesktopPlan.Cells cellAtScreen(float screenX, float screenY) {
        if (!isMeasured()) {
            return null;
        }
        int[] at = new int[2];
        getLocationOnScreen(at);
        float x = screenX - at[0];
        float y = screenY - at[1] - topOffsetPx();
        if (x < 0 || y < 0 || x >= columns * cellWidthPx() || y >= rows() * cellHeightPx()) {
            return null;
        }
        return new DesktopPlan.Cells((int) (x / cellWidthPx()), (int) (y / cellHeightPx()), 1, 1);
    }

    /** Outlines a cell while a finger carries an app over it: white where it can go, red where not. */
    void markCell(DesktopPlan.Cells cells, boolean allowed) {
        if (marker == null) {
            marker = new View(getContext());
            getOverlay().add(marker);
            markerAllowed = !allowed; // Forces the look below to be set.
        }
        if (allowed != markerAllowed) {
            markerAllowed = allowed;
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(12 * dp);
            shape.setColor(allowed ? 0x44FFFFFF : 0x44FF4444);
            shape.setStroke(Math.round(2 * dp), allowed ? 0xCCFFFFFF : 0xCCFF4444);
            marker.setBackground(shape);
        }
        int inset = Math.round(INSET_DP * dp);
        int left = cells.col * cellWidthPx() + inset;
        int top = topOffsetPx() + cells.row * cellHeightPx() + inset;
        marker.layout(left, top, left + widthOf(cells.cols), top + heightOf(cells.rows));
    }

    void clearMarker() {
        if (marker != null) {
            getOverlay().remove(marker);
            marker = null;
        }
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width > 0 && height > 0) {
            // Not drawn from inside the layout pass, which is not allowed to change the layout.
            post(onResized);
        }
    }
}
