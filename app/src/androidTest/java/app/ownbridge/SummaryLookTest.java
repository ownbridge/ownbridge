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
    private <A extends Activity> void draw(ActivityScenario<A> page, String name) throws Exception {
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
        for (int i = 0; i < 25; i++) g.onNotificationPosted(as("com.android.camera2", "n" + i, b().setContentTitle("Nursery").setContentText("Sound heard, level " + (i % 5 + 1))));
        g.onNotificationPosted(as("com.google.android.gm", "e1", b().setCategory("email").setContentTitle("Gemeente Den Haag").setContentText("Your appointment is confirmed for 14 January at 10:20.")));
        g.onNotificationPosted(as("com.google.android.gm", "e2", b().setCategory("email").setContentTitle("Some shop").setContentText("Winter sale starts now")));
        g.onNotificationPosted(as("com.google.android.apps.maps", "r", b().setContentTitle("Your ride").setContentText("Peter is 3 minutes away.")));
        g.onNotificationPosted(as("com.google.android.apps.maps", "p", b().setCategory("promo").setContentTitle("Half price").setContentText("Only today.")));
        g.onNotificationPosted(as("com.android.chrome", "code", b().setContentTitle("Bank").setContentText("Your code is 482913")));
        g.onNotificationPosted(as("com.android.settings", "s", b().setContentTitle("Noise").setContentText("On the black list.")));
        g.onNotificationPosted(chat("fern", null, "Fern", "Can you pick up milk?"));
        String chatApp = "com.google.android.apps.messaging";
        GuardianLogTest.change(d -> GuardianLog.changeRules(context, r -> r.withMayHide(chatApp, true).withChat(new GuardianRules.Chat(chatApp, Notice.chatIdOf(chatApp, "dads"), "Dads", true, LogEntry.Level.BUZZ)), d));
        GuardianLogTest.change(d -> GuardianLog.changeLists(context, l -> l.with(OwnerLists.Entry.chat(chatApp, Notice.chatIdOf(chatApp, "fern"), "Fern", false), true).with(OwnerLists.Entry.app("com.android.settings"), false), d));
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
            try (ActivityScenario<GuardianListsActivity> page = ActivityScenario.launch(GuardianListsActivity.class)) {
                SystemClock.sleep(3000);
                draw(page, "look-" + theme + "-lists");
                page.onActivity(a -> { ListView l = a.findViewById(R.id.guardian_lists_content); l.setSelection(8); });
                draw(page, "look-" + theme + "-lists2");
                page.onActivity(a -> ((android.widget.EditText) a.findViewById(R.id.guardian_lists_search)).setText("me"));
                draw(page, "look-" + theme + "-find");
            }
            try (ActivityScenario<HelpActivity> page = ActivityScenario.launch(new Intent(context, HelpActivity.class).putExtra("subject", HelpActivity.Subject.LISTS.ordinal()))) {
                draw(page, "look-" + theme + "-help");
            }
        }
    }
}
