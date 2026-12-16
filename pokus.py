from pokuslib import *
import subprocess
UVOD=lambda: 'nboarding' in sh('dumpsys activity activities | grep mFocusedActivity')
def uvod():
    sh('monkey -p com.spocky.projengmenu -c android.intent.category.LEANBACK_LAUNCHER 1'); time.sleep(12)
    for i in range(20):
        if not UVOD(): break
        t=' '.join(q['t'] for q in prvky())
        klik('^(no|later|skip|deny|finish|start|get started|done)\\b' if '?' in t else '^(finish|done|start|get started|let.s go|next|continue|ok)\\b') or klavesa(OK)
        time.sleep(1.5)
    time.sleep(6)
uvod()
vypis('plocha'); snimek('2-plocha')
print('##', sh('dumpsys package com.spocky.projengmenu | grep -iE "Activity|Settings" | sort -u | head -60'))
sh('input keyevent --longpress 23'); time.sleep(2); vypis('podrzet-ok'); snimek('3-podrzet'); klavesa(ZPET)
klavesa(NAHORU,4); vypis('nahore'); snimek('4-nahore')
klavesa(OK); time.sleep(3); vypis('nahore-ok'); snimek('5-nahore-ok')
klavesa(MENU); time.sleep(2); vypis('menu'); snimek('6-menu')
