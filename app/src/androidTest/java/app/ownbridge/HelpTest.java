// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.function.Function;

/** The pages that say what our words mean, and the "?" beside those words. */
@RunWith(AndroidJUnit4.class)
public class HelpTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void everySubjectSaysEachOfItsWords() {
        for (HelpActivity.Subject subject : HelpActivity.Subject.values()) {
            assertEquals("titles and texts go two by two", 0, subject.pairs.length % 2);
            Intent ask = new Intent(context, HelpActivity.class).putExtra("subject", subject.ordinal());
            try (ActivityScenario<HelpActivity> page = ActivityScenario.launch(ask)) {
                page.onActivity(activity -> {
                    String text = allText(activity.findViewById(R.id.help_content));
                    assertTrue(text.contains(activity.getString(subject.name)));
                    for (int each : subject.pairs) {
                        assertTrue(activity.getString(each), text.contains(activity.getString(each)));
                    }
                });
            }
        }
    }

    /** A level that is added later must get its words too. */
    @Test
    public void everyLevelIsExplained() {
        for (LogEntry.Level level : LogEntry.Level.values()) {
            boolean found = false;
            for (int i = 0; i < HelpActivity.Subject.LEVELS.pairs.length; i += 2) {
                found |= HelpActivity.Subject.LEVELS.pairs[i] == GuardianLogActivity.wordFor(level);
            }
            assertTrue(level.name(), found);
        }
    }

    @Test
    public void theLogHasOneBesideItsFilter() {
        try (ActivityScenario<GuardianLogActivity> page = ActivityScenario.launch(GuardianLogActivity.class)) {
            opens(page, R.id.guardian_log_list, HelpActivity.Subject.LEVELS, 1);
        }
    }

    /** Taps the first "?" on this page and checks that the right help comes. There must be this many of them. */
    static <A extends Activity> void opens(ActivityScenario<A> page, int content,
            HelpActivity.Subject subject, int marks) {
        int[] found = new int[1];
        long end = SystemClock.uptimeMillis() + Waits.LONG_MS;
        while (found[0] != marks && SystemClock.uptimeMillis() < end) { // A list has to be laid out first.
            page.onActivity(activity -> found[0] = questionMarks(activity.findViewById(content)));
            SystemClock.sleep(50);
        }
        assertEquals(marks, found[0]);
        Activity help = leadsTo(HelpActivity.class, page, activity -> mark(activity.findViewById(content)));
        assertEquals(subject.ordinal(), help.getIntent().getIntExtra("subject", -1));
    }

    /** Taps this and checks that this page comes. Closes it again. */
    static <A extends Activity> Activity leadsTo(Class<? extends Activity> wanted, ActivityScenario<A> from,
            Function<A, View> tapped) {
        Instrumentation phone = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor monitor = phone.addMonitor(wanted.getName(), null, false);
        try {
            from.onActivity(activity -> assertTrue(tapped.apply(activity).performClick()));
            Activity opened = monitor.waitForActivityWithTimeout(Waits.LONG_MS);
            assertNotNull(wanted.getSimpleName() + " did not open", opened);
            phone.runOnMainSync(opened::finish);
            return opened;
        } finally {
            phone.removeMonitor(monitor);
        }
    }

    /** How many "?" there are in it that can be tapped. */
    static int questionMarks(View view) {
        int count = isMark(view) ? 1 : 0;
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                count += questionMarks(((ViewGroup) view).getChildAt(i));
            }
        }
        return count;
    }

    private static View mark(View view) {
        if (isMark(view)) {
            return view;
        }
        for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup) view).getChildCount(); i++) {
            View found = mark(((ViewGroup) view).getChildAt(i));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean isMark(View view) {
        return view instanceof ImageButton && view.hasOnClickListeners()
                && view.getContext().getString(R.string.help).contentEquals(
                String.valueOf(view.getContentDescription()));
    }

    private static String allText(View view) {
        StringBuilder text = new StringBuilder();
        if (view instanceof TextView) {
            text.append(((TextView) view).getText()).append('\n');
        }
        for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup) view).getChildCount(); i++) {
            text.append(allText(((ViewGroup) view).getChildAt(i)));
        }
        return text.toString();
    }
}
