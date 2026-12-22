# B4 — Audit Ukuran APK: Coil 3 (coil-compose + coil-network-okhttp + coil-core)

- Worker: B4 (gelombang 50 agent, 2026-12-22)
- Repo: `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD lokal
  `bfff37c` saat audit (tugas menyebut `eb97e89`; HEAD sudah maju — audit dilakukan
  pada `bfff37c`, tidak ada file lain yang disentuh)
- APK yang diukur: `~/workspace/musictoday-apk/v3/` —
  `app-arm64-v8a-debug.apk` (11.085.727 B) dan `app-armeabi-v7a-debug.apk`
  (9.669.005 B), `versionName 1.0.0`, `versionCode 1`
- SHA-256 arm64: `c99e4e1eb6b9ef391e5b6c4e3cd4f8c4aec0999067040827f7a06654bc320c3a`
- SHA-256 armv7: `09cb3d2da1bbe992bfcd79b7ee1c081ce0e19c6f6835c626d118a1962742467c`
- Status: HANYA audit + laporan. Tidak ada perubahan perilaku produksi.
  Tidak ada file bersama yang dikomit. Proposal perubahan kode ada di §8
  sebagai diff persis yang BELUM diterapkan.

## 1. Ringkasan eksekutif

| Angka | Nilai (terukur) |
|---|---|
| Coil 3 di dex APK v3 (code bytes, tak terkompresi) | **143.942 B** — 433 class, 2.174 method |
| Pangsa Coil dari seluruh code dex | **2,81 %** (dari 5.128.932 B code, 12.426 class) |
| Estimasi pangsa Coil dari dex terkompresi | **≈ 184 KB** (2,81 % × 6.562.603 B) |
| Estimasi pangsa Coil dari APK arm64 | **≈ 1,7 %** (184.178 / 11.085.727 B) |
| OkHttp + Okio di dex (infra bersama, BUKAN beban Coil) | 362.412 B code ≈ 464 KB terkompresi (7,07 % code) |
| Modul Coil yang tak terpakai | **Tidak ada** — semua artefak dipakai (§5) |
| Kemenangan aman yang terkomit | Laporan ini (angka + bukti). Tidak ada pengurangan kode yang aman dan bermakna dari Coil — lihat §8 |

**Koreksi premis tugas (penting): APK v3 yang ada di disk TIDAK mengandung
`coil-network-okhttp`.** Buktinya di §3. APK v3 dibangun sebelum commit perbaikan
"gambar tidak muncul" (`e819a4b`, 2026-12-22 08:55 WIB); CI run sesudahnya
(`50949295999` + attempt #2) gagal di resolusi plugin KSP, jadi belum ada APK
pasca-fix. Semua angka Coil di bawah ini adalah angka APK v3 pra-fix; delta
penambahan network fetcher hanya bisa diestimasi (§7) sampai CI run #15
menghasilkan APK baru.

**Verdict jujur:** Coil itu kecil. Seluruh Coil ≈ 184 KB terkompresi (~1,7 %
APK arm64). Bahkan bila seluruh Coil dihapus (tidak mungkin — gambar butuh
loader), APK arm64 hanya turun 11,09 MB → ~10,9 MB. Target Malik ≤ 5 MB
per ABI **tidak bisa** dicapai lewat Coil. Komponen dominan dex adalah
Media3 (28,10 % code) dan `.so` native (3,78 MB arm64).

## 2. Cara ukur (reproducible)

Tidak ada `dexdump`/`apkanalyzer`/Android SDK di VM ini dan Gradle rusak di VM
ini, jadi pengukuran dilakukan langsung pada file APK + artefak Maven Central:

1. **Komposisi APK:** `python3 zipfile` — `compress_size`/`file_size` per entri
   (lebih teliti dari `unzip -l`). Dex terkompresi dihitung dari entri zip,
   bukan dari ukuran file hasil ekstrak.
2. **Per-package dex:** parser DEX murni-Python (`/tmp/b4-dex/dexpkg.py`,
   baca header → `type_ids` → `class_defs` → `class_data` → `code_item`;
   code bytes = `16 + 2 × insns_size` per method yang punya kode). Dijalankan
   pada `classes.dex` + `classes2.dex` hasil ekstrak APK arm64.
   Cross-check: `strings` pada dex untuk `coil3/network` (= 0) dan
   `OkHttpNetworkFetcher` (= 0).
3. **Artefak Coil:** diunduh dari Maven Central (`repo1.maven.org`,
   HTTP 200) — AAR Android + JAR JVM + POM + `.module` (Gradle metadata).
   Perhatian: artefak Android Coil 3 TIDAK bernama `coil-3.0.4.aar`
   (404 di Central maupun mirror Google); nama benarnya `coil-android`,
   `coil-core-android`, `coil-compose-android`, `coil-compose-core-android`,
   `coil-network-core-android` (lihat `.module` → `available-at`).
   `coil-network-okhttp` bahkan TIDAK PUNYA varian Android — hanya varian
   JVM (`coil-network-okhttp-jvm-3.0.4.jar`).
4. **Diff dex vs jar:** daftar class descriptor dari `class_defs` dex
   dibandingkan dengan daftar `.class` di `classes.jar` keempat AAR.
5. **ServiceLoader:** isi `META-INF/services/*` di semua AAR/JAR + `strings`
   pada file `.class` terkait (`FetcherServiceLoaderTarget`,
   `OkHttpNetworkFetcherServiceLoaderTarget`, `RealImageLoader`).

Catatan koreksi baseline tugas: "dex 13.255.134 B terkompresi" **tidak cocok**
dengan APK v3 — terukur dex terkompresi **6.562.603 B** (classes.dex
5.300.677 B + classes2.dex 1.261.926 B) dan tak terkompresi 15.255.144 B.
"arm64 ~10,9 MB" cocok secara kasar dengan 11.085.727 B (= 10,57 MiB).

## 3. TEMUAN KUNCI 1 — APK v3 tidak mengandung coil-network-okhttp

Tiga lapis bukti independen, semuanya dari file APK v3 itu sendiri:

1. **Dex parser:** tidak ada satu pun class package `coil3.network*` di
   `classes.dex` maupun `classes2.dex` (21 subpackage `coil3.*` terdaftar,
   `coil3.network` tidak ada). Seluruh Coil ada di `classes.dex`;
   `classes2.dex` tidak mengandung `coil3` sama sekali.
2. **`strings`:** `coil3/network` = 0 referensi di kedua dex;
   `OkHttpNetworkFetcher` = 0 referensi. Bandingkan: `coil3/` = 856
   referensi (dex1), `coil3/compose` = 145, `coil3/disk` = 41.
3. **`META-INF` APK:** hanya ada `coil-compose-core_release`,
   `coil-compose_release`, `coil-core_release`, `coil_release`
   (`.kotlin_module`); TIDAK ada `coil-network-*`. `META-INF/services/`
   di APK hanya berisi 2 file coroutines, bukan
   `coil3.util.FetcherServiceLoaderTarget`.

Artinya: pada APK v3, `RealImageLoader.addServiceLoaderComponents`
(mekanisme discovery fetcher — §6) tidak menemukan apa pun, sehingga
**semua cover art remote gagal** — persis bug "tidak ada gambar" yang
dilaporkan Malik 2026-12-22 08:03–08:11 WIB. Perbaikan (commit `e819a4b`)
belum pernah menghasilkan APK yang berhasil di-build.

## 4. TEMUAN KUNCI 2 — Kontribusi Coil di dex APK v3

### 4.1 Komposisi APK arm64 (terukur, per entri zip)

| Kategori | Terkompresi (B) | Tak terkompresi (B) |
|---|---|---|
| dex (classes.dex + classes2.dex) | 6.562.603 | 15.255.144 |
| native `.so` (3 file) | 3.959.320 | 3.959.320 |
| `resources.arsc` | 335.804 | 335.804 |
| `res/` | 89.162 | 162.981 |
| lainnya + `META-INF` | 63.092 | 102.962 |
| **Total file APK** | **11.085.727** | 19.816.211 |

Dex = 59,2 % APK arm64 (terkompresi). `.so` = 35,7 %.

### 4.2 Coil 3 per subpackage di dex (parser DEX, tak terkompresi)

Total dex: 12.426 class, 69.987 method berkode, 5.128.932 B code.

| Package | Class | Method | Code (B) | Pangsa code |
|---|---:|---:|---:|---:|
| `coil3.compose` | 68 | 310 | 28.518 | 0,56 % |
| `coil3.request` | 44 | 401 | 23.260 | 0,45 % |
| `coil3` (root) | 66 | 368 | 20.548 | 0,40 % |
| `coil3.util` | 46 | 196 | 13.682 | 0,27 % |
| `coil3.disk` | 20 | 135 | 9.856 | 0,19 % |
| `coil3.decode` | 59 | 173 | 9.278 | 0,18 % |
| `coil3.compose.internal` | 9 | 101 | 7.988 | 0,16 % |
| `coil3.intercept` | 15 | 65 | 7.136 | 0,14 % |
| `coil3.memory` | 21 | 109 | 6.674 | 0,13 % |
| `coil3.fetch` | 26 | 72 | 4.708 | 0,09 % |
| `coil3.size` | 20 | 109 | 4.572 | 0,09 % |
| `coil3.transition` | 10 | 64 | 4.066 | 0,08 % |
| `coil3.transform` | 3 | 14 | 1.598 | 0,03 % |
| `coil3.target` | 4 | 27 | 872 | 0,02 % |
| `coil3.map` + `coil3.key` | 10 | 25 | 1.066 | 0,02 % |
| `coil3.core` / `compose.core` / `compose.singleton` / `singleton` / `annotation` | 12 | 5 | 120 | 0,00 % |
| **Total `coil3.*`** | **433** | **2.174** | **143.942** | **2,81 %** |

Estimasi terkompresi (proporsional: 2,81 % × dex terkompresi 6.562.603 B):
**≈ 184.178 B ≈ 180 KB ≈ 1,7 % APK arm64.** Angka ini adalah estimasi
(code bytes bukan satu-satunya isi dex — ada string/type-id/annotation —
tapi proporsinya stabil; orde besarnya benar).

Konteks (code bytes, dari parser yang sama): `androidx.media3.*` 1.441.440 B
(28,10 %), `com.musictoday.*` 244.060 B (4,76 %), `okhttp3.*` 212.692 B
(4,15 %), `okio*` 149.720 B (2,92 %).

### 4.3 Dex vs artefak tak ter-shrink: R8 tidak membuang satu pun class Coil

Perbandingan set (dex `class_defs` vs `.class` di keempat `classes.jar`):

- Class Coil di jar (tak ter-shrink): **357** (coil-core-android 288 +
  coil-compose-core-android 57 + coil-compose-android 5 + coil-android 7).
- Class Coil di dex: **433** = 357 jar + **76 buatan R8/D8**
  (`$$ExternalSyntheticLambda*`, `$$ExternalSyntheticApiModelOutline*`,
  class `R`).
- **Class jar yang hilang dari dex: 0.**

Penyebabnya: `app/proguard-rules.pro` §5.6, `-keep class coil3.** { *; }`
— keep blanket yang menjadikan seluruh Coil sebagai root R8. Ini TERBUKTI
efektif penuh (bukan dugaan): tidak satu pun class Coil ter-strip meski
banyak yang tidak terpakai aplikasi (lihat §6).

## 5. Artefak Coil 3.0.4 (Maven Central, HTTP 200)

| Artefak (nama Android benar) | File | Ukuran (B) | Class | `.class` bytes |
|---|---|---:|---:|---:|
| `coil-android` | `coil-android-3.0.4.aar` | 9.575 | 7 | 18.664 |
| `coil-core-android` | `coil-core-android-3.0.4.aar` | 450.066 | 288 | 962.369 |
| `coil-compose-android` | `coil-compose-android-3.0.4.aar` | 12.918 | 5 | 35.416 |
| `coil-compose-core-android` | `coil-compose-core-android-3.0.4.aar` | 120.340 | 57 | 287.859 |
| **Subtotal yang ada di v3** | | **592.899** | **357** | **1.304.308** |
| `coil-network-core-android` | `coil-network-core-android-3.0.4.aar` | 60.160 | 40 | 128.851 |
| `coil-network-okhttp-jvm` | `coil-network-okhttp-jvm-3.0.4.jar` | 19.895 | 12 | 38.148 |
| **Subtotal network (BELUM di v3)** | | **80.055** | **52** | **166.999** |

Graf dependensi (dari POM + `.module`, terverifikasi):
`coil-compose` → `coil` + `coil-compose-core`; `coil-compose-core` →
`coil-core` + `foundation 1.6.11`; `coil` → `coil-core`;
`coil-network-okhttp` → `coil-core` + `coil-network-core` + `okhttp 4.12.0`.
Aplikasi mem-pin `okhttp 4.12.1` langsung (untuk `DownloadWorker`), jadi
resolusi Gradle memakai 4.12.1 — tidak ada duplikasi OkHttp.

**Tidak ada modul Coil tak terpakai.** `coil-gif`, `coil-svg`, `coil-video`
tidak dideklarasikan di `app/build.gradle.kts` (hanya `coil-compose:3.0.4`
baris 133 dan `coil-network-okhttp:3.0.4` baris 137). Keempat artefak yang
ada semuanya dipakai: `AsyncImage` butuh compose + compose-core + core.
`coil-network-okhttp` + `coil-network-core` WAJIB ada (tanpa itu gambar
remote gagal — §3).

Lain-lain (terukur, bukan dugaan):
- **Tidak ada `proguard.txt` (consumer rules) di satu pun AAR Coil** dan
  **tidak ada `META-INF/services` di AAR Android** — jadi tidak ada keep
  bawaan dari Coil yang menahan R8; yang menahan hanyalah
  `proguard-rules.pro` milik aplikasi.
- `coil-core-android` dan `coil-compose-core-android` membawa
  `baseline-prof.txt` (67.905 B + 25.302 B), tapi APK v3 **tidak mengandung
  `assets/dexopt/baseline.prof`** (0 entri `assets/` di APK) — jadi
  baseline profile menambah 0 byte ke APK v3.

## 6. TEMUAN KUNCI 3 — ServiceLoader: hanya network fetcher, dan keep-nya bolong

Dari isi jar + `strings` file `.class` (bukan dari ingatan):

- Satu-satunya file `META-INF/services` di seluruh Coil adalah di
  `coil-network-okhttp-jvm.jar`:
  `META-INF/services/coil3.util.FetcherServiceLoaderTarget` berisi
  `coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget`.
- Class itu `implements FetcherServiceLoaderTarget<Uri>` dengan method
  `factory(): NetworkFetcher.Factory` yang mengembalikan
  `OkHttpNetworkFetcher`.
- `RealImageLoader` (core) memuat target-target itu lewat
  `addServiceLoaderComponents` (string `ServiceLoader` ada 20× di dex v3,
  beserta referensi `FetcherServiceLoaderTarget` — sisi loader-nya ADA di
  v3, sisi target-nya TIDAK, karena artefaknya belum masuk).

Konsekuensi untuk `proguard-rules.pro` §5.6:

1. Komentar "Decoder/fetcher bawaan Coil di-load lewat ServiceLoader"
   **tidak akurat**: decoder/fetcher bawaan didaftarkan langsung di kode
   (`ComponentRegistry`), bukan via ServiceLoader. Hanya network fetcher
   yang lewat ServiceLoader.
2. Keep `-keep class * implements coil3.fetch.Fetcher` **TIDAK** menutup
   `OkHttpNetworkFetcherServiceLoaderTarget` (interface-nya berbeda:
   `coil3.util.FetcherServiceLoaderTarget`, bukan `Fetcher`). Hari ini
   class itu selamat hanya karena blanket keep `coil3.**`.
3. **Bila blanket keep dipersempit tanpa menambah keep untuk
   `FetcherServiceLoaderTarget`, gambar akan hilang diam-diam lagi** —
   persis bug yang baru diperbaiki. Ini risiko senyap, bukan crash.

## 7. Estimasi delta APK pasca-fix (coil-network-okhttp masuk)

Metode: proporsional `.class` bytes — network 166.999 B / Coil saat ini
1.304.308 B = 12,8 % × code Coil di dex 143.942 B ≈ **18.430 B code**,
× rasio deflate dex (6.562.603 / 15.255.144 = 0,4302) ≈ **≈ 8 KB
terkompresi** sebagai batas bawah; dengan overhead string/type-id per
class (52 class baru), batas atas wajar **≈ 25 KB terkompresi**.
**Estimasi: APK naik ≈ +8–25 KB** saat `coil-network-okhttp` +
`coil-network-core` masuk. Angka pasti hanya bisa dibaca dari APK hasil
CI run #15 — bukan dari estimasi ini.

## 8. Kemenangan aman — dan apa yang TIDAK dikomit

### 8.1 Yang sudah diputuskan aman: tidak ada artefak Coil yang dicopot

- Semua artefak dipakai; network pair wajib. Tidak ada `coil-gif/svg/video`.
- `coil3.disk` (9.856 B code, cache disk default ImageLoader) dan
  `coil3.memory` (6.674 B) dipertahankan: menghapusnya = perubahan perilaku
  (cover art di-download ulang tiap tampil) demi hemat < 10 KB. Bukan
  kemenangan aman.
- 9 call site `AsyncImage` sudah minimal: model hanya String URL
  (`smallThumbnail()?.url`, `thumb.url`, `state.coverUrl`,
  `song.thumbnailUrl`, `download.thumbnailUrl`), `placeholder`/`error`
  = `ColorPainter(surfaceVariant)` di semua 9 titik, tanpa
  `ImageRequest.Builder`, tanpa `transformations`, tanpa `crossfade`,
  tanpa `Target`/`Fetcher`/`Decoder` kustom, tanpa `ImageLoader` kustom
  di seluruh `app/src/main`. Tidak ada yang bisa dipangkas di call site.

### 8.2 PROPOSAL (tidak dikomit — file bersama, butuh CI + uji perangkat)

Satu-satunya trim yang tersisa adalah mempersempit blanket keep §5.6.
Perkiraan hematnya KECIL: paket yang mati-dari-penggunaan
(`coil3.transform` 1.598 B + `coil3.target` 872 B + sebagian
`coil3.transition` 4.066 B + `coil3.map/key` 1.066 B ≈ 7,6 KB code total,
dan hanya sebagian yang benar-benar ter-strip karena sebagian masih
ter-referensi dari kode painter/interceptor) → realistis **≈ 1–3 KB
terkompresi**. Set pastinya hanya terlihat di `usage.txt` R8 dari CI.

Diff persis yang diusulkan untuk `app/proguard-rules.pro` §5.6:

```diff
 # ---------------------------------------------------------------------
 # 5.6  Coil 3 (R14) — cover art lewat AsyncImage.
+#      2026-12-22 (B4): blanket keep lama menahan SELURUH Coil
+#      (dex v3: 0 dari 357 class ter-strip — bukti
+#      docs/analysis/B4-COIL-SIZE-AUDIT-2026-12-22.md §4.3).
+#      Dipersempit ke yang benar-benar butuh keep; hemat terukur
+#      diperkirakan hanya ~1-3 KB terkompresi (bukan jalan ke target
+#      5 MB). JANGAN terapkan tanpa CI + usage.txt + smoke test gambar
+#      di perangkat (lihat catatan di bawah).
 # ---------------------------------------------------------------------
--keep class coil3.** { *; }
+# ServiceLoader: SATU-SATUNYA discovery refleksi di Coil adalah network
+# fetcher (META-INF/services/coil3.util.FetcherServiceLoaderTarget ->
+# OkHttpNetworkFetcherServiceLoaderTarget). Tanpa keep ini, gambar remote
+# gagal DIAM-DIAM (bug APK v3). WAJIB dipertahankan bersama factory-nya.
+-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
 # Decoder/fetcher bawaan Coil di-load lewat ServiceLoader:
 -keep class * implements coil3.decode.Decoder { *; }
 -keep class * implements coil3.fetch.Fetcher { *; }
```

**Rekomendasi B4 (jujur):** hemat ~1–3 KB tidak sebanding dengan risiko
regresi senyap (gambar hilang tanpa crash, persis bug yang baru saja
menghabiskan satu hari). Terapkan proposal ini HANYA bila koordinator
memutuskan "kebersihan rules" lebih penting dari risikonya, dan HANYA
dengan tiga syarat: (1) CI build R8 sukses, (2) `usage.txt` dibaca —
tidak boleh ada `coil3.network.**` yang terbuang, (3) smoke test gambar
(home/search/player/library) lolos di perangkat. Bila satu syarat gagal,
kembalikan blanket keep. **Jangan gabungkan perubahan ini dengan
verifikasi perbaikan gambar dari CI run #15** — dua variabel berubah
sekaligus membuat diagnosis mustahil bila gambar hilang lagi.

### 8.3 Yang TIDAK diusulkan (dan alasannya)

- Menghapus Coil lalu load gambar manual (BitmapFactory + OkHttp):
  menghemat paling banyak ~184 KB tapi menulis ulang cache + lifecycle +
  Compose integration — perubahan perilaku besar, bukan kemenangan aman.
- Menonaktifkan disk/memory cache Coil: perubahan perilaku, hemat < 10 KB.
- Mengganti `coil-network-okhttp` dengan `coil-network-ktor`: tidak ada
  bukti lebih kecil (Ktor membawa runtime-nya sendiri) dan belum diukur —
  bukan klaim yang bisa dibuat di sini.

## 9. Apa yang masih butuh CI

1. **APK pasca-fix (CI run #15, head `7e06948`):** ukur ulang §4.2 pada
   APK baru — angka pasti delta network fetcher (estimasi §7: +8–25 KB)
   dan konfirmasi `coil3.network.*` hadir (52 class) + file
   `META-INF/services/coil3.util.FetcherServiceLoaderTarget` ikut
   ter-packing.
2. **Bila proposal §8.2 diterapkan:** build R8 CI + baca `usage.txt`
   (larangan: tidak ada `coil3.network.**` / `coil3.compose.**` /
   `com.musictoday.**` yang terbuang) + smoke test gambar di perangkat.
3. Kompilasi Kotlin HANYA bisa dibuktikan CI (Gradle rusak di VM ini) —
   laporan ini tidak mengubah satu baris pun kode Kotlin, jadi tidak ada
   yang perlu dibuktikan kompilasinya dari sisi B4.

## 10. Apa yang masih terbuka

- Versi JNA di APK v3 tidak bisa dipastikan dari file (tidak ada string
  versi di `libjnidispatch.so`); commit 5.17.0 (`d55c116`) bertanggal
  setelah CI run yang menghasilkan v3, jadi v3 hampir pasti masih 5.16.0
  — ini inferensi, bukan pengukuran.
- Set class yang benar-benar ter-strip oleh proposal §8.2 hanya bisa
  diketahui dari `usage.txt` CI (bukan dari analisis statis).
- Target ≤ 5 MB per ABI tetap tidak tercapai lewat Coil; keputusan
  arsitektur ukuran (dependensi besar / R8 agresif / revisi target)
  ada di tangan Malik + koordinator, bukan di paket ini.

## 11. Lampiran — perintah ukur ulang

```bash
# Komposisi APK
python3 -c "import zipfile; z=zipfile.ZipFile('app-arm64-v8a-debug.apk'); \
  [print(i.filename, i.compress_size, i.file_size) for i in z.infolist() if i.filename.endswith('.dex')]"
# Dex per-package (script di /tmp/b4-dex/dexpkg.py — salin ke workspace bila perlu dipakai ulang)
unzip -o -q app-arm64-v8a-debug.apk classes.dex classes2.dex
python3 dexpkg.py classes.dex classes2.dex | grep -E '^(coil3|okhttp3|okio|TOTAL)'
# Bukti tidak ada network fetcher di v3
strings classes.dex | grep -c 'coil3/network'   # -> 0
unzip -l app-arm64-v8a-debug.apk | grep -i coil # -> hanya 4 .kotlin_module, tanpa network
# Artefak (nama Android benar — BUKAN coil-3.0.4.aar)
# https://repo1.maven.org/maven2/io/coil-kt/coil3/coil-core-android/3.0.4/coil-core-android-3.0.4.aar
# https://repo1.maven.org/maven2/io/coil-kt/coil3/coil-network-okhttp-jvm/3.0.4/coil-network-okhttp-jvm-3.0.4.jar
```
