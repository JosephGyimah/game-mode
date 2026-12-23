APP=io.github.josephgyimah.gameboost
adb root; sleep 3; adb wait-for-device
adb shell wm size 1080x2400; adb shell wm density 480; sleep 4
for f in dummy/build/outputs/apk/*/debug/*.apk; do adb install -r $f >/dev/null; done
adb install -r app/build/outputs/apk/release/app-release.apk; adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
adb shell settings put secure enabled_accessibility_services $APP/$APP.BoostAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3
O=$(adb shell stat -c %u /data/data/$APP | tr -d '\r')
# same kind of choices as on the phone: two games with Net, one system app ticked by hand
adb shell am force-stop $APP; adb shell mkdir -p /data/data/$APP/shared_prefs
echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><set name=\"allowed\"><string>$APP.dummy.d3</string><string>$APP.dummy.d6</string></set><set name=\"closeSystem\"><string>com.google.android.deskclock</string></set></map>" > boost.xml
adb push boost.xml /data/data/$APP/shared_prefs/boost.xml; adb shell chown -R $O:$O /data/data/$APP/shared_prefs; adb shell restorecon -R /data/data/$APP
adb shell am start -W -n $APP/.MainActivity; sleep 9; adb exec-out screencap -p > main.png
xy() { adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb shell cat /sdcard/u.xml | tr '>' '\n' | grep "$1" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]' | tr -d '[]' | tr ',\n' '  ' | awk '{print ($1+$3)/2, ($2+$4)/2}'; }
adb shell input tap $(xy 'desc="Filter apps"'); sleep 2; adb exec-out screencap -p > menu.png
adb shell input tap $(xy 'text="Modified"'); sleep 2; adb exec-out screencap -p > modified.png
adb shell wm size reset; adb shell wm density reset; adb uninstall $APP; sleep 3
python3 -c "import PIL" || pip install -q pillow
python3 -c "
from PIL import Image
for n in ('main','menu','modified'): Image.open(n+'.png').convert('RGB').resize((450,1000)).quantize(64).save(n+'.png')"
