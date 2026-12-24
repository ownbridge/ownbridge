// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.widget.Toast;

/**
 * Adding one widget: asks Android for a widget number, binds it (asking the owner if Android
 * wants that), lets the widget's own set-up screen run, and then says where it can be placed.
 * Only one add is under way at a time.
 */
final class WidgetAdder {
    static final int BIND_REQUEST = 4101;
    static final int CONFIGURE_REQUEST = 4102;

    /** Told when a widget is bound, set up, and ready to be put in its place. */
    interface Placed {
        /** @param tile the grey tile it takes the place of, or 0 */
        void placed(int id, AppWidgetProviderInfo info, String place, int tile);
    }

    private final Activity home;
    private final AppWidgetHost host;
    private final AppWidgetManager manager;
    private final WidgetStore store;
    private final Placed placed;

    /** The widget being added while Android asks the owner. Zero when nothing is. */
    private int pendingId;
    private AppWidgetProviderInfo pendingInfo;
    private String pendingPlace;
    /** The grey tile it takes the place of, or 0. */
    private int pendingTile;

    WidgetAdder(Activity home, AppWidgetHost host, AppWidgetManager manager, WidgetStore store,
            Placed placed) {
        this.home = home;
        this.host = host;
        this.manager = manager;
        this.store = store;
        this.placed = placed;
    }

    /**
     * Asks Android for a widget number, then binds it. A launcher without special rights has to
     * ask the owner, once per widget or once for all.
     *
     * @param tile the grey tile it takes the place of, or 0
     */
    void add(AppWidgetProviderInfo info, String place, int tile) {
        giveUp(); // Only one add at a time.
        pendingId = host.allocateAppWidgetId();
        pendingInfo = info;
        pendingPlace = place;
        pendingTile = tile;
        store.setPending(pendingId);
        if (manager.bindAppWidgetIdIfAllowed(pendingId, info.getProfile(), info.provider, null)) {
            configureOrPlace();
            return;
        }
        Intent ask = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile());
        try {
            home.startActivityForResult(ask, BIND_REQUEST);
        } catch (ActivityNotFoundException noDialog) {
            failed();
        }
    }

    /** Whether Android or the widget is still asking the owner something. */
    boolean isAdding() {
        return pendingInfo != null;
    }

    /** Passes on the answers to Android's questions. True if the answer was ours. */
    boolean onActivityResult(int request, int result) {
        if (request != BIND_REQUEST && request != CONFIGURE_REQUEST) {
            return false;
        }
        if (pendingInfo == null) {
            giveUp();
        } else if (result != Activity.RESULT_OK) {
            // Backing out of an optional set-up still adds the widget, as a plain one.
            if (request == CONFIGURE_REQUEST && configurationIsOptional(pendingInfo)) {
                place();
            } else {
                giveUp();
            }
        } else if (request == BIND_REQUEST) {
            configureOrPlace();
        } else {
            place();
        }
        return true;
    }

    /** Some widgets ask the owner to set them up first. */
    private void configureOrPlace() {
        AppWidgetProviderInfo info = pendingInfo;
        if (info.configure == null) {
            place();
            return;
        }
        // Even an optional set-up is offered. Some widgets, such as a Claude widget that must be
        // told which page to show, stay on "loading" for ever when it is skipped.
        try {
            host.startAppWidgetConfigureActivityForResult(
                    home, pendingId, 0, CONFIGURE_REQUEST, null);
        } catch (ActivityNotFoundException | SecurityException noSetup) {
            failed();
        }
    }

    private static boolean configurationIsOptional(AppWidgetProviderInfo info) {
        int both = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL
                | AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE;
        return (info.widgetFeatures & both) == both;
    }

    private void place() {
        if (manager.getAppWidgetInfo(pendingId) == null) {
            // The set-up screen can hand a widget over to a pinned one, such as Claude's custom
            // widgets, and drop the number we asked for. Placing it would leave a dead tile.
            giveUp();
            return;
        }
        AppWidgetProviderInfo info = pendingInfo;
        int id = pendingId;
        String where = pendingPlace;
        int tile = pendingTile;
        pendingId = 0;
        pendingInfo = null;
        pendingPlace = null;
        pendingTile = 0;
        store.setPending(0);
        placed.placed(id, info, where, tile);
    }

    private void failed() {
        giveUp();
        Toast.makeText(home, R.string.cannot_add_widget, Toast.LENGTH_SHORT).show();
    }

    /** Gives back the number of a widget that was never placed. */
    private void giveUp() {
        if (pendingId != 0) {
            host.deleteAppWidgetId(pendingId);
        }
        pendingId = 0;
        pendingInfo = null;
        pendingPlace = null;
        pendingTile = 0;
        store.setPending(0);
    }
}
