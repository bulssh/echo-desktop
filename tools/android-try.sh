#!/bin/bash
# Opens Echo on a running emulator, goes through its screens and leaves pictures and the log in $2.
# usage: tools/android-try.sh <apk> <output folder>
set -u
APK=$1 OUT=$2 APP=dev.echodesktop.android
mkdir -p "$OUT"
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "picture $1"; }
# Touches the first element whose text or description is $1 ("Name…": starts with it; "<field>": a text field). A slow machine can cover Echo with "Pixel Launcher isn't responding".
tap() {
  touch_named "$1" && return
  grep -q "responding" "$OUT/ui.xml" 2>/dev/null || return 1
  touch_named Wait; sleep 2; touch_named "$1"
}
touch_named() {
  # Something that moves all the time makes the first tries fail.
  adb shell rm -f /sdcard/ui.xml
  for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml 2>&1 | tee "$OUT/dump.txt" | grep -q dumped && break; done; grep -q dumped "$OUT/dump.txt" || cat "$OUT/dump.txt"
  rm -f "$OUT/ui.xml"; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
  local at
  at=$(python3 - "$OUT/ui.xml" "$1" <<'P'
import re, sys
import xml.etree.ElementTree as E
try: root = E.parse(sys.argv[1]).getroot()
except Exception: sys.exit()
for n in root.iter('node'):
    names, want = (n.get('text') or '', n.get('content-desc') or ''), sys.argv[2]
    found = n.get('class', '').endswith('EditText') if want == '<field>' else any(x.startswith(want[:-1]) for x in names) if want.endswith('…') else want in names
    if found:
        a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
        print((a + c) // 2, (b + d) // 2); break
P
)
  if [ -z "$at" ]; then echo "NOT FOUND: $1"; return 1; fi
  if [ -n "${HOLD:-}" ]; then adb shell input swipe $at $at 900; echo "held $1"; else adb shell input tap $at; echo "touched $1"; fi
}
alive() { adb shell pidof $APP >/dev/null || { echo "ECHO IS NOT RUNNING ($1)"; FAILED=1; }; }
# The keyboard must be $1 (true or false) on screen.
keyboard() {
  local is; is=$(adb shell dumpsys input_method | grep -oE "mInputShown=(true|false)" | head -1)
  echo "keyboard $2: $is"; [ "$is" = "mInputShown=$1" ] || { echo "WRONG KEYBOARD ($2)"; FAILED=1; }
}
FAILED=0
adb shell settings put secure show_ime_with_hard_keyboard 1
# Not a word about the other applications of a slow machine.
adb shell settings put global hide_error_dialogs 1
adb logcat -c
# Songs of a fictional library, with a cover for each album.
n=0
for album in "Red album:#c0392b-#2c0a06" "Green album:#1e8449-#d4efdf" "Grey album:#dddddd-#222222"; do
  convert -size 600x600 "gradient:${album#*:}" -swirl 120 "$OUT/cover.jpg"
  for i in 1 2 3 4 5 6 7; do
    n=$((n + 1)); name="Demo song $(printf %02d $n)"
    ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=$((180 + 20 * n)):duration=90" -i "$OUT/cover.jpg" -map 0 -map 1 -disposition:v attached_pic -metadata title="$name" -metadata artist="Demo artist" -metadata album="${album%%:*}" "$OUT/$n.mp3" </dev/null
    adb push "$OUT/$n.mp3" /sdcard/Music/ >/dev/null; rm "$OUT/$n.mp3"
  done
done
rm -f "$OUT/cover.jpg"
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
if [ "${PART:-}" = update ]; then
  # The published version first. Both get the same throwaway key, as one does not replace the other otherwise.
  gh release download --pattern '*.apk' -O "$OUT/before.apk" || exit 1
  keytool -genkeypair -keystore "$OUT/try.jks" -storepass trytry -alias try -keyalg RSA -validity 30 -dname CN=try 2>/dev/null
  signer=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)apksigner
  cp "$APK" "$OUT/after.apk"
  for f in before after; do "$signer" sign --ks "$OUT/try.jks" --ks-pass pass:trytry "$OUT/$f.apk" || exit 1; done
  APK=$OUT/before.apk
fi
adb install -g "$APK" || exit 1
# The names on screen can only be read when nothing moves: the music is paused to touch them.
pause() { adb shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 2; }
play() { adb shell input keyevent KEYCODE_MEDIA_PLAY; sleep 3; }
up() { adb shell input swipe 540 1500 540 "${1:-700}" 300; sleep 2; }
open_echo() { adb shell am start -W -n $APP/dev.echodesktop.app.EchoActivity >/dev/null; sleep "${1:-3}"; }
# Songs to play next keep their order; a long press shows the bars of the queue, and a finger on them moves a song.
try_queue() {
  local y
  adb shell am force-stop $APP; open_echo; sleep 5; tap "Green album"; sleep 4; tap Play; sleep 5; pause
  for song in "Demo song 10" "Demo song 09"; do HOLD=1 tap "$song"; sleep 2; tap "Play next"; sleep 2; done
  tap "Full screen"; sleep 3; tap Queue; sleep 3; shot 20-queue; HOLD=1 tap "Demo song 11"; sleep 2; shot 20-queue-bars
  touch_named "Demo song 11" >/dev/null # Only to read its place: it plays.
  sleep 3; pause
  y=$(python3 - "$OUT/ui.xml" <<'P'
import re, sys
import xml.etree.ElementTree as E
for n in E.parse(sys.argv[1]).getroot().iter('node'):
    if n.get('text') == 'Demo song 11' and int(re.findall(r'\d+', n.get('bounds'))[0]) > 100:
        a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds'))); last = (b + d) // 2
print(last)
P
)
  adb shell input swipe 110 "$y" 110 $((y - 430)) 2500 & sleep 1.2; shot 20-queue-moving; wait $!; sleep 2; shot 20-queue-moved
  adb shell input swipe 600 "$y" 600 $((y + 500)) 300; sleep 2; shot 20-queue-scrolled
  tap Done; sleep 2; shot 20-queue-done
  alive queue; adb shell input keyevent KEYCODE_BACK; sleep 1
}
# The entry of Echo in the list of apps is $1, alone.
entry() {
  local is; is=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $APP | tr -d '\r' | grep -o "$APP/.*")
  echo "entry: $is"; [ "$is" = "$APP/dev.echodesktop.app.$1" ] || { echo "WRONG ENTRY, not $1"; FAILED=1; }
}
# Another colour for the icon leaves Echo open and one entry in the list of apps; a picture goes to the home screen.
try_icon() {
  convert -size 500x400 gradient:#ff00aa-#00c8ff "$OUT/own.png"; adb push "$OUT/own.png" /sdcard/Download/own.png >/dev/null; rm "$OUT/own.png"; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/own.png >/dev/null; adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
  adb shell am force-stop $APP; open_echo; sleep 5; entry MainActivity
  tap Settings; sleep 3; tap Appearance; sleep 3; tap "App icon 5" || FAILED=1; sleep 4; shot 21-icon-red; alive icon; entry icon.Red
  tap "Choose an image"; sleep 4; shot 21-icon-files; tap own.png; sleep 5; shot 21-icon-ask
  for name in "Add to home screen" "ADD TO HOME SCREEN" "Add to Home screen" "ADD AUTOMATICALLY" "Add automatically"; do touch_named "$name" && break; done; sleep 4; shot 21-icon-own; alive "own icon"
  echo "--- shortcuts"; adb shell dumpsys shortcut | grep -A3 "id=own-icon" | cut -c1-200 | head -8
  adb shell input keyevent KEYCODE_HOME; sleep 4; shot 21-icon-home; adb shell input swipe 540 1700 540 400 300; sleep 4; shot 21-icon-apps; adb shell input keyevent KEYCODE_HOME; sleep 2
  # Without -W, which waits for ever on old versions when the choice of a file is still open.
  adb shell am start -n $APP/dev.echodesktop.app.EchoActivity >/dev/null; sleep 4; tap "App icon 1" || { adb shell input keyevent KEYCODE_BACK; sleep 2; tap "App icon 1" || FAILED=1; }; sleep 4; alive "first icon"; entry MainActivity
  adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
}
[ "${PART:-}" = update ] && { adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 4; } || open_echo 4
shot 01-start
sleep 14; shot 02-home; alive start
# The place of a name on the screen, after touch_named.
place() { python3 - "$OUT/ui.xml" "$1" <<'P'
import re, sys
import xml.etree.ElementTree as E
for n in E.parse(sys.argv[1]).getroot().iter('node'):
    if sys.argv[2] in (n.get('text'), n.get('content-desc')):
        a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds'))); print((a + c) // 2, (b + d) // 2); break
P
}
notices() { echo "notices of Echo $1: $(adb shell dumpsys notification | grep -cE "NotificationRecord.*$APP")"; }
in_front() { adb shell dumpsys activity activities | grep -m1 -E "ResumedActivity" | grep -q "$APP/" && echo "in front after $1" || { echo "ECHO IS NOT IN FRONT after $1"; FAILED=1; }; }
# An update keeps the icon of the home screen, which opens Echo, as does the notification of the player.
try_update() {
  adb shell input keyevent KEYCODE_HOME; sleep 3; adb shell input swipe 540 1700 540 400 300; sleep 4; shot 22-apps
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
  local at; at=$(place Echo); echo "Echo in the list: $at"
  adb shell input draganddrop $at 540 1100 3000; sleep 3; adb shell input keyevent KEYCODE_HOME; sleep 3; shot 22-home-before
  adb install -r -g "$OUT/after.apk" || { FAILED=1; return; }
  sleep 6; adb shell input keyevent KEYCODE_HOME; sleep 2; shot 22-home-after; entry MainActivity
  # Android before 11 cannot be told to drag an icon: Echo opens from its entry there.
  if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 30 ]; then tap Echo || FAILED=1; else adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null; fi
  sleep 8; shot 22-opened; in_front "the icon of the home screen"
  tap "Demo song 21"; sleep 5; pause; adb shell input keyevent KEYCODE_HOME; sleep 2
  adb shell cmd statusbar expand-notifications; sleep 3; shot 22-notification; tap "Demo song 21" || FAILED=1; sleep 4; shot 22-from-notification; in_front "the notification"
  # The same once another colour has been chosen, while music plays.
  notices "before the red icon"; play; notices "playing"; open_echo; adb shell input keyevent KEYCODE_BACK; sleep 2; pause; tap Settings; sleep 3; tap Appearance; sleep 3; play; notices "before the touch"
  local before; before=$(adb shell pidof $APP)
  pause; tap "App icon 5" || FAILED=1; notices "just after"; sleep 4; entry icon.Red; alive "red icon"; echo "process $before, now $(adb shell pidof $APP)"; notices "4 s after"
  play; notices "playing again"; pause; adb shell input keyevent KEYCODE_HOME; sleep 4; shot 22-home-red
  adb shell cmd statusbar expand-notifications; sleep 3; shot 22-notification-red; tap "Demo song 21" || FAILED=1; sleep 4; in_front "the notification, red icon"
  rm -f "$OUT"/*.apk "$OUT/try.jks"
}
[ "${PART:-}" = update ] && { try_update; adb logcat -d > "$OUT/logcat.txt"; grep -E "ActivityManager|ActivityTaskManager|MediaSession|Notification| Echo/" "$OUT/logcat.txt" | grep -E "$APP| Echo/" | tail -60 | cut -c1-220; grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt"; exit $FAILED; }
# PART=queue or icon: only this, for a quick answer.
[ "${PART:-}" = queue ] && { try_queue; adb logcat -d > "$OUT/logcat.txt"; grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt"; exit $FAILED; }
[ "${PART:-}" = icon ] && { try_icon; adb logcat -d > "$OUT/logcat.txt"; grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt"; exit $FAILED; }
# The tab leaves the keyboard closed, the field opens it, a search closes it, and the way back keeps it closed.
tap Search; sleep 3; shot 03-search; keyboard false "on the tab"
tap "<field>"; sleep 3; keyboard true "in the field"
adb shell input text demo; sleep 1; adb shell input keyevent KEYCODE_ENTER; sleep 5; shot 03-search-done; keyboard false "after a search"
tap Library; sleep 2; tap Search; sleep 3; keyboard false "back on the tab"
tap Library; sleep 3; shot 03-library; tap "Available offline"; sleep 6; shot 04-offline
tap Home; sleep 3; tap "Demo song 21"; sleep 6; alive playing; shot 04-playing
pause; sleep 2; shot 05-home; up 1200; shot 05-home-moved; up; shot 05-home-scrolled
play; echo "--- media session"; adb shell dumpsys media_session | grep -A25 "$APP" | grep -E "state=|metadata|active=" | head
echo "--- audio"; adb shell dumpsys audio | grep -E "$APP|state:started" | head -5
adb shell cmd statusbar expand-notifications; sleep 3; shot 06-notification; adb shell cmd statusbar collapse; sleep 2
pause; tap "Full screen"; sleep 3; shot 07-player-paused; play; shot 07-player; pause
for tab in Queue Effects Lyrics; do tap "$tab"; sleep 3; shot "08-$tab"; done
tap Lyrics; tap More; sleep 3; shot 08-menu; adb shell input keyevent KEYCODE_BACK; sleep 2
tap Next; sleep 3; shot 09-next; alive next; pause
# The other shapes of screen: 16:9, 21:9, then held sideways.
for size in 1080x1920 1080x2520; do adb shell wm size $size; sleep 5; shot "10-player-$size"; done
adb shell wm size reset
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 5; shot 11-player-sideways
adb shell input keyevent KEYCODE_BACK; sleep 3; shot 11-home-sideways; alive sideways
adb shell settings put system user_rotation 0; sleep 4
# A finger on the small player: the next song.
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); H=${SIZE#*x}
adb shell input swipe 600 $((H - 350)) 150 $((H - 350)) 250; sleep 3; shot 12-mini-swiped; pause
tap Settings; sleep 3; shot 13-settings; tap Appearance; sleep 3; shot 13-appearance; adb shell input keyevent KEYCODE_BACK; sleep 2
tap Extensions; sleep 3; shot 13-extensions; adb shell input keyevent KEYCODE_BACK; sleep 2
tap About; sleep 3; for i in 1 2 3; do up 500; done; tap "Developer mode"; sleep 2; up 500; up 500; shot 14-developer
for style in "One bubble per button" "One capsule" "No bubble, faded"; do tap "$style"; sleep 2; shot "14-bar-${style// /-}"; done
alive settings
tap "Two bubbles"
# The usual extensions, which Echo fetched by itself since the start.
adb shell input keyevent KEYCODE_BACK; sleep 2; tap Extensions; sleep 3
shot 17-extensions-list
# A notice leads to the page it is about.
adb shell input keyevent KEYCODE_BACK; sleep 1; tap Home; sleep 3; tap Notifications; sleep 2; shot 17-notices; tap "Installed…"; sleep 3; shot 17-notice-touched
shot 17-extensions
adb shell input keyevent KEYCODE_BACK; sleep 1; tap Home; sleep 3; tap Unified; sleep 3; shot 17-sources
if tap "${EXTENSION_NAME:-}"; then sleep 15; shot 17-home; alive extension
  # One search for the countries, the categories and the stations.
  for words in jazz "jazz%sfrance"; do
    tap "<field>"; sleep 1; adb shell input text "$words"; sleep 7; adb shell input keyevent KEYCODE_BACK; sleep 2; shot "18-radio-${words//%s/-}"; alive "radio search"
    # The blinking cursor hides the names on old versions: the words are rubbed out with the keyboard.
    adb shell input keyevent $(printf '67 %.0s' {1..14}); sleep 2
  done
  adb shell input tap 300 1000; sleep 15; shot 17-touched; alive station; pause; up; shot 17-home-scrolled; adb shell am force-stop $APP; open_echo; sleep 5; tap "Radio Browser" && sleep 3; tap Unified; sleep 3; fi
try_queue
# The page of an album, then its colours in the player.
for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 1; done; open_echo; tap Home; sleep 3; tap Unified; sleep 3; shot 15-sources; adb shell input keyevent KEYCODE_BACK; sleep 2
HOLD=1 tap "Green album"; sleep 2; shot 19-menu; tap "Pin to the home page"; sleep 2; shot 19-pinned; tap "Green album"; sleep 5; shot 15-album; tap Play; sleep 6; pause; tap "Full screen"; sleep 3; play; shot 15-colours; pause; tap Effects; sleep 3; shot 15-effects
adb shell input keyevent KEYCODE_BACK; sleep 2; tap Settings; sleep 2; tap Appearance; sleep 2; tap Light; sleep 3; adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 3; shot 16-light
adb shell input keyevent KEYCODE_HOME; sleep 5; alive background
try_icon
# Last, because some versions keep asking for the code afterwards.
open_echo; play; adb shell locksettings set-pin 1234 >/dev/null; adb shell input keyevent KEYCODE_POWER; sleep 3; adb shell input keyevent KEYCODE_WAKEUP; sleep 3; shot 06-locked; adb shell locksettings clear --old 1234 >/dev/null; adb shell wm dismiss-keyguard; sleep 2
echo "--- service"; adb shell dumpsys activity services $APP | grep -E "ServiceRecord|isForeground" | head
adb logcat -d > "$OUT/logcat.txt"
echo "--- warnings of Echo"; grep -E " [WE] Echo/" "$OUT/logcat.txt" | cut -c1-240 | head -60
echo "--- errors"; grep -E "FATAL|AndroidRuntime| E .*[Ee]cho|ANR in" "$OUT/logcat.txt" | head -60
rm -f "$OUT/ui.xml" "$OUT/dump.txt"
exit $FAILED
