#!/usr/bin/env bash
# Speed and load numbers for the real release APK, so versions can be compared.
# Everything is read from Android's own logs and counters, not from the app.
set -u
APP=io.github.josephgyimah.gameboost
APPS=8
APK=${1:-app/build/outputs/apk/release/app-release.apk}
NAME=${2:-now}
say() { echo "BENCH [$NAME] $*"; }

adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb uninstall $APP.test >/dev/null 2>&1
adb uninstall $APP >/dev/null 2>&1
adb install -r $APK >/dev/null
for f in $(ls dummy/build/outputs/apk/*/debug/*.apk); do adb install -r "$f" >/dev/null; done
adb shell appops set $APP ACTIVATE_VPN allow
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
adb shell settings put secure enabled_accessibility_services $APP/$APP.BoostAccessibility
adb shell settings put secure accessibility_enabled 1
say "apk size $(stat -c %s $APK) bytes"

# CPU time (ms) and wake-ups of the background part so far.
load() {
  local pid; pid=$(adb shell pidof $APP | tr -d '\r')
  [ -z "$pid" ] && { echo "0 0"; return; }
  adb shell "cat /proc/$pid/task/*/schedstat" | awk '{r+=$1; n+=$3} END {printf "%.1f %d", r/1e6, n}'
}
diffload() { echo "$1 $2" | awk '{printf "cpu %.1f ms, wake-ups %d", $3-$1, $4-$2}'; }
pss() {
  local pid; pid=$(adb shell pidof $APP | tr -d '\r')
  adb shell dumpsys meminfo "$pid" | grep -E "^ *TOTAL " | head -1 | awk '{printf "%.1f MB", $2/1024}'
}
threads() { adb shell "ls /proc/$(adb shell pidof $APP | tr -d '\r')/task | wc -l" | tr -d '\r'; }
wake_dummies() {
  for n in "" $(seq -f ".d%.0f" 2 $APPS); do
    adb shell am start -W -n $APP.dummy$n/$APP.dummy.Main >/dev/null 2>&1
  done
}
xy() {  # centre of the button with this text
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -i "text=\"$1\"" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' \
    | head -1 | grep -oE '[0-9]+' | tr '\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'
}
open_screen() { adb shell am start -W -n $APP/.MainActivity | grep TotalTime | tr -dc 0-9; }

# ---- opening the screen
for i in 1 2 3 4 5 6; do
  adb logcat -c
  t=$(open_screen); sleep 6
  [ $i = 1 ] && adb exec-out screencap -p > screen-$NAME.png
  full=$(adb logcat -d | grep -E "Fully drawn $APP" | tail -1 | sed 's/.*: //' | tr -d '\r')
  say "open #$i first frame ${t} ms, app list ready $full"
  if [ $i = 1 ]; then CLOSE=$(xy "Close background apps"); BLOCK=$(xy "Block internet"); sleep 3; fi
  adb shell input keyevent KEYCODE_HOME; sleep 2
done
say "buttons at close=[$CLOSE] block=[$BLOCK]"
say "background part after opening: $(pss), threads $(threads)"

# ---- closing apps
for round in 1 2 3 4; do
  wake_dummies
  [ $round = 1 ] && adb shell am force-stop com.android.settings   # worst case: Settings starts cold
  open_screen >/dev/null; sleep 3
  adb logcat -c
  adb shell input tap $CLOSE
  [ $round = 3 ] && { sleep 1; adb exec-out screencap -p > closing-$NAME.png; }
  sleep 4
  # wait until no more pages are opened for 6 s
  last=-1; while :; do
    n=$(adb logcat -d | grep -c "act=android.settings.APPLICATION_DETAILS_SETTINGS"); [ "$n" = "$last" ] && break; last=$n; sleep 6
  done
  adb logcat -d -v epoch > /tmp/sweep.txt
  awk -v r="$round" -v name="$NAME" '
    /START u0/ && /APPLICATION_DETAILS_SETTINGS/ { if (!a) a=$1; pages++ }
    /Force stopping io.github.josephgyimah.gameboost.dummy|Force stopping com/ { if (a) { b=$1; n++ } }
    END { printf "BENCH [%s] close round %d: %d pages, %d stops in %.2f s = %.0f ms per app\n", name, r, pages, n, b-a, n ? (b-a)*1000/n : 0 }' /tmp/sweep.txt
  left=0; for n in "" $(seq -f ".d%.0f" 2 $APPS); do
    adb shell dumpsys package $APP.dummy$n | grep -m1 -o "stopped=[a-z]*" | grep -q true || left=$((left+1)); done
  say "close round $round: $left of $APPS apps still not closed"
  adb shell input keyevent KEYCODE_HOME; sleep 2
done
grep -hE "START u0|Force stopping|Displayed" /tmp/sweep.txt | cut -c1-170 | head -40
adb logcat -d -b events -v epoch | grep -E "wm_|am_proc|input_focus|am_kill" | tail -90 | head -50 | cut -c1-200
say "Settings pages left open: $(adb shell dumpsys activity activities | grep -cE 'Hist +#.*com.android.settings')"
sleep 10
say "background part after closing apps: $(pss), threads $(threads)"

P=$(adb shell pidof $APP | tr -d '\r'); adb shell dumpsys meminfo $P | head -60
adb shell "for t in /proc/$P/task/*; do echo \$(cat \$t/comm) \$(cat \$t/schedstat); done"
adb shell "cat /proc/$P/smaps" | awk '/^[0-9a-f]+-[0-9a-f]+ /{n=$6} /^Pss:/{p[n]+=$2} END{for(k in p) if(p[k]>150) print p[k], k}' | sort -rn | head -25

# ---- work done while you just use the phone (boost off, helper on)
wake_dummies; sleep 2
a=$(load); for k in 1 2 3; do wake_dummies; done; sleep 2; b=$(load)
say "boost off, 24 app switches: $(diffload "$a" "$b")"

# ---- work done while a blocked app keeps trying to connect
open_screen >/dev/null; sleep 3; adb shell input tap $BLOCK; sleep 3
adb shell input keyevent KEYCODE_HOME; sleep 5
adb shell dumpsys activity services $APP | grep -q BoostVpnService && say "blocking is on"
a=$(load); sleep 20; b=$(load)
say "blocking on, 20 s quiet: $(diffload "$a" "$b")"
a=$(load)
adb shell "for i in 1 2 3 4 5 6 7 8 9 10; do su 2000 ping -q -i 0.2 -c 100 -W 1 1.2.3.4 >/dev/null 2>&1 & done; wait"
b=$(load)
say "blocking on, 1000 blocked packets in 20 s: $(diffload "$a" "$b")"
say "background part while blocking: $(pss), threads $(threads)"
adb shell su 2000 ping -c 1 -W 2 8.8.8.8 | tail -2
