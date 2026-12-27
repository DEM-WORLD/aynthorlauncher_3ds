"""The game library on the two-screen emulator: real files, Android's own folder picker, and stand-ins for Eden, Peanuts Native and melonDS."""
src = open('test/thor_test.py').read()
exec(src[:src.index("time.sleep(8)\nshot('01-start')")])
i = src.index("import urllib.request"); exec(src[i:src.index("\n\n\n", src.index("def ev(js"))])
import html, io, tempfile
from PIL import Image

T = tempfile.mkdtemp()
FILES = {
    'switch/Harbor of Kites [0100ABCD00010000][v0].nsp': 'NSP-HARBOR', 'switch/Harbor of Kites [0100ABCD00010800][v65536].nsp': 'UPDATE',
    'switch/built/Harbor of Kites [0100abcd00010000].nup': 'NUP-HARBOR', 'switch/Night Ferry (USA).xci': 'XCI-FERRY',
    '3ds/Cloud Baker (Europe).3ds': '3DS-BAKER', 'nds/Pocket Lighthouse (USA) (En,Fr).nds': 'NDS-LIGHTHOUSE',
    'Nintendo - Game Boy Advance/Acorn Quest, The (USA).gba': 'GBA-ACORN', 'psx/Neon Dune (Disc 1).cue': 'CUE1', 'psx/Neon Dune (Disc 1).bin': 'BIN1',
    'psx/Neon Dune (Disc 2).cue': 'CUE2', 'psx/Neon Dune (Disc 2).bin': 'BIN2', 'psx/Neon Dune.m3u': 'M3U', 'saves/Old Thing.nds': 'SAVE', 'readme.txt': 'TEXT',
    'gb/Tetris (World) (Rev 1).gb': 'GB-ONLY-A-NAME',
}
import struct
def pfs(*names):
    t = b''.join(n.encode() + b'\0' for n in names); o, l = 0, b''
    for n in names: l += struct.pack('<QQII', 0, 0, o, 0); o += len(n) + 1
    return b'PFS0' + struct.pack('<III', len(names), len(t), 0) + l + t
# things that sit next to games and are not games
NOT = {
    'switch/Night Ferry Winter Update.nsp': b'x', 'switch/Night Ferry - Season Pass DLC.nsp': b'x', 'switch/Night Ferry (v1.2) [v131072].nsp': b'x', 'switch/loose.nca': b'x',
    'switch/Stowaway.nsp': pfs('0100aaaa00012801000000000000000b.tik', 'a.cnmt.nca'), 'switch/Extra Cabin.nsp': pfs('0100aaaa00013001000000000000000b.tik'),
    'switch/My DLC/Cabin Two.nsp': b'x', 'switch/unpacked/main.npdm': b'x', 'switch/unpacked/thing.nro': b'x', 'switch/plain.nro': b'\0' * 16 + b'NRO0' + struct.pack('<III', 0, 64, 0) + b'\0' * 64,
    '3ds/Cloud Baker [UPDATE].3ds': b'x', **{f'switch/pieces/nro{i}.nro': b'x' for i in range(15)},
}
IS = {'switch/Lantern.nro': b'\0' * 16 + b'NRO0' + struct.pack('<III', 0, 64, 0) + b'\0' * 32 + b'ASET' + b'\0' * 20, 'switch/Tide Runner + Update + DLC.nsp': pfs('0100bbbb00010000000000000000000b.tik', '0100bbbb00010800000000000000000b.tik'),
      'switch/Super Mario Odyssey.nsp': b'only a name'}
for n, c in {**{k: v.encode() for k, v in FILES.items()}, **NOT, **IS}.items():
    p = f'{T}/ROMs/{n}'; os.makedirs(os.path.dirname(p), exist_ok=True); open(p, 'wb').write(c)
p = f'{T}/ROMs/Nintendo - Game Boy Advance/covers/Acorn Quest, The (USA).png'; os.makedirs(os.path.dirname(p)); Image.new('RGB', (600, 900), (200, 60, 40)).save(p)
print(adb('push', f'{T}/ROMs', '/sdcard/', t=120)[-200:])
for k in ('eden', 'peanuts', 'ds'):
    print(k, adb('install', '-r', '-g', f'test/standin/build/outputs/apk/{k}/debug/standin-{k}-debug.apk', t=180).strip())
time.sleep(12)
before = sh('find /sdcard/ROMs -type f | sort | xargs -d "\\n" md5sum')
ev("dem.theme('Dem//Origin');dem.allHome()"); ev("dem.set.open('games'),1"); time.sleep(2)
shot('g1-settings')


F = lambda: ev("JSON.stringify(dem.slots.filter(t=>t&&t.L).map(t=>[t.L,t.f.filter(Boolean).map(g=>g.n)]))")


def screen(d):
    """Everything readable on one screen, with where it is."""
    x = sh('uiautomator dump --windows /sdcard/w.xml >/dev/null 2>&1; cat /sdcard/w.xml')
    part = x
    m = re.search(r'<display id="%d".*?</display>' % d, x, re.S)
    if m:
        part = m[0]
    out = []
    for n in re.findall(r'<node [^>]*>', part):
        t = html.unescape((re.search(r' text="([^"]*)"', n) or ['', ''])[1] or (re.search(r'content-desc="([^"]*)"', n) or ['', ''])[1])
        b = re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n)
        if t and b:
            a = [int(v) for v in b.groups()]; out.append((t, (a[0] + a[2]) // 2, (a[1] + a[3]) // 2))
    return out


def tap(words, d, t=20):
    end = time.time() + t; seen = []
    while time.time() < end:
        seen = screen(d)
        for w in words:
            for s, x, y in seen:
                if s.strip().lower() == w.lower():
                    sh(f'input -d {d} tap {x} {y}'); time.sleep(1.5); return s
        if 'ROMs' in words:
            sh(f'input -d {d} swipe 900 900 900 400 400')
        time.sleep(1)
    print('   not found', words, 'on', d, [s[0] for s in seen][:40]); return None


ev("[...document.querySelectorAll('#setb .row')].find(r=>/games folder/.test(r.textContent)).click()")
r = until(lambda: any(PKG not in v for v in resumed().values()), 25)
d = next((k for k, v in resumed().items() if PKG not in v), second)
check('the folder picker opens on the bottom', r and d == second, str(resumed())); time.sleep(2)
sh(f'input -d {second} keyevent 4'); time.sleep(3)
check('closing it without choosing is fine', until(lambda: 'BottomActivity' in resumed().get(second, ''), 15) and F() == '[]', str(resumed()))
# the tool that reads the screen only sees the top one, so the choosing itself happens there
ev("Thor.gamesDo('pick')", 'top'); d = 0
until(lambda: PKG not in resumed().get(0, PKG), 25); time.sleep(4); shot('g1-picker')
tap(['ROMs'], d); tap(['Use this folder'], d); tap(['Allow'], d)
check('games are found', until(lambda: re.search(r'games: (\d+) found', log()), 40), str(re.findall(r'(?:games|bot): .*(?:found|added).*', log())[-3:]))
want = {'switch': ['Harbor of Kites', 'Lantern', 'Night Ferry', 'Super Mario Odyssey', 'Tide Runner'], 'n3ds': ['Cloud Baker'], 'nds': ['Pocket Lighthouse'], 'gba': ['The Acorn Quest'], 'psx': ['Neon Dune'], 'gb': ['Tetris']}
until(lambda: F() != '[]', 20); got = json.loads(F() if str(F()).startswith('[') else '[]')
check('a folder for each console, each game once, no updates or saves', {k: v for k, v in got} == want, str(got))
check('the top window has them too', until(lambda: ev("dem.slots.filter(t=>t&&t.L).length", 'top') == 6, 10), str(ev("dem.slots.filter(t=>t&&t.L).length", 'top')))
time.sleep(1); shot('g2-settings')
rows = ev("[...document.querySelectorAll('#setb .row')].map(r=>[...r.children].map(c=>c.textContent).join('=')).join(' | ')"); print('  ', rows)
check('knows which apps are there', 'Switch opens with=Ask me' in str(rows) and 'DS opens with=melonDS' in str(rows) and '3DS opens with=No app yet' in str(rows))
if not got:
    print('PICKER', [x[0] for x in screen(0)][:60]); print(sh('dumpsys activity activities | grep -E "ResumedActivity"')); print('\n'.join(log().splitlines()[-30:])[-2500:]); sys.exit(1)
ev("dem.set.close(),1"); time.sleep(1)


def said():
    return [l for l in adb('logcat', '-d', '-v', 'raw', '-s', 'STANDIN:*').splitlines() if 'action=' in l]


def opn(folder, game):
    ev("dem.press('home'),1"); time.sleep(.3)
    ev(f"(()=>{{const i=dem.slots.findIndex(t=>t&&t.L==='{folder}');const c=document.querySelectorAll('#cells .cell')[i];c.click();if(!dem.st().dir)c.click()}})()"); time.sleep(.8)
    ev(f"(()=>{{const c=[...document.querySelectorAll('#fcells .cell')].find(c=>c.ariaLabel==='{game}');c.click();if(!dem.st().sheet&&!dem.st().launch)c.click()}})()"); time.sleep(.8)


def at_(folder, game):
    """Puts the cursor on a game without opening it."""
    ev("dem.press('home'),1"); time.sleep(.4)
    ev(f"(()=>{{const i=dem.slots.findIndex(t=>t&&t.L==='{folder}');const c=document.querySelectorAll('#cells .cell')[i];c.click();if(!dem.st().dir)c.click()}})()"); time.sleep(.8)
    ev(f"(()=>{{const l=[...document.querySelectorAll('#fcells .cell')],i=l.findIndex(c=>c.ariaLabel==='{game}');if(dem.st().dsel!==i)l[i].click()}})()"); time.sleep(.5)


def home():
    time.sleep(1); sh('input keyevent 3')
    return until(lambda: 'TopActivity' in resumed().get(0, '') and 'BottomActivity' in resumed().get(second, ''), 20)


pick = lambda w: ev(f"[...document.querySelectorAll('#acts button')].find(b=>b.textContent==='{w}').click()")
adb('logcat', '-c')
opn('switch', 'Harbor of Kites'); shot('g3-folder')
check('asks which app', 'Play with Eden' in str(ev("document.querySelector('#acts').innerText")) and 'Play with Peanuts Native' in str(ev("document.querySelector('#acts').innerText")))
pick('Play with Eden'); r = until(lambda: any('eden' in l for l in said()), 25); l = (said() or [''])[-1]
check('Eden gets the .nsp and can read it, on top', r and 'READ=NSP-HARBOR' in l and 'display=0' in l and 'data=content://' in l, l[:400])
check('the menu stays below', 'BottomActivity' in resumed().get(second, ''), str(resumed())); shot('g4-eden')
LEAN = lambda w='bot': ev("document.getElementById('dev').classList.contains('lean')", w)
def cpu(sec=10):
    """How much processor time the launcher takes, its page process included, in percent of one core."""
    pids = sh(f'pidof {PKG}').split() + [l.split()[1] for l in sh('ps -A | grep sandboxed_process').splitlines() if len(l.split()) > 1]
    t = lambda: sum(int(x.rsplit(')', 1)[1].split()[11]) + int(x.rsplit(')', 1)[1].split()[12]) for x in (sh(f'cat /proc/{p}/stat') for p in pids) if ')' in x)
    a, z = t(), time.time(); time.sleep(sec); return round((t() - a) / (time.time() - z), 1)
check('Optimization is on by itself while a game plays', until(lambda: LEAN() is True, 10)); time.sleep(6)
f0 = ev('dem.frames'); c_ = cpu(); print('CPU of the launcher while a game plays, optimized:', c_, '%'); check('and the menu draws nothing', ev('dem.frames') - f0 <= 4, str(ev('dem.frames') - f0))
check('Home comes back', home()); time.sleep(2); check('Optimization goes off again', until(lambda: LEAN() is False, 10) and until(lambda: LEAN('top') is False, 10))
key(109, second); check('Select turns it on', until(lambda: LEAN() is True and LEAN('top') is True, 12)); time.sleep(6); print('CPU at the menu, optimized:', cpu(), '%')
key(109, second); check('and off', until(lambda: LEAN() is False and LEAN('top') is False, 12)); ev("dem.press('right'),1"); time.sleep(2); print('CPU at the menu, not optimized:', cpu(), '%')
sh('dumpsys battery unplug; settings put global low_power 1'); check('notices battery saver', until(lambda: json.loads(ev('JSON.stringify(Thor.power())')).get('saver') is True, 10), str(ev('JSON.stringify(Thor.power())'))); sh('settings put global low_power 0; dumpsys battery reset')
at_('switch', 'Harbor of Kites'); ev("dem.press('x'),1"); time.sleep(.8); print('  ', ev("document.querySelector('#acts').innerText").replace(chr(10), ' | ')); print('  ', pick('Play with another app')); time.sleep(.8); print('  ', pick('Play with Peanuts Native'))
r = until(lambda: any('peanuts' in l for l in said()), 25); l = (said() or [''])[-1]
check('Peanuts Native gets the .nup and its path', r and 'READ=NUP-HARBOR' in l and 'game=/storage/emulated/0/ROMs/switch/built/' in l, l[:400]); home(); time.sleep(2)
front = lambda w: until(lambda: w in resumed().get(0, ''), 25)            # an app that is still running with this game only comes back to the front
opn('switch', 'Harbor of Kites'); check('remembers the last choice for that game', front('peanuts'), str(resumed())); home(); time.sleep(2)
n = len(said()); opn('switch', 'Night Ferry'); time.sleep(.5); pick('Play with Eden'); r = until(lambda: len(said()) > n, 25)
check('another game in an emulator that was open before', r and 'READ=XCI-FERRY' in said()[-1] and 'eden' in resumed().get(0, ''), (said() or [''])[-1][:300]); home(); time.sleep(2)
n = len(said()); opn('nds', 'Pocket Lighthouse'); r = until(lambda: len(said()) > n, 25); l = (said() or [''])[-1]
if not r:
    print('STUCK bottom', ev("JSON.stringify([dem.st(),document.hidden,document.getElementById('acts').innerText,dem.log.slice(-8).map(x=>x.m)])")); print('STUCK top', ev("JSON.stringify([JSON.parse(demT.why),document.hidden])", 'top')); shot('stuck')
    print('STUCK', resumed(), '\n'.join(log().splitlines()[-40:])[:5000])
check('melonDS can read a file it is only told about in words', r and 'READ=NDS-LIGHTHOUSE' in l and 'uri=content://' in l, l[:400]); home(); time.sleep(2)
opn('nds', 'Pocket Lighthouse') if False else None
ev("(()=>{let g;dem.slots.forEach(t=>t&&t.f&&t.f.forEach(x=>{if(x&&x.n==='Pocket Lighthouse')g=x}));g.on='bot';dem.reb()})()"); n = len(said()); opn('nds', 'Pocket Lighthouse')
r = until(lambda: len(said()) > n, 25); check('and opens below when told to', r and f'display={second}' in said()[-1], (said() or [''])[-1][:140]); home(); time.sleep(2)
n = len(said()); opn('n3ds', 'Cloud Baker'); time.sleep(1); check('says what to install when nothing plays it', 'Install Azahar' in str(ev("document.querySelector('#toast').textContent")) and len(said()) == n, str(ev("document.querySelector('#toast').textContent")))
# files change
sh('rm "/sdcard/ROMs/switch/Night Ferry (USA).xci"'); n = len(said())
ev("(()=>{let g;dem.slots.forEach(t=>t&&t.f&&t.f.forEach(x=>{if(x&&x.n==='Night Ferry')g=x}));dem.s.gp[g.i]='dev.eden.eden_emulator'})()"); opn('switch', 'Night Ferry')
check('a missing file is explained, nothing hangs', until(lambda: 'not there' in str(ev("document.querySelector('#toast').textContent")), 10) and ev('dem.st().launch') is False and len(said()) == n, str(ev("document.querySelector('#toast').textContent")))
open(f'{T}/new.nds', 'w').write('NEW'); adb('push', f'{T}/new.nds', '/sdcard/ROMs/nds/Riddle Train (Japan).nds')
ev("Thor.gamesDo('scan')"); check('looking again finds the new one and drops the gone one', until(lambda: 'Riddle Train' in str(F()) and 'Night Ferry' not in str(F()), 25), str(F()))
# covers
ic = lambda n: ev("(()=>{let g;dem.slots.forEach(t=>t&&t.f&&t.f.forEach(x=>{if(x&&x.n===%s)g=x}));const x=new XMLHttpRequest();x.open('GET','icon/'+encodeURIComponent(g.i),false);x.send();return x.status+' '+x.responseText.length})()" % json.dumps(n))
check('a cover next to the games is used', str(ic('The Acorn Quest')).startswith('200'), str(ic('The Acorn Quest'))); check('no cover is no error', str(ic('Pocket Lighthouse')).startswith('404'), str(ic('Pocket Lighthouse')))
ev("Thor.gamesDo('covers')"); r = until(lambda: str(ic('Tetris')).startswith('200'), 60, 2); print('\n'.join(l for l in log().splitlines() if l.startswith('games:'))[-1500:]); check('missing covers come from the libretro collection when asked', r, str(ic('Tetris')))
opn('gb', 'Nothing'); time.sleep(3); shot('g5-cover'); ev("dem.press('b'),1")
r = until(lambda: str(ic('Super Mario Odyssey')).startswith('200'), 30, 2); print('\n'.join(l for l in log().splitlines() if l.startswith('games: covers'))[-600:]); check('a Switch game gets its icon', r, str(ic('Super Mario Odyssey')))
# title screens, logos and banners for the top screen
hero = lambda n: ev("(()=>{const g=Thor.games().games.find(g=>g.n===%s);if(!g)return 'no game';const x=new XMLHttpRequest();x.open('GET','hero/'+encodeURIComponent(g.i),false);x.send();return x.status+' '+x.responseText.length+' '+g.k+' '+(g.h>0)})()" % json.dumps(n))
ev("Thor.gamesDo('art','title')"); r = until(lambda: str(hero('Tetris')).startswith('200') and str(hero('Super Mario Odyssey')).startswith('200'), 90, 3); print('\n'.join(l for l in log().splitlines() if l.startswith('games: large'))[-600:])
check('a title screen is fetched when asked', str(hero('Tetris')).startswith('200') and ' t true' in str(hero('Tetris')), str(hero('Tetris'))); check('a Switch game gets the banner of the store', str(hero('Super Mario Odyssey')).startswith('200') and ' b true' in str(hero('Super Mario Odyssey')), str(hero('Super Mario Odyssey')))
ev("(()=>{dem.set.open('look');document.querySelector('[data-t=Showcase]').click();dem.set.keepIt();dem.set.close()})(),1"); time.sleep(4)
ev("dem.pick(dem.slots.findIndex(t=>t&&t.L==='gb')),1"); time.sleep(1); ev("dem.press('a'),1")
check('Showcase: it fills the top screen', until(lambda: ev("(m=>!!m&&m.naturalWidth>0&&!document.getElementById('sc').hidden)(document.querySelector('#sc .pl.on img'))", 'top') is True, 25, 1), str(ev("document.getElementById('sc').className+' '+document.getElementById('sctt').textContent", 'top')))
ev("dem.press('b'),1"); time.sleep(1); ev("dem.pick(dem.slots.findIndex(t=>t&&t.L==='switch')),1"); time.sleep(4); shot('g8-showcase')
ev("dem.press('a'),1"); time.sleep(1); ev("dem.pick(dem.slots.find(t=>t&&t.L==='switch').f.findIndex(t=>t&&t.n==='Harbor of Kites')),1"); time.sleep(4); shot('g9-cover'); ev("dem.press('b'),1"); time.sleep(1)
ev("Thor.gamesDo('noart')"); check('and taken off the device again', until(lambda: str(hero('Tetris')).startswith('404'), 20), str(hero('Tetris')))
ev("(()=>{dem.set.open('look');document.querySelector('[data-t=White]').click();dem.set.keepIt();dem.set.close()})(),1"); time.sleep(3)
opn('switch', 'Nothing'); time.sleep(3); shot('g5-switch'); ev("dem.press('b'),1")
# a screen whose density changes, or that starts with the wrong one: the page must still fit
real = lambda w='bot': ev("innerWidth*devicePixelRatio*visualViewport.scale", w); wide = lambda w='bot': ev("document.getElementById(new URLSearchParams(location.search).get('screen')).clientWidth*devicePixelRatio", w)
print('SIZE at first', real(), real('top'), wide(), wide('top')); check('both pages fit their screens', abs(wide() - 1240) < 12 and abs(wide('top') - 1920) < 16)
for d in (367, 480, 320, 420):
    sh(f'wm density {d} -d {second}'); time.sleep(1); print('SIZE', d, 'after a second', real(), wide())
    ok_ = until(lambda: abs(wide() - 1240) < 12, 25); check(f'bottom fits after its density became {d}', ok_, f'{real()} {wide()} {sh("dumpsys display | grep -c DisplayDeviceInfo").strip()}')
for d in (420, 367):
    sh(f'wm density {d}'); time.sleep(1); print('SIZE top', d, real('top'), wide('top'), real(), wide())
    check(f'both fit after the top became {d}', until(lambda: abs(wide('top') - 1920) < 16 and abs(wide() - 1240) < 12, 25), f"{real('top')} {wide('top')} {real()} {wide()}")
print('\n'.join(l for l in log().splitlines() if 'density' in l or 'wrong size' in l)[-2500:])
shot('g7-fits')
# restart
sh(f'am force-stop {PKG}'); time.sleep(1); key(HOME); until(lambda: 'bot: ready' in log(), 60); time.sleep(8)
check('all there after a restart', 'Riddle Train' in str(F()) and 'Harbor of Kites' in str(F()), str(F())); shot('g6-restart')
n = len(said()); sh('am force-stop dev.nxnative.android.peanuts'); opn('switch', 'Harbor of Kites'); check('and still plays', until(lambda: len(said()) > n, 25) and 'READ=NUP-HARBOR' in said()[-1], (said() or [''])[-1][:200]); home()
ev("dem.CK.start(),1"); r = until(lambda: ev("document.getElementById('ck').className") == 'fin', 240, 3); t = str(ev("document.getElementById('ckl').innerText")).replace('\n', ' | ')
check('the check-up agrees', r and 'Games' in t and 'put back' not in t, t[:900]); key(A, second); time.sleep(2)
# removing
after = sh('find /sdcard/ROMs -type f | sort | xargs -d "\\n" md5sum')
lines_ = lambda s: {l for l in s.splitlines() if 'Night Ferry' not in l and 'Riddle Train' not in l}
check('not one of your files was touched', lines_(before) == lines_(after), str(lines_(before) ^ lines_(after))[:300])
rs = str(ev("JSON.stringify(Thor.games().roots)")); root = ((json.loads(rs) if rs.startswith('[') else []) or [{'u': ''}])[0]['u']; ev(f"Thor.gamesDo('drop',{json.dumps(root)})")
check('taking the folder off clears the menu', until(lambda: F() == '[]', 20), str(F())); check('and keeps the files', 'NSP-HARBOR' in sh('cat "/sdcard/ROMs/switch/Harbor of Kites [0100ABCD00010000][v0].nsp"'))
check('no access to all files was asked', 'MANAGE_EXTERNAL_STORAGE' not in sh(f'dumpsys package {PKG}'))
bad = [l for l in sh('logcat -d -b events | grep -E "am_anr|am_crash"').splitlines() if PKG in l]
check('never froze or crashed', not bad, str(bad)[:400])
check('no script errors', not re.search(r'Error: |mistake', log()), str(re.findall(r'.*(?:Error: |mistake).*', log())[:3]))
print('LOG', '\nLOG '.join(l[:260] for l in log().splitlines() if 'state' not in l and not l.startswith('---'))[-6000:], flush=True)
good = sum(o for _, o in results); print(good, 'of', len(results), flush=True)
import base64
for n in shots:
    try:
        im = Image.open(f'{OUT}/{n}.png').convert('RGB'); im.thumbnail((720, 405)); b = io.BytesIO(); im.save(b, 'JPEG', quality=50); time.sleep(1.5); print('SHOT', n, base64.b64encode(b.getvalue()).decode(), flush=True)
    except Exception as e:
        print('no picture', n, e, flush=True)
sys.exit(0 if good == len(results) else 1)
