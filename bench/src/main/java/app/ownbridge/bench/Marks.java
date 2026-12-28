// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.ownbridge.bench.Score.Mark;

/**
 * What the owner said about each notification. Each mark hangs on the words of the item too, so if an item is
 * changed later its old mark no longer counts. They can be copied out as text and put back, because a test build
 * signed with a new throwaway key can only be installed after the old one is removed.
 */
final class Marks {
    private static final String LETTERS = "mns"; // In the order of Mark.
    private static final Pattern PAIR = Pattern.compile("\\b(n[0-9]{3}\\.[0-9a-f]{1,8})=([" + LETTERS + "])");

    private final SharedPreferences saved;

    Marks(Context context) {
        saved = context.getSharedPreferences("marks", Context.MODE_PRIVATE);
    }

    static String name(Lists.Item item) {
        return item.id() + "." + Integer.toHexString(item.planted().text.hashCode());
    }

    Mark of(Lists.Item item) {
        int letter = LETTERS.indexOf(saved.getString(name(item), "?"));
        return letter < 0 ? null : Mark.values()[letter];
    }

    void set(Lists.Item item, Mark mark) {
        saved.edit().putString(name(item), String.valueOf(LETTERS.charAt(mark.ordinal()))).apply();
    }

    Map<String, Mark> all(List<Lists.Item> items) {
        Map<String, Mark> marks = new HashMap<>();
        for (Lists.Item item : items) {
            Mark mark = of(item);
            if (mark != null) {
                marks.put(item.id(), mark);
            }
        }
        return marks;
    }

    String asText(List<Lists.Item> items) {
        StringBuilder text = new StringBuilder("OwnBridge bench marks:");
        for (Lists.Item item : items) {
            Mark mark = of(item);
            if (mark != null) {
                text.append(' ').append(name(item)).append('=').append(LETTERS.charAt(mark.ordinal()));
            }
        }
        return text.toString();
    }

    /** Puts marks back and returns how many. Only for items that are in the list with the same words. */
    int putBack(String text, List<Lists.Item> items) {
        Map<String, Lists.Item> known = new HashMap<>();
        items.forEach(item -> known.put(name(item), item));
        Matcher pair = PAIR.matcher(text);
        int count = 0;
        while (pair.find()) {
            Lists.Item item = known.get(pair.group(1));
            if (item != null) {
                set(item, Mark.values()[LETTERS.indexOf(pair.group(2))]);
                count++;
            }
        }
        return count;
    }
}
