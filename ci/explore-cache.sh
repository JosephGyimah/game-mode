#!/usr/bin/env bash
set -u
D=io.github.josephgyimah.gameboost.dummy
adb install -r dummy/build/outputs/apk/base/debug/dummy-base-debug.apk
dump() {
  echo "----- SCREEN: $1"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep '<node' | sed -E 's/.* text="([^"]*)" resource-id="([^"]*)" class="([^"]*)" package="([^"]*)".* clickable="([a-z]*)" enabled="([a-z]*)".* bounds="([^"]*)".*/T=[\1] id=\2 cls=\3 pkg=\4 click=\5 en=\6 \7/' | grep -vE 'T=\[\] id= .*click=false' | head -80
}
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "text=\"$1\"" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1 | grep -o '[0-9]*' | tr '\n' ' ')
  set -- $b
  if [ $# -eq 4 ]; then adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); echo "tapped"; else echo "NOT FOUND"; fi
}
echo "== SDK $(adb shell getprop ro.build.version.sdk)"
adb shell am start -W -n $D/.Main >/dev/null; sleep 2
echo "== resolve CLEAR_APP_CACHE:"; adb shell cmd package resolve-activity --brief -a android.os.storage.action.CLEAR_APP_CACHE
adb shell cmd package query-activities -a android.os.storage.action.CLEAR_APP_CACHE | head -20
adb shell am start -W -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$D >/dev/null; sleep 4
dump "app info"
echo "tap Storage & cache: $(tap 'Storage &amp; cache')"; sleep 3
dump "storage page"
echo "tap Clear cache: $(tap 'Clear cache')"; sleep 2
dump "after clear cache"
adb shell input keyevent KEYCODE_HOME
echo "== try system clear-all dialog from shell"
adb shell am start -W -a android.os.storage.action.CLEAR_APP_CACHE 2>&1 | head -5; sleep 3
dump "clear all dialog"
adb shell input keyevent KEYCODE_BACK
adb shell dumpsys package com.android.settings | grep -i -A3 "CLEAR_APP_CACHE" | head -10
adb shell dumpsys package | grep -B2 -A6 "android.os.storage.action.CLEAR_APP_CACHE" | head -30
