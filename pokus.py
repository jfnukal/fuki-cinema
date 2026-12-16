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

def vybrane():
    for q in prvky():
        if q['f']: return q['vse']
def seznam(n):
    """projde nabidku sipkou dolu a vypise vsechny polozky"""
    time.sleep(1.5); v=[]
    for i in range(45):
        t=vybrane()
        if t is None or (v and t==v[-1]): break
        v.append(t); klavesa(DOLU,t=.25)
    print(f'## NABIDKA {n}'); [print('    ',x[:150]) for x in v]; return v
def jdi(*c):
    """otevre nabidku od zacatku podle nazvu polozek"""
    sh('am start -n com.spocky.projengmenu/.ui.home.MainActivity'); time.sleep(2)
    klavesa(NAHORU,6,.3); klavesa(OK); time.sleep(2)
    for x in c:
        for i in range(45):
            t=vybrane() or ''
            if re.search(x,t,re.I): klavesa(OK); time.sleep(1.5); break
            klavesa(DOLU,t=.25)
        else: print('NENASEL',x,c); return False
    return True
if __name__=='__main__':
    jdi('^Projectivy settings'); seznam('Projectivy settings')
    jdi('^Projectivy settings','^Appearance'); v=seznam('Appearance'); snimek('a')
    for x in v:
        k=x.split(' | ')[0]
        if re.search('card|wallp|status|clock|theme|font|categ|color|backgr|launcher',k,re.I):
            jdi('^Projectivy settings','^Appearance','^'+re.escape(k)); seznam('Appearance > '+k); snimek('b-'+re.sub('[^A-Za-z]','',k))
