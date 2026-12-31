#!/usr/bin/env bash
# Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
# SPDX-License-Identifier: Apache-2.0
# Runs on GitHub's virtual phone: the tests, then OwnBridge as the home screen.
set -euo pipefail
APP=app.ownbridge

adb install -r app.apk
adb install -r tests.apk
adb install -r comms.apk
adb install -r comms-tests.apk

# A run started by hand can name tests, as Class#method with commas between (TESTS), and a number of
# rounds (REPEAT). Then only those run, again and again, and what the phone logged (warnings and
# worse) is printed for each round that failed. Left empty, every test runs once.
RUNNER="$APP.test/androidx.test.runner.AndroidJUnitRunner"
filter=""
if [ -n "${TESTS:-}" ]; then
  list=""
  IFS=',' read -ra parts <<<"$TESTS"
  for part in "${parts[@]}"; do
    case "$part" in *.*) ;; *) part="app.ownbridge.$part" ;; esac
    list="${list:+$list,}$part"
  done
  filter="-e class '$list'"
fi
adb logcat -G 16M || true

# The virtual phone is slow and its own apps (the system, Digital Wellbeing) sometimes stop answering
# for a moment. Android then shows an "Application Not Responding" window, which takes the focus and
# the touches the touch tests put in (found in run 50536669787). This hides those windows on this
# virtual phone only, and clears any that are already up. It changes nothing in the app.
adb shell settings put global hide_error_dialogs 1 || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null || true

# The floating bar's grip must win from Android's back swipe, so that swipe must be on: this turns on
# Android's swipe navigation, and prints the mode (2 is swipes) so the log shows it.
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural || true
sleep 5
echo "navigation mode: $(adb shell settings get secure navigation_mode)"

# Twice this virtual phone started in a state where no window of ours ever got the focus, and 54 tests failed
# (runs 52525668107 and 52568775583). Why is not known. The same code passed on a new virtual phone. So this
# opens home once and looks. Without focus the phone starts again, once. If that does not help, the tests run
# anyway, and what they say counts.
has_focus() {
  adb shell am start -W -n "$APP/.HomeActivity" >/dev/null || true
  for _ in $(seq 1 20); do
    # Read to the end first: with pipefail, a grep that stops early would make this fail.
    windows=$(adb shell dumpsys window || true)
    if grep -q "mCurrentFocus=.*$APP/" <<<"$windows"; then return 0; fi
    sleep 1
  done
  grep -E 'mCurrentFocus|mFocusedApp' <<<"$windows" || true
  return 1
}
if has_focus; then
  echo "focus: home gets it"
else
  echo "focus: home does not get it, so this phone starts again"
  adb reboot || true # It can lose its own connection by doing so.
  sleep 5
  timeout 180 adb wait-for-device || true
  for _ in $(seq 1 90); do
    if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then break; fi
    sleep 2
  done
  sleep 20
  adb logcat -G 16M || true
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null || true
  adb shell input keyevent 82 || true
  if has_focus; then echo "focus: it does now"; else echo "focus: still not. The tests run anyway."; fi
fi
adb shell am force-stop "$APP" || true
adb shell pm clear "$APP" >/dev/null || true

# am instrument says "OK" for a test that skipped itself, and exits 0 when tests fail, so ask for its
# raw report and read it test by test (read_results.py): it names the failed and the skipped ones.
run_tests() { # the runner of the tests, and which of them (empty is all)
  adb logcat -c
  adb shell "am instrument -w -r $2 $1" > results.txt || true
  grep -E '^(Time:|OK \(|Tests run:)' results.txt || true
  python3 .github/read_results.py results.txt
}

rounds=${REPEAT:-1}
failures=0
for round in $(seq 1 "$rounds"); do
  echo "=== round $round of $rounds"
  if run_tests "$RUNNER" "$filter"; then result=passed; else result=FAILED; failures=$((failures + 1)); fi
  echo "round $round $result"
  if [ "$result" = FAILED ]; then
    echo "--- what the phone logged in this round (warnings and worse)"
    adb logcat -d -t 300 '*:W' | tail -120 || true
    echo "--- which window has focus now"
    adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp|mFocusedWindow' || true
    adb shell dumpsys window windows | grep -E 'Window #' | head -15 || true
  fi
done
echo "=== $failures of $rounds rounds failed"
for f in $(adb shell run-as $APP ls files | tr -d "\r" | grep look-); do echo "PICTURE $f $(adb exec-out run-as $APP cat files/$f | base64 -w0)"; done
[ "$failures" -eq 0 ]
if [ -n "${TESTS:-}" ]; then
  exit 0 # A hunt for named tests stops here.
fi
echo "=== Comms, the app that goes online"
run_tests "app.ownbridge.comms.test/androidx.test.runner.AndroidJUnitRunner" ""
echo "=== The bench, a side app for trying AIs"
adb install -r bench.apk
adb install -r bench-tests.apk
run_tests "app.ownbridge.bench.test/androidx.test.runner.AndroidJUnitRunner" ""
# A picture of it. Then it goes, so the pictures of OwnBridge below are as on a phone without it.
mkdir -p screens
adb shell am start -W -n app.ownbridge.bench/.MainActivity >/dev/null; sleep 3
adb exec-out screencap -p > screens/0-bench.png
adb uninstall app.ownbridge.bench.test >/dev/null; adb uninstall app.ownbridge.bench >/dev/null

mkdir -p screens
# Small pictures in the log, because the log can be read where build files cannot.
# Printed on the way out, so a failed run still shows what was on screen.
pictures() {
python3 -m pip -q install pillow
python3 - <<'PY'
import base64, glob, io, os
from PIL import Image
for path in sorted(glob.glob('screens/*.png')):
    picture = Image.open(path).convert('RGB')
    picture.thumbnail((400, 800))
    small = io.BytesIO()
    picture.save(small, 'JPEG', quality=45)
    print('PICTURE', os.path.basename(path)[:-4], base64.b64encode(small.getvalue()).decode())
PY
}
trap 'adb exec-out screencap -p > screens/9-at-exit.png; grep -oE "(text|resource-id)=\"[^\"]+\"" <(adb shell cat /sdcard/ui.xml) | head -30; pictures' EXIT

adb shell cmd package set-home-activity "$APP/.HomeActivity"
adb shell input keyevent KEYCODE_HOME
sleep 20
mkdir -p screens
adb exec-out screencap -p > screens/1-home.png
# Press the Assistant tab on the floating bar, then back.
adb shell uiautomator dump /sdcard/ui.xml
read -r tx ty < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
b = re.search(r"resource-id=\"app.ownbridge:id/tab_assistant\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
l, t, r, d = map(int, b.groups())
print((l + r) // 2, (t + d) // 2)')
adb shell input tap "$tx" "$ty"; sleep 2; adb exec-out screencap -p > screens/1b-drawer.png
adb shell input keyevent KEYCODE_BACK; sleep 1
# Press the app button (middle of the bottom bar) once, then again.
adb shell uiautomator dump /sdcard/ui.xml
read -r x y < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
b = re.search(r"resource-id=\"app.ownbridge:id/app_button\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
l, t, r, d = map(int, b.groups())
print((l + r) // 2, (t + d) // 2)')
shot() { sleep "$2"; adb exec-out screencap -p > "screens/$1.png"; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 1; }
# Places on the screen are given in hundredths, so any screen size works.
read -r w h < <(adb shell wm size | tail -1 | sed 's/.*: //; s/x/ /' | tr -d '\r')
at() { echo "$((w * $1 / 100)) $((h * $2 / 100))"; }

adb shell input tap "$x" "$y"; shot 2-pinned 2
adb shell input tap "$x" "$y"; shot 3-all-apps 3
back
# Swipe up on the wallpaper twice, then type a name and press enter to open it.
adb shell input swipe $(at 50 65) $(at 50 35) 200; sleep 2
# The second swipe starts on the pinned panel, near the bottom.
adb shell input swipe $(at 50 82) $(at 50 45) 200; shot 4-swiped-twice 3
# A swipe down on the full list, already at its top, closes it.
adb shell input swipe $(at 50 30) $(at 50 65) 200; shot 4b-swiped-down 2
adb shell input tap "$x" "$y"; sleep 1; adb shell input tap "$x" "$y"; sleep 2
# Tap the search box, found by its id.
adb shell uiautomator dump /sdcard/ui.xml
read -r sx sy < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
b = re.search(r"resource-id=\"app.ownbridge:id/search\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
l, t, r, d = map(int, b.groups())
print((l + r) // 2, (t + d) // 2)')
adb shell input tap "$sx" "$sy"; sleep 2
adb shell input text cloc; shot 5-search 3
adb shell input keyevent KEYCODE_ENTER; sleep 4
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell input tap "$x" "$y"; shot 6-most-used 3
back
adb shell input swipe $(at 50 35) $(at 50 35) 1200; shot 7-long-press 2

# The floating bar in its other places, and the pages, dark and then light. What the owner would have
# chosen is written straight into the saved settings of this test build.
look() { # the settings, as XML entries
  adb shell am force-stop "$APP"
  echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>$1</map>" |
    adb shell "run-as $APP sh -c 'cat > shared_prefs/look.xml'"
  adb shell input keyevent KEYCODE_HOME; sleep 5
}
tap_id() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  read -r ix iy < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
b = re.search(r"resource-id=\"app.ownbridge:id/" + sys.argv[1] + r"\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
l, t, r, d = map(int, b.groups())
print((l + r) // 2, (t + d) // 2)' "$1")
  adb shell input tap "$ix" "$iy"
}
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  read -r ix iy < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
b = re.search(r"text=\"" + re.escape(sys.argv[1]) + r"\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
l, t, r, d = map(int, b.groups())
print((l + r) // 2, (t + d) // 2)' "$1")
  adb shell input tap "$ix" "$iy"
}
# Taps the first line that begins with this.
tap_start() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  read -r ix iy < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
b = re.search(r"text=\"" + re.escape(sys.argv[1]) + r"[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
l, t, r, d = map(int, b.groups())
print((l + r) // 2, (t + d) // 2)' "$1")
  adb shell input tap "$ix" "$iy"
}
# Taps the first thing that is read out like this, such as a button with only a drawing on it.
tap_what() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  read -r ix iy < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
b = re.search(r"content-desc=\"" + re.escape(sys.argv[1]) + r"\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
l, t, r, d = map(int, b.groups())
print((l + r) // 2, (t + d) // 2)' "$1")
  adb shell input tap "$ix" "$iy"
}
# Scrolls down until this line is on the screen. How far a swipe goes differs from run to run.
scroll_to() {
  for _ in $(seq 1 15); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null
    if adb shell cat /sdcard/ui.xml | grep -qF "text=\"$1\""; then return 0; fi
    adb shell input swipe $(at 50 75) $(at 50 35) 400; sleep 1
  done
  echo "::warning::'$1' was not found by scrolling."
  return 1
}
pages() {
  # Pictures as in Britain, to see the date in another order than the virtual phone's American one.
  adb shell cmd locale set-app-locales "$APP" --user 0 --locales en-GB || true
  for theme in 0 1; do
    look "<int name='theme' value='$theme' /><string name='bar.edge'>BOTTOM</string>"
    shot "8-$theme-bottom" 1
    tap_id bar_grip; shot "8-$theme-menu" 2
    tap_text "Edit a tab"; shot "8-$theme-which" 2
    tap_text "Music"; shot "8-$theme-edit" 2
    tap_text "Remove tab"; shot "8-$theme-remove" 2; back
    tap_id tab_guardian; shot "8-$theme-drawer" 2; back
    tap_id tab_music; shot "8-$theme-drawer-own" 2
    # Back shuts the menu first, and then the drawer.
    tap_id drawer_more; shot "8-$theme-drawer-menu" 2; back; back
    tap_id app_button; shot "8-$theme-pinned" 2
    tap_id place_summary; shot "8-$theme-summary-page-must-be-black" 2; back
    tap_id app_button; shot "8-$theme-all" 2; back
    look "<int name='theme' value='$theme' /><string name='bar.edge'>LEFT</string><boolean name='bar.wide' value='true' />"
    shot "8-$theme-left-wide" 1
    adb shell input swipe $(at 50 50) $(at 50 50) 1200; sleep 2
    # The last line of the desktop's menu is settings.
    tap_text "OwnBridge settings"; shot "8-$theme-settings" 3
    scroll_to "Notepad"; shot "8-$theme-settings-tabs" 1
    scroll_to "Layout backup"
    tap_text "Layout backup"; shot "8-$theme-layout-backup" 2
    adb shell input keyevent KEYCODE_HOME; sleep 2
  done
}
# Pictures to look at, not a test: a button that could not be found must not fail the run.
# A desktop with a grey tile on it, as a loaded layout file leaves one.
tile() {
  adb shell am force-stop "$APP"
  adb shell "run-as $APP sh -c 'cat > shared_prefs/widgets.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name="history.desktop">at=0&#10;Start&#9;-1,desktop,120,0,1,3,2,</string><string name="tile.-1">0&#9;com.nobody.made/com.nobody.made.Clock&#9;Their clock</string></map>
XML
  adb shell input keyevent KEYCODE_HOME; shot 8-tile 5
}
tile || echo "::warning::The picture of the grey tile could not be made."
# The Guardian's page: before it has access, awake, and what its place above the pinned apps then says.
guardian() {
  listener="$APP/$APP.GuardianListener"
  adb shell pm clear "$APP" >/dev/null; adb shell cmd package set-home-activity "$APP/.HomeActivity"
  adb shell input keyevent KEYCODE_HOME; sleep 5
  tap_id tab_guardian; shot 8-guardian-drawer 2
  tap_id drawer_more; shot 8-guardian-menu 2
  tap_id guardian_page; shot 8-guardian-not-set-up 2
  tap_what "What does this mean?"; shot 8-help-status 2; back
  adb shell cmd notification allow_listener "$listener"; sleep 5
  adb shell cmd notification post -t "A title" tag "Some words" >/dev/null; shot 8-guardian-awake 3
  adb shell input keyevent KEYCODE_HOME; sleep 2; back
  tap_id app_button; shot 8-guardian-place 3
  # Quiet: its page, the question, and the sign on the home screen.
  adb shell input keyevent KEYCODE_HOME; sleep 2; back
  tap_id tab_guardian; sleep 2; tap_id drawer_more; sleep 2; tap_id guardian_page; sleep 2
  tap_text "Clear what is not important"; shot 8-clearing 5
  if scroll_to "Start clearing"; then tap_text "Start clearing"; shot 8-clearing-question 2; back; fi
  back; sleep 1
  tap_text "Quiet"; shot 8-quiet 4
  if scroll_to "Settings"; then
    tap_text "Settings"; shot 8-quiet-question 2
    tap_start "1 hour, until"; sleep 4; adb shell input swipe $(at 50 30) $(at 50 90) 200; shot 8-quiet-on 3
  fi
  adb shell input keyevent KEYCODE_HOME; shot 8-quiet-home 4; back
  tap_id app_button; sleep 2
  # The Summary's page has strangers' words too, so it must come out black. What it says is printed.
  tap_id place_summary; shot 8-summary-must-be-black 3
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | grep -oE 'text="[^"]+"' | head -40
  tap_what "What does this mean?"; shot 8-help-summary 2; back; sleep 1
  # A reminder, and the clock that the home screen then shows beside the sign of Quiet.
  tap_what "More"; sleep 2; tap_text "Remind me later"; sleep 2; tap_start "In 1 hour"; sleep 3
  adb shell input keyevent KEYCODE_HOME; shot 8-reminder-home 4; back
  # The log blocks pictures, so this one must come out black. What it says is printed instead.
  tap_id tab_guardian; sleep 2; tap_id drawer_more; sleep 2; tap_id guardian_log; shot 8-guardian-log-must-be-black 3
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | grep -oE 'text="[^"]+"' | head -40
  tap_text "Apps to log"; sleep 3; adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | grep -oE 'text="[^"]+"' | head -12
  local opened=no
  if adb shell cat /sdcard/ui.xml | grep -q "Paste a key here"; then opened=yes; fi
  back
  # The numbers and the help hold nobody's words, so these are real pictures.
  tap_text "In numbers"; shot 8-guardian-summary 3; back; sleep 1
  # The page of rules blocks pictures too, for the names of chats. What it says is printed as well.
  tap_text "Rules"; shot 8-guardian-rules-must-be-black 3
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | grep -oE 'text="[^"]+"' | head -30
  back
  tap_what "What does this mean?"; shot 8-help-levels 2
  adb shell input keyevent KEYCODE_HOME; sleep 2; back
  adb shell cmd notification disallow_listener "$listener"
}
# The key of the working store is lost: the files of the store are put back into an app whose keys Android
# has just deleted. Home warns, and the Storage page offers to start that store again.
lost_key() {
  listener="$APP/$APP.GuardianListener"; made=files/locked/working
  adb shell cmd notification allow_listener "$listener"; adb shell input keyevent KEYCODE_HOME; sleep 5
  adb shell cmd notification post -t "A title" lost "Some words" >/dev/null; sleep 6
  key=$(adb shell "run-as $APP base64 -w0 $made/data.key" | tr -d '\r')
  [ -n "$key" ] || return 1
  # Without access first, or a listener that wakes too early makes a new key.
  adb shell cmd notification disallow_listener "$listener"
  adb shell pm clear "$APP" >/dev/null; adb shell cmd package set-home-activity "$APP/.HomeActivity"
  adb shell "run-as $APP sh -c 'mkdir -p $made && echo $key | base64 -d > $made/data.key'"
  adb shell cmd notification allow_listener "$listener"
  adb shell input keyevent KEYCODE_HOME; sleep 6
  tap_id app_button; shot 8-lost-key-home 3
  tap_id news; shot 8-lost-key-storage 3
  tap_text "Start the working store again"; shot 8-lost-key-question 2
  tap_text "Start again"; shot 8-lost-key-settled 4
  adb shell input keyevent KEYCODE_HOME; sleep 2; back
  tap_id app_button; shot 8-news-rules-lost 4; back
  adb shell cmd notification disallow_listener "$listener"
}
# Comms: with it, its key page (which blocks pictures, so its words are printed), and without it.
comms() {
  adb shell input keyevent KEYCODE_HOME; sleep 3; back
  adb shell input swipe $(at 50 50) $(at 50 50) 1200; sleep 2
  tap_text "OwnBridge settings"; sleep 2
  scroll_to "Comms"; tap_text "Comms"; shot 8-comms 5
  tap_text "Send the made-up message"; shot 8-comms-no-key 4
  tap_text "AI key"; shot 8-comms-key-must-be-black 4
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | grep -oE 'text="[^"]+"' | head -12
  local opened=no
  if adb shell cat /sdcard/ui.xml | grep -q "Paste a key here"; then opened=yes; fi
  back
  adb uninstall app.ownbridge.comms >/dev/null
  tap_text "The Comms app"; shot 8-comms-missing 3
  adb install -r comms.apk >/dev/null
  adb shell input keyevent KEYCODE_HOME; sleep 2
  [ "$opened" = yes ]
}
comms || echo "::warning::Not all pictures of Comms could be made."
guardian || echo "::warning::Not all pictures of the Guardian could be made."
lost_key || echo "::warning::Not all pictures of a lost key could be made."
pages || echo "::warning::Not all pictures of the pages could be made."
