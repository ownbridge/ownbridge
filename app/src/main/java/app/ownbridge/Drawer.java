// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * The tabs of the first day, in the order they have then. Summary, Assistant, Librarian and Guardian
 * are OwnBridge's own: they can be switched off but not removed. The others are the owner's to rename or remove, and more can
 * be added, so this is not the list of tabs there are now: that is {@link TabStore#shown}.
 *
 * <p>The constant's name is what the phone saves (see {@link DrawerIds}), so renaming a constant
 * needs a migration for what is already stored, with a test.
 */
enum Drawer {
    SUMMARY(R.id.tab_summary, R.string.summary, R.string.summary_job, R.drawable.ic_summary),
    ASSISTANT(R.id.tab_assistant, R.string.assistant, R.string.assistant_job, R.drawable.ic_assistant),
    LIBRARIAN(R.id.tab_librarian, R.string.librarian, R.string.librarian_job, R.drawable.ic_librarian),
    GUARDIAN(R.id.tab_guardian, R.string.guardian, R.string.guardian_job, R.drawable.ic_guardian),
    MUSIC(R.id.tab_music, R.string.music, false, TabIcon.MUSIC),
    CALENDAR(R.id.tab_calendar, R.string.calendar, true, TabIcon.CALENDAR),
    HEALTH(R.id.tab_health, R.string.health, true, TabIcon.HEART),
    BUDGET(R.id.tab_budget, R.string.budget, true, TabIcon.MONEY),
    NOTEPAD(R.id.tab_notepad, R.string.notepad, true, TabIcon.NOTES);

    /** Our own drawings have some empty space round them, so 30 dp of file shows as about 24 dp of symbol. */
    static final int OWN_DP = 30;
    static final int LINE_DP = 24;

    final int tab;
    /** The tab's first name, and the title inside the drawer. */
    final int label;
    /** The line under the title, saying what the drawer is for. */
    final int job;
    /** Which side its tab was on before there was one bar. Only for reading the old saved order. */
    final boolean wasOnRight;
    final int symbol;
    /** The icon it starts with, or null for OwnBridge's own four. */
    final TabIcon icon;

    /** One of OwnBridge's own, with a drawing of our own. */
    Drawer(int tab, int label, int job, int symbol) {
        this(tab, label, job, false, symbol, null);
    }

    /** One of the owner's. */
    Drawer(int tab, int label, boolean wasOnRight, TabIcon icon) {
        this(tab, label, R.string.no_job, wasOnRight, icon.symbol, icon);
    }

    Drawer(int tab, int label, int job, boolean wasOnRight, int symbol, TabIcon icon) {
        this.tab = tab;
        this.label = label;
        this.job = job;
        this.wasOnRight = wasOnRight;
        this.symbol = symbol;
        this.icon = icon;
    }

    boolean isFixed() {
        return icon == null;
    }

    /** Whether this is the id of one of OwnBridge's own. */
    static boolean isFixed(String id) {
        Drawer found = named(id);
        return found != null && found.isFixed();
    }

    /** The drawer saved under this name, or null for a tab that was added later. */
    static Drawer named(String id) {
        for (Drawer each : values()) {
            if (each.name().equals(id)) {
                return each;
            }
        }
        return null;
    }
}
