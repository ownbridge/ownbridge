package app.ownbridge;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * A finger carrying one child of a vertical column up or down to another place in it: a widget in
 * a drawer, or a tab on a side. The child follows the finger. The ones it passes slide a step out
 * of its way, so where it would land is plain to see. Nothing is changed until the finger lets go,
 * and then the owner of the column is told which place the child chose.
 */
final class ColumnDrag implements LongPressFrame.Drag {
    /** What happens when the finger lets go over a different place. */
    interface Moved {
        /** The child now belongs at this place of the column, counting from the top. */
        void to(int index);
    }

    /**
     * A place on the screen that takes the child away instead of moving it in the column (the top
     * bin, for a widget). Optional.
     */
    interface Bin {
        /** The finger is over this point of the screen. True if that is over the bin. */
        boolean fingerAt(float screenX, float screenY);

        /** The finger let go over this point. True if the bin took the child. */
        boolean dropped(float screenX, float screenY);

        /** The carry is over, however it ended. */
        void ended();
    }

    private static final int LIFT_DP = 24;

    private final View child;
    private final ViewGroup column;
    private final Moved moved;
    private final Bin bin;
    private final float lift;
    private boolean started;
    private int from;
    private int target;
    private float fingerX;
    private float fingerY;
    private boolean overBin;
    /** Parents that were made to stop cutting off their children while the child is carried. */
    private final List<ViewGroup> unclipped = new ArrayList<>();
    private final List<ViewGroup> unclippedPadding = new ArrayList<>();
    /** Views lifted so they draw over their siblings (the drawer's title) while carried. */
    private final List<View> raised = new ArrayList<>();

    ColumnDrag(View child, ViewGroup column, Moved moved) {
        this(child, column, moved, null);
    }

    ColumnDrag(View child, ViewGroup column, Moved moved, Bin bin) {
        this.child = child;
        this.column = column;
        this.moved = moved;
        this.bin = bin;
        lift = LIFT_DP * child.getResources().getDisplayMetrics().density;
    }

    @Override
    public void fingerAt(float screenX, float screenY) {
        fingerX = screenX;
        fingerY = screenY;
        overBin = bin != null && bin.fingerAt(screenX, screenY);
    }

    @Override
    public void moved(float dx, float dy) {
        if (!started) {
            started = true;
            from = column.indexOfChild(child);
            target = from;
            floatUp();
        }
        // Raised, not reordered: the parent is in the middle of handing out this touch.
        child.setTranslationY(dy);
        child.setTranslationZ(lift);
        // Over the bin the others stay put: the widget is not going to a place in the column.
        target = overBin ? from : placeFor(dy);
        makeRoom();
    }

    @Override
    public void dropped(float dx, float dy, boolean carried) {
        int chosen = target;
        boolean wasStarted = started;
        putBack();
        boolean taken = carried && wasStarted && bin != null && bin.dropped(fingerX, fingerY);
        if (bin != null) {
            bin.ended();
        }
        if (!taken && carried && wasStarted && chosen != from) {
            moved.to(chosen);
        }
    }

    @Override
    public void cancelled() {
        putBack();
        if (bin != null) {
            bin.ended();
        }
    }

    /** Where the child would land: after every other child whose middle is above its own middle. */
    private int placeFor(float dy) {
        float middle = child.getTop() + child.getHeight() / 2f + dy;
        int place = 0;
        for (int i = 0; i < column.getChildCount(); i++) {
            View other = column.getChildAt(i);
            if (other != child && other.getTop() + other.getHeight() / 2f < middle) {
                place++;
            }
        }
        return place;
    }

    /** The children between where it was and where it would land slide one step the other way. */
    private void makeRoom() {
        float step = child.getHeight() + gapBelow(child);
        for (int i = 0; i < column.getChildCount(); i++) {
            View other = column.getChildAt(i);
            if (other == child) {
                continue;
            }
            float shift = 0;
            if (i > from && i <= target) {
                shift = -step;
            } else if (i < from && i >= target) {
                shift = step;
            }
            other.setTranslationY(shift);
        }
    }

    /**
     * Carried up out of its column, the child must not be cut off by the scrolling drawer round it,
     * and must draw over the drawer's title. So every parent up to the root stops clipping, and the
     * part of the screen holding the child is lifted over its neighbours. Undone in
     * {@link #putBack}.
     */
    private void floatUp() {
        float lifted = lift;
        View at = column;
        while (at.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) at.getParent();
            if (parent.getId() == R.id.root) {
                break;
            }
            if (parent.getClipChildren()) {
                parent.setClipChildren(false);
                unclipped.add(parent);
            }
            if (parent.getClipToPadding()) {
                parent.setClipToPadding(false);
                unclippedPadding.add(parent);
            }
            at.setTranslationZ(lifted);
            raised.add(at);
            at = parent;
        }
        if (at != column) {
            at.setTranslationZ(lifted);
            raised.add(at);
        }
    }

    private void putBack() {
        for (ViewGroup each : unclipped) {
            each.setClipChildren(true);
        }
        unclipped.clear();
        for (ViewGroup each : unclippedPadding) {
            each.setClipToPadding(true);
        }
        unclippedPadding.clear();
        for (View each : raised) {
            each.setTranslationZ(0);
        }
        raised.clear();
        started = false;
        for (int i = 0; i < column.getChildCount(); i++) {
            column.getChildAt(i).setTranslationY(0);
        }
        child.setTranslationZ(0);
    }

    private static int gapBelow(View view) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        return params instanceof LinearLayout.LayoutParams
                ? ((LinearLayout.LayoutParams) params).bottomMargin : 0;
    }
}
