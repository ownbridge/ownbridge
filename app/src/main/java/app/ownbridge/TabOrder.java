package app.ownbridge;

import java.util.ArrayList;
import java.util.List;

/**
 * The order of the tabs down one side of the screen, as the owner left it. Plain Java, so it can
 * be tested on a computer. A tab missing from what was saved (one added by a later version) goes
 * after the saved ones in its usual place, and a saved name nobody wants any more is dropped.
 */
final class TabOrder {
    private TabOrder() {
    }

    /** The usual names, put in the saved order. */
    static List<String> apply(List<String> usual, String saved) {
        List<String> ordered = new ArrayList<>();
        for (String name : saved.split(",")) {
            if (usual.contains(name) && !ordered.contains(name)) {
                ordered.add(name);
            }
        }
        for (String name : usual) {
            if (!ordered.contains(name)) {
                ordered.add(name);
            }
        }
        return ordered;
    }

    static String format(List<String> names) {
        return String.join(",", names);
    }
}
