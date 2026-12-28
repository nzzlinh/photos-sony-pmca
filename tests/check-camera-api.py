#!/usr/bin/env python3
"""Check an APK's own classes against a camera's real framework, not the compile-time stubs.

Usage: check-camera-api.py APK DEXDUMP FRAMEWORK_DIR
FRAMEWORK_DIR holds the .odex files of an unpacked camera firmware (system/framework).
Exits 1 when an app class extends, implements or calls something the camera lacks.
"""
import glob, re, struct, subprocess, sys

OWN = ('Lorg/bostwickenator/', 'Lcom/github/ma1co/')
# Calls guarded by an SDK version check.
GUARDED = ('checkSelfPermission', 'requestPermissions', 'onRequestPermissionsResult')

def definitions(path):
    """class -> (superclass, interfaces, members) for a dex or odex file."""
    b = open(path, 'rb').read()
    if b[:3] == b'dey':
        b = b[struct.unpack_from('<I', b, 8)[0]:]
    u = lambda o: struct.unpack_from('<I', b, o)[0]
    h = lambda o: struct.unpack_from('<H', b, o)[0]
    def leb(o):
        r = s = 0
        while True:
            c = b[o]; o += 1; r |= (c & 127) << s; s += 7
            if c < 128: return r, o
    ns, so, nt, to, _, po, _, fo, _, mo, nc, co = [u(0x38 + 4 * i) for i in range(12)]
    st = []
    for i in range(ns):
        _, o = leb(u(so + 4 * i)); st.append(b[o:b.index(0, o)].decode('utf8', 'replace'))
    ty = [st[u(to + 4 * i)] for i in range(nt)]
    types = lambda o: [ty[h(o + 4 + 2 * k)] for k in range(u(o))] if o else []
    proto = lambda i: '(' + ''.join(types(u(po + 12 * i + 8))) + ')' + ty[u(po + 12 * i + 4)]
    out = {}
    for i in range(nc):
        c = co + 32 * i; members = set(); data = u(c + 24)
        if data:
            counts = []; o = data
            for _ in range(4): v, o = leb(o); counts.append(v)
            for k in range(4):
                x = 0
                for _ in range(counts[k]):
                    v, o = leb(o); x += v; _, o = leb(o)
                    if k < 2: members.add(st[u(fo + 8 * x + 4)] + ':' + ty[h(fo + 8 * x + 2)])
                    else:
                        _, o = leb(o); members.add(st[u(mo + 8 * x + 4)] + ':' + proto(h(mo + 8 * x + 2)))
        sup = u(c + 8)
        out[ty[u(c)]] = (None if sup == 0xffffffff else ty[sup], types(u(c + 12)), members)
    return out

def main(apk, dexdump, framework):
    camera = {}
    for path in glob.glob(framework + '/*.odex'): camera.update(definitions(path))
    text = subprocess.run([dexdump, '-d', apk], capture_output=True, text=True, errors='replace').stdout
    app, uses = {}, {}
    for block in re.split(r'\n(?=Class #\d+)', text):
        m = re.search(r"Class descriptor  : '([^']+)'", block)
        if not m: continue
        sup = re.search(r"Superclass        : '([^']+)'", block)
        faces = re.findall(r"^    #\d+ +: '(L[^']+;)'", block, re.M)
        names = set(a + ':' + t for a, t in re.findall(r"name +: '([^']+)'\n +type +: '([^']+)'", block))
        app[m.group(1)] = (sup and sup.group(1), faces, names)
        if m.group(1).startswith(OWN):
            uses[m.group(1)] = set(re.findall(r'(L[\w/$]+;)\.([\w$<>]+:\S+) // (?:method|field)@', block))
    known = dict(camera); known.update(app)
    def has(cls, member):
        if cls not in known: return False
        sup, faces, members = known[cls]
        return member in members or any(has(c, member) for c in ([sup] if sup else []) + faces)
    problems = set(); checked = 0
    for cls, refs in uses.items():
        for parent in [app[cls][0]] + app[cls][1]:
            if parent not in known: problems.add('%s cannot load: %s is missing' % (cls, parent))
        for target, member in refs:
            checked += 1
            if member.split(':')[0] not in GUARDED and not has(target, member):
                problems.add('%s uses missing %s.%s' % (cls, target, member))
    print('\n'.join(sorted(problems)))
    print('%d app classes, %d references, %d camera classes, %d problems' % (len(uses), checked, len(camera), len(problems)))
    return bool(problems) or not uses or not camera

if __name__ == '__main__':
    sys.exit(main(*sys.argv[1:4]))
