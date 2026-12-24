// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;

/** Putting another layout in place, broken off at every step there is, and with a phone that is full. */
public class LayoutSwapTest {
    /** The phone stops: what is in memory is gone, what is on the phone stays. */
    private static final class Stopped extends RuntimeException {
    }

    private final Map<String, Map<String, Object>> onPhone = new HashMap<>();
    private final Map<String, Map<String, Object>> inMemory = new HashMap<>();
    /** Stops at this save, counted from 1. Even numbers stop after it is on the phone, odd ones before. */
    private int stopAt;
    private int saves;
    private boolean full;

    @Before
    public void anOldLayout() {
        startAgain();
        file("look").edit().putInt("columns", 6).putBoolean("showNames", false).putString("tabs.own", "MUSIC").commit();
        file("pins").edit().putString("pinned", "old/.App#0").putString("usage", "mine").commit();
        file("widgets").edit().putString("history.desktop", widgets(11, 12)).putString("history.MUSIC", widgets(13))
                .putInt("pending", 99).commit();
    }

    private static String widgets(int... ids) {
        WidgetLayout layout = WidgetLayout.empty();
        for (int id : ids) {
            layout = layout.with(new WidgetLayout.Placement(id, WidgetLayout.DESKTOP, 100));
        }
        return LayoutHistory.startingWith(layout).format();
    }

    private static LayoutSwap.Contents next() {
        Map<String, Object> look = new HashMap<>();
        look.put("columns", 8);
        look.put("bar.along", 0.25f);
        Map<String, Object> pins = new HashMap<>();
        pins.put("pinned", "new/.App#0");
        pins.put("bar", "places\n\n\n\n");
        Map<String, Object> widgets = new HashMap<>();
        widgets.put("history.desktop", widgets(12, -1));
        widgets.put("tile.-1", "0\tcom.a/.B\tClock");
        return new LayoutSwap.Contents(look, pins, widgets);
    }

    // ---- A phone that can stop -------------------------------------------------------------

    private void startAgain() {
        inMemory.clear();
        LayoutSwap.madeHere = false;
    }

    private LayoutSwap swap() {
        return new LayoutSwap(this::file);
    }

    private SharedPreferences file(String name) {
        Map<String, Object> now = inMemory.computeIfAbsent(name,
                each -> new TreeMap<>(onPhone.getOrDefault(each, Collections.emptyMap())));
        return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {SharedPreferences.class}, (proxy, method, given) -> {
                    switch (method.getName()) {
                        case "edit":
                            return editor(name, now);
                        case "getAll":
                            return new HashMap<>(now);
                        case "contains":
                            return now.containsKey(given[0]);
                        default:
                            return now.getOrDefault(given[0], given[1]);
                    }
                });
    }

    private SharedPreferences.Editor editor(String name, Map<String, Object> now) {
        Map<String, Object> put = new HashMap<>();
        HashSet<Object> removed = new HashSet<>();
        boolean[] clear = new boolean[1];
        return (SharedPreferences.Editor) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {SharedPreferences.Editor.class}, (proxy, method, given) -> {
                    switch (method.getName()) {
                        case "clear":
                            clear[0] = true;
                            return proxy;
                        case "remove":
                            removed.add(given[0]);
                            return proxy;
                        case "commit":
                        case "apply":
                            if (clear[0]) {
                                now.clear(); // As on a phone: first what goes, then what comes.
                            }
                            now.keySet().removeAll(removed);
                            now.putAll(put);
                            boolean saved = save(name, now);
                            return method.getName().equals("commit") ? saved : null;
                        default:
                            put.put((String) given[0], given[1]);
                            return proxy;
                    }
                });
    }

    private boolean save(String name, Map<String, Object> now) {
        saves++;
        if (saves * 2 - 1 == stopAt) {
            throw new Stopped();
        }
        if (full) {
            return false;
        }
        onPhone.put(name, new TreeMap<>(now));
        if (saves * 2 == stopAt) {
            throw new Stopped();
        }
        return true;
    }

    /** Everything that belongs to the layout, and what must never change. */
    private String layout() {
        assertEquals("mine", file("pins").getString("usage", ""));
        assertEquals(99, file("widgets").getInt("pending", 0));
        LayoutSwap.Contents now = swap().current();
        return new TreeMap<>(now.files).toString();
    }

    private static String text(LayoutSwap.Contents contents) {
        Map<String, Object> sorted = new TreeMap<>();
        contents.files.forEach((name, all) -> sorted.put(name, new TreeMap<>(all)));
        return sorted.toString();
    }

    private String sortedLayout() {
        layout();
        return text(swap().current());
    }

    /** The home screen comes up and stays up. */
    private LayoutSwap.Ended homeWorks() {
        swap().finish();
        return swap().settle();
    }

    // ---- The tests -------------------------------------------------------------------------

    @Test
    public void aLoadTakesThePlaceOfEverythingAndUndoBringsItAllBack() {
        String old = sortedLayout();
        assertTrue(swap().load(next(), 5));
        assertEquals("nothing changes before home does it", old, sortedLayout());
        assertTrue(swap().isWaiting());
        assertEquals(LayoutSwap.Ended.LOADED, homeWorks());
        assertEquals(text(next()), sortedLayout());
        assertEquals(5, swap().loadedAt());

        startAgain();
        file("look").edit().putInt("columns", 4).commit(); // Changed since. The undo loses it.
        assertEquals("a normal start changes nothing", LayoutSwap.Ended.NOTHING, homeWorks());
        assertEquals(4, file("look").getInt("columns", 0));
        assertTrue(swap().undo());
        assertEquals(LayoutSwap.Ended.UNDONE, homeWorks());
        assertEquals(old, sortedLayout());
        assertFalse("there is one undo", swap().canUndo());
        assertFalse(swap().undo());
    }

    @Test
    public void whereverThePhoneStopsTheLayoutIsWholeInTheEnd() {
        String old = sortedLayout();
        String fresh = text(next());
        int stops = 0;
        for (int at = 1; ; at++) {
            onPhone.clear();
            saves = 0;
            stopAt = 0;
            anOldLayout();
            saves = 0;
            stopAt = at;
            boolean stopped = false;
            try {
                swap().load(next(), 5);
                homeWorks();
            } catch (Stopped now) {
                stopped = true;
            }
            stopAt = 0;
            if (!stopped) {
                break;
            }
            stops++;
            startAgain();
            homeWorks();
            String after = sortedLayout();
            assertTrue("stopped at " + at + ": " + after, after.equals(old) || after.equals(fresh));
            assertEquals("only a layout that is in place can be undone", after.equals(fresh), swap().canUndo());
            if (swap().canUndo()) {
                assertTrue(swap().undo());
                assertEquals(LayoutSwap.Ended.UNDONE, homeWorks());
                assertEquals("undone after a stop at " + at, old, sortedLayout());
            }
        }
        assertTrue("too few stops were tried: " + stops, stops >= 10);
    }

    @Test
    public void aLayoutThatHomeCannotShowIsPutBackAtTheThirdStart() {
        String old = sortedLayout();
        swap().load(next(), 5);
        for (int i = 0; i < 2; i++) {
            swap().finish();
            assertEquals(text(next()), sortedLayout());
            startAgain(); // It crashed before it had shown the layout for a moment.
        }
        assertEquals(LayoutSwap.Ended.WENT_BACK, homeWorks());
        assertEquals(old, sortedLayout());
        assertFalse(swap().canUndo());
        assertEquals("said once", LayoutSwap.Ended.NOTHING, homeWorks());
    }

    @Test
    public void anUndoThatHomeCannotShowIsPutBackAndCanBeTriedAgain() {
        String old = sortedLayout();
        swap().load(next(), 5);
        homeWorks();
        swap().undo();
        for (int i = 0; i < 2; i++) {
            swap().finish();
            startAgain();
        }
        assertEquals(LayoutSwap.Ended.WENT_BACK, homeWorks());
        assertEquals(text(next()), sortedLayout());
        assertTrue(swap().undo());
        homeWorks();
        assertEquals(old, sortedLayout());
    }

    @Test
    public void homeMadeAgainInTheSameRunIsNotAnotherTry() {
        swap().load(next(), 5);
        for (int i = 0; i < 5; i++) {
            swap().finish();
        }
        assertEquals(LayoutSwap.Ended.LOADED, swap().settle());
    }

    @Test
    public void aFullPhoneChangesNothing() {
        String old = sortedLayout();
        full = true;
        assertFalse(swap().load(next(), 5));
        assertFalse(swap().isUnderWay());
        assertEquals(LayoutSwap.Ended.NOTHING, homeWorks());
        assertEquals(old, sortedLayout());
    }

    @Test
    public void aPhoneThatFillsUpHalfwayGoesBack() {
        String old = sortedLayout();
        swap().load(next(), 5);
        full = true;
        assertEquals("not said to be loaded", LayoutSwap.Ended.NOTHING, homeWorks());
        assertEquals("what is shown is the old layout", old, sortedLayout());
        full = false;
        startAgain();
        homeWorks();
        String after = sortedLayout();
        assertTrue(after, after.equals(old) || after.equals(text(next())));
    }

    @Test
    public void aFailedLoadLeavesTheEarlierUndo() {
        String old = sortedLayout();
        swap().load(next(), 5);
        homeWorks();
        full = true;
        assertFalse(swap().load(next(), 6));
        full = false;
        assertTrue(swap().canUndo());
        swap().undo();
        homeWorks();
        assertEquals(old, sortedLayout());
    }

    @Test
    public void widgetsAreHeldAsLongAsTheyCanComeBack() {
        swap().load(next(), 5);
        homeWorks();
        assertEquals("the old layout's", new HashSet<>(Arrays.asList(11, 12, 13)), swap().heldIds());
        assertTrue(swap().lettingGo().isEmpty());

        // Another load: 11 and 13 were only in the first layout, which can no longer come back.
        swap().load(next(), 6);
        homeWorks();
        assertEquals(new HashSet<>(Arrays.asList(11, 13)), swap().lettingGo());
        assertFalse(swap().heldIds().contains(11));
        assertTrue("in use in both", swap().heldIds().contains(12));
        swap().letGoIsDone();
        assertTrue(swap().lettingGo().isEmpty());
    }

    @Test
    public void afterAnUndoTheWidgetsOfTheLoadedLayoutGo() {
        swap().load(next(), 5);
        homeWorks();
        file("widgets").edit().putString("history.desktop", widgets(12, 50)).commit(); // Set up since.
        swap().undo();
        assertTrue("until it is done, it may still go back", swap().heldIds().contains(50));
        homeWorks();
        assertEquals(Collections.singleton(50), swap().lettingGo());
        assertTrue(swap().heldIds().isEmpty());
    }

    @Test
    public void aSecondChangeCannotStartHalfwayTheFirst() {
        swap().load(next(), 5);
        assertFalse(swap().load(next(), 6));
        assertFalse(swap().undo());
        assertNotEquals(LayoutSwap.Ended.NOTHING, homeWorks());
    }
}
