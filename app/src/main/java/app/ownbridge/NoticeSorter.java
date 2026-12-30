// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.Collection;
import java.util.LinkedHashMap;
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

    private final ClearPlan plan;

    /** @param plan knows of which packs something was cleared */
    NoticeSorter(ClearPlan plan) {
        this.plan = plan;
    }

    private final Map<String, Showing> showing =
            new LinkedHashMap<String, Showing>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Showing> eldest) {
                    return size() > MOST_SHOWING;
                }
            };

    /**
     * What to keep of it. A message that was kept before is among it: the log and the Summary know
     * those themselves, also after a restart. Anything else has a line for the log once, and again only when its
     * words change. For the Summary it is marked instead, because more may stand under the same first line.
     *
     * @param rules what the owner decided, or null if that is not known
     */
    NoticeRules.Kept sort(Notice notice, GuardianRules rules, long now) {
        if (notice.summary && (othersInPack(notice) || plan.clearedIn(notice.pack))) {
            return new NoticeRules.Kept(); // The others in the pack say it all.
        }
        NoticeRules.Kept kept = NoticeRules.keep(notice, rules, now);
        int said = 0;
        for (LogEntry each : kept.entries) {
            said = 31 * (31 * said + each.who.hashCode()) + each.line.hashCode();
        }
        Showing before = showing.remove(notice.key);
        showing.put(notice.key, new Showing(notice.pack, notice.summary, said));
        boolean known = before != null && (notice.lasting || before.said == said);
        kept.appeared = before == null;
        if (known && notice.messages.isEmpty()) {
            kept.entries.clear();
            kept.again = true;
        }
        return kept;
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
