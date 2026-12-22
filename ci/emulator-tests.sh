#!/usr/bin/env bash
# Runs on the Android 15 emulator in GitHub Actions.
set -u
APP=io.github.josephgyimah.gameboost
for f in dummy/build/outputs/apk/*/debug/*.apk; do adb install -r "$f"; done
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

adb logcat -c
adb shell am instrument -w $APP.test/androidx.test.runner.AndroidJUnitRunner | tee test-output.txt
adb logcat -d -s GameBoostTest:V GameBoost:V AndroidRuntime:E > logcat.txt || true
grep -c . logcat.txt; grep -v ' depth' logcat.txt | tail -c 150000
grep -q "^OK (" test-output.txt
