// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * The panel of apps above the bottom bar. One step open it shows the pinned and most used apps, with
 * {@link InfoStrip} above them. Two steps open it shows every app, with the search box at the top.
 */
final class AppPanel {
    /** What the app button has opened. Each press moves one step along. */
    private enum Panel { CLOSED, PINNED, ALL }

    /** What the rest of the home screen does for the panel. */
    interface Host {
        void open(AppEntry app);

        /** The panel was drawn, open or shut. What lies behind it may have to hide or come back. */
        void panelDrawn(boolean open);

        /** One of OwnBridge's own icons above the apps was tapped, and it has a drawer and no page. */
        void openDrawer(Drawer which);
    }

    private final Activity home;
    private final PinStore store;
    private final LookStore look;
    private final InstalledApps apps;
    private final Host host;
    private final InfoStrip infoStrip;
    private final EditText search;
    private final AppGrid grid = new AppGrid();
    private final AppGrid mostUsed = new AppGrid();
    /** Given later, because the carry needs the panel's pinned places. */
    private PanelCarry carry;
    /** Whether the full list was at its top when the finger went down. */
    private boolean listAtTop = true;
    private Panel panel = Panel.CLOSED;

    AppPanel(Activity home, PinStore store, LookStore look, InstalledApps apps, Host host) {
        this.home = home;
        this.store = store;
        this.look = look;
        this.apps = apps;
        this.host = host;
        infoStrip = new InfoStrip(home, host::openDrawer);
        search = home.findViewById(R.id.search);
    }

    /** Makes the panel answer to touches. Called once, when the rest of the home screen is ready. */
    void start(PanelCarry newCarry) {
        carry = newCarry;
        setUpGrid(home.findViewById(R.id.grid), grid);
        setUpGrid(home.findViewById(R.id.most_used), mostUsed);
        setUpSearch();
        setUpGestures();
        // The button goes round: closed, pinned, all apps, closed.
        home.findViewById(R.id.app_button).setOnClickListener(view -> {
            if (panel == Panel.ALL) {
                show(Panel.CLOSED);
            } else {
                openFurther();
            }
        });
        home.findViewById(R.id.panel_close).setOnClickListener(view -> show(Panel.CLOSED));
        home.findViewById(R.id.web_search).setOnClickListener(view -> searchWeb());
    }

    boolean isOpen() {
        return panel != Panel.CLOSED;
    }

    private void setUpGrid(GridView view, AppGrid adapter) {
        view.setAdapter(adapter);
        view.setOnItemClickListener((parent, cell, position, id) -> {
            AppEntry app = adapter.getItem(position);
            if (app == null) {
                show(Panel.ALL); // An empty place: go and choose an app to pin.
            } else {
                host.open(app);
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
                if (text.length() > 0 && panel != Panel.ALL) {
                    startAtTheTop();
                    panel = Panel.ALL;
                }
                draw();
            }
        });
        search.setOnEditorActionListener((view, action, event) -> {
            if (grid.getCount() > 0 && search.length() > 0) {
                host.open(grid.getItem(0));
            } else if (search.length() > 0) {
                searchWeb();
            }
            return true;
        });
    }

    /** Swipe up on the panel opens it further, swipe down closes it. */
    private void setUpGestures() {
        // Swipe down closes the drawer once its list is at the top. Until then it scrolls.
        SwipeListener.Gestures onPanel = new SwipeListener.Gestures() {
            @Override
            public void up() {
                if (panel == Panel.PINNED) {
                    show(Panel.ALL);
                }
            }

            @Override
            public void down() {
                if (panel == Panel.PINNED || listAtTop) {
                    show(Panel.CLOSED);
                }
            }
        };
        infoStrip.passSwipesTo(onPanel);
        SwipeListener onSheet = new SwipeListener(home, true, onPanel);
        home.findViewById(R.id.panel).setOnTouchListener((view, event) -> {
            listAtTop = true; // Above the list there is nothing to scroll.
            return onSheet.onTouch(view, event);
        });
        for (int id : new int[] {R.id.grid, R.id.most_used}) {
            SwipeListener onList = new SwipeListener(home, false, onPanel);
            home.findViewById(id).setOnTouchListener((view, event) -> {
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

    /** What the pinned places need from the panel while an app is carried over them. */
    PinnedDrop.Host pinnedHost() {
        return new PinnedDrop.Host() {
            @Override
            public boolean pinnedOpen() {
                return panel == Panel.PINNED;
            }

            @Override
            public void openPinned() {
                show(Panel.PINNED);
            }

            @Override
            public void closePanel() {
                show(Panel.CLOSED);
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
                    draw();
                    return;
                }
                List<AppEntry> shown = apps.find(keys);
                grid.show(shown, placesShown(shown.size()));
                grid.leaveGap(gapKey);
            }
        };
    }

    void close() {
        show(Panel.CLOSED);
    }

    /** One step further open: closed, pinned, all apps. */
    void openFurther() {
        show(panel == Panel.CLOSED ? Panel.PINNED : Panel.ALL);
    }

    /** Opens or closes the panel. Closing it puts the keyboard away and empties the search. */
    private void show(Panel wanted) {
        boolean openingAll = wanted == Panel.ALL && panel != Panel.ALL;
        panel = wanted;
        if (panel == Panel.CLOSED) {
            home.getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.clearFocus();
            if (search.length() > 0) {
                search.setText("");
            }
        }
        if (openingAll) {
            startAtTheTop();
        }
        draw();
        if (openingAll && look.openKeyboard()) {
            search.requestFocus();
            search.post(() -> home.getSystemService(InputMethodManager.class)
                    .showSoftInput(search, InputMethodManager.SHOW_IMPLICIT));
        }
    }

    /** The pinned apps and the full list share one view. Given its list anew, it starts at the top. */
    private void startAtTheTop() {
        ((GridView) home.findViewById(R.id.grid)).setAdapter(grid);
    }

    private void searchWeb() {
        Intent web = new Intent(Intent.ACTION_WEB_SEARCH)
                .putExtra(SearchManager.QUERY, search.getText().toString());
        try {
            home.startActivity(web);
            show(Panel.CLOSED);
        } catch (ActivityNotFoundException none) {
            Toast.makeText(home, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }

    /** Draws the panel as it is now, with the owner's latest settings. */
    void draw() {
        boolean open = panel != Panel.CLOSED;
        View sheet = home.findViewById(R.id.panel);
        sheet.setVisibility(open ? View.VISIBLE : View.GONE);
        // A copy of the drawable, so nothing else drawn from the same file changes with it.
        sheet.getBackground().mutate().setAlpha(SeeThrough.alpha(look.panelSeeThrough()));
        host.panelDrawn(open);
        AppButton button = home.findViewById(R.id.app_button);
        button.showOpen(panel == Panel.CLOSED ? AppButton.CLOSED
                : panel == Panel.PINNED ? AppButton.PINNED : AppButton.ALL_APPS);
        if (!open) {
            return;
        }
        boolean all = panel == Panel.ALL;
        infoStrip.show(!all);
        home.findViewById(R.id.panel_name).setVisibility(all ? View.VISIBLE : View.GONE);
        // Pinned sits low and small. All apps fills the screen, which puts search at the top.
        FrameLayout.LayoutParams size = (FrameLayout.LayoutParams) sheet.getLayoutParams();
        size.height = all ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        sheet.setLayoutParams(size);

        float density = home.getResources().getDisplayMetrics().density;
        grid.look(all ? look.drawerIconPercent() : look.iconPercent(), density, look.showNames());
        mostUsed.look(look.iconPercent(), density, look.showNames());
        List<AppEntry> pinned = pinnedShown();
        String typed = search.getText().toString();
        grid.show(all ? matching(typed) : pinned, all ? 0 : placesShown(pinned.size()));
        ((GridView) home.findViewById(R.id.grid)).setNumColumns(
                all ? look.drawerColumns() : look.columns());
        ((GridView) home.findViewById(R.id.most_used)).setNumColumns(look.columns());
        TextView web = home.findViewById(R.id.web_search);
        web.setText(home.getString(R.string.search_web, typed));
        web.setVisibility(all && !typed.isEmpty() ? View.VISIBLE : View.GONE);
        List<AppEntry> used = all ? new ArrayList<>() : mostUsedApps();
        mostUsed.show(used);

        // With no rows for pinned, its places are not there either, so nothing can be dropped on them.
        boolean showsPinned = !all && look.pinnedRows() > 0;
        home.findViewById(R.id.grid).setVisibility(all || showsPinned ? View.VISIBLE : View.GONE);
        TextView title = home.findViewById(R.id.panel_title);
        title.setText(R.string.pinned_apps);
        title.setVisibility(showsPinned ? View.VISIBLE : View.GONE); // The full list has its name at the top.
        home.findViewById(R.id.no_pins).setVisibility(
                showsPinned && pinned.isEmpty() ? View.VISIBLE : View.GONE);
        home.findViewById(R.id.most_used_title).setVisibility(used.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /**
     * The pinned apps that fit the rows the owner chose. More are stored only until home has dropped
     * those that no longer fit.
     */
    private List<AppEntry> pinnedShown() {
        List<AppEntry> pinned = apps.find(store.pinned().keys());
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
        for (AppEntry app : apps.all()) {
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
        List<AppEntry> found = apps.find(keys);
        return new ArrayList<>(found.subList(0, Math.min(look.mostUsedCapacity(), found.size())));
    }

    /** For the tests. */
    InfoStrip infoStrip() {
        return infoStrip;
    }
}
