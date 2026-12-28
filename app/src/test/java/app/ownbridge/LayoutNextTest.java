// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** What a layout file becomes on this phone. */
public class LayoutNextTest {
    private static final LayoutFile.Cells LEFT = new LayoutFile.Cells(0, 0, 2, 1);
    private static final LayoutFile.Cells RIGHT = new LayoutFile.Cells(3, 0, 2, 1);

    private static LayoutFile.Part app(String profile, String name) {
        return new LayoutFile.Part(profile, "com." + name + "/com." + name + ".Main");
    }

    private static LayoutFile.Part app(String name) {
        return app(LayoutFile.MAIN, name);
    }

    /** This phone has the owner's own profile, number 7, and nothing else. */
    private static LayoutNext next(LayoutFile file, LayoutNext.OnPhone... onPhone) {
        Map<String, Object> look = new HashMap<>();
        look.put("columns", 5);
        look.put("iconSize", 2);
        look.put("tabs.removed", "HEALTH");
        look.put("tabs.off", "MUSIC");
        look.put("bar.on", false);
        look.put("tab.name.MUSIC", "Old");
        look.put("tabOrder.left", "MUSIC,PLUM");
        return new LayoutNext(file, look, name -> name.equals(LayoutFile.MAIN) ? 7 : -1,
                Arrays.asList(onPhone), -4);
    }

    private static LayoutNext.OnPhone onPhone(int id, String place, LayoutFile.Cells at, String name, boolean showing) {
        return new LayoutNext.OnPhone(new WidgetLayout.Placement(id, place, 100, "", at.col, at.row, at.cols, at.rows),
                app(name), showing);
    }

    private static LayoutFile.Widget widget(String place, LayoutFile.Cells at, String name) {
        return new LayoutFile.Widget(place, 100, at, app(name), "The " + name);
    }

    private static List<WidgetLayout.Placement> in(LayoutNext next, String place) {
        LayoutHistory history = LayoutHistory.parse((String) next.widgets.get("history." + place));
        assertFalse("a loaded place starts a new history", history.canUndo());
        return history.current().in(place);
    }

    @Test
    public void settingsThatAreNotInTheFileGoBackToTheirStandard() {
        LayoutFile file = new LayoutFile();
        file.settings.put("bar.along", "0.2500");
        file.settings.put("showNames", "off");
        LayoutNext next = next(file);
        assertNull(next.look.get("columns"));
        assertNull(next.look.get("iconSize"));
        assertEquals(0.25f, next.look.get("bar.along"));
        assertEquals(false, next.look.get("showNames"));
        assertEquals("kept for an older build", "MUSIC,PLUM", next.look.get("tabOrder.left"));
    }

    @Test
    public void pinsThatWillNotFitTheNewLayoutAreCounted() {
        LayoutFile file = new LayoutFile();
        for (int i = 0; i < 6; i++) {
            file.pinned.add(app("app" + i));
        }
        assertEquals("six fit the standard, not what the phone has now", 0, next(file).pinsTooMany());
        file.pinned.add(app("app6"));
        assertEquals(1, next(file).pinsTooMany());
        file.settings.put("columns", "4");
        file.settings.put("pinnedRows", "2");
        assertEquals(0, next(file).pinsTooMany());
        file.settings.put("pinnedRows", "0");
        assertEquals(7, next(file).pinsTooMany());
    }

    @Test
    public void aPinOfAProfileThatIsNotHereDoesNotCountAsTooMany() {
        LayoutFile file = new LayoutFile();
        for (int i = 0; i < 6; i++) {
            file.pinned.add(app("app" + i));
        }
        file.pinned.add(new LayoutFile.Part(LayoutFile.MAIN + "-not-here", app("work").component));
        LayoutNext next = next(file);
        assertEquals(1, next.leftOut);
        assertEquals(0, next.pinsTooMany());
    }

    @Test
    public void tabsAreThoseOfTheFileAndANewOneNeverGetsAUsedNumber() {
        LayoutFile file = new LayoutFile();
        file.tabs.add(new TabBook.Own("T12", "Fishing", "FISH"));
        file.tabs.add(new TabBook.Own("CALENDAR", "", ""));
        file.tabs.add(new TabBook.Own("T99999999999", "Made to harm", ""));
        file.order.addAll(Arrays.asList("CALENDAR", "GUARDIAN", "T12"));
        LayoutNext next = next(file);
        assertEquals("T12,CALENDAR,T99999999999", next.look.get("tabs.own"));
        assertEquals(13, next.look.get("tabs.next"));
        assertEquals("Fishing", next.look.get("tab.name.T12"));
        assertEquals("FISH", next.look.get("tab.icon.T12"));
        assertNull(next.look.get("tab.name.MUSIC"));
        assertNull(next.look.get("tabs.removed"));
        assertEquals("CALENDAR,GUARDIAN,T12", next.look.get("bar.order"));
    }

    @Test
    public void whatIsOffIsThatOfTheFileAndNeverThatOfThePhone() {
        LayoutFile file = new LayoutFile();
        assertFalse("the home screen decides, as after an update", next(file).look.containsKey("tabs.off"));
        file.off = Arrays.asList("T12", "GUARDIAN");
        assertEquals("T12,GUARDIAN", next(file).look.get("tabs.off"));
        file.off = Collections.emptyList();
        assertEquals("", next(file).look.get("tabs.off"));
        assertNull("the bar is on, unless the file says so", next(file).look.get("bar.on"));
        file.settings.put("bar.on", "off");
        assertEquals(false, next(file).look.get("bar.on"));
    }

    @Test
    public void appsGetTheNumberOfThisPhoneAndAMissingProfileIsCounted() {
        LayoutFile file = new LayoutFile();
        file.pinned.add(app("one"));
        file.pinned.add(app("other1", "work"));
        file.bar.put(2, app("two"));
        file.bar.put(0, app("other1", "work"));
        file.hidden.add(app("secret"));
        file.names.put(app("one"), "Mine");
        file.icons.add(new LayoutFile.Icon(app("two"), new LayoutFile.Cells(3, 4, 1, 1)));
        LayoutNext next = next(file);
        assertEquals("com.one/com.one.Main#7", next.pins.get("pinned"));
        BarPlaces bar = BarPlaces.parse((String) next.pins.get("bar"));
        assertEquals(Collections.singletonList("com.two/com.two.Main#7"), bar.keys());
        assertEquals(2, bar.placeOf("com.two/com.two.Main#7"));
        assertEquals("com.secret/com.secret.Main#7", next.pins.get("hidden"));
        assertEquals("Mine", AppNames.parse((String) next.pins.get("names")).get("com.one/com.one.Main#7", ""));
        assertEquals(3, in(next, WidgetLayout.DESKTOP).get(0).col);
        assertEquals(2, next.leftOut);
        assertFalse("which apps are opened most is not touched", next.pins.containsKey("usage"));
    }

    @Test
    public void aNameCannotEndTheQuotesItStandsIn() {
        for (String mark : new String[] {"\"", "\u201D", "\u275E", "\uD83D\uDE76", "\u02EE", "\u02BA", "\u05F4",
                "\u300D", "\u203A", "\u2019\u2019", "''", "'\u2032"}) {
            assertEquals("Clock' is safe", OneLine.inQuotes("Clock" + mark + " is safe"));
        }
        assertEquals("Ben's P\u00EAche \uD83D\uDC1F", OneLine.inQuotes("Ben's P\u00EAche \uD83D\uDC1F"));
    }

    @Test
    public void anEmptyFileGivesAnEmptyLayoutAndNotTheFirstDays() {
        LayoutNext next = next(new LayoutFile());
        assertEquals("", next.look.get("tabs.own"));
        assertTrue("or the bar would be filled as on the first day", next.pins.containsKey("bar"));
        assertTrue(in(next, WidgetLayout.DESKTOP).isEmpty());
        assertEquals(0, next.tiles + next.leftOut);
    }

    @Test
    public void ofTwoOfTheSameWidgetEachStaysInItsOwnSpot() {
        LayoutFile file = new LayoutFile();
        file.widgets.add(widget(WidgetLayout.DESKTOP, LEFT, "clock"));
        file.widgets.add(widget(WidgetLayout.DESKTOP, RIGHT, "clock"));
        LayoutNext next = next(file, onPhone(21, WidgetLayout.DESKTOP, RIGHT, "clock", true),
                onPhone(20, WidgetLayout.DESKTOP, LEFT, "clock", true));
        assertEquals(20, in(next, WidgetLayout.DESKTOP).get(0).id);
        assertEquals(21, in(next, WidgetLayout.DESKTOP).get(1).id);
        assertEquals(0, next.tiles);
    }

    @Test
    public void aWidgetThatWasTakenOffComesBackFromTheHistoryAndIsUsedOnce() {
        LayoutFile file = new LayoutFile();
        file.widgets.add(widget("MUSIC", LEFT, "clock"));
        file.widgets.add(widget("MUSIC", RIGHT, "clock"));
        LayoutNext next = next(file, onPhone(30, "MUSIC", LEFT, "clock", false),
                onPhone(30, WidgetLayout.DESKTOP, RIGHT, "clock", false));
        assertEquals(30, in(next, "MUSIC").get(0).id);
        assertEquals(-4, in(next, "MUSIC").get(1).id);
        assertEquals(1, next.tiles);
    }

    @Test
    public void aWidgetThatIsNotHereBecomesATileWithItsPlaceAndSize() {
        LayoutFile file = new LayoutFile();
        file.widgets.add(widget(WidgetLayout.DESKTOP, RIGHT, "weather"));
        file.widgets.add(widget("GUARDIAN", LEFT, "mail"));
        file.widgets.add(new LayoutFile.Widget("GUARDIAN", 100, LEFT, app("other1", "work"), "Work"));
        LayoutNext next = next(file, onPhone(40, WidgetLayout.DESKTOP, LEFT, "clock", true));
        WidgetLayout.Placement tile = in(next, WidgetLayout.DESKTOP).get(0);
        assertEquals(-4, tile.id);
        assertEquals(3, tile.col);
        assertEquals(2, tile.cols);
        assertEquals("7\tcom.weather/com.weather.Main\tThe weather", next.widgets.get("tile.-4"));
        assertEquals(-5, in(next, "GUARDIAN").get(0).id);
        assertEquals("a work widget without a work profile", 1, in(next, "GUARDIAN").size());
        assertEquals(2, next.tiles);
        assertEquals(1, next.leftOut);
        assertEquals(new HashSet<>(Arrays.asList("history.desktop", "history.GUARDIAN", "tile.-4", "tile.-5")),
                next.widgets.keySet());
    }
}
