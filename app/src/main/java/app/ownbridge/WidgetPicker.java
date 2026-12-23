// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The list of widgets on the phone, each with the picture its app made of it, and a search bar
 * above it that narrows the list as the owner types.
 */
final class WidgetPicker {
    /** How much of the screen's height the list may take, so the search bar stays in view. */
    private static final float LIST_SHARE_OF_SCREEN = 0.55f;

    private final Activity home;
    private final AppWidgetManager manager;
    private final float dp;

    WidgetPicker(Activity home, AppWidgetManager manager) {
        this.home = home;
        this.manager = manager;
        this.dp = home.getResources().getDisplayMetrics().density;
    }

    /** Shows the list. Choosing a widget calls {@code chosen} with it. */
    void show(Consumer<AppWidgetProviderInfo> chosen) {
        List<AppWidgetProviderInfo> found = new ArrayList<>();
        for (AppWidgetProviderInfo info : manager.getInstalledProviders()) {
            if ((info.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0) {
                found.add(info);
            }
        }
        found.sort((a, b) -> labelOf(a).compareToIgnoreCase(labelOf(b)));
        AlertDialog.Builder dialog = new AlertDialog.Builder(home).setTitle(R.string.pick_widget);
        if (found.isEmpty()) {
            dialog.setMessage(R.string.no_widgets_on_phone).show();
            return;
        }

        View content = LayoutInflater.from(home).inflate(R.layout.widget_picker, null);
        EditText search = content.findViewById(R.id.picker_search);
        ListView list = content.findViewById(R.id.picker_list);
        TextView none = content.findViewById(R.id.picker_none);
        list.getLayoutParams().height = Math.round(
                home.getResources().getDisplayMetrics().heightPixels * LIST_SHARE_OF_SCREEN);
        PreviewList shown = new PreviewList(found);
        list.setAdapter(shown);

        AlertDialog picker = dialog.setView(content).create();
        list.setOnItemClickListener((parent, row, position, id) -> {
            picker.dismiss();
            chosen.accept(shown.getItem(position));
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                shown.filter(text.toString());
                none.setVisibility(shown.getCount() == 0 ? View.VISIBLE : View.GONE);
            }
        });
        picker.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        picker.show();
    }

    /** The widgets that match what was typed, each with its picture. */
    private final class PreviewList extends BaseAdapter {
        private final List<AppWidgetProviderInfo> all;
        private List<AppWidgetProviderInfo> widgets;

        PreviewList(List<AppWidgetProviderInfo> all) {
            this.all = all;
            this.widgets = all;
        }

        /** Keeps the widgets whose app or name contains the typed text. Empty text keeps all. */
        void filter(String typed) {
            if (typed.trim().isEmpty()) {
                widgets = all;
            } else {
                List<AppWidgetProviderInfo> matching = new ArrayList<>();
                for (AppWidgetProviderInfo info : all) {
                    if (Search.matches(labelOf(info), typed)) {
                        matching.add(info);
                    }
                }
                widgets = matching;
            }
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return widgets.size();
        }

        @Override
        public AppWidgetProviderInfo getItem(int position) {
            return widgets.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            View row = reused != null ? reused
                    : LayoutInflater.from(home).inflate(R.layout.widget_pick_row, parent, false);
            AppWidgetProviderInfo info = widgets.get(position);
            ((TextView) row.findViewById(R.id.widget_name))
                    .setText(info.loadLabel(home.getPackageManager()));
            ((TextView) row.findViewById(R.id.widget_app)).setText(home.getString(
                    R.string.widget_size_dp, Math.round(info.minWidth / dp),
                    Math.round(info.minHeight / dp)) + "  \u00b7  " + appLabel(info));
            ((ImageView) row.findViewById(R.id.preview)).setImageDrawable(previewOf(info));
            return row;
        }
    }

    /**
     * The picture the widget's app made to show what it looks like. Apps are not obliged to make
     * one, so the app's icon stands in, and nothing at all if even that cannot be loaded.
     */
    private Drawable previewOf(AppWidgetProviderInfo info) {
        try {
            Drawable preview = info.loadPreviewImage(home, 0);
            return preview != null ? preview : info.loadIcon(home, 0);
        } catch (RuntimeException broken) {
            // One app's broken picture must not stop the list from opening.
            return null;
        }
    }

    private String appLabel(AppWidgetProviderInfo info) {
        String packageName = info.provider.getPackageName();
        try {
            return home.getPackageManager().getApplicationLabel(
                    home.getPackageManager().getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException hidden) {
            return packageName;
        }
    }

    /** "App: widget", so widgets of one app sit together in the list, and a search finds either. */
    private String labelOf(AppWidgetProviderInfo info) {
        return appLabel(info) + ": " + info.loadLabel(home.getPackageManager());
    }
}
