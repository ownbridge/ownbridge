// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.AlertDialog;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Toast;

/**
 * Makes the buttons of a question ignore a touch while another app's window lies over them. Such a
 * window can show something harmless and let the touch fall through to our button underneath, so the
 * owner agrees to something never seen (tapjacking).
 *
 * Every question whose answer cannot be undone goes through here. Android calls a touch covered only
 * if a window lies over the very spot that was touched, so a chat bubble elsewhere does no harm. It
 * also means that a window over the words, with the button left clear, is not caught. An
 * app that dims or tints the whole screen can. So the owner is told why nothing happens.
 */
final class CoveredTaps {
    private CoveredTaps() {
    }

    /** Guards the buttons and the list of a dialog. Call it after the dialog is shown. */
    static AlertDialog guard(AlertDialog shown) {
        for (int which : new int[] {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEUTRAL}) {
            if (shown.getButton(which) != null) {
                guard(shown.getButton(which));
            }
        }
        if (shown.getListView() != null) {
            guard(shown.getListView());
        }
        return shown;
    }

    static void guard(View view) {
        view.setOnTouchListener((touched, event) -> {
            if ((event.getFlags() & MotionEvent.FLAG_WINDOW_IS_OBSCURED) == 0) {
                return false;
            }
            touched.setPressed(false);
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                Toast.makeText(touched.getContext(), R.string.covered_tap, Toast.LENGTH_LONG).show();
            }
            return true;
        });
    }
}
