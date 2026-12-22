#!/usr/bin/env python3
"""Ukur kontribusi dex/APK tiap modul AndroidX di luar Compose/Media3/Room.

Dipakai worker B9 (gelombang 50 agent, 2026-12-22) untuk audit APK v3.
Parser DEX tulisan sendiri (struct saja, tanpa androguard): baca header ->
string_ids -> type_ids -> method_ids -> class_defs -> class_data ->
code_item; per kelas hitung method terdefinisi + byte kode (insns_size x 2).

Pemakaian:
    python3 scripts/measure-apk-androidx-other-b9.py <apk> [apk ...]

Keluaran: tabel per modul (kelas, method, byte kode eksak, % kode dex,
estimasi deflate = kode x rasio deflate dex keseluruhan) + total dex.
Angka deflate per modul SELALU estimasi: string/debug/annotations dex
tidak bisa diatribusikan per modul secara eksak.

Gradle tidak dijalankan; skrip ini hanya membaca APK yang sudah jadi.
"""
import struct, sys, zipfile, hashlib, collections, tempfile, os

MODULES = [
    ("WorkManager (androidx/work/**)", ["androidx/work"]),
    ("navigation (androidx/navigation/**)", ["androidx/navigation"]),
    ("kotlinx.serialization (transitif nav)", ["kotlinx/serialization"]),
    ("core (androidx/core/**)", ["androidx/core"]),
    ("lifecycle (androidx/lifecycle/**)", ["androidx/lifecycle"]),
    ("exifinterface (transitif media3)", ["androidx/exifinterface"]),
    ("activity (androidx/activity/**)", ["androidx/activity"]),
    ("profileinstaller (transitif activity)", ["androidx/profileinstaller"]),
    ("sqlite (dep Room)", ["androidx/sqlite"]),
    ("concurrent-futures", ["androidx/concurrent"]),
    ("savedstate", ["androidx/savedstate"]),
    ("arch.core", ["androidx/arch"]),
    ("versionedparcelable", ["androidx/versionedparcelable"]),
    ("media support (transitif media3)", ["androidx/media"]),
    ("appcompat (sisa transitif)", ["androidx/appcompat"]),
    ("vectordrawable+autofill+customview", ["androidx/vectordrawable",
     "androidx/autofill", "androidx/customview"]),
    ("interpolator", ["androidx/interpolator"]),
    ("tracing", ["androidx/tracing"]),
    ("emoji2 (sisa)", ["androidx/emoji2"]),
    ("graphics.path", ["androidx/graphics"]),
    ("startup", ["androidx/startup"]),
    ("annotation", ["androidx/annotation"]),
    ("collection (transitif, referensi)", ["androidx/collection"]),
]


def uleb(data, off):
    r = 0
    s = 0
    while True:
        b = data[off]
        off += 1
        r |= (b & 0x7F) << s
        if not (b & 0x80):
            break
        s += 7
    return r, off


def parse_dex(path):
    d = open(path, "rb").read()
    vals = struct.unpack_from("<8sI20s20I", d, 0)[3:]
    (file_size, _hs, _end, _ls, _lo, _mo, sids_n, sids_o, tids_n, tids_o,
     _pids_n, _pids_o, _fids_n, _fids_o, mids_n, mids_o, cdefs_n, cdefs_o,
     _ds, _do) = vals
    strings = []
    for i in range(sids_n):
        off = struct.unpack_from("<I", d, sids_o + 4 * i)[0]
        _, p = uleb(d, off)
        end = d.index(b"\x00", p)
        strings.append(d[p:end].decode("utf-8", "replace"))
    types = [strings[struct.unpack_from("<I", d, tids_o + 4 * i)[0]]
             for i in range(tids_n)]
    classes = {}
    for i in range(cdefs_n):
        (class_idx, _acc, _sup, _if, _src, _ann, cdata_off,
         _sv) = struct.unpack_from("<8I", d, cdefs_o + 32 * i)
        n_methods = 0
        code = 0
        if cdata_off:
            p = cdata_off
            sf, p = uleb(d, p)
            inf, p = uleb(d, p)
            dm, p = uleb(d, p)
            vm, p = uleb(d, p)
            fidx = 0
            for n in (sf, inf):
                for _ in range(n):
                    fd, p = uleb(d, p)
                    fidx += fd
                    _a, p = uleb(d, p)
            midx = 0
            for n in (dm, vm):
                for _ in range(n):
                    md, p = uleb(d, p)
                    midx += md
                    _a, p = uleb(d, p)
                    coff, p = uleb(d, p)
                    n_methods += 1
                    if coff:
                        code += struct.unpack_from("<I", d, coff + 12)[0] * 2
        classes[class_idx] = (types[class_idx], n_methods, code)
    return classes, mids_n


def pkg_of(desc):
    s = desc[1:] if desc.startswith("L") else desc
    s = s[:-1] if s.endswith(";") else s
    parts = s.split("/")
    return "/".join(parts[:-1]) if len(parts) > 1 else "(default)"


def main(apks):
    agg = collections.defaultdict(lambda: [0, 0, 0])  # pkg -> kelas, mth, kode
    total_stored = total_deflate = 0
    dex_md5 = {}
    seen_md5 = set()
    for apk in apks:
        z = zipfile.ZipFile(apk)
        names = [i.filename for i in z.infolist() if i.filename.endswith(".dex")]
        for n in names:
            info = z.getinfo(n)
            raw = z.read(n)
            md5 = hashlib.md5(raw).hexdigest()
            dex_md5.setdefault(n, set()).add(md5)
            if md5 in seen_md5:
                continue  # dex identik antar ABI/APK: hitung sekali saja
            seen_md5.add(md5)
            total_stored += info.file_size
            total_deflate += info.compress_size
            with tempfile.NamedTemporaryFile(suffix=".dex", delete=False) as tf:
                tf.write(raw)
                tmp = tf.name
            try:
                classes, _m = parse_dex(tmp)
            finally:
                os.unlink(tmp)
            for desc, n_methods, code in classes.values():
                a = agg[pkg_of(desc)]
                a[0] += 1
                a[1] += n_methods
                a[2] += code
    tot_code = sum(a[2] for a in agg.values())
    tot_cls = sum(a[0] for a in agg.values())
    ratio = total_deflate / total_stored if total_stored else 0
    print(f"dex stored={total_stored} B deflate={total_deflate} B rasio={ratio:.3f} "
          f"kelas={tot_cls} kode={tot_code} B")
    for n, md5s in sorted(dex_md5.items()):
        print(f"{n}: md5 {'sama di semua APK' if len(md5s) == 1 else 'BERBEDA! ' + str(md5s)}")
    print(f"\n{'modul':48s} {'kls':>5s} {'mth':>6s} {'kode B':>9s} {'%kode':>6s} {'~deflate':>9s}")
    grand = 0
    for name, prefixes in MODULES:
        c = m = co = 0
        for p, a in agg.items():
            if any(p == x or p.startswith(x + "/") for x in prefixes):
                c += a[0]
                m += a[1]
                co += a[2]
        grand += co
        print(f"{name:48s} {c:5d} {m:6d} {co:9d} {100 * co / tot_code:5.2f}% {co * ratio:9.0f}")
    print(f"SUBTOTAL modul di atas: {grand} B kode = {100 * grand / tot_code:.2f}% "
          f"kode dex, ~{grand * ratio:.0f} B deflate")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    main(sys.argv[1:])
