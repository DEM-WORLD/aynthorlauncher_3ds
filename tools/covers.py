"""Builds app/src/main/assets/covers/*.txt: the names of the box art in the libretro thumbnails collection.

The launcher ships only the names. A picture is downloaded when somebody presses "Get missing covers", from the exact
version of the collection the names were taken from. Run: python3 tools/covers.py /tmp/some-empty-folder
"""
import json, os, re, subprocess, sys

work, here = sys.argv[1], os.path.dirname(os.path.abspath(__file__)) + '/../app/src/main/assets/'
S = json.load(open(here + 'systems.json')); S = S if isinstance(S, list) else S.get('systems', S.get('sys'))
os.makedirs(here + 'covers', exist_ok=True)
bad = re.compile(r'\((?:[^)]*\b)?(demo|beta|proto|prototype|kiosk|sample|pirate|hack|aftermarket|program|test program)\b', re.I)
title = lambda n: re.sub(r'[^a-z0-9]', '', re.sub(r'\s*[\[(].*$', '', n).lower())
for s in S:
    if not s.get('art') or s['art'] == 'eshop': continue
    repo, d = s['art'].replace(' ', '_'), f"{work}/{s['id']}"
    if not os.path.isdir(d):
        subprocess.run(['git', 'clone', '-q', '--filter=blob:none', '--depth', '1', '--no-checkout', f'https://github.com/libretro-thumbnails/{repo}.git', d], check=True)
    sha = subprocess.check_output(['git', '-C', d, 'rev-parse', 'HEAD'], text=True).strip()
    real, links = {}, {}
    for l in subprocess.check_output(['git', '-C', d, 'ls-tree', '-z', 'HEAD:Named_Boxarts'], text=True).split('\0'):
        if not l.endswith('.png'): continue
        (mode, _, blob), n = l.split('\t')[0].split(), l.split('\t', 1)[1][:-4]
        if '\n' in n: continue
        (links if mode == '120000' else real).setdefault(title(n) or n, []).append((n, blob))
    out = []
    for t, l in real.items():
        good = [x for x in l if not bad.search(x[0])] or l
        seen = {}
        for n, b in sorted(good, key=lambda x: (len(x[0]), x[0])): seen.setdefault((b, n.split('(')[1][:4] if '(' in n else ''), n)
        out += seen.values()
    for t, l in links.items():
        if t not in real: out += [n for n, _ in l if not bad.search(n)][:3]
    open(f"{here}covers/{s['id']}.txt", 'w').write(f'{repo}/{sha}\n' + '\n'.join(sorted(out)) + '\n')
    print(s['id'], len(out))
