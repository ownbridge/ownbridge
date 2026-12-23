// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

/**
 * The app button: a hexagon in two halves that works as a drawbridge, and shows how far the apps
 * are open. Closed is the bridge up, with water under it. Pinned is the bridge up and the water
 * gone. All apps is the bridge down. The lower half never moves.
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
    /** The drawing's side, as a share of the face, so that its corners stay inside the round. */
    private static final float DRAWING = 0.78f;
    /** How far the bridge comes down, as a share of the drawing's side. */
    private static final float DROP = 0.15f;
    private static final float ARMED_LEVEL = 0.75f;

    private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable lowerHalf;
    private final Drawable bridge;
    private final Drawable water;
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
        lowerHalf = context.getDrawable(R.drawable.ic_button_lower);
        bridge = context.getDrawable(R.drawable.ic_button_bridge);
        water = context.getDrawable(R.drawable.ic_button_water);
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

        int half = Math.round(radius * DRAWING);
        // The water goes in the first step, and the bridge comes down in the second.
        water.setAlpha(Math.round(255 * Math.max(0f, 1 - open)));
        drawAt(canvas, water, x, y, half);
        drawAt(canvas, lowerHalf, x, y, half);
        canvas.save();
        canvas.translate(0, 2 * half * DROP * Math.max(0f, open - PINNED));
        drawAt(canvas, bridge, x, y, half);
        canvas.restore();

        if (hintLevel > 0) {
            hint.setAlpha(Math.round(255 * hintLevel));
            canvas.drawCircle(x, y, radius - hint.getStrokeWidth() / 2f, hint);
        }
    }

    private static void drawAt(Canvas canvas, Drawable drawing, float x, float y, int half) {
        drawing.setBounds(Math.round(x) - half, Math.round(y) - half,
                Math.round(x) + half, Math.round(y) + half);
        drawing.draw(canvas);
    }
}
