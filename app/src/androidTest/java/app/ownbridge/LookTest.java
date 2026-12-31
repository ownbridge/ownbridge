package app.ownbridge;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import android.widget.ListView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;

/** Throwaway: pictures of the new parts, with made-up words. */
@RunWith(AndroidJUnit4.class)
public class LookTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final SummaryTest summary = new SummaryTest();

    private void save(Bitmap picture, String name) throws Exception {
        Bitmap small = Bitmap.createScaledBitmap(picture.copy(Bitmap.Config.ARGB_8888, false), 480,
                480 * picture.getHeight() / picture.getWidth(), true);
        try (FileOutputStream out = new FileOutputStream(new File(context.getFilesDir(), "look-" + name + ".jpg"))) {
            small.compress(Bitmap.CompressFormat.JPEG, 60, out);
        }
    }

    private Bitmap draw(View view) {
        Bitmap made = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(made));
        return made;
    }

    private final Bitmap[] taken = new Bitmap[1];

    private void page(ActivityScenario<SummaryActivity> page, String name) throws Exception {
        SystemClock.sleep(1500);
        page.onActivity(a -> taken[0] = draw(a.getWindow().getDecorView()));
        save(taken[0], name);
    }

    private void post(String app, String title, String words) {
        SummaryTest.post(SummaryTest.as(app, "m", summary.builder().setContentTitle(title).setContentText(words)));
    }

    private void fill() throws Exception {
        summary.startEmptyAndAwake();
        SummaryTest.post(summary.chat("dads", true, summary.message("Bob", "Playground on Sunday"), summary.message("Joost", "haha yes, see you all there then")));
        SummaryTest.post(summary.chat("priya", false, summary.message("Priya", "Can you come on Saturday instead of Friday?"), summary.message("Priya", "Around 19:00, if that works for you"), summary.message("Priya", "And could you bring the big pan? The one from last time, with the glass lid")));
        SummaryTest.post(summary.chat("tom", false, summary.message("Tom with a rather long name for a chat, really long", "See you")));
        SummaryTest.post(summary.chat("sam", false, summary.message("Sam", "Are you around later for a quick call about the shelves?")));
        SummaryTest.post(summary.chat("eve", false, summary.message("Eve", "Can you call the plumber?")));
        SummaryTest.post(summary.chat("mum", false, summary.message("Mum", "Call me")));
        post("com.android.settings", "Camera", "Motion detected");
        post("com.android.deskclock", "Weather", "Strong wind tonight, up to 80 km an hour");
        post("com.android.dialer", "Rides", "How was your trip? Rate your driver");
        post("com.somebody.shop", "Shop", "Last chance! The winter sale ends at midnight");
        summary.list(lists -> lists.with(OwnerLists.Entry.chat("com.somebody.chat",
                Notice.chatIdOf("com.somebody.chat", "priya"), "Priya", false), true));
        later("Can you call", -45 * 60_000L);
        later("Call me", 4 * SummaryBook.HOUR_MS);
        GuardianLogTest.change(done -> GuardianLog.changeSummary(context, book -> book.done(mark(book, "See you"), System.currentTimeMillis()), done));
    }

    private static java.util.List<Long> mark(SummaryBook book, String words) {
        return java.util.Collections.singletonList(book.newestFirst(System.currentTimeMillis(), null).stream()
                .filter(each -> each.text.startsWith(words)).findFirst().get().mark);
    }

    private void later(String words, long by) throws Exception {
        GuardianLogTest.change(done -> GuardianLog.changeSummary(context, book -> book.later(mark(book, words), System.currentTimeMillis() + by), done));
    }

    @Test
    public void pictures() throws Exception {
        InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(
                context.getPackageName(), android.Manifest.permission.POST_NOTIFICATIONS);
        fill();
        SummaryFolds.set(context, SummaryLines.Part.SEEN, false);
        for (int theme = 0; theme < 2; theme++) {
            new LookStore(context).setTheme(theme);
            int now = theme;
            try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
                SystemClock.sleep(4000);
                save(InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot(), now + "-0home");
                home.onActivity(a -> a.findViewById(R.id.app_button).performClick());
                SystemClock.sleep(2000);
                save(InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot(), now + "-0panel");
            }
            try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
                SummaryTest.shows(page, "“Eve”");
                page(page, now + "-1list");
                page.onActivity(a -> ((View) a.findViewById(R.id.summary_stop).getParent()).setVisibility(View.VISIBLE));
                SummaryTest.press(page, "“Priya”", context.getString(R.string.summary_more));
                page(page, now + "-2open");
                page.onActivity(a -> taken[0] = draw(a.questions.question.getWindow().getDecorView()));
                save(taken[0], now + "-3menu");
                page.onActivity(a -> a.questions.question.dismiss());
                page.onActivity(a -> a.findViewById(R.id.summary_dots).performClick());
                SystemClock.sleep(1000);
                page.onActivity(a -> taken[0] = draw(a.menu.line(R.id.summary_menu_look).getRootView()));
                save(taken[0], now + "-4tools");
                page.onActivity(a -> a.menu.close());
                if (now == 0) SummaryTest.press(page, "“Are you around later for a quick call about the shelves?”", context.getResources().getQuantityString(R.plurals.summary_done, 1, 1));
                SystemClock.sleep(1500);
                page.onActivity(a -> ((ListView) a.findViewById(R.id.summary_content)).setSelection(5));
                page(page, now + "-5end");
            }
        }
        new LookStore(context).setTheme(0);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            page.onActivity(a -> a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            SystemClock.sleep(2500);
            page(page, "side");
        }
        GuardianLogTest.shell("settings put system font_scale 1.8");
        SystemClock.sleep(3000);
        try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
            page.onActivity(a -> ((View) a.findViewById(R.id.summary_stop).getParent()).setVisibility(View.VISIBLE));
            page(page, "large");
            SummaryTest.press(page, "“Priya”", context.getString(R.string.summary_more));
            page(page, "large2");
        } finally {
            GuardianLogTest.shell("settings put system font_scale 1.0");
        }
        summary.endEmpty();
    }
}
