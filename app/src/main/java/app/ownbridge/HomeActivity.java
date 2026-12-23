// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.SearchManager;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.LauncherApps;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The home screen: the wallpaper, the bottom bar, and the panel of apps above it. */
public class HomeActivity extends LookedActivity {
    /** What the app button has opened. Each press moves one step along. */
    private enum Panel { CLOSED, PINNED, ALL }

    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AppGrid grid = new AppGrid();
    private final AppGrid mostUsed = new AppGrid();

    private AppList appList;
    private PinStore store;
    private LookStore look;
    private InfoStrip infoStrip;
    private EditText search;
    private AppMenu appMenu;
    private TabDrawers drawers;
    private WidgetDesk desk;
    private Desktop desktop;
    private PanelCarry carry;
    private PinnedDrop pinnedDrop;
    /** Whether the full list was at its top when the finger went down. */
    private boolean listAtTop = true;
    private List<AppEntry> apps = new ArrayList<>();
    private Panel panel = Panel.CLOSED;
    /** The dark or light choice this screen was made with. A change in settings remakes it. */
    /** The look this screen was drawn in: dark, light or follow the phone (never "by time of day"). */
    private int shownTheme;
    /** Redraws the screen when the time of day changes the look. */
    private final Runnable lookChanged = this::recreate;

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

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.home);
        appList = new AppList(this);
        store = new PinStore(this);

        look = new LookStore(this);
        shownTheme = look.lookNow();
        search = findViewById(R.id.search);
        infoStrip = new InfoStrip(this);
        showVersion();
        TabStore tabs = new TabStore(this, look);
        DesktopGrid desktopGrid = findViewById(R.id.desktop_grid);
        desk = new WidgetDesk(this, desktopGrid, new WidgetStore(this), tabs, this::drawWidgets);
        desktop = new Desktop(this, desktopGrid, desk, look, key -> byKey().get(key), this::open,
                (view, app) -> appMenu.show(view, app));
        appMenu = new AppMenu(this, store, look, appList, () -> byKey().keySet(),
                look::pinnedCapacity, desktop, this::redraw, this::reload);
        DropBins bins = new DropBins(this);
        desktop.useBins(bins, appMenu);
        desk.useBins(bins);
        BarDrop barDrop = new BarDrop(desktop, store, () -> byKey().keySet(),
                this::drawBar, findViewById(R.id.bar_1), findViewById(R.id.bar_2),
                findViewById(R.id.bar_3), findViewById(R.id.bar_4));
        desktop.useBar(barDrop);
        pinnedDrop = new PinnedDrop(this, barDrop, store, look::pinnedCapacity, pinnedHost());
        desktop.usePins(pinnedDrop);
        // An app lifted from the bottom bar is moved, not copied: dropped anywhere but on the bar
        // (the desktop, the pinned places), it leaves its place. After a drop on the pinned places
        // the panel stays, so apps can be put in order one after another. After any other drop the
        // list closes.
        carry = new PanelCarry(this, pinnedDrop, (view, app) -> appMenu.show(view, app),
                (app, screenX, screenY, fromBarPlace) -> {
                    if (fromBarPlace >= 0 && barDrop.placeAt(screenX, screenY) < 0) {
                        leaveBar(app, fromBarPlace);
                    }
                    if (!pinnedDrop.keepsPanelOpen()) {
                        showPanel(Panel.CLOSED);
                    }
                });
        desktop.useCarryOrigin(carry::fromBarPlace);
        drawers = new TabDrawers(this, look, tabs, desk);
        desktop.useTabs(findViewById(R.id.floating_bar));
        drawers.onChange(this::showDesktop);
        desktop.onCarry(this::carrying);
        carry.onCarry(this::carrying);
        drawWidgets();

        setUpGrid(findViewById(R.id.grid), grid);
        setUpGrid(findViewById(R.id.most_used), mostUsed);
        setUpSearch();
        setUpGestures();

        // The button goes round: closed, pinned, all apps, closed.
        findViewById(R.id.app_button).setOnClickListener(view -> {
            if (panel == Panel.ALL) {
                showPanel(Panel.CLOSED);
            } else {
                openFurther();
            }
        });
        findViewById(R.id.panel_close).setOnClickListener(view -> showPanel(Panel.CLOSED));
        findViewById(R.id.web_search).setOnClickListener(view -> searchWeb());
        findViewById(R.id.make_default).setOnClickListener(view -> askToBeHome());
        keepClearOfSystemBars(findViewById(R.id.screen));
    }

    @Override
    protected void onStart() {
        super.onStart();
        getSystemService(LauncherApps.class).registerCallback(appsChanged, main);
        desk.start();
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (look.lookNow() != shownTheme) {
            recreate(); // Dark or light was changed in settings, or the time of day changed it.
            return;
        }
        scheduleLookChange();
        desk.adoptArrived();
        redraw(); // Settings may have changed the icons, the rows or the menus.
        drawers.refreshBar(); // Or the bar.
        RoleManager roles = getSystemService(RoleManager.class);
        findViewById(R.id.make_default).setVisibility(
                roles.isRoleHeld(RoleManager.ROLE_HOME) ? View.GONE : View.VISIBLE);
    }

    /** With "By time of day" chosen, redraws at the minute day or night starts, if the screen is still on. */
    private void scheduleLookChange() {
        main.removeCallbacks(lookChanged);
        if (look.theme() != LookStore.BY_TIME) {
            return;
        }
        int now = LookStore.minuteOfDayNow();
        int minutes = DayNight.minutesUntilChange(now, look.dayStarts(), look.nightStarts());
        if (minutes > 0) {
            // Counted from the start of this minute, so a second into it leaves a second less.
            long intoMinute = java.util.Calendar.getInstance().get(java.util.Calendar.SECOND) * 1000L;
            main.postDelayed(lookChanged, minutes * 60_000L - intoMinute + 500);
        }
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(lookChanged);
        super.onPause();
    }

    @Override
    protected void onStop() {
        getSystemService(LauncherApps.class).unregisterCallback(appsChanged);
        carry.cancel();
        desk.stopEditing();
        desk.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        background.shutdown();
        super.onDestroy();
    }

    /** Pressing the phone's home button while already home closes the panel. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        desk.stopEditing();
        drawers.close();
        showPanel(Panel.CLOSED);
    }

    /** Back closes a drawer or the panel. A home screen has nowhere else to go back to. */
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (desk.stopEditing()) {
            return;
        }
        drawers.close();
        showPanel(Panel.CLOSED);
    }

    /** Android's answers to the questions that adding a widget asks the owner. */
    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (!desk.onActivityResult(request, result)) {
            super.onActivityResult(request, result, data);
        }
    }

    /** For the tests on the virtual phone, which add widgets without a person to tap. */
    WidgetDesk widgetDesk() {
        return desk;
    }

    /** For the tests on the virtual phone, which put icons on the desktop without the menu. */
    Desktop desktop() {
        return desktop;
    }

    /** The layout of the widgets changed: draw the desktop and the open drawer again. */
    private void drawWidgets() {
        if (desktop != null) {
            desktop.draw();
        }
        if (drawers != null) {
            drawers.refresh();
        }
    }

    private void askToBeHome() {
        RoleManager roles = getSystemService(RoleManager.class);
        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 0);
    }

    private void reload() {
        if (background.isShutdown()) {
            return;
        }
        background.execute(() -> {
            List<AppEntry> loaded = appList.load();
            main.post(() -> useLoaded(loaded, 0));
        });
    }

    /**
     * Shows a freshly read list of apps. A list that is filled again while a finger is down on it
     * loses the long press, so this waits (at most two seconds) for the finger to lift.
     */
    private void useLoaded(List<AppEntry> loaded, int waited) {
        if (carry != null && carry.isTouching() && waited < 20) {
            main.postDelayed(() -> useLoaded(loaded, waited + 1), 100);
            return;
        }
        apps = loaded;
        if (!store.hasBar()) {
            StarterBar.fill(this, apps, store);
        }
        drawBar();
        drawPanel();
        desktop.draw(); // The icons on the desktop can only be drawn once the apps are known.
    }

    /** For the tests on the virtual phone. */
    PanelCarry panelCarry() {
        return carry;
    }

    private void setUpGrid(GridView view, AppGrid adapter) {
        view.setAdapter(adapter);
        view.setOnItemClickListener((parent, cell, position, id) -> {
            AppEntry app = adapter.getItem(position);
            if (app == null) {
                showPanel(Panel.ALL); // An empty place: go and choose an app to pin.
            } else {
                open(app);
            }
        });
        // A long press lifts the app. Carrying it drops it on the desktop; lifting the finger
        // without moving opens its menu.
        view.setOnItemLongClickListener((parent, cell, position, id) -> {
            AppEntry app = adapter.getItem(position);
            if (app != null) {
                carry.lifted(cell, app);
            }
            return true;
        });
    }

    /** Typing searches every app, so it opens the full list. Enter starts the first match. */
    private void setUpSearch() {
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                if (text.length() > 0) {
                    panel = Panel.ALL;
                }
                drawPanel();
            }
        });
        search.setOnEditorActionListener((view, action, event) -> {
            if (grid.getCount() > 0 && search.length() > 0) {
                open(grid.getItem(0));
            } else if (search.length() > 0) {
                searchWeb();
            }
            return true;
        });
    }

    /** Swipe up opens the apps a step at a time, swipe down closes them. */
    private void setUpGestures() {
        DesktopMenu menu = new DesktopMenu(this, desk);
        View wallpaper = findViewById(R.id.dismiss);
        wallpaper.setOnTouchListener(new SwipeListener(this, true, new SwipeListener.Gestures() {
            @Override
            public void up() {
                openFurther();
            }

            /** Closes the apps first. With nothing open, it pulls down the notifications. */
            @Override
            public void down() {
                if (panel != Panel.CLOSED) {
                    showPanel(Panel.CLOSED);
                } else if (!NotificationShade.pullDown(HomeActivity.this)) {
                    Toast.makeText(HomeActivity.this, R.string.shade_failed, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void tap() {
                desk.stopEditing(); // A touch outside the widget being edited is Done.
                showPanel(Panel.CLOSED);
            }

            @Override
            public void longPress() {
                desk.stopEditing();
                wallpaper.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                menu.show();
            }
        }));

        // Swipe down closes the drawer once its list is at the top. Until then it scrolls.
        SwipeListener.Gestures onPanel = new SwipeListener.Gestures() {
            @Override
            public void up() {
                if (panel == Panel.PINNED) {
                    showPanel(Panel.ALL);
                }
            }

            @Override
            public void down() {
                if (panel == Panel.PINNED || listAtTop) {
                    showPanel(Panel.CLOSED);
                }
            }
        };
        SwipeListener onSheet = new SwipeListener(this, true, onPanel);
        findViewById(R.id.panel).setOnTouchListener((view, event) -> {
            listAtTop = true; // Above the list there is nothing to scroll.
            return onSheet.onTouch(view, event);
        });
        for (int id : new int[] {R.id.grid, R.id.most_used}) {
            SwipeListener onList = new SwipeListener(this, false, onPanel);
            findViewById(id).setOnTouchListener((view, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    listAtTop = !view.canScrollVertically(-1);
                    carry.noteDown(view, event);
                }
                if (carry.onTouch(view, event)) {
                    return true;
                }
                return onList.onTouch(view, event);
            });
        }
    }

    /** What the pinned places need from this screen while an app is carried over them. */
    private PinnedDrop.Host pinnedHost() {
        return new PinnedDrop.Host() {
            @Override
            public boolean pinnedOpen() {
                return panel == Panel.PINNED;
            }

            @Override
            public void openPinned() {
                showPanel(Panel.PINNED);
            }

            @Override
            public void closePanel() {
                showPanel(Panel.CLOSED);
            }

            @Override
            public List<String> shownKeys() {
                List<String> keys = new ArrayList<>();
                for (AppEntry app : pinnedShown()) {
                    keys.add(app.key);
                }
                return keys;
            }

            @Override
            public void preview(List<String> keys, String gapKey) {
                if (keys == null) {
                    drawPanel();
                    return;
                }
                List<AppEntry> shown = find(keys);
                grid.show(shown, placesShown(shown.size()));
                grid.leaveGap(gapKey);
            }
        };
    }

    private void openFurther() {
        showPanel(panel == Panel.CLOSED ? Panel.PINNED : Panel.ALL);
    }

    private void showPanel(Panel wanted) {
        boolean openingAll = wanted == Panel.ALL && panel != Panel.ALL;
        panel = wanted;
        if (panel == Panel.CLOSED) {
            getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.clearFocus();
            if (search.length() > 0) {
                search.setText("");
            }
        }
        drawPanel();
        if (openingAll && look.openKeyboard()) {
            search.requestFocus();
            search.post(() -> getSystemService(InputMethodManager.class)
                    .showSoftInput(search, InputMethodManager.SHOW_IMPLICIT));
        }
    }

    private void redraw() {
        drawBar();
        drawPanel();
        desktop.draw();
    }

    private void showVersion() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            ((TextView) findViewById(R.id.version)).setText(getString(R.string.version, version));
        } catch (PackageManager.NameNotFoundException impossible) {
            // An app can always read its own version. A missing label must never stop home.
        }
    }

    private void searchWeb() {
        Intent web = new Intent(Intent.ACTION_WEB_SEARCH)
                .putExtra(SearchManager.QUERY, search.getText().toString());
        try {
            startActivity(web);
            showPanel(Panel.CLOSED);
        } catch (ActivityNotFoundException none) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean carryOn;

    private void carrying(boolean on) {
        carryOn = on;
        showDesktop();
    }

    /**
     * The desktop's icons and widgets are out of sight while a panel is open, so they do not muddy a
     * see-through one. The wallpaper and the bottom bar stay. A drawer covers the whole screen, so
     * then all of the home screen but the wallpaper is out of sight. While an app is
     * carried the desktop is back, because it is where the app may be dropped. Not drawn, not
     * touched, but still there, so the widgets are not rebuilt.
     */
    private void showDesktop() {
        if (drawers == null) {
            return;
        }
        View all = findViewById(R.id.root);
        int seen = drawers.isOpen() ? View.INVISIBLE : View.VISIBLE;
        if (all.getVisibility() != seen) {
            all.setVisibility(seen);
        }
        boolean hide = !carryOn && panel != Panel.CLOSED;
        View grid = findViewById(R.id.desktop_grid);
        int wanted = hide ? View.INVISIBLE : View.VISIBLE;
        if (grid.getVisibility() != wanted) {
            grid.setVisibility(wanted);
        }
    }

    private void drawPanel() {
        boolean open = panel != Panel.CLOSED;
        View sheet = findViewById(R.id.panel);
        sheet.setVisibility(open ? View.VISIBLE : View.GONE);
        // A copy of the drawable, so nothing else drawn from the same file changes with it.
        sheet.getBackground().mutate().setAlpha(SeeThrough.alpha(look.panelSeeThrough()));
        if (open) {
            drawers.close();
        }
        drawers.showBar(!open);
        showDesktop();
        AppButton button = findViewById(R.id.app_button);
        button.showOpen(panel == Panel.CLOSED ? AppButton.CLOSED
                : panel == Panel.PINNED ? AppButton.PINNED : AppButton.ALL_APPS);
        if (!open) {
            return;
        }
        boolean all = panel == Panel.ALL;
        infoStrip.show(!all);
        findViewById(R.id.panel_name).setVisibility(all ? View.VISIBLE : View.GONE);
        // Pinned sits low and small. All apps fills the screen, which puts search at the top.
        FrameLayout.LayoutParams size = (FrameLayout.LayoutParams) sheet.getLayoutParams();
        size.height = all ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        sheet.setLayoutParams(size);

        float density = getResources().getDisplayMetrics().density;
        grid.look(all ? look.drawerIconPercent() : look.iconPercent(), density, look.showNames());
        mostUsed.look(look.iconPercent(), density, look.showNames());
        List<AppEntry> pinned = pinnedShown();
        String typed = search.getText().toString();
        grid.show(all ? matching(typed) : pinned, all ? 0 : placesShown(pinned.size()));
        ((GridView) findViewById(R.id.grid)).setNumColumns(
                all ? look.drawerColumns() : look.columns());
        ((GridView) findViewById(R.id.most_used)).setNumColumns(look.columns());
        TextView web = findViewById(R.id.web_search);
        web.setText(getString(R.string.search_web, typed));
        web.setVisibility(all && !typed.isEmpty() ? View.VISIBLE : View.GONE);
        List<AppEntry> used = all ? new ArrayList<>() : mostUsedApps();
        mostUsed.show(used);

        TextView title = findViewById(R.id.panel_title);
        title.setText(R.string.pinned_apps);
        title.setVisibility(all ? View.GONE : View.VISIBLE); // The full list has its name at the top.
        findViewById(R.id.no_pins).setVisibility(!all && pinned.isEmpty() ? View.VISIBLE : View.GONE);
        findViewById(R.id.most_used_title).setVisibility(used.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /**
     * The pinned apps that fit the rows the owner chose. More may be stored, and come back if the
     * owner adds rows.
     */
    private List<AppEntry> pinnedShown() {
        List<AppEntry> pinned = find(store.pinned().keys());
        return new ArrayList<>(pinned.subList(0, Math.min(look.pinnedCapacity(), pinned.size())));
    }

    /**
     * Places to draw for the pinned apps, as whole rows, so the faint pluses fill the row and never
     * start another: the rows the apps need plus one spare place, up to the owner's rows.
     */
    private int placesShown(int pinned) {
        return GridPlan.rowsToShow(pinned, look.columns(), look.pinnedRows()) * look.columns();
    }

    /** Hidden apps stay out of the drawer, but typing still finds them. */
    private List<AppEntry> matching(String typed) {
        KeyList hidden = store.hidden();
        List<AppEntry> found = new ArrayList<>();
        for (AppEntry app : apps) {
            if (typed.isEmpty() ? !hidden.contains(app.key) : Search.matches(app.label, typed)) {
                found.add(app);
            }
        }
        return found;
    }

    /** The apps used most, as many as the owner's rows hold, leaving out those pinned or in the bar. */
    private List<AppEntry> mostUsedApps() {
        List<String> keys = store.usage().ranked(System.currentTimeMillis());
        for (AppEntry pinned : pinnedShown()) {
            keys.remove(pinned.key); // Pins that do not fit the rows are not on screen to repeat.
        }
        keys.removeAll(store.bar().keys());
        keys.removeAll(store.hidden().keys());
        List<AppEntry> found = find(keys);
        return new ArrayList<>(found.subList(0, Math.min(look.mostUsedCapacity(), found.size())));
    }

    /** The icon size in the bottom bar, kept to what a place is wide (a fifth of the screen). */
    private int barIconPixels() {
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        return IconSize.pixels(look.barIconPercent(), metrics.density, metrics.widthPixels / 5);
    }

    /** The four places either side of the app button. An empty place keeps its space. */
    private void drawBar() {
        BarPlaces bar = store.bar();
        Map<String, AppEntry> installed = byKey();
        int[] places = {R.id.bar_1, R.id.bar_2, R.id.bar_3, R.id.bar_4};
        float density = getResources().getDisplayMetrics().density;
        int icon = barIconPixels();
        View barView = findViewById(R.id.bar);
        if (barView.getLayoutParams().height != IconSize.barHeight(icon, density)) {
            barView.getLayoutParams().height = IconSize.barHeight(icon, density);
            barView.requestLayout();
        }
        spaceBar(barView, places, icon);
        for (int i = 0; i < places.length; i++) {
            final int placeNumber = i;
            ImageView place = findViewById(places[i]);
            place.getLayoutParams().height = IconSize.barPlaceHeight(icon, density);
            String key = bar.at(i);
            AppEntry app = key == null ? null : installed.get(key);
            if (app == null) {
                place.setVisibility(View.INVISIBLE);
                place.setOnClickListener(null);
                place.setOnLongClickListener(null);
                place.setOnTouchListener(null);
                continue;
            }
            place.setVisibility(View.VISIBLE);
            int gap = Math.max(0, (place.getLayoutParams().height - icon) / 2);
            place.setPadding(0, gap, 0, gap);
            place.setImageDrawable(app.icon);
            place.setContentDescription(app.label);
            place.setOnClickListener(view -> open(app));
            // A long press lifts the app, like in the lists: carrying it moves it to another
            // place or onto the desktop, and lifting the finger without moving leaves its menu.
            place.setOnLongClickListener(view -> {
                carry.lifted(view, app, placeNumber);
                return true;
            });
            place.setOnTouchListener((view, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    carry.noteDown(view, event);
                }
                return carry.onTouch(view, event);
            });
        }
    }

    /**
     * Shares the bar's width so that the gaps are all the same: at both ends, and between the icons
     * and the app button. Each place is its icon and half a gap on either side, so there is no dead
     * space between two places for a carried app to fall into.
     */
    private void spaceBar(View barView, int[] places, int icon) {
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int button = Math.round(AppButton.FACE_DP * metrics.density);
        int gap = IconSize.barGap(metrics.widthPixels, icon, button);
        barView.setPadding(gap / 2, 0, gap / 2, 0);
        for (int id : places) {
            setWeight(findViewById(id), icon + gap);
        }
        setWeight(findViewById(R.id.app_button), button + gap);
    }

    private static void setWeight(View view, float weight) {
        LinearLayout.LayoutParams share = (LinearLayout.LayoutParams) view.getLayoutParams();
        if (share.weight != weight) {
            share.weight = weight;
            view.setLayoutParams(share);
        }
    }

    /** An app carried off the bottom bar leaves the place it was in, if it is still there. */
    private void leaveBar(AppEntry app, int place) {
        BarPlaces bar = store.bar();
        if (app.key.equals(bar.at(place))) {
            bar.remove(app.key);
            store.saveBar(bar);
            drawBar();
        }
    }

    /** The installed apps for these keys, in the order of the keys. */
    private List<AppEntry> find(List<String> keys) {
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

    private Map<String, AppEntry> byKey() {
        Map<String, AppEntry> byKey = new HashMap<>();
        for (AppEntry app : apps) {
            byKey.put(app.key, app);
        }
        return byKey;
    }

    private void open(AppEntry app) {
        try {
            appList.start(app);
            Usage usage = store.usage();
            usage.opened(app.key, System.currentTimeMillis());
            store.saveUsage(usage);
            showPanel(Panel.CLOSED);
        } catch (RuntimeException notStarted) {
            // Removed or switched off since the list was read. A crash here would take home down.
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
            reload();
        }
    }

    /** The screen runs edge to edge, so make room for the status and navigation bars. */
    private void keepClearOfSystemBars(ViewGroup screen) {
        screen.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            // With the keyboard up, the bottom bar would only take room from the results.
            findViewById(R.id.bar).setVisibility(
                    insets.isVisible(WindowInsets.Type.ime()) ? View.GONE : View.VISIBLE);
            findViewById(R.id.root).setPadding(bars.left, bars.top, bars.right, bars.bottom);
            drawers.keepClearOf(bars);
            return WindowInsets.CONSUMED;
        });
    }
}
