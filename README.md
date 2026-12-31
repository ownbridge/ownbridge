# OwnBridge

An Android home screen that you own, with your own AI assistant at the hub and a guard between you and the outside world.

Your data stays on your phone. You choose which AI it talks to, and you can switch.

**Status: early alpha, for developers and testers.** It is the maintainer's daily home screen, but it has not had an independent security review, and the AI parts are not built yet. Do not trust it with anything important.

**This page is a draft.** It will be checked line by line before we look for collaborators.

## Open pledge

We intend the core of official OwnBridge to stay open source. If that ever changes, every version already released stays open under Apache 2.0.

## What works today

- A launcher: desktop grid with widgets and app icons, drag and drop, pinned and most used apps, a bottom bar, search.
- One floating bar of tabs, on the left, right or bottom edge. Each tab opens a full-screen drawer of widgets with its own undo history. You can add, rename and remove tabs of your own, switch any tab off without losing what is in it, or switch off the whole bar.
- Four icons above your pinned apps, for Summary, Guardian, Assistant and Librarian. They stay when you switch their tab or the bar off. The Assistant and Librarian open their drawer of widgets for now.
- Settings for look, sizes, and dark, light, follow the phone or by time of day. A Send feedback row opens a ready-filled GitHub issue in your browser (it holds the app and Android version, nothing else, and nothing is sent until you submit it there).
- Save the layout and settings to a readable file, on the phone or in cloud storage. Load one back after a look at what is in it, and undo that.
- The Guardian can listen to your notifications, if you allow it in Android's settings. It takes something off your screen only if you ask for that: with Quiet, with clearing, or with Done in the Summary. It keeps a log of what it would have done with each one, with the name, the time and the first line. You can switch off any app and erase the log. The log and the Summary are kept for 7 days, in locked storage on the phone.
- The Summary lists what came in, with the messages in full: one line for each chat and each email, and one for all the rest of an app. Your lists and plain rules sort it, without AI: what is important to you first, then people and apps, then the rest, and what you have seen or done at the bottom. A reminder that has come back stands above all of it. You can fold each part. Done is on every line. Tap a line to read all of it, and to open the chat or the app, be reminded of it in 1, 4 or 8 hours, put the app on Quiet, or put it on a list. Its icon in the bar opens the page and shows how many lines have something new. What you did stays visible, with Undo, until you open the Summary again. While a reminder waits, the home screen shows the icon of its app with a small clock. If you switch it on, a silent notification says how much is new, in numbers only. It leaves out calls, alarms, the words of what looks like a login code (it can miss one), and the apps you switch off.
- Quiet silences one app for 1, 4 or 8 hours. What it sends is saved in the Summary first, and then goes off your screen. You may hear the very start of a sound. It goes over your white list, ends by itself, and shows on the home screen as "Zzz". Calls, alarms, login codes, what is going on, and whatever cannot be saved in full stay on your screen.
- Two lists of your own. Put an app, one kind of its notifications, or a chat on the white list, and it stands at the top of the Summary. An app or a kind on the black list stands at the bottom. A "?" on the page explains the order. While clearing is on they also decide what rings. Quiet goes over them.
- Clear what is not important: a switch that is off until you put it on. With it on, only what is on your white list still rings and stays on your screen, with calls, alarms, reminders, appointments, login codes and what is going on. All the rest is saved in the Summary first, and then goes off your screen. A page shows beforehand about what would have gone in the last week. One tap stops it, at any time.
- Locked storage (below). The Guardian's log, the Summary and your lists are in it.
- Comms, a second small app that goes online for OwnBridge (below). For now it is only a test with a made-up message.

## Coming next

The Guard (reads incoming mail and messages, flags scams), the assistant, and a wall that keeps text from outside away from anything that can act. Plans are kept outside this repository for now.

## Trying it

Android 12 or later. Official builds are on the Releases page, and every signed build is kept there.

**Install and update with [Obtainium](https://github.com/ImranR98/Obtainium).** Add `https://github.com/ownbridge/ownbridge` in it, switch on "Include prereleases", and put `ownbridge-[0-9]` in "Filter links by regex", under its additional options. A release holds two apps, and that picks OwnBridge. Comms is the other one. You need it only to try the test with the AI.

- **Why not just open the `.apk`?** Google Play Protect blocks apps that can read notifications when their file is opened from a browser, a messaging app or a file manager. That is about the kind of access, not about a fault it found in OwnBridge. We say so instead of hiding the access from that check. Through Obtainium it installed on the one phone we tried.
- **To let the Guardian listen,** tap its icon above your pinned apps and follow the steps. If Android says "Controlled by restricted setting" or "App was denied access", open App info, tap the three dots at the top right, tap "Allow restricted settings", and try again.

To build it yourself: Android SDK 35 and Gradle with Java 17, then `gradle :app:assembleDebug :comms:assembleDebug`. The bench (below) also needs Java 21. A build on your own computer is signed with Android's debug key.

To run the tests:

- **Plain Java tests:** `gradle testDebugUnitTest`. No phone needed.
- **Phone tests:** start an emulator (we use Android 15), then `gradle connectedDebugAndroidTest`. Use an emulator, not your own phone: these tests clear the home screen's saved layout.
- Both run by themselves on every pull request. See `.github/workflows/build.yml` and `.github/try_it.sh`.

## Known limits

- No independent security review yet. If you know Android security and want to help, please get in touch.
- Tested on one phone (a Pixel). Other phones and screen sizes are untested.
- Removing your screen lock destroys the private store's key for good (Android's rule).
- Reminders from the Summary can be late: Android gives an ordinary one up to an hour, and longer while the phone saves battery. An exact one needs a permission that OwnBridge does not ask for. After a forced stop they come once OwnBridge runs again.
- Some words are hidden by Android itself, which puts the same text in the place of all of them. So while such a notification waits under Later, the next one from the same place can look the same and not count as new. The original still shows on the phone.
- **Quiet and clearing can take a message that OwnBridge never saw.** Android holds each new version of a notification for a fifth of a second before it tells an app like ours. If two messages come in one chat within that time, the second can be cleared with the first and not be in the Summary. It is still in its own app. No app like ours can close this gap.
- They do not know a request to approve a sign-in, if there is no login code in it. So that goes to the Summary like the rest. It can also miss a login code that is written in an unusual way, and a call or an alarm that its app does not mark as one.
- The small text that some apps put above a chat, such as the name of an account, is not kept. For anything else the line says that there was more.
- Android cannot put back a notification that was cleared. It stays in the Summary for 7 days. What is cleared also goes from a watch and from the car.
- The private store has never been opened by an automatic test, only by hand.

## How it is made

One maintainer, Benjamin Sanchez, with much of the code written with Claude (an AI from Anthropic) and reviewed, tested and run daily by the maintainer. Every change goes through a pull request, plain Java tests and tests on a virtual phone.

**Working towards the OpenSSF Best Practices badge. We do not have it.** The aim is the [passing level](https://www.bestpractices.dev/en/criteria/0). Known to be missing: a main developer with knowledge of secure design and common security mistakes. We have not checked the whole list yet, so there may be more.

## Licence and contributing

Apache 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE). The name is not licensed. To contribute, see [CONTRIBUTING.md](CONTRIBUTING.md) (sign off your commits). Security problems: [SECURITY.md](SECURITY.md).

## Locked storage (build 4)

Two stores of encrypted records, both in `app/src/main/java/app/ownbridge`:

- **Working store** (`WorkingStore`): opens by itself, so the Guard can work while the phone is locked.
- **Private store** (`PrivateStore`): opens only for the owner (fingerprint, face or screen lock), each time, and forgets its key after a minute. Its records come only through `TimedRecords`, which holds no key and checks the minute on every call, so nothing that keeps a reference can read or write after the minute is up.

How it fits together: `RecordFiles` encrypts one file per record (AES-256-GCM, plain Java, tested on a computer). Each store has a random data key, kept in `data.key` wrapped by an Android Keystore key (`LockedKeys`). Wrapping a random data key, not using the Keystore key on records directly, is what lets recovery words be added later without touching a record. `LockedStorage` is the way in. The Guardian's log is in the working store, and the private store is still empty. The Storage page in settings (`StorageActivity`) tests both stores and erases them.

Android can lose a Keystore key, for example with a system update. Nothing can open the store after that. `StoreTrouble` tells a key that is gone from a phone that is only busy: Android's `containsAlias` answers "no such key" in both cases, and a list of the keys is then empty. So `SureKeys` fetches the key itself, which fails if the chip that holds it does not answer, and believes an empty list only if a key made a moment ago is in it. The answer also counts only while the key store is seen to work. `StoreWatch` tells the home screen, and the owner can start the working store again on the Storage page. The Guardian's log then keeps no words until the owner has started its rules again, because the list of apps to leave out was in the lost store.

Settings that keep the owner safe go in the working store's `GuardedRecords`: one record with a number that goes up with every change. The same number, with a random tag, is kept in Android's key store (`KeyStoreCounter`), outside the app's files. If an old copy of the files is put back, the two no longer agree, and the settings are not used until the owner accepts them on the Storage page. It does not stop someone with full control of the phone (root), who can put the key store back too.

## The Guardian's log

Notifications are the first text from strangers that OwnBridge reads. The way it goes, all in `app/src/main/java/app/ownbridge`:

1. `GuardianListener` is what Android calls. It leaves out other profiles before a word is read.
2. `NoticeReader` copies a limited number of signs into a `Notice`. What an app made in a way that cannot be read is noted, and is no fault of ours.
3. `NoticeSorter` and `NoticeRules` (plain Java, no AI) decide the level and which words may be kept. `LoginCodes` looks for login codes in many languages. It is a set of rules, so it can miss one.
4. `ShadowLog` keeps the lines in the working store: 7 days, 500 lines for each app each day, and about 3 MB in all. `RuleBook` keeps the owner's rules (`GuardianRules`) in the guarded settings: the apps that were switched off, and, from an older plan and without a page to change them now, the apps that may hide something and the chats with another level. Beside the rules it keeps the owner's lists (`OwnerLists`). If only the lists cannot be read, the Summary goes by its plain rules and says so. If the rules are lost or may be an old copy, no words are kept and nothing may be hidden until the owner has settled it. A chat is known by Android's id for it, never by its name.
5. `GuardianLog` is the only way in, and has all of this done on one thread of its own. `NoticeQueue` holds what waits, and counts what is too much. `OpenLog` opens, saves and tidies the log, and remembers what went wrong. `LogWatch` tells the home screen if the log has stopped and `RulesSeen` how the rules stand, and `LogNotes` has the few things that must be known when the store does not open. `GuardianLogActivity` shows the log.
6. `LogSummary` counts the lines for each app and level, and `GuardianSummaryActivity` lets the owner share those numbers through Android's share screen. That is the only way anything from the log leaves locked storage. It takes no words, no names of people or chats, and not the kind of notification, because the app chooses that word. The names of the apps are in it, and the page says so.

**The Summary** goes the same way, up to and with `NoticeRules`. That makes a `SummaryItem` beside each line of the log, with the words in full (2,000 signs at most) and under the same rules for what may be kept. `SummaryBook` keeps them in records of its own in the working store: 7 days, the newest 200 messages of a chat, 1 MB for each app and 4 MB in all. `WentAway` reads from Android's reason whether a notification was seen. `SummaryLines` puts the lines in their groups, by the owner's lists (`OwnerLists`) and then by plain rules: first a chat on the white list, then the kind of notification, then the app. `ListChoices` finds what can go on a list, and `GuardianListsActivity` is the page for it. A chat and a kind are known by a number made of the id that their app gives them, never by name. `SummaryCount` says how much waits, and `SummaryActivity` shows the page. It blocks screenshots.

A message in the Summary is new, seen, done or later, and never two of these. When its reminder comes it is new again, and it is kept when that was due and when it came, so `SummaryLines` can put it among the reminders. `ActedLines` remembers what the owner did during one visit to the page, for the short lines with Undo. It is never saved. Done, Open and Remind me later work by the marks of the messages that were on the page, so one that comes in at that moment stays new. `SummaryOpener` opens a line: first with the app's own link from the notification, which `LiveLinks` holds in memory only, then with the chat's shortcut, then the app. For the shortcut the Summary keeps the chat's real id, which can hold a phone number. It is kept as it is or not at all, checked against the number of the chat, and removed with the messages.

**Reminders and our own notifications.** The time of a reminder is saved with each message. After every change of the Summary, `OpenLog` makes new what is due, counts again, and hands both to `OwnNotices`. That is the only class that posts a notification or sets the alarm, one for the first reminder. `NoticeReceiver` is what Android calls when it goes off, or when the silent notification is swiped away. After a restart of the phone the alarm is set again when the Guardian or the home screen starts, so there is no permission for that. `NoticePlan` decides, and is plain Java. There is never a word of a message in them, because anyone can read them on the lock screen. A reminder also names its apps, but not in the version for a lock screen that hides sensitive content.

**Clearing.** `Clearer` is the only class that takes something off the screen, and it does so only after the Summary has all of it and is saved. `ClearRules` decides and is plain Java: what may never go, then Quiet, then the owner's lists. `ClearPlan` says when, and leaves alone what an app keeps putting back. The switch (`Clearing`) is among the guarded settings with the lists, in `RuleBook`. Outside the store stands one word more (`QuietNotes`), and both must say yes. So it can always be stopped, and nothing that was lost or put back can start it. `ClearForecast` works out for the page what the last week would have looked like, and `ImportantApps` suggests apps for the white list by their names. Done goes the same way: a notification goes only if every message in it was put away.

Each line says whether the owner or a stranger wrote it, so that later parts, such as an AI, never take a stranger's words for the owner's.

## Two apps: the core and Comms

The app that sees your notifications can never go online by itself. So there are two:

- **The core** (`app`, OwnBridge itself) sees the notifications and has no internet permission. The build fails if it ever asks for it, and also on the usual kinds of network code. `ways-out.txt` lists the places where it asks another app to open an address, to search, to share or to save.
- **Comms** (`comms`) has the internet permission and no other, no access to notifications, and no icon. Its whole list is in `comms/permissions.txt`.

How they talk (`link`, `CommsLink` in the core and `LinkService` in Comms): the core connects and asks, Comms answers and never starts anything in the core. With every message each checks that the other is signed with the same key as itself. The core does this on a thread of its own, with a time limit, so Comms can never hold up the home screen or the Guardian.

`Door` is the only network code. It knows one address, `api.anthropic.com`, uses encrypted connections only, follows no redirects and sends at most 200 questions a day. That it goes nowhere else is our code and not something Android enforces. The owner's AI key is kept in Comms, locked by a key in Android's key store, and the core never sees it.

**What is sent today:** one made-up message, when the owner taps the test or has switched on the test for a sleeping phone. There is no code yet that could send a real notification. Whoever puts in a key sends that message to Anthropic, under Anthropic's own terms.

**To install Comms:** take `ownbridge-comms-…` from the same release page as OwnBridge, or add this repository to Obtainium a second time: "Include prereleases" on, `ownbridge-comms-` in "Filter links by regex", and "Try inferring app ID from source code" at the bottom off. With that last one on, Obtainium takes Comms for OwnBridge and says that the app was already added. Update both together. If their versions no longer fit, they say so and nothing is sent.

Both apps come from this repository and have the same signing key. So this does not help against a poisoned update.

## The bench: a side app for trying AIs

`bench` is a third app in this repository. It is a tool for the makers and not part of OwnBridge. It runs made-up notifications, emails, questions and file names through several AIs, on the phone and in the cloud, to see which is good enough for what. It also tries the filter that must take private things out before anything is sent.

- **It sees nothing of yours.** It has no access to notifications, and all its lists are made up (`bench/src/main/assets/lists`). The secrets in them are fake.
- **It has internet and outside libraries:** Google's library for the phone's own AI, which is not open source and sends usage figures to Google, and LiteRT-LM for open models. That is why it stays apart.
- **Open models** come from huggingface.co, in the background, and are checked by their SHA-256. You can add one by its link. The hash then shows that the file came in whole, not that its maker can be trusted.
- **Two fences, checked on every build** (`check_rules.py fence`): it has no release build, so it is never signed with the permanent key and never on the release page. And nothing in the core, in Comms or in the link between them may use it.
- **Where to get it:** as `bench-throwaway-key` under a run of "Build OwnBridge" in GitHub's Actions. The throwaway key can change. Then Android refuses the update: copy your marks out first, remove the old one and put the marks back.
- **What a cloud AI gets:** the made-up text, with a key of your own. No made-up secret in it is real.

## Builds and signing

- **Test build** (`app.apk`, debuggable): made on every push, used by the phone tests and for trying a pull request. Signed with a throwaway key made by the workflow, so it cannot install over the real app.
- **Release build** (not debuggable): the app that goes on a real phone. Gradle builds it unsigned. The `sign` job in `.github/workflows/build.yml` signs the finished file with the permanent key. It runs only on a push to `main` or to a tag starting with `v`, only after the checks and the phone tests pass (for a merge of exactly the code that passed them on its pull request, they are not run again), and only after the owner approves it in GitHub (environment `release`). The permanent key is stored only as secrets of that environment. No code from the repository runs while it is present.
- Every GitHub action in the workflow is pinned to an exact commit, with its version in a comment. Dependabot proposes updates to them (and to the build's own parts) once a week.
- The OpenSSF Scorecard runs on `main` and weekly (`.github/workflows/scorecard.yml`) and publishes its score. Expect a low code-review score while there is one maintainer.
- A signed release run also saves GitHub's parts list (SPDX) for the repository as the `ownbridge-sbom` artifact. It covers what GitHub can read from the build files, so it may miss parts that Gradle adds by itself.
- There is no Gradle wrapper in the repository, so there is no wrapper jar to trust. The check job fails if one is added without a validation step.
- Nothing of the app is copied by Android's cloud backup or phone-to-phone transfer (`allowBackup="false"` and `res/xml/data_extraction_rules.xml`).
