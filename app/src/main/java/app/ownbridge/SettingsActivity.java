// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

/**
 * The settings page, opened from the desktop's long press menu. It is a plain list of rows, drawn
 * again after every change, so a row that depends on another always shows the right thing.
 *
 * Rows for things that are not built yet are greyed out and do nothing.
 */
public final class SettingsActivity extends LookedActivity {
    private static final int HIDDEN_ICON_DP = 36;

    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private LookStore look;
    private TabStore tabs;
    private PinStore store;
    private SettingsRows rows;
    private LinearLayout content;
    private ScrollView scroll;
    private GridPreview preview;
    /** Whether Android shows our silent notification, as this page last drew it. */
    private boolean noticesAllowed;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        look = new LookStore(this);
        tabs = new TabStore(this, look);
        store = new PinStore(this);
        rows = new SettingsRows(this);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setId(R.id.settings_content);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        keepClearOfSystemBars(scroll);
        render();
    }

    @Override
    protected void onDestroy() {
        background.shutdown();
        super.onDestroy();
    }

    /** The screen runs edge to edge, so make room for the status and navigation bars. */
    private void keepClearOfSystemBars(View page) {
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean may = OwnNotices.mayShow(this, OwnNotices.COUNT_CHANNEL);
        if (may != noticesAllowed) { // Changed in Android's settings.
            noticesAllowed = may;
            GuardianLog.noticeSettingsChanged(this);
            render();
        }
    }

    /** Draws every row from what is saved now. */
    private void render() {
        int scrolledTo = scroll.getScrollY();
        content.removeAllViews();
        content.addView(rows.title(R.string.ownbridge_settings, this::finish));
        addAskAssistant();
        addLook();
        addTabBar();
        addDesktop();
        addDrawer();
        addBar();
        addAppMenu();
        addPhone();
        rows.groupIntoCards(content);
        scroll.post(() -> scroll.scrollTo(0, scrolledTo));
    }

    // ---- Sections ------------------------------------------------------------------------

    private void addAskAssistant() {
        content.addView(rows.header(R.string.section_ask_assistant));
        content.addView(rows.comingLater(R.string.ai_provider, R.string.ai_provider_summary));
        content.addView(rows.comingLater(R.string.ai_themes, R.string.ai_themes_summary));
        content.addView(rows.comingLater(R.string.privacy, R.string.privacy_summary));
        content.addView(rows.action(R.string.storage, getString(R.string.storage_summary),
                () -> startActivity(new Intent(this, StorageActivity.class))));
        content.addView(rows.action(R.string.guardian, getString(R.string.guardian_summary),
                () -> startActivity(new Intent(this, GuardianActivity.class))));
        addNotice();
        content.addView(rows.action(R.string.comms, getString(R.string.comms_summary),
                () -> startActivity(new Intent(this, CommsActivity.class))));
    }

    /** The switch of our own silent notification. It shows what is so, and not only what was chosen here. */
    private void addNotice() {
        boolean wanted = OwnNotices.countIsOn(this);
        noticesAllowed = OwnNotices.mayShow(this, OwnNotices.COUNT_CHANNEL);
        content.addView(rows.toggle(R.string.notice_count, getString(wanted && !noticesAllowed
                ? R.string.notice_count_blocked : R.string.notice_count_summary), wanted && noticesAllowed, on -> {
                    OwnNotices.setCountIsOn(this, on);
                    if (on && OwnNotices.mayAsk(this)) {
                        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
                    } else if (on && !noticesAllowed) { // It may not ask again.
                        open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                    }
                    GuardianLog.noticeSettingsChanged(this);
                    render();
                }));
    }

    @Override
    public void onRequestPermissionsResult(int number, String[] asked, int[] answers) {
        if (answers.length > 0) { // Otherwise the question was cut short.
            boolean yes = answers[0] == PackageManager.PERMISSION_GRANTED;
            OwnNotices.answered(this, yes);
            if (!yes) {
                OwnNotices.setCountIsOn(this, false);
            }
        }
        GuardianLog.noticeSettingsChanged(this);
        render();
    }

    private void addLook() {
        content.addView(rows.header(R.string.section_look));
        String[] themes = {getString(R.string.dark), getString(R.string.light),
                getString(R.string.follow_phone), getString(R.string.by_time_of_day)};
        content.addView(rows.choice(R.string.dark_or_light, themes[look.theme()], themes,
                look.theme(), which -> {
                    look.setTheme(which);
                    recreate(); // The new look applies to this page too.
                }));
        if (look.theme() == LookStore.BY_TIME) {
            content.addView(rows.action(R.string.day_starts, clock(look.dayStarts()),
                    () -> pickTime(look.dayStarts(), minute -> look.setDayStarts(minute))));
            content.addView(rows.action(R.string.night_starts, clock(look.nightStarts()),
                    () -> pickTime(look.nightStarts(), minute -> look.setNightStarts(minute))));
        }
        content.addView(rows.action(R.string.change_wallpaper, "", () -> open(
                Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER),
                        getString(R.string.change_wallpaper)))));
        // Only the background of our own panels. Other apps' widgets keep their own background.
        content.addView(rows.slider(R.string.panel_see_through, SeeThrough.MIN_PERCENT,
                SeeThrough.MAX_PERCENT, SeeThrough.STEP_PERCENT, look.panelSeeThrough(),
                SettingsActivity::percent, look::setPanelSeeThrough, () -> { }));
    }

    private void addTabBar() {
        content.addView(rows.header(R.string.section_tab_bar));
        content.addView(rows.toggle(R.string.bar_on, getString(look.barIsOn()
                ? R.string.bar_on_summary : R.string.bar_off_summary), look.barIsOn(), on -> {
                    look.setBarIsOn(on);
                    render();
                }));
        if (look.barIsOn()) {
            addTabs();
            addBarLook();
        }
        content.addView(rows.slider(R.string.tab_drawer_see_through, SeeThrough.MIN_PERCENT,
                SeeThrough.MAX_PERCENT, SeeThrough.STEP_PERCENT, look.tabDrawerSeeThrough(),
                SettingsActivity::percent, look::setTabDrawerSeeThrough, () -> { }));
    }

    /** A switch for each tab. One that cannot be flipped, because of the most or the least, says so. */
    private void addTabs() {
        List<String> off = tabs.offIds();
        for (BarTab each : tabs.all()) {
            boolean on = !off.contains(each.id);
            if (!tabs.maySwitch(!on)) {
                content.addView(rows.fixedToggle(each.name, on
                        ? getString(R.string.tab_least, TabsOff.LEAST)
                        : getString(R.string.tab_most, TabBook.MOST), on));
                continue;
            }
            String summary = on ? "" : getString(each.isOwners ? R.string.tab_off_own : R.string.tab_off_key);
            content.addView(rows.toggle(each.name, summary, on, wanted -> {
                tabs.switchTo(each.id, wanted);
                render();
            }));
        }
    }

    private void addBarLook() {
        String[] widths = {getString(R.string.bar_slim), getString(R.string.bar_wide)};
        int chosen = look.barIsWide() ? 1 : 0;
        content.addView(rows.choice(R.string.bar_width, widths[chosen], widths, chosen, which -> {
            look.setBarIsWide(which == 1);
            render();
        }));
        content.addView(rows.slider(R.string.bar_see_through, SeeThrough.MIN_PERCENT,
                SeeThrough.MAX_PERCENT, SeeThrough.BAR_STEP_PERCENT, look.barSeeThrough(),
                SettingsActivity::percent, look::setBarSeeThrough, () -> { }));
    }

    /** A time of day in minutes since midnight, as 07:00. */
    private static String clock(int minute) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }

    /** Asks for a time of day and saves it. The page is redrawn so the look can change at once. */
    private void pickTime(int now, java.util.function.IntConsumer save) {
        new android.app.TimePickerDialog(this, (picker, hour, minute) -> {
            save.accept(hour * 60 + minute);
            recreate();
        }, now / 60, now % 60, true).show();
    }

    private void addDesktop() {
        content.addView(rows.header(R.string.section_desktop));
        preview = new GridPreview(this, rows.colour(android.R.attr.textColorPrimary));
        content.addView(preview);
        refreshPreview();

        content.addView(rows.slider(R.string.icon_size, IconSize.MIN_PERCENT, IconSize.MAX_PERCENT,
                IconSize.STEP_PERCENT, look.iconPercent(), SettingsActivity::percent, value -> {
                    look.setIconPercent(value);
                    refreshPreview();
                }, this::render));
        content.addView(rows.toggle(R.string.icon_labels_desktop,
                getString(R.string.icon_labels_summary), look.desktopShowNames(), on -> {
                    look.setDesktopShowNames(on);
                    render();
                }));
        content.addView(rows.toggle(R.string.icon_labels,
                getString(R.string.icon_labels_summary), look.showNames(), on -> {
                    look.setShowNames(on);
                    render();
                }));
        content.addView(columnsRow(R.string.apps_per_row, look.columns(), look::setColumns));
        content.addView(rowsRow(R.string.pinned_rows, look.pinnedRows(), look::setPinnedRows,
                pinnedRowsSummary()));
        content.addView(rowsRow(R.string.most_used_rows, look.mostUsedRows(),
                look::setMostUsedRows,
                look.mostUsedRows() == 0 ? getString(R.string.most_used_rows_none)
                        : getString(R.string.most_used_rows_summary, look.mostUsedCapacity())));
    }

    /** Says beforehand how many pins will go, because home drops those that do not fit. */
    private String pinnedRowsSummary() {
        int room = look.pinnedCapacity();
        int tooMany = store.pinned().keys().size() - room;
        String words = room == 0 ? getString(R.string.pinned_rows_none)
                : getString(R.string.pinned_rows_summary, room);
        return tooMany <= 0 ? words
                : words + " " + getString(R.string.pinned_rows_too_many, tooMany);
    }

    private void addDrawer() {
        content.addView(rows.header(R.string.section_drawer));
        content.addView(rows.toggle(R.string.drawer_same_icons, "",
                look.drawerMatchesDesktopIcons(), on -> {
                    look.setDrawerMatchesDesktopIcons(on);
                    render();
                }));
        if (!look.drawerMatchesDesktopIcons()) {
            content.addView(rows.slider(R.string.drawer_icon_size, IconSize.MIN_PERCENT,
                    IconSize.MAX_PERCENT, IconSize.STEP_PERCENT, look.drawerIconPercent(),
                    SettingsActivity::percent, look::setDrawerIconPercent, () -> { }));
        }
        content.addView(rows.toggle(R.string.drawer_same_columns, "",
                look.drawerMatchesDesktopColumns(), on -> {
                    look.setDrawerMatchesDesktopColumns(on);
                    render();
                }));
        if (!look.drawerMatchesDesktopColumns()) {
            content.addView(columnsRow(R.string.drawer_apps_per_row, look.drawerColumns(),
                    look::setDrawerColumns));
        }
        content.addView(rows.toggle(R.string.keyboard_with_all_apps, "", look.openKeyboard(),
                on -> {
                    look.setOpenKeyboard(on);
                    render();
                }));
        content.addView(rows.action(R.string.hidden_apps, getString(R.string.hidden_apps_summary),
                this::showHidden));
    }

    private void addBar() {
        content.addView(rows.header(R.string.section_bar));
        content.addView(rows.toggle(R.string.bar_same_icons, "",
                look.barMatchesDesktopIcons(), on -> {
                    look.setBarMatchesDesktopIcons(on);
                    render();
                }));
        if (!look.barMatchesDesktopIcons()) {
            content.addView(rows.slider(R.string.bar_icon_size, IconSize.MIN_PERCENT,
                    IconSize.MAX_PERCENT, IconSize.STEP_PERCENT, look.barIconPercent(),
                    SettingsActivity::percent, look::setBarIconPercent, () -> { }));
        }
    }

    private void addAppMenu() {
        content.addView(rows.header(R.string.section_app_menu));
        content.addView(menuToggle(R.string.menu_hide, "", LookStore.MENU_HIDE));
        content.addView(menuToggle(R.string.menu_store, "", LookStore.MENU_STORE));
        content.addView(menuToggle(R.string.menu_uninstall,
                getString(R.string.menu_uninstall_summary), LookStore.MENU_UNINSTALL));
    }

    private void addPhone() {
        content.addView(rows.header(R.string.section_phone));
        content.addView(rows.action(R.string.default_home, "",
                () -> open(new Intent(Settings.ACTION_HOME_SETTINGS))));
        content.addView(rows.action(R.string.phone_settings, "",
                () -> open(new Intent(Settings.ACTION_SETTINGS))));
        content.addView(rows.action(R.string.layout_file, getString(R.string.layout_file_summary),
                () -> startActivity(new Intent(this, LayoutFileActivity.class))));
        content.addView(rows.action(R.string.about, versionName(), this::showAbout));
        content.addView(rows.action(R.string.licences, getString(R.string.licences_summary),
                this::showLicences));
        content.addView(rows.action(R.string.send_feedback, getString(R.string.send_feedback_summary),
                () -> open(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Feedback.address(
                        versionName(), android.os.Build.VERSION.RELEASE,
                        android.os.Build.VERSION.SDK_INT))))));
    }

    // ---- Rows that more than one section uses --------------------------------------------

    private View menuToggle(int title, String summary, String entry) {
        return rows.toggle(title, summary, look.menuEntry(entry), on -> {
            look.setMenuEntry(entry, on);
            render();
        });
    }

    /** A choice of how many apps are in a row, from the fewest to the most the grid allows. */
    private View columnsRow(int title, int current, IntConsumer save) {
        String[] options = counts(GridPlan.MIN_COLUMNS, GridPlan.MAX_COLUMNS);
        return rows.choice(title, String.valueOf(current), options,
                current - GridPlan.MIN_COLUMNS, which -> {
                    save.accept(GridPlan.MIN_COLUMNS + which);
                    render();
                });
    }

    private View rowsRow(int title, int current, IntConsumer save,
            String summary) {
        String[] options = counts(GridPlan.MIN_ROWS, GridPlan.MAX_ROWS);
        return rows.choice(title, summary, options, current - GridPlan.MIN_ROWS, which -> {
            save.accept(GridPlan.MIN_ROWS + which);
            render();
        });
    }

    private static String[] counts(int from, int to) {
        String[] options = new String[to - from + 1];
        for (int i = 0; i < options.length; i++) {
            options[i] = String.valueOf(from + i);
        }
        return options;
    }

    private static String percent(int value) {
        return value + "%";
    }

    private void refreshPreview() {
        preview.show(look.iconPercent(), look.columns(), look.mostUsedRows(), look.pinnedRows(),
                look.showNames());
    }

    // ---- Dialogs and other screens -------------------------------------------------------

    /** The hidden apps, to tap one and bring it back. Reading the app list is slow, so not here. */
    private void showHidden() {
        background.execute(() -> {
            KeyList hidden = store.hidden();
            List<AppEntry> found = new ArrayList<>();
            for (AppEntry app : new AppList(this).load()) {
                if (hidden.contains(app.key)) {
                    found.add(app);
                }
            }
            main.post(() -> {
                if (!isDestroyed()) {
                    showHiddenList(found);
                }
            });
        });
    }

    private void showHiddenList(List<AppEntry> hidden) {
        if (hidden.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.tap_to_unhide)
                    .setMessage(R.string.nothing_hidden).show();
            return;
        }
        String[] labels = hidden.stream().map(app -> app.label).toArray(String[]::new);
        Drawable[] icons = hidden.stream().map(AppEntry::iconCopy).toArray(Drawable[]::new);
        boolean[] enabled = new boolean[labels.length];
        Arrays.fill(enabled, true);
        ChoiceDialog.show(this, getString(R.string.tap_to_unhide), labels, enabled, icons,
                HIDDEN_ICON_DP, which -> {
                    KeyList list = store.hidden();
                    list.remove(hidden.get(which).key);
                    store.saveHidden(list);
                });
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.about)
                .setMessage(getString(R.string.about_text, versionName()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    /** The licence text of the one thing inside OwnBridge that others made: five icons. */
    private void showLicences() {
        String licence;
        try (InputStream file = getResources().openRawResource(R.raw.noto_emoji_licence)) {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            byte[] piece = new byte[4096];
            for (int read = file.read(piece); read >= 0; read = file.read(piece)) {
                text.write(piece, 0, read);
            }
            licence = new String(text.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            licence = "SIL Open Font License 1.1"; // Our own file, so this should not happen.
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.licences)
                .setMessage(getString(R.string.licences_intro) + "\n\n" + licence)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException impossible) {
            return ""; // An app can always read its own version.
        }
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException missing) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }
}
