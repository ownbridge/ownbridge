// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashMap;
import java.util.Map;

/** How the owner likes the home screen to look. */
final class LookStore {
    /** The entries of the menu that a long press on an app opens, which can each be switched off. */
    static final String MENU_HIDE = "hide";
    static final String MENU_STORE = "store";
    static final String MENU_UNINSTALL = "uninstall";

    static final int DARK = 0;
    static final int LIGHT = 1;
    static final int FOLLOW_PHONE = 2;
    /** Dark at night and light by day, with the times the owner chose. */
    static final int BY_TIME = 3;
    static final int DEFAULT_DAY_STARTS = 7 * 60;
    static final int DEFAULT_NIGHT_STARTS = 19 * 60;

    static final int STANDARD_COLUMNS = 6;
    private static final int MIDDLE = 1;
    /** Where the bar starts: on the right, a little below the middle. */
    private static final float FIRST_ALONG = 0.6f;
    private static final int FIRST_BAR_SEE_THROUGH = 32;
    static final String BAR_ORDER = "bar.order";
    static final String ICON_PERCENT = "iconPercent";
    /** One of three sizes, as the first builds saved it. */
    static final String OLD_ICON_SIZE = "iconSize";

    private final SharedPreferences saved;

    LookStore(Context context) {
        saved = context.getSharedPreferences("look", Context.MODE_PRIVATE);
    }

    /**
     * What the owner set, as text, for a layout file. What was never set is left out, so it follows
     * the standard of the phone it is loaded on.
     */
    Map<String, String> forFile() {
        Map<String, ?> all = saved.getAll();
        Map<String, String> found = new LinkedHashMap<>();
        for (Map.Entry<String, LookSettings.Rule> each : LookSettings.ALL.entrySet()) {
            Object value = all.get(each.getKey());
            if (each.getKey().equals(ICON_PERCENT) && all.containsKey(OLD_ICON_SIZE)) {
                value = iconPercent(); // The first builds saved it as one of three sizes.
            }
            String text = value == null ? null : each.getValue().write(value);
            if (text != null) {
                found.put(each.getKey(), text);
            }
        }
        return found;
    }

    // ---- Icon size -----------------------------------------------------------------------

    /**
     * Icon size on the desktop, as a percentage of the standard size. The first builds kept
     * three choices instead, which are read as the nearest percentage until a new one is saved.
     */
    int iconPercent() {
        if (saved.contains(ICON_PERCENT)) {
            return IconSize.clamp(saved.getInt(ICON_PERCENT, IconSize.STANDARD_PERCENT));
        }
        return IconSize.fromOldChoice(saved.getInt(OLD_ICON_SIZE, MIDDLE));
    }

    void setIconPercent(int percent) {
        saved.edit().putInt(ICON_PERCENT, IconSize.clamp(percent)).apply();
    }

    /** Whether the full list of apps uses the desktop's icon size. */
    boolean drawerMatchesDesktopIcons() {
        return saved.getBoolean("drawerSameIcons", true);
    }

    void setDrawerMatchesDesktopIcons(boolean same) {
        saved.edit().putBoolean("drawerSameIcons", same).apply();
    }

    /** Icon size in the full list of apps. */
    int drawerIconPercent() {
        if (drawerMatchesDesktopIcons()) {
            return iconPercent();
        }
        return IconSize.clamp(saved.getInt("drawerIconPercent", iconPercent()));
    }

    void setDrawerIconPercent(int percent) {
        saved.edit().putInt("drawerIconPercent", IconSize.clamp(percent)).apply();
    }

    /** Whether the bottom bar uses the desktop's icon size. */
    boolean barMatchesDesktopIcons() {
        return saved.getBoolean("barSameIcons", true);
    }

    void setBarMatchesDesktopIcons(boolean same) {
        saved.edit().putBoolean("barSameIcons", same).apply();
    }

    /** Icon size in the bottom bar. */
    int barIconPercent() {
        if (barMatchesDesktopIcons()) {
            return iconPercent();
        }
        return IconSize.clamp(saved.getInt("barIconPercent", iconPercent()));
    }

    void setBarIconPercent(int percent) {
        saved.edit().putInt("barIconPercent", IconSize.clamp(percent)).apply();
    }

    // ---- Grid ----------------------------------------------------------------------------

    /** Apps in one row of the desktop's most used and pinned apps. */
    int columns() {
        return GridPlan.clampColumns(saved.getInt("columns", STANDARD_COLUMNS));
    }

    void setColumns(int columns) {
        saved.edit().putInt("columns", GridPlan.clampColumns(columns)).apply();
    }

    /** Apps in one row of the desktop grid: one fewer than the lists, see {@link GridPlan}. */
    int desktopColumns() {
        return GridPlan.desktopColumns(columns());
    }

    /** Whether the full list of apps has as many apps in a row as the lists above it. */
    boolean drawerMatchesDesktopColumns() {
        return saved.getBoolean("drawerSameColumns", true);
    }

    void setDrawerMatchesDesktopColumns(boolean same) {
        saved.edit().putBoolean("drawerSameColumns", same).apply();
    }

    /** Apps in one row of the full list. */
    int drawerColumns() {
        if (drawerMatchesDesktopColumns()) {
            return columns();
        }
        return GridPlan.clampColumns(saved.getInt("drawerColumns", columns()));
    }

    void setDrawerColumns(int columns) {
        saved.edit().putInt("drawerColumns", GridPlan.clampColumns(columns)).apply();
    }

    int pinnedRows() {
        return GridPlan.clampRows(saved.getInt("pinnedRows", GridPlan.STANDARD_ROWS));
    }

    void setPinnedRows(int rows) {
        saved.edit().putInt("pinnedRows", GridPlan.clampRows(rows)).apply();
    }

    int mostUsedRows() {
        return GridPlan.clampRows(saved.getInt("mostUsedRows", GridPlan.STANDARD_ROWS));
    }

    void setMostUsedRows(int rows) {
        saved.edit().putInt("mostUsedRows", GridPlan.clampRows(rows)).apply();
    }

    /** The most apps that can be pinned. Home drops the pins that no longer fit once the owner is back there. */
    int pinnedCapacity() {
        return GridPlan.capacity(pinnedRows(), columns());
    }

    int mostUsedCapacity() {
        return GridPlan.capacity(mostUsedRows(), columns());
    }

    // ---- The rest ------------------------------------------------------------------------

    int theme() {
        int chosen = saved.getInt("theme", DARK);
        return chosen < DARK || chosen > BY_TIME ? DARK : chosen; // Damaged or from a later build.
    }

    void setTheme(int theme) {
        saved.edit().putInt("theme", theme).apply();
    }

    /** When day starts for the "By time of day" look, in minutes since midnight. */
    int dayStarts() {
        return clampMinute(saved.getInt("dayStarts", DEFAULT_DAY_STARTS), DEFAULT_DAY_STARTS);
    }

    void setDayStarts(int minute) {
        saved.edit().putInt("dayStarts", clampMinute(minute, DEFAULT_DAY_STARTS)).apply();
    }

    /** When night starts for the "By time of day" look, in minutes since midnight. */
    int nightStarts() {
        return clampMinute(saved.getInt("nightStarts", DEFAULT_NIGHT_STARTS), DEFAULT_NIGHT_STARTS);
    }

    void setNightStarts(int minute) {
        saved.edit().putInt("nightStarts", clampMinute(minute, DEFAULT_NIGHT_STARTS)).apply();
    }

    private static int clampMinute(int minute, int unset) {
        return minute < 0 || minute >= DayNight.MINUTES_IN_DAY ? unset : minute;
    }

    /**
     * The look to show at this minute of the day: {@link #DARK}, {@link #LIGHT} or
     * {@link #FOLLOW_PHONE}. "By time of day" is worked out here, so everything else only ever
     * sees one of the three.
     */
    int look(int minuteOfDay) {
        int chosen = theme();
        if (chosen != BY_TIME) {
            return chosen;
        }
        return DayNight.isNight(minuteOfDay, dayStarts(), nightStarts()) ? DARK : LIGHT;
    }

    /** The same, for this moment on the phone's clock. */
    int lookNow() {
        return look(minuteOfDayNow());
    }

    static int minuteOfDayNow() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        return now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE);
    }

    // ---- The floating bar ------------------------------------------------------------------

    /** The edge the bar is on. */
    BarPlan.Edge barEdge() {
        return BarPlan.Edge.named(saved.getString("bar.edge", ""));
    }

    /** Where along its edge the bar is: 0 is as far up or left as it goes, 1 is the other end. */
    float barAlong() {
        return BarPlan.clampShare(saved.getFloat("bar.along", FIRST_ALONG));
    }

    void setBarPlace(BarPlan.Edge edge, float along) {
        saved.edit().putString("bar.edge", edge.name())
                .putFloat("bar.along", BarPlan.clampShare(along)).apply();
    }

    /** The order of the tabs as {@link BarOrder} reads it, or empty until one is moved. */
    String barOrder() {
        return saved.getString(BAR_ORDER, "");
    }

    void setBarOrder(String order) {
        saved.edit().putString(BAR_ORDER, order).apply();
    }

    /** Whether the floating bar is there at all. */
    boolean barIsOn() {
        return saved.getBoolean("bar.on", true);
    }

    void setBarIsOn(boolean on) {
        saved.edit().putBoolean("bar.on", on).apply();
    }

    /** Whether the bar has Google's width instead of the slim one. */
    boolean barIsWide() {
        return saved.getBoolean("bar.wide", false);
    }

    void setBarIsWide(boolean wide) {
        saved.edit().putBoolean("bar.wide", wide).apply();
    }

    /** How see-through the bar is when not in use, in percent, never past the floor. */
    int barSeeThrough() {
        return SeeThrough.clamp(saved.getInt("bar.seeThrough", FIRST_BAR_SEE_THROUGH));
    }

    void setBarSeeThrough(int percent) {
        saved.edit().putInt("bar.seeThrough", SeeThrough.clamp(percent)).apply();
    }

    /**
     * The order of the tabs down one side, from before there was one bar. Only read, for the first
     * start with the bar. This and the old drawer widths ("drawerWidth." and a drawer) stay saved as
     * they are, so that an owner who goes back to an older build finds the old layout.
     */
    String tabOrder(boolean onRight) {
        return saved.getString(onRight ? "tabOrder.right" : "tabOrder.left", "");
    }

    /** How see-through the app panel (pinned and all apps) is, in percent, never past the floor. */
    int panelSeeThrough() {
        return SeeThrough.clamp(saved.getInt("panelSeeThrough", 0));
    }

    void setPanelSeeThrough(int percent) {
        saved.edit().putInt("panelSeeThrough", SeeThrough.clamp(percent)).apply();
    }

    /** How see-through the drawers behind the tabs are, in percent, never past the floor. */
    int tabDrawerSeeThrough() {
        return SeeThrough.clamp(saved.getInt("tabDrawerSeeThrough", 0));
    }

    void setTabDrawerSeeThrough(int percent) {
        saved.edit().putInt("tabDrawerSeeThrough", SeeThrough.clamp(percent)).apply();
    }

    boolean openKeyboard() {
        return saved.getBoolean("openKeyboard", false);
    }

    void setOpenKeyboard(boolean open) {
        saved.edit().putBoolean("openKeyboard", open).apply();
    }

    boolean showNames() {
        return saved.getBoolean("showNames", true);
    }

    void setShowNames(boolean show) {
        saved.edit().putBoolean("showNames", show).apply();
    }

    /** Whether desktop icons show names. Until chosen separately it follows the lists. */
    boolean desktopShowNames() {
        return saved.getBoolean("desktopNames", showNames());
    }

    void setDesktopShowNames(boolean show) {
        saved.edit().putBoolean("desktopNames", show).apply();
    }

    /** Whether the menu of a long press on an app offers this entry. All are on to begin with. */
    boolean menuEntry(String entry) {
        return saved.getBoolean("menu." + entry, true);
    }

    void setMenuEntry(String entry, boolean on) {
        saved.edit().putBoolean("menu." + entry, on).apply();
    }
}
