"""Builds app/src/main/assets/covers/switch.txt: number, store icon, name and store banner of every Switch game, from the titledb project's lists.
Run: python3 tools/switch_covers.py US.en.json GB.en.json JP.ja.json   (from https://github.com/blawar/titledb, best first)"""
import json, os, re, sys

out = {}
for f in sys.argv[1:]:
    for x in json.load(open(f)).values():
        i, u, n = (x.get('id') or '').lower(), x.get('iconUrl') or '', re.sub(r'\s+', ' ', x.get('name') or '').strip()
        m = re.fullmatch(r'https://img-eshop\.cdn\.nintendo\.net/i/([0-9a-f]{64})\.jpg', u)
        if m and n and i.endswith('000') and len(i) == 16 and i not in out:
            w = re.fullmatch(r'https://img-eshop\.cdn\.nintendo\.net/i/([0-9a-f]{64})\.jpg', x.get('bannerUrl') or '')
            out[i] = (m[1], n + ('\t' + w[1] if w else ''))
p = os.path.dirname(os.path.abspath(__file__)) + '/../app/src/main/assets/covers/switch.txt'
open(p, 'w').write('https://img-eshop.cdn.nintendo.net/i/\n' + ''.join(f'{i}\t{h}\t{n}\n' for i, (h, n) in sorted(out.items())))
print(len(out))
