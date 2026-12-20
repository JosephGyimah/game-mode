#!/usr/bin/env bash
# Runs on the Android 15 emulator in GitHub Actions.
set -u
APP=io.github.josephgyimah.gameboost
adb install -r dummy/build/outputs/apk/debug/dummy-debug.apk
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# Best effort: start Shizuku the way you would over ADB, so its test can run too.
SHZ=$(ls shizuku/*.apk 2>/dev/null | head -1)
if [ -n "$SHZ" ]; then
  adb install -r "$SHZ"
  adb shell monkey -p moe.shizuku.privileged.api -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 6
  adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh || true
  DIR=$(adb shell pm path moe.shizuku.privileged.api | head -1 | tr -d '\r' | sed 's/^package://; s/base.apk$//')
  adb shell "for f in ${DIR}lib/*/libshizuku.so; do [ -x \$f ] && \$f; done" || true
  sleep 4
  adb shell pm grant $APP moe.shizuku.manager.permission.API_V23 && echo 'Shizuku permission granted'
  adb shell am force-stop moe.shizuku.privileged.api
fi

adb logcat -c
adb shell am instrument -w $APP.test/androidx.test.runner.AndroidJUnitRunner | tee test-output.txt
adb logcat -d -s GameBoostTest:V GameBoost:V AndroidRuntime:E > logcat.txt || true
grep -c . logcat.txt; head -c 60000 logcat.txt
grep -q "^OK (" test-output.txt
