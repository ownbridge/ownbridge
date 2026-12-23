// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

/**
 * The app button: a bridge on a disc that shows how far the apps are open. A dot in the bridge's
 * arch on a charcoal disc means closed. Half open (pinned) is a big rose arrow pointing up behind
 * the bridge, to say more can come. Fully open (all apps) is the whole disc in rose.
 *
 * While an app is carried, a white ring says the button can take it, and the ring brightens while
 * the app is held over the button, as the pinned panel is about to open.
 */
public class AppButton extends View {
    /** Where the pinned panel is: the arrow is full size here. */
    private static final float HALF = 180f;
    private static final float ARMED_LEVEL = 0.75f;
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path circlePath = new Path();
    private final Path filled = new Path();
    private final Path rising = new Path();
    private final Context context;
    private final Drawable bridge;
    private float sweep;
    private float wanted;
    private ValueAnimator moving;
    /** How bright the white ring is, 0 (none) to 1. */
    private float hintLevel;
    private ValueAnimator hinting;

    public AppButton(Context context, AttributeSet attributes) {
        super(context, attributes);
        this.context = context;
        disc.setColor(context.getColor(R.color.button));
        ring.setColor(context.getColor(R.color.ring));
        dot.setColor(context.getColor(R.color.ring));
        hint.setColor(0xFFFFFFFF);
        hint.setStyle(Paint.Style.STROKE);
        hint.setStrokeWidth(3 * context.getResources().getDisplayMetrics().density);
        bridge = context.getDrawable(R.drawable.ic_app_button);
    }

    /** How much of the circle to draw, in degrees: 0, 180 or 360. */
    void showRing(float degrees) {
        if (degrees == wanted) {
            return;
        }
        wanted = degrees;
        if (moving != null) {
            moving.cancel();
        }
        moving = ValueAnimator.ofFloat(sweep, degrees).setDuration(220);
        moving.addUpdateListener(step -> {
            sweep = (float) step.getAnimatedValue();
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
        float radius = Math.min(getWidth(), getHeight()) / 2f - 2 * density;
        canvas.drawCircle(x, y, radius, disc);
        if (sweep > 0) {
            fillShape(x, y, radius);
            circlePath.reset();
            circlePath.addCircle(x, y, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(circlePath);
            canvas.drawPath(filled, ring);
            canvas.restore();
        }
        int half = Math.round(radius * 0.55f);
        bridge.setBounds(Math.round(x) - half, Math.round(y) - half,
                Math.round(x) + half, Math.round(y) + half);
        bridge.draw(canvas);
        if (sweep > 0) {
            // Pale on charcoal, dark on rose: the part of the bridge over the rose is redrawn dark.
            canvas.save();
            canvas.clipPath(filled);
            bridge.setTint(context.getColor(R.color.button));
            bridge.draw(canvas);
            bridge.setTintList(null);
            canvas.restore();
        }
        if (wanted == 0) {
            // The arch's opening is centred 8.5 of the drawing's 32 units below the drawing's middle.
            float unit = 2 * half / 32f;
            canvas.drawCircle(x, y + 8.5f * unit, 2.6f * unit, dot);
        }
        if (hintLevel > 0) {
            hint.setAlpha(Math.round(255 * hintLevel));
            canvas.drawCircle(x, y, radius - hint.getStrokeWidth() / 2f, hint);
        }
    }

    /**
     * The rose part of the disc, in {@link #filled}. Up to half way it is an arrow pointing up that
     * grows from nothing to its full size. From half way the disc fills with rose from the bottom,
     * until it is all rose.
     */
    private void fillShape(float x, float y, float radius) {
        float grow = Math.min(sweep, HALF) / HALF;
        filled.reset();
        // Head: a triangle whose sides run at 45 degrees. Its point is above the bridge and its
        // sides clear the corners of the deck by about a tenth of a radius. Shaft: one width, from
        // the head down to a flat end near the rim, wider than the arch so the whole bridge sits on
        // the rose. Sizes are in radii. The bridge's deck corners are 14 units out and 5 units
        // above its middle (0.48 and 0.17 radii).
        float apex = -0.76f;
        float wing = 0.76f;
        float shaft = 0.45f;
        float end = 0.86f;
        float g = radius * grow;
        filled.moveTo(x, y + apex * g);
        filled.lineTo(x + wing * g, y);
        filled.lineTo(x + shaft * g, y);
        filled.lineTo(x + shaft * g, y + end * g);
        filled.lineTo(x - shaft * g, y + end * g);
        filled.lineTo(x - shaft * g, y);
        filled.lineTo(x - wing * g, y);
        filled.close();
        if (sweep > HALF) {
            float top = y + radius - 2 * radius * ((sweep - HALF) / HALF);
            rising.reset();
            rising.addRect(x - radius, top, x + radius, y + radius, Path.Direction.CW);
            filled.op(rising, Path.Op.UNION);
        }
    }
}
