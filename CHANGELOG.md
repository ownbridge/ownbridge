# Changelog

What changed in OwnBridge, written for the people who use it. Newest first.
The layout follows [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/).

**About the version numbers.** They look like `0.3.26`. The last number is the build number, and test builds use numbers too, so gaps are normal. This is not Semantic Versioning yet. While the first number is 0, anything may change between versions.

## [Unreleased]

### Added

- For the makers, and not part of a release: a test bench, a side app in the repository that tries AIs on made-up lists. For notifications it asks for one of five steps, from junk to act now. It fetches open models in the background, on a page that shows how far each is and why one failed. OwnBridge and Comms do not use it and do not change.
- The Summary's icon in the floating bar shows how many lines have something new. Without a number there is nothing new, or OwnBridge cannot tell.
- A tap on the next alarm, above your pinned apps, opens the clock app that set it. It uses the link that the clock app gave to Android, so it needs no permission. It does nothing if there is no such link.

### Changed

- A new page for the Summary, with about three times as many messages on the screen. Each has one line, or two for what is for you. Only Done is on the line. Tap it to read all of it, and for Open, Remind me later, Quiet and the three dots.
- Quiet has a button of its own on a line. Under the three dots of a line, a tap puts a chat, a kind of notification or an app on a list, or takes it off.
- Look again, your lists, clearing, your widgets and Erase the Summary are behind the three dots at the top of the page. Explanations are behind the "?". Warnings stay on the page, and so does Stop clearing now while clearing is on.
- The Summary's icon in the floating bar opens the page, and no longer the drawer with widgets. That opens from the page, behind the three dots at the top.

### Fixed

- With a keyboard, the small clock on the home screen opens the Summary at Later, and no longer at the top.

## [0.3.221] - 2026-12-31

### Added

- A magnifying glass and a box on the search of the page Lists, so it looks like the search field that it is.

### Changed

- The desktop keeps room at the bottom for the floating bar, as it does at the sides, so the bar no longer lies over your icons. This takes one row of the desktop on most phones. What stood there moves up, or to a free place, and you can carry it from there. If there is little room, a widget there can become smaller. If the desktop is full, what has no place is hidden until there is room. A phone on its side keeps the row.
- Above your pinned apps, a small alarm clock takes the place of the word "Alarm", so the date beside it has more room.

### Fixed

- For the makers: the parts list of a release (SPDX) is asked for at GitHub's new address, because the old one was closed.

## [0.3.218] - 2026-12-31

### Added

- Reminders: a part of its own at the top of the Summary, with when each was due and when it came. It opens by itself when one comes back.
- The notification of a reminder now names the apps it is about. It never has a name of a person or a word of a message. If you let Android hide sensitive content on the lock screen, the apps are hidden there too.
- Each part of the Summary can be folded, with a tap on its name. It stays as you left it, and still says how many lines have something new.
- What you do with a line stays visible, with Undo. After Done, Remind me later and Open a short line stays where the card was, until you open the Summary again. After Quiet or a change of your lists the card stays, and says what you did.

### Changed

- If a chat has a reminder and something else that is new, it has two lines.
- A reminder that has come back counts as "for you". If you swipe the notification of its message away, or read it in its own app, the reminder stays. Only you end it, in the Summary.
- The Summary is saved in a new form. Before you go back to an older version, tap Erase the Summary, because that version cannot read it.

## [0.3.213] - 2026-12-31

### Added

- Clear what is not important: a switch, off until you put it on, with its own page. With it on, only what is on your white list still rings and stays on your screen, with calls, alarms, reminders, appointments, login codes and what is going on. All the rest is saved in the Summary first, and then goes off your screen. You may still hear the very start of a sound.
- Before you switch it on, the page shows about how much of the last 7 days would have gone, by app, and suggests banks and apps for signing in for your white list. It asks for your fingerprint or screen lock, if your phone has one.
- Stop clearing now: one tap, at the top of the Summary and on the Guardian's page. It never asks for anything, works at once, and ends Quiet too.
- Clearing stops by itself if your white list becomes empty, and pauses if something is wrong. The box above your pinned apps then says that everything rings.
- Done for a whole part of the Summary: the tick beside its name, with Undo.
- The Summary says when something new in it is almost 7 days old, and goes within a day.

### Changed

- Done also takes the notification off your screen, if it is still there and you have put away all that is in it. Undo brings back the line, not the notification.
- With clearing on, what is on your black list is cleared also if OwnBridge keeps no words of it, such as a login code. The Summary then says only that there was one.
- The log no longer says "would be hidden".

## [0.3.211] - 2026-12-31

### Added

- A small clock on the home screen, at the top left, as long as a reminder waits: on the icon of the app whose message comes back first, with a number if there are more. A tap opens the Summary at Later. It shows no name and no words.

## [0.3.207] - 2026-12-30

### Added

- Quiet: silence one app for 1, 4 or 8 hours. What it sends goes off your screen and waits in the Summary. You may still hear the very start of a sound, and the page says how long the last one took. Calls, alarms, login codes and what is going on still come through. You find it on the Guardian's page and under the three dots of a line in the Summary.
- Quiet goes over your white list, and OwnBridge says so when you choose. It ends by itself, also after a restart. Stop never asks for anything.
- "Zzz" on the home screen, at the top left, as long as an app is on Quiet. A tap shows the time that is left, and Stop.

### Changed

- **For the first time OwnBridge takes something off your screen,** only of an app that you put on Quiet, and only after all of it is saved in the Summary. At any doubt it stays. Android cannot put back what was cleared.
- A notification of which OwnBridge keeps no words, such as a login code, no longer has a line in the Summary. It stays on your screen. In a chat it still has a line.
- A line in the Summary now says so when there was a picture, or more words than are kept.
- A newer notification takes the place of an older one in the Summary only if all lines of the older one are in it. Before, the same first line was enough.

## [0.3.199] - 2026-12-30

### Added

- Remind me later, under the three dots of a line in the Summary. Choose 1, 4 or 8 hours. The line waits under "Later" and comes back as new, with a notification that makes a sound and says only "One reminder". **It can be an hour late, or more while the phone saves battery,** so it is no alarm clock.
- A notification of OwnBridge itself: one silent line that says how much is new in the Summary, such as "3 for you, 12 new". It has only numbers, no words or names, so also on the lock screen. It is off until you switch it on in OwnBridge's settings.
- **A new permission: to post notifications.** Android asks you, and only once you switch that line on or choose your first reminder. Without it all else works, and a reminder comes back in the Summary without a sound.

### Changed

- An older OwnBridge cannot read the new Summary. Before you go back to one, use "Erase the Summary". Your lists stay.

## [0.3.192] - 2026-12-30

### Added

- Buttons on every line of the Summary. The arrow opens the chat or the exact message in its own app, or else the app itself, and says so. The tick is Done: it puts away what is new on that line, with Undo at the bottom of the page and "Not done" later. The three dots put a chat, a kind of notification or an app on a list, and open Android's own page with the notifications of that app. OwnBridge still sends nothing and clears nothing.
- To open a chat after a restart, the Summary now keeps the id that Android knows the chat by. It can hold a phone number. It is in locked storage with the messages of that chat, is never shown, and goes when they go.

### Changed

- The Summary has a new layout: how much waits is big at the top, and each line is a card with the icon of its app. The full design comes later.
- The same words in a notification that stayed on your screen count as new again if they were away for a minute. Before, a second one was not shown as new.
- An older OwnBridge cannot read the new Summary. Before you go back to one, use "Erase the Summary". Your lists stay.

## [0.3.186] - 2026-12-29

### Changed

- For the makers: after a merge, the phone tests are not run again if exactly the same code already passed them on its pull request.

## [0.3.183] - 2026-12-29

### Changed

- New drawings with a fold: Summary, Guardian, Assistant, Librarian, Remove, Undo and Redo. One side of each is blue, as if it is bent. That blue is only shade and never says anything about status.
- The app button is a new drawbridge: a road of three dashes on two pillars. The middle dash goes up with your swipe, halfway for your pinned apps and upright for all apps. The water is gone.
- A new launcher icon, the bridge with its middle dash raised. Comms has the same one.
- The icons of your own tabs are a little warmer in dark mode and a little cooler in light mode, to go with the new ones.

## [0.3.176] - 2026-12-29

### Added

- Lists, a page of the Guardian's and of the Summary's. Put on the white list what is important to you: an app, one kind of its notifications, or a chat. It then stands at the top of the Summary, under "For you", and the icon above your pinned apps counts it. An app or a kind on the black list stands at the bottom. A chat can only go on the white list. For now that is all the lists do: your phone rings and shows everything as before.
- "How the lists work", behind the "?" on that page, with the order in plain words.
- OwnBridge asks for your fingerprint, face or screen lock before the first change of each visit to that page.

### Changed

- The Summary has one line for all of an app, but for chats and emails, so a noisy app no longer fills the page. A chat and an email have a line of their own. Emails that came in before this version stand together until they are a week old or erased.
- The page Rules is gone, and the lists take its place. What you chose there is offered once as a start, and nothing goes on a list unless you say so. The log still goes by your old choices.
- If you leave an app out of the log, it goes off your lists too.
- An older OwnBridge cannot read the new Summary. Before you go back to one, use "Erase the Summary". Your lists stay.

## [0.3.169] - 2026-12-29

### Added

- The Summary page lists what came in, one line for each chat or app, the newest first. Tap a line to read its messages in full. People and apps stand above groups and adverts, and what you have seen goes to a folded part at the bottom. Plain rules decide that, without AI, and a "?" on the page says which. Nothing is cleared or silenced: your phone rings and shows everything as before.
- **New: OwnBridge now keeps your messages in full, for 7 days, in locked storage on this phone.** Before, it kept only the first line, in the Guardian's log. It keeps no words of what looks like a login code, though it can miss one. Calls, alarms and what is going on, such as music, are not in the Summary. Neither are apps that you switched off under "Apps to log".
- The Summary's icon above your pinned apps says how many lines have something new, or that it does not know.
- "Erase the Summary", at the bottom of its page. Use it before you go back to an older OwnBridge, because that cannot erase it.

### Changed

- "Erase the log" now erases the Summary too. If you switch an app off under "Apps to log", what the Summary has of it is erased at once.
- The page "Summary" inside the Guardian's log is now called "In numbers", because there is another Summary.

## [0.3.161] - 2026-12-29

### Changed

- New drawings, all made of one chevron and one line: Summary, Guardian, Assistant, Librarian, Remove, undo and redo.
- The app button is still a drawbridge, but now it goes up with your swipe. Down is home, up is your pinned apps, and up with water under it is all apps.
- A new launcher icon, the bridge when it is down. Comms has the same one.
- In a tab's drawer, Add widget, Undo, Redo and Edit tab are now in a menu under three dots at the top right, so your widgets get the room at the bottom. Undo and Redo say what they will change and leave the menu open. An empty drawer still has its own Add widget button.
- In the Guardian's drawer, "Set up and status" and "Log" are in that menu too.

## [0.3.156] - 2026-12-29

### Added

- Four icons above your pinned and most used apps: Summary, Guardian, Assistant and Librarian. They stay there when a tab or the whole bar is off. Summary and Guardian open their page, Assistant and Librarian their drawer.
- A Summary tab and a Summary page. The page is empty for now. The tab has room for widgets, like the others.
- In settings, under Tab bar, a switch for each tab and one for the whole bar. A tab that is off keeps its widgets, name, icon and place. At least three tabs stay on, unless you switch the whole bar off.
- You can have up to twelve tabs of your own. Eight tabs fit on the bar at a time, OwnBridge's own among them.
- For the makers: a phone test that once failed without a known cause now says what the home screen was doing.

### Changed

- The Summary tab takes a place on the bar. If you had five tabs of your own, the last one is now switched off. Nothing in it is lost, and you can switch it on again when you switch another one off. OwnBridge tells you which tab it is.
- A layout file also says which tabs are off. An older OwnBridge can still read it, but takes no more than five of your own tabs and nothing from the Summary tab. It says that it left something out.

## [0.3.134] - 2026-12-28

### Fixed

- The Guardian's log now also leaves out the words of a message that tells you to type a number, such as "Enter 482913 to continue", or not to share it. It knows how that is said in about a dozen languages, and will still miss some. Before, it needed a word such as "code" or "password".

### Changed

- Comms uses the newest way to ask Anthropic, version 2026-10-21. The key you put in stays as it is.

## [0.3.122] - 2026-12-27

### Added

- A second small app, OwnBridge Comms, that goes online for OwnBridge. OwnBridge itself still has no internet permission. For now it is only a test: with an AI key of your own you can send one made-up message to Claude Haiku and see its answer, also while the phone sleeps. Nothing from your phone is sent and nothing is hidden. OwnBridge works without it. It is under Settings, Comms.

### Changed

- A release now holds two files, `ownbridge-…` and `ownbridge-comms-…`. In Obtainium, give OwnBridge the filter `ownbridge-[0-9]` ("Filter links by regex"), so that it always takes the right one.
- The build fails if OwnBridge itself ever asks for the internet, in any of Android's ways, and it looks for network code in it and for new ways to hand words to another app.

## [0.3.118] - 2026-12-26

### Added

- A warning if the Guardian's log stops: because the phone's key store fails or does not answer, or because the phone is too full to save. Before, it could stop without a word.

### Changed

- When there is no news, the box above the pinned apps says "All quiet", but only if the Guardian is awake and its storage, its rules and its log are all well. Otherwise it says "No news", also when there is no log yet. The words now stand on the panel itself, also for a warning, so they no longer look like a second search bar.

## [0.3.114] - 2026-12-26

### Changed

- The code behind the Guardian's log is split into smaller parts, so that it is easier to read and check. Nothing in it should work differently.

## [0.3.109] - 2026-12-26

### Added

- A box for news above the pinned apps, in the place of the old warning line. It is blank when there is nothing to tell. It shows one thing at a time, the worst first, always in OwnBridge's own words, and a tap opens the page that it is about.
- That box also tells you when the Guardian's rules are lost or cannot be trusted, and so does the Guardian's page. Before, you only saw that in the log, on the page of rules or in Storage.
- The Guardian's log in numbers, on a page called Summary: lines per app and level, what your rules would have hidden, and what looked like a login code. No words, and no names of people or chats. You can read it first and then share it. It does name your apps.
- A small "?" that opens help: for the levels, for the Guardian's status, and for the two locked stores.

## [0.3.105] - 2026-12-26

### Changed

- **A pin that you cannot see is not kept.** If you choose fewer rows for pinned, or fewer apps in a row, the pins that no longer fit are taken away when you go back to the home screen. With no rows, all of them. Settings tells you beforehand how many, and trying a number there costs nothing. **When you update OwnBridge,** pins that are out of sight already go too. An app that is not on the phone right now, for example during an update, keeps its pin as long as there is a place left for it.
- Hiding an app always takes its pin away.

### Fixed

- The Storage page no longer waits for the phone's key store when you turn on or open the private store.

## [0.3.101] - 2026-12-26

### Added

- The Guardian has rules, on a page of their own. You say in which apps it may hide something, and you can give a chat another level than usual, such as Buzz for a group you must not miss. **It still hides nothing.** For now the log says "would be hidden", so you can see what your rules would do.
- A chat is known by the mark that Android has for it, not by its name, because anyone can choose a name.
- Changing a rule asks for your fingerprint, face or screen lock, once for each visit to the page. Logging an app again that you had left out asks each time, and so does starting lost rules again.

### Changed

- The list of apps you left out of the log is now one of these rules, and is guarded like them: if someone puts an old copy back, OwnBridge notices and does not use it. Your list is moved by itself.
- A chat counts as a group only if its app says so, or if it has a name of its own and several people wrote in it. Before, one person whose name had changed could look like a group.
- The Guardian also looks for login codes in the part of a notification that you have to unfold.
- Leaving an app out of the log also takes away its other rules.
- **Do not go back to 0.3.96 or older after this.** It cannot read the new log or the rules. It would keep no words until you start its list of apps again.

## [0.3.96] - 2026-12-25

### Added

- Pinned and most used can each have no rows at all, in settings. The time, the status lights and the search stay. Your pins are kept, also if you hide a pinned app meanwhile, and come back when you add rows.
- Tap the Guardian's place above the pinned apps to open its page. That page now also says when there is no trouble with its storage.

### Changed

- The places of the Assistant and the Librarian say "Comes later", because there is nothing for you to set up yet. The last place is a ring without words.

## [0.3.94] - 2026-12-25

### Changed

- When the phone's key store is only busy, the private store no longer says that its key is gone. It asks you to try again, and then to restart the phone.
- Erasing locked storage checks that the keys are really gone. If the phone cannot say so, OwnBridge tells you and you can try again.

## [0.3.91] - 2026-12-25

### Added

- If Android loses the key of the working store, which can happen with an update of the phone, OwnBridge now says so above your pinned apps and on the Guardian's page. On the Storage page you can start that store again by itself. What was in it is lost: the Guardian's log, and the list of apps you left out of it. The private store and your layout stay as they are.
- After that, the Guardian keeps no words of your messages until you have said again which apps it may log.

### Changed

- "Erase all locked storage" asks for your fingerprint, face or screen lock first.

## [0.3.88] - 2026-12-25

### Added

- Hold one of your own tabs and let go: a small menu offers to change its name and icon, or to remove it. The drawer of your own tab has an Edit button too.

### Changed

- "Layout file" in settings is now called "Layout backup". It does the same.
- The Guardian's page uses Android's own words for the switch that Android blocks, so the steps are easier to follow.

### Fixed

- With "By time of day" on, the change to dark or light waits until you are done. It could wipe a half-typed name, or lose a widget you were adding.
- Carrying a widget to the edge of a tall drawer scrolls at the same speed on every screen. It went twice as fast on a 120 Hz screen.

## [0.3.85] - 2026-12-24

### Added

- The Guardian keeps a log of what it would have done with each notification: ring, show, digest or left alone. It still hides nothing and changes nothing. Open the log from the Guardian's drawer or its page. **New: if you gave the Guardian access, it now keeps the name, the time and the first line of your messages for 7 days, in locked storage on this phone.** Take the access away, or switch off an app, if you do not want that.
- The log leaves out work profiles, and keeps no words of what an app marks as a call, an alarm or secret, or of what looks like a login code. It can miss one.
- You can switch off any app that the Guardian must not log, and erase the log. Nobody can take a screenshot of the log.

### Changed

- The README says how to install OwnBridge with Obtainium, and why Play Protect blocks the file when you open it by hand.

## [0.3.80] - 2026-12-24

### Added

- The Guardian can listen. Give it access to your notifications on its new page, which you open from its drawer or from settings. For now it only counts them. It keeps nothing, hides nothing and changes nothing. Notifications of a work profile are left out.
- The Guardian's place above your pinned apps now says how it is: not set up, awake, asleep or switched off. If it is asleep, a line below says so.

## [0.3.75] - 2026-12-24

### Added

- Settings, Layout file: load your layout and settings from a file you saved. You first see what is in it, with every app it renames or hides. It takes the place of the layout you have, and you can undo it until you load another. A widget that is not on this phone leaves a grey tile that you tap to set it up. A damaged file is refused.

### Changed

- A pinned app, or one in the bottom bar, is no longer forgotten when it is not on the phone. It comes back when you install it again, unless you needed the room.

## [0.3.70] - 2026-12-24

### Added

- Settings, Layout file: save your layout and settings to a file, on the phone or in your cloud storage. It holds your look, tabs, pinned and hidden apps, bottom bar, app names, and where your widgets and desktop icons are. It is not encrypted. Loading a file comes in the next version.

## [0.3.66] - 2026-12-24

### Added

- Settings, Storage has a new line, Safety settings. The Guardian will keep its rules there. If someone puts an old copy of them back, OwnBridge notices, and does not use it until you say so. If your phone has a screen lock, it asks for that or your fingerprint first. Tap the line to test it.
- Important questions, such as erasing locked storage or removing a tab, ignore a tap while another app is drawing over them.

### Changed

- The keyboard is asked not to learn from what you type in OwnBridge. Most keyboards listen, but OwnBridge cannot make them.
- A removed widget is only given back to Android once your layout without it is saved.

## [0.3.64] - 2026-12-24

The app works the same as 0.3.56, so there is no need to update.

### Changed

- The code of the home screen is split into smaller files, to make room for the Guardian.

## [0.3.56] - 2026-12-24

### Added

- Your own tabs. The menu of the tab bar (tap its grip) can add a tab, and give a tab another name or one of 20 icons. Assistant, Librarian and Guardian stay as they are.
- Remove a tab, and bring back the last one you removed, with its widgets.
- Carry a desktop widget onto a tab to move it into that drawer. Undo, on either side, puts it back.
- Four places for the status of OwnBridge's own services above your pinned apps. They are grey, because none is built yet.

## [0.3.52] - 2026-12-24

### Added

- One floating bar for all your tabs. Drag it by its grip to the left, right or bottom edge, or tap the grip for a small menu.
- Hold a symbol on the bar to see its name, and slide it to change the order.
- Two new settings: the width of the bar, and how see-through it is when not in use.
- Line-drawn icons for Music, Calendar, Health, Budget and Notepad, from Google's Noto Emoji. Settings has a Licences line that shows their licence.
- A cross that closes every drawer, app panel and settings page. Back still works too.

### Changed

- Drawers now fill the whole screen. Your widgets are where you left them, and as tall.
- The date above your pinned apps is short, in the order your phone's region uses.
- One look for every panel, drawer, menu and settings page: cool dark, or warm light.

### Removed

- The eight tabs on the edges, and dragging a drawer to change its width.

## [0.3.39] - 2026-12-23

### Added

- Time, date and next alarm above the pinned and most used apps.
- App icons in the Hidden apps list.
- A thin bar beside the widgets when a drawer holds more than fits.

### Changed

- A new look from the maintainer's own drawings: a hexagon, half dark and half light, that works as a drawbridge. It is on the launcher icon, the app button, the side tabs and the bins.
- The app button: bridge up with water is closed, the water goes for pinned and most used, and the bridge comes down for all apps.
- Colour is now only for warnings. The uninstall bin turns red under your finger. The border round a widget you are resizing is no longer pink.
- Undo and redo have their own drawings and look like buttons.
- The gaps in the bottom bar are all the same.

## [0.3.37] - 2026-12-23

Texts only. The app works the same as 0.3.30, so there is no need to update.

### Changed

- About OwnBridge now says "your own AI assistant", and says plainly that the assistant is not built yet.
- The maintainer's full name, Benjamin Sanchez, is used everywhere.
- The README now says how to run the tests, and that we are working towards the OpenSSF Best Practices badge but do not have it.
- The contributing page now asks for tests with every major new feature.

## [0.3.34] - 2026-12-23

The app itself is the same as 0.3.30, so there is no need to update.

### Added

- This changelog.
- Each new release page now starts with what changed in that version.
- The contributing page now says how to sign off work made with AI.

## [0.3.30] - 2026-12-23

### Added

- About OwnBridge, in settings, now shows the copyright line and the licence.
- Every code file now starts with the same two facts.

## [0.3.26] - 2026-12-22

The app is the same as 0.3.22, so there is no need to update.

### Added

- Every signed build is now kept on the Releases page, with a checksum. This is the first one.

## [0.3.22] - 2026-12-22

The app works the same as 0.3.4. Only the tools that build it changed. This build was not put on the Releases page.

### Changed

- Newer versions of the GitHub tools that build and test the app.

## [0.3.4] - 2026-12-21

This build was not put on the Releases page.

### Added

- The look can change by time of day, between dark and light, at times you choose.
- A tall drawer scrolls by itself when you carry a widget to its edge.
- "Send feedback" in settings. It opens a ready-filled GitHub issue in your browser. The issue holds the app version and the Android version, and nothing is sent until you submit it there.

### Changed

- The three main drawers are now called Assistant, Librarian and Guardian. Your saved layouts, drawer widths and tab order are kept.
- New app button, uninstall bin and launcher icon. The launcher icon is a placeholder.
- The name is now written OwnBridge.

## [0.3.1] - 2026-12-20

The first public version. It was not put on the Releases page.

### Added

- A home screen with a grid for widgets and app icons. Long press to move things. Other things make room.
- A bottom bar with four places, pinned apps, most used apps, all apps, and search.
- Side tabs that open drawers of widgets. Each drawer has its own undo and history.
- An app menu with app shortcuts, rename, hide, and uninstall.
- Settings for icon size, names, rows, see-through drawers, and dark, light or follow the phone.
- Locked storage: two encrypted stores on the phone. One opens by itself, the other only with your fingerprint, face or screen lock. Nothing is stored in them yet.
- No internet permission. The app asks for three permissions, listed in `permissions.txt`.

[Unreleased]: https://github.com/ownbridge/ownbridge/compare/v0.3.221...HEAD
[0.3.221]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.221
[0.3.218]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.218
[0.3.213]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.213
[0.3.211]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.211
[0.3.207]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.207
[0.3.199]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.199
[0.3.192]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.192
[0.3.186]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.186
[0.3.183]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.183
[0.3.176]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.176
[0.3.169]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.169
[0.3.161]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.161
[0.3.156]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.156
[0.3.134]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.134
[0.3.122]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.122
[0.3.118]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.118
[0.3.114]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.114
[0.3.109]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.109
[0.3.105]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.105
[0.3.101]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.101
[0.3.96]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.96
[0.3.94]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.94
[0.3.91]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.91
[0.3.88]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.88
[0.3.85]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.85
[0.3.80]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.80
[0.3.75]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.75
[0.3.70]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.70
[0.3.66]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.66
[0.3.64]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.64
[0.3.56]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.56
[0.3.52]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.52
[0.3.39]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.39
[0.3.37]: https://github.com/ownbridge/ownbridge/commit/bf94bf2
[0.3.34]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.34
[0.3.30]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.30
[0.3.26]: https://github.com/ownbridge/ownbridge/releases/tag/v0.3.26
[0.3.22]: https://github.com/ownbridge/ownbridge/commit/606ad27fb6fa76bf45848fd869a336bd7906db24
[0.3.4]: https://github.com/ownbridge/ownbridge/commit/023edaa2562003c7b90f9978d746e09655e48497
[0.3.1]: https://github.com/ownbridge/ownbridge/commit/d8f09a6
