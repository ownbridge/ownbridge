// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

/**
 * Editing one widget at a time. A long press on a widget starts it: the widget gets a border to
 * drag to the size wanted, and buttons to remove it, see its details, or finish. In a drawer only
 * the height can be dragged. On the desktop the width can too, and sizes snap to whole cells.
 */
final class WidgetEditor {
    /** What the editor asks the desk to do, because the desk keeps the layout and its history. */
    interface Actions {
        void setHeight(WidgetLayout.Placement placed, int heightDp);

        /** On the desktop: this many cells wide and tall is wanted. */
        void setCells(WidgetLayout.Placement placed, int cols, int rows);

        void remove(WidgetLayout.Placement placed);
    }

    private final Activity home;
    private final AppWidgetManager manager;
    private final DesktopGrid grid;
    private final Actions actions;
    private final float dp;

    /** The widget being edited, or 0. Kept by number, so a redraw of the layout keeps the border. */
    private int editingId;
    private WidgetLayout.Placement editingPlaced;
    private ResizeOverlay overlay;
    private Runnable onEnded = () -> { };

    WidgetEditor(Activity home, AppWidgetManager manager, DesktopGrid grid, Actions actions) {
        this.home = home;
        this.manager = manager;
        this.grid = grid;
        this.actions = actions;
        this.dp = home.getResources().getDisplayMetrics().density;
    }

    /**
     * Starts editing this widget, which ends the editing of any other. On the desktop, say which
     * cells it is drawn in. In a drawer, pass null.
     */
    void begin(LongPressFrame frame, WidgetLayout.Placement placed, DesktopPlan.Cells cells) {
        if (editingId == placed.id && overlay != null && overlay.getParent() == frame) {
            return;
        }
        end();
        editingId = placed.id;
        show(frame, placed, cells);
    }

    /** Called when the frames are made again after a change: puts the border back if needed. */
    void attachIfEditing(LongPressFrame frame, WidgetLayout.Placement placed,
            DesktopPlan.Cells cells) {
        if (placed.id == editingId) {
            show(frame, placed, cells);
        }
    }

    /** Told whenever the editing ends, so whatever was shown beside the widget can go. */
    void setOnEnded(Runnable action) {
        onEnded = action;
    }

    int editingId() {
        return editingId;
    }

    /** The buttons of the desktop's edit bar. */
    void removeEditing() {
        WidgetLayout.Placement placed = editingPlaced;
        end();
        if (placed != null) {
            actions.remove(placed);
        }
    }

    void detailsOfEditing() {
        if (editingId != 0) {
            showDetails(editingId);
        }
    }

    /** Takes the border off. True if there was something being edited. */
    boolean end() {
        boolean wasEditing = editingId != 0;
        editingId = 0;
        editingPlaced = null;
        if (overlay != null && overlay.getParent() != null) {
            ((ViewGroup) overlay.getParent()).removeView(overlay);
        }
        overlay = null;
        if (wasEditing) {
            onEnded.run();
        }
        return wasEditing;
    }

    private void show(LongPressFrame frame, WidgetLayout.Placement placed,
            DesktopPlan.Cells cells) {
        editingPlaced = placed;
        overlay = new ResizeOverlay(home, new ResizeOverlay.Listener() {
            @Override
            public void dragging(int widthDp, int heightDp) {
                // Only the frame changes while the finger moves. Nothing is saved until it lets go.
                ViewGroup.LayoutParams size = frame.getLayoutParams();
                if (cells == null) {
                    size.height = Math.round(WidgetLayout.clampHeight(heightDp) * dp);
                } else {
                    size.width = grid.widthOf(cellsWide(widthDp, cells));
                    size.height = grid.heightOf(cellsTall(heightDp, cells));
                }
                frame.setLayoutParams(size);
            }

            @Override
            public void dragged(int widthDp, int heightDp) {
                if (cells == null) {
                    int height = WidgetLayout.clampHeight(heightDp);
                    if (height != placed.heightDp) {
                        actions.setHeight(placed, height);
                    }
                    return;
                }
                int cols = cellsWide(widthDp, cells);
                int rows = cellsTall(heightDp, cells);
                if (cols != cells.cols || rows != cells.rows) {
                    actions.setCells(placed, cols, rows);
                }
            }

            @Override
            public void remove() {
                end();
                actions.remove(placed);
            }

            @Override
            public void details() {
                showDetails(placed.id);
            }

            @Override
            public void done() {
                end();
            }
        }, cells != null, cells == null);
        frame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** The cells wide a finger wants, kept inside the grid. */
    private int cellsWide(int widthDp, DesktopPlan.Cells cells) {
        return Math.min(grid.columns() - cells.col, grid.cellsWide(widthDp * dp));
    }

    private int cellsTall(int heightDp, DesktopPlan.Cells cells) {
        return Math.min(grid.rows() - cells.row, grid.cellsTall(heightDp * dp));
    }

    /**
     * What Android says about a placed widget. Some widgets only work if set up in a certain way,
     * and this shows how this one asks to be treated, so a problem can be traced.
     */
    private void showDetails(int id) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info == null) {
            Toast.makeText(home, R.string.widget_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        int features = info.widgetFeatures;
        String looks = info.initialLayout == 0 ? home.getString(R.string.none)
                : "layout " + Integer.toHexString(info.initialLayout);
        String text = home.getString(R.string.widget_details_text,
                info.loadLabel(home.getPackageManager()),
                info.provider.getPackageName(),
                info.provider.getShortClassName(),
                info.configure == null ? home.getString(R.string.none)
                        : info.configure.getShortClassName(),
                yesNo((features & AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0),
                yesNo((features & AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0),
                Math.round(info.minWidth / dp), Math.round(info.minHeight / dp), looks, id);
        new AlertDialog.Builder(home).setTitle(R.string.widget_details).setMessage(text)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private String yesNo(boolean yes) {
        return home.getString(yes ? R.string.yes : R.string.no);
    }
}
