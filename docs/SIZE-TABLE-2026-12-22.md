# Tabel Master Ukuran APK — MusicToday rebuild (APK v3)

**Tanggal ukur:** 2026-12-22 · **Worker:** B12 (paket audit ukuran APK)
**Sumber APK:** `~/workspace/musictoday-apk/v3/` (artefak pasca-optimasi "gila",
CI run yang menghasilkan artifact 16.831.391 B; APK di-unzip dari artifact itu)
**Cara ukur:** `scripts/measure-dex.sh <apk> [...]` — ulangi dengan perintah itu
untuk APK berikutnya. Skrip hanya butuh `python3` + `unzip`; tidak menjalankan
Gradle, tidak mengubah repo/APK. Parser DEX murni Python (tanpa dexdump).
**Satuan:** byte; 1 MiB = 1.048.576 B; 1 MB (desimal) = 1.000.000 B.
**Target Malik:** ≤ 5 MiB (5.242.880 B) per ABI.

## 1. Ukuran file APK

| ABI | Ukuran file | MiB | MB (desimal) | SHA-256 | vs target 5 MiB |
|---|---|---|---|---|---|
| arm64-v8a | 11.085.727 B | 10,57 | 11,09 | `c99e4e1e…bc320c3a` | FAIL, kelebihan 5.842.847 B |
| armeabi-v7a | 9.669.005 B | 9,22 | 9,67 | `09cb3d2d…2742467c` | FAIL, kelebihan 4.426.125 B |

SHA-256 lengkap: arm64
`c99e4e1eb6b9ef391e5b6c4e3cd4f8c4aec0999067040827f7a06654bc320c3a`,
armv7
`09cb3d2da1bbe992bfcd79b7ee1c081ce0e19c6f6835c626d118a1962742467c`.
Overhead struktur zip (ukuran file − total entri terkompresi): arm64 75.746 B,
armv7 71.276 B. Dex **byte-identik** di kedua APK (md5 classes.dex
`e1e8fe89…`, classes2.dex `52066e85…` — hanya .so yang berbeda per ABI).

## 2. Komposisi isi APK (terkompresi / tidak terkompresi)

| Kategori | arm64-v8a (comp / uncomp) | armeabi-v7a (comp / uncomp) |
|---|---|---|
| dex (2 entri) | 6.562.603 / 15.255.144 B | 6.562.603 / 15.255.144 B |
| .so (3 entri, STORED) | 3.959.320 / 3.959.320 B | 2.547.068 / 2.547.068 B |
| res/ + assets/ (170 entri) | 89.162 / 162.981 B | 89.162 / 162.981 B |
| AndroidManifest + resources.arsc | 338.391 / 347.308 B | 338.391 / 347.308 B |
| Lainnya (META-INF, .kotlin_builtins, dll; 92 entri) | 60.505 / 91.458 B | 60.505 / 91.458 B |
| **Total entri** | **11.009.981 / 19.816.211 B** | **9.597.729 / 18.403.959 B** |

Pangsa terhadap ukuran file: dex terkompresi 59,2% (arm64) / 67,9% (armv7);
.so 35,7% / 26,3%; sisanya (res + manifest + arsc + lainnya) 5,1% / 5,8%.

## 3. Dex per file

| File | Tidak terkompresi | Terkompresi | Kelas | Metode | Field | String | Byte-kode |
|---|---|---|---|---|---|---|---|
| classes.dex | 12.210.064 B | 5.300.677 B | 10.432 | 65.533 | 31.242 | 85.960 | 3.350.020 B |
| classes2.dex | 3.045.080 B | 1.261.926 B | 1.994 | 14.355 | 4.546 | 21.893 | 659.120 B |
| **Total** | **15.255.144 B** | **6.562.603 B** | **12.426** | **79.888** | **35.788** | **107.853** | **4.009.140 B** |

Catatan penting:

- classes.dex menampung **65.533 metode — nyaris batas 64K (65.536) per dex**,
  sehingga D8 terpaksa membuat classes2.dex. Ini normal, bukan cacat.
- Byte-kode (insns) hanya 4.009.140 B = **26,3% file dex** yang tidak
  terkompresi. Sisanya ~74% adalah tabel string/type/method/field, anotasi,
  dan debug info. Jadi "byte-kode per modul" di §5 adalah **proxy pangsa
  relatif antar modul, bukan ukuran byte-per-modul** — jangan dikutip sebagai
  "modul X = N byte di APK".

## 4. Native libs (.so)

| .so | arm64-v8a | armeabi-v7a |
|---|---|---|
| libmusictoday_core.so (Rust core) | 3.780.896 B | 2.413.320 B |
| libjnidispatch.so (JNA 5.17.0@aar) | 168.328 B | 126.496 B |
| libandroidx.graphics.path.so | 10.096 B | 7.252 B |
| **Total .so** | **3.959.320 B** | **2.547.068 B** |

Verifikasi: md5 .so Rust di repo `core/jniLibs/` **identik byte-per-byte**
dengan .so di dalam APK (arm64 `e56ce1cc…`, armv7 `ccce5d70…`) — .so di APK
adalah .so repo yang sudah di-strip. Semua .so disimpan STORED (tanpa
kompresi), jadi ukurannya masuk APK 1:1.

## 5. Rollup dex per modul (proxy byte-kode)

| Modul | Kelas | Metode | Byte-kode | % kode |
|---|---|---|---|---|
| Jetpack Compose | 3.960 | 22.249 | 1.275.064 B | 31,8% |
| Media3 / ExoPlayer | 3.276 | 21.583 | 1.119.984 B | 27,9% |
| OkHttp + Okio (jaringan) | 472 | 4.384 | 296.476 B | 7,4% |
| kotlinx-coroutines | 885 | 4.910 | 221.080 B | 5,5% |
| Kode aplikasi (com.musictoday.*) | 502 | 2.489 | 205.164 B | 5,1% |
| AndroidX inti (core/activity/appcompat/dll) | 648 | 3.026 | 182.514 B | 4,6% |
| WorkManager | 535 | 2.692 | 155.292 B | 3,9% |
| Coil 3 (gambar) | 433 | 2.293 | 109.158 B | 2,7% |
| Kotlin stdlib | 401 | 2.508 | 82.196 B | 2,1% |
| Navigation | 196 | 1.156 | 72.098 B | 1,8% |
| JNA | 130 | 1.047 | 68.406 B | 1,7% |
| kotlinx-serialization | 256 | 1.650 | 53.640 B | 1,3% |
| Guava | 254 | 1.617 | 52.280 B | 1,3% |
| Kode aplikasi (UniFFI binding Rust) | 167 | 1.725 | 51.856 B | 1,3% |
| Room + SQLite | 148 | 791 | 39.336 B | 1,0% |
| Lifecycle | 128 | 467 | 22.878 B | 0,6% |
| Accompanist | 6 | 36 | 1.228 B | 0,0% |
| Referensi framework Android (stub) | 25 | 2.993 | 300 B | 0,0% |
| Lainnya | 4 | 2.272 | 190 B | 0,0% |

**Bacaan:** Compose + Media3 = **59,7% byte-kode dex**. Kode aplikasi sendiri
(com.musictoday.* + UniFFI binding) hanya 6,4%. Dex bukan didominasi kode
aplikasi — didominasi dua framework besar. (Baris "Referensi framework" dan
"Lainnya" punya banyak metode tapi ~0 byte-kode: itu referensi metode
framework/eksternal yang hanya dideklarasikan di tabel method, tanpa badan
kode di dex.)

20 paket terbesar (per byte-kode): `androidx.media3.session` 162.556 B (4,1%),
`androidx.compose.material3` 98.714 B, `androidx.compose.ui.platform` 93.444 B,
`androidx.media3.common` 92.622 B, `androidx.compose.runtime` 91.928 B,
`androidx.media3.exoplayer` 84.320 B, `androidx.compose.ui.node` 82.940 B,
`okio` 76.600 B, `androidx.media3.session.legacy` 70.768 B,
`com.sun.jna` 64.250 B, `androidx.compose.foundation.text` 62.990 B,
`androidx.collection` 61.612 B, `okhttp3` 59.056 B,
`kotlinx.coroutines.channels` 58.942 B, `kotlinx.coroutines.flow` 57.136 B,
`androidx.media3.common.util` 54.634 B, `androidx.compose.animation.core`
52.184 B, `uniffi.musictoday_core` 51.856 B,
`androidx.media3.exoplayer.source` 51.632 B, `androidx.navigation` 51.580 B.
(Lihat output lengkap `scripts/measure-dex.sh` untuk daftar penuh per paket.)

## 6. res/ + assets/

- **assets/: TIDAK ADA** — 0 entri di APK, dan tidak ada `app/src/main/assets/`
  di repo. Bukan kehilangan; memang tidak ada aset yang dibundel.
- res/: 170 entri, 162.981 B tidak terkompresi / 89.162 B terkompresi.
  Isinya hampir semua dari dependensi: ~90 ikon `media3_*` (drawable-anydpi),
  ikon notifikasi/call di 5 densitas, layout notifikasi Media3, dan 5
  `ic_launcher.png` (355–1.230 B). res/ hanya **0,8% ukuran APK arm64** —
  bukan target penghematan yang berarti.
- Entri non-dex/.so/res terbesar: `resources.arsc` 335.804 B (STORED),
  `okhttp3/internal/publicsuffix/publicsuffixes.gz` 41.394 B,
  `kotlin/kotlin.kotlin_builtins` 18.653 B (terkompresi 5.129 B),
  `AndroidManifest.xml` 11.504 B (terkompresi 2.587 B),
  `META-INF/.../annotation/LICENSE.txt` 10.175 B (terkompresi 3.563 B).

## 7. Rekonsiliasi vs baseline (yang cocok dan yang tidak)

| Klaim baseline | Terukur (APK v3) | Status |
|---|---|---|
| dex 13.255.134 B "terkompresi" | 6.562.603 B terkompresi; 15.255.144 B tidak terkompresi | **TIDAK COCOK — lihat §7.1** |
| arm64 ~10,9 MB | 11.085.727 B = 11,09 MB desimal / 10,57 MiB | COCOK (pembulatan) |
| armv7 ~9,5 MB | 9.669.005 B = 9,67 MB / 9,22 MiB | COCOK (pembulatan) |
| .so strip arm64 3.780.896 B | 3.780.896 B (md5 cocok dengan repo) | COCOK PERSIS |
| .so strip armv7 2.413.320 B | 2.413.320 B (md5 cocok dengan repo) | COCOK PERSIS |
| R8 minify+shrinkResources aktif di debug | aktif (`app/build.gradle.kts:31-32`); release tetap false (:39) | COCOK |
| JNA 5.17.0@aar | `implementation("net.java.dev.jna:jna:5.17.0@aar")` (:173); libjnidispatch.so ada di APK | COCOK |
| ABI split aktif | `splits.abi` arm64-v8a + armeabi-v7a, tanpa universal APK (:52-60) | COCOK |

### 7.1 Selisih dex: 13.255.134 B vs 6.562.603 B terkompresi

Baseline "13.255.134 B terkompresi" **tidak tereproduksi** dari APK v3.
Angka terukur yang bisa diverifikasi siapa pun (zipfile/unzip -v): dex
terkompresi **6.562.603 B**, tidak terkompresi **15.255.144 B**. Baseline
tidak cocok dengan keduanya (bukan terkompresi, bukan tidak terkompresi).

Hipotesis yang bisa dicek (belum terbukti — **TERBUKA**):

1. **Penjumlahan ganda kedua ABI.** 2 × 6.562.603 = 13.125.206 B — selisih
   129.928 B (~1%) dari baseline. Dekat tapi tidak persis; tidak bisa
   dikonfirmasi tanpa catatan ukur aslinya.
2. **Baseline mengukur artefak pra-optimasi** (artifact 32.388.169 B, CI run #6)
   dan label "terkompresi" tertukar — artefak itu tidak ada di workspace
   (`~/workspace/musictoday-apk/` hanya berisi v3), jadi tidak bisa dicek.
3. **Baseline mengukur dex tidak terkompresi dari build yang berbeda.**

Yang pasti: untuk APK v3 yang ada di tangan, angka yang benar adalah
**6.562.603 B terkompresi / 15.255.144 B tidak terkompresi**. Semua worker B
wajib memakai angka ini sampai ada yang membuktikan sebaliknya dengan
artefak + perintah ukur yang bisa diulang. Pemilik baseline diminta
mengonfirmasi sumber angka 13.255.134 (artefak + perintah apa).

## 8. Kesenjangan ke target ≤ 5 MiB — implikasi untuk worker B

- arm64 harus memangkas **5.842.847 B**; armv7 **4.426.125 B**.
- Dex terkompresi (6.562.603 B) + .so arm64 (3.959.320 B) saja =
  **10.521.923 B — sudah 2,01× target**. Artinya: **target tidak mungkin
  tercapai dengan optimasi kecil** (buang res/, strip .so, hapus LICENSE —
  total yang bisa dihemat di luar dex+.so hanya ~0,5 MB).
- Jalur yang secara aritmetika bisa menutup kesenjangan hanya menyentuh
  dua blok besar: dex (Compose 31,8% + Media3 27,9% byte-kode) dan/atau
  .so Rust (3.780.896 B arm64). Keputusan soal itu (ganti/buang dependensi,
  revisi target, atau arsitektur ulang) adalah **keputusan Malik**, bukan
  worker B — angka di sini hanya memberi dasarnya.
- Peringatan: R8 **sudah aktif** di debug pada APK v3 ini. Jadi angka dex
  6.562.603 B terkompresi adalah angka *setelah* R8 — bukan angka sebelum
  optimasi yang masih bisa dipangkas besar-besaran oleh R8 saja.

## 9. Yang TIDAK diukur di sini (butuh perangkat/CI)

- Kompilasi Kotlin / R8: **tidak bisa dibuktikan di VM ini** (Gradle rusak:
  socket Java→Java loopback; hanya CI yang bisa membuktikan). Skrip ini
  hanya mengukur APK yang sudah jadi — ia tidak membuktikan APK berikutnya
  bisa di-build.
- Cold start < 2 dtk, RAM < 100 MB: butuh emulator/perangkat — tidak terukur.
- Ukuran APK setelah optimasi worker B lain: ulangi
  `./scripts/measure-dex.sh <apk-baru>` dan perbarui tabel ini (buat
  `docs/SIZE-TABLE-<tanggal>.md` baru, jangan timpa file ini agar riwayat
  tetap bisa dibandingkan).
