// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The owner's layout and settings as one readable text file. Plain Java, so that writing and reading
 * are tested on a computer, also with files made to do harm.
 *
 * <p>The first line names the format and its number. After it, every line is one thing, with tabs
 * between its parts, and the first part says what it is. A line that starts with # is for people. The
 * last line is a checksum of everything before it.
 *
 * <p><b>Nothing in a file is trusted.</b> The checksum tells a damaged file from a whole one. It does not
 * tell who wrote it: anyone can change a file and work out a new checksum. So every part is checked
 * against what it may be, and a line that makes no sense is left out and counted ({@link #skipped}).
 *
 * <p>The number of the format goes up only when an older build would misread a newer file. A new kind
 * of line does not need that, because an older build leaves it out.
 */
final class LayoutFile {
    static final int FORMAT = 1;
    /** Many times what a real layout needs, and small enough to read in one go. */
    static final int MOST_BYTES = 512 * 1024;
    /** The profile of the owner. Any other, such as a work profile, is "other1" and so on. */
    static final String MAIN = "main";

    private static final String TITLE = "OwnBridge layout";
    private static final int LONGEST_COMPONENT = 400;
    private static final int LONGEST_ID = 40;
    private static final int LONGEST_LABEL = 80;
    private static final int MOST_CELLS = 100;
    // Many times what a real phone has. A file made to be slow or to fill the phone stops here.
    private static final int MOST_APPS = 1000;
    private static final int MOST_ICONS = 200;
    private static final int MOST_WIDGETS = 100;
    private static final int LONGEST_ORDER = 1000;

    /** Why a file is refused as a whole. */
    enum Fault { NOT_OURS, NEWER, DAMAGED, TOO_BIG }

    static final class Refused extends Exception {
        final Fault fault;

        Refused(Fault fault) {
            super(fault.name());
            this.fault = fault;
        }
    }

    /**
     * An app or a widget on any phone. Android numbers the profiles of each phone differently, so the
     * number is not used here.
     */
    static final class Part {
        final String profile;
        final String component;

        Part(String profile, String component) {
            this.profile = profile;
            this.component = component;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Part && ((Part) other).profile.equals(profile)
                    && ((Part) other).component.equals(component);
        }

        @Override
        public int hashCode() {
            return component.hashCode();
        }
    }

    /** Where something is. A row or column of -1, or 0 cells wide or tall, is "not chosen". */
    static final class Cells {
        final int col;
        final int row;
        final int cols;
        final int rows;

        Cells(int col, int row, int cols, int rows) {
            this.col = col;
            this.row = row;
            this.cols = cols;
            this.rows = rows;
        }
    }

    static final class Icon {
        final Part app;
        final Cells cells;

        Icon(Part app, Cells cells) {
            this.app = app;
            this.cells = cells;
        }
    }

    static final class Widget {
        /** The desktop, or the id of a tab. */
        final String place;
        final int heightDp;
        final Cells cells;
        final Part provider;
        /** What it is called, for when its app is not on the phone. */
        final String label;

        Widget(String place, int heightDp, Cells cells, Part provider, String label) {
            this.place = place;
            this.heightDp = heightDp;
            this.cells = cells;
            this.provider = provider;
            this.label = OneLine.of(label, LONGEST_LABEL);
        }
    }

    /** The day it was saved and the version that did it, for people to read. */
    String saved = "";
    final Map<String, String> settings = new LinkedHashMap<>();
    /** The owner's own tabs. OwnBridge's own are always there, so they are not in the file. */
    final List<TabBook.Own> tabs = new ArrayList<>();
    /** The order of all tabs, on the bar and off it. */
    final List<String> order = new ArrayList<>();
    /** The tabs that are off the bar. Null if the file does not say, as those of 0.3.134 and before. */
    List<String> off;
    final List<Part> pinned = new ArrayList<>();
    /** The bottom bar: a place, counted from 0, and the app in it. */
    final Map<Integer, Part> bar = new LinkedHashMap<>();
    final List<Part> hidden = new ArrayList<>();
    final Map<Part, String> names = new LinkedHashMap<>();
    final List<Icon> icons = new ArrayList<>();
    final List<Widget> widgets = new ArrayList<>();
    /** How many lines were left out when this was read. */
    int skipped;

    // ---- Writing -------------------------------------------------------------------------

    byte[] format() {
        StringBuilder text = new StringBuilder();
        line(text, TITLE, String.valueOf(FORMAT));
        text.append("# Your layout and settings. Not encrypted: anyone who has this file can read it.\n");
        text.append("# Any change to it, even a space, makes OwnBridge refuse it.\n");
        line(text, "saved", saved);
        settings.forEach((name, value) -> line(text, "set", name, value));
        for (TabBook.Own each : tabs) {
            line(text, "tab", each.id, each.name, each.icon);
        }
        line(text, "order", String.join(",", order));
        if (off != null) {
            line(text, "off", String.join(",", off)); // Also when none is, to tell that from not knowing.
        }
        for (Part each : pinned) {
            line(text, "pinned", each.profile, each.component);
        }
        bar.forEach((place, app) -> line(text, "bar", String.valueOf(place + 1), app.profile, app.component));
        for (Part each : hidden) {
            line(text, "hidden", each.profile, each.component);
        }
        names.forEach((app, name) -> line(text, "name", app.profile, app.component, name));
        for (Icon each : icons) {
            line(text, "icon", cells(each.cells), each.app.profile, each.app.component);
        }
        for (Widget each : widgets) {
            line(text, "widget", each.place, String.valueOf(each.heightDp), cells(each.cells),
                    each.provider.profile, each.provider.component, each.label);
        }
        String all = text.toString();
        return (all + "end\t" + checksum(all) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static void line(StringBuilder text, String... parts) {
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                text.append('\t');
            }
            // Nothing the owner or another app named may add a line or a part of its own.
            text.append(OneLine.of(parts[i], Integer.MAX_VALUE));
        }
        text.append('\n');
    }

    private static String cells(Cells cells) {
        return cells.col + "," + cells.row + "," + cells.cols + "," + cells.rows;
    }

    private static String checksum(String text) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte each : MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8))) {
                hex.append(Character.forDigit((each >> 4) & 15, 16)).append(Character.forDigit(each & 15, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible); // Every Android has it.
        }
    }

    // ---- Reading -------------------------------------------------------------------------

    /** Reads a file. Throws if it is not a whole file of ours, and then nothing of it is used. */
    static LayoutFile parse(byte[] bytes) throws Refused {
        if (bytes.length > MOST_BYTES) {
            throw new Refused(Fault.TOO_BIG);
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException notText) {
            throw new Refused(startsLikeOurs(bytes) ? Fault.DAMAGED : Fault.NOT_OURS);
        }
        String[] first = text.split("\n", 2)[0].split("\t", -1);
        if (!first[0].equals(TITLE)) {
            throw new Refused(Fault.NOT_OURS);
        }
        // Looked at before the checksum, because a newer format may do that differently.
        if (first.length == 2 && first[1].matches("[1-9][0-9]{0,5}") && Integer.parseInt(first[1]) > FORMAT) {
            throw new Refused(Fault.NEWER);
        }
        int end = text.lastIndexOf("\nend\t") + 1;
        if (end == 0 || first.length != 2 || !first[1].equals(String.valueOf(FORMAT))
                || !text.substring(end).equals("end\t" + checksum(text.substring(0, end)) + "\n")) {
            throw new Refused(Fault.DAMAGED);
        }
        LayoutFile found = new LayoutFile();
        String[] lines = text.substring(0, end).split("\n");
        for (int i = 1; i < lines.length; i++) {
            if (!lines[i].isEmpty() && !lines[i].startsWith("#") && !found.take(lines[i].split("\t", -1))) {
                found.skipped++;
            }
        }
        found.leaveOutWhatHasNoTab();
        return found;
    }

    private static boolean startsLikeOurs(byte[] bytes) {
        byte[] title = TITLE.getBytes(StandardCharsets.UTF_8);
        return bytes.length >= title.length
                && ByteBuffer.wrap(bytes, 0, title.length).equals(ByteBuffer.wrap(title));
    }

    /** Takes in one line. False if it makes no sense, or says something a second time. */
    private boolean take(String[] parts) {
        switch (parts[0]) {
            case "saved":
                if (parts.length != 2 || !saved.isEmpty()) {
                    return false;
                }
                saved = OneLine.fromFile(parts[1], LONGEST_LABEL);
                return true;
            case "set":
                LookSettings.Rule rule = parts.length == 3 ? LookSettings.ALL.get(parts[1]) : null;
                return rule != null && rule.read(parts[2]) != null
                        && settings.putIfAbsent(parts[1], parts[2]) == null;
            case "tab":
                return parts.length == 4 && takeTab(parts[1], parts[2], parts[3]);
            case "order":
                if (parts.length != 2 || !order.isEmpty() || parts[1].length() > LONGEST_ORDER) {
                    return false;
                }
                order.addAll(TabBook.readIds(parts[1]));
                return true;
            case "off":
                if (parts.length != 2 || off != null || parts[1].length() > LONGEST_ORDER) {
                    return false;
                }
                off = TabBook.readIds(parts[1]);
                return true;
            case "pinned":
                Part pin = parts.length == 3 ? part(parts[1], parts[2]) : null;
                return pin != null && pinned.size() < PinStore.PINNED_LIMIT && addOnce(pinned, pin);
            case "bar":
                Part inBar = parts.length == 4 ? part(parts[2], parts[3]) : null;
                return inBar != null && parts[1].matches("[1-" + BarPlaces.PLACES + "]")
                        && !bar.containsValue(inBar)
                        && bar.putIfAbsent(Integer.parseInt(parts[1]) - 1, inBar) == null;
            case "hidden":
                Part hide = parts.length == 3 ? part(parts[1], parts[2]) : null;
                return hide != null && hidden.size() < MOST_APPS && addOnce(hidden, hide);
            case "name":
                Part named = parts.length == 4 ? part(parts[1], parts[2]) : null;
                String name = named == null ? "" : OneLine.fromFile(parts[3], AppNames.MAX_LENGTH);
                return !name.isEmpty() && names.size() < MOST_APPS && names.putIfAbsent(named, name) == null;
            case "icon":
                Cells at = parts.length == 4 ? readCells(parts[1]) : null;
                Part app = at == null ? null : part(parts[2], parts[3]);
                return app != null && icons.size() < MOST_ICONS && icons.stream().noneMatch(each -> each.app.equals(app))
                        && icons.add(new Icon(app, at));
            case "widget":
                return parts.length == 7 && takeWidget(parts);
            default:
                return false;
        }
    }

    private boolean takeTab(String id, String name, String icon) {
        if (!isTabId(id) || Drawer.isFixed(id) || tabs.size() >= TabBook.MOST_OWN
                || tabs.stream().anyMatch(each -> each.id.equals(id))) {
            return false;
        }
        // An icon from a later build is no reason to lose the tab: it gets the usual one.
        return tabs.add(new TabBook.Own(id, OneLine.fromFile(name, TabBook.LONGEST_NAME),
                TabIcon.named(icon) == null ? "" : icon));
    }

    private boolean takeWidget(String[] parts) {
        Cells cells = readCells(parts[3]);
        Part provider = part(parts[4], parts[5]);
        if (cells == null || provider == null || widgets.size() >= MOST_WIDGETS || !parts[2].matches("[0-9]{1,4}")
                || !parts[1].equals(WidgetLayout.DESKTOP) && !isTabId(parts[1])) {
            return false;
        }
        return widgets.add(new Widget(parts[1], WidgetLayout.clampHeight(Integer.parseInt(parts[2])),
                cells, provider, OneLine.fromFile(parts[6], LONGEST_LABEL)));
    }

    /** A tab may come after the widgets in it, so this can only be told at the end. */
    private void leaveOutWhatHasNoTab() {
        Set<String> places = new HashSet<>();
        for (Drawer each : Drawer.values()) {
            if (each.isFixed()) {
                places.add(each.name());
            }
        }
        for (TabBook.Own each : tabs) {
            places.add(each.id);
        }
        order.retainAll(places);
        if (off != null) {
            off.retainAll(places);
        }
        places.add(WidgetLayout.DESKTOP);
        int before = widgets.size();
        widgets.removeIf(each -> !places.contains(each.place));
        skipped += before - widgets.size();
    }

    private static boolean isTabId(String id) {
        return id.length() <= LONGEST_ID && BarOrder.isId(id) && DrawerIds.current(id).equals(id)
                && !id.equals(WidgetLayout.DESKTOP);
    }

    private static <T> boolean addOnce(List<T> list, T added) {
        return !list.contains(added) && list.add(added);
    }

    private static Cells readCells(String text) {
        if (!text.matches("(-1|[0-9]{1,3}),(-1|[0-9]{1,3}),[0-9]{1,3},[0-9]{1,3}")) {
            return null;
        }
        int[] all = new int[4];
        String[] parts = text.split(",");
        for (int i = 0; i < all.length; i++) {
            all[i] = Integer.parseInt(parts[i]);
            if (all[i] > MOST_CELLS) {
                return null;
            }
        }
        return new Cells(all[0], all[1], all[2], all[3]);
    }

    private static Part part(String profile, String component) {
        // "com.a/.B" is short for "com.a/com.a.B". Both must count as the same app.
        String whole = component.replaceFirst("^([^/]*)/\\.", "$1/$1.");
        return isProfile(profile) && isComponent(whole) ? new Part(profile, whole) : null;
    }

    private static boolean isProfile(String text) {
        return text.equals(MAIN) || text.matches("other[1-9]");
    }

    /**
     * Whether this has the form of an app part: a package, a slash and a class. Letters of any
     * language may be in it, but none of the signs that the phone's saved lists are cut up by.
     */
    static boolean isComponent(String text) {
        int slash = text.indexOf('/');
        if (slash <= 0 || slash == text.length() - 1 || text.indexOf('/', slash + 1) >= 0
                || text.length() > LONGEST_COMPONENT) {
            return false;
        }
        return text.codePoints().allMatch(each -> each == '/' || each == '.' || each == '-'
                || Character.isLetterOrDigit(each) || each == '_' || each == '$');
    }
}
