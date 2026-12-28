// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.net.Uri;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads a layout file, says in words what it would do, and hands it to {@link LayoutSwap}. The file may
 * come from anyone, so it is read by {@link LayoutFile#parse}, which trusts nothing in it.
 */
final class LayoutLoader {
    /** A file that was read, and what the owner has to know before it is used. */
    static final class Preview {
        final LayoutFile file;
        final String words;

        Preview(LayoutFile file, String words) {
            this.file = file;
            this.words = words;
        }
    }

    private final Context context;
    private final Profiles profiles;
    private final LayoutSwap swap;

    LayoutLoader(Context context) {
        this.context = context;
        profiles = new Profiles(context);
        swap = new LayoutSwap(context);
    }

    /** Reads the file and changes nothing. Slow: not for the main thread. */
    Preview read(Uri where) throws IOException, LayoutFile.Refused {
        byte[] bytes;
        try {
            bytes = new LayoutSaver(context).read(where);
        } catch (RuntimeException broken) {
            throw new IOException(broken); // The place belongs to another app, which may throw anything.
        }
        LayoutFile file = LayoutFile.parse(bytes);
        return new Preview(file, describe(file));
    }

    /** Asks for this layout. The home screen puts it in place. False if it could not be written down. */
    boolean load(LayoutFile file, long now) {
        LayoutNext next = nextFor(file);
        return swap.load(new LayoutSwap.Contents(next.look, next.pins, next.widgets), now);
    }

    private LayoutNext nextFor(LayoutFile file) {
        List<LayoutNext.OnPhone> onPhone = widgetsOnPhone();
        Set<Integer> known = swap.current().widgetIds();
        known.addAll(swap.heldIds());
        known.addAll(swap.lettingGo());
        int lowest = 0;
        for (int id : known) {
            lowest = Math.min(lowest, id);
        }
        return new LayoutNext(file, context.getSharedPreferences("look", Context.MODE_PRIVATE).getAll(),
                profiles::numberOf, onPhone, lowest - 1);
    }

    /**
     * The widgets in the layout, in its older versions, and in the layout from before the last load, but
     * only those that Android still knows. The last are for an owner who loads the wrong file first.
     */
    private List<LayoutNext.OnPhone> widgetsOnPhone() {
        WidgetStore store = new WidgetStore(context);
        Map<Integer, LayoutFile.Part> providers = new HashMap<>();
        List<LayoutNext.OnPhone> found = new ArrayList<>();
        for (String place : store.placesWithHistory()) {
            addWidgets(found, store.history(place), true, providers);
        }
        for (LayoutHistory each : swap.undoHistories()) {
            addWidgets(found, each, false, providers);
        }
        return found;
    }

    private void addWidgets(List<LayoutNext.OnPhone> found, LayoutHistory history, boolean isNow,
            Map<Integer, LayoutFile.Part> providers) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int version = 0; version < history.labels().size(); version++) {
            for (WidgetLayout.Placement each : history.at(version).all()) {
                if (each.isApp() || WidgetStore.isTile(each.id)) {
                    continue;
                }
                if (!providers.containsKey(each.id)) {
                    providers.put(each.id, providerOf(manager.getAppWidgetInfo(each.id)));
                }
                if (providers.get(each.id) != null) {
                    found.add(new LayoutNext.OnPhone(each, providers.get(each.id),
                            isNow && version == history.position()));
                }
            }
        }
    }

    private LayoutFile.Part providerOf(AppWidgetProviderInfo info) {
        String profile = info == null ? null : profiles.nameOf(info.getProfile());
        return profile == null ? null : new LayoutFile.Part(profile, info.provider.flattenToString());
    }

    // ---- In words ------------------------------------------------------------------------

    /**
     * What the file would do. Every app it renames or hides is named by the name it came with and by
     * its package, because a file made to mislead could call one app by the name of another.
     */
    private String describe(LayoutFile file) {
        Map<LayoutFile.Part, String> installed = new HashMap<>();
        for (AppEntry each : new AppList(context).load()) {
            LayoutFile.Part app = profiles.partOf(each.key);
            if (app != null) {
                installed.put(app, OneLine.fromFile(each.originalLabel, AppNames.MAX_LENGTH));
            }
        }
        LayoutNext next = nextFor(file);
        List<String> parts = new ArrayList<>();
        if (file.saved.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}, OwnBridge [0-9.]{1,20}")) {
            // Only in the form that OwnBridge writes. Anything else could be a message to the owner.
            parts.add(context.getString(R.string.layout_file_saved, file.saved));
        }
        parts.add(context.getString(R.string.layout_saved_holds, file.widgets.size(), file.icons.size(),
                file.pinned.size(), file.tabs.size()));
        int tooMany = next.pinsTooMany();
        if (tooMany > 0) { // From an older OwnBridge, which kept pins that did not fit.
            parts.add(context.getString(R.string.pinned_rows_too_many, tooMany));
        }
        if ("off".equals(file.settings.get("bar.on"))) {
            parts.add(context.getString(R.string.layout_file_bar_off));
        }
        int off = tabsOff(file);
        if (off > 0) {
            parts.add(context.getString(R.string.layout_file_tabs_off, off));
        }
        if (next.tiles > 0) {
            parts.add(context.getString(R.string.layout_file_tiles, next.tiles));
        }
        int missing = missing(file, installed.keySet());
        if (missing > 0) {
            parts.add(context.getString(R.string.layout_file_missing, missing));
        }
        if (next.leftOut + file.skipped > 0) {
            parts.add(context.getString(R.string.layout_file_left_out, next.leftOut + file.skipped));
        }
        if (!file.names.isEmpty()) {
            StringBuilder names = new StringBuilder(context.getString(R.string.layout_file_renames));
            file.names.forEach((app, name) -> names.append('\n').append(
                    context.getString(R.string.layout_file_rename, nameOf(app, installed), OneLine.inQuotes(name))));
            parts.add(names.toString());
        }
        if (!file.hidden.isEmpty()) {
            StringBuilder hidden = new StringBuilder(context.getString(R.string.layout_file_hides));
            for (LayoutFile.Part each : file.hidden) {
                hidden.append('\n').append(nameOf(each, installed));
            }
            parts.add(hidden.toString());
        }
        return String.join("\n\n", parts);
    }

    /** How many tabs will be off. A file of an older build does not say, but not all may fit on the bar. */
    private static int tabsOff(LayoutFile file) {
        List<String> all = new ArrayList<>();
        for (Drawer each : Drawer.values()) {
            if (each.isFixed()) {
                all.add(each.name());
            }
        }
        file.tabs.forEach(each -> all.add(each.id));
        return TabsOff.of(all, Drawer::isFixed, file.off == null ? null : String.join(",", file.off)).size();
    }

    private String nameOf(LayoutFile.Part app, Map<LayoutFile.Part, String> installed) {
        String packageName = app.component.substring(0, app.component.indexOf('/'));
        String label = installed.get(app);
        return label == null ? context.getString(R.string.layout_file_not_here, packageName)
                : label + " (" + packageName + ")";
    }

    private static int missing(LayoutFile file, Set<LayoutFile.Part> installed) {
        Set<LayoutFile.Part> all = new HashSet<>(file.pinned);
        all.addAll(file.bar.values());
        for (LayoutFile.Icon each : file.icons) {
            all.add(each.app);
        }
        all.removeAll(installed);
        return all.size();
    }
}
