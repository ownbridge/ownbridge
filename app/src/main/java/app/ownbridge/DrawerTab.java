// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

import java.util.Collections;

/**
 * One tab on a side of the screen: a tall half hexagon with a band round its three edges. The band
 * turns from light to dark in a corner, so two of its edges are the opposite of the dark or light
 * mode in use. The view is wider than the drawing, so that it is easy to press.
 */
public class DrawerTab extends View {
    private static final float WIDTH = 34; // Of the drawing, in dp.
    private static final float BAND = 5.5f;
    private static final float LINE = 1.3f;
    /** The edges run at 30 degrees, as on the hexagon. */
    private static final float RISE = (float) Math.tan(Math.toRadians(30));
    private static final float STRETCH = (float) (1 / Math.cos(Math.toRadians(30)));
    private static final float SYMBOL = 24; // The symbol's side, in dp.
    private static final float SYMBOL_ROOM = 26; // How far a symbol pushes the name's space down.

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final float dp;
    private final float textSize;
    private final int dark;
    private final int light;
    private final boolean night;
    private String label = "";
    /** Drawn above the name, or null. Only the three roles have one. */
    private Drawable symbol;
    /** Whether a swipe starting here belongs to OwnBridge and not to Android's back gesture. */
    private boolean keepFromBack;
    /** A tab on the right edge is the left one drawn the other way round. */
    private boolean onRight;

    public DrawerTab(Context context, AttributeSet attributes) {
        super(context, attributes);
        dp = getResources().getDisplayMetrics().density;
        textSize = 14 * getResources().getDisplayMetrics().scaledDensity;
        dark = context.getColor(R.color.art_dark);
        light = context.getColor(R.color.art_light);
        night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(LINE * dp);
        line.setStrokeMiter(1.9f);
        line.setColor(context.getColor(R.color.art_line));
        words.setTextAlign(Paint.Align.CENTER);
        words.setTypeface(Typeface.DEFAULT_BOLD);
        words.setColor(context.getColor(R.color.art_line));
    }

    void setLabel(String name) {
        label = name;
        invalidate();
    }

    void setSymbol(Drawable drawing) {
        symbol = drawing;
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
        float inner = wide - BAND * dp; // Where the band's inner edge is.
        float inset = LINE * dp / 2; // Keeps the outline inside the view.
        float tall = getHeight() - 2 * inset;

        canvas.save();
        canvas.translate(0, inset);
        canvas.save();
        if (onRight) {
            canvas.scale(-1, 1, getWidth() / 2f, 0);
        }
        drawShape(canvas, wide, inner, tall);
        canvas.restore();

        // Outside the mirroring, so that the name and the symbol are not reversed.
        float middle = onRight ? getWidth() - inner / 2 : inner / 2;
        float top = wide * RISE;
        float bottom = tall - wide * RISE;
        if (symbol != null) {
            int half = Math.round(SYMBOL * dp / 2);
            int left = Math.round(middle) - half;
            int above = Math.round(top + dp);
            symbol.setBounds(left, above, left + 2 * half, above + 2 * half);
            symbol.draw(canvas);
            top += SYMBOL_ROOM * dp;
        }
        drawLabel(canvas, middle, (top + bottom) / 2, bottom - top + BAND * dp);
        canvas.restore();
    }

    /** The left tab: its face, then the solid part of the band, then the outlined part. */
    private void drawShape(Canvas canvas, float wide, float inner, float tall) {
        float corner = wide * RISE; // How far down the outer corner is.
        float innerCorner = corner + (wide - inner) * RISE;
        float band = (wide - inner) * STRETCH; // The band's height where it meets the screen's edge.

        fill.setColor(night ? dark : light);
        path(0, 0, wide, corner, wide, tall - corner, 0, tall);
        canvas.drawPath(shape, fill);
        if (night) {
            path(wide, corner, 0, 0, 0, band, inner, innerCorner,
                    inner, tall - innerCorner, wide, tall - corner);
            part(canvas, light);
            path(wide, tall - corner, inner, tall - innerCorner, 0, tall - band, 0, tall);
            part(canvas, dark);
        } else {
            path(wide, tall - corner, wide, corner, inner, innerCorner,
                    inner, tall - innerCorner, 0, tall - band, 0, tall);
            part(canvas, dark);
            path(0, 0, 0, band, inner, innerCorner, wide, corner);
            part(canvas, light);
        }
    }

    private void part(Canvas canvas, int colour) {
        fill.setColor(colour);
        canvas.drawPath(shape, fill);
        canvas.drawPath(shape, line);
    }

    /** Sets {@link #shape} to a closed shape through these points, given as x, y, x, y. */
    private void path(float... points) {
        shape.reset();
        shape.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) {
            shape.lineTo(points[i], points[i + 1]);
        }
        shape.close();
    }

    /** The name, reading top to bottom, made smaller if the phone's font size makes it too long. */
    private void drawLabel(Canvas canvas, float x, float y, float room) {
        words.setTextSize(textSize);
        float length = words.measureText(label);
        if (length > room) {
            words.setTextSize(textSize * room / length);
        }
        canvas.save();
        canvas.rotate(90, x, y);
        canvas.drawText(label, x, y - (words.ascent() + words.descent()) / 2, words);
        canvas.restore();
    }
}
