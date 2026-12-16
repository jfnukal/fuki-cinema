import subprocess,json,re,time
exec(open('pokus.py').read().split("if __name__")[0])
D='/sdcard/Android/data/cz.fuki.kino/files/videa'
UUID=re.search(r'name="uuid"[^>]*>([^<]+)',open('aplikace/app/src/main/res/values/hodnoty.xml').read())[1]
def video(n,barva,jm):
    subprocess.run(['ffmpeg','-v','error','-y','-f','lavfi','-i',f'color=c={barva}:s=1280x720:r=24:d=20','-vf',f"drawtext=text='{n}':fontsize=120:fontcolor=white:x=(w-tw)/2+60*sin(t):y=200",'-c:v','libx264','-profile:v','main','-pix_fmt','yuv420p',jm],check=True)
    sh(f'mkdir -p {D}'); subprocess.run(['adb','push',jm,f'{D}/{jm}'],capture_output=True)
def stav(*f): open('stav.json','w').write(json.dumps(dict(hraje=list(f),predchozi=[]))); subprocess.run(['adb','push','stav.json',f'{D}/stav.json'],capture_output=True)
def plocha(): sh('am start -n com.spocky.projengmenu/.ui.home.MainActivity')
def log(): print('## LOG'); [print('    ',l[:190]) for l in sh('logcat -d -v time').splitlines()[-4000:] if re.search(r'fuki|wallpaper|ExoPlayer|PlaybackEx',l,re.I)][-0:]
video('VIDEO JEDNA','darkred','Zkouska.1.mp4'); video('VIDEO DVE','darkgreen','Zkouska.2.mp4')
if jdi('^Projectivy settings','^Appearance','^Wallpaper','^Launcher wallpaper'):
    seznam('Launcher wallpaper'); jdi('^Projectivy settings','^Appearance','^Wallpaper','^Launcher wallpaper','Fuki Kino'); snimek('c1-vyber')
    for q in prvky():
        if q['t']: print('     ',q['t'][:100])
jdi('^Projectivy settings','^Appearance','^Wallpaper'); seznam('Wallpaper po vyberu')
plocha(); time.sleep(6); snimek('c2-bez-videa')
P='tv.projectivy.plugin'
def ohlas(): print('    ',sh(f'am broadcast -a {P}.action.WALLPAPER_PROVIDER_UPDATED --es {P}.extra.PROVIDER_ID {UUID} --ei {P}.extra.UPDATE_REASON 2 com.spocky.projengmenu').strip()[-90:])
stav('Zkouska.1.mp4'); ohlas(); time.sleep(10); snimek('c3-video1')
stav('Zkouska.2.mp4'); ohlas(); time.sleep(10); snimek('c4-video2')
log()
jdi('^Projectivy settings','^Manage settings'); seznam('Manage settings')
jdi('^Projectivy settings','^Manage settings','^Export'); time.sleep(3); vypis('export'); snimek('d-export')
jdi('^Projectivy settings','^Appearance','^Wallpaper','^Video wallpaper'); seznam('Video wallpaper')
jdi('^Edit categories'); seznam('Edit categories')
