V=/sdcard/Android/data/cz.fuki.kino/files/videa
adb install -r -g aplikace/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n cz.fuki.kino/.Obrazovka; sleep 40
# na nic se neklika, stahnout si to musi sama
adb shell ls -l $V; adb shell cat $V/stav.json; echo
F=$(adb shell ls $V | tr -d '\r' | grep mp4); adb pull "$V/$F" v.mp4; echo "OTISK $(sha256sum v.mp4)"
adb shell am start -n cz.fuki.kino/.Obrazovka; adb shell input keyevent 23; sleep 8
adb exec-out screencap -p > s.png; ffmpeg -v error -y -i s.png -vf scale=960:-1 -q:v 5 s.jpg
base64 -w3000 s.jpg | sed 's/^/@@obr@/'
