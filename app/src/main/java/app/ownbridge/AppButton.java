// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/**
 * The app button: a drawbridge that goes up with the swipe, and shows how far the apps are open.
 * The road is three dashes on two pillars, and only the middle dash moves. Closed, it is flat. Pinned,
 * it is halfway up. With all apps, it stands upright.
 *
 * While an app is carried, a ring says the button can take it, and the ring brightens while the
 * app is held over the button, as the pinned panel is about to open.
 */
public class AppButton extends View {
    static final int CLOSED = 0;
    static final int PINNED = 1;
    static final int ALL_APPS = 2;

    /** The button's round face, across, in the layout's 74 dp height. */
    static final int FACE_DP = 70;
    /**
     * The drawing is made on a grid of 24 by 24, like the other icons. Its side, as a share of the face. The road
     * is on the grid's middle line, so on the middle line of the button too.
     */
    private static final float DRAWING = 0.78f;
    private static final float GRID = 24;
    private static final float ROAD_Y = GRID / 2;
    /** Half the thickness of the road. */
    private static final float HALF_ROAD = 0.95f;
    /** The middle dash, from its foot, which it turns on, to its other end. */
    private static final float FOOT_X = 6.9f;
    private static final float DASH_END_X = GRID - FOOT_X;
    private static final float UPRIGHT_DEGREES = 90;
    /** The blue is this much wider, and the ink lies over it, so no gap shows where the two meet. */
    private static final float OVERLAP = 0.1f;
    private static final float ARMED_LEVEL = 0.75f;

    private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blue = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Drawn apart from the fill. With both in one paint, one pillar came out with a ragged edge. */
    private final Paint blueEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The outer side of both pillars, and the two ends of the road. */
    private final Path fixedInk = new Path();
    /** The inner side of both pillars, which is in the shade. */
    private final Path fixedBlue = new Path();
    /** Where the drawing is now, between {@link #CLOSED} and {@link #ALL_APPS}. */
    private float open;
    private int wanted = CLOSED;
    private ValueAnimator moving;
    /** How bright the ring is, 0 (none) to 1. */
    private float hintLevel;
    private ValueAnimator hinting;

    public AppButton(Context context, AttributeSet attributes) {
        super(context, attributes);
        face.setColor(context.getColor(R.color.art_ground));
        hint.setColor(context.getColor(R.color.art_line));
        hint.setStyle(Paint.Style.STROKE);
        hint.setStrokeWidth(3 * context.getResources().getDisplayMetrics().density);
        ink.setColor(context.getColor(R.color.art_ink));
        blue.setColor(context.getColor(R.color.art_blue));
        blueEdge.setColor(blue.getColor());
        blueEdge.setStyle(Paint.Style.STROKE);
        blueEdge.setStrokeWidth(OVERLAP);
        addShape(fixedInk, 6.5f, 13.75f, 2.62f, 19.28f, 4.18f, 20.37f, 6.5f, 17.06f);
        addShape(fixedInk, 17.5f, 13.75f, 21.38f, 19.28f, 19.82f, 20.37f, 17.5f, 17.06f);
        fixedInk.addRect(1, ROAD_Y - HALF_ROAD, 6.1f, ROAD_Y + HALF_ROAD, Path.Direction.CW);
        fixedInk.addRect(17.9f, ROAD_Y - HALF_ROAD, 23, ROAD_Y + HALF_ROAD, Path.Direction.CW);
        addShape(fixedBlue, 6.5f, 13.75f, 10.38f, 19.28f, 8.82f, 20.37f, 6.5f, 17.06f);
        addShape(fixedBlue, 17.5f, 13.75f, 13.62f, 19.28f, 15.18f, 20.37f, 17.5f, 17.06f);
    }

    /** Adds a closed shape with these corners, given as x, y, x, y and so on. */
    private static void addShape(Path path, float... corners) {
        path.moveTo(corners[0], corners[1]);
        for (int i = 2; i < corners.length; i += 2) {
            path.lineTo(corners[i], corners[i + 1]);
        }
        path.close();
    }

    /** Moves the drawing to {@link #CLOSED}, {@link #PINNED} or {@link #ALL_APPS}. */
    void showOpen(int stage) {
        if (stage == wanted) {
            return;
        }
        wanted = stage;
        if (moving != null) {
            moving.cancel();
        }
        moving = ValueAnimator.ofFloat(open, stage).setDuration(220);
        moving.addUpdateListener(step -> {
            open = (float) step.getAnimatedValue();
            invalidate();
        });
        moving.start();
    }

    /** A carried app can be dropped here (on) or the carry is over (off). The ring comes up at once. */
    void showDropHint(boolean on) {
        animateHint(on ? ARMED_LEVEL : 0f, 120);
    }

    /** The app is held over the button: the ring brightens over this long, the time the panel waits to open. */
    void brightenDropHint(long millis) {
        animateHint(1f, millis);
    }

    /** The app left the button before the panel opened: back to the plain ring. */
    void dimDropHint() {
        animateHint(ARMED_LEVEL, 120);
    }

    private void animateHint(float level, long millis) {
        if (hinting != null) {
            hinting.cancel();
        }
        hinting = ValueAnimator.ofFloat(hintLevel, level).setDuration(millis);
        hinting.addUpdateListener(step -> {
            hintLevel = (float) step.getAnimatedValue();
            invalidate();
        });
        hinting.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float x = getWidth() / 2f;
        float y = getHeight() / 2f;
        float density = getResources().getDisplayMetrics().density;
        float radius = Math.min(FACE_DP * density, Math.min(getWidth(), getHeight())) / 2f;
        canvas.drawCircle(x, y, radius, face);

        float scale = 2 * radius * DRAWING / GRID;
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(scale, scale);
        canvas.translate(-GRID / 2, -ROAD_Y);
        canvas.drawPath(fixedBlue, blue);
        canvas.drawPath(fixedBlue, blueEdge);
        canvas.drawPath(fixedInk, ink);
        drawMiddleDash(canvas);
        canvas.restore();

        if (hintLevel > 0) {
            hint.setAlpha(Math.round(255 * hintLevel));
            canvas.drawCircle(x, y, radius - hint.getStrokeWidth() / 2f, hint);
        }
    }

    /** How far the middle dash is turned up, in degrees: 0 closed, 45 pinned, 90 with all apps. */
    float degreesUp() {
        return UPRIGHT_DEGREES * open / ALL_APPS;
    }

    /** The dash turns on its foot, and shifts a little as it does, so its foot stays level with the road. */
    private void drawMiddleDash(Canvas canvas) {
        float shift = HALF_ROAD * (float) Math.sin(Math.toRadians(degreesUp()));
        canvas.save();
        canvas.translate(shift, shift);
        canvas.rotate(-degreesUp(), FOOT_X, ROAD_Y);
        canvas.drawRect(FOOT_X, ROAD_Y - HALF_ROAD, DASH_END_X, ROAD_Y + HALF_ROAD, ink);
        canvas.restore();
    }
}
