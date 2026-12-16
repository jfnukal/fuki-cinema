exec(open('pokus.py').read().split("if __name__")[0])
PS='^Projectivy settings'; A='^Appearance'
def nab(jm,*c):
    if jdi(PS,*c): seznam(jm); snimek(jm.replace(' ','-'))
nab('Cards',A,'^Cards')
nab('Icon pack',A,'^Cards','^Icon pack')
nab('Wallpaper',A,'^Wallpaper')
nab('Update frequency',A,'^Wallpaper','^Update freq')
nab('Video wallpaper',A,'^Wallpaper','^Video wallpaper')
nab('Appearance',A)
# karta na plose: podrzet OK
sh('am start -n com.spocky.projengmenu/.ui.home.MainActivity'); time.sleep(2); klavesa(DOLU,1); snimek('karta0')
sh('input keyevent --longpress 23'); time.sleep(2); seznam('podrzena karta'); snimek('karta1')
for x in ('icon','customi','edit','appearance'):
    sh('am start -n com.spocky.projengmenu/.ui.home.MainActivity'); time.sleep(1.5)
    sh('input keyevent --longpress 23'); time.sleep(2)
    for i in range(20):
        if re.search(x,vybrane() or '',re.I): klavesa(OK); time.sleep(2); seznam('karta > '+x); snimek('karta-'+x); break
        klavesa(DOLU,t=.25)
