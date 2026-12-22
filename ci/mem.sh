#!/usr/bin/env bash
APP=io.github.josephgyimah.gameboost
. <(sed -n '/^wake_dummies/,/^}/p;/^xy()/,/^}/p' ci/bench.sh); APPS=8
adb root; sleep 3; adb wait-for-device
adb install -r app/build/outputs/apk/release/app-release.apk
for f in dummy/build/outputs/apk/*/debug/*.apk; do adb install -r $f >/dev/null; done
adb shell appops set $APP ACTIVATE_VPN allow; adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
st() { P=$(adb shell pidof $APP | tr -d '\r'); echo "STAGE $1 | $(adb shell cat /proc/$P/smaps_rollup | grep -E '^(Rss|Pss|Private_Dirty|Private_Clean):' | tr -s ' ' | tr '\n' ' ')"
 adb shell cat /proc/$P/smaps | awk '/^[0-9a-f]+-[0-9a-f]+ /{n=$6} /^Size:/{z=$2} /^Pss:/{if(n ~ /scudo:secondary/ && $2>60) print "STAGE   region", z, "pss", $2}'; }
adb shell am start -W -n $APP/.MainActivity >/dev/null; sleep 5
CLOSE=$(xy "Close background apps"); BLOCK=$(xy "Block internet")
st "screen open, helper off"
adb shell settings put secure enabled_accessibility_services $APP/$APP.BoostAccessibility
adb shell settings put secure accessibility_enabled 1; sleep 4
st "helper on"
adb shell input keyevent HOME; sleep 5; st "screen gone"
adb shell am start -W -n $APP/.MainActivity >/dev/null; sleep 4; adb shell input tap $BLOCK; sleep 4; st "blocking on"
adb shell input tap $BLOCK; sleep 2; st "blocking off"
adb shell am start -W -n $APP/.dummy/.dummy.Main >/dev/null 2>&1
adb shell am start -W -n $APP.dummy/$APP.dummy.Main >/dev/null
adb shell am start -W -n $APP/.MainActivity >/dev/null; sleep 4; adb shell input tap $CLOSE; sleep 0.7; st "closing (card shown)"; sleep 8; st "closed 1 app"
wake_dummies; adb shell am start -W -n $APP/.MainActivity >/dev/null; sleep 4; adb shell input tap $CLOSE; sleep 12; st "closed 8 apps"
adb shell am send-trim-memory $APP COMPLETE; sleep 3; st "after trim COMPLETE"
adb shell am send-trim-memory $APP BACKGROUND; sleep 3; st "after trim BACKGROUND"
