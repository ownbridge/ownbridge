// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupWindow;
import android.widget.TextView;

/**
 * What the three dots at the top right of a drawer open: the things that are not used every day, so the
 * widgets have the rest of the page. Undo and Redo leave it open, so they can be tapped a few times, and
 * nothing behind it is dimmed, so the owner sees what they change. The other lines close it. A tap beside
 * it or back only closes the menu, not the drawer.
 */
final class DrawerMenu {
    private static final int WIDTH_DP = 264;
    private static final int HEIGHT_OFF_PAGE_DP = 6;
    private static final float OFF_ALPHA = 0.4f;

    private final Activity home;
    private final WidgetDesk desk;
    private final TabEditor editor;
    /** The menu that is open, or null. */
    private PopupWindow shown;
    /** The tab whose menu is open. */
    private String tab;

    DrawerMenu(Activity home, WidgetDesk desk, TabEditor editor) {
        this.home = home;
        this.desk = desk;
        this.editor = editor;
    }

    /** Opens the menu of this tab under the three dots. A widget that is being resized is done. */
    void show(View dots, BarTab which) {
        close();
        desk.stopEditing();
        tab = which.id;
        View lines = home.getLayoutInflater().inflate(R.layout.drawer_menu, null);
        lines.findViewById(R.id.undo_widget).setOnClickListener(view -> desk.undo(which.id));
        lines.findViewById(R.id.redo_widget).setOnClickListener(view -> desk.redo(which.id));
        closeAndDo(lines, R.id.add_widget, true, () -> desk.pick(which.id));
        closeAndDo(lines, R.id.edit_tab, which.isOwners, () -> editor.askChange(which.id));
        boolean isGuardian = which.id.equals(Drawer.GUARDIAN.name());
        closeAndDo(lines, R.id.guardian_page, isGuardian,
                () -> home.startActivity(new Intent(home, GuardianActivity.class)));
        closeAndDo(lines, R.id.guardian_log, isGuardian,
                () -> home.startActivity(new Intent(home, GuardianLogActivity.class)));

        float dp = home.getResources().getDisplayMetrics().density;
        PopupWindow menu = new PopupWindow(lines, Math.round(WIDTH_DP * dp),
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        menu.setBackgroundDrawable(home.getDrawable(R.drawable.drawer_menu));
        menu.setElevation(HEIGHT_OFF_PAGE_DP * dp);
        menu.setOnDismissListener(() -> shown = null);
        shown = menu;
        refresh();
        menu.showAsDropDown(dots, 0, 0, Gravity.END);
    }

    private void closeAndDo(View lines, int id, boolean offered, Runnable action) {
        View line = lines.findViewById(id);
        line.setVisibility(offered ? View.VISIBLE : View.GONE);
        line.setOnClickListener(view -> {
            close();
            action.run();
        });
    }

    /** Says again what Undo and Redo would change. Does nothing while the menu is shut. */
    void refresh() {
        if (shown == null) {
            return;
        }
        boolean canUndo = desk.canUndo(tab);
        boolean canRedo = desk.canRedo(tab);
        say(R.id.undo_widget, canUndo, canUndo ? home.getString(R.string.undo_named, desk.undoLabel(tab))
                : home.getString(R.string.nothing_to_undo));
        say(R.id.redo_widget, canRedo, canRedo ? home.getString(R.string.redo_named, desk.redoLabel(tab))
                : home.getString(R.string.nothing_to_redo));
    }

    private void say(int id, boolean on, String words) {
        TextView line = shown.getContentView().findViewById(id);
        line.setText(words);
        line.setEnabled(on);
        line.setAlpha(on ? 1 : OFF_ALPHA);
    }

    void close() {
        if (shown != null) {
            shown.dismiss();
        }
    }

    /** A line of the open menu, or null while it is shut. For the tests. */
    View line(int id) {
        return shown == null ? null : shown.getContentView().findViewById(id);
    }
}
