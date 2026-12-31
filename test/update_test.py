"""Somebody with 2.2.21, signed with the old key, gets the new version with the new key. Then a fake one, signed with the old key, is tried."""
import urllib.request as _u
_u.urlretrieve('https://github.com/DEM-WORLD/aynthorlauncher_3ds/releases/download/v2.2.21/DEM-OS-2.2.21.apk', 'old.apk')
src = open('test/thor_test.py').read()
NEW, FAKE = 'app/build/outputs/apk/release/app-release.apk', 'app/build/outputs/apk/release/fake.apk'
exec(src[:src.index("time.sleep(8)\nshot('01-start')")].replace(NEW, 'old.apk'))
i = src.index("import urllib.request"); exec(src[i:src.index("\n\n\n", src.index("def ev(js"))])


def put(f):
    r = subprocess.run(['adb', 'install', '-r', '-g', f], capture_output=True, text=True, timeout=240)
    return (r.stdout + r.stderr).strip()


ver = lambda: (re.search(r'versionName=(\S+)', sh('dumpsys package ' + PKG)) or ['', ''])[1]
key_ = lambda: sh(f'dumpsys package {PKG} | grep -iE "signatures=|PackageSignatures"').strip()[:300]
check('starts from the released 2.2.21', ver() == '2.2.21', ver()); print('   ', key_())
until(lambda: ev("dem.s.t") and 'ERR' not in str(ev("dem.s.t")), 60)
ev("dem.theme('Cinema');dem.put('dkz',31);dem.put('dkn',5);dem.allHome();dem.addW('clock');0"); time.sleep(2)
was = ev("JSON.stringify([dem.s.t,dem.s.dkz,dem.s.dkn,dem.slots.filter(Boolean).map(t=>t.w||t.i||t.n)])"); time.sleep(8)

r = put(NEW); check('Android takes the update with the new key', 'Success' in r, r[-300:])
check('and it is the new version', ver() not in ('', '2.2.21'), ver()); print('   ', key_())
adb('logcat', '-c'); key(HOME)
check('it starts on both screens', until(lambda: 'top: ready' in log() and 'bot: ready' in log(), 90))
until(lambda: 'ERR' not in str(ev("dem.s.t")), 40); time.sleep(3)
now = ev("JSON.stringify([dem.s.t,dem.s.dkz,dem.s.dkn,dem.slots.filter(Boolean).map(t=>t.w||t.i||t.n)])"); check('settings and menu are still there', was and was == now and 'Cinema' in was and '31' in was and 'clock' in was, f'{str(was)[:200]} -> {str(now)[:200]}')

r = put(FAKE); check('a fake update signed with the old key is refused', 'Success' not in r and re.search('UPDATE_INCOMPATIBLE|signatures do not match', r), r[-300:])
check('and nothing changed', 'ERR' not in str(ev("dem.s.t")), ver())

check('the menu lets in nothing from outside', ev("!!document.querySelector('meta[http-equiv=Content-Security-Policy]')") is True)
ev("self.P=0;const x_=document.createElement('div');x_.innerHTML='<img src=x onerror=\"self.P=1\">';document.body.append(x_)"); time.sleep(2)
check('code smuggled into a name does not run', ev("self.P") == 0, str(ev("self.P")))
ev("self.Q='';try{const w_=new WebSocket('wss://echo.websocket.org');w_.onopen=()=>Q='out';w_.onerror=()=>Q='no'}catch(e){Q='no'}"); time.sleep(4)
check('nothing can be sent out from the page', ev("self.Q") == 'no', str(ev("self.Q")))
check('only known pages can be opened', ev("ThorN.link('https://example.com')") is False and ev("ThorN.link('http://ko-fi.com/drdem')") is False)
flags = sh('dumpsys package ' + PKG); check('debugging is off in the app', 'DEBUGGABLE' not in flags)
bad = [l for l in sh('logcat -d -b events | grep -E "am_crash"').splitlines() if PKG in l]; check('no crash', not bad, str(bad)[:300])
good = sum(o for _, o in results); print(good, 'of', len(results), flush=True)
adb('uninstall', PKG); time.sleep(3)
sys.exit(0 if good == len(results) else 1)
