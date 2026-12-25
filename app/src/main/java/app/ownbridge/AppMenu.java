// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Process;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * What a long press on an app offers, in two boxes side by side: the app's own shortcuts (only while OwnBridge is the home screen,
 * as Android only shows them to that), pin, bottom bar, the desktop, rename, hide, a link to its
 * page in the Play Store, uninstall and app info. The owner can switch off hide, the Play Store link
 * and uninstall.
 */
final class AppMenu {
    private static final int PIN = 1;
    private static final int BAR = 2;
    private static final int HIDE = 3;
    private static final int STORE = 4;
    private static final int UNINSTALL = 5;
    private static final int INFO = 6;
    private static final int DESKTOP = 7;
    private static final int RENAME = 8;
    /** The app's own shortcuts take the ids from here on. */
    private static final int SHORTCUT = 100;
    /** Android's own launcher shows four. */
    private static final int MAX_SHORTCUTS = 4;
    /** How far the shortcuts box is moved from the menu's colour towards the text colour. */
    /** The main box is at least this wide. The shortcuts box is as wide as its longest line. */
    private static final int MENU_MIN_DP = 150;
    private static final float SHORTCUT_SHADE = 0.12f;

    private final Activity home;
    private final PinStore store;
    private final LookStore look;
    private final AppList appList;
    private final Supplier<Set<String>> installed;
    private final IntSupplier pinnedCapacity;
    private final Desktop desktop;
    private final Runnable redraw;
    private final Runnable reload;

    /** @param reload reads the list of apps again, which a new name needs */
    AppMenu(Activity home, PinStore store, LookStore look, AppList appList,
            Supplier<Set<String>> installed, IntSupplier pinnedCapacity, Desktop desktop,
            Runnable redraw, Runnable reload) {
        this.home = home;
        this.store = store;
        this.look = look;
        this.appList = appList;
        this.installed = installed;
        this.pinnedCapacity = pinnedCapacity;
        this.desktop = desktop;
        this.redraw = redraw;
        this.reload = reload;
    }

    /** One line of the menu: what it does and what it says. */
    private static final class Entry {
        final int id;
        final CharSequence label;

        Entry(int id, CharSequence label) {
            this.id = id;
            this.label = label;
        }
    }

    /**
     * Opens the menu and hands it back, so a caller can close it again. The menu is two boxes side
     * by side: the app's own shortcuts (when there are any) and the things OwnBridge does with the
     * app. The shortcuts box is a different shade of the menu's own colour.
     */
    PopupWindow show(View anchor, AppEntry app) {
        boolean pinned = store.pinned().contains(app.key);
        boolean inBar = store.bar().contains(app.key);
        boolean hidden = store.hidden().contains(app.key);
        boolean onDesktop = desktop.has(app.key);
        List<ShortcutInfo> shortcuts = shortcutsOf(app);
        List<Entry> shortcutLines = new ArrayList<>();
        for (int i = 0; i < shortcuts.size(); i++) {
            shortcutLines.add(new Entry(SHORTCUT + i, shortcuts.get(i).getShortLabel()));
        }
        List<Entry> lines = new ArrayList<>();
        if (pinnedCapacity.getAsInt() > 0) { // With no pinned rows, the owner could not see what it did.
            lines.add(new Entry(PIN, home.getString(pinned ? R.string.unpin : R.string.pin)));
        }
        lines.add(new Entry(BAR, home.getString(
                inBar ? R.string.remove_from_bar : R.string.add_to_bar)));
        lines.add(new Entry(DESKTOP, home.getString(
                onDesktop ? R.string.remove_from_desktop : R.string.add_to_desktop)));
        lines.add(new Entry(RENAME, home.getString(R.string.rename)));
        if (look.menuEntry(LookStore.MENU_HIDE)) {
            lines.add(new Entry(HIDE, home.getString(hidden ? R.string.unhide : R.string.hide)));
        }
        if (look.menuEntry(LookStore.MENU_STORE)) {
            lines.add(new Entry(STORE, home.getString(R.string.play_store_page)));
        }
        if (look.menuEntry(LookStore.MENU_UNINSTALL) && canUninstall(app)) {
            lines.add(new Entry(UNINSTALL, home.getString(R.string.uninstall)));
        }
        lines.add(new Entry(INFO, home.getString(R.string.app_info)));
        IntConsumer pick = chosen -> {
            if (chosen >= SHORTCUT) {
                startShortcut(shortcuts.get(chosen - SHORTCUT));
            } else if (chosen == PIN) {
                KeyList list = store.pinned();
                if (change(list, app.key, pinned, pinnedCapacity.getAsInt(), R.string.pinned_full)) {
                    store.savePinned(list);
                }
            } else if (chosen == BAR) {
                BarPlaces bar = store.bar();
                if (inBar) {
                    bar.remove(app.key);
                    store.saveBar(bar);
                } else {
                    if (bar.add(app.key, installed.get())) {
                        store.saveBar(bar);
                    } else {
                        Toast.makeText(home, R.string.bar_full, Toast.LENGTH_SHORT).show();
                    }
                }
            } else if (chosen == DESKTOP) {
                if (onDesktop) {
                    desktop.remove(app);
                } else {
                    desktop.add(app);
                }
            } else if (chosen == RENAME) {
                askName(app);
                return; // The list is drawn again once a name is chosen.
            } else if (chosen == HIDE) {
                hide(app.key, !hidden);
            } else if (chosen == STORE) {
                openStorePage(app);
            } else if (chosen == UNINSTALL) {
                uninstall(app);
            } else {
                appList.showInfo(app);
            }
            redraw.run();
        };
        PopupWindow[] window = new PopupWindow[1];
        int base = home.getColor(R.color.art_ground);
        int text = home.getColor(R.color.text);
        LinearLayout row = new LinearLayout(home);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(column(lines, null, MENU_MIN_DP, base, text, window, pick));
        if (!shortcutLines.isEmpty()) {
            View box = column(shortcutLines, home.getString(R.string.shortcuts), 0,
                    blend(base, text, SHORTCUT_SHADE), text, window, pick);
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gap.leftMargin = Math.round(6 * home.getResources().getDisplayMetrics().density);
            row.addView(box, gap);
        }
        PopupWindow popup = new PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        window[0] = popup;
        // Below the app when there is room, above it when not, and never off the screen: a plain
        // drop down is cut off near the bottom, which hid the lines of the menu.
        Rect visible = new Rect();
        anchor.getWindowVisibleDisplayFrame(visible);
        row.measure(View.MeasureSpec.makeMeasureSpec(visible.width(), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.UNSPECIFIED);
        int width = row.getMeasuredWidth();
        int height = row.getMeasuredHeight();
        // The window is exactly as big as measured here. Left to wrap its content it was laid out
        // narrower than this, which cut the shortcut names short.
        popup.setWidth(width);
        popup.setHeight(height);
        int[] at = new int[2];
        anchor.getLocationOnScreen(at);
        int x = Math.max(visible.left, Math.min(at[0], visible.right - width));
        int y = at[1] + anchor.getHeight();
        boolean above = false;
        if (y + height > visible.bottom) {
            y = at[1] - height;
            above = true;
        }
        // Opening upwards, the boxes hang from the app, so the shorter one sits at the bottom.
        row.setGravity(above ? Gravity.BOTTOM : Gravity.TOP);
        y = Math.max(visible.top, Math.min(y, visible.bottom - height));
        popup.showAtLocation(anchor, Gravity.TOP | Gravity.START, x, y);
        return popup;
    }

    /** One box of the menu: a rounded block of lines on this colour. */
    private View column(List<Entry> lines, String header, int minWidthDp, int colour,
            int textColour, PopupWindow[] window, IntConsumer pick) {
        float density = home.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(home);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(colour);
        shape.setCornerRadius(20 * density);
        box.setBackground(shape);
        box.setElevation(6 * density);
        int pad = Math.round(8 * density);
        box.setPadding(0, pad, 0, pad);
        if (header != null) {
            TextView title = new TextView(home);
            title.setText(header);
            title.setTextColor(textColour);
            title.setAlpha(0.7f);
            title.setTextSize(12);
            title.setPaintFlags(title.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            title.setPadding(Math.round(16 * density), Math.round(4 * density),
                    Math.round(16 * density), Math.round(4 * density));
            box.addView(title);
        }
        for (Entry line : lines) {
            TextView item = new TextView(home);
            item.setText(line.label);
            item.setTextColor(textColour);
            item.setTextSize(16);
            item.setSingleLine(true);
            item.setEllipsize(TextUtils.TruncateAt.END);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setMinHeight(Math.round(48 * density));
            item.setMinWidth(Math.round(minWidthDp * density));
            item.setMaxWidth(Math.round(220 * density));
            item.setPadding(Math.round(16 * density), 0, Math.round(16 * density), 0);
            item.setOnClickListener(view -> {
                if (window[0] != null) {
                    window[0].dismiss();
                }
                pick.accept(line.id);
            });
            box.addView(item);
        }
        return box;
    }

    /** {@code from} moved this share of the way towards {@code to}, fully opaque. */
    private static int blend(int from, int to, float share) {
        int red = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * share);
        int green = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * share);
        int blue = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * share);
        return Color.rgb(red, green, blue);
    }

    /**
     * The app's own shortcuts (a new message, a new tab, ...), best ranked first. Android only
     * hands them to the home screen, so this is empty until OwnBridge is the default home. Reading
     * them must never stop the menu opening, so any refusal gives an empty list.
     */
    private List<ShortcutInfo> shortcutsOf(AppEntry app) {
        LauncherApps apps = home.getSystemService(LauncherApps.class);
        try {
            if (!apps.hasShortcutHostPermission()) {
                return Collections.emptyList();
            }
            LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery()
                    .setPackage(app.component.getPackageName())
                    .setActivity(app.component)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED);
            List<ShortcutInfo> found = apps.getShortcuts(query, app.user);
            if (found == null) {
                return Collections.emptyList();
            }
            List<ShortcutInfo> usable = new ArrayList<>();
            for (ShortcutInfo each : found) {
                if (each.isEnabled() && each.getShortLabel() != null) {
                    usable.add(each);
                }
            }
            usable.sort((a, b) -> Integer.compare(a.getRank(), b.getRank()));
            return new ArrayList<>(usable.subList(0, Math.min(MAX_SHORTCUTS, usable.size())));
        } catch (SecurityException | IllegalStateException refused) {
            return Collections.emptyList();
        }
    }

    private void startShortcut(ShortcutInfo shortcut) {
        try {
            home.getSystemService(LauncherApps.class).startShortcut(shortcut, null, null);
        } catch (ActivityNotFoundException | SecurityException | IllegalStateException refused) {
            Toast.makeText(home, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }

    /** Asks for a new name. Empty gives the app back the name it came with. */
    private void askName(AppEntry app) {
        EditText field = new EditText(home);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setSingleLine(true);
        field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setText(app.label);
        field.setSelectAllOnFocus(true);
        field.setHint(app.originalLabel);
        AlertDialog dialog = new AlertDialog.Builder(home)
                .setTitle(R.string.rename)
                .setView(field)
                .setPositiveButton(android.R.string.ok, (shown, which) -> {
                    AppNames names = store.names();
                    names.set(app.key, field.getText().toString());
                    store.saveNames(names);
                    reload.run();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
    }

    /** Whether the uninstall bin is offered for this app: the owner has not switched uninstall off, and it can be removed. */
    boolean offersUninstall(AppEntry app) {
        return look.menuEntry(LookStore.MENU_UNINSTALL) && canUninstall(app);
    }

    private void hide(String key, boolean hide) {
        KeyList list = store.hidden();
        if (hide) {
            list.add(key);
            if (pinnedCapacity.getAsInt() > 0) { // With no pinned rows, the owner would lose a pin unseen.
                KeyList pinned = store.pinned();
                pinned.remove(key);
                store.savePinned(pinned);
            }
        } else {
            list.remove(key);
        }
        store.saveHidden(list);
    }

    /**
     * Takes the app off the list, or adds it. False when there is no room: the list already holds
     * as many apps of this phone as {@code limit}, which may be fewer than are stored.
     */
    private boolean change(KeyList list, String key, boolean remove, int limit, int fullMessage) {
        if (remove) {
            list.remove(key);
            return true;
        }
        // Only what the owner can see counts. The others keep their place while there is room.
        if (list.countOf(installed.get()) < limit) {
            list.makeRoom(installed.get());
            if (list.add(key)) {
                return true;
            }
        }
        Toast.makeText(home, fullMessage, Toast.LENGTH_SHORT).show();
        return false;
    }

    /**
     * Only an app the owner installed in their own profile can be uninstalled from here. A system
     * app cannot be removed, and another profile's apps would need a different request.
     */
    private boolean canUninstall(AppEntry app) {
        if (!app.user.equals(Process.myUserHandle())) {
            return false;
        }
        try {
            ApplicationInfo info = home.getPackageManager()
                    .getApplicationInfo(app.component.getPackageName(), 0);
            return (info.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (PackageManager.NameNotFoundException gone) {
            return false;
        }
    }

    /** Android asks the owner to confirm, and the app list reloads by itself once it is gone. */
    void uninstall(AppEntry app) {
        Intent ask = new Intent(Intent.ACTION_DELETE,
                Uri.fromParts("package", app.component.getPackageName(), null));
        start(ask);
    }

    /** The Play Store app if there is one, otherwise the same page in a browser. */
    private void openStorePage(AppEntry app) {
        String name = app.component.getPackageName();
        Uri inStore = new Uri.Builder().scheme("market").authority("details")
                .appendQueryParameter("id", name).build();
        try {
            home.startActivity(new Intent(Intent.ACTION_VIEW, inStore));
        } catch (ActivityNotFoundException noStore) {
            Uri onWeb = new Uri.Builder().scheme("https").authority("play.google.com")
                    .appendPath("store").appendPath("apps").appendPath("details")
                    .appendQueryParameter("id", name).build();
            start(new Intent(Intent.ACTION_VIEW, onWeb));
        }
    }

    private void start(Intent intent) {
        try {
            home.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException refused) {
            Toast.makeText(home, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }
}
