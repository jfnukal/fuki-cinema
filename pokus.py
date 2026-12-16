from pokuslib import *
sh('am start -n cz.fuki.kino/.Obrazovka'); time.sleep(8); vypis('fuki'); snimek('0-fuki')
sh('monkey -p com.spocky.projengmenu -c android.intent.category.LEANBACK_LAUNCHER 1'); time.sleep(15)
for i in range(12):
    p=vypis(f'uvod{i}'); snimek(f'1-uvod{i}')
    if 'Onboarding' not in sh('dumpsys activity activities | grep mFocusedActivity'): break
    if not any(klik(v) for v in (r'^(skip|finish|done|start|get started)',r'^(next|continue|accept|agree|ok)\b')): klavesa(OK); time.sleep(2)
time.sleep(5); vypis('plocha'); snimek('2-plocha')
klavesa(NAHORU,3); vypis('nahore'); snimek('3-nahore')
