// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.appwidget.AppWidgetHost;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/**
 * The real widget desk, the real store and Android's own list of widget numbers, on a phone whose
 * storage can be made to fail. A widget may only leave Android's list once the layout is saved.
 */
@RunWith(AndroidJUnit4.class)
public class WidgetReturnTest {
    private boolean savingFails;

    /** Settings of its own, not the app's. While saving fails, a change is in memory only, as on a phone. */
    private SharedPreferences settings(Context context) {
        SharedPreferences real = context.getSharedPreferences("widget-return-test", Context.MODE_PRIVATE);
        real.edit().clear().commit();
        return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {SharedPreferences.class}, (proxy, method, arguments) -> {
                    Object result = call(method, real, arguments);
                    return method.getName().equals("edit")
                            ? editor((SharedPreferences.Editor) result) : result;
                });
    }

    private SharedPreferences.Editor editor(SharedPreferences.Editor real) {
        return (SharedPreferences.Editor) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {SharedPreferences.Editor.class}, (proxy, method, arguments) -> {
                    Object result = call(method, real, arguments);
                    if (method.getName().equals("commit")) {
                        return !savingFails;
                    }
                    return method.getName().equals("apply") ? null : proxy;
                });
    }

    private static Object call(java.lang.reflect.Method method, Object on, Object[] arguments)
            throws Throwable {
        try {
            return method.invoke(on, arguments);
        } catch (InvocationTargetException inside) {
            throw inside.getCause();
        }
    }

    private static boolean knows(AppWidgetHost host, int id) {
        for (int each : host.getAppWidgetIds()) {
            if (each == id) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void aWidgetStaysWithAndroidUntilTheLayoutWithoutItIsSaved() {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            home.onActivity(activity -> {
                SharedPreferences settings = settings(activity);
                WidgetStore store = new WidgetStore(new ContextWrapper(activity) {
                    @Override
                    public SharedPreferences getSharedPreferences(String name, int mode) {
                        return settings;
                    }
                });
                AppWidgetHost host = new AppWidgetHost(activity, WidgetDesk.HOST_ID);
                int leaving = host.allocateAppWidgetId();
                int staying = host.allocateAppWidgetId();
                try {
                    WidgetDesk desk = new WidgetDesk(activity, activity.findViewById(R.id.desktop_grid),
                            store, new TabStore(activity, new LookStore(activity)), () -> { });
                    WidgetLayout both = WidgetLayout.empty()
                            .with(new WidgetLayout.Placement(leaving, WidgetLayout.DESKTOP, 100))
                            .with(new WidgetLayout.Placement(staying, WidgetLayout.DESKTOP, 100));
                    desk.commitDesktop("both", both);
                    WidgetLayout one = both.without(leaving);
                    desk.commitDesktop("one", one);

                    savingFails = true;
                    // More changes than are kept, so no version holds the first widget any more.
                    for (int i = 1; i <= LayoutHistory.MAX_VERSIONS + 1; i++) {
                        desk.commitDesktop("change", one.withHeight(staying,
                                100 + i * WidgetLayout.SNAP_DP));
                    }
                    assertFalse("the test must have pushed it out of the history",
                            store.history(WidgetLayout.DESKTOP).allIds().contains(leaving));
                    assertTrue("not saved, so not given back", knows(host, leaving));

                    savingFails = false;
                    desk.commitDesktop("saved", one.withHeight(staying, 400));
                    assertFalse("saved, so given back", knows(host, leaving));
                    assertTrue("still in use", knows(host, staying));
                } finally {
                    host.deleteAppWidgetId(leaving);
                    host.deleteAppWidgetId(staying);
                    settings.edit().clear().apply();
                }
            });
        }
    }
}
