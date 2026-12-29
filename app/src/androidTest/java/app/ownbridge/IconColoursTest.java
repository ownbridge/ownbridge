// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Runs on a virtual phone: the files of our own icons have the two colours of their fold, in dark and in light.
 * That the bar does not draw them in one colour is in {@link FloatingBarTest}.
 */
@RunWith(AndroidJUnit4.class)
public class IconColoursTest {
    private static final int[] FOLDED = {R.drawable.ic_summary, R.drawable.ic_guardian, R.drawable.ic_assistant,
            R.drawable.ic_librarian, R.drawable.ic_undo, R.drawable.ic_redo, R.drawable.ic_remove};
    private static final int SIDE = 120;
    /** Each colour covers well over this share of every icon. */
    private static final float ENOUGH = 0.02f;

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void everyFoldedIconHasInkAndBlueInDarkAndInLight() {
        for (int mode : new int[] {Configuration.UI_MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_NO}) {
            Context look = in(mode);
            String where = mode == Configuration.UI_MODE_NIGHT_YES ? " in dark" : " in light";
            for (int icon : FOLDED) {
                Bitmap picture = pictureOf(look, icon);
                String name = context.getResources().getResourceEntryName(icon) + where;
                assertTrue(name + " has no ink", shareOf(picture, look.getColor(R.color.art_ink)) > ENOUGH);
                assertTrue(name + " has no blue", shareOf(picture, look.getColor(R.color.art_blue)) > ENOUGH);
            }
        }
    }

    /** The launcher icon always stands on dark, so in light mode it may not get the dark ink. */
    @Test
    public void theLogoIsTheSameInDarkAndInLight() {
        Context dark = in(Configuration.UI_MODE_NIGHT_YES);
        assertTrue(pictureOf(dark, R.drawable.ic_logo).sameAs(
                pictureOf(in(Configuration.UI_MODE_NIGHT_NO), R.drawable.ic_logo)));
        assertEquals(dark.getColor(R.color.art_ink), dark.getColor(R.color.logo_ink));
        assertEquals(dark.getColor(R.color.art_blue), dark.getColor(R.color.logo_blue));
    }

    private Context in(int nightMode) {
        Configuration look = new Configuration(context.getResources().getConfiguration());
        look.uiMode = (look.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightMode;
        return context.createConfigurationContext(look);
    }

    private static Bitmap pictureOf(Context look, int icon) {
        Bitmap picture = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
        Drawable drawing = look.getDrawable(icon);
        drawing.setBounds(0, 0, SIDE, SIDE);
        drawing.draw(new Canvas(picture));
        return picture;
    }

    private static float shareOf(Bitmap picture, int colour) {
        int[] dots = new int[SIDE * SIDE];
        picture.getPixels(dots, 0, SIDE, 0, 0, SIDE, SIDE);
        int found = 0;
        for (int dot : dots) {
            if (dot == colour) {
                found++;
            }
        }
        return (float) found / dots.length;
    }
}
