package app.ownbridge;

/** The drawers, and which side each one lives on. In the order they are stacked. */
enum Drawer {
    PLUM(R.id.tab_plum, R.string.tab_plum, R.string.plum, R.string.plum_job, false),
    ROSE(R.id.tab_rose, R.string.tab_rose, R.string.rose, R.string.rose_job, false),
    LUNA(R.id.tab_luna, R.string.tab_luna, R.string.luna, R.string.luna_job, false),
    MUSIC(R.id.tab_music, R.string.music, R.string.music, R.string.no_job, false),
    CALENDAR(R.id.tab_calendar, R.string.calendar, R.string.calendar, R.string.no_job, true),
    HEALTH(R.id.tab_health, R.string.health, R.string.health, R.string.no_job, true),
    BUDGET(R.id.tab_budget, R.string.budget, R.string.budget, R.string.no_job, true),
    NOTEPAD(R.id.tab_notepad, R.string.notepad, R.string.notepad, R.string.no_job, true);

    final int tab;
    /** What the tab says: the job. */
    final int tabLabel;
    /** The name shown inside the drawer. */
    final int name;
    final int job;
    final boolean onRight;

    Drawer(int tab, int tabLabel, int name, int job, boolean onRight) {
        this.tab = tab;
        this.tabLabel = tabLabel;
        this.name = name;
        this.job = job;
        this.onRight = onRight;
    }
}
