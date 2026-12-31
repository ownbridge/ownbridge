// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The one floating bar with a symbol for each tab. It sits on the left, right or bottom edge.
 *
 * <ul>
 *   <li>Tap a symbol: its drawer opens, or for the Summary its page. A symbol can have a number at its top right.
 *   <li>Hold a symbol: its name shows. Slide it along the bar and it changes places. Let go without
 *       sliding and, if the tab is the owner's, a small menu opens to change or remove it.
 *   <li>Drag the grip: the bar moves along its edge, or to another edge.
 *   <li>Tap the grip: a small menu, to move the bar without dragging and to change the tabs.
 *   <li>Carry a desktop widget over a symbol: it lights up, and a drop there moves the widget.
 * </ul>
 *
 * <p>This view covers the whole space above the bottom bar, but takes only touches that start on the
 * bar. All others fall through to the desktop. The sums are in {@link BarPlan}. The bar takes every
 * touch itself and works out which child it is for, because a finger that drags crosses several.
 *
 * <p>The grip lies where Android listens for its back swipe, so Android is asked to leave the grip
 * alone (system gesture exclusion). It allows that for at most 200 dp of an edge, so only the grip is
 * asked for, not the whole bar. A symbol needs no such thing: it moves only after a long press, and
 * by then Android has given up on the back swipe.
 */
public final class FloatingBar extends ViewGroup {
    /** What the bar tells the rest of the home screen. */
    interface Listener {
        void open(BarTab which);

        void openMenu();

        /** One of the owner's own tabs was held, and let go without being moved. */
        void held(BarTab which);

        /** The bar was carried to another place, and let go there. */
        void moved(BarPlan.Edge edge, float along);

        void reordered(List<BarTab> order);
    }

    private static final int FADES_AFTER_MS = 2000;
    private static final int FADE_MS = 400;
    private static final int SLIDE_MS = 120;
    /** How much nearer another edge must be before the bar jumps to it. */
    private static final int EDGE_MARGIN_DP = 24;
    private static final int NAME_AWAY_DP = 10;
    private static final int NAME_FROM_SCREEN_DP = 8;
    private static final int SHADOW_DP = 3;
    /**
     * Android draws a higher view over a lower one, whatever their order. So the symbols must be
     * higher than the bar's shadow, or a solid bar covers them. A lifted one is higher still.
     */
    private static final int SYMBOL_HEIGHT_DP = SHADOW_DP + 1;
    private static final int LIFTED_HEIGHT_DP = SYMBOL_HEIGHT_DP + 1;

    private final float dp;
    private final int slop;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final View body;
    private final GradientDrawable face = new GradientDrawable();
    private final Grip grip;
    private final List<Tab> tabs = new ArrayList<>();
    private final TextView name;
    private Listener listener;
    /** The tab with a number on it, and that number. */
    private String counted = "";
    private int count;

    private BarPlan.Edge edge = BarPlan.Edge.RIGHT;
    private float along = 0.5f;
    private boolean wide;
    private BarPlan plan;

    /** How solid the bar is when not in use, and how solid it is drawn now, from 0 to 1. */
    private float restingSolid = 1;
    private float solid = 1;
    private ValueAnimator fading;
    private final Runnable rest = () -> fadeTo(restingSolid);

    // ---- The touch that is going on ------------------------------------------------------

    private static final int NOBODY = -1;
    private int finger = NOBODY;
    private float downX;
    private float downY;
    private boolean onGrip;
    private boolean moved;
    /** From the start of the bar to the finger, so the bar does not jump when it is taken up. */
    private float gripOffset;
    /** The tab under the finger when it came down. */
    private Tab pressed;
    /** That same tab, once the long press has lifted it. */
    private Tab lifted;
    /** The tab that a carried widget is over. That finger is the desktop's, not the bar's. */
    private Tab aimed;
    private BarPlan.Edge edgeBefore;
    private float alongBefore;
    private List<Tab> orderBefore;
    private final Runnable lift = this::lift;
    private int touchesLost;
    /** Whether Android is asked to keep its back swipe off the grip. Always, except in one test. */
    private boolean gripIsKept = true;

    public FloatingBar(Context context, AttributeSet attributes) {
        super(context, attributes);
        dp = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();

        face.setColor(context.getColor(R.color.art_ground));
        face.setStroke(Math.max(1, Math.round(dp)), context.getColor(R.color.faint_line));
        body = new View(context);
        body.setBackground(face);
        addView(body);

        grip = new Grip(context);
        grip.setId(R.id.bar_grip);
        grip.setContentDescription(context.getString(R.string.bar_grip));
        grip.setOnClickListener(view -> {
            if (listener != null) {
                listener.openMenu();
            }
        });
        grip.setElevation(SYMBOL_HEIGHT_DP * dp);
        addView(grip);

        name = new TextView(context);
        name.setId(R.id.bar_name);
        name.setTextSize(15);
        name.setTextColor(context.getColor(R.color.art_ground));
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setPadding(Math.round(14 * dp), Math.round(8 * dp), Math.round(14 * dp), Math.round(8 * dp));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(context.getColor(R.color.art_line));
        pill.setCornerRadius(100 * dp);
        name.setBackground(pill);
        name.setElevation(LIFTED_HEIGHT_DP * dp);
        name.setVisibility(INVISIBLE);
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(name);
        drawSolid();
    }

    /** The same screen in the other mode, dark for light or light for dark: a lifted symbol. */
    private static Context swapped(Context context) {
        Configuration other = new Configuration(context.getResources().getConfiguration());
        boolean night = (other.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        other.uiMode = (other.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (night ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        return context.createConfigurationContext(other);
    }

    void setListener(Listener told) {
        listener = told;
    }

    /** Puts the bar as the owner left it. A touch that is going on wins over this. */
    void show(BarPlan.Edge newEdge, float newAlong, List<BarTab> order, boolean isWide,
            int seeThroughPercent) {
        restingSolid = 1 - SeeThrough.clamp(seeThroughPercent) / 100f;
        if (finger != NOBODY) {
            return;
        }
        edge = newEdge;
        along = newAlong;
        wide = isWide;
        putTabs(order);
        place(false);
        wake();
    }

    /** Makes the symbols anew, but only when a tab was added, changed, moved or taken off. */
    private void putTabs(List<BarTab> wanted) {
        boolean same = wanted.size() == tabs.size();
        for (int i = 0; same && i < tabs.size(); i++) {
            same = tabs.get(i).shown.looksLike(wanted.get(i));
        }
        if (same) {
            return;
        }
        for (Tab old : tabs) {
            removeView(old);
        }
        tabs.clear();
        aimed = null;
        Context swapped = swapped(getContext());
        for (BarTab each : wanted) {
            Tab tab = new Tab(getContext(), each, swapped);
            tab.setElevation(SYMBOL_HEIGHT_DP * dp);
            tabs.add(tab);
            addView(tab, indexOfChild(name));
        }
    }

    /** Puts a number at the top right of this tab's symbol, if the tab is on the bar. 0 takes it away. */
    void setCount(String id, int count) {
        if (counted.equals(id) && this.count == count) {
            return; // It is asked every second.
        }
        counted = id;
        this.count = count;
        for (Tab each : tabs) {
            each.sayWhatItIs();
            each.invalidate();
        }
    }

    // ---- Placing -------------------------------------------------------------------------

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        place(false);
    }

    /** Works out the plan and puts everything in its place. Tabs can slide there. */
    private void place(boolean slide) {
        if (getWidth() == 0 || getHeight() == 0) {
            return;
        }
        plan = new BarPlan(edge, along, tabs.size(), getWidth(), getHeight(), BarPlan.sizes(wide, dp));
        put(body, plan.left, plan.top, plan.right, plan.bottom);
        face.setCornerRadius(Math.min(body.getWidth(), body.getHeight()) / 2f);

        // The sliver between the bar and the edge of the screen belongs to the grip and the tabs.
        float left = edge == BarPlan.Edge.LEFT ? 0 : plan.left;
        float top = plan.top;
        float right = edge == BarPlan.Edge.RIGHT ? getWidth() : plan.right;
        float bottom = edge == BarPlan.Edge.BOTTOM ? getHeight() : plan.bottom;
        if (plan.isUpright()) {
            put(grip, left, top, right, top + plan.grip);
        } else {
            put(grip, left, top, left + plan.grip, bottom);
        }
        for (int i = 0; i < tabs.size(); i++) {
            Tab tab = tabs.get(i);
            float oldLeft = tab.getLeft() + tab.getTranslationX();
            float oldTop = tab.getTop() + tab.getTranslationY();
            float start = plan.tabStart(i);
            if (plan.isUpright()) {
                put(tab, left, start, right, start + plan.tab);
            } else {
                put(tab, start, top, start + plan.tab, bottom);
            }
            tab.animate().cancel();
            tab.setTranslationX(slide ? oldLeft - tab.getLeft() : 0);
            tab.setTranslationY(slide ? oldTop - tab.getTop() : 0);
            if (slide) {
                tab.animate().translationX(0).translationY(0).setDuration(SLIDE_MS);
            }
            tab.invalidate();
        }
        grip.invalidate();
        placeName();
        keepGripFromBackSwipe();
    }

    private void keepGripFromBackSwipe() {
        setSystemGestureExclusionRects(gripIsKept ? Collections.singletonList(
                new Rect(grip.getLeft(), grip.getTop(), grip.getRight(), grip.getBottom()))
                : Collections.emptyList());
    }

    /** Only for the test that shows what happens without it. It stays off when the bar is placed again. */
    void leaveGripToBackSwipe() {
        gripIsKept = false;
        keepGripFromBackSwipe();
    }

    private static void put(View view, float left, float top, float right, float bottom) {
        int l = Math.round(left);
        int t = Math.round(top);
        int r = Math.round(right);
        int b = Math.round(bottom);
        view.measure(MeasureSpec.makeMeasureSpec(r - l, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(b - t, MeasureSpec.EXACTLY));
        view.layout(l, t, r, b);
    }

    /** The name of the tab that is lifted, or that a widget is over, beside the bar and level with it. */
    private void placeName() {
        Tab named = lifted != null ? lifted : aimed;
        if (named == null) {
            name.setVisibility(INVISIBLE);
            return;
        }
        name.measure(MeasureSpec.makeMeasureSpec(getWidth(), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(getHeight(), MeasureSpec.AT_MOST));
        float away = NAME_AWAY_DP * dp;
        float least = NAME_FROM_SCREEN_DP * dp;
        float middle = plan.tabStart(tabs.indexOf(named)) + plan.tab / 2;
        int high = name.getMeasuredHeight();
        int across = name.getMeasuredWidth();
        float x;
        float y;
        if (plan.isUpright()) {
            x = edge == BarPlan.Edge.LEFT ? plan.right + away : plan.left - away - across;
            y = middle - high / 2f;
        } else {
            x = Math.max(least, Math.min(getWidth() - least - across, middle - across / 2f));
            y = plan.top - away - high;
        }
        name.layout(Math.round(x), Math.round(y), Math.round(x) + across, Math.round(y) + high);
        name.setVisibility(VISIBLE);
    }

    // ---- Fading --------------------------------------------------------------------------

    /** Solid now, and after two seconds without a touch as see-through as the owner chose. */
    void wake() {
        handler.removeCallbacks(rest);
        fadeTo(1);
        if (finger == NOBODY && aimed == null) {
            handler.postDelayed(rest, FADES_AFTER_MS);
        }
    }

    private void fadeTo(float wanted) {
        if (fading != null) {
            fading.cancel();
            fading = null;
        }
        if (solid == wanted) {
            return;
        }
        fading = ValueAnimator.ofFloat(solid, wanted).setDuration(FADE_MS);
        fading.addUpdateListener(step -> {
            solid = (float) step.getAnimatedValue();
            drawSolid();
        });
        fading.start();
    }

    /** Only the bar behind the symbols fades. The symbols stay solid, to be as readable as can be. */
    private void drawSolid() {
        face.setAlpha(Math.round(255 * solid));
        // A shadow shows through a see-through bar and dirties it, so it goes first.
        body.setElevation(solid > 0.98f ? SHADOW_DP * dp : 0);
    }

    /** How solid the bar is drawn now, for the tests. */
    float solid() {
        return solid;
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        if (fading != null) {
            fading.cancel();
        }
        super.onDetachedFromWindow();
    }

    // ---- Touch ---------------------------------------------------------------------------

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return finger != NOBODY || isOnBar(event);
    }

    private boolean isOnBar(MotionEvent event) {
        return plan != null && plan.holds(event.getX(), event.getY());
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!isOnBar(event)) {
                    return false; // For the desktop behind.
                }
                fingerDown(event);
                return true;
            case MotionEvent.ACTION_MOVE:
                int at = finger == NOBODY ? -1 : event.findPointerIndex(finger);
                if (at >= 0) {
                    fingerMoved(event.getX(at), event.getY(at));
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) == finger) {
                    fingerUp(); // The finger that held the bar left. Another one is still down.
                }
                return true;
            case MotionEvent.ACTION_UP:
                fingerUp();
                return true;
            case MotionEvent.ACTION_CANCEL:
                fingerLost();
                return true;
            default:
                return true;
        }
    }

    private void fingerDown(MotionEvent event) {
        finger = event.getPointerId(0);
        downX = event.getX();
        downY = event.getY();
        moved = false;
        edgeBefore = edge;
        alongBefore = along;
        orderBefore = new ArrayList<>(tabs);
        int index = plan.tabAt(downX, downY);
        onGrip = index < 0;
        if (onGrip) {
            gripOffset = plan.isUpright() ? downY - plan.top : downX - plan.left;
        } else {
            pressed = tabs.get(index);
            pressed.setPressed(true);
            handler.postDelayed(lift, ViewConfiguration.getLongPressTimeout());
        }
        wake();
    }

    private void lift() {
        if (pressed == null || moved) {
            return;
        }
        lifted = pressed;
        lifted.setLifted(true);
        name.setText(lifted.shown.name);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        placeName();
    }

    private void fingerMoved(float x, float y) {
        if (!moved && Math.hypot(x - downX, y - downY) > slop) {
            moved = true;
            handler.removeCallbacks(lift); // Moved before the long press: not a lift.
            if (pressed != null) {
                pressed.setPressed(false);
            }
        }
        if (onGrip && moved) {
            carryBar(x, y);
        } else if (lifted != null && moved) { // A finger that only trembles moves nothing.
            int to = Math.max(0, plan.tabAt(x, y));
            int from = tabs.indexOf(lifted);
            if (to != from) {
                List<Tab> next = BarOrder.moved(tabs, from, to);
                tabs.clear();
                tabs.addAll(next);
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                place(true);
            }
        }
    }

    private void carryBar(float x, float y) {
        BarPlan.Edge wanted = BarPlan.edgeFor(x, y, getWidth(), getHeight(), edge, EDGE_MARGIN_DP * dp);
        if (wanted != edge) {
            edge = wanted;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            place(false); // The new edge has its own length and room.
        }
        along = plan.alongFor((plan.isUpright() ? y : x) - Math.min(gripOffset, plan.grip));
        place(false);
    }

    private void fingerUp() {
        if (finger == NOBODY) {
            return;
        }
        Tab tapped = !moved && lifted == null ? pressed : null;
        Tab held = !moved ? lifted : null;
        boolean gripTapped = onGrip && !moved;
        boolean carried = onGrip && moved;
        boolean reordered = lifted != null && !tabs.equals(orderBefore);
        forgetTouch();
        if (listener != null && carried) {
            listener.moved(edge, along);
        }
        if (listener != null && reordered) {
            listener.reordered(order());
        }
        if (gripTapped) {
            grip.performClick();
        } else if (tapped != null) {
            tapped.performClick();
        } else if (held != null && held.shown.isOwners && listener != null) {
            listener.held(held.shown); // Not as a long click, which would buzz a second time.
        }
    }

    /** Android took the touch, for example as "back". Nothing the finger did counts. */
    private void fingerLost() {
        if (finger == NOBODY) {
            return;
        }
        touchesLost++;
        edge = edgeBefore;
        along = alongBefore;
        tabs.clear();
        tabs.addAll(orderBefore);
        forgetTouch();
        place(false);
    }

    private void forgetTouch() {
        finger = NOBODY;
        handler.removeCallbacks(lift);
        if (pressed != null) {
            pressed.setPressed(false);
            pressed = null;
        }
        if (lifted != null) {
            lifted.setLifted(false);
            lifted = null;
        }
        onGrip = false;
        placeName();
        wake();
    }

    private List<BarTab> order() {
        List<BarTab> order = new ArrayList<>();
        for (Tab each : tabs) {
            order.add(each.shown);
        }
        return order;
    }

    /** How often Android took a touch away, for the tests. */
    int touchesLost() {
        return touchesLost;
    }

    /** Out of sight in the middle of a touch, such as when a second finger opens the apps. */
    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (!isVisible) {
            fingerLost();
        }
    }

    // ---- A widget carried over the bar -----------------------------------------------------

    /** The tab at this point of the screen, or null. The grip is not a tab. */
    BarTab tabUnder(float screenX, float screenY) {
        if (plan == null || !isShown()) {
            return null;
        }
        int[] origin = new int[2];
        getLocationOnScreen(origin);
        float x = screenX - origin[0];
        float y = screenY - origin[1];
        int index = plan.holds(x, y) ? plan.tabAt(x, y) : -1;
        return index < 0 ? null : tabs.get(index).shown;
    }

    /** Lights the tab that a carried widget would go into, and says its name. Null for none. */
    void aimAt(BarTab wanted) {
        Tab next = null;
        for (Tab each : tabs) {
            if (each.shown == wanted) {
                next = each;
            }
        }
        if (next == aimed) {
            return;
        }
        if (aimed != null) {
            aimed.setLifted(false);
        }
        aimed = next;
        if (aimed != null) {
            aimed.setLifted(true);
            name.setText(aimed.shown.name);
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        placeName();
        wake();
    }

    // ---- What is on the bar --------------------------------------------------------------

    /** The middle of the bar itself inside a child that also covers the sliver beside the bar. */
    private float middleX(View child) {
        return plan.isUpright() ? (plan.left + plan.right) / 2 - child.getLeft() : child.getWidth() / 2f;
    }

    private float middleY(View child) {
        return plan.isUpright() ? child.getHeight() / 2f : (plan.top + plan.bottom) / 2 - child.getTop();
    }

    /** The short line that says: take me here. */
    private final class Grip extends View {
        private static final int LONG_DP = 20;
        private static final int THICK_DP = 4;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

        Grip(Context context) {
            super(context);
            ink.setColor(context.getColor(R.color.art_line));
            ink.setAlpha(180);
            ink.setStrokeWidth(THICK_DP * dp);
            ink.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (plan == null) {
                return;
            }
            // Past the middle of its room, because the bar's round end takes some of it.
            float half = (LONG_DP - THICK_DP) * dp / 2;
            if (plan.isUpright()) {
                float x = middleX(this);
                float y = getHeight() * 0.5f;
                canvas.drawLine(x - half, y, x + half, y, ink);
            } else {
                float x = getWidth() * 0.6f;
                float y = middleY(this);
                canvas.drawLine(x, y - half, x, y + half, ink);
            }
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return "android.widget.Button";
        }
    }

    /** One symbol. Lifted, it stands on a round in the opposite tone. */
    private final class Tab extends View {
        private static final int ROUND_DP = 40;
        private static final int PRESSED_ALPHA = 40;
        private static final int COUNT_HIGH_DP = 16;
        private static final int COUNT_TEXT_DP = 11;
        /** From the middle of the symbol to the end and to the top of the number. */
        private static final int COUNT_ASIDE_DP = 20;
        private static final int COUNT_UP_DP = 19;
        private static final int MOST_SHOWN = 99;
        final BarTab shown;
        private final Drawable symbol;
        private final Drawable symbolLifted;
        private final Paint round = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint underCount = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint inCount = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean isLifted;

        Tab(Context context, BarTab shown, Context swapped) {
            super(context);
            this.shown = shown;
            setId(shown.viewId);
            sayWhatItIs();
            inCount.setTextAlign(Paint.Align.CENTER);
            inCount.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            inCount.setTextSize(COUNT_TEXT_DP * dp); // Not bigger with larger text, or it would cover the symbol.
            symbol = context.getDrawable(shown.symbol).mutate();
            symbolLifted = swapped.getDrawable(shown.symbol).mutate();
            round.setColor(context.getColor(R.color.art_line));
            setOnClickListener(view -> {
                if (listener != null) {
                    listener.open(shown);
                }
            });
            if (shown.isOwners) {
                // For a screen reader. The bar takes every touch itself.
                setOnLongClickListener(view -> {
                    if (listener != null) {
                        listener.held(shown);
                    }
                    return true;
                });
            }
        }

        private int count() {
            return shown.id.equals(counted) ? count : 0;
        }

        /** For a screen reader. The Summary's tab opens a page, and the others open a drawer. */
        void sayWhatItIs() {
            setContentDescription(count() > 0 ? getResources().getQuantityString(R.plurals.summary_on_the_bar,
                    count(), count()) : shown.id.equals(Drawer.SUMMARY.name()) ? shown.name
                    : getContext().getString(R.string.drawer_of, shown.name));
        }

        void setLifted(boolean on) {
            isLifted = on;
            setElevation((on ? LIFTED_HEIGHT_DP : SYMBOL_HEIGHT_DP) * dp); // Over the ones it passes.
            invalidate();
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (plan == null) {
                return;
            }
            float x = middleX(this);
            float y = middleY(this);
            if (isLifted || isPressed()) {
                round.setAlpha(isLifted ? 255 : PRESSED_ALPHA);
                canvas.drawCircle(x, y, ROUND_DP * dp / 2, round);
            }
            Drawable drawn = isLifted ? symbolLifted : symbol;
            // On a low screen a tab gets less room than its symbol wants.
            int half = Math.round(Math.min(shown.symbolDp * dp, plan.tab * shown.symbolDp / 28f) / 2);
            drawn.setBounds(Math.round(x) - half, Math.round(y) - half,
                    Math.round(x) + half, Math.round(y) + half);
            drawn.draw(canvas);
            if (count() > 0) {
                drawCount(canvas, x, y);
            }
        }

        /** In our own ink and not in a colour, because colour is only for status. Lifted, it swaps with the symbol. */
        private void drawCount(Canvas canvas, float x, float y) {
            String words = count() > MOST_SHOWN ? MOST_SHOWN + "+" : Integer.toString(count());
            underCount.setColor(getContext().getColor(isLifted ? R.color.art_ground : R.color.art_line));
            inCount.setColor(getContext().getColor(isLifted ? R.color.art_line : R.color.art_ground));
            float high = COUNT_HIGH_DP * dp;
            float across = Math.max(high, inCount.measureText(words) + 8 * dp);
            float right = Math.min(getWidth(), x + COUNT_ASIDE_DP * dp);
            float top = Math.max(0, y - COUNT_UP_DP * dp);
            canvas.drawRoundRect(right - across, top, right, top + high, high / 2, high / 2, underCount);
            canvas.drawText(words, right - across / 2,
                    top + high / 2 - (inCount.ascent() + inCount.descent()) / 2, inCount);
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return "android.widget.Button";
        }
    }
}
