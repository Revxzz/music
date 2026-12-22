#!/usr/bin/env python3
"""dexxref.py — Xref: kelas di luar androidx.compose.animation.* yang mereferensikan
tipe animation (struktural: superclass/interface/field/method signature,
dan kode: invoke/field/type refs via decode instruksi Dalvik).

Pakai: unzip -o app-arm64-v8a-debug.apk classes.dex classes2.dex
       python3 dexxref.py classes.dex classes2.dex
       (lihat docs/analysis/COMPOSE-SIZE-AUDIT-2026-12-22.md untuk dexmap.py)

Validasi: panjang decode tiap method harus == insns_size; yang gagal
dihitung dan dilaporkan, bukan disembunyikan.
"""
import struct, sys
from collections import defaultdict

def uleb(data, off):
    r = 0; s = 0
    while True:
        b = data[off]; off += 1
        r |= (b & 0x7f) << s
        if not (b & 0x80): return r, off
        s += 7

def parse_dex(path):
    d = open(path, 'rb').read()
    (magic, checksum, sig, file_size, header_size, endian, link_size, link_off,
     map_off, string_ids_size, string_ids_off, type_ids_size, type_ids_off,
     proto_ids_size, proto_ids_off, field_ids_size, field_ids_off,
     method_ids_size, method_ids_off, class_defs_size, class_defs_off,
     data_size, data_off) = struct.unpack('<8sI20s20I', d[:112])
    strings = []
    for i in range(string_ids_size):
        off = struct.unpack_from('<I', d, string_ids_off + 4*i)[0]
        _, p = uleb(d, off)
        end = d.index(b'\x00', p)
        strings.append(d[p:end].decode('utf-8', 'replace'))
    types = []
    for i in range(type_ids_size):
        idx = struct.unpack_from('<I', d, type_ids_off + 4*i)[0]
        types.append(strings[idx])
    protos = []
    for i in range(proto_ids_size):
        off = proto_ids_off + 12*i
        _, ret, params_off = struct.unpack_from('<III', d, off)
        params = []
        if params_off:
            sz = struct.unpack_from('<I', d, params_off)[0]
            params = [struct.unpack_from('<H', d, params_off+4+2*j)[0] for j in range(sz)]
        protos.append((ret, params))
    fields = []
    for i in range(field_ids_size):
        c, t, n = struct.unpack_from('<HHI', d, field_ids_off + 8*i)
        fields.append((c, t, n))
    methods = []
    for i in range(method_ids_size):
        c, p, n = struct.unpack_from('<HHI', d, method_ids_off + 8*i)
        methods.append((c, p, n))

    # opcode -> (panjang unit, jenis ref) ; ref: None|'type'|'field'|'method'|'string'
    L = {}
    for op in range(0x00, 0x100):
        L[op] = (1, None)  # default: 1 unit, desync akan ketahuan di validasi
    for op, ln in [(0x02,2),(0x03,3),(0x05,2),(0x06,3),(0x08,2),(0x09,3),
                   (0x13,2),(0x14,3),(0x15,2),(0x16,2),(0x17,3),(0x18,5),(0x19,2),
                   (0x1a,2),(0x1b,3),(0x1c,2),(0x1f,2),(0x20,2),(0x22,2),(0x23,2),
                   (0x24,3),(0x25,3),(0x26,3),(0x29,2),(0x2a,3),(0x2b,3),(0x2c,3),
                   (0x2d,2),(0x2e,2),(0x2f,2),(0x30,2),(0x31,2)]:
        L[op] = (ln, None)
    for op in range(0x32, 0x3e): L[op] = (2, None)
    for op in range(0x44, 0x52): L[op] = (2, None)
    for op in range(0x52, 0x60): L[op] = (2, 'field')
    for op in range(0x60, 0x6e): L[op] = (2, 'field')
    for op in range(0x6e, 0x73): L[op] = (3, 'method')
    for op in range(0x74, 0x79): L[op] = (3, 'method')
    for op in range(0x90, 0xa6): L[op] = (2, None)
    for op in range(0xd0, 0xe3): L[op] = (2, None)
    L[0x1a] = (2, 'string'); L[0x1b] = (3, 'string')
    L[0x1c] = (2, 'type'); L[0x1f] = (2, 'type'); L[0x20] = (2, 'type')
    L[0x22] = (2, 'type'); L[0x23] = (2, 'type')
    L[0x24] = (3, 'type'); L[0x25] = (3, 'type')
    L[0xee] = (3, None); L[0xef] = (3, None)
    L[0xfa] = (4, 'method'); L[0xfb] = (3, None); L[0xfc] = (3, None)
    L[0xfd] = (2, None); L[0xfe] = (2, None)

    def pkg(t):
        # 'Landroidx/compose/animation/core/Animatable;' -> 'androidx.compose.animation.core'
        if t.startswith('L') and t.endswith(';'):
            t = t[1:-1]
        return t.replace('/', '.').rsplit('.', 1)[0] if '.' in t.replace('/', '.') else t

    def is_anim(t):
        return t.startswith('Landroidx/compose/animation/')

    refs = defaultdict(set)   # paket pemakai -> set kelas pemakai
    ref_classes = defaultdict(set)  # kelas animation yang dirujuk -> set kelas pemakai
    bad = 0; methods_total = 0; methods_with_code = 0

    for ci in range(class_defs_size):
        off = class_defs_off + 32*ci
        class_idx, _, _, _, _, _, class_data_off, _ = struct.unpack_from('<8I', d, off)
        cls = types[class_idx]
        if is_anim(cls):
            continue
        # --- struktural: superclass + interfaces ---
        # class_def: class_idx, access, superclass_idx, interfaces_off, source_file, annotations, class_data, static_values
        vals = struct.unpack_from('<8I', d, off)
        super_idx = vals[2]; ifaces_off = vals[3]
        struct_types = []
        if super_idx != 0xFFFFFFFF:
            struct_types.append(types[super_idx])
        if ifaces_off:
            sz = struct.unpack_from('<I', d, ifaces_off)[0]
            for j in range(sz):
                struct_types.append(types[struct.unpack_from('<H', d, ifaces_off+4+2*j)[0]])
        for t in struct_types:
            if is_anim(t):
                refs[pkg(cls)].add(cls); ref_classes[t].add(cls)
        if not class_data_off:
            continue
        # class_data: static_fields, instance_fields, direct_methods, virtual_methods
        p2 = class_data_off
        counts = []
        for _ in range(4):
            c, p2 = uleb(d, p2); counts.append(c)
        fidx = 0
        for si, n in enumerate((counts[0], counts[1])):
            if si == 1:
                fidx = 0  # instance_fields punya running index sendiri
            for _ in range(n):
                diff, p2 = uleb(d, p2); _, p2 = uleb(d, p2)
                fidx += diff
                t = types[fields[fidx][1]]
                if is_anim(t):
                    refs[pkg(cls)].add(cls); ref_classes[t].add(cls)
        midx = 0
        code_offs = []
        for si, n in enumerate((counts[2], counts[3])):
            if si == 1:
                midx = 0  # virtual_methods punya running index sendiri
            for _ in range(n):
                diff, p2 = uleb(d, p2); _, p2 = uleb(d, p2)
                code_off, p2 = uleb(d, p2)
                midx += diff
                if code_off:
                    code_offs.append((midx, code_off))
        for midx2, coff in code_offs:
            methods_total += 1
            c, pr, _ = methods[midx2]
            ret, params = protos[pr]
            for ti in [ret] + params:
                t = types[ti]
                if is_anim(t):
                    refs[pkg(cls)].add(cls); ref_classes[t].add(cls)
            # code_item: registers(2) ins(2) outs(2) tries(2) debug(4) insns_size(4)
            registers_size, ins_size, outs_size, tries_size, debug_info_off, insns_size = struct.unpack_from('<HHHHII', d, coff)
            methods_with_code += 1
            insns = struct.unpack_from('<%dH' % insns_size, d, coff + 16)
            i = 0
            while i < insns_size:
                unit = insns[i]
                op = unit & 0xff
                if op == 0x00 and (unit >> 8) in (1, 2, 3):
                    kind = unit >> 8
                    if kind == 1:  # packed-switch
                        sz = insns[i+1]
                        i += 4 + 2*sz
                    elif kind == 2:  # sparse-switch
                        sz = insns[i+1]
                        i += 2 + 4*sz
                    else:  # fill-array-data
                        w = insns[i+1]
                        sz = insns[i+2] | (insns[i+3] << 16)
                        i += 4 + (sz*w + 1)//2
                    continue
                ln, ref = L.get(op, (1, None))
                if ref == 'method':
                    # 35c/3rc: method ref di unit i+1; 45cc (invoke-polymorphic):
                    # method ref juga di unit i+1 (16-bit) — cukup untuk xref ini.
                    mid = insns[i+1] if ln in (3, 4) else 0
                    if mid < len(methods):
                        t = types[methods[mid][0]]
                        if is_anim(t):
                            refs[pkg(cls)].add(cls); ref_classes[t].add(cls)
                elif ref == 'field':
                    fid = insns[i+1]
                    if fid < len(fields):
                        t = types[fields[fid][1]]
                        if is_anim(t):
                            refs[pkg(cls)].add(cls); ref_classes[t].add(cls)
                        tc = types[fields[fid][0]]
                        if is_anim(tc):
                            refs[pkg(cls)].add(cls); ref_classes[tc].add(cls)
                elif ref == 'type':
                    tid = insns[i+1]
                    if tid < len(types):
                        t = types[tid]
                        if is_anim(t):
                            refs[pkg(cls)].add(cls); ref_classes[t].add(cls)
                i += ln
            if i != insns_size:
                bad += 1
    print(f'methods_with_code={methods_with_code} decode_mismatch={bad}')
    print('\nPemakai animation per paket (kelas di luar androidx.compose.animation):')
    for p in sorted(refs, key=lambda p: -len(refs[p])):
        print(f'  {p}: {len(refs[p])} kelas')
    print('\nContoh kelas pemakai per paket (maks 8):')
    for p in sorted(refs, key=lambda p: -len(refs[p])):
        print(f'  {p}:')
        for c in sorted(refs[p])[:8]:
            print(f'    - {c}')
    print(f'\nTotal kelas pemakai: {sum(len(v) for v in refs.values())}; kelas animation berbeda yang dirujuk: {len(ref_classes)}')
    return refs

if __name__ == '__main__':
    allrefs = defaultdict(set)
    for path in sys.argv[1:]:
        print(f'### {path}')
        r = parse_dex(path)
        for k, v in r.items():
            allrefs[k] |= v
    print('\n== GABUNGAN ==')
    for p in sorted(allrefs, key=lambda p: -len(allrefs[p])):
        print(f'  {p}: {len(allrefs[p])} kelas')
