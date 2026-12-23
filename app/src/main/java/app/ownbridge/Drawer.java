// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * The drawers, and which side each one lives on. In the order they are stacked.
 *
 * <p>The constant's name is what the phone saves (see {@link DrawerIds}), so renaming a constant
 * needs a migration for what is already stored, with a test.
 */
enum Drawer {
    ASSISTANT(R.id.tab_assistant, R.string.assistant, R.string.assistant_job, false, R.drawable.ic_assistant),
    LIBRARIAN(R.id.tab_librarian, R.string.librarian, R.string.librarian_job, false, R.drawable.ic_librarian),
    GUARDIAN(R.id.tab_guardian, R.string.guardian, R.string.guardian_job, false, R.drawable.ic_guardian),
    MUSIC(R.id.tab_music, R.string.music, R.string.no_job, false),
    CALENDAR(R.id.tab_calendar, R.string.calendar, R.string.no_job, true),
    HEALTH(R.id.tab_health, R.string.health, R.string.no_job, true),
    BUDGET(R.id.tab_budget, R.string.budget, R.string.no_job, true),
    NOTEPAD(R.id.tab_notepad, R.string.notepad, R.string.no_job, true);

    final int tab;
    /** What the tab says, and the title inside the drawer. */
    final int label;
    /** The line under the title, saying what the drawer is for. */
    final int job;
    final boolean onRight;
    /** The drawing on the tab, or 0 for none. */
    final int symbol;

    Drawer(int tab, int label, int job, boolean onRight) {
        this(tab, label, job, onRight, 0);
    }

    Drawer(int tab, int label, int job, boolean onRight, int symbol) {
        this.tab = tab;
        this.label = label;
        this.job = job;
        this.onRight = onRight;
        this.symbol = symbol;
    }
}
