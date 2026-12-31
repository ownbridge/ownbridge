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

    private void top(ActivityScenario<SummaryActivity> page, Bitmap[] taken, String name) throws Exception {
        SystemClock.sleep(1500);
        for (int from : new int[] {0, 3}) {
            page.onActivity(a -> ((ListView) a.findViewById(R.id.summary_content)).setSelection(from));
            SystemClock.sleep(500);
            page.onActivity(a -> taken[0] = draw(a.getWindow().getDecorView()));
            save(taken[0], name + (from == 0 ? "a" : "b"));
        }
    }

    @Test
    public void pictures() throws Exception {
        InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(
                context.getPackageName(), android.Manifest.permission.POST_NOTIFICATIONS);
        for (int theme = 0; theme < 2; theme++) {
            new LookStore(context).setTheme(theme);
            summary.startEmptyAndAwake();
            SummaryTest.post(summary.chat("anna", false, summary.message("Anna", "Shall we eat at seven?")));
            SummaryTest.post(summary.chat("dads", true, summary.message("Bob", "Pub on Friday?")));
            SummaryTest.post(SummaryTest.as("com.android.settings", "m", summary.builder().setContentTitle("Camera")
                    .setContentText("Motion detected")));
            summary.list(lists -> lists.with(OwnerLists.Entry.chat("com.somebody.chat",
                    Notice.chatIdOf("com.somebody.chat", "anna"), "Anna", false), true));
            GuardianLogTest.change(done -> GuardianLog.changeSummary(context, book -> book.later(
                    java.util.Collections.singletonList(book.newestFirst(System.currentTimeMillis(), null).stream()
                            .filter(each -> each.text.startsWith("Motion")).findFirst().get().mark),
                    System.currentTimeMillis() + 4 * SummaryBook.HOUR_MS), done));
            SummaryTest.post(summary.chat("eve", false, summary.message("Eve", "Can you call the plumber?")));
            SummaryTest.post(summary.chat("tom", false, summary.message("Tom with a rather long name for a chat", "See you")));
            SummaryTest.post(SummaryTest.as("com.somebody.shop", "s", summary.builder().setContentTitle("Shop").setContentText("Sale")));
            GuardianLogTest.change(done -> GuardianLog.changeSummary(context, book -> book.later(
                    java.util.Collections.singletonList(book.newestFirst(System.currentTimeMillis(), null).stream()
                            .filter(each -> each.text.startsWith("Can you")).findFirst().get().mark),
                    System.currentTimeMillis() - 45 * 60_000L), done));
            Bitmap[] taken = new Bitmap[1];
            try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
                top(page, taken, theme + "-1");
                SummaryTest.press(page, "“See you”", context.getResources().getQuantityString(R.plurals.summary_done, 1, 1));
                SystemClock.sleep(1500);
                top(page, taken, theme + "-2");
            }
            SummaryFolds.set(context, SummaryLines.Part.PEOPLE, true);
            SummaryFolds.set(context, SummaryLines.Part.LATER, true);
            try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
                SummaryTest.press(page, "“Shall we eat at seven?”", context.getString(R.string.summary_more));
                GuardianLogTest.until("no menu", () -> SummaryTest.dialogOf(page, 4));
                page.onActivity(a -> { ListView l = a.questions.question.getListView(); l.performItemClick(l.getChildAt(1), 1, 1); });
                GuardianLogTest.until("no places", () -> SummaryTest.dialogOf(page, 2));
                page.onActivity(a -> { ListView l = a.questions.question.getListView(); l.performItemClick(l.getChildAt(1), 1, 1); });
                SystemClock.sleep(1500);
                top(page, taken, theme + "-3");
            }
            summary.endEmpty();
        }
        new LookStore(context).setTheme(0);
    }
}
