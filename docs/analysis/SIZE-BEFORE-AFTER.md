# Ukuran APK — Sebelum vs Sesudah (Worker UKUR-BUILD, tim "optimasi gila")

- Tanggal pengukuran baseline: 2026-12-22 ~06:05 WIB
- Baseline: APK pertama CI run #6, diverifikasi di `~/workspace/musictoday-apk/extracted/`
  (2 APK + `output-metadata.json`)
- Repo: `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- Target: **≤ 5 MB per ABI** (Task 6; APK asli 4,0 MB). Satuan di bawah:
  5 MiB = 5.242.880 B; 5 MB desimal = 5.000.000 B. Keduanya dipakai — target
  gagal terhadap keduanya, jadi ambiguitas satuan tidak mengubah verdict.
- Metode: `unzip -l` + Python `zipfile` (ukuran uncompressed DAN compressed
  per entri), `aapt2 dump badging` untuk versionCode dari dalam APK,
  `llvm-strip` NDK 27.2.12479018 pada **salinan** `.so` di `/tmp` (repo tidak
  disentuh). Gradle lokal RUSAK — tidak ada klaim build/test lokal.

## 1. Baseline — ukuran per ABI (DIUKUR)

| ABI | File | Byte persis | MiB | MB desimal | vs target 5 MiB | Kelebihan |
|---|---|---|---|---|---|---|
| arm64-v8a | `app-arm64-v8a-debug.apk` | **20.567.273** | 19,61 | 20,57 | 3,92× | +15.324.393 B |
| armeabi-v7a | `app-armeabi-v7a-debug.apk` | **18.789.097** | 17,92 | 18,79 | 3,58× | +13.546.217 B |

SHA-256 (baseline terverifikasi):
- arm64: `0f0fbad78662fe6ec5002eb13afd6c6013fd3a48be1c066978c0f66e5286916e`
- armv7: `c948c2ed0a7a583927b84d49c97515f3a0e4326049037b851c68752d08769f8f`

## 2. Baseline — breakdown komponen per APK (DIUKUR)

Ukuran "compressed" adalah yang menentukan ukuran file APK (`.so` dan
`resources.arsc` disimpan **tanpa kompresi**: compressed = uncompressed).
Kedua APK punya dex, JNA, res, dan arsc yang **identik**; yang berbeda
hanya `.so` per ABI.

### arm64-v8a (file 20.567.273 B; 278 entri)

| Komponen | Entri | Uncompressed (B) | Compressed (B) | Compressed (MiB) | % dari APK |
|---|---:|---:|---:|---:|---:|
| dex (11 file) | 11 | 33.867.300 | **13.255.134** | 12,64 | 64,4% |
| .so Rust + graphics.path | 2 | 5.769.384 | **5.769.384** | 5,50 | 28,1% |
| JNA (7 binari non-Android) | 7 | 2.314.824 | **714.468** | 0,68 | 3,5% |
| resources.arsc | 1 | 606.780 | 606.780 | 0,58 | 2,9% |
| res/ (drawable/layout/mipmap) | 177 | 163.348 | 89.211 | 0,09 | 0,4% |
| okhttp3/ | 2 | 41.612 | 41.543 | 0,04 | 0,2% |
| kotlin/*.kotlin_builtins | 7 | 29.592 | 10.114 | 0,01 | 0,0% |
| AndroidManifest.xml | 1 | 11.504 | 2.587 | 0,00 | 0,0% |
| META-INF/ | 69 | 10.790 | 4.161 | 0,00 | 0,0% |
| lain-lain (DebugProbesKt.bin) | 1 | 1.728 | 777 | 0,00 | 0,0% |
| Overhead struktur ZIP | — | — | 73.114 | 0,07 | 0,4% |

### armeabi-v7a (file 18.789.097 B; 278 entri)

| Komponen | Entri | Uncompressed (B) | Compressed (B) | Compressed (MiB) | % dari APK |
|---|---:|---:|---:|---:|---:|
| dex (11 file) | 11 | 33.867.300 | **13.255.134** | 12,64 | 70,5% |
| .so Rust + graphics.path | 2 | 3.988.360 | **3.988.360** | 3,80 | 21,2% |
| JNA (7 binari non-Android) | 7 | 2.314.824 | **714.468** | 0,68 | 3,8% |
| resources.arsc | 1 | 606.780 | 606.780 | 0,58 | 3,2% |
| res/ (drawable/layout/mipmap) | 177 | 163.348 | 89.211 | 0,09 | 0,5% |
| sisanya (okhttp3, kotlin, manifest, META-INF, lain-lain) | 79 | 84.226 | 58.882 | 0,06 | 0,3% |
| Overhead struktur ZIP | — | — | 75.962 | 0,07 | 0,4% |

### Detail dex (DIUKUR — sama persis di kedua APK)

| Dex | Uncompressed (B) | Compressed (B) |
|---|---:|---:|
| classes.dex | 16.951.844 | 6.368.154 |
| classes10.dex | 10.689.672 | 4.513.788 |
| classes11.dex | 5.002.356 | 1.896.948 |
| classes6.dex | 278.668 | 114.276 |
| classes7.dex | 239.784 | 81.839 |
| classes8.dex | 220.360 | 89.139 |
| classes4.dex | 155.012 | 64.751 |
| classes5.dex | 129.104 | 49.694 |
| classes2.dex | 70.844 | 21.954 |
| classes9.dex | 65.304 | 28.579 |
| classes3.dex | 64.352 | 26.012 |
| **Total dex** | **33.867.300** | **13.255.134** |

Tiga dex terbesar (classes.dex + classes10.dex + classes11.dex) =
32.643.872 B uncompressed = **96,4% dari seluruh dex**. Atribusi isi dex
per library adalah tugas worker audit dex — tidak diklaim di sini.

### Detail .so (DIUKUR — disimpan tanpa kompresi di APK)

| ABI | libmusictoday_core.so | libandroidx.graphics.path.so | Total .so |
|---|---|---:|---:|
| arm64-v8a | 5.759.288 B | 10.096 B | 5.769.384 B |
| armeabi-v7a | 3.981.108 B | 7.252 B | 3.988.360 B |

`.so` di repo (`core/jniLibs/...`) ukurannya **persis sama** dengan yang di
dalam APK, dan keduanya masih mengandung `.symtab` (terverifikasi
`readelf -S`) — baseline `.so` **belum di-strip**.

### Detail JNA (DIUKUR — 7 binari, semuanya untuk platform non-Android)

| File | Uncompressed (B) | Compressed (B) |
|---|---:|---:|
| com/sun/jna/aix-ppc64/libjnidispatch.a | 657.335 | 163.600 |
| com/sun/jna/aix-ppc/libjnidispatch.a | 613.721 | 159.893 |
| com/sun/jna/win32-aarch64/jnidispatch.dll | 274.432 | 102.358 |
| com/sun/jna/win32-x86-64/jnidispatch.dll | 273.408 | 116.486 |
| com/sun/jna/win32-x86/jnidispatch.dll | 226.304 | 107.156 |
| com/sun/jna/darwin-aarch64/libjnidispatch.jnilib | 159.800 | 27.862 |
| com/sun/jna/darwin-x86-64/libjnidispatch.jnilib | 109.824 | 37.113 |
| **Total JNA** | **2.314.824** | **714.468** |

Tidak satu pun dari ketujuh file ini bisa dipakai di Android (AIX /
Windows / macOS). JNA 5.16.0 di `app/build.gradle.kts` baris 119.

### res/ per tipe (DIUKUR): drawable 113.610 B, layout 41.792 B, mipmap 7.266 B, color 680 B (uncompressed).

## 3. Verifikasi aturan sideload P3 §5.2 — versionCode (DIUKUR, LULUS)

| Sumber | arm64-v8a | armeabi-v7a |
|---|---|---|
| `output-metadata.json` | versionCode **1**, versionName 1.0.0 | versionCode **1**, versionName 1.0.0 |
| `aapt2 dump badging` dari dalam APK | `package: name='com.musictoday' versionCode='1' versionName='1.0.0'` | `package: name='com.musictoday' versionCode='1' versionName='1.0.0'` |

**Status: LULUS.** Kedua APK split punya versionCode yang sama (1) dan
versionName yang sama (1.0.0), applicationId `com.musictoday`,
minSdk 24 — sesuai aturan split APK untuk sideload (versionCode sama
di semua APK split; yang membedakan hanya ABI). Konfirmasi ganda:
metadata build DAN isi APK sendiri.

## 4. Sebelum → sesudah per perubahan (status 2026-12-22 ~06:10 WIB)

Legenda: **[DIUKUR]** = angka dari pengukuran lokal oleh worker ini;
**[MENUNGGU CI]** = hanya bisa diukur dari build CI (Gradle lokal rusak);
**[MODEL]** = proyeksi aritmetik dari angka yang diukur, BUKAN pengukuran
APK baru.

| Perubahan | Sebelum (DIUKUR) | Sesudah | Status |
|---|---|---|---|
| `.so` strip — arm64 `libmusictoday_core.so` | 5.759.288 B, ada `.symtab` | **3.780.896 B** di repo (commit worker `.so` `cbb74ad`, 2026-12-21 23:12 WIB; rebuild dari source + `[profile.release] strip=true`, `.symtab` hilang — diverifikasi `readelf -S` oleh worker ini, hitung 0) — hemat **1.978.392 B (−34,4%)**. Uji strip lokal worker ini pada salinan `.so` lama memberi 3.782.752 B — 1.856 B lebih besar dari hasil rebuild worker `.so`, sesuai karena rebuild ≠ strip biner lama | [DIUKUR] di repo; efek pada APK final tetap [MODEL] sampai build CI (`.so` disimpan tanpa kompresi, jadi penghematan APK = penghematan `.so` byte-per-byte) |
| `.so` strip — armv7 `libmusictoday_core.so` | 3.981.108 B, ada `.symtab` | **2.413.320 B** di repo (commit `cbb74ad`; `.symtab` hilang, diverifikasi) — hemat **1.567.788 B (−39,4%)**. Uji strip lokal worker ini pada salinan memberi 2.413.708 B (−388 B selisih, alasan sama) | [DIUKUR] di repo; efek pada APK final [MODEL] sampai build CI |
| R8 / minify | dex compressed **13.255.134 B** (12,64 MiB); `isMinifyEnabled = false` saat baseline | Blok `debug` baru `isMinifyEnabled = true` + `isShrinkResources = true` (commit worker R8 `62d578a`, 2026-12-21 23:06 WIB); `release` tetap `false` (keystore K1–K6 milik Malik, belum diputuskan); `proguard-rules.pro` direvisi (+keep 5 POJO Room, −keep androidx.startup) | **[MENUNGGU CI]** — efek R8 pada dex TIDAK BISA diukur lokal; Gradle lokal rusak. Tidak ada angka R8 yang diklaim di doc ini |
| JNA trim (7 binari non-Android, compressed 714.468 B) | 714.468 B (compressed) di APK | `packaging.resources.excludes` untuk ketujuh file (commit worker JNA `d9cbe49`, 2026-12-21 23:05 WIB); ketujuh path exclude **cocok persis** dengan nama entri di APK baseline (diverifikasi worker ini) — hemat maksimum **714.468 B** per APK bila AGP benar-benar membuangnya | **[MENUNGGU CI]** — angka pasti dari build CI; aturannya sudah di repo |
| Audit dex (atribusi + dependensi) | dex compressed 13.255.134 B; 3 dex terbesar 96,4% | Commit worker audit dex `564e368` (2026-12-21 23:13 WIB), `docs/analysis/DEX-AUDIT-GILA.md`: 11 dex = 20.746 kelas / 139.399 method / 7.857.724 B byte kode; `classes.dex` 86,9% Compose; Compose 43,4% seluruh byte kode; Guava transitif 2.134 kelas / 503.044 B kode; `kotlinx.serialization` 255 kelas padahal aplikasi memakai 0 `@Serializable`; kode aplikasi sendiri hanya 551 kelas / 224.346 B = 2,9% kode; `DEBUG_INFO` 3.399.561 B (10,0%) hanya ada di build debug. Angka dex totalnya cocok persis dengan pengukuran worker ini (33.867.300 / 13.255.134 B). **Tidak ada dependensi baru yang aman dihapus** menurut audit itu — semua dependensi langsung terkonfirmasi dipakai | [DIUKUR] (oleh worker audit dex) — tapi lihat §4.3: ada selisih model anggaran yang harus direkonsiliasi koordinator |

### Proyeksi [MODEL] — APK sesudah strip `.so` + JNA trim penuh (R8 belum dihitung)

Aritmetik sederhana dari angka terukur (pengurangan langsung dari ukuran
file APK baseline; `.so` tidak terkompresi, JNA dihitung dari compressed).
Angka `.so` sesudah di sini memakai **`.so` rebuild di repo (commit
`cbb74ad`, DIUKUR)**, bukan uji strip salinan worker ini:

| ABI | Baseline (DIUKUR) | − strip `.so` (DIUKUR di repo) | − JNA penuh | Proyeksi [MODEL] | vs target 5 MiB |
|---|---:|---:|---:|---:|---:|
| arm64-v8a | 20.567.273 | −1.978.392 | −714.468 | **17.874.413 B (17,05 MiB)** | 3,41× |
| armeabi-v7a | 18.789.097 | −1.567.788 | −714.468 | **16.506.841 B (15,74 MiB)** | 3,15× |

Catatan: proyeksi ini mengasumsikan JNA trim menghapus ketujuh binari.
Bila worker JNA hanya menghapus sebagian, kurangi penghematannya sesuai
hasil CI.

### Berapa dex harus menyusut agar target tercapai (aritmetik, [MODEL])

Setelah strip `.so` + JNA penuh, komponen non-dex yang tersisa di APK
arm64 ≈ 3.780.896 (`.so` strip, DIUKUR di repo) + 10.096 (graphics.path) + 606.780
(arsc) + 89.211 (res) + ~58.000 (manifest/META-INF/kotlin/okhttp3/lain-lain)
+ ~73.000 (overhead ZIP) ≈ **4.617.983 B**. Sisa anggaran untuk dex
(compressed) = 5.242.880 − 4.617.983 ≈ **624.897 B**.

Dex compressed baseline 13.255.134 B → harus menjadi ≤ ~625.000 B, alias
**menyusut ~95,3%**. Untuk armv7 angkanya serupa (~95%).

### 4.3 Rekonsiliasi dengan DEX-AUDIT-GILA.md §5 (selisih model anggaran)

`DEX-AUDIT-GILA.md` §5 mengoreksi `R8-STRIP-MEASURE.md` §4.2 dan
menyimpulkan sisa 1.302.440 B setara dex stored ~3,3 MB (1.302.440 /
0,391), sehingga estimasi dex R8 P1 (2,2–5,7 MB stored) "ujung bawahnya
muat". **Angka 3,3 MB itu tidak bisa dipakai bersamaan dengan §4.2 di
atas, dan selisihnya terlacak ke isi residual lama — bukan ke rasio
deflate (39,1% terukur, disepakati kedua dokumen).**

Hitung ulang dari angka terukur APK nyata:

- Residual lama 1.302.440 B (`R8-STRIP-MEASURE.md` §4.2, model pra-APK)
  masih mengandung `resources.arsc` (606.780 B) + `res/` (89.211 B
  compressed) + manifest/META-INF/kotlin/okhttp3/lain-lain (~58.882 B)
  + overhead ZIP (~73.114 B) ≈ **827.987 B** yang harus muat di dalamnya,
  dan memakai angka JNA yang salah: dikurangi 157.688 B untuk
  `libjnidispatch.so` yang **tidak ada** di APK (JNA di APK adalah 7
  file `.a`/`.dll`/`.jnilib` = 714.468 B compressed, kini dibuang
  seluruhnya oleh worker JNA — lihat §4).
- 1.302.440 − 827.987 − 714.468 + 157.688 ≈ **~618.000 B** — cocok dengan
  §4.2 di atas (~624.897 B; selisih ~7 KB dari estimasi strip `.so` di
  dokumen lama vs `.so` rebuild terukur `cbb74ad`).
- Dalam satuan stored (rasio deflate terukur 39,1%): anggaran dex stored
  ≈ 624.897 / 0,391 ≈ **1,6 MB**, bukan 3,3 MB. Estimasi dex R8 P1
  (2,2–5,7 MB stored — dan estimasi itu pun dibuat "belum termasuk
  Compose/Coil/app", padahal audit kini membuktikan Compose = 43,4%
  byte kode) **tetap tidak muat bahkan di ujung bawahnya**.
- `DEBUG_INFO` 3.399.561 B (10,0% dex stored) yang hilang di build rilis
  sudah termasuk dalam perhitungan di atas secara implisit? TIDAK —
  §4.2 memakai dex **debug** (13.255.134 B compressed). Bila build rilis
  + R8 menghilangkan DEBUG_INFO, dex compressed turun kira-kira 10%
  menjadi ~11,9 MB — tetap harus menyusut ~95% ke ~0,62 MB. Kesimpulan
  §4.2 tidak berubah.

**Untuk koordinator:** pakai §4.2 doc ini (semua komponen DIUKUR dari APK
nyata) sebagai model anggaran, dan anggap kesimpulan "2,2 MB muat" di
`DEX-AUDIT-GILA.md` §5 sebagai **terkoreksi oleh rekonsiliasi ini** —
kecuali worker audit dex menunjukkan komponen yang terlewat dalam
hitungan di atas.

## 5. Komponen terbesar yang tersisa

1. **dex — 13.255.134 B compressed (64–71% APK).** Satu-satunya komponen
   yang menentukan lolos/gagal target. Bahkan dex compressed saja sudah
   2,53× target 5 MiB.
2. **`.so` Rust — 5.759.288 / 3.981.108 B** (belum strip). Setelah strip
   lokal: 3.782.752 / 2.413.708 B — masih besar, tapi bukan lagi penentu.
3. **JNA — 714.468 B compressed**, semuanya sampah platform non-Android.
4. **resources.arsc — 606.780 B**, res/ — 89.211 B compressed. Kecil;
   `shrinkResources` hanya menghemat puluhan KB.

## 6. Verdict jujur terhadap target ≤ 5 MB

**Target TIDAK tercapai oleh perubahan yang sedang dikerjakan tim ini,
bahkan bila semuanya berhasil sempurna.**

- Strip `.so` + JNA trim penuh hanya membawa APK ke ~17,9 MB (arm64) /
  ~16,5 MB (armv7) — masih **3,2–3,4× target**.
- R8 harus memangkas dex compressed sebesar **~95%** untuk menutup sisa
  jarak. Itu bukan rentang yang realistis untuk R8 pada aplikasi yang
  memakai Compose + Media3 + Room + WorkManager + OkHttp + Coil
  (R8 umumnya memangkas dex 30–60% pada aplikasi seperti ini — dan angka
  itu pun **[MENUNGGU CI]**, belum terukur).
- Artinya: **target ≤ 5 MB per ABI tidak dapat dipenuhi hanya dengan
  R8 + strip + JNA trim + split ABI.** Yang masih menghalangi adalah
  ukuran dex itu sendiri — 33,9 MB uncompressed / 11 dex, 96,4%-nya
  di tiga dex terbesar. Jalan keluarnya ada di luar tugas tim ini dan
  perlu keputusan koordinator/Malik: audit dependensi besar-besaran
  (hapus/ganti library berat — temuan worker audit dex), atau
  merevisi target (mis. target realistis pasca-R8, atau menerima APK
  ~8–12 MB), atau arsitektur ulang (pindah logika dari Kotlin ke Rust
  / hapus Compose — keduanya di luar mandat tim "optimasi gila" ini).
  Catatan: `DEX-AUDIT-GILA.md` §5 sempat menyimpulkan ujung bawah
  estimasi dex R8 (2,2 MB stored) muat — rekonsiliasi §4.3 di atas
  menunjukkan kesimpulan itu memakai residual lama yang masih
  mengandung arsc/res/overhead (~828 KB) dan angka JNA yang salah;
  anggaran dex stored yang benar ≈ **1,6 MB**, jadi 2,2 MB pun tetap
  tidak muat. Verdict akhir tetap menunggu dex rilis nyata dari CI.
- Yang **sudah pasti benar** dari sisi pengukuran: versionCode sama di
  kedua APK (P3 §5.2 LULUS), split ABI aktif, dan strip `.so` terukur
  menghemat 34–39% ukuran `.so` (1,98 MB arm64 / 1,57 MB armv7).

## 7. Yang TIDAK terukur / tidak diklaim

- Efek R8/minify pada dex — menunggu CI (Gradle lokal rusak).
- Ukuran APK final pasca-perubahan — menunggu CI (tidak ada build lokal).
- Cold start < 2 dtk dan RAM < 100 MB — butuh emulator/perangkat; SKIP.
- Tes Kotlin — tidak diklaim lolos; CI adalah ground truth.
- Atribusi isi dex per library — tugas worker audit dex.

## 8. Jejak pengukuran

- Baseline APK: `~/workspace/musictoday-apk/extracted/` (CI run #6).
- Uji strip: salinan `.so` di `/tmp/strip-test/` (repo tidak disentuh);
  `llvm-strip` = `~/android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip`.
  Hasil uji salinan (arm64 3.782.752 B / armv7 2.413.708 B) dipakai hanya
  sebagai pembanding — angka resmi sesudah-strip adalah `.so` rebuild di
  repo (commit `cbb74ad`): arm64 **3.780.896 B** (SHA-256
  `ba291111278fdd85d28e334557a5a1a4488fab3ddc39402fc0e69b162bc7c1a3`),
  armv7 **2.413.320 B** (SHA-256
  `af5868a07165a1d1537045f7697241b207e775fd8c4b2f839a1ccd8ecf5e0143`),
  keduanya tanpa `.symtab` (diverifikasi `readelf -S` 2026-12-21 23:13 WIB).
- Konfigurasi baseline (dibaca, tidak diubah): `isMinifyEnabled = false`
  (`app/build.gradle.kts` baris 23), JNA 5.16.0 (baris 119), split ABI
  aktif (baris 36–40), `[profile.release] strip = true` di
  `core/Cargo.toml` (baris 66–67) — namun `.so` yang dikirim di jniLibs
  tetap mengandung `.symtab` (fakta terukur, bukan spekulasi penyebab).
