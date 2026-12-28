// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Random;

/** Writing and reading a layout file, also a damaged one and one made to do harm. */
public class LayoutFileTest {
    private static final LayoutFile.Cells CELLS = new LayoutFile.Cells(0, 2, 2, 1);

    private static LayoutFile.Part app(String name) {
        return new LayoutFile.Part(LayoutFile.MAIN, "com." + name + "/com." + name + ".Main$Alias");
    }

    private static LayoutFile full() {
        LayoutFile file = new LayoutFile();
        file.saved = "2026-12-24, OwnBridge 0.3.67";
        file.settings.put("columns", "7");
        file.settings.put("bar.along", "0.2500");
        file.settings.put("menu.hide", "off");
        file.tabs.add(new TabBook.Own("MUSIC", "", ""));
        file.tabs.add(new TabBook.Own("T1", "Pêche & mer 🐟", "FISH"));
        file.order.addAll(Arrays.asList("T1", "GUARDIAN", "MUSIC", "ASSISTANT", "LIBRARIAN"));
        file.pinned.add(app("one"));
        file.pinned.add(new LayoutFile.Part("other1", app("one").component));
        file.bar.put(0, app("one"));
        file.bar.put(3, app("two"));
        file.hidden.add(app("secret"));
        file.names.put(app("one"), "My # one");
        file.icons.add(new LayoutFile.Icon(app("two"), new LayoutFile.Cells(-1, -1, 1, 1)));
        file.widgets.add(new LayoutFile.Widget(WidgetLayout.DESKTOP, 120, CELLS, app("clock"), "Clock"));
        file.widgets.add(new LayoutFile.Widget("T1", 200, new LayoutFile.Cells(-1, -1, 0, 0),
                app("weather"), "Weather"));
        return file;
    }

    /** A whole file of ours with these lines, as anyone could make it: the checksum is right. */
    private static byte[] made(String... lines) throws Exception {
        return signed("OwnBridge layout\t1\n" + String.join("\n", lines) + "\n");
    }

    private static byte[] signed(String text) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte each : MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))) {
            hex.append(String.format("%02x", each));
        }
        return (text + "end\t" + hex + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static void refused(LayoutFile.Fault why, byte[] bytes) {
        try {
            LayoutFile.parse(bytes);
        } catch (LayoutFile.Refused refused) {
            assertEquals(why, refused.fault);
            return;
        }
        fail("it was read");
    }

    // ---- A good file ---------------------------------------------------------------------

    @Test
    public void whatIsSavedIsReadBackTheSame() throws Exception {
        byte[] bytes = full().format();
        LayoutFile back = LayoutFile.parse(bytes);
        assertEquals(0, back.skipped);
        assertArrayEquals(bytes, back.format());
        assertEquals("Pêche & mer 🐟", back.tabs.get(1).name);
        assertEquals(app("two"), back.bar.get(3));
        assertEquals(2, back.pinned.size());
        assertEquals("My # one", back.names.get(app("one")));
        assertEquals(-1, back.icons.get(0).cells.row);
        assertEquals("T1", back.widgets.get(1).place);
        assertEquals(200, back.widgets.get(1).heightDp);
    }

    @Test
    public void anEmptyLayoutIsAGoodFileToo() throws Exception {
        assertEquals(0, LayoutFile.parse(new LayoutFile().format()).skipped);
    }

    @Test
    public void aNameCannotAddALineOfItsOwn() throws Exception {
        LayoutFile file = new LayoutFile();
        file.names.put(app("one"), "Bank\nhidden\tmain\tcom.bank/.Main");
        file.widgets.add(new LayoutFile.Widget(WidgetLayout.DESKTOP, 100, CELLS, app("w"), "A\tB\nend\t0"));
        LayoutFile back = LayoutFile.parse(file.format());
        assertTrue(back.hidden.isEmpty());
        assertEquals(1, back.names.size());
        assertEquals("A B end 0", back.widgets.get(0).label);
    }

    // ---- Refused as a whole ----------------------------------------------------------------

    @Test
    public void everySingleChangedByteIsNoticed() {
        byte[] good = full().format();
        for (int i = 0; i < good.length; i++) {
            byte[] bad = good.clone();
            bad[i] ^= 1;
            try {
                LayoutFile.parse(bad);
                fail("byte " + i + " was changed and nobody noticed");
            } catch (LayoutFile.Refused refused) {
                // As it should be.
            }
        }
    }

    @Test
    public void aFileThatWasCutShortOrAddedToIsRefused() {
        byte[] good = full().format();
        for (int length = 0; length < good.length; length++) {
            try {
                LayoutFile.parse(Arrays.copyOf(good, length));
                fail("cut at " + length);
            } catch (LayoutFile.Refused refused) {
                // As it should be.
            }
        }
        refused(LayoutFile.Fault.DAMAGED, Arrays.copyOf(good, good.length + 1));
    }

    @Test
    public void theReasonIsTheRightOne() throws Exception {
        refused(LayoutFile.Fault.NOT_OURS, new byte[0]);
        refused(LayoutFile.Fault.NOT_OURS, "a shopping list".getBytes(StandardCharsets.UTF_8));
        refused(LayoutFile.Fault.NOT_OURS, new byte[] {(byte) 0xFF, (byte) 0xD8, 0, 1});
        refused(LayoutFile.Fault.NEWER, "OwnBridge layout\t2\nsomething new".getBytes(StandardCharsets.UTF_8));
        refused(LayoutFile.Fault.DAMAGED, signed("OwnBridge layout\t0\n"));
        refused(LayoutFile.Fault.DAMAGED, signed("OwnBridge layout\n"));
        refused(LayoutFile.Fault.TOO_BIG, new byte[LayoutFile.MOST_BYTES + 1]);
        byte[] notText = full().format();
        notText[40] = (byte) 0xFF;
        refused(LayoutFile.Fault.DAMAGED, notText);
    }

    // ---- Lines that are left out -----------------------------------------------------------

    @Test
    public void aLineThatMakesNoSenseIsLeftOutAndTheRestIsKept() throws Exception {
        String[] bad = {
                "set\tcolumns\t99", "set\tusage\ton", "set\ttabs.next\t5", "set\tcolumns",
                "tab\tASSISTANT\tMine\tFISH", "tab\ta,b\tx\tFISH", "tab\tdesktop\tx\tFISH", "tab\tPLUM\tx\tFISH",
                "tab\tSUMMARY\tMine\tFISH", "off", "off\tT1\tT2",
                "pinned\tmain\tnot a component", "pinned\tmain\tcom.a/.B;0", "pinned\tmain\tcom.a/.B,1",
                "pinned\tmain\tcom.a/.B#0", "pinned\troot\tcom.a/.B", "pinned\tmain\t/.B", "pinned\tmain\tcom.a/",
                "bar\t0\tmain\tcom.a/.B", "bar\t5\tmain\tcom.a/.B", "bar\t-1\tmain\tcom.a/.B",
                "name\tmain\tcom.a/.B\t ", "name\tmain\tcom.a/.B",
                "icon\t0,0,1\tmain\tcom.a/.B", "icon\t0,0,1,999\tmain\tcom.a/.B", "icon\t-2,0,1,1\tmain\tcom.a/.B",
                "widget\tNOWHERE\t100\t0,0,1,1\tmain\tcom.a/.B\tx", "widget\tdesktop\t-5\t0,0,1,1\tmain\tcom.a/.B\tx",
                "unheard of\t1"};
        for (String each : bad) {
            LayoutFile back = LayoutFile.parse(made(each, "hidden\tmain\tcom.good/.One"));
            assertEquals(each, 1, back.skipped);
            assertEquals(each, 1, back.hidden.size());
            assertTrue(each, back.settings.isEmpty() && back.tabs.isEmpty() && back.pinned.isEmpty()
                    && back.bar.isEmpty() && back.names.isEmpty() && back.icons.isEmpty()
                    && back.widgets.isEmpty());
        }
    }

    @Test
    public void whatIsSaidTwiceCountsOnce() throws Exception {
        LayoutFile back = LayoutFile.parse(made("set\tcolumns\t4", "set\tcolumns\t5",
                "bar\t1\tmain\tcom.a/.B", "bar\t1\tmain\tcom.c/.D", "bar\t2\tmain\tcom.a/.B",
                "icon\t0,0,1,1\tmain\tcom.a/.B", "icon\t1,1,1,1\tmain\tcom.a/.B",
                "tab\tT1\ta\tFISH", "tab\tT1\tb\tFOOD"));
        assertEquals(5, back.skipped);
        assertEquals("4", back.settings.get("columns"));
        assertEquals("com.a/com.a.B", back.bar.get(0).component);
        assertEquals("a", back.tabs.get(0).name);
    }

    @Test
    public void thereAreNeverMoreTabsOrPinsThanFit() throws Exception {
        StringBuilder many = new StringBuilder();
        for (int i = 1; i <= 40; i++) {
            many.append("tab\tT").append(i).append("\t\tFISH\npinned\tmain\tcom.a").append(i).append("/.B\n");
        }
        LayoutFile back = LayoutFile.parse(made(many.toString()));
        assertEquals(TabBook.MOST_OWN, back.tabs.size());
        assertEquals(PinStore.PINNED_LIMIT, back.pinned.size());
    }

    @Test
    public void theShortAndTheLongWayToWriteAnAppAreTheSameApp() throws Exception {
        LayoutFile back = LayoutFile.parse(made("hidden\tmain\tcom.a/.B", "hidden\tmain\tcom.a/com.a.B"));
        assertEquals(1, back.hidden.size());
        assertEquals("com.a/com.a.B", back.hidden.get(0).component);
    }

    @Test
    public void aNameCannotHideWhatItIs() throws Exception {
        LayoutFile back = LayoutFile.parse(made("name\tmain\tcom.a/.A\t\u200B\u200D", "name\tmain\tcom.a/.B\t\u202Eknab",
                "name\tmain\tcom.a/.C\t\uD83D\uDC68\u200D\uD83D\uDE80"));
        assertEquals("a name nobody can see", 1, back.skipped);
        assertEquals(Arrays.asList("knab", "\uD83D\uDC68\u200D\uD83D\uDE80"), new java.util.ArrayList<>(back.names.values()));
    }

    @Test
    public void aNameWithNothingToSeeIsNoNameAndAFlagStaysItsOwn() {
        for (String empty : new String[] {"\u00A0", "\u3164", "\u2800", "\u200B", " \u200D ", ""}) {
            assertEquals("", OneLine.fromFile(empty, 40));
        }
        String england = new String(Character.toChars(0x1F3F4)) + new String(new int[] {
                0xE0067, 0xE0062, 0xE0065, 0xE006E, 0xE0067, 0xE007F}, 0, 6);
        assertEquals(england, OneLine.fromFile(england, 40));
    }

    /** The biggest files there can be, each full of one kind of line. None may keep the owner waiting. */
    @Test(timeout = 20_000)
    public void aFileMadeToBeSlowIsNot() throws Exception {
        String[] kinds = {"hidden\tmain\tcom.a/.B%d", "name\tmain\tcom.a/.B%d\tx", "icon\t0,0,1,1\tmain\tcom.a/.B%d",
                "widget\tdesktop\t99\t0,0,1,1\tmain\tcom.a/.B%d\tx", "pinned\tmain\tcom.a/.B%d", "tab\tT%d\tx\tFISH"};
        for (String kind : kinds) {
            StringBuilder text = new StringBuilder("OwnBridge layout\t1\n");
            for (int i = 0; text.length() < LayoutFile.MOST_BYTES - 200; i++) {
                text.append(kind.replace("%d", String.valueOf(i))).append('\n');
            }
            LayoutFile back = LayoutFile.parse(signed(text.toString()));
            assertTrue(kind, back.hidden.size() + back.names.size() + back.icons.size() + back.widgets.size() <= 1000);
            assertTrue(kind, back.skipped > 1000);
        }
        StringBuilder order = new StringBuilder("order\tT0");
        for (int i = 1; order.length() < LayoutFile.MOST_BYTES - 200; i++) {
            order.append(",T").append(i);
        }
        assertEquals(1, LayoutFile.parse(made(order.toString())).skipped);
    }

    @Test
    public void aWidgetMayComeBeforeItsTabAndTheOrderHasOnlyTabsThatExist() throws Exception {
        LayoutFile back = LayoutFile.parse(made("widget\tT7\t100\t-1,-1,0,0\tmain\tcom.a/.B\tx",
                "order\tT9,T7,GUARDIAN,desktop", "tab\tT7\tFish\tunknown_icon"));
        assertEquals(1, back.widgets.size());
        assertEquals(Arrays.asList("T7", "GUARDIAN"), back.order);
        assertEquals("the usual icon", "", back.tabs.get(0).icon);
    }

    @Test
    public void whatIsOffComesBackAndAFileThatDoesNotSayIsToldApart() throws Exception {
        LayoutFile file = full();
        assertNull("as in a file of 0.3.134", LayoutFile.parse(file.format()).off);
        file.off = new java.util.ArrayList<>();
        assertEquals("nothing is off", java.util.Collections.emptyList(), LayoutFile.parse(file.format()).off);
        file.off.addAll(Arrays.asList("T1", "GUARDIAN"));
        LayoutFile back = LayoutFile.parse(file.format());
        assertEquals(Arrays.asList("T1", "GUARDIAN"), back.off);
        assertEquals("a tab that is off keeps its widgets", "T1", back.widgets.get(1).place);
        assertEquals(0, back.skipped);
    }

    @Test
    public void onlyATabThatExistsCanBeOffAndItIsSaidOnce() throws Exception {
        LayoutFile back = LayoutFile.parse(made("off\tT9,T7,T7,desktop,a b,SUMMARY", "off\tGUARDIAN", "tab\tT7\tFish\tFISH"));
        assertEquals(Arrays.asList("T7", "SUMMARY"), back.off);
        assertEquals(1, back.skipped);
    }

    @Test
    public void aFileWithEveryTabThereCanBeLosesNone() throws Exception {
        LayoutFile file = new LayoutFile();
        for (int i = 1; i <= TabBook.MOST_OWN; i++) {
            file.tabs.add(new TabBook.Own("T" + i, "Tab " + i, "FISH"));
            file.order.add("T" + i);
            file.widgets.add(new LayoutFile.Widget("T" + i, 100, CELLS, app("clock"), "Clock"));
        }
        file.widgets.add(new LayoutFile.Widget("SUMMARY", 100, CELLS, app("clock"), "Clock"));
        LayoutFile back = LayoutFile.parse(file.format());
        assertEquals(0, back.skipped);
        assertEquals(TabBook.MOST_OWN, back.tabs.size());
        assertEquals(TabBook.MOST_OWN + 1, back.widgets.size());
    }

    /** Files made of good lines with random damage, and a right checksum. None may do more than be read. */
    @Test
    public void noFileOfAnyKindBreaksTheReader() throws Exception {
        Random random = new Random(46);
        LayoutFile whole = full();
        whole.off = Arrays.asList("MUSIC", "GUARDIAN");
        String good = new String(whole.format(), StandardCharsets.UTF_8);
        String[] lines = good.substring(0, good.lastIndexOf("end\t")).split("\n");
        String signs = "\t,;#/\\\"-0129.\u0000\u200B\uFFFE٣é🐟\r ";
        int read = 0;
        for (int round = 0; round < 20_000; round++) {
            StringBuilder text = new StringBuilder(lines[0]).append('\n');
            for (int i = 0; i < 12; i++) {
                StringBuilder line = new StringBuilder(lines[1 + random.nextInt(lines.length - 1)]);
                for (int changes = random.nextInt(4); changes > 0 && line.length() > 0; changes--) {
                    int at = random.nextInt(line.length());
                    if (random.nextBoolean()) {
                        line.deleteCharAt(at);
                    } else {
                        line.insert(at, signs.charAt(random.nextInt(signs.length())));
                    }
                }
                text.append(line).append('\n');
            }
            LayoutFile file;
            try {
                file = LayoutFile.parse(signed(text.toString()));
            } catch (LayoutFile.Refused halfASign) {
                continue; // Half of a fish is not text. That file is refused as a whole.
            }
            read++;
            // Whatever was let in must be good enough to be written and read again with nothing left out.
            LayoutFile again = LayoutFile.parse(file.format());
            assertEquals(text.toString(), 0, again.skipped);
            assertArrayEquals(text.toString(), file.format(), again.format());
        }
        assertTrue("only " + read + " were read", read > 10_000);
    }
}
