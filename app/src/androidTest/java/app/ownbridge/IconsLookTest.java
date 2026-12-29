package app.ownbridge;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;

/** Throwaway: draws every icon, the button in its states, and Remove with a finger over it. */
@RunWith(AndroidJUnit4.class)
public class IconsLookTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    private void save(Bitmap m, String name) throws IOException {
        try (OutputStream out = new FileOutputStream(new File(context.getFilesDir(), name + ".png"))) {
            m.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
    private void screen(String name) throws IOException {
        SystemClock.sleep(1500);
        save(InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot(), name);
    }

    @Test
    public void look() throws Exception {
        int[] icons = {R.drawable.ic_summary, R.drawable.ic_guardian, R.drawable.ic_assistant, R.drawable.ic_librarian,
                R.drawable.ic_undo, R.drawable.ic_redo, R.drawable.ic_remove, R.drawable.ic_tab_music, R.drawable.ic_bin};
        for (int theme = 0; theme < 2; theme++) {
            context.getSharedPreferences("look", 0).edit().putInt("theme", theme).commit();
            int which = theme;
            try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
                SystemClock.sleep(3000);
                Bitmap sheet = Bitmap.createBitmap(1000, 560, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(sheet);
                AppButton[] b = new AppButton[3];
                home.onActivity(a -> {
                    c.drawColor(a.getColor(R.color.art_ground));
                    float dp = a.getResources().getDisplayMetrics().density;
                    for (int i = 0; i < icons.length; i++) {
                        int y = 10;
                        for (int size : new int[] {24, 30}) {
                            Drawable d = a.getDrawable(icons[i]).mutate();
                            int px = Math.round(size * dp), x = 5 + i * 110;
                            d.setBounds(x, y, x + px, y + px); d.draw(c);
                            y += 110;
                        }
                    }
                    for (int i = 0; i < 3; i++) {
                        b[i] = new AppButton(a, null);
                        int s = Math.round(74 * dp);
                        b[i].layout(0, 0, s, s);
                        b[i].showOpen(i);
                    }
                });
                SystemClock.sleep(1500);
                home.onActivity(a -> {
                    c.save(); c.translate(0, 270);
                    Paint card = new Paint(); card.setColor(a.getColor(R.color.card)); c.drawRect(0, 0, 1000, 290, card);
                    for (AppButton one : b) { one.draw(c); c.translate(270, 0); }
                    c.restore();
                    AdaptiveIconDrawable logo = (AdaptiveIconDrawable) a.getDrawable(R.mipmap.ic_launcher);
                    logo.setBounds(820, 290, 980, 450); logo.draw(c);
                });
                save(sheet, "look-" + which + "-sheet");
                DropBins[] bins = new DropBins[1];
                home.onActivity(a -> { bins[0] = new DropBins(a); bins[0].show(R.string.remove_from_desktop, true); });
                screen("look-" + which + "-remove");
                home.onActivity(a -> bins[0].light(DropBins.Bin.TOP));
                screen("look-" + which + "-remove-lit");
                home.onActivity(a -> { bins[0].hide(); a.findViewById(R.id.app_button).performClick(); });
                screen("look-" + which + "-pinned");
                home.onActivity(HomeActivity::onBackPressed);
                home.onActivity(a -> a.findViewById(R.id.tab_music).performClick());
                SystemClock.sleep(1500);
                home.onActivity(a -> a.findViewById(R.id.drawer_more).performClick());
                screen("look-" + which + "-menu");
            }
        }
    }
}
