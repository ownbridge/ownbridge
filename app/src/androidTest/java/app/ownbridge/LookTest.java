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
            OwnNotices.setCountIsOn(context, true);
            GuardianLog.noticeSettingsChanged(context);
            Bitmap[] taken = new Bitmap[1];
            try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
                SummaryTest.shows(page, "“Shall we eat at seven?”");
                SystemClock.sleep(1500);
                page.onActivity(a -> ((ListView) a.findViewById(R.id.summary_content)).setSelection(0));
                SystemClock.sleep(500);
                page.onActivity(a -> taken[0] = draw(a.getWindow().getDecorView()));
                save(taken[0], theme + "-page");
                SummaryTest.press(page, "“Shall we eat at seven?”", context.getString(R.string.summary_more));
                GuardianLogTest.until("no menu", () -> SummaryTest.dialogOf(page, 4));
                SystemClock.sleep(500);
                page.onActivity(a -> taken[0] = draw(a.questions.question.getWindow().getDecorView()));
                save(taken[0], theme + "-more");
                page.onActivity(a -> { ListView l = a.questions.question.getListView(); l.performItemClick(l.getChildAt(0), 0, 0); });
                GuardianLogTest.until("no hours", () -> SummaryTest.dialogOf(page, 3));
                SystemClock.sleep(500);
                page.onActivity(a -> taken[0] = draw(a.questions.question.getWindow().getDecorView()));
                save(taken[0], theme + "-hours");
                page.onActivity(a -> { ListView l = a.questions.question.getListView(); l.performItemClick(l.getChildAt(1), 1, 1); });
                GuardianLogTest.until("no undo", () -> summary.undo(page, false));
                SystemClock.sleep(1500);
                page.onActivity(a -> ((ListView) a.findViewById(R.id.summary_content)).setSelection(0));
                SystemClock.sleep(500);
                page.onActivity(a -> taken[0] = draw(a.getWindow().getDecorView()));
                save(taken[0], theme + "-later");
            }
            try (ActivityScenario<SettingsActivity> page = ActivityScenario.launch(SettingsActivity.class)) {
                SystemClock.sleep(1500);
                page.onActivity(a -> taken[0] = draw(a.getWindow().getDecorView()));
                save(taken[0], theme + "-settings");
            }
            GuardianLogTest.change(done -> GuardianLog.changeSummary(context, book -> book.later(
                    summary.everyMark(book).subList(0, 1), System.currentTimeMillis() - 1), done));
            SystemClock.sleep(6000);
            GuardianLogTest.shell("cmd statusbar expand-notifications");
            SystemClock.sleep(3000);
            save(InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot(), theme + "-shade");
            GuardianLogTest.shell("cmd statusbar collapse");
            summary.endEmpty();
        }
        new LookStore(context).setTheme(0);
    }
}
