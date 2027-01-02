#!/usr/bin/env python3
"""Prints what AppCode needs for one version of the YouTube app: python3 -I patch.py YouTube.apk

Every place is an offset in classes.dex. dexopt keeps the layout and the signature of the file, so the same places are
right in the optimised copy on the phone.
"""
import struct
import sys
import zipfile

b = zipfile.ZipFile(sys.argv[1]).read('classes.dex')
u4 = lambda o: struct.unpack_from('<I', b, o)[0]
u2 = lambda o: struct.unpack_from('<H', b, o)[0]
h = lambda n: struct.pack('<H', n)


def uleb(o):
    r = s = 0
    while True:
        c = b[o]
        o += 1
        r |= (c & 127) << s
        s += 7
        if c < 128:
            return r, o


def string_at(i):
    n, o = uleb(u4(u4(60) + 4 * i))
    return o


S = [b[string_at(i):b.index(b'\0', string_at(i))].decode('utf8', 'replace') for i in range(u4(56))]
T = [S[u4(u4(68) + 4 * i)] for i in range(u4(64))]


def proto(i):
    o = u4(76) + 12 * i
    p = u4(o + 8)
    return '(' + ''.join(T[u2(p + 4 + 2 * k)] for k in range(u4(p) if p else 0)) + ')' + T[u4(o + 4)]


F = {(T[u2(u4(84) + 8 * i)], S[u4(u4(84) + 8 * i + 4)]): i for i in range(u4(80))}
M = [(T[u2(u4(92) + 8 * i)], S[u4(u4(92) + 8 * i + 4)], proto(u2(u4(92) + 8 * i + 2))) for i in range(u4(88))]
m = lambda *k: h(M.index(k))
t = lambda n: h(T.index(n))

# Every method with code: name -> where that code is
CODE = {}
for c in range(u4(96)):
    o = u4(u4(100) + 32 * c + 24)
    if not o:
        continue
    n = []
    for _ in range(4):
        v, o = uleb(o)
        n.append(v)
    for _ in range(2 * (n[0] + n[1])):
        o = uleb(o)[1]
    i = 0
    for k in range(n[2] + n[3]):
        d, o = uleb(o)
        i = d if k == n[2] else i + d
        o = uleb(o)[1]
        v, e = uleb(o)
        if v:
            CODE[M[i]] = v
        o = e

STR, OBJ, CLS, LOADER = 'Ljava/lang/String;', 'Ljava/lang/Object;', 'Ljava/lang/Class;', 'Ljava/lang/ClassLoader;'
DEX = 'Ldalvik/system/DexClassLoader;'
out = []

# 1. Three texts of a test server of Google's that nobody else can reach.
texts = ['/data/local/ple/youtube-fix.jar', '/data/data/com.google.android.youtube', 'net.ple.ytfix.Start']
spare = ['https://www.youtube.com/api/loungedev/' + x for x in ('bc/bind/', 'pairing/', 'screens/')]
for new, old in zip(texts, spare):
    i = S.index(old)
    assert len(new) < len(old) < 128
    out.append((u4(u4(60) + 4 * i), (bytes([len(new)]) + new.encode() + b'\0').hex()))
ids = [h(S.index(x)) for x in spare]

# 2. Load our jar. Written over a method of a settings screen for Google's staff.
spot = CODE[next(k for k in CODE if k[1] == 'getExperimentIdPreferenceSummary')]
load = b''.join([
    b'\x12\x00', b'\x12\x01', b'\x12\x02', b'\x12\x03',   # v0..v3 = null: the garbage collector goes by the old method's tables
    b'\x1c\x04' + t(next(k for k in CODE if k[1] == 'getExperimentIdPreferenceSummary')[0]),   # const-class v4
    b'\x6e\x10' + m(CLS, 'getClassLoader', '()' + LOADER) + b'\x04\x00', b'\x0c\x04',
    b'\x1a\x01' + ids[0], b'\x1a\x02' + ids[1],
    b'\x22\x00' + t(DEX),                                 # new DexClassLoader(v1, v2, null, v4)
    b'\x70\x54' + m(DEX, '<init>', '(' + STR * 3 + LOADER + ')V') + b'\x10\x32',
    b'\x1a\x01' + ids[2],
    b'\x6e\x20' + m(DEX, 'loadClass', '(' + STR + ')' + CLS) + b'\x10\x00', b'\x0c\x00',
    b'\x6e\x10' + m(CLS, 'newInstance', '()' + OBJ) + b'\x00\x00',
    b'\x0e\x00'])                                         # return
n = len(load) // 2
new = struct.pack('<HHHHII', 5, 1, 5, 1, 0, n) + load + b'\0\0' * (n & 1)
# Whatever goes wrong in there, return: the app then starts as it was.
new += struct.pack('<IHH', 0, n - 1, 1) + bytes([1, 0, n - 1])
# The next method starts at a multiple of four.
assert n < 128 and u2(spot + 2) == 1 and len(new) <= (16 + 2 * u4(spot + 12) + 3) // 4 * 4
out.append((spot, new.hex()))

# 3. Where the app makes its HTTP client: take ours when it is there. The first lines only write to the log.
HC = 'Lorg/apache/http/client/HttpClient;'
make = [k for k in CODE if k[2].endswith('IIZ)' + HC) and k[2].startswith('(' + STR)]
assert len(make) == 1, make
body = CODE[make[0]] + 16
hook = b''.join([
    b'\x62\x00' + h(F[('Lorg/chromium/base/ApplicationStatus;', 'a')]),          # sget-object v0
    b'\x20\x01' + t(HC), b'\x38\x01\x03\x00', b'\x11\x00'])                       # if (v0 instanceof HttpClient) return v0
log = [i for i in range(0, 80, 2) if b[body + i] == 0x71 and M[u2(body + i + 2)][2] == '(' + STR + ')V'][0] + 6
# etk.a() stays out as well: it throws when Google Play services did not bring their own TLS.
assert len(hook) <= log and b[body] == 0x6e
out.append((body, (hook + b'\0\0' * ((log - len(hook)) // 2)).hex()))

# 4. The oldest version Google still allows and the one it advises: 0.
for name in ('min_app_version_5_7', 'target_app_version_5_7'):
    asks = b'\x1a\x00' + h(S.index(name)) + b'\x12\x01'     # const-string v0, name; const/4 v1, 0
    at = [v + 16 for v in CODE.values() if b[v + 16:v + 22] == asks]
    assert len(at) == 1
    out.append((at[0], '12000f00'))                         # const/4 v0, 0; return v0

# 5. Call 2 from the app's onCreate, in place of Application.onCreate(), which does nothing.
app = [CODE[k] for k in CODE if k[1] == 'onCreate' and k[2] == '()V' and not k[0].startswith('Lorg/')
       and any(T[u4(u4(100) + 32 * c)] == k[0] and T[u4(u4(100) + 32 * c + 8)] == 'Landroid/app/Application;'
               for c in range(u4(96)))]
assert len(app) == 1
code = app[0]
this = u2(code) - 1
assert M[u2(code + 18)] == ('Landroid/app/Application;', 'onCreate', '()V')
assert b[code + 16:code + 18] == b'\x6f\x10' and u2(code + 20) == this
out.append((code + 16, (b'\x71\x10' + h(next(i for i, k in enumerate(M) if k[1] == 'getExperimentIdPreferenceSummary'))
                        + h(this)).hex()))

print('"%s",' % b[12:32].hex())
for o, x in out:
    print('"%d:%s",' % (o, x))
