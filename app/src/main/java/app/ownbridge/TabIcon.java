// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

/**
 * The line-drawn icons an owner can choose from for a tab. The constant's name is what the phone
 * saves, so a constant is never renamed or taken out.
 */
enum TabIcon {
    MUSIC(R.drawable.ic_tab_music, R.string.music),
    CALENDAR(R.drawable.ic_tab_calendar, R.string.calendar),
    HEART(R.drawable.ic_tab_heart, R.string.icon_heart),
    MONEY(R.drawable.ic_tab_money, R.string.icon_money),
    NOTES(R.drawable.ic_tab_notes, R.string.icon_notes),
    PHOTOS(R.drawable.ic_tab_photos, R.string.icon_photos),
    TRAVEL(R.drawable.ic_tab_travel, R.string.icon_travel),
    HOME(R.drawable.ic_tab_home, R.string.icon_home),
    SHOPPING(R.drawable.ic_tab_shopping, R.string.icon_shopping),
    SPORT(R.drawable.ic_tab_sport, R.string.icon_sport),
    BOOKS(R.drawable.ic_tab_books, R.string.icon_books),
    CYCLING(R.drawable.ic_tab_cycling, R.string.icon_cycling),
    WORK(R.drawable.ic_tab_work, R.string.icon_work),
    GAMES(R.drawable.ic_tab_games, R.string.icon_games),
    COFFEE(R.drawable.ic_tab_coffee, R.string.icon_coffee),
    GARDEN(R.drawable.ic_tab_garden, R.string.icon_garden),
    FISH(R.drawable.ic_tab_fish, R.string.icon_fish),
    IDEAS(R.drawable.ic_tab_ideas, R.string.icon_ideas),
    REPAIRS(R.drawable.ic_tab_repairs, R.string.icon_repairs),
    FOOD(R.drawable.ic_tab_food, R.string.icon_food);

    final int symbol;
    /** What it shows, for a screen reader, and as the name of a tab that was given none. */
    final int label;

    TabIcon(int symbol, int label) {
        this.symbol = symbol;
        this.label = label;
    }

    /** The icon saved under this name, or null for none, damage, or one from a later build. */
    static TabIcon named(String saved) {
        for (TabIcon each : values()) {
            if (each.name().equals(saved)) {
                return each;
            }
        }
        return null;
    }
}
