A=aplikace/app/build/outputs/apk
adb install -r -g $A/debug/app-debug.apk; adb install -r -g $A/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
for k in 1 2 3 4 5 6 7 8; do timeout 60 adb shell am instrument -w -r -e class cz.fuki.kino.PlochaTest#obrazovkyJdouOtevrit,cz.fuki.kino.PlochaTest#nastaveniZTelefonu,cz.fuki.kino.PlochaTest#poSitiJdeJenZasifrovanyObsah,cz.fuki.kino.PlochaTest#domuVypneNastaveniHned cz.fuki.kino.test/androidx.test.runner.AndroidJUnitRunner > v.txt; R=$?; echo "## kolo $k konec $R $(grep -E '^OK|^Time|Failures' v.txt | tr -d '\r' | tr '\n' ' ')"; grep -E "Error|Exception|at cz" v.txt | head -8 | sed 's/^/## /'; [ $R = 0 ] || { grep test= v.txt | tail -1 | sed 's/^/## /'; break; }; done; [ $R = 0 ] && exit 0
adb root; sleep 3; P=$(adb shell ps | grep 'cz.fuki.kino$' | awk '{print $2}' | head -1); echo "## pid $P"; adb shell "kill -3 $P"; sleep 4
adb shell cat /data/anr/traces.txt | grep -vE "^  (at (java.lang.Daemons|dalvik)|native)" | head -260 | sed 's/^/## /'
adb logcat -d | grep -E "FATAL|AndroidRuntime|FukiKino|ActivityManager: (Proc|Kill|Force)|TestRunner" | tail -70 | sed 's/^/## /'
