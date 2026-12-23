// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** A list of choices in a dialog, where some can be greyed out and cannot be picked. */
final class ChoiceDialog {
    private static final float GREYED = 0.4f;
    private static final int ICON_GAP_DP = 16;
    private static final int SIDE_DP = 24;

    private ChoiceDialog() {
    }

    /** The title may be null. Only the choices marked as enabled call {@code picked}. */
    static void show(Activity home, String title, String[] labels, boolean[] enabled,
            IntConsumer picked) {
        show(home, title, labels, enabled, null, 0, picked);
    }

    /**
     * The same, with a drawing before each choice, drawn this many dp wide and high. {@code icons}
     * may be null for none at all, and one of them may be null to leave its space empty.
     */
    static void show(Activity home, String title, String[] labels, boolean[] enabled,
            Drawable[] icons, int iconDp, IntConsumer picked) {
        float dp = home.getResources().getDisplayMetrics().density;
        ArrayAdapter<String> choices = new ArrayAdapter<String>(home,
                android.R.layout.simple_list_item_1, labels) {
            @Override
            public boolean areAllItemsEnabled() {
                return false;
            }

            @Override
            public boolean isEnabled(int position) {
                return enabled[position];
            }

            @Override
            public View getView(int position, View reused, ViewGroup parent) {
                View row = super.getView(position, reused, parent);
                row.setAlpha(enabled[position] ? 1f : GREYED);
                int side = Math.round(SIDE_DP * dp); // Level with the title.
                row.setPaddingRelative(side, row.getPaddingTop(), side, row.getPaddingBottom());
                if (icons != null) {
                    putIcon((TextView) row, icons[position], Math.round(iconDp * dp),
                            Math.round(ICON_GAP_DP * dp));
                }
                return row;
            }
        };
        AlertDialog.Builder dialog = new AlertDialog.Builder(home);
        if (title != null) {
            dialog.setTitle(title);
        }
        dialog.setAdapter(choices, (shown, which) -> {
            if (enabled[which]) {
                picked.accept(which);
            }
        }).show();
    }

    private static void putIcon(TextView row, Drawable icon, int size, int gap) {
        Drawable drawn = icon != null ? icon : new ColorDrawable(Color.TRANSPARENT);
        drawn.setBounds(0, 0, size, size);
        row.setCompoundDrawablesRelative(drawn, null, null, null);
        row.setCompoundDrawablePadding(gap);
    }
}
