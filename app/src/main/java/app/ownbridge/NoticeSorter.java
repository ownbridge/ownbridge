// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Apps post the same notification again and again: a chat with every new message, a download with
 * every step. This remembers which ones are showing, so that each is logged once. Only in memory, and
 * only numbers, no words. Plain Java. For one thread.
 */
final class NoticeSorter {
    /** Android lets one app show 50 or so. */
    private static final int MOST_SHOWING = 1000;

    private static final class Showing {
        final String pack;
        final boolean summary;
        /** What it said last, as a number. */
        final int said;

        Showing(String pack, boolean summary, int said) {
            this.pack = pack;
            this.summary = summary;
            this.said = said;
        }
    }

    private final Map<String, Showing> showing =
            new LinkedHashMap<String, Showing>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Showing> eldest) {
                    return size() > MOST_SHOWING;
                }
            };

    /**
     * The lines for the log. A message that was logged before is among them: the log itself knows
     * those, also after a restart. Anything else comes once, and again only when its words change.
     *
     * @param rules what the owner decided, or null if that is not known
     */
    List<LogEntry> sort(Notice notice, GuardianRules rules, long now) {
        if (notice.summary && othersInPack(notice)) {
            return new ArrayList<>(); // The others in the pack say it all.
        }
        List<LogEntry> entries = NoticeRules.entries(notice, rules, now);
        int said = 0;
        for (LogEntry each : entries) {
            said = 31 * (31 * said + each.who.hashCode()) + each.line.hashCode();
        }
        Showing before = showing.remove(notice.key);
        showing.put(notice.key, new Showing(notice.pack, notice.summary, said));
        boolean known = before != null && (notice.lasting || before.said == said);
        return known && notice.messages.isEmpty() ? new ArrayList<>() : entries;
    }

    /** It is no longer showing. If it comes back, it is a new one. */
    void gone(String key) {
        showing.remove(key);
    }

    /** After a time of not listening: whatever is no longer showing went away meanwhile. */
    void keepOnly(Collection<String> keys) {
        showing.keySet().retainAll(keys);
    }

    private boolean othersInPack(Notice notice) {
        for (Showing each : showing.values()) {
            if (!each.summary && !each.pack.isEmpty() && each.pack.equals(notice.pack)) {
                return true;
            }
        }
        return false;
    }
}
