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

# sleep
key(223); time.sleep(4); key(224); time.sleep(1); sh('wm dismiss-keyguard'); time.sleep(3)
check('menu is on both screens after sleep', until(lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, ''), 20), str(resumed()))
s0 = state().get('sel')
key(DOWN, second); key(RIGHT, second)
check('buttons work after sleep', until(lambda: state().get('sel') != s0), str(state().get('sel')))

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

# starting over and over: some web views cut a screen's picture off about one start in six
cut = 0
for i in range(14):
    adb('logcat', '-c')
    sh(f'am force-stop {PKG}'); time.sleep(1.2); key(HOME)
    until(lambda: 'top: ready' in log() and 'bot: ready' in log(), 60)
    time.sleep(8)
    shot('start'); shots.pop()
    b, n = black('start')
    fixed = log().count('was cut off and was put right')
    cut += b > n * .2
    print(f'   start {i + 1}: {b} of {n} black, repaired {fixed}', flush=True)
    if b > n * .2:
        shots.append(f'start-{i + 1}'); os.replace(f'{OUT}/start.png', f'{OUT}/start-{i + 1}.png')
check('14 more starts, the whole top screen drawn every time', not cut, f'{cut} bad')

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

mem = sh(f'dumpsys meminfo {PKG} | grep -E "TOTAL PSS|TOTAL RSS"').strip()
print('memory', mem)
print('webview memory', sh('dumpsys meminfo | grep -iE "hingehome|webview:sandboxed" | head -6').strip())
errs = [l for l in log().splitlines() if 'ERROR' in l or 'Error:' in l]
check('no script errors', not errs, ' | '.join(errs[:4]))
open(f'{OUT}/demos.log', 'w').write(log())
open(f'{OUT}/logcat.txt', 'w').write(adb('logcat', '-d', '-t', '4000'))
good = sum(o for _, o in results)
print(f'{good} of {len(results)}')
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
