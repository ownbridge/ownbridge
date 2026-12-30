// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.Person;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.List;

/**
 * Copies out of one notification what the Guardian needs, and no more than so many signs of it. An app
 * can put anything in there, also something made to cause a fault. That must not count as a fault of
 * the Guardian's own, or any app could put it to sleep. So it is noted as "not understood".
 */
final class NoticeReader {
    /** The log keeps far less. What is behind the line that is kept may still give away a login code. */
    private static final int LONGEST = 2000;
    private static final int LONGEST_NAME = 200;
    private static final int MOST_MESSAGES = 50;
    /** For all the messages in one notification together. The newest come first. */
    private static final int MOST_SIGNS = 20_000;

    /** Android's own mark for a notification that its app draws. It has no name that apps can use. */
    private static final String HAS_OWN_LAYOUT = "android.contains.customView";

    /** Its app asked for the whole screen and Android refused that. This has no name for apps either. */
    private static final int WHOLE_SCREEN_REFUSED = 0x00004000;

    private NoticeReader() {
    }

    /** Only for one of the owner's own profile. */
    static Notice read(StatusBarNotification posted, boolean late) {
        return read(posted, late, null);
    }

    /** @param ranking what Android says about all that is showing, for the name of its kind. Or null */
    static Notice read(StatusBarNotification posted, boolean late, NotificationListenerService.RankingMap ranking) {
        Notice notice = new Notice(posted.getPackageName(), brief(posted.getKey()),
                posted.getPostTime());
        notice.late = late;
        try {
            Notification inside = posted.getNotification();
            readKind(notice, inside);
            notice.kindId = Notice.kindIdOf(notice.app, inside.getChannelId());
            notice.kindName = nameOfKind(posted, ranking);
            notice.pack = brief(posted.getGroupKey());
            notice.summary = (inside.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
            notice.secret = inside.visibility == Notification.VISIBILITY_SECRET;
            notice.clearable = posted.isClearable();
            notice.oneSound = (inside.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0;
            notice.ownLayout = inside.contentView != null || inside.bigContentView != null
                    || inside.headsUpContentView != null;
            if (inside.extras != null) {
                readWords(notice, inside.extras, inside.getShortcutId());
            }
        } catch (RuntimeException | StackOverflowError made) {
            notice.notUnderstood = true;
            notice.messages.clear();
            notice.full = "";
            notice.chatId = 0;
            notice.chatName = "";
            notice.kindName = "";
        }
        return notice;
    }

    /**
     * What its app calls this kind of notification. Android can keep a kind of its own for one chat, and that bears
     * the name of a person, so then there is none. That a name cannot be read must not cost the message its words.
     */
    private static String nameOfKind(StatusBarNotification posted, NotificationListenerService.RankingMap ranking) {
        try {
            NotificationListenerService.Ranking found = new NotificationListenerService.Ranking();
            if (ranking == null || !ranking.getRanking(posted.getKey(), found)) {
                return "";
            }
            NotificationChannel kind = found.getChannel();
            return kind == null || kind.getConversationId() != null
                    || !kind.getId().equals(posted.getNotification().getChannelId())
                    ? "" : cut(kind.getName(), LONGEST_NAME);
        } catch (RuntimeException noAnswer) {
            return "";
        }
    }

    private static void readKind(Notice notice, Notification inside) {
        notice.category = cut(inside.category, LONGEST_NAME);
        switch (notice.category) {
            case Notification.CATEGORY_CALL:
                notice.kind = Notice.Kind.CALL;
                break;
            case Notification.CATEGORY_MISSED_CALL:
                notice.kind = Notice.Kind.MISSED_CALL;
                break;
            case Notification.CATEGORY_ALARM:
                notice.kind = Notice.Kind.ALARM;
                break;
            case Notification.CATEGORY_TRANSPORT:
            case Notification.CATEGORY_PROGRESS:
            case Notification.CATEGORY_SERVICE:
            case Notification.CATEGORY_NAVIGATION:
            case Notification.CATEGORY_STOPWATCH:
            case Notification.CATEGORY_LOCATION_SHARING:
                notice.lasting = true;
                break;
            default:
                break;
        }
        notice.lasting |= (inside.flags
                & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0;
        notice.mustStay = inside.fullScreenIntent != null
                || (inside.flags & (Notification.FLAG_NO_CLEAR | Notification.FLAG_INSISTENT
                        | WHOLE_SCREEN_REFUSED)) != 0;
    }

    /** @param shortcut what Android knows a conversation by, or null */
    private static void readWords(Notice notice, Bundle extras, String shortcut) {
        String style = text(extras, Notification.EXTRA_TEMPLATE);
        if (style.endsWith("$CallStyle") && notice.kind == Notice.Kind.OTHER) {
            notice.kind = Notice.Kind.CALL;
        }
        notice.lasting |= style.endsWith("MediaStyle") || style.endsWith("MediaCustomViewStyle")
                || extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0;
        notice.mustStay |= extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE);
        notice.ownLayout |= extras.getBoolean(HAS_OWN_LAYOUT) || style.contains("CustomViewStyle");
        if (notice.kind != Notice.Kind.OTHER) {
            return; // Its words are not kept, so they are not read either.
        }
        notice.title = cut(extras.getCharSequence(Notification.EXTRA_TITLE), LONGEST_NAME);
        notice.text = text(extras, Notification.EXTRA_TEXT);
        if (notice.text.trim().isEmpty()) {
            notice.text = text(extras, Notification.EXTRA_BIG_TEXT);
        }
        if (notice.text.trim().isEmpty()) {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            notice.text = lines == null || lines.length == 0 ? "" : cut(lines[0], LONGEST);
        }
        notice.mustStay |= isLonger(extras.getCharSequence(Notification.EXTRA_TITLE), LONGEST_NAME)
                || isLonger(extras.getCharSequence(Notification.EXTRA_TEXT), LONGEST);
        readFull(notice, extras);
        notice.smallText = !text(extras, Notification.EXTRA_SUB_TEXT).trim().isEmpty()
                || !text(extras, Notification.EXTRA_SUMMARY_TEXT).trim().isEmpty();
        notice.more = hasPicture(extras, style) || saysMoreThan(notice, extras);
        readBehind(notice, extras);
        notice.chat = cut(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE), LONGEST_NAME);
        notice.group = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION);
        readMessages(notice, extras);
        if (!notice.messages.isEmpty() || notice.category.equals(Notification.CATEGORY_MESSAGE)) {
            notice.chatId = Notice.chatIdOf(notice.app, shortcut);
            notice.chatName = shortcut == null ? "" : shortcut;
        }
    }

    /**
     * The short text, the long one or the list of lines, whichever has the most in it. Apps differ in where they
     * put the whole of it.
     */
    private static void readFull(Notice notice, Bundle extras) {
        takeIfLonger(notice, extras.getCharSequence(Notification.EXTRA_TEXT));
        takeIfLonger(notice, extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null) {
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < lines.length && all.length() <= LONGEST; i++) {
                all.append(i == 0 ? "" : "\n").append(cut(lines[i], LONGEST));
            }
            takeIfLonger(notice, all);
        }
    }

    /** Not the small picture beside the words, because nearly all have one. */
    private static boolean hasPicture(Bundle extras, String style) {
        return extras.containsKey(Notification.EXTRA_PICTURE) || extras.containsKey(Notification.EXTRA_PICTURE_ICON)
                || style.endsWith("$BigPictureStyle");
    }

    /** Whether its app put other words beside those in {@link Notice#full}. For the small ones above it see {@link Notice#smallText}. */
    private static boolean saysMoreThan(Notice notice, Bundle extras) {
        String all = notice.title + "\n" + notice.full;
        boolean more = !all.contains(text(extras, Notification.EXTRA_TEXT).trim())
                || !all.contains(text(extras, Notification.EXTRA_BIG_TEXT).trim())
                || !all.contains(text(extras, Notification.EXTRA_TITLE_BIG).trim());
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        for (int i = 0; lines != null && i < Math.min(lines.length, MOST_MESSAGES); i++) {
            more |= !all.contains(cut(lines[i], LONGEST).trim());
        }
        return more;
    }

    private static void takeIfLonger(Notice notice, CharSequence words) {
        String read = cut(words, LONGEST);
        if (ManyLines.longer(notice.full, read) != notice.full) {
            notice.full = read;
            notice.fullIsCut = isLonger(words, LONGEST);
        }
    }

    /** The owner can unfold these on the screen, so a code in them counts too. */
    private static void readBehind(Notice notice, Bundle extras) {
        StringBuilder behind = new StringBuilder();
        for (String name : new String[] {Notification.EXTRA_BIG_TEXT, Notification.EXTRA_TITLE_BIG,
                Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT}) {
            CharSequence words = extras.getCharSequence(name);
            notice.mustStay |= isLonger(words, LONGEST);
            behind.append(cut(words, LONGEST)).append('\n');
        }
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null) {
            notice.mustStay |= lines.length > MOST_MESSAGES;
            for (int i = 0; i < Math.min(lines.length, MOST_MESSAGES); i++) {
                notice.mustStay |= isLonger(lines[i], LONGEST_NAME);
                behind.append(cut(lines[i], LONGEST_NAME)).append('\n');
            }
        }
        notice.behind = behind.toString();
    }

    private static void readMessages(Notice notice, Bundle extras) {
        Parcelable[] packed = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (packed == null) {
            return;
        }
        Person owner = extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON);
        Parcelable[] newest = Arrays.copyOfRange(packed,
                Math.max(0, packed.length - MOST_MESSAGES), packed.length);
        List<Notification.MessagingStyle.Message> found =
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(newest);
        int signs = 0;
        for (int i = found.size() - 1; i >= 0 && signs < MOST_SIGNS; i--) {
            Notification.MessagingStyle.Message each = found.get(i);
            Person sender = each.getSenderPerson();
            Notice.Message message = new Notice.Message(
                    sender == null ? "" : cut(sender.getName(), LONGEST_NAME),
                    cut(each.getText(), LONGEST), each.getTimestamp(), isOwner(sender, owner),
                    isLonger(each.getText(), LONGEST), each.getDataUri() != null || each.getDataMimeType() != null);
            signs += message.sender.length() + message.text.length();
            notice.messages.add(0, message);
            notice.mustStay |= isLonger(each.getText(), LONGEST);
        }
        notice.mustStay |= notice.messages.size() < packed.length;
    }

    /**
     * Android's rule: a message without a sender is the owner's. Otherwise only the key of the person
     * counts and never the name, because anyone can call themselves what they like.
     */
    private static boolean isOwner(Person sender, Person owner) {
        return sender == null || owner != null && owner.getKey() != null
                && owner.getKey().equals(sender.getKey());
    }

    private static String text(Bundle extras, String name) {
        return cut(extras.getCharSequence(name), LONGEST);
    }

    private static boolean isLonger(CharSequence words, int most) {
        return words != null && words.length() > most;
    }

    private static String cut(CharSequence words, int longest) {
        if (words == null) {
            return "";
        }
        return words.length() <= longest ? words.toString() : words.subSequence(0, longest).toString();
    }

    /** Whether it only sums up the others in its pack. An app can make one that cannot be read. */
    static boolean isSummary(StatusBarNotification posted) {
        Notification inside = posted.getNotification();
        return inside != null && (inside.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }

    /** Android's name for a notification. The app chooses a part of it, so it can be very long. */
    static String brief(String name) {
        return name == null ? "" : name.length() <= LONGEST_NAME ? name
                : cut(name, LONGEST_NAME) + LogEntry.markOf(name);
    }
}
