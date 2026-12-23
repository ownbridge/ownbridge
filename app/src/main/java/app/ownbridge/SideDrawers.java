// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The tabs down both sides, and the drawer each one pulls out. */
final class SideDrawers {
    private static final int FIRST_WIDTH_DP = 300;
    private static final int NARROWEST_DP = 180;
    private static final int SHUTS_BELOW_DP = 110; // Dragged in further than this, it shuts.
    private static final int ROOM_LEFT_DP = 44; // For the tab, beside the widest drawer.
    private static final int SLIDE_MS = 200;
    private static final float SHUT_TAB_ALPHA = 0.8f;
    private static final int TAB_WIDTH_DP = 44; // As in the layout.
    /** What shows of a shut tab while a drawer is out: a third, so it can still be tapped. */
    private static final int PEEK_DP = 15;
    /** Below this width the three buttons do not fit side by side. */
    private static final int STACKS_BELOW_DP = 290;

    private static final int BUTTON_GAP_DP = 6; // As in the layout.
    private static final float OFF_ALPHA = 0.4f;

    private final Activity home;
    private final LookStore look;
    private final WidgetDesk desk;
    private final View leftTabs;
    private final View rightTabs;
    /** Covers the wallpaper, unseen, so a press beside an open drawer shuts it. */
    private final View outside;
    private final View drawer;
    private final TextView title;
    private final TextView job;
    private final TextView body;
    private final LinearLayout widgets;
    private final Button undo;
    private final Button redo;
    private final float dp;
    /** The drawer that is out, or null when all are shut. */
    private Drawer open;
    private Runnable onChange = () -> { };

    /** Told whenever a drawer opens or shuts. */
    void onChange(Runnable told) {
        onChange = told;
    }

    boolean isOpen() {
        return open != null;
    }

    private int width;
    private int widthAtDown = -1;

    SideDrawers(Activity home, LookStore look, WidgetDesk desk) {
        this.home = home;
        this.look = look;
        this.desk = desk;
        leftTabs = home.findViewById(R.id.left_tabs);
        rightTabs = home.findViewById(R.id.right_tabs);
        outside = home.findViewById(R.id.outside_drawer);
        drawer = home.findViewById(R.id.drawer);
        title = home.findViewById(R.id.drawer_title);
        job = home.findViewById(R.id.drawer_job);
        body = home.findViewById(R.id.drawer_body);
        widgets = home.findViewById(R.id.drawer_widgets);
        endEditingOnTapBeside((View) widgets.getParent());
        undo = home.findViewById(R.id.undo_widget);
        redo = home.findViewById(R.id.redo_widget);
        dp = home.getResources().getDisplayMetrics().density;

        for (Drawer each : Drawer.values()) {
            setUp(each);
        }
        applySavedOrder(false);
        applySavedOrder(true);
        home.findViewById(R.id.add_widget).setOnClickListener(view -> {
            if (open != null) {
                desk.pick(open.name());
            }
        });
        undo.setOnClickListener(view -> {
            if (open != null) {
                desk.undo(open.name());
            }
        });
        redo.setOnClickListener(view -> {
            if (open != null) {
                desk.redo(open.name());
            }
        });
        outside.setOnClickListener(view -> close());
        SidewaysSwipe pushShut = new SidewaysSwipe(home,
                () -> closeIfOnRight(true), () -> closeIfOnRight(false));
        outside.setOnTouchListener(pushShut);
        drawer.setOnTouchListener(pushShut);
    }

    private DrawerTab tab(Drawer which) {
        return home.findViewById(which.tab);
    }

    private void setUp(Drawer which) {
        DrawerTab tab = tab(which);
        String label = home.getString(which.label);
        tab.setLabel(label);
        tab.setContentDescription(home.getString(R.string.drawer_of, label));
        tab.setAlpha(SHUT_TAB_ALPHA);
        if (which.symbol != 0) {
            tab.setSymbol(home.getDrawable(which.symbol));
        }
        if (which.onRight) {
            tab.setOnRight();
        }
        tab.setOnClickListener(view -> {
            if (open == which) {
                close();
            } else {
                open(which);
            }
        });
        tab.setOnTouchListener(new TabTouch(home, which.onRight, new TabTouch.Actions() {
            @Override
            public boolean isOpen() {
                return open == which;
            }

            @Override
            public void drag(float out) {
                dragTo(out);
            }

            @Override
            public void letGo() {
                finishDrag();
            }

            /** Tabs are only moved with every drawer shut, so none is out of its place. */
            @Override
            public LongPressFrame.Drag reorder() {
                return open != null ? null : new ColumnDrag(tab, columnOf(which.onRight),
                        index -> reordered(which, index));
            }
        }));
    }

    private ViewGroup columnOf(boolean onRight) {
        return (ViewGroup) (onRight ? rightTabs : leftTabs);
    }

    /** The tabs of one side, in the order they were last left in. */
    private void applySavedOrder(boolean onRight) {
        List<String> usual = new ArrayList<>();
        for (Drawer each : Drawer.values()) {
            if (each.onRight == onRight) {
                usual.add(each.name());
            }
        }
        ViewGroup column = columnOf(onRight);
        List<String> ordered = TabOrder.apply(usual, look.tabOrder(onRight));
        for (int place = 0; place < ordered.size(); place++) {
            View tab = tab(Drawer.valueOf(ordered.get(place)));
            column.removeView(tab);
            column.addView(tab, place);
        }
    }

    /** A tab was carried to another place on its side: move it there and keep it so. */
    private void reordered(Drawer which, int index) {
        ViewGroup column = columnOf(which.onRight);
        View tab = tab(which);
        column.removeView(tab);
        column.addView(tab, index);
        List<String> names = new ArrayList<>();
        for (int place = 0; place < column.getChildCount(); place++) {
            for (Drawer each : Drawer.values()) {
                if (tab(each) == column.getChildAt(place)) {
                    names.add(each.name());
                }
            }
        }
        look.setTabOrder(which.onRight, TabOrder.format(names));
    }

    private void open(Drawer which) {
        if (open == which) {
            return;
        }
        close();
        open = which;
        title.setText(which.label);
        job.setText(which.job);
        showWidgets();

        FrameLayout.LayoutParams place = (FrameLayout.LayoutParams) drawer.getLayoutParams();
        place.gravity = which.onRight ? Gravity.END : Gravity.START;
        drawer.setLayoutParams(place);
        drawer.setBackgroundResource(which.onRight ? R.drawable.drawer_right : R.drawable.drawer);
        // A copy of the drawable, so the other drawables made from the same file keep their look.
        drawer.getBackground().mutate().setAlpha(SeeThrough.alpha(look.tabDrawerSeeThrough()));
        int saved = look.drawerWidth(which.name(), Math.round(FIRST_WIDTH_DP * dp));
        setWidth(clamp(saved));

        outside.setVisibility(View.VISIBLE);
        drawer.setVisibility(View.VISIBLE);
        drawer.setTranslationX(which.onRight ? width : -width);
        drawer.animate().translationX(0).setDuration(SLIDE_MS);
        // The open tab rides on the edge of its drawer. The others slide out of the way and leave
        // a sliver to tap. The tab columns are as wide as the screen so that a moved tab is still
        // inside its parent, because Android sends no touches to a view outside its parent.
        DrawerTab tab = tab(which);
        tab.setAlpha(1);
        tab.keepFromBackGesture(true); // A wide drawer puts its tab at the far edge.
        tab.animate().translationX(beside(width)).setDuration(SLIDE_MS);
        for (Drawer other : Drawer.values()) {
            if (other != which) {
                tab(other).animate().translationX(peekOffset(other)).setDuration(SLIDE_MS);
            }
        }
        onChange.run();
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

    /** How far a shut tab moves toward its own edge, to leave only its sliver on screen. */
    private float peekOffset(Drawer which) {
        float hidden = (TAB_WIDTH_DP - PEEK_DP) * dp;
        return which.onRight ? hidden : -hidden;
    }

    /** Draws the open drawer's widgets again, after the layout changed. */
    void refresh() {
        if (open != null) {
            showWidgets();
        }
    }

    private void showWidgets() {
        desk.fill(widgets, open.name());
        if (open == Drawer.NOTEPAD) {
            body.setText(R.string.notepad_later);
            body.setVisibility(View.VISIBLE);
        } else {
            body.setText(R.string.drawer_empty);
            body.setVisibility(desk.hasWidgets(open.name()) ? View.GONE : View.VISIBLE);
        }
        switchOn(undo, desk.canUndo(open.name()));
        switchOn(redo, desk.canRedo(open.name()));
    }

    private static void switchOn(Button button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1 : OFF_ALPHA);
    }

    void close() {
        desk.stopEditing(); // A widget left in edit mode must not still be so when the tab opens again.
        if (open == null) {
            return;
        }
        tab(open).setAlpha(SHUT_TAB_ALPHA);
        tab(open).keepFromBackGesture(false);
        open = null;
        widthAtDown = -1;
        for (Drawer each : Drawer.values()) {
            tab(each).animate().cancel();
            tab(each).setTranslationX(0);
        }
        drawer.animate().cancel();
        drawer.setVisibility(View.GONE);
        outside.setVisibility(View.GONE);
        onChange.run();
    }

    private void dragTo(float out) {
        if (widthAtDown < 0) {
            widthAtDown = width;
            drawer.animate().cancel();
            drawer.setTranslationX(0);
            tab(open).animate().cancel();
        }
        setWidth(Math.max(0, Math.min(widest(), Math.round(widthAtDown + out))));
        tab(open).setTranslationX(beside(width));
    }

    /** Remembers the new width, or shuts the drawer if it was dragged nearly away. */
    private void finishDrag() {
        if (widthAtDown < 0) {
            return;
        }
        widthAtDown = -1;
        if (width < SHUTS_BELOW_DP * dp) {
            close();
            return;
        }
        setWidth(clamp(width));
        tab(open).setTranslationX(beside(width));
        look.setDrawerWidth(open.name(), width);
    }

    private void closeIfOnRight(boolean pushedRight) {
        if (open != null && open.onRight == pushedRight) {
            close();
        }
    }

    private float beside(int drawerWidth) {
        return open.onRight ? -drawerWidth : drawerWidth;
    }

    private int widest() {
        return Math.round(home.getResources().getDisplayMetrics().widthPixels - ROOM_LEFT_DP * dp);
    }

    private int clamp(int wanted) {
        return Math.max(Math.round(NARROWEST_DP * dp), Math.min(widest(), wanted));
    }

    private void setWidth(int pixels) {
        width = pixels;
        ViewGroup.LayoutParams size = drawer.getLayoutParams();
        size.width = pixels;
        drawer.setLayoutParams(size);
        stackButtons(pixels < STACKS_BELOW_DP * dp);
    }

    /** In a narrow drawer, "Add widget" goes on a row of its own above undo and redo. */
    private void stackButtons(boolean stack) {
        LinearLayout buttons = home.findViewById(R.id.drawer_buttons);
        int wanted = stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
        if (buttons.getOrientation() == wanted) {
            return;
        }
        buttons.setOrientation(wanted);
        View add = home.findViewById(R.id.add_widget);
        LinearLayout.LayoutParams addPlace = (LinearLayout.LayoutParams) add.getLayoutParams();
        addPlace.width = stack ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
        addPlace.weight = stack ? 0 : 1;
        add.setLayoutParams(addPlace);
        View pair = home.findViewById(R.id.undo_and_redo);
        LinearLayout.LayoutParams pairPlace = (LinearLayout.LayoutParams) pair.getLayoutParams();
        int gap = Math.round(BUTTON_GAP_DP * dp);
        pairPlace.setMarginStart(stack ? 0 : gap);
        pairPlace.topMargin = stack ? gap : 0;
        pair.setLayoutParams(pairPlace);
    }

    /** The tabs make way for the panel of apps. */
    void showTabs(boolean show) {
        leftTabs.setVisibility(show ? View.VISIBLE : View.GONE);
        rightTabs.setVisibility(show ? View.VISIBLE : View.GONE);
    }
}
