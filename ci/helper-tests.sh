#!/usr/bin/env bash
# The phone switches auto-close off: what happens to the real release APK? Runs on the emulator.
set -u
APP=io.github.josephgyimah.gameboost
OURS=$APP/$APP.BoostAccessibility
OTHER=$APP.dummy.d8/$APP.dummy.Reader
fail=0
ok() { if eval "$2"; then echo "HELPER ok: $1"; else echo "HELPER FAILED: $1"; fail=1; fi; }
list() { adb shell settings get secure enabled_accessibility_services | tr -d '\r'; }
running() { adb shell dumpsys activity services $APP | grep -A12 "BoostAccessibility" | grep -q "ConnectionRecord\|app=ProcessRecord"; }
until_() { for _ in $(seq 20); do eval "$1" && return 0; sleep 0.5; done; return 1; }
open_app() { adb shell am start -W -n $APP/.MainActivity >/dev/null; }
seen() { adb shell uiautomator dump /sdcard/h.xml >/dev/null 2>&1; adb shell cat /sdcard/h.xml | grep -q "$1"; }

adb uninstall $APP.test >/dev/null 2>&1; adb uninstall $APP >/dev/null 2>&1
adb install -r app/build/outputs/apk/release/app-release.apk >/dev/null
for f in dummy/build/outputs/apk/*/debug/*.apk; do adb install -r "$f" >/dev/null; done
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
adb shell settings put secure enabled_accessibility_services $OTHER:$OURS
adb shell settings put secure accessibility_enabled 1
ok "helper starts" "until_ running"

echo "HELPER --- leaving the screen"
open_app; sleep 4; adb shell input keyevent KEYCODE_HOME; sleep 3
ok "no card in Recents to clear" "! adb shell dumpsys activity recents | grep -q 'Recent #.*$APP}\|Recent #.*$APP '"
ok "helper still on after leaving" "running && list | grep -q $OURS"

echo "HELPER --- killed for memory, not force-stopped"
adb root >/dev/null; sleep 3; adb wait-for-device
adb shell kill -9 "$(adb shell pidof $APP | tr -d '\r')"; sleep 1
ok "Android restarts it by itself" "until_ running && list | grep -q $OURS"

echo "HELPER --- force-stopped, without the permission"
adb shell am force-stop $APP; sleep 2
echo "HELPER list after force stop: $(list)"
ok "Android switched the helper off" "! list | grep -q $OURS"
open_app; sleep 4
ok "the box says so" "seen 'Your phone turned auto-close off'"
adb exec-out screencap -p > lost.png
xy=$(adb shell cat /sdcard/h.xml | tr '>' '\n' | grep 'Your phone turned' | grep -oE '\[[0-9]+,[0-9]+\]' | tr -d '[]' | tr ',\n' '  ' | awk '{print ($1+$3)/2, ($2+$4)/2}')
adb shell input tap $xy; sleep 2
ok "it knows it was force-stopped" "seen 'force-stopped'"
adb exec-out screencap -p > dialog.png
xy=$(adb shell cat /sdcard/h.xml | tr '>' '\n' | grep -i 'text="Fix for good"' | grep -oE '\[[0-9]+,[0-9]+\]' | tr -d '[]' | tr ',\n' '  ' | awk '{print ($1+$3)/2, ($2+$4)/2}')
adb shell input tap $xy; sleep 2; adb exec-out screencap -p > fix.png
adb shell input keyevent KEYCODE_BACK; adb shell input keyevent KEYCODE_HOME

echo "HELPER --- force-stopped, with the permission"
adb shell pm grant $APP android.permission.WRITE_SECURE_SETTINGS
for n in 1 2 3; do
  adb shell am force-stop $APP; sleep 2
  ok "round $n: off after the force stop" "! list | grep -q $OURS"
  open_app
  ok "round $n: opening the app switches it back on" "until_ 'list | grep -q $OURS && running'"
  ok "round $n: the other service is still on" "list | grep -q $OTHER"
  adb shell input keyevent KEYCODE_HOME; sleep 2
done
adb shell am force-stop $APP; adb shell cmd package compile -m verify $APP >/dev/null 2>&1
adb install -r app/build/outputs/apk/release/app-release.apk >/dev/null
adb shell am force-stop $APP; open_app
ok "permission survives an update" "until_ 'list | grep -q $OURS && running'"
adb shell input keyevent KEYCODE_HOME
exit $fail
