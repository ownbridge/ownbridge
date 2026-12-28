// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

/**
 * Answers an app that asks its home screen to pin a widget it has just made. Claude does this for
 * the custom widgets it builds: it makes the widget, then says "your home screen will ask you to
 * add it". Without this, the request goes nowhere and no widget ever arrives.
 *
 * <p>This screen cannot place the widget itself, because the desk lives in {@link HomeActivity}.
 * It asks where the widget should go, accepts the request, and leaves the widget in the store for
 * the home screen to pick up.
 */
public final class PinWidgetActivity extends Activity {
    private LauncherApps.PinItemRequest request;
    private AppWidgetProviderInfo info;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        request = getSystemService(LauncherApps.class).getPinItemRequest(getIntent());
        if (request == null
                || request.getRequestType() != LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET
                || !request.isValid()) {
            finish();
            return;
        }
        info = request.getAppWidgetProviderInfo(this);
        if (info == null) {
            finish();
            return;
        }
        askWhere();
    }

    private void askWhere() {
        List<BarTab> tabs = new TabStore(this, new LookStore(this)).withinReach();
        String[] places = new String[tabs.size() + 1];
        places[0] = getString(R.string.pin_desktop);
        for (int i = 0; i < tabs.size(); i++) {
            places[i + 1] = tabs.get(i).name;
        }
        CoveredTaps.guard(new AlertDialog.Builder(this)
                .setTitle(getString(R.string.pin_title, info.loadLabel(getPackageManager())))
                .setItems(places, (dialog, which) -> accept(
                        which == 0 ? WidgetLayout.DESKTOP : tabs.get(which - 1).id))
                .setOnCancelListener(dialog -> finish())
                .show());
    }

    /**
     * Accepts the request with a widget number of our own, as Android's rules for a home screen
     * ask. A pinned widget is already set up, so its set-up screen is not shown.
     */
    private void accept(String place) {
        AppWidgetHost host = new AppWidgetHost(this, WidgetDesk.HOST_ID);
        int id = host.allocateAppWidgetId();
        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        boolean attached = request.accept(options)
                && AppWidgetManager.getInstance(this).getAppWidgetInfo(id) != null;
        if (attached) {
            float dp = getResources().getDisplayMetrics().density;
            int height = WidgetLayout.startHeight(Math.round(info.minHeight / dp));
            new WidgetStore(this).addArrived(new WidgetLayout.Placement(id, place, height));
            startActivity(new Intent(this, HomeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } else {
            host.deleteAppWidgetId(id);
            Toast.makeText(this, R.string.pin_failed, Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
