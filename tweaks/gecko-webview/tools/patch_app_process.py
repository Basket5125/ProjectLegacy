#!/usr/bin/env python3
"""Makes app_process load libP.so in place of libm.so (which it names but does not use), before
libandroid_runtime.so, so that our AndroidRuntime::start is found first. Same file size, nothing moves.
The tweak does the same on the phone in Java (ElfPatch); this copy is for trying things on an emulator.
Usage: patch_app_process.py <in> <out>"""
import struct, sys
b = bytearray(open(sys.argv[1], 'rb').read())
assert b[:5] == b'\x7fELF\x01', 'not a 32-bit ELF file'
phoff, = struct.unpack_from('<I', b, 28)
phsize, phnum = struct.unpack_from('<HH', b, 42)
ph = [struct.unpack_from('<8I', b, phoff + i * phsize) for i in range(phnum)]
def at(addr):
    for t, off, va, _, fs, *_ in ph:
        if t == 1 and va <= addr < va + fs: return addr - va + off
off, size = next((p[1], p[4]) for p in ph if p[0] == 2)
dyn = [(i, *struct.unpack_from('<II', b, i)) for i in range(off, off + size, 8)]
strtab = at(next(v for _, t, v in dyn if t == 5))
need = [(i, v, bytes(b[strtab + v:b.index(0, strtab + v)])) for i, t, v in dyn if t == 1]
names = [n for *_, n in need]
if b'libP.so' in names: sys.exit('already patched')
m = next(n for n in need if n[2] == b'libm.so')
rt = next(n for n in need if n[2] == b'libandroid_runtime.so')
b[strtab + m[1]:strtab + m[1] + 7] = b'libP.so'
if m[0] > rt[0]:
    struct.pack_into('<I', b, rt[0] + 4, m[1]); struct.pack_into('<I', b, m[0] + 4, rt[1])
open(sys.argv[2], 'wb').write(b)
