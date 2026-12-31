// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import app.ownbridge.link.Answer;
import app.ownbridge.link.Answer.Outcome;
import app.ownbridge.link.Wire;

/**
 * The link with the real Comms, on a virtual phone that has both. There is no AI key there, so "there is no
 * key" is an answer that went all the way to the door and back. None of these goes online.
 */
@RunWith(AndroidJUnit4.class)
public class CommsLinkTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    @After
    public void noSleepTest() {
        SleepTest.set(context, false);
        context.getSharedPreferences("sleep_test", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void commsSaysHowItIsAndGivesATicketToItsPage() throws Exception {
        CommsLink.Status status = status();
        assertEquals(Outcome.ANSWERED, status.outcome);
        assertEquals("NONE", status.key);
        assertTrue(status.mostADay > 0);
        assertNotNull(status.ticket);
        assertEquals(Wire.COMMS, status.ticket.getCreatorPackage());
    }

    @Test
    public void aSlipGoesToTheDoorAndBack() throws Exception {
        assertEquals(Outcome.NO_KEY, test().outcome);
    }

    @Test
    public void manyAtOnceAllGetAnAnswer() throws Exception {
        int many = CommsLink.MOST_WAITING + 10;
        AtomicInteger answers = new AtomicInteger();
        for (int i = 0; i < many; i++) {
            CommsLink.test(context, answer -> answers.incrementAndGet());
        }
        until("not all were answered", () -> answers.get() >= many);
        assertEquals("and it still works", Outcome.NO_KEY, test().outcome);
        assertEquals("each only once", many, answers.get());
    }

    @Test
    public void itConnectsAgainAfterCommsWasStopped() throws Exception {
        assertEquals(Outcome.NO_KEY, test().outcome);
        shell("am force-stop " + Wire.COMMS);
        worksAgain();
    }

    @Test
    public void whatWaitsWhenCommsStopsStillEndsOnce() throws Exception {
        AtomicInteger answers = new AtomicInteger();
        for (int i = 0; i < 10; i++) {
            CommsLink.test(context, answer -> answers.incrementAndGet());
        }
        shell("am force-stop " + Wire.COMMS);
        until("not all ended", () -> answers.get() >= 10);
        worksAgain();
        assertEquals("each only once", 10, answers.get());
    }

    @Test
    public void aFaultOfWhoeverAskedHitsNobodyElse() throws Exception {
        CommsLink.test(context, answer -> {
            throw new IllegalStateException("made up");
        });
        assertEquals(Outcome.NO_KEY, test().outcome);
    }

    @Test
    public void aSwitchedOffCommsIsSaid() throws Exception {
        shell("pm disable-user --user 0 " + Wire.COMMS);
        try {
            Outcome outcome = test().outcome;
            assertTrue(outcome.name(), outcome == Outcome.NO_CONTACT || outcome == Outcome.COMMS_MISSING);
        } finally {
            shell("pm enable --user 0 " + Wire.COMMS);
        }
        worksAgain();
    }

    @Test
    public void theTicketOpensTheKeyPage() throws Exception {
        try (ActivityScenario<CommsActivity> page = ActivityScenario.launch(CommsActivity.class)) {
            View[] row = new View[1];
            until("no row for the key", () -> {
                page.onActivity(activity -> row[0] = rowWith(activity.findViewById(R.id.comms_content),
                        activity.getString(R.string.comms_key)));
                return row[0] != null;
            });
            page.onActivity(activity -> assertTrue(rowWith(activity.findViewById(R.id.comms_content),
                    activity.getString(R.string.comms_key)).performClick()));
            until("the key page did not open", () -> onTop().contains(Wire.COMMS + "/.KeyActivity"));
            // Pressed again while the page is there: right after it opened, Android can still miss one.
            until("the key page did not close", () -> {
                if (!onTop().contains(".KeyActivity")) {
                    return true;
                }
                pressBack();
                SystemClock.sleep(1_000);
                return !onTop().contains(".KeyActivity");
            });
        }
    }

    /** The core stays offline, Comms has no icon and no other app can open its key page. */
    @Test
    public void theTwoAppsAreWhatTheySay() throws Exception {
        PackageManager phone = context.getPackageManager();
        String internet = android.Manifest.permission.INTERNET;
        assertEquals(PackageManager.PERMISSION_DENIED, phone.checkPermission(internet, Wire.CORE));
        assertEquals(PackageManager.PERMISSION_GRANTED, phone.checkPermission(internet, Wire.COMMS));
        assertTrue(context.getSystemService(LauncherApps.class)
                .getActivityList(Wire.COMMS, Process.myUserHandle()).isEmpty());
        assertFalse(phone.getActivityInfo(new ComponentName(Wire.COMMS,
                Wire.COMMS + ".KeyActivity"), 0).exported);
        try {
            context.startActivity(new Intent().setClassName(Wire.COMMS, Wire.COMMS + ".KeyActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            throw new AssertionError("the key page is open to others");
        } catch (SecurityException closed) {
            // As it should be.
        }
    }

    @Test
    public void theSleepTestSendsOnceAndKeepsHowItWent() throws Exception {
        SleepTest.send(context, SleepRule.DARK_FOR_MS);
        assertNull("it was not switched on", SleepTest.last(context));
        SleepTest.set(context, true);
        SleepTest.somethingCameIn(context);
        assertTrue("the screen is on, so it waits", SleepTest.isOn(context));
        SleepTest.send(context, SleepRule.DARK_FOR_MS);
        assertFalse(SleepTest.isOn(context));
        until("no result", () -> SleepTest.last(context).outcome != null);
        assertEquals(Outcome.NO_KEY, SleepTest.last(context).outcome);
        assertEquals(30, SleepTest.last(context).darkMinutes);
    }

    @Test
    public void everyOutcomeHasWords() {
        for (Outcome each : Outcome.values()) {
            assertFalse(context.getString(CommsActivity.words(each)).isEmpty());
        }
    }

    // ---- Helpers ---------------------------------------------------------------------------

    /** Android can stop Comms once more, a moment after it was switched on or stopped. */
    private void worksAgain() throws Exception {
        for (int tries = 0; tries < 5 && test().outcome != Outcome.NO_KEY; tries++) {
            SystemClock.sleep(1000);
        }
        assertEquals(Outcome.NO_KEY, test().outcome);
    }

    private Answer test() throws Exception {
        CompletableFuture<Answer> answer = new CompletableFuture<>();
        CommsLink.test(context, answer::complete);
        return answer.get(40, TimeUnit.SECONDS);
    }

    private CommsLink.Status status() throws Exception {
        CompletableFuture<CommsLink.Status> status = new CompletableFuture<>();
        CommsLink.status(context, status::complete);
        return status.get(40, TimeUnit.SECONDS);
    }

    private static String shell(String command) throws IOException {
        try (InputStream out = new ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation().getUiAutomation()
                        .executeShellCommand(command))) {
            return new String(out.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void pressBack() {
        try {
            shell("input keyevent KEYCODE_BACK");
        } catch (IOException failed) {
            throw new IllegalStateException(failed);
        }
    }

    private static String onTop() {
        try {
            for (String line : shell("dumpsys activity activities").split("\n")) {
                if (line.contains("ResumedActivity")) {
                    return line;
                }
            }
            return "";
        } catch (IOException failed) {
            throw new IllegalStateException(failed);
        }
    }

    /** The row, that can be tapped, with this as its name. */
    private static View rowWith(View view, String name) {
        if (!(view instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.hasOnClickListeners() && says(child, name)) {
                return child;
            }
            View found = rowWith(child, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean says(View view, String name) {
        if (view instanceof TextView) {
            return name.contentEquals(((TextView) view).getText());
        }
        for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup) view).getChildCount(); i++) {
            if (says(((ViewGroup) view).getChildAt(i), name)) {
                return true;
            }
        }
        return false;
    }

    /** Longer than the core waits for an answer. */
    private static void until(String message, BooleanSupplier holds) {
        long end = SystemClock.uptimeMillis() + CommsLink.WAIT_MS + Waits.LONG_MS;
        while (!holds.getAsBoolean()) {
            assertTrue(message, SystemClock.uptimeMillis() < end);
            SystemClock.sleep(50);
        }
    }
}
