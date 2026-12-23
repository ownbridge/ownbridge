// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * The two bins that show while a finger carries an app: one along the top of the screen (take the
 * icon off the desktop, or cancel the carry when the app came from a list) and a small round one in
 * the bottom left corner, just above the bottom bar (uninstall). They are drawn over everything, in
 * the overlay of the whole screen, so they also show over an open drawer. With a finger over it, the top one swaps dark and light, and the uninstall one
 * turns red, because that is a real warning. This class only draws them and says
 * which one a point of the screen is in; what a drop there does is up to {@link Desktop}.
 */
final class DropBins {
    enum Bin { NONE, TOP, BOTTOM }

    private static final int HEIGHT_DP = 48;
    private static final int MARGIN_DP = 4;
    /** The uninstall bin is a small round icon, so it stays out of the way of the lists and the bar. */
    private static final int CORNER_DP = 56;
    /** Space round the bin drawing inside the round bin. */
    private static final int CORNER_PAD_DP = 13;
    /** Before the words of the top bin, when it removes something. */
    private static final int ICON_DP = 24;

    private final Activity home;
    private final float dp;
    private TextView top;
    private ImageView bottom;
    private Bin lit = Bin.NONE;
    private int topText;
    /** The same screen in the other mode, dark for light or light for dark: the top bin when lit. */
    private final Context swapped;

    DropBins(Activity home) {
        this.home = home;
        dp = home.getResources().getDisplayMetrics().density;
        Configuration other = new Configuration(home.getResources().getConfiguration());
        boolean night = (other.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        other.uiMode = (other.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (night ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        swapped = home.createConfigurationContext(other);
    }

    boolean isShown() {
        return top != null;
    }

    /**
     * Shows the bins. {@code topLabel} says what the top one does. The corner one is only shown
     * when the app can be uninstalled.
     */
    void show(int topLabel, boolean withUninstall) {
        hide();
        topText = topLabel;
        top = make(16);
        paintTop(false);
        if (withUninstall) {
            bottom = new ImageView(home);
            bottom.setImageResource(R.drawable.ic_bin);
            bottom.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = Math.round(CORNER_PAD_DP * dp);
            bottom.setPadding(pad, pad, pad, pad);
            bottom.setElevation(8 * dp);
            screen().getOverlay().add(bottom);
            bottom.setContentDescription(home.getString(R.string.uninstall));
            paint(bottom, home.getColor(R.color.art_ground), true);
        }
        lit = Bin.NONE;
        layoutBins();
    }

    void hide() {
        ViewGroup screen = screen();
        if (top != null) {
            screen.getOverlay().remove(top);
            top = null;
        }
        if (bottom != null) {
            screen.getOverlay().remove(bottom);
            bottom = null;
        }
        lit = Bin.NONE;
    }

    /** Which bin this point of the screen is in. Bins that are not shown are never hit. */
    Bin at(float screenX, float screenY) {
        int[] origin = new int[2];
        root().getLocationOnScreen(origin);
        float x = screenX - origin[0];
        float y = screenY - origin[1];
        if (inside(top, x, y)) {
            return Bin.TOP;
        }
        return inside(bottom, x, y) ? Bin.BOTTOM : Bin.NONE;
    }

    /** Lights the bin the finger is over, and puts the other one out. */
    void light(Bin over) {
        if (over == lit) {
            return;
        }
        lit = over;
        paintTop(over == Bin.TOP);
        paint(bottom, home.getColor(over == Bin.BOTTOM ? R.color.warning : R.color.art_ground), true);
    }

    /** The top bin's colours and words, with dark and light swapped when it is lit. */
    private void paintTop(boolean isLit) {
        if (top == null) {
            return;
        }
        Context look = isLit ? swapped : home;
        paint(top, look.getColor(R.color.art_ground), false);
        top.setTextColor(look.getColor(R.color.art_line));
        String words = home.getString(topText);
        if (topText == R.string.bin_cancel) {
            top.setText(words); // Nothing is removed, so it has no drawing.
            return;
        }
        Drawable arrow = look.getDrawable(R.drawable.ic_remove);
        int size = Math.round(ICON_DP * dp);
        arrow.setBounds(0, 0, size, size);
        SpannableString withArrow = new SpannableString("  " + words);
        withArrow.setSpan(new ImageSpan(arrow, ImageSpan.ALIGN_CENTER), 0, 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        top.setText(withArrow);
        top.setContentDescription(words);
    }

    /** The middle of a bin on the screen, for the tests. */
    float[] centreOnScreen(Bin which) {
        int[] origin = new int[2];
        root().getLocationOnScreen(origin);
        if (which == Bin.TOP) {
            int height = Math.round(HEIGHT_DP * dp);
            return new float[] {origin[0] + root().getWidth() / 2f,
                    origin[1] + root().getPaddingTop() + height / 2f};
        }
        int size = Math.round(CORNER_DP * dp);
        int margin = Math.round(MARGIN_DP * dp);
        return new float[] {origin[0] + root().getPaddingLeft() + margin + size / 2f,
                origin[1] + home.findViewById(R.id.bar).getTop() - margin - size / 2f};
    }

    private TextView make(int sp) {
        TextView bin = new TextView(home);
        bin.setTextSize(sp);
        bin.setGravity(Gravity.CENTER);
        bin.setElevation(8 * dp);
        screen().getOverlay().add(bin);
        return bin;
    }

    private void paint(View bin, int colour, boolean round) {
        if (bin == null) {
            return;
        }
        GradientDrawable shape = new GradientDrawable();
        if (round) {
            shape.setShape(GradientDrawable.OVAL);
        } else {
            shape.setCornerRadius(24 * dp);
        }
        shape.setColor(colour);
        bin.setBackground(shape);
    }

    private void layoutBins() {
        View root = root();
        int margin = Math.round(MARGIN_DP * dp);
        int height = Math.round(HEIGHT_DP * dp);
        int left = root.getPaddingLeft() + margin;
        int right = root.getWidth() - root.getPaddingRight() - margin;
        place(top, left, root.getPaddingTop() + margin, right, height);
        if (bottom != null) {
            int size = Math.round(CORNER_DP * dp);
            int barTop = home.findViewById(R.id.bar).getTop();
            place(bottom, left, barTop - size - margin, left + size, size);
        }
    }

    private static void place(View bin, int left, int top, int right, int height) {
        bin.measure(View.MeasureSpec.makeMeasureSpec(right - left, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        bin.layout(left, top, right, top + height);
    }

    private static boolean inside(View bin, float x, float y) {
        return bin != null && x >= bin.getLeft() && x < bin.getRight()
                && y >= bin.getTop() && y < bin.getBottom();
    }

    /** The whole screen. The home screen in it (R.id.root) fills it, and keeps clear of Android's bars. */
    private ViewGroup screen() {
        return home.findViewById(R.id.screen);
    }

    private View root() {
        return home.findViewById(R.id.root);
    }
}
