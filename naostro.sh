V=/sdcard/Android/data/cz.fuki.kino/files/videa
adb install -r -g aplikace/app/build/outputs/apk/debug/app-debug.apk
adb shell ping -c1 -W3 api.github.com | head -1
adb shell am start -n cz.fuki.kino/.Obrazovka
# na nic se neklika, stahnout si to musi sama
for i in $(seq 20); do sleep 5; F=$(adb shell ls $V 2>/dev/null | tr -d '\r' | grep 'mp4$'); [ -n "$F" ] && break; done
echo "PO $((i*5)) s: $F"; adb shell cat $V/stav.json; echo
[ -n "$F" ] && adb pull "$V/$F" v.mp4 >/dev/null && echo "OTISK $(sha256sum v.mp4)"
adb shell input keyevent 23; sleep 10
adb exec-out screencap -p > s.png; ffmpeg -v error -y -i s.png -vf scale=960:-1 -q:v 5 s.jpg
base64 -w3000 s.jpg | sed 's/^/@@obr@/'
