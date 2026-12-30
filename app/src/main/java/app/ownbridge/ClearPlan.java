// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Decides when to clear, and which notifications to leave alone because their app keeps putting them back. A
 * notification that comes back after it was cleared is a new one for Android, so it makes its sound again. Without
 * these rules an app that counts down would tick at every step.
 *
 * <p>Only in memory, and only numbers, no words. The times are of a clock that nobody can change. Plain Java. For one
 * thread.
 */
final class ClearPlan {
    /** Posted twice within this time, it may well change again at once. */
    static final long BUSY_WITHIN_MS = 2_000;
    static final long STILL_FOR_MS = 1_000;
    static final long LONGEST_WAIT_MS = 3_000;
    static final long HOUR_MS = 60 * 60 * 1000L;
    /** An app that puts the same back so soon, and so often in a row, does it on purpose. */
    static final long BACK_WITHIN_MS = 2_000;
    /** The same while the lists decide. On Quiet the owner wants silence, so there it has to be sooner. */
    static final long BACK_WITHIN_ON_LISTS_MS = 10_000;
    static final int TIMES_BACK = 3;
    private static final int MOST_NAMES = 500;
    private static final int MOST_PACKS = 200;
    private static final long NEVER = -1;

    /** What is known of the notification that goes by one name. */
    private static final class Name {
        long postedAt = NEVER;
        long busySince = NEVER;
        long clearedAt = NEVER;
        /** What it said when it was cleared. */
        long said;
        /** Nobody has looked yet whether it came back after that. */
        boolean mayComeBack;
        int timesBack;
        long aloneUntil = NEVER;
        /** Its app asked for one sound only, so once it stays Android keeps it silent. */
        boolean aloneWhileItShows;
        long leftAloneAt = NEVER;
    }

    private final Map<String, Name> names = new LinkedHashMap<String, Name>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Name> eldest) {
            return size() > MOST_NAMES;
        }
    };
    /** The packs of which something was cleared. */
    private final Map<String, Boolean> packs = new LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MOST_PACKS;
        }
    };

    private Name name(String key) {
        return names.computeIfAbsent(key, each -> new Name());
    }

    // ---- When -----------------------------------------------------------------------------

    /** It was posted, also if nobody wants to clear it. */
    void posted(String key, long now) {
        Name name = name(key);
        boolean busy = name.postedAt != NEVER && now - name.postedAt <= BUSY_WITHIN_MS;
        name.busySince = !busy ? NEVER : name.busySince != NEVER ? name.busySince : now;
        name.postedAt = now;
    }

    /** How long to wait before it is cleared. Not at all, unless it changes all the time. */
    long waitFor(String key, long now) {
        Name name = name(key);
        return name.busySince == NEVER ? 0
                : Math.max(0, Math.min(name.postedAt + STILL_FOR_MS, name.busySince + LONGEST_WAIT_MS) - now);
    }

    // ---- What comes back ------------------------------------------------------------------

    /** Whether it is left on the screen already, as {@link #leaveAlone} said. */
    boolean isLeftAlone(String key, long now) {
        Name name = name(key);
        return name.aloneWhileItShows || name.aloneUntil != NEVER && now < name.aloneUntil;
    }

    /**
     * Whether to leave it on the screen, because its app would only put it back. To be asked once each time it is
     * posted.
     *
     * @param said a number for all of its words
     * @param oneSound its app asked for a sound only the first time
     * @param backWithin how soon the same words must be back to count as put back on purpose
     * @param news it is a chat with something new in it. That is somebody who writes, and not an app that insists
     */
    boolean leaveAlone(String key, long said, boolean oneSound, boolean news, long backWithin, long now) {
        Name name = name(key);
        boolean back = name.mayComeBack;
        name.mayComeBack = false;
        if (news) {
            name.timesBack = 0;
            return false;
        }
        if (isLeftAlone(key, now)) {
            return true;
        }
        if (back) {
            boolean insists = said == name.said && now - name.clearedAt <= backWithin;
            name.timesBack = insists ? name.timesBack + 1 : 0;
            if (name.timesBack >= TIMES_BACK) {
                name.timesBack = 0;
                name.aloneUntil = now + HOUR_MS;
                return true;
            }
        }
        boolean clearedLately = name.clearedAt != NEVER && now - name.clearedAt < HOUR_MS;
        // Once an hour, or an alarm that is posted anew every half minute would ring each time.
        if (oneSound && clearedLately && (name.leftAloneAt == NEVER || now - name.leftAloneAt >= HOUR_MS)) {
            name.leftAloneAt = now;
            name.aloneWhileItShows = true;
            return true;
        }
        return false;
    }

    /** Whether it is left alone because its app insists, for the page to say so. */
    boolean insists(String key, long now) {
        Name name = name(key);
        return name.aloneUntil != NEVER && now < name.aloneUntil;
    }

    /** Android took it away because we asked. */
    void cleared(String key, String pack, long said, long now) {
        Name name = name(key);
        name.clearedAt = now;
        name.busySince = NEVER;
        name.said = said;
        name.mayComeBack = true;
        name.aloneWhileItShows = false;
        if (!pack.isEmpty()) {
            packs.put(pack, true);
        }
    }

    /** It went away for any other reason. */
    void gone(String key) {
        if (names.containsKey(key)) {
            names.get(key).aloneWhileItShows = false;
        }
    }

    /**
     * Whether something of this pack was cleared. Then the line that sums it up, such as "5 messages from 3 chats", has
     * nothing in it that is not known, although nothing else of the pack is showing.
     */
    boolean clearedIn(String pack) {
        return !pack.isEmpty() && packs.get(pack) != null;
    }
}
