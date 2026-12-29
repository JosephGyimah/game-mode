#!/usr/bin/env bash
# Investigation only: runs the two Android 16 close-apps tests several times with full logs.
set -u
APP=io.github.josephgyimah.gameboost
for f in dummy/build/outputs/apk/*/debug/*.apk; do adb install -r "$f" >/dev/null; done
adb install -r -t app/build/outputs/apk/debug/app-debug.apk >/dev/null
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null
for n in 1 2 3 4; do
  for t in boostButtonBlocksInternetAndClosesEveryApp boostSwitchesTheHelperBackOnAndClosesApps autoTapClosesSeveralAppsAndSkipsStoppedOnes; do
    adb logcat -c
    adb shell am instrument -w -e class $APP.DeviceTest#$t $APP.test/androidx.test.runner.AndroidJUnitRunner > out.txt
    echo "RUN $n $t: $(grep -E '^OK|Failures|AssertionError' out.txt | tr '\n' ' ')"
    adb logcat -d -s GameBoostTest:V GameBoost:V | grep -v ' depth' | grep -E 'close |gave up|=====' | cut -c19- | head -40
  done
done
echo "== packages and flags"
adb shell dumpsys package $APP.dummy.d2 | grep -E "stopped=|enabled=|pkgFlags" | head -5
