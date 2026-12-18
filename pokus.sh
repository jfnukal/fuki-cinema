mkdir -p ven vid
ffmpeg -loglevel error -f lavfi -i testsrc2=size=1280x720:rate=25 -t 5 -c:v libx264 -pix_fmt yuv420p -y vid/More.mp4
ffmpeg -loglevel error -f lavfi -i smptehdbars=size=1280x720:rate=25 -t 5 -c:v libx264 -pix_fmt yuv420p -y vid/Kinosal.mp4
ffmpeg -loglevel error -f lavfi -i mandelbrot=size=1280x720:rate=25 -t 5 -c:v libx264 -pix_fmt yuv420p -y vid/Dest.mp4
ffmpeg -loglevel error -f lavfi -i rgbtestsrc=size=1280x720:rate=25 -t 5 -c:v libx264 -pix_fmt yuv420p -y vid/Zima.mp4
ffmpeg -loglevel error -f lavfi -i yuvtestsrc=size=1280x720:rate=25 -t 5 -c:v libx264 -pix_fmt yuv420p -y vid/Tunel.mp4
ffmpeg -loglevel error -f lavfi -i pal75bars=size=1280x720:rate=25 -t 5 -c:v libx264 -pix_fmt yuv420p -y vid/Vesmir.mp4
adb shell mkdir -p /data/local/tmp/fuki-videa
for f in vid/*.mp4; do adb push "$f" /data/local/tmp/fuki-videa/; done
adb shell chmod -R a+rX /data/local/tmp/fuki-videa
adb install -r aplikace/app/build/outputs/apk/debug/app-debug.apk
adb install -r aplikace/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w -e class 'cz.fuki.kino.PlochaTest#sedesatVideiNedrziVsechnySnimky,cz.fuki.kino.PlochaTest#mimoNastaveniSeSnimkyNectou,cz.fuki.kino.PlochaTest#snimekPatriPresneTomuVideu,cz.fuki.kino.PlochaTest#vymenaVideaBehemCteniHoZPlochyNevyradi,cz.fuki.kino.PlochaTest#poPosunuZustaneVyberNaVideuIKdyzSeSeznamZmenil,cz.fuki.kino.PlochaTest#snimkyDoMrizkyVidei,cz.fuki.kino.PlochaTest#mrizkaVideiAPoradi,cz.fuki.kino.PlochaTest#spravaVideiVNastaveni' cz.fuki.kino.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tee ven/vysledek.txt
for f in $(adb shell run-as cz.fuki.kino ls files/snimky | tr -d '\r'); do adb exec-out run-as cz.fuki.kino cat "files/snimky/$f" > "ven/$f"; done
{ adb shell ls -la /data/local/tmp/fuki-videa; adb shell run-as cz.fuki.kino ls -la files/videa; adb logcat -d -v brief | grep -i "FukiKino\|MetadataRetriever\|StagefrightMetadata\|OMX\|ACodec" | tail -40; } > ven/diag.txt 2>&1
ls -la ven
