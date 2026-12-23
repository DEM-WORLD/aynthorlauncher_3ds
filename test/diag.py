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
    check(f'top screen is drawn edge to edge ({n})', b < of * .2, f'{b} of {of} black')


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


def spot():
    """The chosen icon and the chosen button in the bar: Up from the top line goes to the bar."""
    t = state()
    return t.get('sel'), t.get('q')



# ---- twenty-five minutes of normal use: real buttons, which go to whichever screen has the focus
import random
seed = int(os.environ.get('GITHUB_RUN_ID', '1')) % 100000
R = random.Random(seed); print('SEED', seed, flush=True)
A_, B_, X_, Y_, L_, R_, START = 96, 97, 99, 100, 102, 103, 108
press = lambda k, w=.35: (sh(f'input keyevent {k}'), time.sleep(w))
back = lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, '')
ev("(()=>{const c=document.createElement('canvas');c.width=1920;c.height=1080;const x=c.getContext('2d');for(let i=0;i<40;i++){x.fillStyle=`hsl(${i*9},90%,55%)`;x.fillRect(i*48,0,48,1080)}dem.s.p1=c.toDataURL('image/jpeg',.85);dem.put('pat',dem.s.pat);dem.addW('record');dem.addW('clock');dem.addW('monitor')})(),1")
time.sleep(4)
ready0 = log().count(': ready'); probs = []; did = {}; slow = []


def anrs():
    return [l for l in sh('logcat -d -b events | grep -E "am_anr|am_crash"').splitlines() if PKG in l]


def bad(what, more=''):
    probs.append(what); print('PROBLEM', len(probs), what, more, '| last:', trail[-5:], flush=True)


def healthy(what):
    """Menu on both screens, top picture whole, buttons answer."""
    t0 = time.time()
    if not until(back, 25, .3):
        return bad(what + ': menu not on both screens', str(resumed()))
    slow.append(round(time.time() - t0, 1)); time.sleep(1.2)
    ok = False
    for _ in range(4):
        shot('soak'); shots.pop(); b, of = black('soak')
        if b < of * .2:
            ok = True; break
        time.sleep(1)
    if not ok:
        bad(what + ': top screen black', f'{b} of {of}')
    a = spot(); hit = False
    for k in (DOWN, RIGHT, LEFT, UP, RIGHT, RIGHT):
        press(k)
        if until(lambda: spot() != a, 3, .3):
            hit = True; break
    if not hit:
        bad(what + ': buttons dead', f'{a} {state()}')
        print('  FOCUS', sh('dumpsys window displays | grep -E "mCurrentFocus|mFocusedApp|mTopFocusedDisplayId"').strip().replace(chr(10), ' ; ')[:900])
        print('  INPUT', sh('dumpsys input | grep -A14 -E "FocusedDisplayId|FocusedApplications" | head -24').strip()[:1500], flush=True)


trail = []; end = time.time() + 25 * 60
while time.time() < end and len(probs) < 12:
    if not sh('echo alive').strip():
        print('EMULATOR DIED after', len(trail), 'rounds', flush=True); break
    what = R.choices(['open', 'both', 'sleep', 'sleep in app', 'style', 'settings', 'folder', 'again', 'home', 'move'], [7, 4, 3, 2, 5, 3, 1, 2, 2, 3])[0]
    did[what] = did.get(what, 0) + 1; trail.append(what)
    for _ in range(R.randint(1, 4)):
        press(R.choice([UP, DOWN, LEFT, RIGHT]), .2)
    if what in ('open', 'both', 'again', 'sleep in app'):
        for r_ in range(2 if what in ('both', 'again') else 1):
            press(DOWN, .2)
            if what == 'both' and r_ == 1:
                press(RIGHT, .2); press(Y_, .4)
            press(A_, .2); until(lambda: not back(), 12, .3); time.sleep(R.uniform(.5, 4))
            if what == 'again':
                press(HOME, R.uniform(.2, 1.5))
        if what == 'both':
            pass
        if what == 'sleep in app':
            press(223, R.uniform(1, 5)); press(224, 1); sh('wm dismiss-keyguard'); time.sleep(2)
        press(HOME, .5)
        if not until(back, 6, .3):
            press(HOME, .5)                       # what anyone would do
            did['second Home'] = did.get('second Home', 0) + 1
    elif what == 'sleep':
        press(223, R.uniform(.5, 6)); press(224, 1); sh('wm dismiss-keyguard'); time.sleep(1.5)
    elif what == 'style':
        if not ev('!!dem.s.p1'):
            print('NOTE picture was taken off in Settings', trail[-6:], flush=True)
            ev("(()=>{const c=document.createElement('canvas');c.width=1920;c.height=1080;const x=c.getContext('2d');for(let i=0;i<40;i++){x.fillStyle=`hsl(${i*9},90%,55%)`;x.fillRect(i*48,0,48,1080)}dem.s.p1=c.toDataURL('image/jpeg',.85);dem.put('pat',dem.s.pat)})(),1"); time.sleep(2)
        ev("dem.set.open('look'),1"); time.sleep(.8)
        for _ in range(R.randint(1, 5)):
            ev(f"(()=>{{const t=[...document.querySelectorAll('.th')];t[{R.randint(0, 99)}%t.length].click()}})()"); time.sleep(R.uniform(.1, 1.2))
        ev('dem.set.close(),1')
        time.sleep(1.5); own = ev("String(dem.A().wk||'').slice(0,1)+(dem.A().T.w1?1:0)", 'top')
        if own != 'p1':
            bad('own background lost', str(own))
    elif what == 'settings':
        press(START, .8)
        for _ in range(R.randint(4, 14)):
            press(R.choice([UP, DOWN, DOWN, LEFT, RIGHT, A_, L_, R_]), .15)
        for _ in range(4):
            if not state().get('set'):
                break
            press(START, .6)
        ev("dem.set.on&&dem.set.close(),1"); press(B_, .3)
    elif what == 'folder':
        press(X_, .6); press(B_, .5)
    elif what == 'home':
        press(HOME, .3); press(HOME, .3)
    if ev("document.getElementById('sheet').hidden") is False:
        press(B_, .5)
    healthy(what)
    if anrs():
        bad('Android called it frozen', anrs()[-1][:260]); print('ANRTRACE', sh('for f in $(ls -t /data/anr/* | head -2); do grep -m1 "Cmd line" $f; grep -A32 "\"main\"" $f | cut -c1-150 | head -34; grep -A16 "\"RenderThread\"" $f | cut -c1-150 | head -18; done')[:7000], flush=True); sh('logcat -b events -c')
print('SOAK', seed, 'rounds', len(trail), did, '| problems', len(probs), probs)
print('SOAK back after (s):', sorted(slow)[-12:], '| screens restarted', log().count(': ready') - ready0)
print('\n'.join(l for l in log().splitlines() if re.search('cut off|estart|stuck|slow|rror|cannot|asking|taking', l))[-3500:])
print('memory', sh(f'dumpsys meminfo {PKG} | grep "TOTAL PSS"').strip())
open(f'{OUT}/summary.txt', 'w').write('x')
print('DIAG END', len(probs))
