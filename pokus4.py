exec(open('pokus.py').read().split("if __name__")[0])
PS='^Projectivy settings'; A='^Appearance'
def nab(jm,*c):
    if jdi(PS,*c): v=seznam(jm); snimek(jm.replace(' ','-').replace('>','')); return v
    return []
nab('karty-barva',A,'^Cards','^Background color')
nab('karty-vybrana',A,'^Cards','^Focused card')
nab('kategorie',A,'^Categories')
nab('stavova-lista',A,'^Status Bar')
if jdi(PS,A,'^Status Bar','^Clock'): seznam('hodiny'); snimek('hodiny')
nab('pismo',A,'^Font')
if jdi('^Edit categories'): vypis('edit'); v=seznam('edit kategorii'); snimek('edit')
def dlouze():
    for q in prvky():
        if q['f']:
            b=q['b']; x,y=(b[0]+b[2])//2,(b[1]+b[3])//2; sh(f'input swipe {x} {y} {x} {y} 1500'); time.sleep(2); return
if jdi('^Edit categories'):
    klavesa(OK); time.sleep(2); seznam('kategorie nastaveni'); snimek('kat-ok')
