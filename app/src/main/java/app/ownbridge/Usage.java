// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Ranks the apps opened from OwnBridge, so it needs no permission. Each opening adds one point, and
 * points halve every week, so both how often and how lately count. Plain Java, tested on a computer.
 */
final class Usage {
    private static final double HALF_LIFE_MILLIS = 7 * 24 * 60 * 60 * 1000.0;

    private static final class Score {
        final double points;
        final long at;

        Score(double points, long at) {
            this.points = points;
            this.at = at;
        }

        double pointsAt(long now) {
            return points * Math.pow(0.5, Math.max(0, now - at) / HALF_LIFE_MILLIS);
        }
    }

    private final Map<String, Score> scores = new HashMap<>();

    static Usage parse(String saved) {
        Usage usage = new Usage();
        for (String line : saved.split("\n")) {
            String[] parts = line.split("\t");
            if (parts.length == 3) {
                try {
                    usage.scores.put(parts[0],
                            new Score(Double.parseDouble(parts[1]), Long.parseLong(parts[2])));
                } catch (NumberFormatException damaged) {
                    // A damaged line is skipped, so it cannot stop the home screen drawing.
                }
            }
        }
        return usage;
    }

    String format() {
        StringBuilder saved = new StringBuilder();
        for (Map.Entry<String, Score> entry : scores.entrySet()) {
            saved.append(entry.getKey()).append('\t').append(entry.getValue().points)
                    .append('\t').append(entry.getValue().at).append('\n');
        }
        return saved.toString();
    }

    void opened(String key, long now) {
        Score before = scores.get(key);
        scores.put(key, new Score((before == null ? 0 : before.pointsAt(now)) + 1, now));
    }

    /** Every app opened so far, the most used first. */
    List<String> ranked(long now) {
        List<String> keys = new ArrayList<>(scores.keySet());
        keys.sort((a, b) -> Double.compare(scores.get(b).pointsAt(now), scores.get(a).pointsAt(now)));
        return keys;
    }
}
