#!/bin/bash
# Listens to the songs of tools/android-songs.sh on a running emulator, with the two debug APKs already built.
set -u
adb install -g android/build/app/outputs/apk/debug/app-debug.apk || exit 1
adb install -g android/build/app/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -G 16M; adb logcat -c
adb shell am instrument -w dev.echodesktop.android.test/androidx.test.runner.AndroidJUnitRunner | tee voice.txt
adb logcat -d | grep -E "EchoListeningTest|HeardWords|FATAL|lowmemory|OutOfMemory|SongListening" | cut -c1-900
grep -q "^OK" voice.txt
