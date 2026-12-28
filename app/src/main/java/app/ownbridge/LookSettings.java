// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The settings that go in a layout file, by the name the phone saves them under, and what each may
 * be. A name that is not here is never written to a file and never taken from one.
 *
 * <p>A new setting in {@link LookStore} belongs here too, or in the list of what stays behind in
 * {@code LayoutSaveTest}, which fails until it is in one of them. Plain Java, tested on a computer.
 */
final class LookSettings {
    /** What one setting may be. */
    static final class Rule {
        private final Class<?> type;
        private final float least;
        private final float most;
        /** Whether the phone shows a saved number past the limits as the nearest one inside them. */
        private final boolean clamps;

        private Rule(Class<?> type, float least, float most, boolean clamps) {
            this.clamps = clamps;
            this.type = type;
            this.least = least;
            this.most = most;
        }

        /** The value this text stands for, or null if this setting cannot be that. */
        Object read(String text) {
            if (type == Boolean.class) {
                return text.equals("on") ? Boolean.TRUE : text.equals("off") ? Boolean.FALSE : null;
            }
            if (type == BarPlan.Edge.class) {
                for (BarPlan.Edge each : BarPlan.Edge.values()) {
                    if (each.name().equals(text)) {
                        return text;
                    }
                }
                return null;
            }
            if (!text.matches("[0-9]{1,6}(\\.[0-9]{1,9})?") || type == Integer.class && text.contains(".")) {
                return null; // Also what Java would read as a number, such as NaN or 1e9.
            }
            float number = Float.parseFloat(text);
            if (number < least || number > most) {
                return null;
            }
            return type == Integer.class ? (Object) Integer.parseInt(text) : (Object) number;
        }

        /** The text for a saved value, or null if it is not one this setting can be. */
        String write(Object saved) {
            String text;
            if (saved instanceof Boolean) {
                text = (Boolean) saved ? "on" : "off";
            } else if (saved instanceof Float) {
                text = String.format(java.util.Locale.ROOT, "%.4f", (Float) saved);
            } else if (saved instanceof Integer && clamps) {
                text = String.valueOf((int) Math.max(least, Math.min(most, (Integer) saved)));
            } else {
                text = String.valueOf(saved);
            }
            return read(text) == null ? null : text;
        }
    }

    static final Map<String, Rule> ALL = all();

    private LookSettings() {
    }

    private static Map<String, Rule> all() {
        Map<String, Rule> all = new LinkedHashMap<>();
        // Past their limits these three show as the standard, so then they are left out.
        all.put("theme", new Rule(Integer.class, LookStore.DARK, LookStore.BY_TIME, false));
        all.put("dayStarts", new Rule(Integer.class, 0, DayNight.MINUTES_IN_DAY - 1, false));
        all.put("nightStarts", new Rule(Integer.class, 0, DayNight.MINUTES_IN_DAY - 1, false));
        number(all, LookStore.ICON_PERCENT, IconSize.MIN_PERCENT, IconSize.MAX_PERCENT);
        number(all, "drawerIconPercent", IconSize.MIN_PERCENT, IconSize.MAX_PERCENT);
        number(all, "barIconPercent", IconSize.MIN_PERCENT, IconSize.MAX_PERCENT);
        number(all, "columns", GridPlan.MIN_COLUMNS, GridPlan.MAX_COLUMNS);
        number(all, "drawerColumns", GridPlan.MIN_COLUMNS, GridPlan.MAX_COLUMNS);
        number(all, "pinnedRows", GridPlan.MIN_ROWS, GridPlan.MAX_ROWS);
        number(all, "mostUsedRows", GridPlan.MIN_ROWS, GridPlan.MAX_ROWS);
        number(all, "panelSeeThrough", SeeThrough.MIN_PERCENT, SeeThrough.MAX_PERCENT);
        number(all, "tabDrawerSeeThrough", SeeThrough.MIN_PERCENT, SeeThrough.MAX_PERCENT);
        number(all, "bar.seeThrough", SeeThrough.MIN_PERCENT, SeeThrough.MAX_PERCENT);
        all.put("bar.along", new Rule(Float.class, 0, 1, false));
        all.put("bar.edge", new Rule(BarPlan.Edge.class, 0, 0, false));
        for (String each : new String[] {"bar.on", "bar.wide", "drawerSameIcons", "barSameIcons",
                "drawerSameColumns", "openKeyboard", "showNames", "desktopNames",
                "menu." + LookStore.MENU_HIDE, "menu." + LookStore.MENU_STORE,
                "menu." + LookStore.MENU_UNINSTALL}) {
            all.put(each, new Rule(Boolean.class, 0, 0, false));
        }
        return Collections.unmodifiableMap(all);
    }

    private static void number(Map<String, Rule> all, String name, int least, int most) {
        all.put(name, new Rule(Integer.class, least, most, true));
    }
}
