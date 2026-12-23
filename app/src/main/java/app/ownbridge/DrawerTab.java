// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import java.util.Collections;

/**
 * One tab on a side of the screen, drawn like the front of an old metal drawer cabinet. The view
 * is wider than the drawing, so that it is easy to press.
 */
public class DrawerTab extends View {
    private static final float WIDTH = 34; // Of the drawing, in dp.
    private static final float SLOPE = 16; // How far the outer corners are cut back.
    private static final float LIP = 8; // Width of the second, inner line.

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final float dp;
    private String label = "";
    /** Whether a swipe starting here belongs to OwnBridge and not to Android's back gesture. */
    private boolean keepFromBack;
    /** A tab on the right edge is the left one drawn the other way round. */
    private boolean onRight;

    public DrawerTab(Context context, AttributeSet attributes) {
        super(context, attributes);
        dp = getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        words.setTextAlign(Paint.Align.CENTER);
        words.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
        words.setTypeface(Typeface.DEFAULT_BOLD);
    }

    void setLabel(String name) {
        label = name;
        invalidate();
    }

    void setOnRight() {
        onRight = true;
        invalidate();
    }

    /** Android honours this for no more than 200 dp of each side of the screen. */
    void keepFromBackGesture(boolean keep) {
        keepFromBack = keep;
        requestLayout();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        setSystemGestureExclusionRects(keepFromBack
                ? Collections.singletonList(new Rect(0, 0, getWidth(), getHeight()))
                : Collections.emptyList());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float wide = WIDTH * dp;
        float tall = getHeight();
        float slope = SLOPE * dp;
        float lip = LIP * dp;

        canvas.save();
        if (onRight) {
            canvas.scale(-1, 1, getWidth() / 2f, 0);
        }
        fill.setColor(getContext().getColor(R.color.tab_face));
        outline(wide, tall, slope);
        canvas.drawPath(shape, fill);
        line.setColor(getContext().getColor(R.color.tab_edge));
        line.setStrokeWidth(1.6f * dp);
        canvas.drawPath(shape, line);

        line.setColor(getContext().getColor(R.color.tab_line));
        canvas.drawLine(0, slope - lip * 0.6f, wide - lip, slope + lip * 0.8f, line);
        canvas.drawLine(wide - lip, slope + lip * 0.8f, wide - lip, tall - slope - lip * 0.8f, line);
        canvas.drawLine(wide - lip, tall - slope - lip * 0.8f, 0, tall - slope + lip * 0.6f, line);
        // Hatching along the outer lip.
        line.setStrokeWidth(dp);
        for (float y = slope + lip * 2; y < tall - slope - lip * 2; y += 4 * dp) {
            canvas.drawLine(wide - lip + 2 * dp, y + 2 * dp, wide - 2 * dp, y, line);
        }

        canvas.restore();

        float middle = (wide - lip) / 2; // Outside the mirroring, so the name is not reversed.
        drawLabel(canvas, onRight ? getWidth() - middle : middle, tall / 2);
    }

    private void outline(float wide, float tall, float slope) {
        shape.reset();
        shape.moveTo(0, dp);
        shape.lineTo(wide, slope);
        shape.lineTo(wide, tall - slope);
        shape.lineTo(0, tall - dp);
        shape.close();
    }

    /** The name, reading top to bottom, on a plain plate. */
    private void drawLabel(Canvas canvas, float x, float y) {
        canvas.save();
        canvas.rotate(90, x, y);
        float half = words.measureText(label) / 2 + 8 * dp;
        float high = 10 * dp;
        fill.setColor(getContext().getColor(R.color.tab_plate));
        canvas.drawRoundRect(x - half, y - high, x + half, y + high, 4 * dp, 4 * dp, fill);
        line.setColor(getContext().getColor(R.color.tab_edge));
        line.setStrokeWidth(dp);
        canvas.drawRoundRect(x - half, y - high, x + half, y + high, 4 * dp, 4 * dp, line);
        words.setColor(getContext().getColor(R.color.text));
        canvas.drawText(label, x, y - (words.ascent() + words.descent()) / 2, words);
        canvas.restore();
    }
}
