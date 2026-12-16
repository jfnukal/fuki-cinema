A=aplikace/app/build/outputs/apk
adb push videa /sdcard/fuki-videa >/dev/null; adb shell ls -la /sdcard/fuki-videa
adb install -r -g $A/debug/app-debug.apk; adb install -r -g $A/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w -e class cz.fuki.kino.PlochaTest cz.fuki.kino.test/androidx.test.runner.AndroidJUnitRunner | sed 's/^/## /'
adb logcat -d | grep -E "AndroidRuntime|FukiKino|MediaPlayer|Choreographer" | tail -40 | sed 's/^/     /'
rm -rf s; adb pull /sdcard/fuki-snimky s >/dev/null; python3 -c "
import glob,subprocess,base64
for f in sorted(glob.glob('s/**/*.png',recursive=True)):
    subprocess.run(['ffmpeg','-v','error','-y','-i',f,'-vf','scale=1280:-1','-q:v','5','s.jpg']);b=base64.b64encode(open('s.jpg','rb').read()).decode()
    for i in range(0,len(b),3000): print(f'@@{f.split(\"/\")[-1][:-4]}@{b[i:i+3000]}')"
