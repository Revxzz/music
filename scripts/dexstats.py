#!/usr/bin/env python3
"""Parse a .dex file; report per-package class/method counts and code bytes.
Usage: dexstats.py classes.dex [classes2.dex ...]
Code bytes per method = 16 (code_item header) + insns_size*2 (+tries/debug
ignored; small). This attributes real dex bytes, not estimates from counts.
"""
import struct, sys
from collections import defaultdict

def uleb(data, off):
    r = 0; s = 0
    while True:
        b = data[off]; off += 1
        r |= (b & 0x7f) << s
        if not (b & 0x80): break
        s += 7
    return r, off

def parse(path):
    d = open(path, 'rb').read()
    def u32(o): return struct.unpack_from('<I', d, o)[0]
    (string_ids_size, string_ids_off, type_ids_size, type_ids_off,
     method_ids_size, method_ids_off, class_defs_size, class_defs_off) = (
        u32(56), u32(60), u32(64), u32(68),
        u32(88), u32(92), u32(96), u32(100))
    strings = []
    for i in range(string_ids_size):
        off = struct.unpack_from('<I', d, string_ids_off + 4*i)[0]
        _, o = uleb(d, off)
        end = d.index(b'\x00', o)
        strings.append(d[o:end].decode('utf-8', 'replace'))
    types = []
    for i in range(type_ids_size):
        idx = struct.unpack_from('<I', d, type_ids_off + 4*i)[0]
        types.append(strings[idx])
    # method_ids: class_idx(2), proto_idx(2), name_idx(4)
    methods = []
    for i in range(method_ids_size):
        ci, pi, ni = struct.unpack_from('<HHI', d, method_ids_off + 8*i)
        methods.append((ci, pi, ni))
    pkg = defaultdict(lambda: [0, 0, 0])  # classes, methods, code_bytes
    total_code = 0
    for i in range(class_defs_size):
        (cidx, access, super_idx, if_off, src_idx, ann_off,
         class_data_off, static_off) = struct.unpack_from('<8I', d, class_defs_off + 32*i)
        desc = types[cidx]
        p = desc[1:].rsplit('/', 1)[0].replace('/', '.') if '/' in desc[1:] else '(default)'
        pkg[p][0] += 1
        if class_data_off == 0:
            continue
        off = class_data_off
        n_static, off = uleb(d, off)
        n_inst, off = uleb(d, off)
        n_direct, off = uleb(d, off)
        n_virtual, off = uleb(d, off)
        # static fields
        for _ in range(n_static):
            _, off = uleb(d, off); _, off = uleb(d, off)
        for _ in range(n_inst):
            _, off = uleb(d, off); _, off = uleb(d, off)
        for _ in range(n_direct + n_virtual):
            midx, off = uleb(d, off)
            _, off = uleb(d, off)  # access_flags
            code_off, off = uleb(d, off)
            pkg[p][1] += 1
            if code_off:
                regs, ins, outs, tries, dbg, insns = struct.unpack_from('<HHHHII', d, code_off)
                cb = 16 + insns * 2
                pkg[p][2] += cb
                total_code += cb
    return pkg, total_code, class_defs_size, method_ids_size

tot = defaultdict(lambda: [0, 0, 0])
grand_code = 0; grand_cls = 0; grand_meth = 0
for path in sys.argv[1:]:
    pkg, code, ncls, nmeth = parse(path)
    grand_code += code; grand_cls += ncls; grand_meth += nmeth
    for p, v in pkg.items():
        for j in range(3):
            tot[p][j] += v[j]

print(f"TOTAL classes={grand_cls} methods={grand_meth} code_bytes={grand_code}")
print(f"{'package':55s} {'cls':>5} {'mth':>6} {'codeB':>10}")
for p, v in sorted(tot.items(), key=lambda kv: -kv[1][2]):
    if v[2] > 0 or v[0] > 0:
        print(f"{p:55s} {v[0]:5d} {v[1]:6d} {v[2]:10d}")
# okhttp/okio summary
for pat in ('okhttp3', 'okio'):
    c = sum(v[0] for p, v in tot.items() if p == pat or p.startswith(pat + '.'))
    m = sum(v[1] for p, v in tot.items() if p == pat or p.startswith(pat + '.'))
    b = sum(v[2] for p, v in tot.items() if p == pat or p.startswith(pat + '.'))
    print(f"SUM {pat}: classes={c} methods={m} code_bytes={b}")
