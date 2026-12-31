// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What clearing would have done with the last week, by the owner's lists as they are now. So the owner can see it before
 * switching it on, and nothing is cleared by looking. It is made of what the log and the Summary kept, and those do not
 * keep everything, so the numbers are only about right. Plain Java.
 */
final class ClearForecast {
    static final class App {
        final String app;
        int cleared;

        private App(String app) {
            this.app = app;
        }
    }

    int cleared;
    int stays;
    /** Those of which something would have gone, the most first. */
    final List<App> apps = new ArrayList<>();
    /** The apps that sent something that looked like a login code. */
    final Set<String> sentCodes = new HashSet<>();

    /** @param canBeOpened whether the owner finds the app in the list of all apps, see {@link Clearer#canBeOpened} */
    ClearForecast(List<LogEntry> log, List<SummaryItem> summary, OwnerLists lists, Predicate<String> canBeOpened) {
        Map<String, Boolean> openable = new HashMap<>();
        Predicate<String> isAnApp = app -> openable.computeIfAbsent(app, canBeOpened::test);
        Map<String, App> byApp = new HashMap<>();
        Set<String> reminders = new HashSet<>();
        Set<String> chatsThatStay = new HashSet<>();
        for (LogEntry each : log) {
            if (each.withheld == LogEntry.Withheld.CODE) {
                sentCodes.add(each.app);
            }
            if (each.withheld != LogEntry.Withheld.NOTHING && !each.own) {
                // A call, an alarm, or one without words. The Summary has no line for most of those.
                if (goesWithoutWords(each, lists) && isAnApp.test(each.app)) {
                    cleared++;
                    byApp.computeIfAbsent(each.app, App::new).cleared++;
                } else {
                    stays++;
                    // A chat with one like that in it stays as a whole.
                    chatsThatStay.add(nameOf(each.app, each.at, each.chatId));
                }
            }
            if (ClearRules.isReminder(each.category)) {
                reminders.add(nameOf(each.app, each.at, each.sent)); // The Summary does not keep what its app calls it.
            }
        }
        for (SummaryItem each : summary) {
            if (each.own || each.withheld != LogEntry.Withheld.NOTHING) {
                continue;
            }
            boolean isChat = each.kind == SummaryItem.Kind.PERSON || each.kind == SummaryItem.Kind.GROUP;
            String category = reminders.contains(nameOf(each.app, each.at, each.sent)) ? "reminder" : "";
            if (!isAnApp.test(each.app)
                    || isChat && chatsThatStay.contains(nameOf(each.app, each.at, each.thread)) || ClearRules.isWanted(each.app, each.kindId,
                    each.chatName.isEmpty() ? 0 : each.thread, isChat, category, lists)) {
                stays++;
            } else {
                cleared++;
                byApp.computeIfAbsent(each.app, App::new).cleared++;
            }
        }
        apps.addAll(byApp.values());
        apps.sort((a, b) -> a.cleared != b.cleared ? Integer.compare(b.cleared, a.cleared) : a.app.compareTo(b.app));
    }

    /** As {@link ClearRules#mayGoWithoutWords}, as far as the log can tell. It does not know the kind. */
    private static boolean goesWithoutWords(LogEntry entry, OwnerLists lists) {
        return (entry.withheld == LogEntry.Withheld.CODE || entry.withheld == LogEntry.Withheld.SECRET)
                && entry.chatId == 0 && !entry.category.equals("msg") && !lists.hasChatOf(entry.app)
                && lists.say(entry.app, 0, 0) == OwnerLists.Verdict.BLACK;
    }

    private static String nameOf(String app, long at, long number) {
        return app + " " + at + " " + number;
    }
}
