// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * What a long press on a widget puts over it: a border, a handle on the bottom edge to drag the
 * height, on the desktop another on the right edge to drag the width, and three buttons (remove,
 * details, done). It sits on top of the widget, so while it is there the widget itself cannot be
 * tapped.
 *
 * The size changes as the finger moves, and is only kept as a new version when the finger lets
 * go. The sizes passed on are as the finger wants them, in dp. Rounding them to something a
 * drawer or the desktop grid allows is up to the listener.
 */
final class ResizeOverlay extends FrameLayout {
    interface Listener {
        /** The finger is moving: show this size, but do not keep it yet. */
        void dragging(int widthDp, int heightDp);

        /** The finger let go at this size. */
        void dragged(int widthDp, int heightDp);

        void remove();

        void details();

        void done();
    }

    private static final int BORDER_DP = 4;
    private static final int CORNER_DP = 12;
    private static final int HANDLE_AREA_DP = 44;
    private static final int HANDLE_WIDTH_DP = 72;
    private static final int HANDLE_THICKNESS_DP = 6;
    /** However the finger wanders, a size is never asked to be smaller than this. */
    private static final int SMALLEST_DP = 20;

    private final float dp;
    private final Listener listener;
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF edge = new RectF();
    private float fingerAtDown;
    private int sizeAtDown;
    private int widthNow;
    private int heightNow;

    /**
     * With {@code widthToo}, there is a handle on the right edge as well as the bottom one. With
     * {@code withButtons} the buttons are on the border. On the desktop they are not, because a
     * small widget is too small to hold them: {@link Desktop} puts them beside it.
     */
    ResizeOverlay(Context context, Listener listener, boolean widthToo, boolean withButtons) {
        super(context);
        this.listener = listener;
        dp = context.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        // Swallows touches meant for the widget below, which is not usable while it is edited.
        setClickable(true);
        border.setStyle(Paint.Style.STROKE);
        if (withButtons) {
            addView(buttons(context), new LayoutParams(LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END));
        }
        addView(handle(context, false), new LayoutParams(Math.round(HANDLE_WIDTH_DP * dp),
                Math.round(HANDLE_AREA_DP * dp), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        if (widthToo) {
            addView(handle(context, true), new LayoutParams(Math.round(HANDLE_AREA_DP * dp),
                    Math.round(HANDLE_WIDTH_DP * dp), Gravity.END | Gravity.CENTER_VERTICAL));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float inset = BORDER_DP * dp / 2;
        edge.set(inset, inset, getWidth() - inset, getHeight() - inset);
        // Dark with light in its middle, so it shows on a widget of any colour.
        border.setColor(getContext().getColor(R.color.art_dark));
        border.setStrokeWidth(BORDER_DP * dp);
        canvas.drawRoundRect(edge, CORNER_DP * dp, CORNER_DP * dp, border);
        border.setColor(getContext().getColor(R.color.art_light));
        border.setStrokeWidth(BORDER_DP * dp / 2);
        canvas.drawRoundRect(edge, CORNER_DP * dp, CORNER_DP * dp, border);
    }

    private View buttons(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp), 0);
        row.addView(button(context, R.string.remove_short, listener::remove));
        row.addView(button(context, R.string.widget_details, listener::details));
        row.addView(button(context, R.string.done, listener::done));
        return row;
    }

    static View button(Context context, int text, Runnable action) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView button = new TextView(context);
        button.setText(text);
        button.setTextSize(13);
        button.setTextColor(context.getColor(R.color.art_light));
        button.setGravity(Gravity.CENTER);
        button.setPadding(Math.round(12 * dp), Math.round(6 * dp), Math.round(12 * dp),
                Math.round(6 * dp));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(context.getColor(R.color.art_dark));
        pill.setCornerRadius(16 * dp);
        button.setBackground(pill);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        place.setMarginStart(Math.round(6 * dp));
        button.setLayoutParams(place);
        return button;
    }

    /**
     * A wide touch area with a small pill drawn in the middle, so a thumb can find it. The one on
     * the right edge is the same turned on its side.
     */
    private View handle(Context context, boolean sideways) {
        FrameLayout area = new FrameLayout(context);
        area.setId(sideways ? R.id.resize_handle_width : R.id.resize_handle);
        area.setContentDescription(context.getString(
                sideways ? R.string.resize_handle_width : R.string.resize_handle));
        View pill = new View(context);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(context.getColor(R.color.art_light));
        shape.setStroke(Math.round(dp), context.getColor(R.color.art_dark));
        shape.setCornerRadius(HANDLE_THICKNESS_DP * dp);
        pill.setBackground(shape);
        int along = Math.round(HANDLE_WIDTH_DP * dp);
        int across = Math.round(HANDLE_THICKNESS_DP * dp);
        area.addView(pill, new LayoutParams(sideways ? across : along, sideways ? along : across,
                Gravity.CENTER));
        area.setOnTouchListener((view, event) -> dragHandle(event, sideways));
        return area;
    }

    private boolean dragHandle(MotionEvent event, boolean sideways) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                fingerAtDown = sideways ? event.getRawX() : event.getRawY();
                sizeAtDown = Math.round((sideways ? getWidth() : getHeight()) / dp);
                widthNow = Math.round(getWidth() / dp);
                heightNow = Math.round(getHeight() / dp);
                // The widgets may sit in a scrolling list, which must not take the drag.
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float moved = (sideways ? event.getRawX() : event.getRawY()) - fingerAtDown;
                int wanted = Math.max(SMALLEST_DP, sizeAtDown + Math.round(moved / dp));
                if (sideways) {
                    widthNow = wanted;
                } else {
                    heightNow = wanted;
                }
                listener.dragging(widthNow, heightNow);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // Keeping the size redraws every widget, which takes this view off the screen.
                // That must wait until Android has finished handing out this touch.
                int finalWidth = widthNow;
                int finalHeight = heightNow;
                post(() -> listener.dragged(finalWidth, finalHeight));
                return true;
            default:
                return true;
        }
    }
}
