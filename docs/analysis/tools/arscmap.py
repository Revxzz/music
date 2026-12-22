#!/usr/bin/env python3
"""Audit resources.arsc di dalam APK: daftar resource, locale, dan resource
tak terpakai (tanpa referensi ID 0x7f... maupun nama string di kode).

Penggunaan:
    python3 arscmap.py app-arm64-v8a-debug.apk

Hanya Python stdlib (zipfile/struct/json). Tidak butuh aapt/apktool/androguard.
Ditulis worker B10, 2026-12-22 (gelombang 50 agent, paket audit ukuran APK).

Yang diukur:
  - Jumlah resource unik di resources.arsc (per tipe) + konfigurasi locale
    (chunk TYPE string per locale) + estimasi byte locale (chunk TYPE +
    string pool global yang hanya dirujuk locale).
  - Resource yang TIDAK dirujuk di mana pun: pemindaian nilai 4-byte LE
    0x7f000000-0x7fffffff pada offset genap di kedua dex, semua res/*.xml
    (binary XML), AndroidManifest.xml, dan resources.arsc sendiri, plus
    pemindaian const-string di kode untuk nama resource mati (pemuatan
    lewat getIdentifier / nama string).

Jebakan format arsc yang ditangani (dua ini sempat membuat parse pertama
salah):
  - Offset string di string pool relatif terhadap stringsStart, BUKAN
    terhadap headerSize.
  - Offset entri di chunk TYPE relatif terhadap entriesStart, BUKAN
    terhadap headerSize.
  - Konfigurasi locale: language di +8, country di +10, density di +14
    dari awal struct config (bukan +4/+6/+12).
"""
import struct, sys, zipfile, json, collections


def uleb(d, off):
    r = 0; s = 0
    while True:
        b = d[off]; off += 1
        r |= (b & 0x7f) << s
        if not (b & 0x80):
            break
        s += 7
    return r, off


def u16(d, o):
    return struct.unpack_from('<H', d, o)[0]


def u32(d, o):
    return struct.unpack_from('<I', d, o)[0]


def parse_pool(d, o):
    """ResStringPool -> list[str]. Menangani UTF-8 (flag 0x100) dan UTF-16."""
    cnt = u32(d, o + 8); flags = u32(d, o + 16); ss = u32(d, o + 20)
    utf8 = bool(flags & 0x100)
    out = []
    for i in range(cnt):
        so = o + ss + u32(d, o + 28 + 4 * i)
        if utf8:
            q = so
            def ulen(q):
                b = d[q]
                return (((b & 0x7f) << 8) | d[q + 1], q + 2) if b & 0x80 else (b, q + 1)
            _, q = ulen(q); ln, q = ulen(q)
            out.append(d[q:q + ln].decode('utf-8', 'replace'))
        else:
            ln = u16(d, so)
            out.append(d[so + 2:so + 2 + ln * 2].decode('utf-16-le', 'replace'))
    return out


def parse_arsc(data):
    """-> (entries, locale_type_bytes, locale_pool_bytes)
    entries: {rid: (type, name)}; locale bytes: estimasi biaya locale."""
    gp = parse_pool(data, 12)  # string pool global (header tabel 12 B)
    # Panjang byte tiap string pool global (untuk estimasi hemat locale).
    ss = u32(data, 12 + 20); cnt = u32(data, 12 + 8)
    pool_len = []
    for i in range(cnt):
        so = 12 + ss + u32(data, 12 + 28 + 4 * i); q = so
        def ulen(q):
            b = data[q]
            return (((b & 0x7f) << 8) | data[q + 1], q + 2) if b & 0x80 else (b, q + 1)
        _, q = ulen(q); ln, q = ulen(q)
        pool_len.append(ln)
    # Cari chunk package (0x0200) setelah string pool.
    pkg = 12 + u32(data, 12 + 4)
    assert u16(data, pkg) == 0x0200, 'package chunk tidak ditemukan'
    tpool = parse_pool(data, pkg + u32(data, pkg + 268))
    kpool = parse_pool(data, pkg + u32(data, pkg + 276))
    entries = {}
    locale_type_bytes = 0
    locale_refs, default_refs = set(), set()
    p = pkg + u16(data, pkg + 2)
    while p < pkg + u32(data, pkg + 4):
        t = u16(data, p); hs = u16(data, p + 2); s = u32(data, p + 4)
        if s == 0:
            break
        if t == 0x0201:  # TYPE
            tid = data[p + 8]; ec = u32(data, p + 12); es = u32(data, p + 16)
            cfg = p + 20
            lang = data[cfg + 8:cfg + 10].decode('ascii', 'replace').strip('\x00')
            ctry = data[cfg + 10:cfg + 12].decode('ascii', 'replace').strip('\x00')
            tname = tpool[tid - 1]
            if lang or ctry:
                locale_type_bytes += s
            for ei in range(ec):
                eo = u32(data, p + hs + 4 * ei)
                if eo == 0xFFFFFFFF:
                    continue
                eoff = p + es + eo  # offset entri relatif terhadap entriesStart
                ki = u32(data, eoff + 4)
                kname = kpool[ki] if ki < len(kpool) else '?'
                rid = (0x7f << 24) | (tid << 16) | ei
                entries.setdefault(rid, (tname, kname))
                if tname == 'string':
                    dtype = data[eoff + 11]; dval = u32(data, eoff + 12)
                    if dtype == 3:  # TYPE_STRING
                        (locale_refs if lang else default_refs).add(dval)
        p += s
    only_locale = locale_refs - default_refs
    locale_pool_bytes = sum(pool_len[i] + 3 for i in only_locale if i < len(pool_len))
    return entries, locale_type_bytes, locale_pool_bytes


def refs_in(blob):
    """Semua nilai 0x7f... pada offset genap (konstanta dex, binary XML,
    dan nilai TYPE_REFERENCE di arsc)."""
    return {struct.unpack_from('<I', blob, off)[0]
            for off in range(0, len(blob) - 3, 2)
            if 0x7f000000 <= struct.unpack_from('<I', blob, off)[0] <= 0x7fffffff}


def const_string_names(dex, targets):
    """Nama string dari `targets` yang dirujuk instruksi const-string di dex.
    Satu pass atas seluruh class_data; mengembalikan subset yang ditemukan."""
    def load():
        sis, sio = struct.unpack_from('<II', dex, 0x38)
        strings = []
        for i in range(sis):
            off = struct.unpack_from('<I', dex, sio + 4 * i)[0]
            _, o = uleb(dex, off); end = dex.index(b'\x00', o)
            strings.append(dex[o:end].decode('utf-8', 'replace'))
        return strings
    strings = load()
    tidx = {s: i for i, s in enumerate(strings)}
    tgt_idx = {tidx[t] for t in targets if t in tidx}
    if not tgt_idx:
        return set()
    cds, cdo = struct.unpack_from('<II', dex, 0x60)
    hit = set()
    for ci in range(cds):
        co = cdo + 32 * ci
        _, _, _, _, _, _, cdata_off, _ = struct.unpack_from('<IIIIIIII', dex, co)
        if not cdata_off:
            continue
        o = cdata_off
        ns, o = uleb(dex, o); ni, o = uleb(dex, o)
        nd, o = uleb(dex, o); nv, o = uleb(dex, o)
        for _ in range(ns + ni):
            _, o = uleb(dex, o); _, o = uleb(dex, o)
        for _ in range(nd + nv):
            _, o = uleb(dex, o); _, o = uleb(dex, o); code_off, o = uleb(dex, o)
            if code_off:
                insns_size, = struct.unpack_from('<I', dex, code_off + 12)
                for u in range(insns_size):
                    w = struct.unpack_from('<H', dex, code_off + 16 + 2 * u)[0]
                    op = w & 0xff
                    if op == 0x1a and (w >> 8) in tgt_idx:
                        hit.add(strings[w >> 8])
                    elif op == 0x1b:
                        idx = struct.unpack_from('<I', dex, code_off + 16 + 2 * u)[0] >> 8
                        if idx in tgt_idx:
                            hit.add(strings[idx])
    return hit


def main():
    apk = sys.argv[1]
    z = zipfile.ZipFile(apk)
    data = z.read('resources.arsc')
    entries, locale_type_bytes, locale_pool_bytes = parse_arsc(data)
    print(f'resources.arsc: {len(data):,} B (STORED), resource unik: {len(entries)}')
    bytype = collections.Counter(t for t, _ in entries.values())
    print('per tipe:', dict(sorted(bytype.items())))
    print(f'biaya locale: chunk TYPE non-default {locale_type_bytes:,} B + '
          f'string pool hanya-locale {locale_pool_bytes:,} B = '
          f'{locale_type_bytes + locale_pool_bytes:,} B')
    # Referensi ID di dex + XML + manifest + arsc.
    refs = set()
    for n in z.namelist():
        if n.endswith('.dex') or n.startswith('res/') or n in (
                'AndroidManifest.xml', 'resources.arsc'):
            refs |= refs_in(z.read(n))
    unref = [(t, n, r) for r, (t, n) in entries.items() if r not in refs]
    print(f'tak terpakai (tanpa referensi ID): {len(unref)} dari {len(entries)}')
    # Referensi nama string di kode (getIdentifier / nama resource).
    targets = {n for t, n, _ in unref if t in ('drawable', 'layout', 'string')}
    named = set()
    for n in z.namelist():
        if n.endswith('.dex'):
            named |= const_string_names(z.read(n), targets)
    print(f'nama resource mati yang dirujuk const-string di kode: '
          f'{sorted(named) if named else "TIDAK ADA"}')
    # File terpaket untuk resource mati.
    unref_names = {(t, n) for t, n, _ in unref}
    tu = tc = nf = 0
    dead_files = []
    for i in z.infolist():
        n = i.filename
        if not n.startswith('res/'):
            continue
        p = n.split('/')
        if len(p) != 3:
            continue
        if (p[1].split('-')[0], p[2].rsplit('.', 1)[0]) in unref_names:
            tu += i.file_size; tc += i.compress_size; nf += 1
            dead_files.append((i.compress_size, n))
    print(f'file terpaket untuk resource mati: {nf} file, '
          f'stored {tu:,} B, terkompresi {tc:,} B')
    for t, n, r in sorted(unref):
        print(f'  0x{r:08x} {t}/{n}')
    print('--- file mati terbesar ---')
    for c, n in sorted(dead_files, reverse=True)[:25]:
        print(f'  {c:>7,} {n}')


if __name__ == '__main__':
    main()
