// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.SizeF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Other apps' widgets, shown in the drawers and on the desktop, with a version history of where
 * they are (and, on the desktop, of the app icons placed there too). OwnBridge is the widget host: Android runs the widgets, we give them room on screen.
 *
 * Each place (a drawer, or the desktop) has its own version history, so undoing in one tab leaves
 * the others alone, but for a widget that was moved between them. A history keeps the layout only (which widget, where, how tall), not what a
 * widget shows. A widget taken off stays alive in Android until its last version falls out of the
 * history, so undo brings it back as it was, settings and all. A widget carried from the desktop into
 * a drawer is in two histories, and {@link OnePlace} keeps those in step.
 *
 * This class keeps the layout and its histories, and draws the widgets of a drawer. The desktop's
 * grid is {@link Desktop}'s business: it asks this class for the frames and the history. Choosing
 * a widget is {@link WidgetPicker}, adding one is {@link WidgetAdder}, and changing one is
 * {@link WidgetEditor}.
 */
final class WidgetDesk {
    /** Android remembers our widgets under this number. It must never change. */
    static final int HOST_ID = 1024;
    private static final int GAP_DP = 8;
    private static final int TILE_CORNER_DP = 20;
    private static final float TILE_ALPHA = 0.8f;

    /** What only the desktop's grid can do or say. */
    interface DesktopSide {
        void resize(WidgetLayout.Placement placed, int cols, int rows);

        /** Whether this widget of the desktop's could be drawn. On a full desktop it waits. */
        boolean hasRoomFor(int id);
    }

    private final Activity home;
    private final DesktopGrid grid;
    private final WidgetStore store;
    private final TabStore tabs;
    private final Runnable changed;
    private final AppWidgetHost host;
    private final AppWidgetManager manager;
    private final WidgetPicker picker;
    private final WidgetAdder adder;
    private final WidgetEditor editor;
    private final float dp;
    /** Widget views already made, so a drawer opening again does not start them from nothing. */
    private final Map<Integer, AppWidgetHostView> views = new HashMap<>();
    /** One history for each place, made when first needed. */
    private final Map<String, LayoutHistory> histories = new HashMap<>();
    private final WidgetReturns returns = new WidgetReturns();
    private final LayoutSwap swap;
    /** The widgets of a layout from before a load, which can still come back by undoing that. */
    private Set<Integer> heldForUndo;
    /** Every widget the phone offers, by profile. Only filled for grey tiles, see {@link #forgetProviders}. */
    private final Map<Long, Map<String, AppWidgetProviderInfo>> providers = new HashMap<>();
    private DesktopSide desktopSide;
    /** The bins shown while a widget is carried. Given later, like the desktop's. */
    private DropBins bins;

    /** The runnable is called after any change to the layout, so the screens can draw it again. */
    WidgetDesk(Activity home, DesktopGrid grid, WidgetStore store, TabStore tabs,
            Runnable changed) {
        this.home = home;
        this.grid = grid;
        this.store = store;
        this.tabs = tabs;
        this.changed = changed;
        host = new AppWidgetHost(home, HOST_ID);
        manager = AppWidgetManager.getInstance(home);
        swap = new LayoutSwap(home);
        heldForUndo = swap.heldIds();
        dp = home.getResources().getDisplayMetrics().density;
        picker = new WidgetPicker(home, manager);
        adder = new WidgetAdder(home, host, manager, store, this::placed);
        editor = new WidgetEditor(home, manager, grid, new WidgetEditor.Actions() {
            @Override
            public void setHeight(WidgetLayout.Placement placed, int heightDp) {
                commit(placed.place, home.getString(R.string.version_resized, nameOf(placed.id)),
                        historyOf(placed.place).current().withHeight(placed.id, heightDp));
            }

            @Override
            public void setCells(WidgetLayout.Placement placed, int cols, int rows) {
                if (desktopSide != null) {
                    desktopSide.resize(placed, cols, rows);
                }
            }

            @Override
            public void remove(WidgetLayout.Placement placed) {
                takeOff(placed);
            }
        });
        splitOldHistory();
        giveBackStrayId();
        giveBackAfterSwap();
    }

    /** The desktop and the drawer of each tab, on the bar or off it. */
    private List<String> livePlaces() {
        List<String> all = new ArrayList<>();
        all.add(WidgetLayout.DESKTOP);
        all.addAll(tabs.allIds());
        return all;
    }

    /**
     * Every place there is: those that are in use, and any other that has something saved, such as
     * the drawer of a removed tab. A place left out here would have its widgets taken for unused.
     */
    private Set<String> places() {
        Set<String> all = new LinkedHashSet<>(livePlaces());
        all.addAll(store.placesWithHistory());
        return all;
    }

    /** The histories of all places, read if they were not yet. */
    private Map<String, LayoutHistory> allHistories() {
        Map<String, LayoutHistory> all = new LinkedHashMap<>();
        for (String place : places()) {
            all.put(place, historyOf(place));
        }
        return all;
    }

    private LayoutHistory historyOf(String place) {
        LayoutHistory found = histories.get(place);
        if (found == null) {
            found = store.history(place);
            histories.put(place, found);
        }
        return found;
    }

    /**
     * The first widget builds kept one history for everything. Each place now keeps its own, which
     * starts from what that place showed. Older versions are let go.
     */
    private void splitOldHistory() {
        LayoutHistory old = store.oldHistory();
        if (old == null) {
            return;
        }
        Set<Integer> kept = new HashSet<>();
        Map<String, LayoutHistory> split = new LinkedHashMap<>();
        for (String place : places()) {
            WidgetLayout mine = WidgetLayout.empty();
            for (WidgetLayout.Placement each : old.current().in(place)) {
                mine = mine.with(each);
                kept.add(each.id);
            }
            LayoutHistory fresh = LayoutHistory.startingWith(mine);
            histories.put(place, fresh);
            split.put(place, fresh);
        }
        kept.addAll(heldForUndo);
        returns.settle(old.allIds(), kept, () -> store.replaceOldHistory(split),
                () -> store.replaceOldHistory(split), this::giveBack);
    }

    /**
     * Takes in widgets that another app asked us to pin, such as a custom Claude widget. They were
     * accepted by {@link PinWidgetActivity}, which cannot reach this screen, so they wait in the
     * store until the home screen is showing.
     */
    void adoptArrived() {
        WidgetLayout arrived = store.arrived();
        List<String> live = livePlaces();
        for (WidgetLayout.Placement each : arrived.all()) {
            if (allHeldIds().contains(each.id)) {
                continue; // Placed already, just before the app was stopped.
            }
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(each.id);
            if (info == null) {
                // Android never attached a widget to this number, so there is nothing to show.
                host.deleteAppWidgetId(each.id);
                continue;
            }
            // The tab may have been removed while the question was still open.
            String place = live.contains(each.place) ? each.place : WidgetLayout.DESKTOP;
            commit(place, home.getString(R.string.version_added,
                    info.loadLabel(home.getPackageManager())), historyOf(place).current()
                    .with(new WidgetLayout.Placement(each.id, place, each.heightDp)));
        }
        // Cleared last: if the app dies above, the next start finds the arrivals still waiting.
        store.clearArrived();
    }

    /** Every widget id any version of any place still holds, also in a layout that can come back. */
    private Set<Integer> allHeldIds() {
        Set<Integer> held = OnePlace.heldIds(allHistories().values());
        held.addAll(heldForUndo);
        return held;
    }

    /** Another layout is in place for good, so some widgets may no longer be of use to anyone. */
    void layoutSettled() {
        heldForUndo = swap.heldIds();
        giveBackAfterSwap();
    }

    private void giveBackAfterSwap() {
        Set<Integer> held = allHeldIds();
        for (int id : swap.lettingGo()) {
            if (!held.contains(id)) {
                giveBack(id);
            }
        }
        swap.letGoIsDone();
    }

    /** Widgets only update while the host listens. */
    void start() {
        host.startListening();
    }

    void stop() {
        host.stopListening();
    }

    /** An id asked for just before the app stopped, and never placed, is of no use to anyone. */
    private void giveBackStrayId() {
        int stray = store.pending();
        if (stray != 0 && !allHeldIds().contains(stray)) {
            host.deleteAppWidgetId(stray);
        }
        store.setPending(0);
    }

    // ---- Drawing -------------------------------------------------------------------------

    /** Puts the widgets of one place into a column, in the order they were added. */
    void fill(LinearLayout column, String place) {
        column.removeAllViews();
        forgetProviders();
        for (WidgetLayout.Placement each : historyOf(place).current().in(place)) {
            column.addView(frameFor(each, column));
        }
    }

    boolean hasWidgets(String place) {
        return !historyOf(place).current().in(place).isEmpty();
    }

    /** A widget in a drawer: the full width, as tall as it was set. */
    private View frameFor(WidgetLayout.Placement placed, LinearLayout column) {
        LongPressFrame frame = newWidgetFrame(placed);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(placed.heightDp * dp));
        size.bottomMargin = Math.round(GAP_DP * dp);
        frame.setLayoutParams(size);
        frame.setOnLongPress(() -> editor.begin(frame, placed, null));
        // After the long press, moving the finger up or down carries the widget to another place.
        frame.setDrag(new ColumnDrag(frame, column, index -> commit(placed.place,
                home.getString(R.string.version_moved, nameOf(placed.id)),
                historyOf(placed.place).current().movedTo(placed.id, index)),
                binFor(placed)));
        editor.attachIfEditing(frame, placed, null);
        return frame;
    }

    /** A frame with the widget in it. Its size, and what a long press does, are up to the caller. */
    LongPressFrame newWidgetFrame(WidgetLayout.Placement placed) {
        LongPressFrame frame = new LongPressFrame(home);
        View content = contentFor(placed.id);
        if (WidgetStore.isTile(placed.id)) {
            frame.setOnTap(() -> frame.post(() -> setUp(placed)));
        }
        ViewGroup oldFrame = (ViewGroup) content.getParent();
        if (oldFrame != null) {
            oldFrame.removeView(content);
        }
        frame.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return frame;
    }

    /** A long press on a desktop widget: it gets its border, for the cells it is drawn in. */
    void beginEditing(LongPressFrame frame, WidgetLayout.Placement placed, DesktopPlan.Cells cells) {
        editor.begin(frame, placed, cells);
    }

    /** Puts the border back on a desktop widget that was being edited when the desktop was redrawn. */
    void keepEditing(LongPressFrame frame, WidgetLayout.Placement placed, DesktopPlan.Cells cells) {
        editor.attachIfEditing(frame, placed, cells);
    }

    int editingId() {
        return editor.editingId();
    }

    void removeEditing() {
        editor.removeEditing();
    }

    void detailsOfEditing() {
        editor.detailsOfEditing();
    }

    void setOnEditingEnded(Runnable action) {
        editor.setOnEnded(action);
    }

    void setDesktopSide(DesktopSide side) {
        desktopSide = side;
    }

    /** The bins are made with the home screen, after this, so they are given later. */
    void useBins(DropBins newBins) {
        bins = newBins;
    }

    /**
     * What a widget carried by a finger meets: the top bin, which takes it off its place. One for
     * each carry, as it knows which widget it is.
     */
    WidgetBin binFor(WidgetLayout.Placement placed) {
        return new WidgetBin(() -> bins, () -> {
            editor.end(); // The border and buttons of the long press go with the widget.
            takeOff(placed);
        });
    }

    /**
     * Takes a widget off its place as a new version of that place, so one undo brings it back.
     * Android keeps the widget alive until its last version falls out of the history.
     */
    private void takeOff(WidgetLayout.Placement placed) {
        views.remove(placed.id);
        commit(placed.place, home.getString(R.string.version_removed, nameOf(placed.id)),
                historyOf(placed.place).current().without(placed.id));
    }

    /** What is on the desktop now, saved cells and all. */
    WidgetLayout desktopLayout() {
        return historyOf(WidgetLayout.DESKTOP).current();
    }

    /** Makes a new version of the desktop. Nothing happens if it is the same as the last one. */
    void commitDesktop(String label, WidgetLayout layout) {
        commit(WidgetLayout.DESKTOP, label, layout);
    }

    /** The name Android gives a widget, for the history. */
    String widgetName(int id) {
        return nameOf(id);
    }

    /** Takes the border off a widget being edited. True if one was. */
    boolean stopEditing() {
        return editor.end();
    }

    /** The widget itself, or a plain note when its app is gone or it cannot be made. */
    private View contentFor(int id) {
        AppWidgetHostView cached = views.get(id);
        if (cached != null) {
            return cached;
        }
        if (WidgetStore.isTile(id)) {
            return tileFor(id);
        }
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info == null) {
            return note(home.getString(R.string.widget_missing));
        }
        try {
            AppWidgetHostView view = host.createView(home, id, info);
            view.addOnLayoutChangeListener((shown, left, top, right, bottom, oldLeft, oldTop,
                    oldRight, oldBottom) -> {
                // A widget that redraws asks for a new layout each time. Only a new size is news.
                boolean sameSize = right - left == oldRight - oldLeft
                        && bottom - top == oldBottom - oldTop;
                if (!sameSize) {
                    tellWidgetItsSize((AppWidgetHostView) shown);
                }
            });
            views.put(id, view);
            return view;
        } catch (RuntimeException broken) {
            // Another app's widget must never take home down with it.
            return note(home.getString(R.string.widget_broken));
        }
    }

    /** A widget draws itself to fit the room it is told it has. */
    private void tellWidgetItsSize(AppWidgetHostView view) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0) {
            return;
        }
        // The empty Bundle is needed: Android 12 copies the options and crashes on null, although
        // its documentation allows it. Found by the virtual phone.
        view.updateAppWidgetSize(new Bundle(), Collections.singletonList(
                new SizeF(view.getWidth() / dp, view.getHeight() / dp)));
    }

    private TextView note(String text) {
        TextView note = new TextView(home);
        note.setText(text);
        note.setTextColor(home.getColor(R.color.hint));
        note.setPadding(Math.round(12 * dp), Math.round(12 * dp), Math.round(12 * dp),
                Math.round(12 * dp));
        return note;
    }

    // ---- Grey tiles, from a layout file ----------------------------------------------------

    /** A tile in the place of a widget that is not on this phone yet. */
    private View tileFor(int id) {
        TextView tile = note(tileWords(id));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(home.getColor(R.color.card));
        shape.setCornerRadius(TILE_CORNER_DP * dp);
        tile.setBackground(shape);
        tile.setAlpha(TILE_ALPHA);
        tile.setGravity(Gravity.CENTER);
        return tile;
    }

    /**
     * What a tile says. A name from the file is only used while the app is not here to say its own, and
     * then between quotes, so that it cannot pass for words of OwnBridge.
     */
    String tileWords(int id) {
        WidgetStore.Tile tile = store.tile(id);
        AppWidgetProviderInfo info = providerOf(tile);
        if (info != null) {
            return home.getString(R.string.tile_set_up, info.loadLabel(home.getPackageManager()));
        }
        return home.getString(R.string.tile_no_app, tile == null || tile.label.isEmpty()
                ? home.getString(R.string.a_widget) : OneLine.inQuotes(tile.label));
    }

    /** The widget that belongs on a tile, or null if its app is not on this phone. */
    private AppWidgetProviderInfo providerOf(WidgetStore.Tile tile) {
        UserHandle user = tile == null ? null
                : home.getSystemService(UserManager.class).getUserForSerialNumber(tile.profile);
        if (user == null) {
            return null;
        }
        return providers.computeIfAbsent(tile.profile, number -> {
            Map<String, AppWidgetProviderInfo> byName = new HashMap<>();
            for (AppWidgetProviderInfo each : manager.getInstalledProvidersForProfile(user)) {
                byName.put(each.provider.flattenToString(), each);
            }
            return byName;
        }).get(tile.component);
    }

    /** The widgets on the phone are listed once for each time a screen is drawn, not for every tile. */
    void forgetProviders() {
        providers.clear();
    }

    /** A tap on a tile: Android asks its questions, and the widget then takes the tile's place. */
    void setUp(WidgetLayout.Placement placed) {
        if (editor.editingId() == placed.id) {
            return; // The tap was on its border or its buttons.
        }
        forgetProviders(); // Its app may have been installed a moment ago.
        AppWidgetProviderInfo info = providerOf(store.tile(placed.id));
        if (info == null) {
            Toast.makeText(home, R.string.tile_app_first, Toast.LENGTH_LONG).show();
        } else {
            adder.add(info, placed.place, placed.id);
        }
    }

    // ---- Changing ------------------------------------------------------------------------

    private String nameOf(int id) {
        AppWidgetProviderInfo info = WidgetStore.isTile(id) ? providerOf(store.tile(id))
                : manager.getAppWidgetInfo(id);
        return info == null ? home.getString(R.string.a_widget)
                : info.loadLabel(home.getPackageManager());
    }

    private void commit(String place, String label, WidgetLayout layout) {
        Set<Integer> before = allHeldIds();
        historyOf(place).commit(label, layout);
        keep(Collections.singleton(place), before);
    }

    /**
     * Saves these places, and gives back to Android what no version of any place holds any more.
     * Looking at every place matters: a widget moved into a drawer is forgotten by the desktop after
     * a while, and is still in the drawer then. The order of the two is {@link WidgetReturns}' business.
     */
    private void keep(Set<String> places, Set<Integer> heldBefore) {
        Map<String, LayoutHistory> toSave = new LinkedHashMap<>();
        for (String place : places) {
            toSave.put(place, historyOf(place));
        }
        returns.settle(heldBefore, allHeldIds(), () -> store.saveHistoriesNow(toSave),
                () -> store.saveHistories(toSave), this::giveBack);
        changed.run();
    }

    private void giveBack(int id) {
        views.remove(id);
        if (WidgetStore.isTile(id)) {
            store.forgetTile(id); // Android never knew it.
        } else {
            host.deleteAppWidgetId(id);
        }
    }

    /** Goes to another version of a place, and keeps every widget in one place only. */
    private void goTo(String place, int version) {
        Set<Integer> before = allHeldIds();
        Set<Integer> onDesktop = desktopLayout().ids();
        Map<BarTab, Set<Integer>> outOfReach = outOfReach();
        OnePlace step = onePlace();
        step.goTo(place, version);
        keep(step.changed(), before);
        outOfReach.forEach((tab, held) -> {
            for (int id : historyOf(tab.id).current().ids()) {
                if (!held.contains(id)) { // Or the owner would only see it vanish.
                    Toast.makeText(home, home.getString(R.string.moved_out_of_reach, nameOf(id), tab.name),
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        if (!place.equals(WidgetLayout.DESKTOP) && desktopSide != null) {
            for (int id : desktopLayout().ids()) {
                if (!onDesktop.contains(id) && !desktopSide.hasRoomFor(id)) {
                    Toast.makeText(home, home.getString(R.string.back_but_no_room, nameOf(id)),
                            Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    /** What is in each tab whose drawer cannot be opened now, because it is off or the whole bar is. */
    private Map<BarTab, Set<Integer>> outOfReach() {
        Set<String> withinReach = new HashSet<>();
        tabs.withinReach().forEach(each -> withinReach.add(each.id));
        Map<BarTab, Set<Integer>> held = new LinkedHashMap<>();
        for (BarTab each : tabs.all()) {
            if (!withinReach.contains(each.id)) {
                held.put(each, new HashSet<>(historyOf(each.id).current().ids()));
            }
        }
        return held;
    }

    private OnePlace onePlace() {
        return new OnePlace(allHistories(), livePlaces(), (id, to) ->
                home.getString(R.string.version_moved_to, nameOf(id), placeName(to)));
    }

    private String placeName(String place) {
        for (BarTab each : tabs.all()) {
            if (each.id.equals(place)) {
                return each.name;
            }
        }
        return home.getString(R.string.pin_desktop);
    }

    // ---- Tabs ----------------------------------------------------------------------------

    /** Carries a desktop widget into a drawer, about as tall as it was. One undo brings it back. */
    void moveToDrawer(WidgetLayout.Placement placed, BarTab tab, int heightDp) {
        editor.end(); // The border and buttons of the long press go with the widget.
        Set<Integer> before = allHeldIds();
        OnePlace step = onePlace();
        step.move(placed.id, tab.id, heightDp);
        keep(step.changed(), before);
    }

    int widgetCount(String place) {
        return historyOf(place).current().in(place).size();
    }

    /** Whether anything was ever saved for this place. */
    boolean knows(String place) {
        return store.hasHistory(place);
    }

    /**
     * A tab is gone for good. Its widgets go back to Android, but for one still used elsewhere. False
     * if that could not be saved, and then it must be tried again.
     */
    boolean forget(String place) {
        Set<Integer> before = allHeldIds();
        histories.remove(place);
        boolean saved = store.forgetHistory(place);
        return returns.settle(before, allHeldIds(), () -> saved, () -> { }, this::giveBack) && saved;
    }

    boolean canUndo(String place) {
        return historyOf(place).canUndo();
    }

    boolean canRedo(String place) {
        return historyOf(place).canRedo();
    }

    String undoLabel(String place) {
        return historyOf(place).undoLabel();
    }

    String redoLabel(String place) {
        return historyOf(place).redoLabel();
    }

    void undo(String place) {
        LayoutHistory history = historyOf(place);
        if (history.canUndo()) {
            goTo(place, history.position() - 1);
        }
    }

    void redo(String place) {
        LayoutHistory history = historyOf(place);
        if (history.canRedo()) {
            goTo(place, history.position() + 1);
        }
    }

    /** Every version of one place, newest first. Tapping one goes straight to it. */
    void showHistory(String place) {
        LayoutHistory history = historyOf(place);
        List<String> labels = history.labels();
        int newest = labels.size() - 1;
        String[] shown = new String[labels.size()];
        for (int i = 0; i < shown.length; i++) {
            shown[i] = labels.get(newest - i);
        }
        new AlertDialog.Builder(home)
                .setTitle(R.string.version_history)
                .setSingleChoiceItems(shown, newest - history.position(), (dialog, which) -> {
                    dialog.dismiss();
                    goTo(place, newest - which);
                })
                .show();
    }

    // ---- Adding --------------------------------------------------------------------------

    /** Lists the widgets on the phone. Choosing one starts the add, in the given place. */
    void pick(String place) {
        picker.show(info -> add(info, place));
    }

    /** Starts adding a widget to a place. Android may ask the owner questions first. */
    void add(AppWidgetProviderInfo info, String place) {
        adder.add(info, place, 0);
    }

    /** Whether a widget is being added or resized. Starting the screen anew would lose that. */
    boolean isBusy() {
        return adder.isAdding() || editingId() != 0;
    }

    /** Passes on the answers to Android's questions. True if the answer was ours. */
    boolean onActivityResult(int request, int result) {
        return adder.onActivityResult(request, result);
    }

    /**
     * A widget is bound and set up: put it in its place as a new version. On the desktop it is as
     * many cells as its smallest size needs, and goes to the first free place that holds it.
     */
    private void placed(int id, AppWidgetProviderInfo info, String place, int tile) {
        String label = home.getString(R.string.version_added, info.loadLabel(home.getPackageManager()));
        WidgetLayout.Placement instead = historyOf(place).current().find(tile);
        if (WidgetStore.isTile(tile) && instead != null) {
            commit(place, label, historyOf(place).current().replacing(instead,
                    new WidgetLayout.Placement(id, place, instead.heightDp, "", instead.col, instead.row,
                            instead.cols, instead.rows)));
            return;
        }
        int height = WidgetLayout.startHeight(Math.round(info.minHeight / dp));
        WidgetLayout.Placement added = new WidgetLayout.Placement(id, place, height);
        if (place.equals(WidgetLayout.DESKTOP) && grid.isMeasured()) {
            int cols = Math.max(1, Math.min(grid.columns(),
                    ceilDiv(Math.round(info.minWidth / dp), grid.cellWidthDp())));
            int rows = Math.max(1, Math.min(grid.rows(),
                    ceilDiv(Math.max(WidgetLayout.START_MIN_DP, Math.round(info.minHeight / dp)),
                            grid.cellHeightDp())));
            added = added.withCells(-1, -1, cols, rows);
        }
        commit(place, label, historyOf(place).current().with(added));
    }

    private static int ceilDiv(int number, int by) {
        return (number + by - 1) / by;
    }
}
