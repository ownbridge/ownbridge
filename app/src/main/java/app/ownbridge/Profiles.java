// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.pm.LauncherApps;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Gives the profiles of this phone a name that means the same on another one: the owner's own is
 * "main", and any other (a work profile, mostly) is "other1", "other2". Android's own number for a
 * profile differs from phone to phone.
 */
final class Profiles {
    private final UserManager users;
    private final long main;
    private final List<Long> others = new ArrayList<>();

    Profiles(Context context) {
        users = context.getSystemService(UserManager.class);
        main = users.getSerialNumberForUser(Process.myUserHandle());
        for (UserHandle each : context.getSystemService(LauncherApps.class).getProfiles()) {
            long number = users.getSerialNumberForUser(each);
            if (number != main) {
                others.add(number);
            }
        }
        others.sort(null);
    }

    String nameOf(UserHandle user) {
        return nameOf(users.getSerialNumberForUser(user));
    }

    /** The name of the profile with this number, or null if the phone no longer has it. */
    String nameOf(long number) {
        if (number == main) {
            return LayoutFile.MAIN;
        }
        int at = others.indexOf(number);
        return at < 0 ? null : "other" + (at + 1);
    }

    /** This phone's number for the profile with this name, or -1 if the phone has no such profile. */
    long numberOf(String name) {
        if (name.equals(LayoutFile.MAIN)) {
            return main;
        }
        for (int i = 0; i < others.size(); i++) {
            if (name.equals("other" + (i + 1))) {
                return others.get(i);
            }
        }
        return -1;
    }

    /** The app saved under this key (see {@link AppEntry#keyOf}), or null if it cannot be said. */
    LayoutFile.Part partOf(String key) {
        int cut = key.lastIndexOf('#');
        if (cut < 0 || !key.substring(cut + 1).matches("[0-9]{1,18}")) {
            return null;
        }
        String profile = nameOf(Long.parseLong(key.substring(cut + 1)));
        String component = key.substring(0, cut);
        return profile == null || !LayoutFile.isComponent(component) ? null
                : new LayoutFile.Part(profile, component);
    }
}
