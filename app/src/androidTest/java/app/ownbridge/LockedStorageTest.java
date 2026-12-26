// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.KeyguardManager;
import android.content.Context;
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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.SecretKey;

/**
 * Runs on a virtual phone: the working store on the phone's real key store, the private store as
 * far as a phone with no fingerprint can take it, and the Storage page.
 *
 * Not covered, and cannot be here: unlocking the private store. That needs a person's fingerprint
 * or screen lock at the prompt. The Pixel test covers it.
 */
@RunWith(AndroidJUnit4.class)
public class LockedStorageTest {
    private static final String TEST_NAME = "working-test";
    private static final String PRIVATE_TEST_NAME = "private-test";

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private WorkingStore store;

    @Before
    public void startClean() throws Exception {
        store = new WorkingStore(context, TEST_NAME);
        store.erase();
        new PrivateStore(context, PRIVATE_TEST_NAME).erase();
    }

    @After
    public void endClean() throws Exception {
        store.erase();
        new PrivateStore(context, PRIVATE_TEST_NAME).erase();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    public void aRecordIsKeptOnTheRealKeyStore() throws Exception {
        store.records().put("mail", bytes("app password"));
        assertArrayEquals(bytes("app password"), store.records().get("mail"));
    }

    @Test
    public void aRecordSurvivesTheAppStartingAgain() throws Exception {
        store.records().put("mail", bytes("app password"));
        // A new object over the same folder and key is what a restart looks like.
        WorkingStore restarted = new WorkingStore(context, TEST_NAME);
        assertArrayEquals(bytes("app password"), restarted.records().get("mail"));
    }

    @Test
    public void theHardwareKeyCannotBeReadOut() throws Exception {
        store.records();
        SecretKey key = LockedKeys.find(store.keyAlias());
        assertNotNull(key);
        assertNull("the key must not give up its bytes", key.getEncoded());
    }

    @Test
    public void theStoreSaysWhereItsKeyLives() throws Exception {
        List<String> known = Arrays.asList("StrongBox", "secure hardware", "software");
        String where = store.whereTheKeyLives();
        assertTrue("unexpected: " + where, known.contains(where));
    }

    @Test
    public void aLostHardwareKeyIsReportedAndNotHidden() throws Exception {
        store.records().put("mail", bytes("app password"));
        LockedKeys.delete(store.keyAlias());
        WorkingStore restarted = new WorkingStore(context, TEST_NAME);
        try {
            restarted.records();
            fail("a store whose key is gone must not open");
        } catch (StoreException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("key"));
        }
    }

    @Test
    public void eraseLeavesNothingBehind() throws Exception {
        store.records().put("mail", bytes("app password"));
        store.erase();
        assertFalse(LockedKeys.have(store.keyAlias()));
        assertNull(new WorkingStore(context, TEST_NAME).records().get("mail"));
    }

    // ---- The old copy alarm, with the counter in the phone's real key store -----------------

    /** The files of the store as they are now, to put back later. */
    private Map<String, byte[]> copyOfTheFolder() throws Exception {
        Map<String, byte[]> copy = new HashMap<>();
        for (File file : folder().listFiles()) {
            copy.put(file.getName(), Files.readAllBytes(file.toPath()));
        }
        return copy;
    }

    private void putBack(Map<String, byte[]> copy) throws Exception {
        for (File file : folder().listFiles()) {
            assertTrue(file.delete());
        }
        for (Map.Entry<String, byte[]> each : copy.entrySet()) {
            Files.write(new File(folder(), each.getKey()).toPath(), each.getValue());
        }
    }

    private File folder() {
        return new File(context.getFilesDir(), "locked/" + TEST_NAME);
    }

    private GuardedRecords afterARestart() throws Exception {
        return new WorkingStore(context, TEST_NAME).guarded();
    }

    @Test
    public void guardedSettingsSurviveTheAppStartingAgain() throws Exception {
        store.guarded().put("rule", bytes("a"));
        store.guarded().put("rule", bytes("b"));
        assertEquals(GuardedRecords.State.GOOD, afterARestart().standing().state);
        assertArrayEquals(bytes("b"), afterARestart().get("rule"));
    }

    @Test
    public void theWholeFolderPutBackFromABackupIsNoticed() throws Exception {
        store.guarded().put("rule", bytes("old"));
        Map<String, byte[]> backup = copyOfTheFolder();
        store.guarded().put("rule", bytes("new"));
        putBack(backup);
        assertEquals(GuardedRecords.State.OLDER, afterARestart().standing().state);
        afterARestart().accept(afterARestart().standing());
        assertEquals(GuardedRecords.State.GOOD, afterARestart().standing().state);
        assertArrayEquals(bytes("old"), afterARestart().get("rule"));
    }

    @Test
    public void theWholeFolderTakenAwayIsNoticed() throws Exception {
        store.guarded().put("rule", bytes("a"));
        putBack(new HashMap<>());
        assertEquals(GuardedRecords.State.MISSING, afterARestart().standing().state);
    }

    @Test
    public void eraseAlsoForgetsTheCounter() throws Exception {
        store.guarded().put("rule", bytes("a"));
        store.erase();
        assertEquals(GuardedRecords.State.EMPTY, afterARestart().standing().state);
    }

    @Test
    public void theCounterOnlyGoesUpAndKeepsOneKey() throws Exception {
        String prefix = "ownbridge.counter-test.";
        KeyStoreCounter counter = new KeyStoreCounter(prefix);
        counter.clear();
        try {
            assertEquals(0, counter.read().number);
            counter.raise(new UpCounter.Mark(9, "a"));
            counter.raise(new UpCounter.Mark(10, "b")); // As text, 10 comes before 9.
            assertTrue(new UpCounter.Mark(10, "b").same(new KeyStoreCounter(prefix).read()));
            assertEquals(1, LockedKeys.namesStartingWith(prefix).size());
            try {
                counter.raise(new UpCounter.Mark(10, "c"));
                fail("the same number is not higher");
            } catch (StoreException expected) {
                assertEquals("b", counter.read().tag);
            }
            // Stopped halfway through a raise: both keys are there, and the higher one counts.
            LockedKeys.makeMarker(prefix + "11.d");
            assertEquals(11, counter.read().number);
            counter.raise(new UpCounter.Mark(Long.MAX_VALUE, "e"));
            assertEquals(Long.MAX_VALUE, counter.read().number);
            assertEquals(1, LockedKeys.namesStartingWith(prefix).size());
        } finally {
            counter.clear();
        }
        assertEquals(0, counter.read().number);
    }

    @Test
    public void theOwnersOldCopyCheckPassesOnThisPhone() throws Exception {
        OldCopyCheck.run(store.records(), new KeyStoreCounter("ownbridge.check-test."));
        assertEquals(0, store.records().list().names.size());
    }

    // ---- Android lost the key ---------------------------------------------------------------

    private WorkingStore restarted() {
        return new WorkingStore(context, TEST_NAME);
    }

    private void loseTheKey() throws Exception {
        store.records().put("mail", bytes("app password"));
        store.guarded().put("rule", bytes("a"));
        LockedKeys.delete(store.keyAlias());
    }

    private void aNewStoreWorks(WorkingStore started) throws Exception {
        assertEquals(StoreTrouble.NONE, started.trouble());
        assertNull(started.records().get("mail"));
        started.records().put("mail", bytes("new"));
        assertArrayEquals(bytes("new"), restarted().records().get("mail"));
        assertEquals("nothing of the old one is left", 0, restarted().records().list().unreadable);
        assertEquals(GuardedRecords.State.EMPTY, restarted().guarded().standing().state);
    }

    @Test
    public void aLostKeyIsKnownAsGoneAndTheOwnerCanStartAgain() throws Exception {
        loseTheKey();
        WorkingStore after = restarted();
        assertEquals(StoreTrouble.GONE, after.trouble());
        assertTrue(after.startAgain());
        aNewStoreWorks(after);
    }

    @Test
    public void allKeysLostWithTheCounterIsTheSame() throws Exception {
        loseTheKey();
        for (String alias : LockedKeys.namesStartingWith("ownbridge." + TEST_NAME + ".")) {
            LockedKeys.delete(alias);
        }
        assertEquals(StoreTrouble.GONE, restarted().trouble());
        assertTrue(restarted().startAgain());
        aNewStoreWorks(restarted());
    }

    @Test
    public void anotherKeyInItsPlaceIsNotCalledGoneButCanBeSettled() throws Exception {
        loseTheKey();
        LockedKeys.makeWorking(store.keyAlias());
        assertEquals(StoreTrouble.NOT_SURE, restarted().trouble());
        assertTrue(restarted().startAgain());
        aNewStoreWorks(restarted());
    }

    @Test
    public void aStoreThatOpensAfterAllIsNotErased() throws Exception {
        store.records().put("mail", bytes("app password"));
        assertEquals(StoreTrouble.NONE, restarted().trouble());
        assertFalse(restarted().startAgain());
        assertArrayEquals(bytes("app password"), restarted().records().get("mail"));
    }

    @Test
    public void askingAboutAStoreThatIsNotThereMakesNone() throws Exception {
        assertEquals(StoreTrouble.NONE, store.trouble());
        assertFalse(LockedKeys.have(store.keyAlias()));
        assertFalse(new File(folder(), "data.key").exists());
    }

    /** A folder with something in it cannot be deleted like a file, so the erasing stops there. */
    @Test
    public void startingAgainThatWasCutShortCanBeFinished() throws Exception {
        loseTheKey();
        File inTheWay = new File(folder(), "in-the-way");
        File inside = new File(inTheWay, "inside");
        assertTrue(inside.mkdirs());
        try {
            restarted().startAgain();
            fail("it cannot have erased everything");
        } catch (StoreException expected) {
            assertEquals("it still counts as lost", StoreTrouble.GONE, restarted().trouble());
        } finally {
            assertTrue(inside.delete());
        }
        assertTrue(restarted().startAgain());
        aNewStoreWorks(restarted());
    }

    @Test
    public void startingAgainLeavesThePrivateStoreAlone() throws Exception {
        File ofTheOwner = new File(context.getFilesDir(), "locked/" + PRIVATE_TEST_NAME + "/data.key");
        KeyEnvelope.writeWhole(ofTheOwner, bytes("not to be touched"));
        LockedKeys.makeWorking("ownbridge." + PRIVATE_TEST_NAME + ".key");
        loseTheKey();
        assertTrue(restarted().startAgain());
        assertArrayEquals(bytes("not to be touched"), Files.readAllBytes(ofTheOwner.toPath()));
        assertTrue(LockedKeys.have("ownbridge." + PRIVATE_TEST_NAME + ".key"));
    }

    // ---- The private store and the page -----------------------------------------------------

    @Test
    public void thePrivateStoreIsOffOrNeedsAScreenLock() {
        boolean secure = context.getSystemService(KeyguardManager.class).isDeviceSecure();
        PrivateStore.State expected = secure
                ? PrivateStore.State.OFF : PrivateStore.State.NEEDS_SCREEN_LOCK;
        assertEquals(expected, new PrivateStore(context, PRIVATE_TEST_NAME).state());
    }

    @Test
    public void aPrivateStoreWhoseKeyIsGoneIsBrokenNotLocked() throws Exception {
        File folder = new File(context.getFilesDir(), "locked/" + PRIVATE_TEST_NAME);
        KeyEnvelope.writeWhole(new File(folder, "data.key"),
                KeyEnvelope.pack(new byte[KeyEnvelope.NONCE_BYTES], new byte[48]));
        assertEquals(PrivateStore.State.BROKEN,
                new PrivateStore(context, PRIVATE_TEST_NAME).state());
    }

    /** Any key will do here: the state asks only whether it is there. */
    @Test
    public void aPrivateStoreWithItsKeyIsLockedAndErasingTakesBothAway() throws Exception {
        String alias = "ownbridge." + PRIVATE_TEST_NAME + ".key";
        File file = new File(context.getFilesDir(), "locked/" + PRIVATE_TEST_NAME + "/data.key");
        KeyEnvelope.writeWhole(file, KeyEnvelope.pack(new byte[KeyEnvelope.NONCE_BYTES], new byte[48]));
        LockedKeys.makeWorking(alias);
        PrivateStore owners = new PrivateStore(context, PRIVATE_TEST_NAME);
        assertEquals(PrivateStore.State.LOCKED, owners.state());
        owners.erase();
        assertFalse(LockedKeys.have(alias));
        assertFalse(file.exists());
    }

    @Test
    public void deletingAKeyThatIsNotThereIsFine() throws Exception {
        LockedKeys.delete("ownbridge.never-made");
        assertFalse(LockedKeys.have("ownbridge.never-made"));
        assertEquals(0, LockedKeys.namesStartingWith("ownbridge.never-made").size());
    }

    @Test
    public void thePrivateStoreGivesNothingUntilItIsOpened() throws Exception {
        Records records = new PrivateStore(context, PRIVATE_TEST_NAME).records();
        try {
            records.get("mail");
            fail("a store nobody has opened must refuse");
        } catch (StoreException expected) {
            assertEquals(TimedRecords.LOCKED, expected.getMessage());
        }
        try {
            records.put("mail", bytes("app password"));
            fail("a store nobody has opened must refuse a write too");
        } catch (StoreException expected) {
            assertEquals(TimedRecords.LOCKED, expected.getMessage());
        }
    }

    @Test
    public void theStoragePageShowsBothStores() throws Exception {
        // Another test may have had the Guardian log something, and its rules are kept before the first line.
        GuardianLog.whileStill(context, LockedStorage.working(context)::erase);
        try (ActivityScenario<StorageActivity> page =
                ActivityScenario.launch(StorageActivity.class)) {
            boolean[] found = new boolean[1];
            long end = SystemClock.uptimeMillis() + 10_000;
            while (!found[0] && SystemClock.uptimeMillis() < end) {
                page.onActivity(activity -> {
                    String text = allText(activity.findViewById(R.id.storage_content));
                    found[0] = text.contains(activity.getString(R.string.section_storage_working))
                            && text.contains(activity.getString(R.string.section_storage_private))
                            && text.contains(activity.getString(R.string.storage_erase))
                            && text.contains(activity.getString(R.string.guarded_empty))
                            && text.contains("Records: ");
                });
                if (!found[0]) {
                    SystemClock.sleep(50);
                }
            }
            assertTrue("the page never showed both stores", found[0]);
        } finally {
            LockedStorage.working(context).erase();
        }
    }

    private static String allText(View view) {
        StringBuilder text = new StringBuilder();
        if (view instanceof TextView) {
            text.append(((TextView) view).getText()).append('\n');
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                text.append(allText(group.getChildAt(i)));
            }
        }
        return text.toString();
    }
}
