// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * The drawers, one behind each tab on the floating bar. In the order they have on a first start.
 *
 * <p>The constant's name is what the phone saves (see {@link DrawerIds}), so renaming a constant
 * needs a migration for what is already stored, with a test.
 */
enum Drawer {
    ASSISTANT(R.id.tab_assistant, R.string.assistant, R.string.assistant_job, false,
            R.drawable.ic_assistant, Drawer.OWN_DP),
    LIBRARIAN(R.id.tab_librarian, R.string.librarian, R.string.librarian_job, false,
            R.drawable.ic_librarian, Drawer.OWN_DP),
    GUARDIAN(R.id.tab_guardian, R.string.guardian, R.string.guardian_job, false,
            R.drawable.ic_guardian, Drawer.OWN_DP),
    MUSIC(R.id.tab_music, R.string.music, R.string.no_job, false, R.drawable.ic_tab_music, Drawer.LINE_DP),
    CALENDAR(R.id.tab_calendar, R.string.calendar, R.string.no_job, true,
            R.drawable.ic_tab_calendar, Drawer.LINE_DP),
    HEALTH(R.id.tab_health, R.string.health, R.string.no_job, true, R.drawable.ic_tab_heart, Drawer.LINE_DP),
    BUDGET(R.id.tab_budget, R.string.budget, R.string.no_job, true, R.drawable.ic_tab_money, Drawer.LINE_DP),
    NOTEPAD(R.id.tab_notepad, R.string.notepad, R.string.no_job, true, R.drawable.ic_tab_notes, Drawer.LINE_DP);

    /** Our own drawings have empty space round them, so 39 dp of file shows as 28 dp of symbol. */
    private static final int OWN_DP = 39;
    private static final int LINE_DP = 24;

    final int tab;
    /** The tab's name, and the title inside the drawer. */
    final int label;
    /** The line under the title, saying what the drawer is for. */
    final int job;
    /** Which side its tab was on before there was one bar. Only for reading the old saved order. */
    final boolean wasOnRight;
    final int symbol;
    /** How big the symbol's file is drawn. */
    final int symbolDp;

    Drawer(int tab, int label, int job, boolean wasOnRight, int symbol, int symbolDp) {
        this.tab = tab;
        this.label = label;
        this.job = job;
        this.wasOnRight = wasOnRight;
        this.symbol = symbol;
        this.symbolDp = symbolDp;
    }
}
