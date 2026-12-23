// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;

import java.util.function.IntConsumer;

/** A list of choices in a dialog, where some can be greyed out and cannot be picked. */
final class ChoiceDialog {
    private static final float GREYED = 0.4f;

    private ChoiceDialog() {
    }

    /** The title may be null. Only the choices marked as enabled call {@code picked}. */
    static void show(Activity home, String title, String[] labels, boolean[] enabled,
            IntConsumer picked) {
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
}
