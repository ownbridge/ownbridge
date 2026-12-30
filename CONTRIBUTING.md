# Contributing to OwnBridge

Thank you for helping. OwnBridge is a small project that wants a few good collaborators.

## Sign off every commit (DCO)

Every commit must carry a sign-off line, which you add with `git commit -s`:

    Signed-off-by: Your Name <you@example.com>

The line means you agree to the Developer Certificate of Origin 1.1 (https://developercertificate.org):
in short, that you wrote the change or have the right to submit it under the project's licence.
There is nothing else to sign. Contributions are licensed under Apache 2.0, the same as the rest of the code.

## If you used AI

- An AI cannot make this promise, so a person must. Check the work before you sign it off, and be ready to explain it.
- Name the tool on its own line, for example `Assisted-by: Claude`.
- Most of this project's code is written with Claude. Claude adds the maintainer's sign-off for him, marked "p.p.",
  and he confirms it by merging.

## Before you start

- **Your employer:** if your employer might own what you write (many contracts say so), get their written OK first.
- **Your work only:** contribute your own work, or work under a compatible licence, and keep its notices.
- **Big changes:** open an issue first, so we can agree the shape before you spend the time.

## Code standard

- Write so an experienced human coder can follow it. Plain names, short methods, comments that say why.
- Small pull requests, one job each.
- Tests for every major new feature, and for anything that touches storage, permissions or the network.
  The README says how to run them.
- No new permission without saying why in the pull request. `permissions.txt` lists the ones the app holds,
  and the build fails if the manifest asks for anything else. Comms has lists of its own in `comms`. The core never gets `INTERNET`.

## Safety rules for the code

`.github/check_rules.py` checks the first eight on every pull request. It catches slips, not every way round. The rest is up to you and the reviewer.

- **No logging** in the app, and no clipboard. Other apps, or a computer on the cable, may read them.
- **Every text field** asks the keyboard not to learn from it (`IME_FLAG_NO_PERSONALIZED_LEARNING`). No `SearchView`, which hides its field.
- **Every `PendingIntent` is immutable** (checked), and names the class it is for (not checked).
- **Is a key there?** Ask through `SureKeys`. Android's `containsAlias`, and a list of the keys, also say no when the
  key store is only in trouble. The check finds `containsAlias`, not a list.
- **No network code in the core,** and in Comms only in `Door.java`. A new place where the core hands words or an address to
  another app goes in `ways-out.txt`. It must never carry words from a notification.
- **The bench** (`bench`) has internet and outside libraries. So the core, Comms and the link may not use anything from it, and
  it is never signed with the permanent key or released (`check_rules.py fence`). Only its results page may use the clipboard.
- **Exported parts:** what other apps can start is listed in `exported.txt`, with the permission it asks of them.
  A notification listener must ask for Android's own `BIND_NOTIFICATION_LISTENER_SERVICE`.
- **Special access:** a part that Android can give special access to, such as reading notifications, is listed in
  `special-access.txt`. Some of it OwnBridge never takes (accessibility, device admin, VPN, autofill, calls), and
  the build fails on those even if they are listed.
- **A `FileProvider`**, if one is ever needed, is not exported and shares one folder, never all of the app's files.
- **The notification listener runs inside the home screen.** Every call from Android goes through
  `GuardianListener.carefully`, so a fault in it cannot take home down. What another app put in a notification must
  not cause a fault at all, or that app could put the Guardian to sleep.
- **Words from notifications** go only into the Guardian's log and the Summary, both through `GuardianLog`. A page that shows them blocks
  screenshots (`FLAG_SECURE`).
- **Only `Clearer` takes a notification off the screen,** and `ClearRules` says whether it may. Nothing goes before all of it is saved
  in the Summary, and at any doubt it stays. `HiddenWords` must know how Android hides a login code, or nothing is cleared at all.
- **A question that cannot be undone** goes through `CoveredTaps.guard`, so it ignores a touch while another app covers it.
- **Text from an AI or from another person** is shown as plain text. It is never drawn as a button, a link or a
  question of OwnBridge's own.
- **Settings that keep the owner safe** go in `WorkingStore.guarded()`, so an old copy put back is noticed.

## Android versions

- **Oldest version we run on (`minSdk`): 31, Android 12.** The locked stores and the owner's check use what it offers.
  It goes up only when a feature needs it, and the changelog says so first.
- **Version we build for (`targetSdk`): 35, Android 15.** The rule is to be at most one yearly version behind the newest,
  and always to meet Google Play's rule before any release there. We are behind that rule today: 36 needs a newer
  Android Gradle Plugin, and the two move together in one pull request of their own.
- Each step up of `targetSdk` gets the full phone tests, and a read of Android's list of changes for that version.

## Builds

Pull request builds are signed with a throwaway key and cannot install over the official app.
Only the project's signing job, on `main` or a release tag and after the maintainer approves it, uses the real key.

## Security

Do not report vulnerabilities in public issues. See [SECURITY.md](SECURITY.md).

## Names

See [NOTICE](NOTICE) on the OwnBridge name.
