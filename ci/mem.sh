APP=io.github.josephgyimah.gameboost
adb install -r -t app/build/outputs/apk/debug/app-debug.apk; adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class $APP.MemTest $APP.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d | grep STAGE
