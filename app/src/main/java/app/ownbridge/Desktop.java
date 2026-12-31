// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The desktop: widgets and app icons on a grid of cells, which the owner can move about and resize.
 *
 * The saved layout (kept by {@link WidgetDesk}, with its history) says where things were put. This
 * class works out where they are drawn ({@link DesktopPlan#resolve}), draws them on the
 * {@link DesktopGrid}, and turns what the owner does into a new version of the layout: drop a thing
 * on a cell, make a widget wider or taller, add an icon, take one off.
 *
 * Things the owner has not moved keep their saved place, so a change to the number of apps per
 * row only moves what has to move, and puts it back if the room comes back. Whatever the owner
 * does fixes everything on screen where it is, so later changes never move something that was
 * not touched.
 */
final class Desktop implements WidgetDesk.DesktopSide, PanelCarry.Target {
    private final Activity home;
    private final DesktopGrid grid;
    private final WidgetDesk desk;
    private final LookStore look;
    private final Function<String, AppEntry> findApp;
    private final Consumer<AppEntry> open;
    private final BiFunction<View, AppEntry, PopupWindow> showMenu;
    /** The menu opened by the press on an icon, until the finger lifts or carries the icon off. */
    private PopupWindow iconMenu;
    private final float density;
    /** The buttons beside the widget being edited, or null. */
    private View editBar;
    /** The bins shown while an icon is carried, and the menu that knows how to uninstall. */
    private DropBins bins;
    private PinnedDrop pins;
    private BarDrop bar;
    private AppMenu menu;
    /** The tabs on the floating bar, which a carried widget can be dropped on. Given later. */
    private FloatingBar tabs;
    /** What the screen was last drawn from, see {@link #looksOf}. */
    private String drawn;

    Desktop(Activity home, DesktopGrid grid, WidgetDesk desk, LookStore look,
            Function<String, AppEntry> findApp, Consumer<AppEntry> open,
            BiFunction<View, AppEntry, PopupWindow> showMenu) {
        this.home = home;
        this.grid = grid;
        this.desk = desk;
        this.look = look;
        this.findApp = findApp;
        this.open = open;
        this.showMenu = showMenu;
        density = home.getResources().getDisplayMetrics().density;
        desk.setDesktopSide(this);
        desk.setOnEditingEnded(this::removeBar);
        grid.setOnResized(this::draw);
    }

    /** The bins need the app menu, which is made after the desktop, so they are given later. */
    void useBins(DropBins newBins, AppMenu newMenu) {
        bins = newBins;
        menu = newMenu;
    }

    /** The pinned places, which an icon carried over them can be dropped on. Given later, like the bins. */
    void usePins(PinnedDrop newPins) {
        pins = newPins;
    }

    /** The places of the bottom bar, which an icon carried over them can be dropped on. Given later. */
    void useBar(BarDrop newBar) {
        bar = newBar;
    }

    /** The floating bar, whose tabs take a widget into their drawer. Given later. */
    void useTabs(FloatingBar newTabs) {
        tabs = newTabs;
    }

    /** Told when an icon carry starts (true) and ends (false). Given later. */
    void onCarry(java.util.function.Consumer<Boolean> told) {
        carryState = told;
    }

    private java.util.function.Consumer<Boolean> carryState = on -> { };

    /**
     * The place of the bottom bar the carried app was lifted from, or -1 if it came from a list.
     * Asked while the app is carried. Given later, like the bins.
     */
    void useCarryOrigin(java.util.function.IntSupplier origin) {
        carryOrigin = origin;
    }

    private java.util.function.IntSupplier carryOrigin = () -> -1;
    /** True while the app carried over the screen came off the bottom bar: the top bin removes it from there. */
    private boolean carriedFromBar;

    /** For the tests on the virtual phone. */
    DropBins bins() {
        return bins;
    }

    /**
     * While an app is carried: shows the bins the first time, lights the one the finger is over
     * and says which that is.
     */
    private DropBins.Bin binUnder(AppEntry app, int topLabel, float screenX, float screenY) {
        if (bins == null) {
            return DropBins.Bin.NONE;
        }
        if (!bins.isShown()) {
            bins.show(topLabel, menu.offersUninstall(app));
        }
        DropBins.Bin over = bins.at(screenX, screenY);
        bins.light(over);
        return over;
    }

    private void hideBins() {
        if (bins != null) {
            bins.hide();
        }
    }

    // ---- Drawing -------------------------------------------------------------------------

    /**
     * Draws the desktop again, unless it would look just as it does now. Redrawing makes new views,
     * which would take a widget from under a finger that is still pressing it, so it is only done
     * when something shown has really changed. Does nothing until the grid has its size.
     */
    void draw() {
        draw(false);
    }

    /** Draws everything again, even if nothing seems to have changed: a preview may have drifted. */
    private void forceDraw() {
        draw(true);
    }

    /** A redraw was asked for while a finger held a thing, and waits for the finger to let go. */
    private boolean drawWaits;
    private boolean drawWaitsForced;

    /**
     * True while a finger holds a widget or an icon after a long press. Drawing the desktop again
     * makes new views, which takes the held one from under the finger and ends its carry. Anything
     * that asks for a redraw meanwhile (the app list being read again after an app is updated, for
     * one) waits until the finger lets go.
     */
    private boolean fingerHolds() {
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            if (child instanceof LongPressFrame && ((LongPressFrame) child).isHeld()) {
                return true;
            }
        }
        return false;
    }

    /** The finger let go: a redraw that was asked for meanwhile is done now. */
    private void drawWhatWaited() {
        if (drawWaits) {
            boolean forced = drawWaitsForced;
            drawWaits = false;
            drawWaitsForced = false;
            draw(forced);
        }
    }

    private void draw(boolean force) {
        if (fingerHolds()) {
            drawWaits = true;
            drawWaitsForced |= force;
            return;
        }
        grid.setColumns(look.desktopColumns());
        if (!grid.isMeasured()) {
            return;
        }
        desk.forgetProviders();
        List<DesktopPlan.Slot> slots = slots();
        String looks = looksOf(slots);
        if (!force && looks.equals(drawn)) {
            return;
        }
        drawn = looks;
        grid.removeAllViews();
        for (DesktopPlan.Slot slot : slots) {
            if (slot.cells == null) {
                continue; // No room for it at all: it comes back when there is.
            }
            grid.addView(slot.placement.isApp() ? iconFor(slot) : widgetFor(slot));
        }
        for (DesktopPlan.Slot slot : slots) {
            if (slot.cells != null && !slot.placement.isApp() && slot.placement.id == desk.editingId()) {
                showBar(slot.cells);
            }
        }
    }

    /** Everything that decides what is drawn, as text, so two draws can be compared. */
    private String looksOf(List<DesktopPlan.Slot> slots) {
        StringBuilder text = new StringBuilder()
                .append(grid.getWidth()).append('x').append(grid.getHeight()).append(' ')
                .append(grid.columns()).append(' ').append(look.iconPercent()).append(' ')
                .append(look.desktopShowNames()).append(" editing=").append(desk.editingId());
        for (DesktopPlan.Slot each : slots) {
            WidgetLayout.Placement placed = each.placement;
            text.append(';').append(placed.isApp() ? placed.appKey : String.valueOf(placed.id));
            if (placed.isApp()) {
                text.append(findApp.apply(placed.appKey).label);
            } else if (WidgetStore.isTile(placed.id)) {
                text.append(desk.tileWords(placed.id)); // Changes when its app is installed.
            }
            if (each.cells != null) {
                text.append(',').append(each.cells.col).append(',').append(each.cells.row)
                        .append(',').append(each.cells.cols).append(',').append(each.cells.rows);
            }
        }
        return text.toString();
    }

    /**
     * Remove, Details and Done, in a row just below the widget being edited (above it if it is at
     * the bottom). They sit beside the widget and not on it, so a widget of one cell can have them.
     * Touching anywhere else on the desktop is also Done.
     */
    private void showBar(DesktopPlan.Cells cells) {
        removeBar();
        android.widget.LinearLayout bar = new android.widget.LinearLayout(home);
        bar.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        bar.addView(ResizeOverlay.button(home, R.string.remove_short, desk::removeEditing));
        bar.addView(ResizeOverlay.button(home, R.string.widget_details, desk::detailsOfEditing));
        bar.addView(ResizeOverlay.button(home, R.string.done, desk::stopEditing));
        bar.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int barWidth = bar.getMeasuredWidth();
        int barHeight = bar.getMeasuredHeight();
        int gap = Math.round(4 * density);
        int left = Math.max(0, Math.min(grid.getWidth() - barWidth,
                cells.col * grid.cellWidthPx()));
        int below = grid.topOffsetPx() + (cells.row + cells.rows) * grid.cellHeightPx() + gap;
        int above = grid.topOffsetPx() + cells.row * grid.cellHeightPx() - barHeight - gap;
        int top = below + barHeight <= grid.getHeight() ? below : above >= 0 ? above : gap;
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.leftMargin = left;
        place.topMargin = top;
        bar.setLayoutParams(place);
        bar.setTranslationZ(8 * density);
        grid.addView(bar);
        editBar = bar;
    }

    private void removeBar() {
        if (editBar != null && editBar.getParent() != null) {
            grid.removeView(editBar);
        }
        editBar = null;
    }

    /**
     * Where everything is drawn now. An app that cannot be found (not loaded yet, or removed) is
     * left out and does not hold a place, but stays in the saved layout.
     */
    private List<DesktopPlan.Slot> slots() {
        List<WidgetLayout.Placement> items = new ArrayList<>();
        for (WidgetLayout.Placement each : desk.desktopLayout().in(WidgetLayout.DESKTOP)) {
            if (!each.isApp() || findApp.apply(each.appKey) != null) {
                items.add(each);
            }
        }
        return DesktopPlan.resolve(items, grid.columns(), grid.rows(), grid.cellHeightDp());
    }

    private View widgetFor(DesktopPlan.Slot slot) {
        WidgetLayout.Placement placed = slot.placement;
        DesktopPlan.Cells cells = slot.cells;
        LongPressFrame frame = desk.newWidgetFrame(placed);
        grid.place(frame, cells);
        frame.setOnLongPress(() -> {
            desk.beginEditing(frame, placed, cells);
            showBar(cells);
        });
        WidgetBin binForThis = desk.binFor(placed);
        frame.setDrag(new CarryDrag(frame, grid, cells, new CarryDrag.Drop() {
            @Override
            public void dropped(int col, int row) {
                move(placed, col, row);
            }

            @Override
            public void notCarried() {
                // The border stays, and the buttons on it are the way on.
            }

            /**
             * The top bin shows while the widget is carried, and a drop on it removes the widget. A
             * tab under the finger lights up, and a drop on it moves the widget into its drawer.
             */
            @Override
            public void fingerAt(float screenX, float screenY) {
                boolean onBin = binForThis.fingerAt(screenX, screenY);
                if (tabs != null) {
                    tabs.aimAt(onBin ? null : tabs.tabUnder(screenX, screenY));
                }
            }

            @Override
            public boolean dropInBin(float screenX, float screenY) {
                if (binForThis.dropped(screenX, screenY)) {
                    return true;
                }
                BarTab tab = tabs == null ? null : tabs.tabUnder(screenX, screenY);
                if (tab == null) {
                    return false;
                }
                desk.moveToDrawer(placed, tab, cells.rows * grid.cellHeightDp());
                Toast.makeText(home, home.getString(R.string.moved_to_tab, tab.name),
                        Toast.LENGTH_SHORT).show();
                return true;
            }

            @Override
            public void ended() {
                binForThis.ended();
                if (tabs != null) {
                    tabs.aimAt(null);
                }
                drawWhatWaited();
            }
        }));
        desk.keepEditing(frame, placed, cells);
        return frame;
    }

    private View iconFor(DesktopPlan.Slot slot) {
        WidgetLayout.Placement placed = slot.placement;
        DesktopPlan.Cells cells = slot.cells;
        AppEntry app = findApp.apply(placed.appKey);
        LongPressFrame frame = new LongPressFrame(home);
        View cell = LayoutInflater.from(home).inflate(R.layout.app_cell, frame, false);
        frame.addView(cell, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        grid.place(frame, cells);
        cell.setPadding(0, 0, 0, 0); // The cell is square and already has its own space round it.

        int pixels = IconSize.onDesktop(look.iconPercent(), density, grid.widthOf(cells.cols),
                grid.heightOf(cells.rows), look.desktopShowNames());
        ImageView icon = cell.findViewById(R.id.icon);
        icon.setImageDrawable(app.icon.getConstantState() == null
                ? app.icon : app.icon.getConstantState().newDrawable());
        icon.getLayoutParams().width = pixels;
        icon.getLayoutParams().height = pixels;
        TextView label = cell.findViewById(R.id.label);
        label.setText(app.label);
        label.setVisibility(look.desktopShowNames() ? View.VISIBLE : View.GONE);
        frame.setContentDescription(app.label);

        frame.setOnTap(() -> open.accept(app));
        // The menu opens with the press, so it is clear the press has taken. Carrying the icon off
        // closes it again; lifting the finger leaves it open.
        frame.setOnLongPress(() -> {
            desk.stopEditing();
            iconMenu = showMenu.apply(frame, app);
        });
        frame.setDrag(new CarryDrag(frame, grid, cells, new CarryDrag.Drop() {
            @Override
            public void dropped(int col, int row) {
                move(placed, col, row);
            }

            @Override
            public void notCarried() {
                // The menu is already open.
            }

            @Override
            public void carrying() {
                floatAboveBar(frame, true);
                carryState.accept(true);
                if (iconMenu != null) {
                    iconMenu.dismiss();
                    iconMenu = null;
                }
            }

            @Override
            public void fingerAt(float screenX, float screenY) {
                if (bar != null) {
                    bar.fingerOver(screenX, screenY); // Outlines the place of the bar under the finger.
                }
                if (pins != null && pins.fingerOver(app, screenX, screenY)) {
                    hideBins(); // Over the pinned places, which sit where the corner bin would.
                    return;
                }
                binUnder(app, R.string.remove_from_desktop, screenX, screenY);
            }

            /**
             * The pinned places and the bar take the icon off the desktop (it is moved, not
             * copied). The top bin takes it off too, and the corner bin uninstalls the app.
             */
            @Override
            public boolean dropInBin(float screenX, float screenY) {
                if (pins != null && pins.fingerOverPlaces(screenX, screenY)) {
                    if (pins.fingerDropped(app, screenX, screenY)) {
                        moveOff(app);
                    }
                    return true; // Pinned is full: the icon stays where it was, and the owner was told.
                }
                if (bar != null && bar.fingerDropped(app, screenX, screenY)) {
                    moveOff(app);
                    return true;
                }
                DropBins.Bin in = bins == null ? DropBins.Bin.NONE : bins.at(screenX, screenY);
                if (in == DropBins.Bin.TOP) {
                    remove(app);
                } else if (in == DropBins.Bin.BOTTOM) {
                    menu.uninstall(app);
                }
                return in != DropBins.Bin.NONE;
            }

            @Override
            public void ended() {
                floatAboveBar(frame, false);
                carryState.accept(false);
                hideBins();
                if (bar != null) {
                    bar.carryEnded();
                }
                if (pins != null) {
                    pins.carryEnded();
                }
                drawWhatWaited();
            }
        }));
        return frame;
    }

    private final List<ViewGroup> unclipped = new ArrayList<>();
    private View raised;

    /**
     * While an icon is carried it must stay in view over the bottom bar, which is a later sibling
     * of the desktop and would draw over it. So the desktop's own box is lifted above the bar and
     * nothing between the icon and it is allowed to cut the icon off. Put back when the carry ends.
     */
    private void floatAboveBar(View thing, boolean on) {
        if (!on) {
            if (raised != null) {
                raised.setTranslationZ(0);
                raised = null;
            }
            for (ViewGroup group : unclipped) {
                group.setClipChildren(true);
            }
            unclipped.clear();
            return;
        }
        View child = thing;
        while (child.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) child.getParent();
            if (parent.getClipChildren()) {
                parent.setClipChildren(false);
                unclipped.add(parent);
            }
            if (parent.getId() == R.id.root) {
                raised = child;
                child.setTranslationZ(24 * child.getResources().getDisplayMetrics().density);
                return;
            }
            child = parent;
        }
    }

    // ---- Changing ------------------------------------------------------------------------

    /**
     * A thing was dropped with its top left corner on this cell. If that is allowed, it moves (or
     * swaps with an equal one) and this is true. If not, it goes back and the owner is told.
     */
    private boolean move(WidgetLayout.Placement placed, int col, int row) {
        List<DesktopPlan.Slot> slots = slots();
        List<DesktopPlan.Change> changes =
                DesktopPlan.move(slots, placed, col, row, grid.columns(), grid.rows());
        DesktopPlan.Cells now = DesktopPlan.cellsOf(slots, placed);
        if (changes.isEmpty()) {
            if (now == null) { // It is on the desktop, but there was no room to show it.
                Toast.makeText(home, R.string.desktop_no_room, Toast.LENGTH_SHORT).show();
            } else if (col != now.col || row != now.row) {
                Toast.makeText(home, R.string.desktop_cannot_go_there, Toast.LENGTH_SHORT).show();
            }
            forceDraw();
            return false;
        }
        WidgetLayout next = fixed(slots);
        for (DesktopPlan.Change each : changes) {
            next = next.replacing(each.placement, each.placement.withCells(each.cells.col,
                    each.cells.row, each.cells.cols, each.cells.rows));
        }
        keep(home.getString(R.string.version_moved, nameOf(placed)), next);
        return true;
    }

    /** A widget was made this many cells wide and tall. It gets what room there is. */
    @Override
    public void resize(WidgetLayout.Placement placed, int cols, int rows) {
        List<DesktopPlan.Slot> slots = slots();
        DesktopPlan.Resized fit = DesktopPlan.resizePushing(slots, placed, cols, rows,
                grid.columns(), grid.rows());
        if (fit == null) {
            forceDraw();
            return;
        }
        WidgetLayout next = fixed(slots).replacing(placed,
                placed.withCells(fit.cells.col, fit.cells.row, fit.cells.cols, fit.cells.rows));
        for (DesktopPlan.Change each : fit.pushed) {
            next = next.replacing(each.placement, each.placement.withCells(each.cells.col,
                    each.cells.row, each.cells.cols, each.cells.rows));
        }
        keep(home.getString(R.string.version_resized, nameOf(placed)), next);
    }

    @Override
    public boolean hasRoomFor(int id) {
        for (DesktopPlan.Slot each : slots()) {
            if (!each.placement.isApp() && each.placement.id == id) {
                return each.cells != null || !grid.isMeasured();
            }
        }
        return false;
    }

    boolean has(String appKey) {
        return desk.desktopLayout().findApp(appKey) != null;
    }

    /** Puts an app's icon on the first free cell. */
    void add(AppEntry app) {
        List<DesktopPlan.Slot> slots = slots();
        DesktopPlan.Cells spot = DesktopPlan.placeNew(slots, new DesktopPlan.Cells(0, 0, 1, 1),
                grid.columns(), grid.rows());
        if (spot == null) {
            Toast.makeText(home, R.string.desktop_no_room, Toast.LENGTH_SHORT).show();
            return;
        }
        keep(home.getString(R.string.version_added, app.label), fixed(slots)
                .with(WidgetLayout.Placement.app(app.key).withCells(spot.col, spot.row, 1, 1)));
    }

    // ---- Dropping an app carried from a list --------------------------------------------

    /** The finger is carrying an app over the screen: outline the cell it would land on. */
    @Override
    public void over(AppEntry app, float screenX, float screenY) {
        carriedFromBar = carryOrigin.getAsInt() >= 0;
        int topLabel = carriedFromBar ? R.string.remove_from_bar : R.string.bin_cancel;
        if (binUnder(app, topLabel, screenX, screenY) != DropBins.Bin.NONE) {
            grid.clearMarker();
            return;
        }
        DesktopPlan.Cells cell = grid.cellAtScreen(screenX, screenY);
        if (cell == null) {
            grid.clearMarker();
        } else {
            grid.markCell(cell, canDrop(app, cell.col, cell.row));
        }
    }

    /** The finger left the screen or the touch was taken away, with nothing dropped. */
    @Override
    public void left() {
        grid.clearMarker();
        hideBins();
        carriedFromBar = false;
    }

    /**
     * An app was dropped with the finger over this point of the screen. An app not yet on the
     * desktop gets an icon on that cell, if it is free. An app already on the desktop has its icon
     * moved there, by the same rules as carrying the icon. True if the app now is where it was
     * dropped; false if the drop was refused, and the owner has been told.
     */
    @Override
    public boolean dropped(AppEntry app, float screenX, float screenY) {
        grid.clearMarker();
        DropBins.Bin in = bins == null ? DropBins.Bin.NONE : bins.at(screenX, screenY);
        hideBins();
        boolean fromBar = carriedFromBar;
        carriedFromBar = false;
        if (in == DropBins.Bin.BOTTOM) {
            menu.uninstall(app);
        }
        if (in == DropBins.Bin.TOP && fromBar) {
            // True: the app was taken. The home screen then lets the app leave its place on the bar
            // (it stays installed), as it does for any drop of a bar app that is not on the bar.
            return true;
        }
        if (in != DropBins.Bin.NONE) {
            return false; // Cancel, or an uninstall asked for: the list stays as it is.
        }
        DesktopPlan.Cells cell = grid.cellAtScreen(screenX, screenY);
        if (cell == null) {
            Toast.makeText(home, R.string.drop_on_desktop, Toast.LENGTH_SHORT).show();
            return false;
        }
        WidgetLayout.Placement already = desk.desktopLayout().findApp(app.key);
        List<DesktopPlan.Slot> slots = slots();
        if (already != null) {
            DesktopPlan.Cells now = DesktopPlan.cellsOf(slots, already);
            if (now != null && now.col == cell.col && now.row == cell.row) {
                return true; // Dropped on its own place: it is where it should be.
            }
            return move(already, cell.col, cell.row);
        }
        WidgetLayout next = fixed(slots);
        if (DesktopPlan.dropNew(slots, cell.col, cell.row, grid.columns(), grid.rows()) == null) {
            // Taken. What is there is pushed aside, nearest free room first.
            List<DesktopPlan.Change> pushed = DesktopPlan.pushAside(slots, null,
                    new DesktopPlan.Cells(cell.col, cell.row, 1, 1), grid.columns(), grid.rows());
            if (pushed == null) {
                Toast.makeText(home, R.string.desktop_cannot_go_there, Toast.LENGTH_SHORT).show();
                return false;
            }
            for (DesktopPlan.Change each : pushed) {
                next = next.replacing(each.placement, each.placement.withCells(each.cells.col,
                        each.cells.row, each.cells.cols, each.cells.rows));
            }
        }
        keep(home.getString(R.string.version_added, app.label), next
                .with(WidgetLayout.Placement.app(app.key).withCells(cell.col, cell.row, 1, 1)));
        return true;
    }

    /** Whether dropping this app on this cell would be accepted, for the outline. */
    private boolean canDrop(AppEntry app, int col, int row) {
        List<DesktopPlan.Slot> slots = slots();
        WidgetLayout.Placement already = desk.desktopLayout().findApp(app.key);
        if (already == null) {
            return DesktopPlan.dropNew(slots, col, row, grid.columns(), grid.rows()) != null
                    || DesktopPlan.pushAside(slots, null, new DesktopPlan.Cells(col, row, 1, 1),
                            grid.columns(), grid.rows()) != null;
        }
        DesktopPlan.Cells now = DesktopPlan.cellsOf(slots, already);
        if (now != null && now.col == col && now.row == row) {
            return true;
        }
        return !DesktopPlan.move(slots, already, col, row, grid.columns(), grid.rows()).isEmpty();
    }

    /** An icon carried from the desktop was taken by the pinned places or the bar: it moves, so it leaves the desktop. */
    private void moveOff(AppEntry app) {
        if (desk.desktopLayout().findApp(app.key) != null) {
            keep(home.getString(R.string.version_moved, app.label),
                    desk.desktopLayout().withoutApp(app.key));
        }
    }

    /** Takes an app's icon off the desktop. The app itself stays on the phone. */
    void remove(AppEntry app) {
        keep(home.getString(R.string.version_removed, app.label),
                desk.desktopLayout().withoutApp(app.key));
    }

    /**
     * The saved layout with everything on screen set to the cell it is drawn in. Things that are
     * not on screen (an app that cannot be found, or no room) are left as they are.
     */
    private WidgetLayout fixed(List<DesktopPlan.Slot> slots) {
        WidgetLayout layout = desk.desktopLayout();
        for (DesktopPlan.Slot each : slots) {
            if (each.cells != null) {
                layout = layout.replacing(each.placement, each.placement.withCells(each.cells.col,
                        each.cells.row, each.cells.cols, each.cells.rows));
            }
        }
        return layout;
    }

    /** Saves a new version, or if nothing changed, just puts the screen right again. */
    private void keep(String label, WidgetLayout next) {
        if (next.format().equals(desk.desktopLayout().format())) {
            forceDraw();
        } else {
            desk.commitDesktop(label, next);
        }
    }

    private String nameOf(WidgetLayout.Placement placed) {
        if (placed.isApp()) {
            AppEntry app = findApp.apply(placed.appKey);
            return app == null ? home.getString(R.string.an_app) : app.label;
        }
        return desk.widgetName(placed.id);
    }
}
