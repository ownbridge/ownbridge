// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** The home screen: the wallpaper, the bottom bar, and the panel of apps above it. */
public class HomeActivity extends LookedActivity {
    private static final long LAYOUT_WORKS_MS = 2000;
    /** How long to wait when the look must change but the owner is busy, before looking again. */
    private static final long LOOK_AGAIN_MS = 1000;

    /**
     * The drawer that a page of OwnBridge asked for, until home shows it. Kept here and not sent along
     * with the start, because any app may start home, and none may open something in it.
     */
    private static Drawer drawerWanted;

    private final Handler main = new Handler(Looper.getMainLooper());

    private AppList appList;
    private InstalledApps apps;
    private PinStore store;
    private LookStore look;
    private AppPanel panel;
    private BottomBar bar;
    private AppMenu appMenu;
    private TabDrawers drawers;
    private QuietIcon quietIcon;
    private ReminderIcon reminderIcon;
    private BarCount barCount;
    private WidgetDesk desk;
    private Desktop desktop;
    private PanelCarry carry;
    private PinnedDrop pinnedDrop;
    private LayoutSwap swap;
    /** The layout has been on the screen with its apps for a moment, so it works. */
    private final Runnable layoutWorks = this::settleLayout;
    private boolean drawnWithApps;
    /** The look this screen was drawn in: dark, light or follow the phone (never "by time of day"). */
    private int shownTheme;
    /** The owner's choice of look and its times, as this screen last saw them. */
    private String shownChoice;
    /** Redraws the screen when the time of day changes the look, once the owner is not busy. */
    private final Runnable lookChanged = this::followTheTime;
    private boolean resumed;
    private static boolean inFront;
    private boolean fingerDown;
    private long lastTouch;

    /** Puts a loaded layout in place first, because even the colours of this screen are part of it. */
    @Override
    protected void attachBaseContext(Context base) {
        new LayoutSwap(base).finish();
        super.attachBaseContext(base);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        swap = new LayoutSwap(this);
        setContentView(R.layout.home);
        appList = new AppList(this);
        store = new PinStore(this);

        look = new LookStore(this);
        shownTheme = look.lookNow();
        shownChoice = lookChoice();
        showVersion();
        apps = new InstalledApps(this, appList, () -> carry != null && carry.isTouching(),
                this::appsLoaded);
        bar = new BottomBar(this, store, look, apps, this::open);
        panel = new AppPanel(this, store, look, apps, new AppPanel.Host() {
            @Override
            public void open(AppEntry app) {
                HomeActivity.this.open(app);
            }

            @Override
            public void panelDrawn(boolean open) {
                if (open) {
                    drawers.close();
                }
                drawers.showBar(!open);
                showDesktop();
            }

            @Override
            public void openDrawer(Drawer which) {
                panel.close(); // First, because the panel shuts any drawer while it is open.
                drawers.open(which);
            }
        });
        TabStore tabs = new TabStore(this, look);
        sayWhatWentOff(tabs.settleOff());
        DesktopGrid desktopGrid = findViewById(R.id.desktop_grid);
        desk = new WidgetDesk(this, desktopGrid, new WidgetStore(this), tabs, this::drawWidgets);
        desktop = new Desktop(this, desktopGrid, desk, look, key -> apps.byKey().get(key), this::open,
                (view, app) -> appMenu.show(view, app));
        appMenu = new AppMenu(this, store, look, appList, () -> apps.byKey().keySet(),
                look::pinnedCapacity, desktop, this::redraw, apps::reload);
        DropBins bins = new DropBins(this);
        desktop.useBins(bins, appMenu);
        desk.useBins(bins);
        BarDrop barDrop = new BarDrop(desktop, store, bar::draw, bar.places());
        desktop.useBar(barDrop);
        pinnedDrop = new PinnedDrop(this, barDrop, store, () -> apps.byKey().keySet(),
                look::pinnedCapacity, panel.pinnedHost());
        desktop.usePins(pinnedDrop);
        // An app lifted from the bottom bar is moved, not copied: dropped anywhere but on the bar
        // (the desktop, the pinned places), it leaves its place. After a drop on the pinned places
        // the panel stays, so apps can be put in order one after another. After any other drop the
        // list closes.
        carry = new PanelCarry(this, pinnedDrop, (view, app) -> appMenu.show(view, app),
                (app, screenX, screenY, fromBarPlace) -> {
                    if (fromBarPlace >= 0 && barDrop.placeAt(screenX, screenY) < 0) {
                        bar.leave(app, fromBarPlace);
                    }
                    if (!pinnedDrop.keepsPanelOpen()) {
                        panel.close();
                    }
                });
        desktop.useCarryOrigin(carry::fromBarPlace);
        drawers = new TabDrawers(this, look, tabs, desk);
        desktop.useTabs(findViewById(R.id.floating_bar));
        drawers.onChange(this::showDesktop);
        desktop.onCarry(this::carrying);
        carry.onCarry(this::carrying);
        drawWidgets();

        bar.useCarry(carry);
        panel.start(carry);
        setUpGestures();
        quietIcon = new QuietIcon(this);
        reminderIcon = new ReminderIcon(this);
        barCount = new BarCount(findViewById(R.id.floating_bar));
        findViewById(R.id.make_default).setOnClickListener(view -> askToBeHome());
        keepClearOfSystemBars(findViewById(R.id.screen));
    }

    /** Not on a fresh install, where the owner never saw that tab. The bottom bar is filled later than this. */
    private void sayWhatWentOff(List<BarTab> off) {
        if (off.isEmpty() || !store.hasBar()) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (BarTab each : off) {
            names.add(each.name);
        }
        Toast.makeText(this, getString(R.string.tab_went_off, String.join(", ", names)), Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        apps.start();
        desk.start();
        apps.reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        if (swap.isWaiting()) {
            recreate(); // A layout was loaded or undone in settings. It is put in place on the way up.
            return;
        }
        if (look.lookNow() != shownTheme && !lookChoice().equals(shownChoice) && !desk.isBusy()) {
            recreate(); // Dark or light was changed in settings.
            return;
        }
        shownChoice = lookChoice();
        resumed = true;
        quietIcon.show();
        reminderIcon.show();
        barCount.show();
        followTheTime();
        Guardian.check(this);
        if (drawnWithApps) {
            settleLayout(); // Only does something if the phone was too full to save that it is done.
        }
        if (!swap.isUnderWay()) {
            desk.adoptArrived(); // Otherwise once the new layout is there to stay.
        }
        dropPinsThatDoNotFit();
        redraw(); // Settings may have changed the icons, the rows or the menus.
        drawers.refreshBar(); // Or the bar.
        RoleManager roles = getSystemService(RoleManager.class);
        findViewById(R.id.make_default).setVisibility(
                roles.isRoleHeld(RoleManager.ROLE_HOME) ? View.GONE : View.VISIBLE);
        if (drawerWanted != null) {
            panel.close();
            drawers.open(drawerWanted);
            drawerWanted = null;
        }
    }

    /** Goes from a page of OwnBridge to the home screen, with this drawer open. */
    static void showDrawer(Activity page, Drawer which) {
        drawerWanted = which;
        page.startActivity(new Intent(page, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    private String lookChoice() {
        return look.theme() + "," + look.dayStarts() + "," + look.nightStarts();
    }

    /**
     * Redraws the screen if day or night has started since it was drawn. That starts the screen anew,
     * and whatever is open or half done is lost. So while the owner is busy it waits.
     */
    void followTheTime() {
        main.removeCallbacks(lookChanged);
        if (look.lookNow() == shownTheme) {
            scheduleLookChange();
        } else if (canStartAnew()) {
            recreate();
        } else {
            main.postDelayed(lookChanged, LOOK_AGAIN_MS);
        }
    }

    /**
     * True when nothing is open, held or half done. A question or menu over the screen has the focus,
     * so without it something is open. A touch counts a little longer than it lasts, because what was
     * carried is put down just after it.
     */
    boolean canStartAnew() {
        return hasWindowFocus() && !fingerDown
                && SystemClock.uptimeMillis() - lastTouch >= LOOK_AGAIN_MS
                && !drawers.isOpen() && !panel.isOpen() && !desk.isBusy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && resumed && look.lookNow() != shownTheme) {
            followTheTime();
        }
    }

    /** Only notes that a finger is there. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        fingerDown = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
        lastTouch = SystemClock.uptimeMillis();
        return super.dispatchTouchEvent(event);
    }

    /** With "By time of day" chosen, looks again at the minute day or night starts, if the screen is still on. */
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
        resumed = false;
        inFront = false;
        main.removeCallbacks(lookChanged);
        quietIcon.stop();
        reminderIcon.stop();
        barCount.stop();
        super.onPause();
    }

    /** Whether the owner is at home now. Only for the main thread. */
    static boolean isInFront() {
        return inFront;
    }

    @Override
    protected void onStop() {
        if (drawnWithApps) {
            settleLayout();
        }
        apps.stop();
        carry.cancel();
        drawers.closeMenu(); // A window of its own, which must not outlive this screen.
        desk.stopEditing();
        desk.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(layoutWorks);
        apps.close();
        super.onDestroy();
    }

    /** Pressing the phone's home button while already home closes the panel. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        desk.stopEditing();
        drawers.close();
        panel.close();
    }

    /** Back closes a drawer or the panel. A home screen has nowhere else to go back to. */
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (desk.stopEditing()) {
            return;
        }
        drawers.close();
        panel.close();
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

    /** For the tests on the virtual phone, which make up the next alarm. */
    InfoStrip infoStrip() {
        return panel.infoStrip();
    }

    /** For the tests on the virtual phone, which look at the menu of the open drawer. */
    TabDrawers tabDrawers() {
        return drawers;
    }

    /** For the tests on the virtual phone, which wait until the apps are read again. */
    InstalledApps installedApps() {
        return apps;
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

    /** A new list of the phone's apps is in place. */
    private void appsLoaded() {
        if (!store.hasBar()) {
            StarterBar.fill(this, apps.all(), store);
        }
        dropPinsThatDoNotFit();
        redraw(); // The icons on the desktop can only be drawn once the apps are known.
        if (!drawnWithApps && !isDestroyed()) {
            main.postDelayed(layoutWorks, LAYOUT_WORKS_MS);
        }
        drawnWithApps = true;
    }

    /**
     * A pin that the owner cannot see is not kept. Only while home is in front, so that trying a number of
     * rows in settings costs nothing. And only with a list of apps read since the owner came back, because
     * with an older one a pin could go for an app that is no longer there.
     */
    private void dropPinsThatDoNotFit() {
        if (!resumed || !apps.areFresh() || apps.all().isEmpty()) {
            return;
        }
        KeyList pinned = store.pinned();
        if (pinned.keepWhatFits(apps.byKey().keySet(), look.pinnedCapacity())) {
            store.savePinned(pinned);
        }
    }

    /** A new layout is kept once this screen has shown it and still runs. Until then it can go back. */
    private void settleLayout() {
        main.removeCallbacks(layoutWorks);
        LayoutSwap.Ended ended = swap.settle();
        if (ended == LayoutSwap.Ended.NOTHING) {
            return;
        }
        desk.layoutSettled();
        desk.adoptArrived();
        int words = ended == LayoutSwap.Ended.LOADED ? R.string.layout_loaded
                : ended == LayoutSwap.Ended.UNDONE ? R.string.layout_undone : R.string.layout_went_back;
        Toast.makeText(this, words, Toast.LENGTH_LONG).show();
    }

    /** For the tests on the virtual phone. */
    AppMenu appMenu() {
        return appMenu;
    }

    /** For the tests. */
    PanelCarry panelCarry() {
        return carry;
    }

    /** Swipe up opens the apps a step at a time, swipe down closes them. */
    private void setUpGestures() {
        DesktopMenu menu = new DesktopMenu(this, desk);
        View wallpaper = findViewById(R.id.dismiss);
        wallpaper.setOnTouchListener(new SwipeListener(this, true, new SwipeListener.Gestures() {
            @Override
            public void up() {
                panel.openFurther();
            }

            /** Closes the apps first. With nothing open, it pulls down the notifications. */
            @Override
            public void down() {
                if (panel.isOpen()) {
                    panel.close();
                } else if (!NotificationShade.pullDown(HomeActivity.this)) {
                    Toast.makeText(HomeActivity.this, R.string.shade_failed, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void tap() {
                desk.stopEditing(); // A touch outside the widget being edited is Done.
                panel.close();
            }

            @Override
            public void longPress() {
                desk.stopEditing();
                wallpaper.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                menu.show();
            }
        }));
    }

    private void redraw() {
        bar.draw();
        panel.draw();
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
        boolean hide = !carryOn && panel.isOpen();
        View grid = findViewById(R.id.desktop_grid);
        int wanted = hide ? View.INVISIBLE : View.VISIBLE;
        if (grid.getVisibility() != wanted) {
            grid.setVisibility(wanted);
        }
    }

    private void open(AppEntry app) {
        try {
            appList.start(app);
            Usage usage = store.usage();
            usage.opened(app.key, System.currentTimeMillis());
            store.saveUsage(usage);
            panel.close();
        } catch (RuntimeException notStarted) {
            // Removed or switched off since the list was read. A crash here would take home down.
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
            apps.reload();
        }
    }

    /** The phone was turned. Android does not make this screen anew for that. */
    @Override
    public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        drawers.keepRoomForBar();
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
