#!/usr/bin/env bash
# Measures Game Boost's memory (PSS) on the emulator, using the real release APK.
set -u
APP=io.github.josephgyimah.gameboost
adb uninstall $APP.test >/dev/null 2>&1
adb uninstall $APP >/dev/null 2>&1
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell appops set $APP ACTIVATE_VPN allow
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS || true
adb shell settings put secure enabled_accessibility_services $APP/$APP.BoostAccessibility
adb shell settings put secure accessibility_enabled 1

one() {  # $1 = process name; prints PSS and RSS in MB
  local pid
  pid=$(adb shell pidof "$1" | tr -d '\r')
  if [ -z "$pid" ]; then echo "not running"; return; fi
  adb shell dumpsys meminfo "$pid" | grep -E "^ *TOTAL " | head -1 | awk '{printf "PSS %.1f MB, RSS %.1f MB", $2/1024, $6/1024}'
}
measure() {
  sleep "$2"
  echo "MEMORY [$1] background part: $(one $APP) | screen: $(one $APP:ui)"
}

tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "text=\"$1\"" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1 | grep -o '[0-9]*' | tr '\n' ' ')
  set -- $b
  [ $# -eq 4 ] && adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

adb shell am start -W -n $APP/.MainActivity >/dev/null
measure "screen open (first run)" 8
for i in 1 2 3 4 5 6; do adb shell input swipe 540 1900 540 700 150; sleep 1; done
measure "screen open, scrolled whole list" 4
tap_text "Block internet"
sleep 3
adb shell input keyevent KEYCODE_HOME
measure "in background, blocking ON" 10
adb shell dumpsys activity services $APP | grep -q BoostVpnService && echo "MEMORY   (VPN service is running)"
measure "in background, blocking ON, after 30 s" 20
adb shell am start -W -n $APP/.MainActivity >/dev/null
sleep 4
tap_text "Turn off blocking"
sleep 2
adb shell input keyevent KEYCODE_HOME
measure "in background, blocking off" 10
