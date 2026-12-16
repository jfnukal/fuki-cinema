import subprocess,re,time,base64,xml.etree.ElementTree as ET
def sh(c): return subprocess.run(['adb','shell',c],capture_output=True,text=True).stdout
def snimek(n,w=960):
    r=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    open('s.png','wb').write(r)
    j=subprocess.run(['ffmpeg','-v','error','-y','-i','s.png','-vf',f'scale={w}:-1','-q:v','6','s.jpg'],capture_output=True)
    b=base64.b64encode(open('s.jpg','rb').read()).decode()
    for i in range(0,len(b),3000): print(f'@@{n}@{b[i:i+3000]}')
def prvky():
    sh('uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
    try: r=ET.fromstring(x[x.index('<?xml'):])
    except Exception as e: print('DUMP CHYBA',e,x[:100]); return []
    v=[]
    for n in r.iter('node'):
        a=n.attrib; b=list(map(int,re.findall(r'-?\d+',a['bounds'])))
        # popisek klikatelneho predka = texty uvnitr
        t=' | '.join(filter(None,[q.attrib.get('text') or q.attrib.get('content-desc') for q in n.iter('node')]))
        v.append(dict(t=a.get('text') or a.get('content-desc') or '',vse=t,id=a['resource-id'].split('/')[-1],b=b,f=a['focused']=='true',fo=a['focusable']=='true',c=a['clickable']=='true'))
    return v
def vypis(n):
    p=prvky(); print(f'## {n}:', sh('dumpsys activity activities | grep mFocusedActivity').strip()[-90:])
    for q in p:
        if q['t'] or q['f']: print('   ',('*' if q['f'] else ' '),q['t'][:110] if q['t'] else '['+q['vse'][:110]+']',q['id'],q['b'])
    return p
def klavesa(k,n=1,t=.6):
    for _ in range(n): sh(f'input keyevent {k}'); time.sleep(t)
def klik(vzor,ceka=2):
    for q in prvky():
        if re.search(vzor,q['t'],re.I):
            b=q['b']; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(ceka); print('KLIK',q['t'][:60]); return True
    print('NENASEL',vzor); return False
NAHORU,DOLU,VLEVO,VPRAVO,OK,ZPET,DOMU,MENU=19,20,21,22,23,4,3,82
