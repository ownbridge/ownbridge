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
 * The app button: a dog house on a disc that shows how far the apps are open. A dot in its
 * doorway on a charcoal disc means closed. Half open (pinned) is a big rose arrow pointing up
 * behind the house, to say more can come. Fully open (all apps) is the whole disc in rose.
 *
 * While an app is carried, a white ring says the button can take it, and the ring brightens while
 * the app is held over the button, as the pinned panel is about to open.
 */
public class DogHouseButton extends View {
    /** Where the pinned panel is: the arrow is full size here. */
    private static final float HALF = 180f;
    private static final float ARMED_LEVEL = 0.75f;
    /** The house's roof rises 13 for every 15 across (see ic_dog_house). */
    private static final float ROOF_RISE = 13f;
    private static final float ROOF_RUN = 15f;
    /** How thick the rose band round the roof is, in radii. */
    private static final float BAND = 0.09f;

    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path circlePath = new Path();
    private final Path rose = new Path();
    private final Path rising = new Path();
    private final Context context;
    private final Drawable house;
    private float sweep;
    private float wanted;
    private ValueAnimator moving;
    /** How bright the white ring is, 0 (none) to 1. */
    private float hintLevel;
    private ValueAnimator hinting;

    public DogHouseButton(Context context, AttributeSet attributes) {
        super(context, attributes);
        this.context = context;
        disc.setColor(context.getColor(R.color.button));
        ring.setColor(context.getColor(R.color.ring));
        dot.setColor(context.getColor(R.color.ring));
        hint.setColor(0xFFFFFFFF);
        hint.setStyle(Paint.Style.STROKE);
        hint.setStrokeWidth(3 * context.getResources().getDisplayMetrics().density);
        house = context.getDrawable(R.drawable.ic_dog_house);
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
            roseShape(x, y, radius);
            circlePath.reset();
            circlePath.addCircle(x, y, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(circlePath);
            canvas.drawPath(rose, ring);
            canvas.restore();
        }
        int half = Math.round(radius * 0.55f);
        house.setBounds(Math.round(x) - half, Math.round(y) - half,
                Math.round(x) + half, Math.round(y) + half);
        house.draw(canvas);
        if (sweep > 0) {
            // Pale on charcoal, dark on rose: the part of the house over the rose is redrawn dark.
            canvas.save();
            canvas.clipPath(rose);
            house.setTint(context.getColor(R.color.button));
            house.draw(canvas);
            house.setTintList(null);
            canvas.restore();
        }
        if (wanted == 0) {
            // The doorway's middle is 9 of the drawing's 32 units below the house's middle.
            float unit = 2 * half / 32f;
            canvas.drawCircle(x, y + 9 * unit, 3 * unit, dot);
        }
        if (hintLevel > 0) {
            hint.setAlpha(Math.round(255 * hintLevel));
            canvas.drawCircle(x, y, radius - hint.getStrokeWidth() / 2f, hint);
        }
    }

    /**
     * The rose part of the disc, in {@link #rose}. Up to half way it is an arrow pointing up that
     * grows from nothing to its full size. From half way the disc fills with rose from the bottom,
     * until it is all rose.
     */
    private void roseShape(float x, float y, float radius) {
        float grow = Math.min(sweep, HALF) / HALF;
        rose.reset();
        // Head: the outline of the roof moved outwards by one thickness all the way round, so the
        // rose band beside the roof is as thick as the band above it. Its sides run parallel to
        // the roof (13 up for every 15 across) and the ends are square to the roof. Shaft: one
        // width, from the head down to a flat end near the rim, wider than the house so the whole
        // house sits on the rose. Sizes are in radii; the house drawing is 32 units across 1.1.
        float unit = 1.1f / 32f;
        float length = (float) Math.hypot(ROOF_RUN, ROOF_RISE);
        float alongX = ROOF_RUN / length;
        float alongY = ROOF_RISE / length;
        float apex = -14 * unit - BAND * length / ROOF_RUN;
        float upperX = 15 * unit + BAND * (alongY + alongX);
        float upperY = -1 * unit + BAND * (-alongX + alongY);
        float lowerX = 12.5f * unit + BAND * alongX;
        float lowerY = 1.8f * unit + BAND * alongY;
        float shaft = 0.45f;
        float end = 0.86f;
        float g = radius * grow;
        rose.moveTo(x, y + apex * g);
        rose.lineTo(x + upperX * g, y + upperY * g);
        rose.lineTo(x + lowerX * g, y + lowerY * g);
        rose.lineTo(x + shaft * g, y + lowerY * g);
        rose.lineTo(x + shaft * g, y + end * g);
        rose.lineTo(x - shaft * g, y + end * g);
        rose.lineTo(x - shaft * g, y + lowerY * g);
        rose.lineTo(x - lowerX * g, y + lowerY * g);
        rose.lineTo(x - upperX * g, y + upperY * g);
        rose.close();
        if (sweep > HALF) {
            float top = y + radius - 2 * radius * ((sweep - HALF) / HALF);
            rising.reset();
            rising.addRect(x - radius, top, x + radius, y + radius, Path.Direction.CW);
            rose.op(rising, Path.Op.UNION);
        }
    }
}
