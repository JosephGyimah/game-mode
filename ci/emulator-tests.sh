#!/usr/bin/env bash
# Runs the device tests on the emulator in GitHub Actions. REPEAT=n runs the whole suite n times (evals).
set -u
APP=io.github.josephgyimah.gameboost
REPEAT=${REPEAT:-1}
for f in dummy/build/outputs/apk/*/debug/*.apk; do adb install -r "$f" >/dev/null; done
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

ok=0
: > test-output.txt; : > logcat.txt
for n in $(seq "$REPEAT"); do
  # A fresh start for the helper each round (Android won't rebind a service whose app was ended).
  adb shell settings put secure enabled_accessibility_services '""'; sleep 2
  adb logcat -c
  adb shell am instrument -w $APP.test/androidx.test.runner.AndroidJUnitRunner > run.txt
  cat run.txt >> test-output.txt
  adb logcat -d -s GameBoostTest:V GameBoost:V AndroidRuntime:E > lc.txt || true
  cat lc.txt >> logcat.txt
  echo "ROUND $n: $(grep -E '^OK \(|^Tests run' run.txt)"
  grep -A2 '^[0-9]*) ' run.txt | grep -v '^\s*at ' | head -20
  grep -E 'EVAL|SPEED' lc.txt | cut -c19-
  grep -q "^OK (" run.txt && ok=$((ok+1))
done
echo "SUMMARY: $ok of $REPEAT rounds passed every test"
grep -v ' depth' logcat.txt | tail -c 100000
[ "$ok" -eq "$REPEAT" ]
