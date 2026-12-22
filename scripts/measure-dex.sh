#!/usr/bin/env bash
# measure-dex.sh — Harness pengukuran ukuran APK MusicToday (worker B12).
#
# Mengukur SATU ATAU LEBIH APK dan mencetak laporan yang bisa diverifikasi:
#   1. ukuran file APK + SHA-256 + kategori isi (dex / .so / res+assets /
#      manifest+arsc / lain-lain), terkompresi DAN tidak terkompresi;
#   2. tiap classes*.dex (terkompresi + tidak terkompresi);
#   3. tiap .so per ABI;
#   4. pemetaan isi dex ke paket (parser format DEX murni Python, tanpa
#      dexdump/dex2jar — tidak ada di VM ini): jumlah kelas, metode, dan
#      byte kode (insns) per paket, plus rollup per modul;
#   5. 15 entri terbesar; ada/tidaknya assets/.
#
# Pemakaian:
#   ./scripts/measure-dex.sh ~/workspace/musictoday-apk/v3/app-arm64-v8a-debug.apk
#   ./scripts/measure-dex.sh ~/workspace/musictoday-apk/v3/*.apk
#
# Syarat: python3 + unzip saja. TIDAK menjalankan Gradle, TIDAK mengubah
# repo, TIDAK mengubah APK (dex dibaca dari dalam zip, tanpa diekstrak
# permanen). Angka "terkompresi" = compress_size di dalam zip (itulah yang
# menentukan ukuran file APK); .so disimpan STORED (tanpa kompresi) sehingga
# ukuran .so di APK == ukuran file .so.
#
# Catatan metodologi (baca sebelum mengutip angka):
# - "byte kode" per paket = jumlah insns_size*2 dari semua code_item metode
#   kelas itu. Ini BUKAN ukuran dex per paket: file dex juga berisi tabel
#   string/type/method/field, anotasi, dan debug info (~74% file dex di
#   APK v3 adalah non-kode). Byte kode dipakai sebagai PROXY pangsa
#   relatif antar modul, bukan sebagai klaim ukuran byte-per-modul.
# - classes.dex di APK v3 menampung 65.533 metode — nyaris batas 64K
#   per dex — sehingga ada classes2.dex. Itu normal, bukan cacat.
# - Target Malik: <= 5 MiB (5.242.880 B) per ABI. Skrip menandai PASS/FAIL
#   terhadap target itu, tapi TIDAK menyimpulkan apa pun soal cold start
#   atau RAM (butuh perangkat/emulator).
set -u
[ $# -ge 1 ] || { echo "Pemakaian: $0 <apk> [apk ...]"; exit 2; }
command -v python3 >/dev/null 2>&1 || { echo "FAIL: python3 tidak ditemukan"; exit 2; }
command -v unzip >/dev/null 2>&1 || { echo "FAIL: unzip tidak ditemukan"; exit 2; }

BUDGET_BYTES=$((5 * 1048576))  # 5 MiB = 5.242.880 B (target Malik per ABI)
overall_fail=0

for APK in "$@"; do
    [ -f "$APK" ] || { echo "FAIL: APK tidak ditemukan: $APK"; overall_fail=1; continue; }
    tmpout="$(mktemp)"
    python3 - "$APK" "$BUDGET_BYTES" > "$tmpout" 2>&1 <<'PYEOF'
import hashlib, os, struct, sys, zipfile
from collections import defaultdict

apk, budget = sys.argv[1], int(sys.argv[2])
size = os.path.getsize(apk)
sha = hashlib.sha256(open(apk, 'rb').read()).hexdigest()
print(f"== {apk} ==")
print(f"ukuran file : {size} B ({size/1048576:.2f} MiB / {size/1000000:.2f} MB)")
print(f"SHA-256     : {sha}")
print(f"target      : <= {budget} B (5 MiB) -> " +
      ("PASS" if size <= budget else f"FAIL, kelebihan {size-budget} B"))
if size > budget:
    print("OVER_BUDGET")  # penanda mesin untuk exit code skrip
z = zipfile.ZipFile(apk)

def cat(name):
    if name.endswith('.dex'): return 'dex'
    if name.endswith('.so'): return 'so'
    if name.startswith(('res/', 'assets/')): return 'res+assets'
    if name in ('resources.arsc', 'AndroidManifest.xml'): return 'manifest+arsc'
    return 'lainnya'

tot = defaultdict(lambda: [0, 0, 0])  # comp, uncomp, count
for i in z.infolist():
    c = tot[cat(i.filename)]
    c[0] += i.compress_size; c[1] += i.file_size; c[2] += 1
print("--- kategori isi (terkompresi / tidak terkompresi) ---")
for k in ('dex', 'so', 'res+assets', 'manifest+arsc', 'lainnya'):
    c, u, n = tot[k]
    print(f"  {k:14s} {c:>10d} / {u:>10d} B   ({n} entri)")
print(f"  {'TOTAL zip':14s} {sum(v[0] for v in tot.values()):>10d} / "
      f"{sum(v[1] for v in tot.values()):>10d} B   "
      f"(selisih ke ukuran file = overhead struktur zip)")
print("--- dex ---")
for i in sorted(z.infolist(), key=lambda x: x.filename):
    if i.filename.endswith('.dex'):
        print(f"  {i.filename:15s} uncomp={i.file_size:>9d} B  comp={i.compress_size:>9d} B")
print("--- native libs (.so, disimpan STORED = tanpa kompresi) ---")
for i in sorted(z.infolist(), key=lambda x: x.filename):
    if i.filename.endswith('.so'):
        print(f"  {i.filename:45s} {i.file_size:>9d} B")
print("--- res/ + assets/ ---")
n_res = sum(1 for i in z.infolist() if i.filename.startswith('res/'))
n_as = sum(1 for i in z.infolist() if i.filename.startswith('assets/'))
print(f"  entri res/: {n_res}, entri assets/: {n_as}" +
      ("  <-- TIDAK ADA assets/ di APK" if n_as == 0 else ""))
print("--- 15 entri terbesar (tidak terkompresi) ---")
for i in sorted(z.infolist(), key=lambda x: -x.file_size)[:15]:
    print(f"  {i.filename:60s} {i.file_size:>9d} B  comp={i.compress_size} B")

# ------------------------------------------------------- parser DEX
def uleb(buf, off):
    r = 0; s = 0
    while True:
        b = buf[off]; off += 1
        r |= (b & 0x7f) << s
        if not (b & 0x80): break
        s += 7
    return r, off

def parse_dex(buf):
    (s_sz, s_off, t_sz, t_off, _p_sz, _p_off, f_sz, f_off,
     m_sz, m_off, c_sz, c_off) = struct.unpack_from('<12I', buf, 56)
    def get_str(idx):
        off = struct.unpack_from('<I', buf, s_off + idx * 4)[0]
        _, off = uleb(buf, off)
        return buf[off:buf.index(b'\x00', off)].decode('utf-8', 'replace')
    types = [get_str(struct.unpack_from('<I', buf, t_off + i * 4)[0])
             for i in range(t_sz)]
    meth_class = [struct.unpack_from('<H', buf, m_off + i * 8)[0]
                  for i in range(m_sz)]
    stats = defaultdict(lambda: {'classes': 0, 'code': 0})
    for c in range(c_sz):
        class_idx, _, _, _, _, _, cdata_off, _ = struct.unpack_from(
            '<8I', buf, c_off + c * 32)
        t = types[class_idx]
        if t.startswith('L'):
            p = t[1:].rstrip(';').rsplit('/', 1)[0].replace('/', '.')
        else:
            p = '<primitif/array>'
        st = stats[p]; st['classes'] += 1
        if not cdata_off: continue
        off = cdata_off
        sf, off = uleb(buf, off); inf, off = uleb(buf, off)
        dm, off = uleb(buf, off); vm, off = uleb(buf, off)
        for _ in range(sf + inf):
            _, off = uleb(buf, off); _, off = uleb(buf, off)
        for _ in range(dm + vm):
            _, off = uleb(buf, off); _, off = uleb(buf, off)
            code_off, off = uleb(buf, off)
            if code_off:
                st['code'] += struct.unpack_from('<I', buf, code_off + 12)[0] * 2
    mcount = defaultdict(int)
    for ci in meth_class:
        t = types[ci]
        p = (t[1:].rstrip(';').rsplit('/', 1)[0].replace('/', '.')
             if t.startswith('L') else '<primitif/array>')
        mcount[p] += 1
    return stats, mcount, dict(classes=c_sz, methods=m_sz, fields=f_sz,
                               types=t_sz, strings=s_sz,
                               file_size=len(buf))

MODULES = [  # (awalan paket, nama modul) — urutan = prioritas pencocokan
    ('com.musictoday.', 'Kode aplikasi (com.musictoday.*)'),
    ('uniffi.musictoday_core', 'Kode aplikasi (UniFFI binding Rust)'),
    ('androidx.compose.', 'Jetpack Compose'),
    ('androidx.media3.', 'Media3 / ExoPlayer'),
    ('androidx.work', 'WorkManager'),
    ('androidx.room', 'Room + SQLite'),
    ('androidx.sqlite.', 'Room + SQLite'),
    ('androidx.navigation', 'Navigation'),
    ('androidx.lifecycle', 'Lifecycle'),
    ('androidx.core', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.activity', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.appcompat', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.annotation', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.arch', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.savedstate', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.startup', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.tracing', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.versionedparcelable', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.concurrent', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.collection', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.exifinterface', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.graphics', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.interpolator', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.vectordrawable', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.autofill', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.emoji2', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.profileinstaller', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.customview', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('androidx.media.', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('android.support.v4', 'AndroidX inti (core/activity/appcompat/dll)'),
    ('coil3', 'Coil 3 (gambar)'),
    ('okhttp3', 'OkHttp + Okio (jaringan)'),
    ('okio', 'OkHttp + Okio (jaringan)'),
    ('kotlinx.coroutines', 'kotlinx-coroutines'),
    ('kotlinx.serialization', 'kotlinx-serialization'),
    ('kotlinx.', 'kotlinx lain'),
    ('kotlin.', 'Kotlin stdlib'),
    ('kotlin', 'Kotlin stdlib'),
    ('com.sun.jna', 'JNA'),
    ('com.google.common', 'Guava'),
    ('com.google.accompanist', 'Accompanist'),
    ('android.', 'Referensi framework Android (stub)'),
]

def module_of(pkg):
    for prefix, name in MODULES:
        if pkg.startswith(prefix) or pkg == prefix.rstrip('.'):
            return name
    return 'Lainnya'

all_stats, all_mcount, totals = defaultdict(lambda: {'classes': 0, 'code': 0}), defaultdict(int), dict(classes=0, methods=0, fields=0, code=0)
dex_names = [i.filename for i in z.infolist() if i.filename.endswith('.dex')]
for name in sorted(dex_names):
    stats, mcount, hdr = parse_dex(z.read(name))
    print(f"--- isi {name}: file={hdr['file_size']} B  kelas={hdr['classes']}  "
          f"metode={hdr['methods']}  field={hdr['fields']}  "
          f"string={hdr['strings']}  byte-kode={sum(s['code'] for s in stats.values())} B")
    for k, v in hdr.items():
        if k in totals: totals[k] += v
    totals['code'] += sum(s['code'] for s in stats.values())
    for p, s in stats.items():
        all_stats[p]['classes'] += s['classes']; all_stats[p]['code'] += s['code']
    for p, n in mcount.items():
        all_mcount[p] += n

print("--- TOTAL dex (semua classes*.dex): "
      f"kelas={totals['classes']}  metode={totals['methods']}  "
      f"field={totals['fields']}  byte-kode={totals['code']} B")
mod = defaultdict(lambda: {'classes': 0, 'methods': 0, 'code': 0})
for p, s in all_stats.items():
    m = mod[module_of(p)]
    m['classes'] += s['classes']; m['code'] += s['code']
for p, n in all_mcount.items():
    mod[module_of(p)]['methods'] += n
print("--- rollup per modul (byte-kode = proxy pangsa, BUKAN ukuran dex modul) ---")
print(f"  {'modul':42s} {'kelas':>6s} {'metode':>7s} {'byte-kode':>10s} {'%kode':>6s}")
for name, m in sorted(mod.items(), key=lambda kv: -kv[1]['code']):
    pct = 100 * m['code'] / max(totals['code'], 1)
    print(f"  {name:42s} {m['classes']:6d} {m['methods']:7d} {m['code']:10d} {pct:5.1f}%")
print("--- 20 paket terbesar (per byte-kode) ---")
print(f"  {'paket':45s} {'kelas':>6s} {'metode':>7s} {'byte-kode':>10s} {'%kode':>6s}")
for p, s in sorted(all_stats.items(), key=lambda kv: -kv[1]['code'])[:20]:
    pct = 100 * s['code'] / max(totals['code'], 1)
    print(f"  {p:45s} {s['classes']:6d} {all_mcount.get(p, 0):7d} {s['code']:10d} {pct:5.1f}%")
PYEOF
    rc=$?
    cat "$tmpout"
    [ "$rc" -ne 0 ] && overall_fail=1
    grep -q "^OVER_BUDGET$" "$tmpout" && overall_fail=1
    rm -f "$tmpout"
    echo
done
exit "$overall_fail"
