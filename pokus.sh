set -x
mkdir -p ven
U=$(curl -s "https://api.github.com/repos/spocky/miproja1/releases?per_page=10" | grep -oE 'https://[^"]+\.apk' | grep -E '/4\.7' | head -1)
echo "URL $U"; curl -sL -o p.apk "$U"; ls -l p.apk
adb install -r -g p.apk; adb install -r -g aplikace/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n cz.fuki.kino/.Obrazovka; sleep 8; adb exec-out screencap -p > ven/0-fuki.png
adb shell monkey -p com.spocky.projengmenu -c android.intent.category.LAUNCHER 1; adb shell monkey -p com.spocky.projengmenu -c android.intent.category.LEANBACK_LAUNCHER 1
sleep 25; adb exec-out screencap -p > ven/1.png; adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml ven/1.xml
adb shell dumpsys activity activities | grep -i mFocused
adb logcat -d -v time > ven/log.txt; true
