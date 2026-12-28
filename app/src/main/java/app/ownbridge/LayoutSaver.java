// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Gathers the layout and settings into a {@link LayoutFile}, and writes that where the owner chose.
 * It only reads what is saved and changes none of it.
 *
 * <p>Left out on purpose: which apps are opened most (it shows the owner's habits), undo histories, a
 * removed tab that could still come back, and everything in locked storage.
 */
final class LayoutSaver {
    /** What was found on reading a file that was just written. */
    enum ReadBack { SAME, DIFFERENT, NO_ANSWER }

    /** What came of gathering: the file, and how many things had to stay behind. */
    static final class Gathered {
        final LayoutFile file = new LayoutFile();
        /** Of an app or a profile that is no longer on the phone, so nothing says what they were. */
        int leftOut;
    }

    private static final int READ_TRIES = 5;
    private static final int READ_AGAIN_MS = 1000;

    private final Context context;
    private final Profiles profiles;

    LayoutSaver(Context context) {
        this.context = context;
        profiles = new Profiles(context);
    }

    // ---- Gathering -----------------------------------------------------------------------

    Gathered gather(String saved) {
        Gathered all = new Gathered();
        all.file.saved = saved;
        LookStore look = new LookStore(context);
        all.file.settings.putAll(look.forFile());
        TabStore tabs = new TabStore(context, look);
        all.file.tabs.addAll(tabs.book().own());
        all.file.order.addAll(tabs.allIds());
        all.file.off = tabs.offIds();
        gatherApps(all);
        WidgetStore store = new WidgetStore(context);
        gatherPlace(all, store, WidgetLayout.DESKTOP);
        for (String each : tabs.allIds()) { // Also those that are off, or their widgets would be lost.
            gatherPlace(all, store, each);
        }
        return all;
    }

    private void gatherApps(Gathered all) {
        PinStore pins = new PinStore(context);
        for (String key : pins.pinned().keys()) {
            with(all, key, all.file.pinned::add);
        }
        BarPlaces bar = pins.bar();
        for (int i = 0; i < BarPlaces.PLACES; i++) {
            int place = i;
            if (bar.at(place) != null) {
                with(all, bar.at(place), app -> all.file.bar.put(place, app));
            }
        }
        for (String key : pins.hidden().keys()) {
            with(all, key, all.file.hidden::add);
        }
        pins.names().all().forEach((key, name) -> with(all, key, app -> all.file.names.put(app, name)));
    }

    private void with(Gathered all, String key, Consumer<LayoutFile.Part> add) {
        LayoutFile.Part app = profiles.partOf(key);
        if (app == null) {
            all.leftOut++;
        } else {
            add.accept(app);
        }
    }

    private void gatherPlace(Gathered all, WidgetStore store, String place) {
        for (WidgetLayout.Placement each : store.history(place).current().in(place)) {
            LayoutFile.Cells cells = new LayoutFile.Cells(each.col, each.row, each.cols, each.rows);
            if (each.isApp()) {
                with(all, each.appKey, app -> all.file.icons.add(new LayoutFile.Icon(app, cells)));
                continue;
            }
            if (WidgetStore.isTile(each.id)) {
                gatherTile(all, store.tile(each.id), each, cells);
                continue;
            }
            AppWidgetProviderInfo info = AppWidgetManager.getInstance(context).getAppWidgetInfo(each.id);
            String profile = info == null ? null : profiles.nameOf(info.getProfile());
            if (profile == null || !LayoutFile.isComponent(info.provider.flattenToString())) {
                all.leftOut++;
                continue;
            }
            all.file.widgets.add(new LayoutFile.Widget(place, each.heightDp, cells,
                    new LayoutFile.Part(profile, info.provider.flattenToString()),
                    info.loadLabel(context.getPackageManager())));
        }
    }

    /** A widget of an earlier file that was not set up yet goes on to the next file. */
    private void gatherTile(Gathered all, WidgetStore.Tile tile, WidgetLayout.Placement placed,
            LayoutFile.Cells cells) {
        String profile = tile == null ? null : profiles.nameOf(tile.profile);
        if (profile == null || !LayoutFile.isComponent(tile.component)) {
            all.leftOut++;
            return;
        }
        all.file.widgets.add(new LayoutFile.Widget(placed.place, placed.heightDp, cells,
                new LayoutFile.Part(profile, tile.component), tile.label));
    }

    // ---- Writing -------------------------------------------------------------------------

    /**
     * Writes the bytes to where the owner chose. The place belongs to another app (Android's files, a
     * cloud drive), so whatever it throws is a failure to save.
     */
    void write(Uri where, byte[] bytes) throws IOException {
        try (OutputStream out = open(where)) {
            out.write(bytes);
        } catch (RuntimeException broken) {
            throw new IOException(broken);
        }
    }

    /**
     * Reads back what was written and compares. A cloud drive may need a moment after the file is
     * closed, so it is asked a few times.
     */
    ReadBack readBack(Uri where, byte[] bytes) {
        ReadBack last = ReadBack.NO_ANSWER;
        for (int tries = 0; tries < READ_TRIES; tries++) {
            if (tries > 0) {
                SystemClock.sleep(READ_AGAIN_MS);
            }
            try {
                if (Arrays.equals(bytes, read(where))) {
                    return ReadBack.SAME;
                }
                last = ReadBack.DIFFERENT;
            } catch (IOException | RuntimeException notYet) {
                last = ReadBack.NO_ANSWER; // Asked again, or given up below.
            }
        }
        return last;
    }

    /** "wt" also cuts off what is left of a longer file under the same name. Not every place knows it. */
    private OutputStream open(Uri where) throws IOException {
        ContentResolver files = context.getContentResolver();
        OutputStream out;
        try {
            out = files.openOutputStream(where, "wt");
        } catch (IOException | RuntimeException unknown) {
            out = files.openOutputStream(where, "w");
        }
        return there(out);
    }

    /** Stops soon after the most a layout file can be, whatever the place goes on sending. */
    byte[] read(Uri where) throws IOException {
        try (InputStream in = there(context.getContentResolver().openInputStream(where))) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] piece = new byte[8192];
            int read;
            while (all.size() <= LayoutFile.MOST_BYTES && (read = in.read(piece)) >= 0) {
                all.write(piece, 0, read);
            }
            return all.toByteArray();
        }
    }

    private static <T> T there(T stream) throws IOException {
        if (stream == null) {
            throw new IOException("The place did not answer");
        }
        return stream;
    }
}
