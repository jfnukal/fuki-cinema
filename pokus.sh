A=aplikace/app/build/outputs/apk
adb install -r -g $A/debug/app-debug.apk; adb install -r -g $A/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
timeout 240 adb shell am instrument -w -r -e class cz.fuki.kino.PlochaTest cz.fuki.kino.test/androidx.test.runner.AndroidJUnitRunner | grep -E "test=|CODE|stack|Error|Exception|at cz|OK|Fail" | sed 's/^/## /'
echo "## konec ${PIPESTATUS[0]}"
adb root; sleep 3; P=$(adb shell ps | grep 'cz.fuki.kino$' | awk '{print $2}' | head -1); echo "## pid $P"; adb shell "kill -3 $P"; sleep 4
adb shell cat /data/anr/traces.txt | grep -vE "^  (at (java.lang.Daemons|dalvik)|native)" | head -260 | sed 's/^/## /'
adb logcat -d | grep -E "FATAL|AndroidRuntime|FukiKino|ActivityManager: (Proc|Kill|Force)|TestRunner" | tail -70 | sed 's/^/## /'
