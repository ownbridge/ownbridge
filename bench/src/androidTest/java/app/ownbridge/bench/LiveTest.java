package app.ownbridge.bench;

import static org.junit.Assert.assertTrue;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Throwaway: never merged. Goes to the real Hugging Face. */
@RunWith(AndroidJUnit4.class)
public class LiveTest {
    @Test
    public void live() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        StringBuilder out = new StringBuilder("LIVE ");
        try {
            for (Models.Model m : Finder.look(Finder.read("https://huggingface.co/litert-community/Qwen3.5-4B"))) {
                out.append("\nLIVE ").append(Finder.line(m)).append(" expected=").append(DownloadsActivity.isExpectedQwen(m));
            }
        } catch (Exception e) {
            out.append("\nLIVE lookup ").append(e);
        }
        Downloads d = new Downloads(app);
        for (Models.Model m : new Material(app).models()) {
            if (m.kind() != Models.Kind.OPEN) continue;
            try (ActivityScenario<DownloadsActivity> s = ActivityScenario.launch(new Intent(app, DownloadsActivity.class))) {
                s.onActivity(a -> d.start(m, true));
                SystemClock.sleep(20_000);
                out.append("\nLIVE ").append(m.id()).append(" ").append(d.state(m)).append(" ").append(new ModelFiles(app).have(m));
                s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                SystemClock.sleep(10_000);
                out.append(" left: ").append(d.state(m)).append(" ").append(new ModelFiles(app).have(m));
                d.pause(m);
                SystemClock.sleep(3_000);
                long at = new ModelFiles(app).have(m);
                out.append(" paused: ").append(d.state(m)).append(" ").append(at);
            }
            try (ActivityScenario<DownloadsActivity> s = ActivityScenario.launch(new Intent(app, DownloadsActivity.class))) {
                s.onActivity(a -> d.start(m, true));
                SystemClock.sleep(10_000);
                out.append(" again: ").append(d.state(m)).append(" ").append(new ModelFiles(app).have(m)).append("\n").append(d.log(m));
                d.delete(m);
            }
        }
        assertTrue(out.toString(), false);
    }
}
