// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.ComponentName;
import android.graphics.drawable.Drawable;
import android.os.UserHandle;

/** One app that can be started from the home screen. */
final class AppEntry {
    final String key;
    /** The name shown: the owner's own if they gave one, otherwise {@link #originalLabel}. */
    final String label;
    /** The name the app came with. */
    final String originalLabel;
    final Drawable icon;
    final ComponentName component;
    final UserHandle user;

    AppEntry(ComponentName component, UserHandle user, long userNumber, String label,
            String originalLabel, Drawable icon) {
        this.key = keyOf(component, userNumber);
        this.label = label;
        this.originalLabel = originalLabel;
        this.icon = icon;
        this.component = component;
        this.user = user;
    }

    /** The user number keeps a work profile copy of an app apart from the personal one. */
    static String keyOf(ComponentName component, long userNumber) {
        return keyOf(component.flattenToString(), userNumber);
    }

    static String keyOf(String component, long userNumber) {
        return component + "#" + userNumber;
    }

    /** A copy of the icon, for a place that may resize it: a drawable shared by two places is resized by both. */
    Drawable iconCopy() {
        return icon.getConstantState() == null ? icon : icon.getConstantState().newDrawable();
    }
}
