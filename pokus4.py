exec(open('pokus.py').read().split("if __name__")[0])
PS='^Projectivy settings'; A='^Appearance'
v=[]
if jdi(PS): v=seznam('Projectivy settings'); snimek('ps')
def nab(jm,*c):
    if jdi(*c): x=seznam(jm); snimek(jm.replace(' ','-').replace('>','')); return x
    return []
def zkus(cesty,jm):
    for c in cesty:
        if jdi(*c): x=seznam(jm); snimek(jm); return c
M=zkus([(PS,'^Manage settings'),(PS,'^General','^Manage settings')],'sprava')
print('## CESTA',M)
if M:
    if jdi(*M,'^Export'): vypis('export'); seznam('export'); snimek('export')
    nab('import',*M,'^Import')
nab('karty-velikost',PS,A,'^Cards')
# nastaveni kategorie TV Apps
def kat(*c):
    if not jdi('^Edit categories','^TV Apps'): return False
    for x in c:
        for i in range(30):
            if re.search(x,vybrane() or '',re.I): klavesa(OK); time.sleep(1.5); break
            klavesa(DOLU,t=.25)
        else: print('NENASEL',x); return False
    return True
if kat(): seznam('kat'); snimek('kat')
if kat('^Advanced'): v=seznam('kat-pokrocile'); snimek('kat-pokrocile')
if kat('^Advanced','(Background|Dock).*'): vypis('kat-barva'); snimek('kat-barva')
nab('tapeta',PS,A,'^Wallpaper')
nab('temata',PS,A,'^Themes')
