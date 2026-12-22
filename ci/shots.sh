APP=io.github.josephgyimah.gameboost
adb shell wm size 1080x2400; adb shell wm density 480; sleep 4
adb install -r app/build/outputs/apk/release/app-release.apk; adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
adb shell settings put secure enabled_accessibility_services $APP/$APP.BoostAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3
adb shell am start -W -n $APP/.MainActivity; sleep 9; adb exec-out screencap -p > main.png
adb shell uiautomator dump /sdcard/u.xml; xy=$(adb shell cat /sdcard/u.xml | tr '>' '\n' | grep 'text="?"' | grep -oE '\[[0-9]+,[0-9]+\]' | tr -d '[]' | tr ',\n' '  ' | awk '{print ($1+$3)/2, ($2+$4)/2}')
adb shell input tap $xy; sleep 2; adb exec-out screencap -p > help.png
adb shell wm size reset; adb shell wm density reset; adb uninstall $APP; sleep 3
python3 -c "import PIL" || pip install -q pillow
python3 -c "
from PIL import Image
for n in ('main','help'): Image.open(n+'.png').convert('RGB').resize((540,1200)).quantize(64).save(n+'.png')"
