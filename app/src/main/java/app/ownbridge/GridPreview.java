// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A small drawing of the desktop's most used and pinned apps, as the settings would make them:
 * the rows, the apps per row, the icon size and whether names show. It changes as the owner moves
 * a slider, so the effect is seen before leaving the page.
 */
final class GridPreview extends View {
    private static final int CAPTION_DP = 22;
    private static final int GAP_DP = 8;
    private static final int NAME_DP = 12;
    private static final int PAGE_SIDE_DP = 20;

    private final float dp;
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint caption = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF shape = new RectF();

    private int iconPercent = IconSize.STANDARD_PERCENT;
    private int columns = 6;
    private int mostUsedRows = 1;
    private int pinnedRows = 1;
    private boolean showNames = true;

    GridPreview(Context context, int textColour) {
        super(context);
        dp = context.getResources().getDisplayMetrics().density;
        icon.setColor(textColour);
        icon.setAlpha(110);
        name.setColor(textColour);
        name.setAlpha(70);
        caption.setColor(textColour);
        caption.setTextSize(13 * dp);
    }

    void show(int newIconPercent, int newColumns, int newMostUsedRows, int newPinnedRows,
            boolean newShowNames) {
        iconPercent = newIconPercent;
        columns = newColumns;
        mostUsedRows = newMostUsedRows;
        pinnedRows = newPinnedRows;
        showNames = newShowNames;
        requestLayout();
        invalidate();
    }

    private int iconSide(int widthPx) {
        return IconSize.pixels(iconPercent, dp, widthPx / columns);
    }

    private int cellHeight(int widthPx) {
        return iconSide(widthPx) + Math.round((showNames ? NAME_DP + GAP_DP : GAP_DP) * dp);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int inner = width - Math.round(2 * PAGE_SIDE_DP * dp);
        int rows = mostUsedRows + pinnedRows;
        int captions = (mostUsedRows > 0 ? 1 : 0) + (pinnedRows > 0 ? 1 : 0);
        int height = Math.round(captions * CAPTION_DP * dp) + rows * cellHeight(inner)
                + Math.round(GAP_DP * dp);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int side = Math.round(PAGE_SIDE_DP * dp);
        int inner = getWidth() - 2 * side;
        float top = 0;
        top = block(canvas, getContext().getString(R.string.most_used), mostUsedRows, side, inner, top);
        block(canvas, getContext().getString(R.string.pinned_apps), pinnedRows, side, inner, top);
    }

    /** One captioned block of rows, or nothing if it has none. Returns where the next block starts. */
    private float block(Canvas canvas, String title, int rows, int left, int inner, float top) {
        if (rows == 0) {
            return top;
        }
        canvas.drawText(title, left, top + CAPTION_DP * dp * 0.75f, caption);
        top += CAPTION_DP * dp;
        int cellWidth = inner / columns;
        int iconSide = iconSide(inner);
        int cellHeight = cellHeight(inner);
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                float x = left + column * cellWidth + (cellWidth - iconSide) / 2f;
                float y = top + row * cellHeight;
                shape.set(x, y, x + iconSide, y + iconSide);
                canvas.drawRoundRect(shape, iconSide * 0.25f, iconSide * 0.25f, icon);
                if (showNames) {
                    float nameWidth = Math.min(iconSide, cellWidth - 8 * dp) * 0.8f;
                    float centre = left + column * cellWidth + cellWidth / 2f;
                    float lineTop = y + iconSide + 4 * dp;
                    shape.set(centre - nameWidth / 2, lineTop, centre + nameWidth / 2,
                            lineTop + 4 * dp);
                    canvas.drawRoundRect(shape, 2 * dp, 2 * dp, name);
                }
            }
        }
        return top + rows * cellHeight;
    }
}
