// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Draws a list of apps as icons with names. */
final class AppGrid extends BaseAdapter {
    private List<AppEntry> apps = new ArrayList<>();

    /** Places to draw even when there are fewer apps, so empty ones can show a plus. */
    private int slots;
    private int iconPercent = IconSize.STANDARD_PERCENT;
    private float density = 1f;
    private boolean showNames = true;
    /** The app drawn as an empty gap, while a finger carries it about the pinned places. */
    private String gapKey;

    /** The icon size is a percentage, and is made smaller where the columns are too narrow for it. */
    void look(int newIconPercent, float newDensity, boolean newShowNames) {
        iconPercent = newIconPercent;
        density = newDensity;
        showNames = newShowNames;
        notifyDataSetChanged();
    }

    void show(List<AppEntry> newApps) {
        show(newApps, 0);
    }

    /** Shows the apps, then a faint plus in each of the places up to {@code places} left over. */
    void show(List<AppEntry> newApps, int places) {
        apps = newApps;
        slots = places;
        gapKey = null;
        notifyDataSetChanged();
    }

    /** Leaves the place of this app empty (null puts it back), so a carried app has somewhere to land. */
    void leaveGap(String key) {
        gapKey = key;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return Math.max(apps.size(), slots);
    }

    /** The app at this place, or null for an empty place. */
    @Override
    public AppEntry getItem(int position) {
        return position < apps.size() ? apps.get(position) : null;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View reused, ViewGroup parent) {
        View cell = reused != null ? reused
                : LayoutInflater.from(parent.getContext()).inflate(R.layout.app_cell, parent, false);
        AppEntry app = getItem(position);
        int iconPixels = IconSize.pixels(iconPercent, density, columnWidth(parent));
        ImageView icon = cell.findViewById(R.id.icon);
        TextView label = cell.findViewById(R.id.label);
        if (app == null) {
            // A reused cell may have held an app, so everything it set is set again below.
            icon.setImageResource(R.drawable.ic_empty_slot);
            icon.setImageAlpha(110);
            icon.getLayoutParams().width = iconPixels;
            icon.getLayoutParams().height = iconPixels;
            icon.requestLayout();
            label.setText("");
            label.setVisibility(showNames ? View.INVISIBLE : View.GONE);
            cell.setContentDescription(parent.getContext().getString(R.string.empty_place));
            cell.setAlpha(1f);
            icon.setAlpha(1f);
            label.setAlpha(1f);
            cell.setBackground(null);
            return cell;
        }
        icon.setImageAlpha(255);
        // A drawable shared between two places would be resized by both, so each gets a copy.
        icon.setImageDrawable(app.icon.getConstantState() == null
                ? app.icon : app.icon.getConstantState().newDrawable());
        icon.getLayoutParams().width = iconPixels;
        icon.getLayoutParams().height = iconPixels;
        icon.requestLayout();
        label.setText(app.label);
        label.setVisibility(showNames ? View.VISIBLE : View.GONE);
        cell.setContentDescription(app.label);
        // The gap shows no icon and no name, only the white box that says where the app will land.
        boolean gap = app.key.equals(gapKey);
        cell.setAlpha(1f);
        icon.setAlpha(gap ? 0f : 1f);
        label.setAlpha(gap ? 0f : 1f);
        cell.setBackground(gap ? dropBox(density) : null);
        return cell;
    }

    /** The white box round the place a carried app will land, like the one on the desktop. */
    private static GradientDrawable dropBox(float density) {
        GradientDrawable box = new GradientDrawable();
        box.setCornerRadius(8 * density);
        box.setStroke(Math.round(2 * density), 0xFFFFFFFF);
        return box;
    }

    /** How wide a column is, or 0 when the grid has not worked it out yet. */
    private static int columnWidth(ViewGroup parent) {
        return parent instanceof GridView ? ((GridView) parent).getColumnWidth() : 0;
    }
}
