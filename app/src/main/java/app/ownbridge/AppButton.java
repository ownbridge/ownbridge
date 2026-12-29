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
 * Closed is the bridge down, with the road flat. Pinned is the bridge up. All apps is the bridge up
 * with water under it. The two halves only turn, each on its own corner, which never moves.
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
    /** The drawing is made on a grid of 24 by 24, like the other icons. Its side, as a share of the face. */
    private static final float DRAWING = 0.78f;
    private static final float GRID = 24;
    private static final float LINE = 2.4f;
    private static final float MITRE_LIMIT = 6;
    /** Moves the drawing down on the face, in the grid, because most of it is above the grid's middle. */
    private static final float LOWER = 1;
    /** The corners the two halves turn on, in the grid. */
    private static final float LEFT_X = 3.4f;
    private static final float RIGHT_X = GRID - LEFT_X;
    private static final float TURN_Y = 14.3f;
    /** How far each half turns from down to up. */
    private static final float TURN_DEGREES = 30;
    private static final float ARMED_LEVEL = 0.75f;

    private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The left half of the bridge when it is down: its piece of road, the corner, and the arm above it. */
    private final Path leftHalf = new Path();
    private final Path rightHalf = new Path();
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
        ink.setColor(context.getColor(R.color.art_line));
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(LINE);
        ink.setStrokeMiter(MITRE_LIMIT);
        leftHalf.moveTo(11.4f, TURN_Y);
        leftHalf.lineTo(LEFT_X, TURN_Y);
        leftHalf.lineTo(7.4f, 7.37f);
        rightHalf.moveTo(12.6f, TURN_Y);
        rightHalf.lineTo(RIGHT_X, TURN_Y);
        rightHalf.lineTo(16.6f, 7.37f);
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
        canvas.translate(-GRID / 2, LOWER - GRID / 2);
        ink.setAlpha(255);
        drawTurned(canvas, leftHalf, -TURN_DEGREES * raised(), LEFT_X);
        drawTurned(canvas, rightHalf, TURN_DEGREES * raised(), RIGHT_X);
        ink.setAlpha(Math.round(255 * water()));
        canvas.drawLine(8, 16.5f, 16, 16.5f, ink);
        canvas.restore();

        if (hintLevel > 0) {
            hint.setAlpha(Math.round(255 * hintLevel));
            canvas.drawCircle(x, y, radius - hint.getStrokeWidth() / 2f, hint);
        }
    }

    /** How far the bridge is up, from 0 to 1. It goes up in the first step. */
    float raised() {
        return Math.min(1, open);
    }

    /** How much of the water is there, from 0 to 1. It comes in the second step. */
    float water() {
        return Math.max(0, open - PINNED);
    }

    private void drawTurned(Canvas canvas, Path half, float degrees, float cornerX) {
        canvas.save();
        canvas.rotate(degrees, cornerX, TURN_Y);
        canvas.drawPath(half, ink);
        canvas.restore();
    }
}
