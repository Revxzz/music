#!/usr/bin/env python3
"""Minimal DEX parser: per-package class count + code bytes (insns*2).
No external deps. Usage: dexmap.py classes.dex [classes2.dex ...]
"""
import struct, sys, collections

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
    assert d[:3] == b'dex', path
    vals = struct.unpack_from('<20I', d, 0x38)
    (string_ids_size, string_ids_off, type_ids_size, type_ids_off,
     proto_ids_size, proto_ids_off, field_ids_size, field_ids_off,
     method_ids_size, method_ids_off, class_defs_size, class_defs_off,
     data_size, data_off) = vals[:14]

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

    # class_defs: class_idx, access_flags, superclass_idx, interfaces_off,
    # source_file_idx, annotations_off, class_data_off, static_values_off
    classes = []  # (descriptor, code_bytes, n_methods)
    for i in range(class_defs_size):
        cd = struct.unpack_from('<8I', d, class_defs_off + 32*i)
        class_idx, _, _, _, _, _, class_data_off, _ = cd
        desc = types[class_idx]
        code_bytes = 0; n_methods = 0
        if class_data_off:
            off = class_data_off
            _, off = uleb(d, off)  # static fields
            _, off = uleb(d, off)  # instance fields
            n_dm, off = uleb(d, off)
            n_vm, off = uleb(d, off)
            # skip fields
            for _ in range(0):
                pass
            # fields: static then instance, each (field_idx_diff, access_flags)
            # we need counts: re-read properly
            # (already consumed counts above; fields follow)
            # NOTE: counts consumed were static/instance field counts
            # but we overwrote them; redo:
            off = class_data_off
            n_sf, off = uleb(d, off); n_if, off = uleb(d, off)
            n_dm, off = uleb(d, off); n_vm, off = uleb(d, off)
            for _ in range(n_sf + n_if):
                _, off = uleb(d, off); _, off = uleb(d, off)
            n_methods = n_dm + n_vm
            for _ in range(n_methods):
                _, off = uleb(d, off)  # method_idx_diff
                _, off = uleb(d, off)  # access_flags
                code_off, off = uleb(d, off)
                if code_off:
                    (regs, ins_size, outs_size, tries_size) = struct.unpack_from('<4H', d, code_off)
                    (debug_info_off, insns_size) = struct.unpack_from('<2I', d, code_off + 8)
                    code_bytes += insns_size * 2
        classes.append((desc, code_bytes, n_methods))
    return classes

def bucket(desc):
    # Lpkg/sub/Cls; -> top-2 package segments, with compose grouping
    name = desc[1:-1]  # strip L ;
    parts = name.split('/')
    if name.startswith('androidx/compose/'):
        return 'androidx.compose.' + (parts[2] if len(parts) > 2 else '?')
    if name.startswith('androidx/'):
        return 'androidx.' + (parts[1] if len(parts) > 1 else '?')
    if name.startswith('com/musictoday'):
        return 'com.musictoday (app)'
    if len(parts) >= 2:
        return parts[0] + '.' + parts[1]
    return parts[0]

def main():
    tot_classes = 0; tot_code = 0
    agg = collections.defaultdict(lambda: [0, 0])
    for path in sys.argv[1:]:
        for desc, cb, nm in parse(path):
            b = bucket(desc)
            agg[b][0] += 1; agg[b][1] += cb
            tot_classes += 1; tot_code += cb
    print(f"TOTAL classes={tot_classes} code_bytes={tot_code} ({tot_code/1048576:.2f} MiB)")
    rows = sorted(agg.items(), key=lambda kv: -kv[1][1])
    print(f"{'package':45s} {'classes':>7s} {'code_B':>10s} {'code_MiB':>8s} {'share%':>6s}")
    for b, (n, cb) in rows:
        print(f"{b:45s} {n:7d} {cb:10d} {cb/1048576:8.2f} {100*cb/tot_code:6.1f}")

if __name__ == '__main__':
    main()
