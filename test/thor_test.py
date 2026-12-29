"""Runs DEM//OS on an emulator set up like an AYN Thor: 1920x1080 on top and 1240x1080 below."""
import json, os, re, subprocess, sys, time

PKG = 'com.hingehome.launcher'
OUT = 'results'
os.makedirs(OUT, exist_ok=True)
results = []


def adb(*a, t=60):
    try:
        return subprocess.run(['adb', *a], capture_output=True, text=True, timeout=t, errors='replace').stdout
    except subprocess.TimeoutExpired:
        return ''


def sh(c, t=60):
    return adb('shell', c, t=t)


def check(name, ok, more=''):
    results.append((name, bool(ok)))
    print(('ok   ' if ok else 'FAIL ') + name + (f'   [{more}]' if more else ''), flush=True)


shots = []


def shot(n):
    shots.append(n)
    with open(f'{OUT}/{n}.png', 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout)


def black(n):
    """How much of the far side of the top screen is pure black, which means it was never drawn."""
    from PIL import Image
    im = Image.open(f'{OUT}/{n}.png').convert('L')
    w, h = im.size
    px = im.crop((int(w * .68), int(h * .2), int(w * .97), int(h * .85))).resize((60, 40)).tobytes()
    return sum(v < 6 for v in px), len(px)


def whole(n):
    b, of = black(n)
    for _ in range(4):                     # a cut-off screen is put right within seconds, more on a slow emulator
        if b < of * .2:
            break
        time.sleep(4)
        shot(n); shots.pop()
        b, of = black(n)
    # an all-black style with nothing picked is meant to be black
    dark = b >= of * .2 and str(ev("dem.s.t==='OLED'||dem.s.tl==='wall'&&parseInt(dem.s.c.bg.slice(1),16)<0x101010")) in ('True', 'true')
    check(f'top screen is drawn edge to edge ({n})', b < of * .2 or dark, f'{b} of {of} black')


def log():
    return adb('logcat', '-d', '-v', 'raw', '-s', 'DEMOS:*')


def states():
    out = []
    for l in log().splitlines():
        m = re.search(r'bot: state (\{.*\})', l)
        if m:
            try:
                out.append(json.loads(m[1]))
            except ValueError:
                pass
    return out


def deaths(why):
    """Android's own notes on why the app ever stopped."""
    print('DEATHS', why)
    t = sh(f'dumpsys activity exit-info {PKG}')
    for l in t.splitlines():
        if re.search(r'timestamp=|reason=|description=|process=', l):
            print('  ', l.strip()[:300])
    print(sh('logcat -d -b events | grep -E "am_(crash|anr|kill|proc_died|proc_start|low_memory|wtf|home)|wm_(home|crash)" | grep -iE "hinge|webview|low_mem" | tail -25')[:4000])
    print(sh('logcat -d -b crash | tail -60')[:5000])
    print(sh('logcat -d -b system -b main | grep -iE "preferred activit|ANR in|Reason:|F DEBUG|Watchdog|lowmemorykiller|EGL_|eglSwap|hinge.*(died|crash|kill)" | tail -30')[:5000], flush=True)


def state():
    s = states()
    return s[-1] if s else {}


def resumed():
    """What is in front on each screen."""
    d, cur = {}, None
    for l in sh('am stack list').splitlines():
        m = re.search(r'displayId=(\d+)', l)
        if m:
            cur = int(m[1])
        m = re.search(r'visible=true.*topActivity=ComponentInfo\{(\S+?)\}', l)
        if m and cur is not None and cur not in d:
            d[cur] = m[1]
    return d


def until(f, t=30, step=.7):
    end = time.time() + t
    while time.time() < end:
        try:
            if f():
                return True
        except Exception:
            pass
        time.sleep(step)
    return False


def key(k, d=0, wait=1.2):
    sh(f'input -d {d} keyevent {k}')
    time.sleep(wait)


UP, DOWN, LEFT, RIGHT, HOME = 19, 20, 21, 22, 3
A, B, X, Y, L, R, START = 96, 97, 99, 100, 102, 103, 108

print(sh('getprop ro.build.version.release').strip(), sh("dumpsys package com.google.android.webview | grep versionName").strip())
adb('root')
time.sleep(4)
adb('wait-for-device')
sh('setprop log.tag.DEMOS VERBOSE')
sh('settings put secure immersive_mode_confirmations confirmed')
sh('wm size 1920x1080')
sh('wm density 367')
sh('settings put system screen_off_timeout 1800000')
sh('settings put global overlay_display_devices "1240x1080/420,should_show_system_decorations"')
time.sleep(4)
print(adb('install', '-r', '-g', 'app/build/outputs/apk/release/app-release.apk', t=180).strip())
print('home:', sh(f'cmd package set-home-activity {PKG}/.TopActivity').strip())
sh('cmd role add-role-holder android.app.role.HOME ' + PKG)
adb('logcat', '-c')
key(HOME)
ids = [int(x) for x in re.findall(r'mDisplayId=(\d+)', sh('dumpsys display'))]
second = max(ids) if ids else 0
print('screens', sorted(set(ids)))

r = until(lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, ''), 40)
check('menu is on both screens', r, str(resumed()))
check('both windows start', until(lambda: 'top: ready' in log() and 'bot: ready' in log(), 60))
until(lambda: state().get('sel') is not None, 60)
for _ in range(12):                         # the first start after installing: wait for Android itself to calm down
    time.sleep(5)
    if float(sh('cat /proc/loadavg').split()[0] or 9) < 6:
        break
time.sleep(8)
shot('01-start')
whole('01-start')

# ---- a first start: the white style, an empty home, and everything in All apps
import urllib.request
import websocket


def page(which='bot'):
    pid = sh('pidof ' + PKG).strip().split()[0]
    adb('forward', 'tcp:9222', f'localabstract:webview_devtools_remote_{pid}')
    for q in json.loads(urllib.request.urlopen('http://localhost:9222/json', timeout=20).read()):
        if 'screen=' + which in q['url']:
            return websocket.create_connection(q['webSocketDebuggerUrl'], suppress_origin=True, timeout=40)


def ev(js, which='bot'):
    try:
        w = page(which)
        w.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': js, 'returnByValue': True}}))
        while True:
            r = json.loads(w.recv())
            if r.get('id') == 1:
                w.close()
                r = r['result']
                return 'ERR ' + str(r['exceptionDetails'].get('exception', {}).get('description')) if 'exceptionDetails' in r else r['result'].get('value')
    except Exception as e:
        return 'ERR ' + repr(e)



check('first start: white style, empty home', ev("dem.s.t+' '+dem.s.st+' '+dem.slots.filter(Boolean).length") == 'White flat 0', str(ev("dem.s.t+' '+dem.s.st+' '+dem.slots.filter(Boolean).length")))
n = ev('dem.off.length')
check('every app is in All apps', isinstance(n, int) and n > 5, str(n))
ev("dem.AL.open(),1"); time.sleep(3); shot('20-all-apps')
ev("""(()=>{const b=[...document.querySelectorAll('.al')].find(b=>b.textContent==='Settings')||document.querySelectorAll('.al')[1],r=b.getBoundingClientRect(),o={bubbles:true,clientX:r.left+20,clientY:r.top+20,pointerId:1};b.dispatchEvent(new PointerEvent('pointerdown',o));setTimeout(()=>b.dispatchEvent(new PointerEvent('pointerup',o)),700)})()"""); time.sleep(2.5); shot('21-hold')
check('holding an app asks what to do', 'Put on home' in str(ev("document.getElementById('acts').innerText")), str(ev("document.getElementById('acts').innerText")).replace('\n', ', '))
ev("[...document.querySelectorAll('#acts button')].find(b=>b.textContent==='Put on home').click(),1"); time.sleep(1)
check('and puts it on home', ev('dem.slots.filter(Boolean).length') == 1, str(ev('dem.slots.filter(Boolean).map(t=>t.n).join()')))
key(B, second)
# a new app, and taking it off the Thor again
import glob
apk = sorted(glob.glob('test/standin/build/outputs/apk/*/debug/*.apk'))
if apk:
    was = set(sh('pm list packages').split())
    print(adb('install', '-r', '-g', apk[0], t=180).strip())
    new = [x.split(':')[1] for x in set(sh('pm list packages').split()) - was]
    app = "dem.off.find(t=>t.i&&t.i.startsWith('%s/'))" % (new or ['?'])[0]
    check('a new app goes to All apps, not on home', until(lambda: ev(f'!!({app})') is True, 20) and ev('dem.slots.filter(Boolean).length') == 1, str(new))
    ev(f"ThorN.uninstall({app}.i)")
    r = until(lambda: 'Uninstall' in sh('dumpsys activity activities | grep -E "ResumedActivity"'), 15)
    check('Uninstall brings up the question of Android itself', r, sh('dumpsys activity activities | grep -E "ResumedActivity"').strip()[:300])
    time.sleep(2); shot('22-uninstall')
    key(B, second); key(4); time.sleep(1)
    adb('uninstall', (new or ['?'])[0])
    check('and an app that is gone leaves All apps', until(lambda: ev(f'!!({app})') is False, 20))
check('storage is read', '"Thor"' in str(ev('ThorN.disk()')), str(ev('ThorN.disk()')))
ev("dem.allHome();dem.press('home');1"); time.sleep(4); shot('23-all-on-home'); whole('23-all-on-home')
key(HOME); time.sleep(2)
key(RIGHT); key(DOWN)
check('buttons on the top screen move the menu', until(lambda: state().get('sel', 0) > 0), str(state().get('sel')))
s0 = state().get('sel')
key(RIGHT, second)
check('buttons on the bottom screen move the menu', until(lambda: state().get('sel') != s0), str(state().get('sel')))
check('top screen follows', 'top shows' in log(), (re.findall(r'top shows (.*)', log()) or [''])[-1])
time.sleep(1.5)
shot('02-moved')
whole('02-moved')
key(START); time.sleep(1.5)
check('settings open', until(lambda: state().get('set') == 'home', 15), str(state().get('set')))
shot('03-settings')
key(RIGHT); key(A); time.sleep(2); shot('04-colors'); key(B); key(B)

# an app on top, with the menu still working below
key(A); time.sleep(1)
r = until(lambda: PKG not in resumed().get(0, PKG), 25)
check('app opens on the top screen', r, str(resumed()))
check('menu stays on the bottom screen', 'BottomActivity' in resumed().get(second, ''))
time.sleep(3)
shot('05-app-on-top')
s0 = state().get('sel')
sizes = sh('wm size -d %d' % second)
sh(f'input -d {second} tap 620 500'); time.sleep(1)
# a slow emulator hands the buttons over late while Google's sign-in opens on top. Pressing before that makes Android call the menu stuck
time.sleep(20)
key(RIGHT, second); key(DOWN, second)
check('bottom screen is not frozen while an app is on top', until(lambda: state().get('sel') != s0, 10), f"{s0} -> {state().get('sel')}")
# a second app, below
key(Y, second); key(A, second)
r = until(lambda: PKG not in resumed().get(second, PKG), 25)
check('second app opens on the bottom screen', r, str(resumed()))
time.sleep(2)
shot('06-two-apps')
key(HOME, second)
r = until(lambda: 'BottomActivity' in resumed().get(second, ''), 20)
check('Home brings the menu back to the bottom', r, str(resumed()))
r = until(lambda: 'TopActivity' in resumed().get(0, ''), 15)
check('and to the top', r, str(resumed()))
time.sleep(2)
shot('07-home')
whole('07-home')
check('menu knows both apps are closed', until(lambda: not any((state().get('run') or {'x': 1}).values()) or (key(LEFT, second) or False), 12), str(state().get('run')))

# an app below, and the apps to pick from on top
def top_grid():
    return ev("document.getElementById('top').classList.contains('tg')", 'top') is True


ev("(()=>{const i=dem.slots.findIndex(t=>t&&t.i);document.querySelectorAll('#cells .cell')[i].click();dem.slots[i].on='bot'})()"); time.sleep(1)
key(A, second)
r = until(lambda: PKG not in resumed().get(second, PKG), 25)
check('an app on the bottom puts the apps on the top screen', r and until(top_grid, 20), str(resumed()))
time.sleep(3); shot('26-apps-on-top'); whole('26-apps-on-top')
s0 = state().get('sel'); t0 = time.time()
key(RIGHT, 0, 0)
check('the buttons pick on the top one', until(lambda: state().get('sel') != s0, 10), f"{s0} -> {state().get('sel')}")
ev("(()=>{self.tN=0;const o=new MutationObserver(()=>{if(!self.tN)self.tN=performance.now()-self.t0});o.observe(document.getElementById('label'),{childList:true,characterData:true,subtree:true});self.t0=performance.now();ThorN.post('top',JSON.stringify({k:'press',p:'right'}));return 1})()", 'top')
until(lambda: (ev('self.tN', 'top') or 0) > 0, 8)
ms = ev('Math.round(self.tN)', 'top')
check('and it answers fast although its own window is covered', isinstance(ms, (int, float)) and 0 < ms < 700, f'{ms} ms')
key(START, 0); check('Start shows all apps there', until(lambda: 'Home' in str(ev("document.getElementById('tgh').textContent", 'top')), 10)); time.sleep(2); shot('27-all-on-top'); key(B, 0); time.sleep(1)
xy = ev("(()=>{const l=demT.TG.c,k=innerWidth/400*devicePixelRatio,c=l[13];return JSON.stringify([c[0]*k,c[1]*k])})()", 'top')      # clear of the corner where the emulator shows the other screen
try:
    x, y = json.loads(xy); sh(f'input -d 0 tap {int(x)} {int(y)}')
except Exception:
    print('   no place to touch', xy)
r = until(lambda: PKG not in resumed().get(0, PKG), 25)
check('a touch on the top screen opens an app there', r, str(resumed()) + ' ' + str(xy)); time.sleep(2); shot('28-both')
key(HOME); key(HOME, second)
r = until(lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, ''), 25)
check('Home gives both screens back', r and until(lambda: not top_grid(), 15), str(resumed())); time.sleep(2)

# every settings page, and picking several at once
odd = []
for k in ('home', 'look', 'color', 'every', 'wall', 'move', 'bars', 'icons', 'widgets', 'games', 'text', 'f1', 'f2', 'screens', 'fix', 'save', 'about', 'guide'):
    ev(f"dem.set.open('{k}'),1"); time.sleep(.6)
    x = str(ev("document.getElementById('set').innerText")) + str(ev("document.getElementById('tipn').textContent+document.getElementById('tiph').textContent", 'top'))
    odd += [k + ': ' + w for w in ('undefined', 'NaN', '[object', 'ERR') if w in x]
    if k in ('home', 'bars'):
        shot('34-' + k)
check('no settings page shows a broken word', not odd, odd)
ev("dem.set.close(),1"); time.sleep(1)
n = ev('dem.slots.filter(Boolean).length'); ev("dem.MS.start(),1"); time.sleep(1.5)
ev("[0,1,2].forEach(i=>document.querySelectorAll('#cells .cell')[dem.slots.map((t,j)=>t?j:-1).filter(j=>j>=0)[i]].click())"); time.sleep(1); shot('35-several')
ev("document.querySelector('#msb [data-k=off]').click()"); time.sleep(1.5)
check('three picked together leave home together', ev('dem.slots.filter(Boolean).length') == n - 3, f"{n} -> {ev('dem.slots.filter(Boolean).length')}")
ev("dem.set.undo(),1"); time.sleep(1); check('and undo brings them back', ev('dem.slots.filter(Boolean).length') == n)

# the preview in settings, and a top screen with only the wallpaper
ev("dem.set.open('bars'),1"); time.sleep(3); shot('36-preview')
x = ev("(()=>{const q=i=>document.querySelector(i).getBoundingClientRect(),a=q('#top'),b=q('#pvb'),c=q('#tin'),m=document.getElementById('mini'),d=m.getContext('2d').getImageData(0,0,m.width,m.height).data;const n=new Set();for(let i=0;i<d.length;i+=4096)n.add(d[i]+','+d[i+1]+','+d[i+2]);return JSON.stringify([c.width/a.width,b.width/a.width,b.right<=a.right+1,!!document.querySelector('#pvc #gear'),n.size])})()", 'top')
v = json.loads(x) if str(x).startswith('[') else [0]
check('settings shows both screens, small', len(v) == 5 and .5 < v[0] < .65 and .3 < v[1] < .45 and v[2] and v[3] and v[4] > 8, x)
ev("dem.set.fo(dem.set.rk().findIndex(r=>r[2]=='The top screen shows')),dem.press('left'),1"); time.sleep(2.5); shot('37-wallpaper-preview')
ev("dem.set.close(),1"); time.sleep(3); shot('38-only-wallpaper')
check('only the wallpaper on top', ev("[...document.querySelectorAll('#stat *,#label *,.hint')].filter(e=>e.getClientRects().length&&getComputedStyle(e).visibility!='hidden').length", 'top') == 0)
ev("dem.set.open('bars'),1"); time.sleep(1); ev("dem.set.fo(dem.set.rk().findIndex(r=>r[2]=='The top screen shows')),dem.press('right'),1"); time.sleep(1); ev("dem.set.close(),1"); time.sleep(2)
check('and the app is back on top', ev("!!document.querySelector('#label b').getClientRects().length", 'top') is True and ev('dem.s.big&&dem.s.np&&dem.s.tbg') is True)

# colors, tried on before they are kept, and shown on both screens
ev("dem.set.open('color'),1"); time.sleep(3); ev("document.querySelector('[data-n]').scrollIntoView(),1"); time.sleep(1); shot('40-palettes')
x = ev("(()=>{const l=[...document.querySelectorAll('.th[data-n] i')];return l.length+' '+l.filter(i=>i.style.backgroundImage.length>400&&i.getBoundingClientRect().width>20&&i.getBoundingClientRect().height>15).length})()")
check('the color sets are drawn', x == '40 40', x)
ev("document.querySelector('[data-n=\"1\"]').click(),1"); time.sleep(3); shot('41-candy-tried')
check('a color set shows on the top screen before it is kept', until(lambda: ev('dem.s.c.cur', 'top') == '#e6327d', 8), str(ev('dem.s.c.cur', 'top')))
x = ev("(()=>{const m=document.getElementById('mini'),d=m.getContext('2d').getImageData(0,0,m.width,m.height).data;let n=0;for(let i=0;i<d.length;i+=64)if(d[i]>240&&d[i+1]>205&&d[i+1]<250&&d[i+2]>225)n++;return n+' of '+(d.length>>6)+' slow '+!!Glass.slowPeek})()", 'top'); print('   pink in the small picture:', x)
check('and in the small picture of the bottom screen', str(x).split()[0].isdigit() and int(str(x).split()[0]) > 200, x)
ev("document.getElementById('tryx').click(),1"); time.sleep(2); check('put back', ev('dem.s.c.cur') == '#0fae8a' and until(lambda: ev('dem.s.c.cur', 'top') == '#0fae8a', 8), str(ev('dem.s.c.cur', 'top')))
ev("dem.set.open('f2'),1"); time.sleep(3); shot('42-fonts'); x = ev("dem.FONTS.filter(f=>!document.fonts.check('700 20px \"'+f+'\"')).join()"); check('every font loads', x == '', x)
# OLED: what is black is really off
ev("dem.set.open('look'),1"); time.sleep(1); ev("document.querySelector('[data-t=OLED]').click(),1"); time.sleep(3); shot('43-oled-tried'); ev("dem.set.keepIt(),1"); time.sleep(1); ev("dem.set.close(),1"); time.sleep(4); shot('44-oled'); b, of = black('44-oled')
for _ in range(4):                          # a slow machine may still be closing the settings
    if b > of * .97: break
    time.sleep(6); shot('44-oled'); b, of = black('44-oled')
if 1: check('OLED: the top screen is black but for the bar', b > of * .9, f'{b} of {of} black')
x = ev("(()=>{const G=demX.B,g=G.g,W=G.W,H=G.H,b=new Uint8Array(W*H*4);g.bindFramebuffer(g.FRAMEBUFFER,G.F[0].f);g.readPixels(0,0,W,H,g.RGBA,g.UNSIGNED_BYTE,b);g.bindFramebuffer(g.FRAMEBUFFER,null);let n=0;for(let i=0;i<b.length;i+=4)if(!b[i]&&!b[i+1]&&!b[i+2])n++;return Math.round(n/W/H*100)})()")
check('OLED: most of the bottom screen is switched off', isinstance(x, (int, float)) and x > 70, f'{x}% pure black')

# the picture of what you are on fills the top, and other layouts below
for st, tl, bl in (('Series', 'home', 'lib'), ('Showcase', 'show', 'mosaic'), ('Lineup', 'show', 'row'), ('Gallery', 'case', 'flow'), ('Records', 'case', 'flow'), ('Cinema', 'show', 'flow'), ('Cases', 'shelf', 'flow')):
    ev("dem.set.open('look'),1"); time.sleep(1); ev(f"document.querySelector('[data-t={st}]').click(),1"); time.sleep(2); ev("dem.set.keepIt(),1"); time.sleep(.5); ev("dem.set.close(),1"); time.sleep(3)
    n = ev("dem.st().sel"); key(DOWN if st == 'Records' else RIGHT, second); time.sleep(3)
    check(f'{st}: both screens show it, and the D-pad moves', ev('dem.s.bl') == bl and ev('dem.s.tl', 'top') == tl and ev("document.getElementById('sc').hidden", 'top') is False and ev("dem.st().sel") != n and (st == 'Series' or ev("document.getElementById('sctt').textContent", 'top') == ev("dem.slots[dem.st().sel].n")), str([ev('dem.s.tl', 'top'), ev("document.getElementById('sctt').textContent", 'top'), n, ev('dem.st().sel')]))
    shot('50-' + st.lower())
for c in ('plain', 'flip', 'dots', 'poster', 'melt', 'paper', 'dance'):
    ev(f"dem.put('ck','{c}');dem.put('tl','clock');1"); time.sleep(3); shot('54-clock-' + c)
    check(f'clock {c}: it shows the time and nothing else', ev("(()=>{const c=document.getElementById('sckc'),d=new Date(),x=c.getContext('2d').getImageData(0,0,c.width,c.height).data;let n=0;for(let i=3;i<x.length;i+=400)n+=x[i]>0;return n>200&&getComputedStyle(document.getElementById('stat')).display==='none'&&c.dataset.t.endsWith(':'+String(d.getMinutes()).padStart(2,'0'))})()", 'top') is True, str(ev("document.getElementById('sckc').dataset.t", 'top')))
# the two modes of Optimization, the search over everything, and the wallpaper behind a layout
ev("dem.put('opl','key');dem.optimize(true);1"); time.sleep(5); F0 = (ev('dem.frames'), ev('dem.frames', 'top')); time.sleep(5); F1 = (ev('dem.frames'), ev('dem.frames', 'top'))
check('Smooth: nothing is drawn at rest', F1[0] - F0[0] < 4 and F1[1] - F0[1] < 4, f'{F0} {F1}')
ev("dem.put('opl','max');dem.optimize(true);1"); time.sleep(4); check('Fastest is on in both windows', ev('dem.lean') == 2 and ev('dem.lean', 'top') == 2); ev("dem.optimize(false);dem.put('opl','key');1")
ev("dem.AL.open(undefined,true);1"); time.sleep(2); ev("['c','h','r'].forEach(k=>dem.AL.type(k));1"); time.sleep(2); shot('55-search'); check('the search finds Chrome', ev("dem.AL.st().first") == 'Chrome', str(ev("JSON.stringify(dem.AL.st())"))); ev("dem.AL.close();1")
ev("dem.put('tl','show');dem.put('tw',true);1"); time.sleep(4); shot('56-wallpaper-behind'); check('wallpaper behind Showcase', ev("!document.querySelector('#sc .pl.on')", 'top') is True); ev("dem.put('tw',false);1")
ev("dem.put('tl','disc');1"); time.sleep(1); ev("dem.press('right');1"); time.sleep(5); shot('54-disc'); check('the CD on the top screen', ev("dem.s.tl") == 'disc' and black('54-disc')[0] < black('54-disc')[1])
ev("dem.put('tl','case');1"); time.sleep(2)
check('one app can have its own picture', ev("(()=>{const t=dem.slots.find(t=>t&&t.i&&!t.f);dem.set.edit(t,-1);document.querySelector('[data-c=\"#ff5fa2\"]').click();self.pt_=t.i;return true})()") and until(lambda: str(ev("dem.pics[JSON.parse(localStorage.getItem('demos1.pics'))&&Object.keys(JSON.parse(localStorage.getItem('demos1.pics')))[0]].src", 'top')).find('/pic/') > 0, 12), str(ev("localStorage.getItem('demos1.pics')", 'top')))
shot('53-own-picture'); ev("dem.set.close(),1"); time.sleep(1)

# the sleek look, and live wallpapers
ev("dem.set.open('look'),1"); time.sleep(1); ev("document.querySelector('[data-t=Sleek]').click()"); time.sleep(1.5); check('a style is only tried at first', ev("dem.set.trying()") == 'Sleek' and str(ev("JSON.parse(localStorage.getItem('demos1.set')).t")) != 'Sleek'); ev("dem.set.keepIt(),1"); time.sleep(1); ev("dem.set.close(),1"); time.sleep(3)
shot('29-sleek'); whole('29-sleek')
a, b = ev('demT.n', 'top'), ev('dem.LV.n'); time.sleep(4); a, b = (ev('demT.n', 'top') or 0) - (a or 0), (ev('dem.LV.n') or 0) - (b or 0)
check('Sleek: the wallpaper moves on both screens', a > 6 and b > 6, f'{a} and {b} pictures in 4 s')
check('and the two stay together', abs((ev('demT.v', 'top') or 0) - (ev('dem.LV.v') or 9)) < 2)
for m in ('aurora', 'grid', 'sea', 'ink'):
    ev(f"dem.put('lv','{m}'),1"); time.sleep(2.5); shot('30-' + m)
adb('push', 'test/clip.mp4', '/sdcard/Movies/clip.mp4'); adb('push', 'test/clip.gif', '/sdcard/Movies/clip.gif')
sh('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/clip.mp4')
sh('content call --uri content://media --method scan_volume --arg external_primary')


def choose(row, name):
    """Picks a file the way you would: the row in Settings, then the file in Android's own picker."""
    ev("dem.set.open('wall'),1"); time.sleep(1.5)
    ev("Thor.pick=()=>{},1"); ev("[...document.querySelectorAll('#set button')].find(b=>b.textContent.includes('%s')).click()" % row); time.sleep(.5)
    ev("ThorN.pick('top','live')", 'top'); time.sleep(5)
    for q in range(6):
        sh('uiautomator dump /sdcard/u.xml'); x = sh('cat /sdcard/u.xml')
        m = re.search(r'text="%s"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % re.escape(name), x)
        if m:
            v = [int(i) for i in m.groups()]; sh(f'input -d 0 tap {(v[0] + v[2]) // 2} {(v[1] + v[3]) // 2 - 40}'); time.sleep(4); break
        m = re.search(r'content-desc="Show roots"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        d = re.search(r'text="(?:Videos|Movies|Images)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x) if q % 2 else None
        m = d or m
        if m:
            v = [int(i) for i in m.groups()]; sh(f'input -d 0 tap {(v[0] + v[2]) // 2} {(v[1] + v[3]) // 2}')
        time.sleep(2)
    else:
        print('   the picker shows', re.findall(r'text="([^"]+)"', x)[:40]); shot('picker')


choose('Your own video', 'clip.mp4')
check('your own video is copied in', until(lambda: str(ev('dem.s.v1')).endswith('.mp4'), 15), str(ev('dem.s.v1')) + ' ' + str(ev("document.getElementById('toast')&&document.getElementById('toast').textContent")))
check('and plays on both screens', until(lambda: ev('!!(dem.LV.VD.w2&&dem.LV.VD.w2.ok)') is True and ev('!!(demT.VD.w1&&demT.VD.w1.ok)', 'top') is True, 20), str(ev('JSON.stringify([demT.VD.w1&&demT.VD.w1.ok,demT.VD.w1&&demT.VD.w1.bad])', 'top')))
ev("dem.set.close(),1"); key(HOME); time.sleep(3); shot('31-video')
seen = []
for _ in range(6):
    seen.append(ev('demT.vid', 'top')); time.sleep(.8)
check('it is running', len({str(v).split(',')[0] for v in seen}) > 2, seen)
ev("dem.s.v1=dem.s.v2=null;dem.put('lv',''),1"); ev("dem.put('wf',true),1"); time.sleep(3); shot('32-follow'); ev("dem.put('wf',false),1")
ev("dem.set.open('look'),1"); time.sleep(1); ev("document.querySelector('[data-t=White]').click()"); time.sleep(1); ev("dem.set.keepIt(),1"); time.sleep(1); ev("dem.set.close(),1"); time.sleep(2)
check('back to White, with its own bars', ev("dem.s.t+dem.s.lv+dem.s.tbg+dem.s.big") == 'Whitetruetrue', str(ev("dem.s.t+dem.s.lv+dem.s.tbg+dem.s.big"))); shot('33-white-again'); whole('33-white-again')

# opening apps on both screens and going home, over and over
stuck = 0
for i in range(8):
    for d in (0, second):
        sh(f'am start -W --display {d} -a android.settings.' + ('SETTINGS' if d == 0 else 'WIFI_SETTINGS') + ' -f 0x18000000')
    time.sleep(1.5 + i % 3)
    key(HOME, second if i % 2 else 0, .4)
    if not until(lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, ''), 20):
        stuck += 1
        print('   home', i + 1, resumed(), sh('dumpsys activity activities | grep -E "ResumedActivity|mFocusedApp" | head').strip()[:600])
if stuck:
    deaths('after Home')
check('Home clears both screens 8 more times', not stuck, f'{stuck} stuck; asked again {log().count("asking again")} times')

# sleep
key(223); time.sleep(4); key(224); time.sleep(1); sh('wm dismiss-keyguard'); time.sleep(3)
check('menu is on both screens after sleep', until(lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, ''), 20), str(resumed()))
s0 = state().get('sel')
key(DOWN, second); key(RIGHT, second)
check('buttons work after sleep', until(lambda: state().get('sel') != s0), str(state().get('sel')))

# the lid, over and over
def spot():
    """The chosen icon and the chosen button in the bar: Up from the top line goes to the bar."""
    t = state()
    return t.get('sel'), t.get('q')


dead = 0
for i in range(8):
    key(223, wait=2 + i % 3); key(224, wait=.6); sh('wm dismiss-keyguard'); time.sleep(3)
    for d in (second, 0):
        s0 = spot()
        key(DOWN if i % 2 else UP, d, .5); key(RIGHT if (s0[0] or 0) < 8 else LEFT, d, .5)
        if not until(lambda: spot() != s0, 14):
            dead += 1
            print(f'   wake {i + 1}, screen {d}: buttons dead at {s0}, load', sh('cat /proc/loadavg').strip())
            print('  ', sh('dumpsys window displays | grep -E "mCurrentFocus|mFocusedApp|mTopFocusedDisplayId"').strip().replace(chr(10), ' ; ')[:700])
            print('  ', sh('dumpsys input | grep -A12 "FocusedApplications"').strip()[:700])
            p_ = sh('pidof ' + PKG).strip().split()
            if p_:
                sh('kill -3 ' + p_[0]); time.sleep(3)
                print('  ', sh('f=$(ls -t /data/anr/* | head -1); grep -E -A14 "RenderThread|\\"main\\"" $f | cut -c1-170 | head -60'))
check('buttons work after 8 more sleeps, on both screens', not dead, f'{dead} dead; focus taken back {log().count("taking them back")} times')

# Android takes the drawing process away
n = log().count(': ready')
pids = [l.split()[1] for l in sh('ps -A | grep sandboxed_process').splitlines() if len(l.split()) > 1]
for p in pids:
    sh(f'kill -9 {p}')
check('both screens rebuild after their drawing process is killed', pids and until(lambda: log().count(': ready') >= n + 2, 40), f"{len(pids)} killed, {log().count(': ready') - n} back")
time.sleep(4)
s0 = state().get('sel')
key(DOWN, second); key(DOWN, second)
check('buttons work after that', until(lambda: state().get('sel') != s0))
shot('08-rebuilt')
whole('08-rebuilt')

# the whole app dies
n = log().count(': ready')
sh('kill -9 $(pidof %s)' % PKG)
time.sleep(2); key(HOME)
check('comes back after being killed', until(lambda: log().count(': ready') >= n + 2 and 'BottomActivity' in resumed().get(second, ''), 45), str(resumed()))
time.sleep(3)

# random taps and buttons
for i in range(3):
    sh(f'monkey -p {PKG} -s {i + 5} --throttle 25 --pct-syskeys 0 --pct-appswitch 5 --pct-anyevent 0 --ignore-security-exceptions 700 > /dev/null 2>&1', t=240)
crash = adb('logcat', '-d', '-b', 'crash')
check('no crash in 2,100 random events', PKG not in crash, crash[:400])
for _ in range(3):
    key(HOME); key(HOME, second)
check('menu is back on both screens after that', until(lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, ''), 25), str(resumed()))
time.sleep(3)
shot('09-after-random')
whole('09-after-random')
anr = sh('ls /data/anr 2>/dev/null')
check('never stopped responding', PKG not in sh('dumpsys activity lastanr') , anr.strip()[:200])

# ---- widgets, links and the check-up, driven through the page itself
sh(f'am force-stop {PKG}'); time.sleep(1); key(HOME)
until(lambda: log().rstrip().rfind('bot: ready') > 0, 60); time.sleep(8)
ev("dem.theme('Dem//Origin');dem.press('home');dem.press('home')")
ev("['clock','record','weather','monitor','tank','note','jump'].forEach(k=>dem.addW(k)),1")
time.sleep(3)
for _ in range(2):                          # right after a restart the page may still be the old one: look, and ask again
    if "monitor" not in str(ev("dem.slots.map(t=>t&&t.w).join()")):
        time.sleep(6); ev("dem.theme('Dem//Origin');dem.press('home');dem.press('home')"); ev("['clock','record','weather','monitor','tank','note','jump'].forEach(k=>dem.addW(k)),1"); time.sleep(3)
lay = "dem.slots.map(t=>t?(t.w?t.w+t.W+'x'+t.H:t.n||t.s):0).join()"
before = ev(lay)
check('widgets are on the menu', all(k in str(before) for k in ('record', 'weather', 'monitor', 'tank')), str(before)[:200])
ev("document.querySelectorAll('#cells .cell')[dem.slots.findIndex(t=>t&&t.w==='monitor')].click()")
ok = until(lambda: 'sys' in str(ev("JSON.stringify(dem.sys&&{sys:dem.sys})")), 15)
check('monitor gets readings', ok, str(ev('JSON.stringify(dem.sys)')))
time.sleep(4); shot('12-widgets'); whole('12-widgets')
ev("(()=>{const t=dem.slots.find(t=>t&&t.w==='weather');Object.assign(t.o,{n:'Los Angeles',la:34.05,lo:-118.24});dem.reb();dem.getWeather(t,1);document.querySelectorAll('#cells .cell')[dem.slots.indexOf(t)].click()})()")
check('weather arrives from the internet', until(lambda: 'at' in str(ev("JSON.stringify(Object.values(dem.wx))")), 25), str(ev("JSON.stringify(Object.values(dem.wx))"))[:160])
time.sleep(4); shot('13-weather'); whole('13-weather')
ev("document.querySelectorAll('#cells .cell')[dem.slots.findIndex(t=>t&&t.w==='record')].click()"); time.sleep(4); shot('14-record'); whole('14-record')
check('the page itself cannot go online', 'blocked' in str(ev("(()=>{const x=new XMLHttpRequest();try{x.open('GET','https://api.open-meteo.com/v1/forecast?latitude=1&longitude=1',false);x.send();return x.status===200?'online':'blocked '+x.status}catch(e){return 'blocked'}})()")))
check('a picture is stored and served', '1' == str(ev("(()=>{ThorN.savePic('test1','/9j/4AAQSkZJRg==');const x=new XMLHttpRequest();x.open('GET','pic/test1',false);x.send();return x.status===200?1:0})()")))
ev("dem.set.open('about')"); time.sleep(2); shot('15-about'); whole('15-about')
key(A, second); r = until(lambda: PKG not in resumed().get(0, PKG), 20)
check('a link opens a browser on top', r, str(resumed().get(0)))
key(HOME); key(HOME, second); time.sleep(3); ev("dem.set.close()")
ev("dem.set.open('widgets')"); time.sleep(4); shot('16-gallery'); ev("dem.set.close()")
ev("dem.boot()"); time.sleep(8); check('the start has its sound, without a touch before', 'dem' in str(ev("JSON.stringify(dem.bt.heard)")) and ev("Thor.busy()") in (True, False) and ev("document.getElementById('bootb').hidden") is True, str(ev("JSON.stringify([dem.bt.heard,dem.s.bsnd,Thor.busy(),dem.log.slice(-3)])")))
# Optimization makes room in memory, and says how much is free
x = ev("dem.optimize(true)"); r = until(lambda: 'free' in str(ev("JSON.stringify(dem.room||0)")), 25); print('   room:', ev("JSON.stringify(dem.room)"), ev("JSON.stringify(dem.power())"))
check('Optimization makes room for games', r and 'total' in str(ev("JSON.stringify(dem.power())")), str(ev("JSON.stringify(dem.room)"))); check('the menu is still there after that', 'BottomActivity' in resumed().get(second, '')); ev("dem.optimize(false)"); time.sleep(3)
# the dock, filled by hand, with a slanted backdrop
ev("dem.s.dkb='slant';dem.put('dk',true)"); time.sleep(3); ev("dem.set.open('dock')"); time.sleep(3)
for n in (1, 3): ev("document.querySelectorAll('.dkg button')[%d].click()" % n); time.sleep(1)
x = ev("(()=>{const o=dem.s.dkl.split(' ').length,b=[...document.querySelectorAll('#dock button')],r=document.getElementById('dock').getBoundingClientRect(),t=document.getElementById('bot').getBoundingClientRect();return [o,b.length,b.filter(e=>e.firstChild.naturalWidth>0).length,r.left>=t.left&&r.right<=t.right].join()})()")
ev("dem.set.close()"); time.sleep(3); shot('57-dock'); check('the dock holds seven, two of them picked, all with their icons', x == '2,7,7,true', str(x)); ev("dem.s.dkl='';dem.s.dkb='glass';dem.put('dk',false)"); time.sleep(2)
# the new widgets, and the bars switched off
ev("['cal','count','timer','todo','world','most','dice','disk'].forEach(k=>dem.addW(k)),1"); time.sleep(4); shot('24-new-widgets'); whole('24-new-widgets')
ev("['cal','count','timer','todo','world','most','dice','disk'].forEach(k=>{const i=dem.slots.findIndex(t=>t&&t.w===k);dem.slots[i]=null});dem.reb();1")
# the random presses before can have picked 'only the wallpaper', which takes the time off on purpose
ev("for(const k of ['iC','iD','iB','iP','big','np'])dem.s[k]=true;dem.put('iW',true)"); time.sleep(2)
ev("for(const k of ['tbg','bb','fb','rb','gr','sz','qk','hi'])dem.s[k]=false;dem.put('bt',true)"); time.sleep(3); shot('25-bars-off'); whole('25-bars-off')
check('the time stays on both screens without the bars', ev("getComputedStyle(document.getElementById('clock')).display!='none'&&document.getElementById('clock').textContent.length>3", 'top') is True and ev("document.getElementById('tmc').offsetWidth>0") is True)
ev("for(const k of ['tbg','bb','fb','rb','gr','sz','qk','hi'])dem.s[k]=true;dem.put('bt',false)"); time.sleep(2)
# every style, one after the other, with a picture of one's own as the background
ev("(()=>{const c=document.createElement('canvas');c.width=1920;c.height=1080;const x=c.getContext('2d');for(let i=0;i<40;i++){x.fillStyle=`hsl(${i*9},90%,55%)`;x.fillRect(i*48,0,48,1080)}dem.s.p1=c.toDataURL('image/jpeg',.85);dem.put('pat',dem.s.pat)})(),1")
time.sleep(3); n = log().count(': ready'); r0 = log().count('Restarted the')
ev("dem.set.open('look'),1"); time.sleep(2)
styles, bad = ev("document.querySelectorAll('.th').length"), []
for i in range(int(styles or 0) if str(styles).isdigit() else 0):
    ev(f"document.querySelectorAll('.th')[{i}].click()"); time.sleep(1.2)
    shot('style'); shots.pop(); b, of = black('style')
    own = ev("String(dem.A().wk||'').slice(0,1)+(dem.A().T.w1?1:0)", 'top')
    if ev('dem.s.t') == 'OLED':
        continue                            # all black on purpose
    for _ in range(3):                      # the emulator can be a step behind
        if b <= of * .5 and own == 'p1':
            break
        time.sleep(3); shot('style'); shots.pop(); b, of = black('style'); own = ev("String(dem.A().wk||'').slice(0,1)+(dem.A().T.w1?1:0)", 'top')
    if b > of * .5 or own != 'p1':
        bad.append((ev('dem.s.t'), b, own))
ev("dem.set.close(),1"); time.sleep(2); shot('16-own-picture')
check('every style, top screen never black, own background kept', not bad and str(styles).isdigit() and styles > 10, f'{styles} styles, bad {bad}')
check('and no screen had to restart for it', log().count(': ready') == n and log().count('Restarted the') == r0, f"{log().count('Restarted the') - r0} restarts")
ev("dem.s.p1=null;dem.theme('Dem//Origin');1"); time.sleep(2)
n = log().count(': ready')
ev("dem.CK.start(),1"); time.sleep(6); shot('17-checkup')
r = until(lambda: ev("document.getElementById('ck').className") == 'fin', 240, 3)
check('check-up runs, restarts both screens and finishes', r and log().count(': ready') >= n + 2, str(ev("document.getElementById('ckl').innerText"))[:700].replace('\n', ' | '))
time.sleep(3); shot('18-checkup-done')
check('and the layout is the same', ev(lay) == before, str(ev(lay))[:200])
key(A, second)
check('A closes it on both', until(lambda: ev("document.getElementById('ckt').hidden", 'top') is True and ev('dem.CK.on') is False, 15))
s0 = state().get('sel'); key(RIGHT, second); key(RIGHT, second)
check('buttons work after the check-up', until(lambda: state().get('sel') != s0), str(state().get('sel')))


# break it on purpose, then see that the check-up finds it and puts it right
def lines():
    try:
        return {x[0]: x[1:] for x in json.loads(ev("JSON.stringify(JSON.parse(localStorage.getItem('demos1.done')).lines)"))}
    except Exception as e:
        return {'none': [2, repr(e)]}


def fault(name, hurt, want, where='bot'):
    ev(hurt, where)
    ev("dem.CK.start(),1"); time.sleep(5)
    until(lambda: ev("document.getElementById('ck').className") == 'fin', 240, 3)
    l = lines()
    check(f'check-up repairs: {name}', l.get(want, [9])[0] == 1, str(l.get(want)))
    print('     ', {k: v for k, v in l.items() if v[0] and k not in (want, 'Speed')}, flush=True)
    time.sleep(2); key(A, second); time.sleep(3)
    return l


l = lines()
check('check-up: real buttons are heard in both windows', l.get('Real buttons', [9])[0] == 0, str(l.get('Real buttons')))
check('check-up: bottom keeps working under a real app', l.get('An app on the top screen', [9])[0] <= 1, str(l.get('An app on the top screen')))
# started while a real app is open: it goes to the background first
sh('am start --display 0 -a android.settings.SETTINGS'); until(lambda: PKG not in resumed().get(0, PKG), 20); time.sleep(3)
old = ev("JSON.parse(localStorage.getItem('demos1.done')).num")
ev("dem.CK.start(),1"); time.sleep(5)
check('check-up: runs with an app open, by putting it in the background', until(lambda: ev("document.getElementById('ck').className") == 'fin', 240, 3) and ev("JSON.parse(localStorage.getItem('demos1.done')).num") == (old or 0) + 1, str(old))
time.sleep(2); key(A, second); time.sleep(3)
fault('damaged settings', "dem.s.rows=77;dem.s.c.cur='red';1", 'Your settings')
fault('an app on the menu twice', "(()=>{const a=dem.slots.findIndex(t=>t&&t.i),b=dem.slots.findIndex((t,n)=>n>a&&t&&t.i);dem.slots[b]={...dem.slots[a]};return 1})()", 'Your layout')
fault('icon stuck to the cursor', "dem.stick();dem.CK.start();1", 'Buttons')
fault('bottom loses its graphics', "dem.s.fix=false;dem.lose('bot'),1", 'Bottom screen')
fault('top stops answering', "self.demMsg=()=>{},1", 'Top screen', 'top')
ev("dem.put('fix',true),1")
time.sleep(8)                              # the page needs a moment to write its settings down
shot('19-after-faults'); whole('19-after-faults')
check('still never stopped responding', PKG not in sh('dumpsys activity lastanr'))

# starting over and over: some web views cut a screen's picture off about one start in six
cut = 0
for i in range(8):
    adb('logcat', '-c')
    sh(f'am force-stop {PKG}'); time.sleep(1.2); key(HOME)
    until(lambda: 'top: ready' in log() and 'bot: ready' in log(), 60)
    time.sleep(8)
    for _ in range(3):
        shot('start'); shots.pop()
        b, n = black('start')
        if b < n * .2:
            break
        time.sleep(3)
    fixed = log().count('was cut off and was put right')
    cut += b > n * .2
    print(f'   start {i + 1}: {b} of {n} black, repaired {fixed}', flush=True)
    if b > n * .2:
        shots.append(f'start-{i + 1}'); os.replace(f'{OUT}/start.png', f'{OUT}/start-{i + 1}.png')
check('8 more starts, the whole top screen drawn every time', not cut, f'{cut} bad')

# take the second screen away and give it back
sh('settings delete global overlay_display_devices'); time.sleep(4); key(HOME)
until(lambda: 'one: ready' in log(), 40); time.sleep(8)
shot('10-one-screen')
check('works with one screen', 'one: ready' in log())
sh('settings put global overlay_display_devices "1240x1080/420,should_show_system_decorations"'); time.sleep(3); key(HOME)
check('works again with two', until(lambda: any('BottomActivity' in v for v in resumed().values()), 25), str(resumed()))
until(lambda: log().rstrip().rfind('top: ready') > log().rfind('now top'), 60)
time.sleep(10)
shot('11-two-again')
whole('11-two-again')

# ---- both screens with nothing but the wallpaper, and things put on them
ev("dem.set.close&&dem.set.close();dem.theme('Sleek','flat');dem.put('tl','wall');dem.put('bl','wall')"); time.sleep(4); shot('60-wall-empty'); whole('60-wall-empty')
ev("dem.wadd('t','clock');dem.wadd('t','cal');dem.wadd('b','note');dem.wadd('b','tank'),1"); time.sleep(5); shot('61-wall-things'); whole('61-wall-things')
check('the top screen has its own things', until(lambda: ev("dem.wall().t.length", 'top') == 2, 15), str(ev("dem.wall().t.length", 'top')))
W0 = ev("JSON.stringify(dem.wall().t.map(t=>[t.w,Math.round(t.x)]))")
sh(f'am force-stop {PKG}'); time.sleep(1); key(HOME); time.sleep(3); shot('62-start'); time.sleep(12)
check('they are still there after a restart', until(lambda: ev("JSON.stringify(dem.wall().t.map(t=>[t.w,Math.round(t.x)]))") == W0, 30), str(W0))
check('the start is over on both screens', ev("document.getElementById('bootb').hidden") is True and ev("document.getElementById('boot').hidden", 'top') is True)
bad = [p for p in ('look', 'lay', 'color', 'wall', 'text', 'bars', 'move', 'icons', 'games', 'screens', 'fix', 'save') if not ev(f"(()=>{{dem.set.open('{p}');const n=dem.set.secs().length;for(let i=0;i<n;i++){{dem.set.seg(i);if(![...document.querySelectorAll('#setb button')].some(b=>b.offsetParent&&b.dataset.sg===undefined))return false}}return true}})()")]
check('every part of every settings page shows something', not bad, str(bad))
ev("dem.set.open('bars'),dem.set.seg(1)"); time.sleep(2); shot('63-tabs'); ev("dem.set.close();dem.put('tl','classic');dem.put('bl','grid')"); time.sleep(3)

# ---- widgets in every layout: as tiles, covers, tape boxes and record sleeves, and nothing goes wrong while they are drawn
E0 = str(ev("dem.log.filter(l=>/could not be drawn|Error/.test(JSON.stringify(l))).length"))
for n, th in enumerate(('Series', 'Showcase', 'Records', 'Cinema', 'Cases')):
    ev(f"dem.theme('{th}','flat')"); time.sleep(3)
    ev("dem.pick(Math.max(0,dem.slots.findIndex(t=>t&&t.w)))"); time.sleep(6); shot(f'7{n}-widgets-{th.lower()}')
    ev("dem.press('left')"); time.sleep(.5); ev("dem.press('left')"); time.sleep(5)
    if th in ('Cinema', 'Records'): shot(f'8{n}-{th.lower()}')
ev("dem.theme('Records','flat')"); time.sleep(3); ev("dem.pick(Math.max(0,dem.slots.findIndex(t=>t&&t.i&&!t.w&&!t.f)))"); time.sleep(3); ev("dem.press('a')"); time.sleep(1); shot('90-cd-opening'); time.sleep(4); shot('91-cd-open')
check('A opens the CD first and starts nothing', ev("!!dem.cd.t") is True and not ev("dem.st().run.top"), str(ev("dem.st().run")))
ev("dem.press('b')"); time.sleep(2); check('B closes it again', ev("!dem.cd.t") is True)
check('widgets draw without errors in every layout', str(ev("dem.log.filter(l=>/could not be drawn|Error/.test(JSON.stringify(l))).length")) == E0, E0)

mem = sh(f'dumpsys meminfo {PKG} | grep -E "TOTAL PSS|TOTAL RSS"').strip()
print('memory', mem)
print('webview memory', sh('dumpsys meminfo | grep -iE "hingehome|webview:sandboxed" | head -6').strip())
errs = [l for l in log().splitlines() if ('ERROR' in l or 'Error:' in l) and not re.search(r'mailbox|shared image|CopyTexture', l)]     # Chromium's own note about a video picture that was already gone
check('no script errors', not errs, ' | '.join(errs[:4]))
open(f'{OUT}/demos.log', 'w').write(log())
open(f'{OUT}/logcat.txt', 'w').write(adb('logcat', '-d', '-t', '4000'))
good = sum(o for _, o in results)
print(f'{good} of {len(results)}')
deaths('at the end')
print('ANRFILE', sh("grep -A45 '\"main\"' $(ls -t /data/anr/* | head -1) | head -60")[:5000])
print('ANR', sh('dumpsys activity lastanr | head -40')[:3000])
print('STACK', sh('am stack list')[:3000])
seen = set()
for l in log().splitlines():
    if 'state {' not in l and l not in seen:
        seen.add(l)
        print('LOG', l[:400])
try:
    import base64
    import io
    from PIL import Image
    for n in shots:
        im = Image.open(f'{OUT}/{n}.png').convert('RGB')
        im.thumbnail((1000, 1000))
        b = io.BytesIO()
        im.save(b, 'JPEG', quality=62)
        print('SHOT', n, base64.b64encode(b.getvalue()).decode())
except Exception as e:
    print('no pictures', e)
open(f'{OUT}/summary.txt', 'w').write('\n'.join(('ok   ' if o else 'FAIL ') + n for n, o in results))
sys.exit(0 if good == len(results) else 1)
