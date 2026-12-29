package app.ownbridge;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.service.notification.*;
import android.view.*;
import android.widget.ListView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;

/** Throwaway: draws the page with made-up words. */
@RunWith(AndroidJUnit4.class)
public class SummaryLookTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private long sent = System.currentTimeMillis() - 100_000;

    private Notification.Builder b() { return new Notification.Builder(context, "t").setSmallIcon(R.drawable.ic_guardian); }
    private StatusBarNotification as(String app, String tag, Notification.Builder made) {
        return new StatusBarNotification(app, app, 1, tag, 10_123, 1, 0, made.build(), android.os.Process.myUserHandle(), System.currentTimeMillis());
    }
    private StatusBarNotification chat(String id, String title, String... says) {
        Notification.MessagingStyle s = new Notification.MessagingStyle(new Person.Builder().setName("Me").setKey("me").build()).setGroupConversation(title != null);
        if (title != null) s.setConversationTitle(title);
        for (int i = 0; i < says.length; i += 2) {
            sent += 1000;
            s.addMessage(says[i + 1], sent, new Person.Builder().setName(says[i]).setKey(says[i]).build());
        }
        Notification.Builder n = b().setCategory("msg").setShortcutId(id).setStyle(s).setContentTitle(title == null ? says[0] : title);
        return as("com.google.android.apps.messaging", id, n);
    }
    private void draw(ActivityScenario<SummaryActivity> page, String name) throws Exception {
        SystemClock.sleep(1500);
        page.onActivity(a -> {
            View v = a.getWindow().getDecorView();
            Bitmap m = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(m));
            try (OutputStream out = new FileOutputStream(new File(context.getFilesDir(), name + ".png"))) {
                m.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (IOException e) { throw new IllegalStateException(e); }
        });
    }

    @Test
    public void look() throws Exception {
        GuardianLogTest.shell("cmd notification allow_listener " + Guardian.listenerName(context).flattenToString());
        Guardian.check(context);
        GuardianLogTest.until("not awake", () -> Guardian.status(context) == GuardianState.Status.AWAKE);
        GuardianLogTest.change(d -> GuardianLog.erase(context, d));
        GuardianListener g = Guardian.connectedNow();
        g.onNotificationPosted(chat("anna", null, "Anna", "Are you home?\nI forgot my key again, sorry.", "Anna", "Call me when you see this. The train is late, and then I still have to walk from the station, so it can be a while before I am there."));
        g.onNotificationPosted(chat("dads", "Dads", "Bob", "Pub on Friday?", "Eve", "Yes!"));
        g.onNotificationPosted(as("com.android.chrome", "m", b().setContentTitle("Delivery").setContentText("Your parcel comes today between 14:00 and 16:00.")));
        g.onNotificationPosted(as("com.android.chrome", "code", b().setContentTitle("Bank").setContentText("Your code is 482913")));
        g.onNotificationPosted(as("com.android.settings", "p", b().setCategory("promo").setContentTitle("Half price").setContentText("Only today.")));
        StatusBarNotification s = as("com.android.settings", "s", b().setContentTitle("Old").setContentText("Was seen."));
        g.onNotificationPosted(s);
        g.onNotificationRemoved(s, null, 2);
        GuardianLog.settled(context);
        for (int theme = 0; theme < 2; theme++) {
            context.getSharedPreferences("look", 0).edit().putInt("theme", theme).commit();
            try (ActivityScenario<SummaryActivity> page = ActivityScenario.launch(SummaryActivity.class)) {
                draw(page, "look-" + theme + "-shut");
                page.onActivity(a -> {
                    ListView l = a.findViewById(R.id.summary_content);
                    for (int i = l.getCount() - 1; i >= 0; i--) {
                        if (l.getAdapter().isEnabled(i)) l.performItemClick(null, i, i);
                    }
                });
                draw(page, "look-" + theme + "-open");
                page.onActivity(a -> { ListView l = a.findViewById(R.id.summary_content); l.setSelection(l.getCount() - 1); });
                draw(page, "look-" + theme + "-end");
            }
        }
    }
}
