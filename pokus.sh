curl -sL -o p.apk https://github.com/spocky/miproja1/releases/download/4.74/ProjectivyLauncher-4.74-c101-xda-release.apk
adb install -r -g p.apk; adb install -r -g aplikace/app/build/outputs/apk/debug/app-debug.apk
python3 pokus4.py
