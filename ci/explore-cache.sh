#!/usr/bin/env bash
# Exploration only: is there a way straight to one app's storage page?
set -u
D=io.github.josephgyimah.gameboost.dummy
adb install -r dummy/build/outputs/apk/base/debug/dummy-base-debug.apk
texts() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -o 'text="[^"]\+"' | head -25 | tr '\n' ' '; echo; }
echo "== SDK $(adb shell getprop ro.build.version.sdk)"
adb shell am start -W -n $D/.Main >/dev/null; sleep 2
echo "== settings activities with storage in the name"
adb shell dumpsys package com.android.settings | grep -oE 'com.android.settings/[A-Za-z0-9_.$]*[Ss]torage[A-Za-z0-9_.$]*' | sort -u
echo "== exported?"
adb shell dumpsys package com.android.settings | grep -iE -B1 -A8 'AppStorage|StorageUse' | grep -iE 'Activity|Action|exported|permission' | head -40
for a in $(adb shell dumpsys package com.android.settings | grep -oE 'com.android.settings/[A-Za-z0-9_.$]*[Ss]torage[A-Za-z0-9_.$]*' | sort -u | tr -d '\r'); do
  echo "----- try $a"
  adb shell am force-stop com.android.settings
  adb shell "am start -W -n '$a' -d package:$D --es package $D" 2>&1 | grep -E 'TotalTime|Error|Exception|Status' | head -3
  sleep 2; texts
done
echo "----- try MANAGE_PACKAGE_STORAGE"
adb shell am start -W -a android.intent.action.MANAGE_PACKAGE_STORAGE -d package:$D 2>&1 | grep -E 'TotalTime|Error' ; sleep 2; texts
echo "----- timing App info"
for n in 1 2 3; do adb shell am start -W -S -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$D 2>&1 | grep TotalTime; done
adb shell am start -W -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$D >/dev/null; sleep 2; texts
