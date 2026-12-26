// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.content.pm.LauncherApps;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * The apps on the phone, as last read by {@link AppList}. It reads them again, away from the main
 * thread, whenever an app is installed, removed or updated while the home screen is showing.
 */
final class InstalledApps {
    private static final int WAIT_MS = 100;
    private static final int MOST_WAITS = 20;

    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LauncherApps launcher;
    private final AppList list;
    private final BooleanSupplier touching;
    private final Runnable loaded;
    private final ReadOrder order = new ReadOrder();
    private List<AppEntry> apps = new ArrayList<>();

    /** Installing, removing or updating any app reloads the list. */
    private final LauncherApps.Callback appsChanged = new LauncherApps.Callback() {
        @Override
        public void onPackageAdded(String name, UserHandle user) {
            reload();
        }

        @Override
        public void onPackageRemoved(String name, UserHandle user) {
            reload();
        }

        @Override
        public void onPackageChanged(String name, UserHandle user) {
            reload();
        }

        @Override
        public void onPackagesAvailable(String[] names, UserHandle user, boolean replacing) {
            reload();
        }

        @Override
        public void onPackagesUnavailable(String[] names, UserHandle user, boolean replacing) {
            reload();
        }
    };

    /**
     * @param touching whether a finger is down on one of the lists of apps
     * @param loaded called on the main thread each time a new list is in place
     */
    InstalledApps(Context context, AppList list, BooleanSupplier touching, Runnable loaded) {
        this.list = list;
        this.touching = touching;
        this.loaded = loaded;
        launcher = context.getSystemService(LauncherApps.class);
    }

    /** Starts listening for changes. Pairs with {@link #stop}. */
    void start() {
        order.arrived();
        launcher.registerCallback(appsChanged, main);
    }

    void stop() {
        order.left();
        launcher.unregisterCallback(appsChanged);
    }

    /** The home screen is gone for good. */
    void close() {
        background.shutdown();
    }

    void reload() {
        if (background.isShutdown()) {
            return;
        }
        int number = order.ask();
        background.execute(() -> {
            List<AppEntry> found = list.load();
            main.post(() -> use(found, number, 0));
        });
    }

    /**
     * Takes in a freshly read list of apps. A list that is filled again while a finger is down on it
     * loses the long press, so this waits (at most two seconds) for the finger to lift.
     */
    private void use(List<AppEntry> found, int number, int waited) {
        if (touching.getAsBoolean() && waited < MOST_WAITS) {
            main.postDelayed(() -> use(found, number, waited + 1), WAIT_MS);
            return;
        }
        if (!order.arrives(number)) {
            return;
        }
        apps = found;
        loaded.run();
    }

    /**
     * Whether the list was read since the owner came back to home. An older one may miss an app that was
     * away for a moment, or still have one that is gone.
     */
    boolean areFresh() {
        return order.isFresh();
    }

    /** Every app, in the order of the drawer. */
    List<AppEntry> all() {
        return apps;
    }

    /** The installed apps for these keys, in the order of the keys. */
    List<AppEntry> find(List<String> keys) {
        Map<String, AppEntry> byKey = byKey();
        List<AppEntry> found = new ArrayList<>();
        for (String key : keys) {
            AppEntry app = byKey.get(key);
            if (app != null) {
                found.add(app);
            }
        }
        return found;
    }

    /** Every installed app by its key. */
    Map<String, AppEntry> byKey() {
        Map<String, AppEntry> byKey = new HashMap<>();
        for (AppEntry app : apps) {
            byKey.put(app.key, app);
        }
        return byKey;
    }
}
