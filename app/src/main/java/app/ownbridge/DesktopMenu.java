// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.widget.Toast;

/**
 * What a long press on the wallpaper offers: a short list. Everything else is in the settings
 * page. Items for things that are not built yet are greyed out.
 */
final class DesktopMenu {
    private static final int ASK_ASSISTANT = 0;
    private static final int WALLPAPER = 1;
    private static final int ADD_WIDGET = 2;
    private static final int UNDO_REDO = 3;
    private static final int SETTINGS = 4;
    private static final int ICON_DP = 24;

    private final Activity home;
    private final WidgetDesk desk;

    DesktopMenu(Activity home, WidgetDesk desk) {
        this.home = home;
        this.desk = desk;
    }

    void show() {
        String[] labels = {
                home.getString(R.string.ask_assistant_later),
                home.getString(R.string.change_wallpaper),
                home.getString(R.string.add_widget_to_desktop),
                home.getString(R.string.undo_or_redo),
                home.getString(R.string.ownbridge_settings)};
        // Ask Assistant comes with stage 3, so for now it only holds its place.
        boolean[] enabled = {false, true, true, true, true};
        ChoiceDialog.show(home, null, labels, enabled, which -> {
            if (which == WALLPAPER) {
                open(Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER),
                        home.getString(R.string.change_wallpaper)));
            } else if (which == ADD_WIDGET) {
                desk.pick(WidgetLayout.DESKTOP);
            } else if (which == UNDO_REDO) {
                showUndoRedo();
            } else if (which == SETTINGS) {
                open(new Intent(home, SettingsActivity.class));
            }
        });
    }

    /** Going back and forward through the versions of the desktop's widgets. */
    private void showUndoRedo() {
        boolean canUndo = desk.canUndo(WidgetLayout.DESKTOP);
        boolean canRedo = desk.canRedo(WidgetLayout.DESKTOP);
        String[] labels = {
                canUndo ? home.getString(R.string.undo_named, desk.undoLabel(WidgetLayout.DESKTOP))
                        : home.getString(R.string.nothing_to_undo),
                canRedo ? home.getString(R.string.redo_named, desk.redoLabel(WidgetLayout.DESKTOP))
                        : home.getString(R.string.nothing_to_redo),
                home.getString(R.string.version_history)};
        boolean[] enabled = {canUndo, canRedo, true};
        Drawable[] icons = {home.getDrawable(R.drawable.ic_undo),
                home.getDrawable(R.drawable.ic_redo), null};
        ChoiceDialog.show(home, home.getString(R.string.undo_or_redo), labels, enabled, icons,
                ICON_DP, which -> {
            if (which == 0) {
                desk.undo(WidgetLayout.DESKTOP);
            } else if (which == 1) {
                desk.redo(WidgetLayout.DESKTOP);
            } else {
                desk.showHistory(WidgetLayout.DESKTOP);
            }
        });
    }

    private void open(Intent intent) {
        try {
            home.startActivity(intent);
        } catch (ActivityNotFoundException missing) {
            Toast.makeText(home, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }
}
