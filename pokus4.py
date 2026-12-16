exec(open('pokus.py').read().split("if __name__")[0])
PS='^Projectivy settings'; A='^Appearance'
if jdi(PS,A,'^Cards','^Icon pack'): seznam('Icon pack'); snimek('a-sada')
jdi(PS,A,'^Cards','^Icon pack','Fuki'); time.sleep(2); vypis('po vyberu sady'); snimek('b-po-vyberu')
def stisk(): # dlouhy stisk prstem na vybranou kartu
    for q in prvky():
        if q['f']:
            b=q['b']; x,y=(b[0]+b[2])//2,(b[1]+b[3])//2; sh(f'input swipe {x} {y} {x} {y} 1500'); time.sleep(2); return
def domu():
    sh('am start -n com.spocky.projengmenu/.ui.home.MainActivity'); time.sleep(2.5); klavesa(NAHORU,3,.4); klavesa(DOLU,1)
domu(); snimek('c0'); stisk(); v=seznam('podrzena karta'); snimek('c1-karta')
for x in v:
    if re.search('icon|custom|edit|appear',x,re.I):
        k=x.split(' | ')[0]; domu(); stisk()
        for i in range(20):
            if (vybrane() or '').startswith(k): break
            klavesa(DOLU,t=.25)
        klavesa(OK); time.sleep(2.5); w=seznam('karta > '+k); snimek('d-'+re.sub('[^A-Za-z]','',k))
        for y in w:
            if 'Fuki' in y or re.search('icon pack',y,re.I): print('     NASEL CESTU',k,'>',y)
# samotny vyber listku
sh('am start -a org.adw.launcher.icons.ACTION_PICK_ICON -p cz.fuki.kino -n cz.fuki.kino/.VyberListku'); time.sleep(3); klavesa(VPRAVO,2); snimek('e-vyber'); klavesa(OK); time.sleep(2)
print('##',sh('logcat -d | grep -iE "FATAL|AndroidRuntime" | tail -5'))
