#!/bin/bash
# Opens Echo on a running emulator, goes through its screens and leaves pictures and the log in $2.
# usage: tools/android-try.sh <apk> <output folder>
set -u
APK=$1 OUT=$2 APP=dev.echodesktop.android
mkdir -p "$OUT"
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "picture $1"; }
# Touches the first element whose text or description is $1.
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
  local at
  at=$(python3 - "$OUT/ui.xml" "$1" <<'P'
import re, sys
import xml.etree.ElementTree as E
try: root = E.parse(sys.argv[1]).getroot()
except Exception: sys.exit()
for n in root.iter('node'):
    if sys.argv[2] in (n.get('text'), n.get('content-desc')):
        a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
        print((a + c) // 2, (b + d) // 2); break
P
)
  if [ -z "$at" ]; then echo "NOT FOUND: $1"; return 1; fi
  adb shell input tap $at; echo "touched $1"
}
alive() { adb shell pidof $APP >/dev/null || { echo "ECHO IS NOT RUNNING ($1)"; FAILED=1; }; }
FAILED=0
adb logcat -c
# Songs of a fictional library.
for i in 1 2 3; do
  ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=$((220 * i)):duration=40" -metadata title="Demo song $i" -metadata artist="Demo artist" -metadata album="Demo album" "$OUT/demo$i.mp3"
  adb push "$OUT/demo$i.mp3" /sdcard/Music/ >/dev/null; rm "$OUT/demo$i.mp3"
done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
adb install -g "$APK" || exit 1
adb shell am start -W -n $APP/dev.echodesktop.app.MainActivity
sleep 4; shot 01-start
sleep 14; shot 02-home; alive start
for page in Search Library Extensions Settings; do tap "$page"; sleep 5; shot "03-$page"; alive "$page"; done
tap Library; sleep 2; tap "Available offline"; sleep 6; shot 04-offline
tap "Demo song 1"; sleep 6; shot 05-playing; alive playing
echo "--- media session"; adb shell dumpsys media_session | grep -A25 "$APP" | grep -E "state=|metadata|active=" | head
echo "--- audio"; adb shell dumpsys audio | grep -E "$APP|state:started" | head -5
adb shell cmd statusbar expand-notifications; sleep 3; shot 06-notification; adb shell cmd statusbar collapse; sleep 2
tap "Full screen"; sleep 4; shot 07-player
for tab in Queue Lyrics Info; do tap "$tab"; sleep 3; shot "08-$tab"; done
tap Next; sleep 3; shot 09-next; alive next
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_HOME; sleep 5; alive background
echo "--- service"; adb shell dumpsys activity services $APP | grep -E "ServiceRecord|isForeground" | head
adb logcat -d > "$OUT/logcat.txt"
echo "--- errors"; grep -E "FATAL|AndroidRuntime| E .*[Ee]cho|ANR in" "$OUT/logcat.txt" | head -60
rm -f "$OUT/ui.xml"
exit $FAILED
