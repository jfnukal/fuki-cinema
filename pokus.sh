mkdir -p ven
git fetch -q --depth 1 origin main && git worktree add -q /tmp/stara FETCH_HEAD
for d in "$PWD" /tmp/stara; do sed -i 's/val o = na { h.rozdil() }; assertTrue.*/val o = na { h.rozdil() }; android.util.Log.w("FukiKino", "ROZDIL $o"); android.util.Log.w("FukiKino", "ROZDIL \${na { h.rozdil() }}")/' $d/aplikace/app/src/androidTest/java/cz/fuki/kino/PlochaTest.kt; grep -c ROZDIL $d/aplikace/app/src/androidTest/java/cz/fuki/kino/PlochaTest.kt; gradle -p $d/aplikace assembleDebug assembleDebugAndroidTest --console=plain -q; done
B=cz.fuki.kino.test/androidx.test.runner.AndroidJUnitRunner
for kolo in 1 2 3; do for d in /tmp/stara "$PWD"; do
adb uninstall cz.fuki.kino >/dev/null; adb uninstall cz.fuki.kino.test >/dev/null
adb install -r $d/aplikace/app/build/outputs/apk/debug/app-debug.apk >/dev/null; adb install -r $d/aplikace/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null
for i in 1 2 3 4; do adb logcat -c; timeout 90 adb shell am instrument -w -e class cz.fuki.kino.PlochaTest#opakovaniSeNezasekne $B > /tmp/v.txt 2>&1; echo "$([ $d = /tmp/stara ] && echo vydana || echo nova) $(grep -cE '^OK' /tmp/v.txt) $(adb logcat -d -v raw FukiKino:W '*:S' | grep -E 'ROZDIL|smycka' | tr '\n' ' ')" | tee -a ven/ab.txt; done; done; done
