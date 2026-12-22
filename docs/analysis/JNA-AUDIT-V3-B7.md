# JNA-AUDIT-V3 — Kontribusi JNA di APK v3 (angka nyata) + usulan trim

Worker: B7 · Gelombang 50 agent rebuild MusicToday · 2026-12-22 WIB
Repo: `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
HEAD saat audit: `86d7dc8` (GitHub `7e06948`; HEAD lokal sudah bergerak dari
`eb97e89` karena agent lain bekerja bersamaan — tidak disentuh).
CI run #15 sedang jalan — TIDAK disentuh. Gradle lokal rusak, jadi kompilasi
Kotlin/R8 HANYA bisa dibuktikan CI; semua angka "sesudah trim" di bawah ini
adalah ESTIMASI dari byte yang dibuang, bukan hasil build.

## 0. Ringkasan eksekutif

- **Total JNA di APK v3: arm64 ≈ 219 KB (~2,0% APK), armv7 ≈ 177 KB
  (~1,8% APK).** Rinciannya: `.so` dispatch (Stored, 1:1) + dex ≈ 51 KB
  terkompresi.
- **Trim aman maksimum ≈ 13 KB per APK (≈ 0,12% APK):** ~2–3 KB dari
  penyempitan `-keep` R8 (22 class mati) + ~10,5 KB dari strip symtab
  `.so`. **JNA BUKAN tuas untuk target ≤ 5 MB** — `.so` 168/126 KB-nya
  benar-benar dipakai (`Native.load("musictoday_core")`), dan dex JNA
  118 KB hampir semuanya reachable dari binding UniFFI.
- **TEMUAN PENTING 1 — APK v3 masih JNA 5.16.0, BUKAN 5.17.0.**
  `libjnidispatch.so` di kedua APK v3 identik byte-per-byte dengan AAR
  JNA **5.16.0** (sha256 cocok, lihat §1). Jadi v3 masih membawa risiko
  SIGSEGV 16 KB page (upstream issue #1647) yang diperbaiki 5.17.0 —
  jangan anggap v3 sebagai "APK yang sudah diperbaiki crash-nya".
- **TEMUAN PENTING 2 — APK berikutnya (+8.192 B di arm64).** `.so`
  5.17.0 arm64 = 176.520 B vs 5.16.0 = 168.328 B (**+8.192 B**);
  armv7 tetap 126.496 B (isi berubah, ukuran sama). Biaya crash-fix ini
  harus masuk hitungan koordinator.
- **TEMUAN 3 — baseline dex tidak cocok.** Klaim baseline "dex
  13.255.134 B terkompresi" TIDAK cocok dengan APK v3 yang diukur:
  dex terkompresi = **6.562.603 B**, tak terkompresi = 15.255.144 B
  (§2). Koordinator perlu re-baseline; angka di dokumen ini yang
  terukur dari file v3.
- **TEMUAN 4 — R8 TIDAK aktif di APK v3.** Semua 125 class upstream
  JNA 5.16.0 ada di dex + nama class aplikasi tidak ter-obfuscate
  (`Lcom/musictoday/MainActivity;` utuh). Jadi v3 = baseline pra-R8.
  Efek `-keep` §5.1 yang sekarang baru bisa dibuktikan dari APK hasil
  CI run #15 (head `7e06948`, R8 debug aktif).

## 1. Metode ukur (reproducible)

- APK: `~/workspace/musictoday-apk/v3/app-arm64-v8a-debug.apk`
  (11.085.727 B, sha256 `c99e4e1eb6b9ef391e5b6c4e3cd4f8c4aec0999067040827f7a06654bc320c3a`)
  dan `app-armeabi-v7a-debug.apk` (9.669.005 B, sha256
  `09cb3d2da1bbe992bfcd79b7ee1c081ce0e19c6f6835c626d118a1962742467c`).
- `unzip -v` untuk ukuran terkompresi/tak terkompresi per entri
  (`.so` = Stored → 1:1; dex = Defl:N).
- Parser DEX tulis-sendiri (`/tmp/jna-audit/dexparse.py`, bukan tebakan):
  parse `string_ids/type_ids/method_ids/field_ids/class_defs/class_data/
  code_item` dari `classes.dex` + `classes2.dex`; hitung per class
  `Lcom/sun/jna/**`: jumlah method, `code_bytes = Σ(16 + insns_size*2)`.
  Parser sempat salah 2x (header `code_item` 16 B, bukan 12 B; entri
  field di `class_data` harus dilewati sebelum method) — hasil akhir
  tervalidasi: total code 4.269.556 + 859.376 = 5.128.932 B, masuk akal
  vs ukuran dex 15.255.144 B.
- AAR/jar upstream diunduh dari Maven Central (repo1.maven.org) dan
  diverifikasi isinya di VM ini: `jna-5.17.0.aar` (sha256
  `4dbeffff...`), `jna-5.17.0.jar` (`b3a9408e...`), `jna-5.16.0.aar`,
  `jna-5.16.0.jar`. Perbandingan byte `.so` via `sha256sum`,
  `.symtab` via `readelf -SW`.
- Reachability statis: parse constant pool tiap `.class` di
  `jna-5.17.0.jar`/`classes.jar` (`/tmp/jna-audit/classrefs.py`),
  BFS dari root yang dipakai binding (lihat §4). Plus cek string
  konstan untuk risiko refleksi (`Class.forName` tak terlihat di
  constant pool class-ref).

## 2. Angka terukur: JNA di APK v3

### 2.1 `lib/<abi>/libjnidispatch.so` (Stored — hemat 1 B di APK = 1 B di file)

| APK | Ukuran | sha256 | = upstream |
|---|---:|---|---|
| arm64-v8a | **168.328 B** | `7e9c0158491077e5b9f249d81e30ed873bd7dd711cbb5c06b98c291402498b76` | **JNA 5.16.0 AAR** (identik) |
| armeabi-v7a | **126.496 B** | `c8084b447a3a293a728bce1e4085e5a70677968393facf7dada84fd7a9ef3b3c` | **JNA 5.16.0 AAR** (identik) |

Perbandingan dengan 5.17.0 (yang akan masuk APK berikutnya):

| ABI | 5.16.0 | 5.17.0 | Δ |
|---|---:|---:|---:|
| arm64-v8a | 168.328 B | 176.520 B | **+8.192 B** |
| armeabi-v7a | 126.496 B | 126.496 B | 0 B (isi berubah, sha256 beda) |

### 2.2 Dex JNA (sama di kedua APK — dex identik per ABI)

| Metrik | classes.dex | classes2.dex | Total |
|---|---:|---:|---:|
| Ukuran dex (tak terkompresi) | 12.210.064 B | 3.045.080 B | 15.255.144 B |
| Ukuran dex (terkompresi di APK) | 5.300.677 B | 1.261.926 B | **6.562.603 B** (rasio 43,0%) |
| Class total | 10.432 | 1.994 | 12.426 |
| **Class `com.sun.jna.**`** | **130** | 0 | **130** |
| method_ids total | 65.533 | 14.355 | 79.888 |
| **method_ids JNA** | 1.033 | 14 (referensi) | **1.047** |
| field_ids JNA | 437 | 1 | 438 |
| Code bytes total | 4.269.556 B | 859.376 B | 5.128.932 B |
| **Code bytes JNA** | **83.478 B** | 0 B | **83.478 B (1,63% code)** |

Atribusi string JNA (nama class/method/field + descriptor): 1.019 string
(21.563 B) di classes.dex + 32 string (840 B) di classes2.dex =
**22.403 B**.

**Perkiraan footprint dex JNA (lower bound — belum termasuk
`class_data`/`class_def`, annotation directory, dan debug info):**

| Komponen | Byte (tak terkompresi) |
|---|---:|
| Code | 83.478 |
| method_ids (1.047 × 8 B) | 8.376 |
| field_ids (438 × 8 B) | 3.504 |
| type_ids (142 × 4 B) | 568 |
| String | 22.403 |
| **Total** | **≈ 118.329 B (~115,6 KiB)** |
| Terkompresi di APK (≈ rasio dex 43%) | **≈ 51 KB** |

### 2.3 Total JNA per APK v3

| APK | `.so` (Stored) | Dex (≈ terkompresi) | **Total** | Pangsa APK |
|---|---:|---:|---:|---:|
| arm64-v8a (11.085.727 B) | 168.328 B | ≈ 51.000 B | **≈ 219.000 B** | **≈ 2,0%** |
| armeabi-v7a (9.669.005 B) | 126.496 B | ≈ 51.000 B | **≈ 177.000 B** | **≈ 1,8%** |

### 2.4 Resource JNA: 0 B (sudah bersih)

`unzip -l` APK v3: **nol** entri `com/sun/jna/*` (aix/darwin/win32).
Trim JNA-TRIM (7 file, 714.468 B terkompresi di APK lama) sudah efektif
— atau lebih tepatnya AAR 5.16.0/5.17.0 memang tidak membawa resource
native di `classes.jar` (AAR `classes.jar` hanya 220.440 B, tanpa
`com/sun/jna/*` resource). `packaging.resources.excludes` di
`app/build.gradle.kts` saat ini adalah **no-op yang benar dipertahankan**
sebagai pengaman (komentar di file itu sudah menjelaskannya dengan benar).
Tidak ada lagi yang bisa dibuang di sini.

## 3. Pemakaian JNA di kode (yang benar-benar dipakai)

Hanya 2 file memakai JNA; tidak ada pemakaian lain di `app/src/main`:

- `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`
  (3.464 baris, hasil generate UniFFI — JANGAN edit manual):
  import `Library, IntegerType, Native, Pointer, Structure, Callback,
  com.sun.jna.ptr.*`; `Native.load<Lib>("musictoday_core", ...)`
  (baris 384, via `loadIndirect`); 13 interface `Callback` UniFFI
  (`UniffiRustFutureContinuationCallback`, `UniffiForeignFutureFree`,
  `UniffiForeignFutureCompleteU8/I8/U16/I16/U32/I32/U64/I64/F32/F64/
  Pointer/RustBuffer/Void`); `Structure` (`RustBuffer`,
  `UniffiForeignFuture`, `UniffiRustCallStatus`, dll.);
  `com.sun.jna.internal.Cleaner` (baris 1155, `UniffiJnaCleaner`).
- `app/src/main/java/com/musictoday/rust/RustAudioSource.kt` — hanya
  komentar (baris 61, 73–74), bukan pemakaian.

Dari `ptr.*` (wildcard import), yang benar-benar dipakai binding hanya
**`ByReference`** (baris 51 `Structure.ByReference`, baris 97
`class RustBufferByReference : ByReference(16)`). Kedelapan subclass
konkret (`Byte/Double/Float/Int/Long/NativeLong/Pointer/
ShortByReference`) TIDAK dipakai binding dan TIDAK direferensikan
class JNA mana pun (cek reverse-edge constant pool, §5).

## 4. Dex vs upstream: bukti R8 tidak aktif di v3

- Dex memuat **semua 125 class** `jna-5.16.0.jar` + 5 tambahan D8/AAR
  (`R`, `R$string`, 3 synthetic lambda `Structure$$ExternalSyntheticLambda0–2`).
  Nol class dibuang → D8 tanpa R8.
- Dex memuat **semua 124 class** `jna-5.17.0.jar` juga (hanya
  `ELFAnalyser$1` yang tidak ada di 5.17.0 — itu artefak 5.16.0,
  konsisten dengan §2.1).
- Nama class aplikasi tidak ter-obfuscate (`Lcom/musictoday/MainActivity;` utuh).

## 5. Class JNA yang tak terpakai (bukti statis)

BFS constant-pool dari root binding (`Native, Library, Structure,
Callback, Pointer, IntegerType, internal.Cleaner, ptr.ByReference` +
semua `ptr.*` sebagai root) atas `jna-5.17.0.jar` (= isi
`aar517/classes.jar`, hasil identik):

- Reachable: **110 / 124** class.
- **Tak terjangkau: 14 class** — `com.sun.jna.win32.*` (12 class:
  `DLLCallback, StdCall, StdCallFunctionMapper, StdCallLibrary,
  StdCallLibrary$StdCallCallback, W32APIFunctionMapper, W32APIOptions,
  W32APIOptions$1, W32APIOptions$2, W32APITypeMapper,
  W32APITypeMapper$1, W32APITypeMapper$2`) + `DefaultTypeMapper` +
  `DefaultTypeMapper$Entry`. Code mereka di dex: **1.840 B** (29 method).
- **Tambahan: 8 class `ptr.*ByReference` tak terjangkau dari mana pun**
  (bukan dari binding, bukan dari JNA core — hanya superclass
  `ByReference` yang mereka referensikan, bukan sebaliknya). Code di
  dex: **1.714 B** (39 method).
- **Total mati statis: 22 class, 3.554 B code** (+ ids/string mereka,
  perkiraan total tak terkompresi ≈ 5–6 KB → **≈ 2–3 KB terkompresi
  di APK**). Kecil — ini BUKAN tempat menghemat besar.
- **Cek risiko refleksi (string konstan):** string `DefaultTypeMapper`
  hanya muncul di dalam `DefaultTypeMapper[.class]` sendiri +
  `W32APITypeMapper` (mati); string `com/sun/jna/win32` hanya di dalam
  class win32 itu sendiri. Jadi TIDAK ada jalur `Class.forName` dari
  kode reachable yang bisa memuat mereka → aman dibuang R8.
- **Yang reachable tapi runtime-mati — TIDAK diusulkan dibuang:**
  `Native$AWT` (code 240 B) direferensikan `Native` (constant pool +
  string `java/awt` di `Native.class`); jalurnya hanya untuk komponen
  AWT desktop yang tidak ada di Android, tapi R8 tidak bisa membuktikan
  cabang itu mati dari bentuk keep saat ini. Biarkan; 240 B tidak layak
  risikonya. `ELFAnalyser` (+5 nested, code 4.850 B) reachable dari
  `NativeLibrary` — dipakai saat ekstrak lib dari resource; di Android
  `.so` dimuat dari `lib/<abi>/` via `System.loadLibrary`, tapi situs
  panggilnya tidak diverifikasi per-instruksi di audit ini, jadi TIDAK
  diklaim mati. Kandidat untuk audit lanjutan, bukan usulan sekarang.

## 6. Usulan trim konkret (DIFF — TIDAK diterapkan, butuh CI)

Aturan keras tugas: JANGAN edit `app/build.gradle.kts` dan
`app/proguard-rules.pro` di gelombang ini. Di bawah ini diff yang
diusulkan untuk diterapkan SETELAH APK CI run #15 membuktikan aturan
R8 saat ini hijau (mapping/usage/seeds diperiksa, smoke test §8.2
`PERF-R8-CONFIG.md` lolos di perangkat).

### Usulan A — Sempitkan `-keep com.sun.jna.**` (§5.1 proguard-rules.pro)

Masalah hari ini: `-keep class com.sun.jna.** { *; }` +
`-keep interface com.sun.jna.** { *; }` menjadikan SEMUA 124 class JNA
sebagai root R8 → R8 tidak bisa membuang satu pun class §5, dan
`{ *; }` juga mengunci semua member. Ganti dengan keep eksplisit
entry-point + pertahankan aturan member yang sudah ada
(`* extends Structure`, `* implements Callback`,
`* implements Library { <methods>; }` — ketiganya TETAP, karena JNA
mencocokkan nama field/method FFI lewat refleksi; menghapusnya =
crash di start):

```diff
 # JNA sendiri: proxy Library + Structure + Callback + Native.
--keep class com.sun.jna.** { *; }
--keep interface com.sun.jna.** { *; }
+# JNA-TRIM-B7 (docs/analysis/JNA-AUDIT-V3-B7.md §5): keep HANYA
+# entry-point yang dipakai binding UniFFI (musictoday_core.kt) +
+# mesin dalam JNA yang mereka tarik (Native/Library/Function/
+# CallbackReference/Structure). 22 class (win32.* 12, DefaultTypeMapper
+# 2, ptr.*ByReference 8 — total code dex 3.554 B) TERBUKTI tak
+# terjangkau dari root ini (BFS constant-pool jar 5.17.0 + cek string
+# refleksi) dan BOLEH dibuang R8. Native$AWT + ELFAnalyser SENGAJA
+# tetap di-keep lewat Native/NativeLibrary (jalur desktop, tidak
+# dibuktikan mati). Validasi: usage.txt CI TIDAK BOLEH memuat
+# uniffi.musictoday_core.** atau class di bawah ini; smoke test FFI
+# (launch + home/search/play) di perangkat.
+-keep class com.sun.jna.Native { *; }
+-keep class com.sun.jna.Native$* { *; }
+-keep class com.sun.jna.Library { *; }
+-keep class com.sun.jna.Library$* { *; }
+-keep class com.sun.jna.Function { *; }
+-keep class com.sun.jna.Function$* { *; }
+-keep class com.sun.jna.NativeLibrary { *; }
+-keep class com.sun.jna.NativeLibrary$* { *; }
+-keep class com.sun.jna.Structure { *; }
+-keep class com.sun.jna.Structure$* { *; }
+-keep class com.sun.jna.Callback { *; }
+-keep class com.sun.jna.Callback$* { *; }
+-keep class com.sun.jna.CallbackReference { *; }
+-keep class com.sun.jna.CallbackReference$* { *; }
+-keep class com.sun.jna.CallbackProxy { *; }
+-keep class com.sun.jna.CallbackThreadInitializer { *; }
+-keep class com.sun.jna.Pointer { *; }
+-keep class com.sun.jna.Pointer$* { *; }
+-keep class com.sun.jna.PointerType { *; }
+-keep class com.sun.jna.IntegerType { *; }
+-keep class com.sun.jna.NativeMapped { *; }
+-keep class com.sun.jna.NativeMappedConverter { *; }
+-keep class com.sun.jna.Memory { *; }
+-keep class com.sun.jna.Memory$* { *; }
+-keep class com.sun.jna.NativeString { *; }
+-keep class com.sun.jna.NativeString$* { *; }
+-keep class com.sun.jna.StringArray { *; }
+-keep class com.sun.jna.WString { *; }
+-keep class com.sun.jna.Union { *; }
+-keep class com.sun.jna.NativeLong { *; }
+-keep class com.sun.jna.Platform { *; }
+-keep class com.sun.jna.Version { *; }
+-keep class com.sun.jna.WeakMemoryHolder { *; }
+-keep class com.sun.jna.JNIEnv { *; }
+-keep class com.sun.jna.Klass { *; }
+-keep class com.sun.jna.SymbolProvider { *; }
+-keep class com.sun.jna.LastErrorException { *; }
+-keep class com.sun.jna.TypeMapper { *; }
+-keep class com.sun.jna.TypeConverter { *; }
+-keep class com.sun.jna.ToNativeConverter { *; }
+-keep class com.sun.jna.FromNativeConverter { *; }
+-keep class com.sun.jna.ToNativeContext { *; }
+-keep class com.sun.jna.FromNativeContext { *; }
+-keep class com.sun.jna.MethodParameterContext { *; }
+-keep class com.sun.jna.MethodResultContext { *; }
+-keep class com.sun.jna.FunctionParameterContext { *; }
+-keep class com.sun.jna.FunctionResultContext { *; }
+-keep class com.sun.jna.CallbackParameterContext { *; }
+-keep class com.sun.jna.CallbackResultContext { *; }
+-keep class com.sun.jna.StructureReadContext { *; }
+-keep class com.sun.jna.StructureWriteContext { *; }
+-keep class com.sun.jna.InvocationMapper { *; }
+-keep class com.sun.jna.FunctionMapper { *; }
+-keep class com.sun.jna.AltCallingConvention { *; }
+-keep class com.sun.jna.VarArgsChecker { *; }
+-keep class com.sun.jna.VarArgsChecker$* { *; }
+-keep class com.sun.jna.ELFAnalyser { *; }
+-keep class com.sun.jna.ELFAnalyser$* { *; }
+-keep class com.sun.jna.internal.Cleaner { *; }
+-keep class com.sun.jna.internal.Cleaner$* { *; }
+-keep class com.sun.jna.internal.ReflectionUtils { *; }
+-keep class com.sun.jna.ptr.ByReference { *; }
+-keep interface com.sun.jna.Library { *; }
+-keep interface com.sun.jna.Callback { *; }
 # (aturan -dontwarn java.awt.**, * extends Structure, * implements
 #  Callback, * implements Library — TIDAK BERUBAH)
```

Perkiraan hemat: **≈ 2–3 KB terkompresi per APK** (22 class mati).
Risiko: rendah (bukti statis §5 + string refleksi), TAPI tetap butuh
bukti CI + perangkat: R8 full-mode + JNA refleksi adalah kombinasi
yang sudah 2x menggigit proyek ini (KSP, JNA-DISPATCH). Jangan
langsung digabung dengan perubahan R8 lain dalam satu commit —
satu perubahan, satu CI run, baca `usage.txt`.

### Usulan B — Strip `.symtab` `libjnidispatch.so` (≈ 10,5 KB per APK)

`readelf -SW` membuktikan `.so` JNA di APK **tidak di-strip**:
`.symtab` 5.424 B + `.strtab` 5.049 B = **10.473 B** per `.so`
(identik di 5.16.0 dan 5.17.0, kedua ABI). AGP menyalin `.so` AAR
apa adanya; `.symtab` tidak dibutuhkan loader Android (yang dipakai
`.dynsym`, yang strip pertahankan). Sketsa (BELUM diuji — butuh
validasi Gradle/CI, bukan klaim):

```kotlin
// app/build.gradle.kts — SKETSA, jangan tempel buta.
// Opsi paling aman: strip salinan .so JNA hasil merge SEBELUM packaging,
// di task yang depend on mergeDebugJniLibFolders, memakai llvm-strip
// dari NDK (atau `strip` bila tersedia di runner ubuntu-latest).
// Verifikasi wajib: CI hijau + `readelf -SW` APK hasil (symtab hilang,
// dynsym ada) + smoke test perangkat (launch + panggilan FFI pertama).
```

Perkiraan hemat: **≈ 10.473 B per APK** (Stored → 1:1). Risiko:
rendah-menengah — strip `.so` prebuilt adalah operasi standar, tapi
bila task Gradle salah sasaran (mis. ikut men-strip
`libmusictoday_core.so` yang masih dibutuhkan untuk debug simbol
crash) kerugiannya lebih besar dari hematnya. Batasi ke
`libjnidispatch.so` saja, dan simpan `.so` asli di CI artifact bila
perlu simbol crash.

### Yang SENGAJA tidak diusulkan

- **Menghapus dependensi JNA / ganti ke JNI langsung:** satu-satunya
  cara menghilangkan `.so` 168/126 KB + sebagian dex. TIDAK ada
  binding JNI UniFFI di repo ini; butuh spike (generate ulang binding
  + tulis JNI bridge + uji FFI penuh). Di luar lingkup audit ukuran;
  dicatat sebagai pekerjaan lanjutan, bukan usulan gelombang ini.
- **Menghapus `packaging.resources.excludes` JNA:** no-op yang benar —
  dipertahankan sebagai pengaman (lihat §2.4).
- **Menyentuh `-keep class uniffi.musictoday_core.**`:** binding
  adalah satu-satunya pemakai JNA; keep-nya sudah tepat.
- **Member-level narrowing JNA** (mis. hanya keep method tertentu di
  `Native`): JNA memakai refleksi atas nama member (Structure field,
  Library method, Callback); R8 tidak bisa membuktikan mana yang mati
  tanpa risiko crash start. Tidak diusulkan.

## 7. Yang masih butuh CI (tidak bisa dibuktikan di VM ini)

1. APK hasil CI run #15 (head `7e06948`, R8 debug + JNA 5.17.0):
   ukur ulang §2 di APK itu — ekspektasi: dex JNA mengecil (R8 buang
   member tak terpakai JNA lain), `.so` arm64 naik +8.192 B.
2. Bila Usulan A diterapkan (commit terpisah): CI hijau + baca
   `app/build/outputs/mapping/debug/usage.txt` — pastikan TIDAK ADA
   `uniffi.musictoday_core.**`, `com.musictoday.**`, atau class §6A
   yang terbuang; baca `mapping.txt`/`seeds.txt`.
3. Bila Usulan B diterapkan: `readelf -SW` `.so` di APK hasil +
   smoke test perangkat.
4. Smoke test perangkat untuk keduanya: launch, home/search/lirik
   (FFI lewat `Native.load("musictoday_core")`), play lagu — JNA yang
   rusak = crash di start atau FFI gagal, bukan sekadar APK mengecil.

## 8. Yang masih terbuka

- Baseline dex 13.255.134 B (dari paket tugas) tidak cocok dengan APK
  v3 (6.562.603 B terkompresi / 15.255.144 B tak terkompresi) —
  koordinator perlu menetapkan baseline tunggal + cara ukurnya.
- `ELFAnalyser` (4.850 B code + nested) dan `Native$AWT` (240 B):
  kandidat mati-runtime, belum dibuktikan per-instruksi — butuh
  audit lanjutan bila 5 KB dianggap layak dikejar (tidak disarankan).
- Keputusan penghapusan JNA total (JNI) belum ada — butuh keputusan
  Malik/koordinator + spike, bukan sekadar audit.
- APK v3 masih 5.16.0: jangan jadikan v3 patokan "sudah fix crash";
  APK pertama yang benar-benar 5.17.0 adalah hasil CI run #15 atau
  sesudahnya.
- Tidak ada perubahan perilaku produksi di audit ini (nol perubahan
  kode; hanya dokumen). Tidak ada file Rust disentuh → `cargo test`
  tidak dijalankan (tidak relevan; tidak ada yang bisa berubah).

## 9. Artefak kerja (lokal, bukan untuk komit)

- `/tmp/jna-audit/dexparse.py` — parser DEX (class/method/field/code).
- `/tmp/jna-audit/classrefs.py` — parser constant-pool `.class` + BFS.
- `/tmp/jna-audit/dex-jna.txt`, `jna-dex-classes.txt`,
  `jna-upstream-classes.txt`, `jna-516-classes.txt`,
  `jna-5.17.0.aar/.jar`, `jna-5.16.0.aar/.jar` — bukti ukur.
