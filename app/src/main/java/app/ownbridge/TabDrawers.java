// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The floating bar, and the full-screen drawer each of its tabs opens, but for the Summary, which has a page. One drawer view does for all
 * of them: opening a tab fills it. It closes by back or by its cross. What can be done with the tab is
 * behind three dots (see {@link DrawerMenu}). OwnBridge's own drawers also open from above the pinned
 * apps, so they do not need their tab, or the bar.
 */
final class TabDrawers {
    /** From this width on, Android counts a screen as a tablet. */
    private static final int TABLET_DP = 600;

    private static final int RISES_DP = 40;
    private static final int RISES_MS = 200;
    private static final int SIDE_DP = 16;
    private static final int TOP_DP = 8;
    private static final int BOTTOM_DP = 16;
    private static final int DARK_ICONS = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;

    private final Activity home;
    private final LookStore look;
    private final TabStore tabs;
    private final TabEditor editor;
    private final WidgetDesk desk;
    private final FloatingBar bar;
    private final View drawer;
    private final TextView title;
    private final TextView job;
    private final TextView body;
    private final LinearLayout widgets;
    /** Adds a widget. It shows only while the drawer is empty. After that the menu does it. */
    private final View addFirst;
    private final DrawerMenu menu;
    private final float dp;
    /** The drawer that is out, or null when all are shut. */
    private BarTab open;
    private Runnable onChange = () -> { };
    /** Whether there is room for the bar now. The panel of apps takes its place. */
    private boolean roomForBar = true;
    /** How Android's own bars were drawn before a drawer covered the screen. */
    private int barsBefore;

    TabDrawers(Activity home, LookStore look, TabStore tabs, WidgetDesk desk) {
        this.home = home;
        this.look = look;
        this.tabs = tabs;
        this.desk = desk;
        editor = new TabEditor(home, tabs, desk, this::tabsChanged);
        menu = new DrawerMenu(home, desk, editor);
        bar = home.findViewById(R.id.floating_bar);
        drawer = home.findViewById(R.id.drawer);
        title = home.findViewById(R.id.drawer_title);
        job = home.findViewById(R.id.drawer_job);
        body = home.findViewById(R.id.drawer_body);
        widgets = home.findViewById(R.id.drawer_widgets);
        addFirst = home.findViewById(R.id.add_first_widget);
        dp = home.getResources().getDisplayMetrics().density;

        endEditingOnTapBeside((View) widgets.getParent());
        // No touch may reach the home screen behind, not even one that nothing in the drawer wants.
        drawer.setOnTouchListener((view, event) -> true);
        home.findViewById(R.id.drawer_close).setOnClickListener(view -> close());
        home.findViewById(R.id.drawer_more).setOnClickListener(view -> {
            if (open != null) {
                menu.show(view, open);
            }
        });
        addFirst.setOnClickListener(view -> {
            if (open != null) {
                desk.pick(open.id);
            }
        });
        bar.setListener(new FloatingBar.Listener() {
            @Override
            public void open(BarTab which) {
                if (which.id.equals(Drawer.SUMMARY.name())) { // Its drawer opens from the page.
                    home.startActivity(new Intent(home, SummaryActivity.class));
                    return;
                }
                TabDrawers.this.open(which);
            }

            @Override
            public void openMenu() {
                showBarMenu();
            }

            @Override
            public void held(BarTab which) {
                editor.askAbout(which.id);
            }

            @Override
            public void moved(BarPlan.Edge edge, float along) {
                look.setBarPlace(edge, along);
            }

            @Override
            public void reordered(List<BarTab> order) {
                List<String> ids = new ArrayList<>();
                for (BarTab each : order) {
                    ids.add(each.id);
                }
                look.setBarOrder(BarOrder.format(BarOrder.merged(tabs.allIds(), ids), look.barOrder()));
            }
        });
        refreshBar();
    }

    /** Told whenever a drawer opens or shuts. */
    void onChange(Runnable told) {
        onChange = told;
    }

    boolean isOpen() {
        return open != null;
    }

    // ---- The bar -------------------------------------------------------------------------

    /** Draws the bar from what is saved: whether it is on, its place, its tabs, and how it looks. */
    void refreshBar() {
        showOrHideBar();
        bar.show(look.barEdge(), look.barAlong(), tabs.shown(), look.barIsWide(), look.barSeeThrough());
        keepRoomForBar();
    }

    /**
     * The last row of the desktop ends above the bar. Also with the bar at a side, or moving it would move icons.
     * Not on a phone that lies on its side: there it could be the only row. A tablet has rows enough.
     */
    void keepRoomForBar() {
        View desktop = home.findViewById(R.id.desktop_grid);
        ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) desktop.getLayoutParams();
        Configuration screen = home.getResources().getConfiguration();
        boolean onItsSide = screen.orientation == Configuration.ORIENTATION_LANDSCAPE
                && screen.smallestScreenWidthDp < TABLET_DP;
        int room = onItsSide ? 0 : Math.round(BarPlan.roomAtBottom(look.barIsWide(), dp));
        if (place.bottomMargin != room) {
            place.bottomMargin = room;
            desktop.setLayoutParams(place);
        }
    }

    /** The owner added, changed or removed a tab. The open drawer may be the one. */
    private void tabsChanged() {
        refreshBar();
        if (open == null) {
            return;
        }
        for (BarTab each : tabs.all()) {
            if (each.id.equals(open.id)) {
                open = each;
                showHead();
                showWidgets();
                return;
            }
        }
        close(); // It was removed.
    }

    /** The bar's own menu: a way to move it without dragging, and to change the tabs. */
    private void showBarMenu() {
        BarPlan.Edge[] edges = {BarPlan.Edge.LEFT, BarPlan.Edge.RIGHT, BarPlan.Edge.BOTTOM};
        int[] words = {R.string.bar_left, R.string.bar_right, R.string.bar_bottom};
        List<String> labels = new ArrayList<>();
        List<Boolean> enabled = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (int i = 0; i < edges.length; i++) {
            BarPlan.Edge edge = edges[i];
            labels.add(home.getString(words[i]));
            enabled.add(edge != look.barEdge()); // Where it is already is greyed out.
            actions.add(() -> {
                look.setBarPlace(edge, look.barAlong());
                refreshBar();
            });
        }
        editor.addChoices(labels, enabled, actions);
        boolean[] on = new boolean[enabled.size()];
        for (int i = 0; i < on.length; i++) {
            on[i] = enabled.get(i);
        }
        ChoiceDialog.show(home, home.getString(R.string.bar_menu), labels.toArray(new String[0]), on,
                which -> actions.get(which).run());
    }

    /** The bar makes way for the panel of apps. */
    void showBar(boolean show) {
        roomForBar = show;
        showOrHideBar();
    }

    private void showOrHideBar() {
        int wanted = roomForBar && look.barIsOn() ? View.VISIBLE : View.GONE;
        if (bar.getVisibility() != wanted) {
            bar.setVisibility(wanted);
            if (wanted == View.VISIBLE) {
                bar.wake();
            }
        }
    }

    // ---- The drawer ----------------------------------------------------------------------

    /** The drawer runs under Android's own bars. What is in it keeps clear of them. */
    void keepClearOf(Insets bars) {
        drawer.setPadding(bars.left + Math.round(SIDE_DP * dp), bars.top + Math.round(TOP_DP * dp),
                bars.right + Math.round(SIDE_DP * dp), bars.bottom + Math.round(BOTTOM_DP * dp));
    }

    /** Opens the drawer of one of OwnBridge's own tabs, whether its tab is on the bar or not. */
    void open(Drawer which) {
        for (BarTab each : tabs.all()) {
            if (each.id.equals(which.name())) {
                open(each);
            }
        }
    }

    private void open(BarTab which) {
        if (open == which) {
            return;
        }
        close();
        open = which;
        showHead();
        showWidgets();
        // A copy of the drawable, so nothing else drawn in this colour changes with it.
        drawer.getBackground().mutate().setAlpha(SeeThrough.alpha(look.tabDrawerSeeThrough()));
        drawer.setVisibility(View.VISIBLE);
        drawer.setTranslationY(RISES_DP * dp);
        drawer.setAlpha(0);
        drawer.animate().translationY(0).alpha(1).setDuration(RISES_MS);
        darkenBarIcons(true);
        onChange.run();
    }

    /** The top of the open drawer: its name, and what it is for. */
    private void showHead() {
        title.setText(open.name);
        drawer.setAccessibilityPaneTitle(home.getString(R.string.drawer_of, open.name));
        job.setText(open.job);
        job.setVisibility(open.job.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** On a light drawer Android's clock and icons must be dark, whatever the wallpaper asked for. */
    private void darkenBarIcons(boolean drawerOut) {
        WindowInsetsController bars = home.getWindow().getInsetsController();
        if (bars == null) {
            return;
        }
        if (drawerOut) {
            barsBefore = bars.getSystemBarsAppearance() & DARK_ICONS;
            boolean night = (home.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            bars.setSystemBarsAppearance(night ? 0 : DARK_ICONS, DARK_ICONS);
        } else {
            bars.setSystemBarsAppearance(barsBefore, DARK_ICONS);
        }
    }

    /**
     * A tap on the scroll area that no widget took is Done for the widget being edited. A touch on a
     * widget never gets here, because the widget's own frame takes it. The listener returns false,
     * so scrolling still works.
     */
    private void endEditingOnTapBeside(View scrollArea) {
        scrollArea.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP && isTap(event)) {
                desk.stopEditing();
            }
            return false;
        });
    }

    /** True when the finger lifted soon after it came down, so it was not a scroll or a hold. */
    private static boolean isTap(MotionEvent up) {
        return up.getEventTime() - up.getDownTime() < ViewConfiguration.getTapTimeout();
    }

    /** Draws the open drawer's widgets again, after the layout changed. */
    void refresh() {
        if (open != null) {
            showWidgets();
        }
    }

    private void showWidgets() {
        desk.fill(widgets, open.id);
        boolean empty = !desk.hasWidgets(open.id);
        if (isUsualNotepad(open)) {
            body.setText(R.string.notepad_later);
            body.setVisibility(View.VISIBLE);
        } else {
            body.setText(R.string.drawer_empty);
            body.setVisibility(empty ? View.VISIBLE : View.GONE);
        }
        addFirst.setVisibility(empty ? View.VISIBLE : View.GONE);
        menu.refresh();
    }

    /** The Notepad says what it will be, but not when the owner made another tab of it. */
    private boolean isUsualNotepad(BarTab tab) {
        return tab.id.equals(Drawer.NOTEPAD.name())
                && tab.name.equals(home.getString(Drawer.NOTEPAD.label));
    }

    /** Shuts the menu of the open drawer, if it is out. */
    void closeMenu() {
        menu.close();
    }

    /** For the tests. */
    DrawerMenu menu() {
        return menu;
    }

    void close() {
        closeMenu();
        desk.stopEditing(); // A widget left in edit mode must not still be so when the tab opens again.
        if (open == null) {
            return;
        }
        open = null;
        drawer.animate().cancel();
        drawer.setVisibility(View.GONE);
        darkenBarIcons(false);
        bar.wake();
        onChange.run();
    }
}
