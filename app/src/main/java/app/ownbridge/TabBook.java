// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The owner's own tabs: adding, changing, removing, and bringing the last removed one back. The tabs
 * of OwnBridge itself (Assistant, Librarian, Guardian) are always there and are only counted here.
 * Plain Java, so it can be tested on a computer. {@link TabStore} keeps it on the phone.
 *
 * <p>Widgets are saved under a tab's id, so an id never changes and is never used twice. A removed
 * tab keeps its widgets, so that it can come back. Only when the next tab is removed is it gone for
 * good, and {@link #remove} says so, so that its widgets can be given back to Android.
 */
final class TabBook {
    /** The most tabs on the bar, OwnBridge's own among them. */
    static final int MOST = 8;
    static final int LONGEST_NAME = 24;

    /** One of the owner's tabs. An empty name or icon is the one the tab came with. */
    static final class Own {
        final String id;
        final String name;
        final String icon;

        Own(String id, String name, String icon) {
            this.id = id;
            this.name = name;
            this.icon = icon;
        }
    }

    private final int fixed;
    private final List<Own> own;
    private Own removed;
    private int next;

    /**
     * @param fixed how many tabs OwnBridge itself has
     * @param removed the last tab taken off, or null
     * @param next the number for the next new tab
     */
    TabBook(int fixed, List<Own> own, Own removed, int next) {
        this.fixed = fixed;
        this.own = new ArrayList<>(own);
        this.removed = removed;
        this.next = Math.max(1, next);
    }

    List<Own> own() {
        return new ArrayList<>(own);
    }

    /** The tab that can be brought back, or null. */
    Own removed() {
        return removed;
    }

    int next() {
        return next;
    }

    boolean hasRoom() {
        return fixed + own.size() < MOST;
    }

    /**
     * Adds a tab, after the others. Null if the bar is full.
     *
     * @param taken whether anything was ever saved under an id. Such an id is passed over.
     */
    Own add(String name, String icon, Predicate<String> taken) {
        if (!hasRoom()) {
            return null;
        }
        String id = "T" + next++;
        while (taken.test(id)) {
            id = "T" + next++;
        }
        Own added = new Own(id, cleanName(name), icon);
        own.add(added);
        return added;
    }

    void change(String id, String name, String icon) {
        own.replaceAll(each -> each.id.equals(id) ? new Own(id, cleanName(name), icon) : each);
    }

    /** Takes a tab off. Returns the one removed before it, which is now gone for good, or null. */
    Own remove(String id) {
        for (Own each : own) {
            if (each.id.equals(id)) {
                Own gone = removed;
                own.remove(each);
                removed = each;
                return gone;
            }
        }
        return null;
    }

    /** Puts the last removed tab back. False if there is none, or no room. */
    boolean bringBack() {
        if (removed == null || !hasRoom()) {
            return false;
        }
        own.add(removed);
        removed = null;
        return true;
    }

    /**
     * A name as it can be saved: one line, not too long, and without the characters that Android's
     * settings file cannot hold. One of those would make the whole file unreadable.
     */
    static String cleanName(String typed) {
        StringBuilder clean = new StringBuilder();
        typed.codePoints().forEach(each -> {
            boolean half = each >= 0xD800 && each <= 0xDFFF;
            boolean none = (each & 0xFFFE) == 0xFFFE;
            if (Character.isWhitespace(each) || Character.isISOControl(each)) {
                clean.append(' ');
            } else if (!half && !none) {
                clean.appendCodePoint(each);
            }
        });
        String name = clean.toString().trim();
        if (name.codePointCount(0, name.length()) <= LONGEST_NAME) {
            return name;
        }
        return name.substring(0, name.offsetByCodePoints(0, LONGEST_NAME)).trim();
    }

    /** Reads ids with commas between them. What is not an id is left out, and so is a repeat. */
    static List<String> readIds(String saved) {
        List<String> ids = new ArrayList<>();
        for (String each : saved.split(",")) {
            if (BarOrder.isId(each) && !ids.contains(each)) {
                ids.add(each);
            }
        }
        return ids;
    }
}
