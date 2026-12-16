exec(open('pokus.py').read().split("if __name__")[0])
import zipfile,os
PS='^Projectivy settings'; A='^Appearance'
def vyber(*c):
    for x in c:
        for i in range(30):
            if re.search(x,vybrane() or '',re.I): klavesa(OK); time.sleep(1.5); break
            klavesa(DOLU,t=.25)
        else: print('NENASEL',x); return False
    return True
def kat(k,*c): return jdi('^Edit categories',k) and vyber(*c)
if kat('^Favorites'): seznam('oblibene'); snimek('obl')
if kat('^Favorites','^Advanced'): seznam('oblibene-pokrocile'); snimek('obl-pokr')
if kat('^Favorites','^Advanced','^(Background|Dock|Color)'): vypis('obl-barva'); snimek('obl-barva')
# zmena: pozadi karet pruhledne by slo az v dalsim kroku; ted jen export
if jdi(PS,'^Manage settings','^Export','^Save locally'):
    time.sleep(3); vypis('po exportu'); snimek('po-exportu')
    print('## SOUBORY'); print('     '+sh('find /sdcard -name "*.pl*"').replace('\n','\n     '))
    s=sh('find /sdcard -name "*.plbackup"').split()
    if s:
        sh(f'echo'); subprocess.run(['adb','pull',s[0],'e.plbackup'])
        print('## VELIKOST'); print('     ',os.path.getsize('e.plbackup'),open('e.plbackup','rb').read(24).hex())
        with zipfile.ZipFile('fuki.pltheme','w') as z: z.write('e.plbackup','appearance.plbackup'); z.write('tema/manifest','manifest')
        subprocess.run(['adb','push','fuki.pltheme','/sdcard/Download/fuki.pltheme'])
        print(sh('am start -a android.intent.action.VIEW -d file:///sdcard/Download/fuki.pltheme -t application/octet-stream -n com.spocky.projengmenu/.ui.launcherActivities.ImportThemeActivity'))
        time.sleep(4); vypis('import tematu'); snimek('import-tematu')
