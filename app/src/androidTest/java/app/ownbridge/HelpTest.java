// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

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
    public void theLogHasOneBesideItsFilterAndTheRowStillHasItsOwnTap() {
        try (ActivityScenario<GuardianLogActivity> page = ActivityScenario.launch(GuardianLogActivity.class)) {
            page.onActivity(activity -> {
                View top = ((ListView) activity.findViewById(R.id.guardian_log_list)).getAdapter()
                        .getView(0, null, null);
                assertEquals(1, questionMarks(top));
                View mark = mark(top);
                assertTrue(((View) mark.getParent()).hasOnClickListeners());
                assertFalse(mark.getParent() == top);
            });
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
