# Audit Ukuran Compose — MusicToday Rebuild (Worker B1, Gelombang 50 Agent)

- **Tanggal:** 2026-12-22 ~12:40 WIB
- **Worker:** B1 (paket audit ukuran APK — Compose)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD lokal `eb97e89`
- **Sumber ukur:** `~/workspace/musictoday-apk/v3/` — `app-arm64-v8a-debug.apk`
  (11.085.727 B) dan `app-armeabi-v7a-debug.apk` (9.669.005 B).
  Ini APK **pasca-R8** (R8 minify + shrinkResources aktif di debug) —
  beda dengan `DEX-AUDIT-GILA.md` yang mengukur APK pra-R8 dari CI run #6.
- **Alat:** parser DEX tulisan sendiri `docs/analysis/tools/dexmap.py`
  (Python stdlib saja, tanpa androguard/dexdump — keduanya tidak ada di VM
  ini) + `zipfile` Python untuk ukuran terkompresi di dalam ZIP APK.
  **Gradle TIDAK dijalankan** (rusak di VM ini); tidak ada klaim kompilasi
  Kotlin lolos. CI adalah ground truth.
- **Dokumen acuan (dibaca dulu):** `docs/analysis/DEX-AUDIT-GILA.md`
  (audit dex pra-R8), `docs/analysis/DEPS-AUDIT.md`,
  `docs/analysis/R8-STRIP-MEASURE.md`, `app/build.gradle.kts`,
  `app/proguard-rules.pro` (milik B11 — TIDAK diubah).

## 0. Ringkasan eksekutif

1. **Compose = 3.960 kelas / 1.275.064 B byte kode (insns) = 31,8% dari
   seluruh byte kode dex** (total 12.426 kelas / 4.009.140 B). Estimasi
   kontribusi ke dex terkompresi ≈ **2,09 MB** (≈19% dari file APK arm64
   11,0 MB; ≈21,7% dari APK armv7 9,6 MB). Lihat §1 untuk cara hitung.
2. **R8 sudah memangkas Compose berat-berat.** Vs audit pra-R8
   (`DEX-AUDIT-GILA.md`): byte kode Compose 3.411.926 → 1.275.064 B
   (**−62,6%**); total byte kode dex 7.857.724 → 4.009.140 B (−49,0%);
   dex terkompresi 13.255.134 → 6.562.603 B (−50,5%). Yang tersisa di dex
   adalah minimum yang terjangkau (reachable) dari dependensi saat ini.
3. **NOL kemenangan aman yang tersisa di dalam paket Compose.**
   Semua komponen material3 yang tidak dipakai SUDAH absen dari dex
   (§3); `ui-tooling-preview` = 0 kelas; `material-icons` = 0 kelas.
   Tidak ada dependensi Compose langsung yang bisa dihapus (semua dipakai,
   §4) dan tidak ada aturan R8 baru yang aman (§5).
4. Satu-satunya kandidat terukur adalah **`androidx.compose.animation`
   (80.098 B kode ≈ 131 KB dex terkompresi)** yang ditarik
   `navigation-compose` (NavHost) padahal aplikasi memakai **0 API
   animasi** — tapi menghapusnya butuh mengganti NavHost dengan navigasi
   manual = perubahan perilaku/arsitektur. Dilaporkan sebagai **usulan P1**
   (§5), BUKAN diimplementasikan.
5. **Komit ini hanya dokumen** (laporan + alat ukur). Tidak ada perubahan
   kode produksi, tidak ada perubahan `build.gradle.kts` /
   `proguard-rules.pro`, tidak ada sentuhan Rust. Tidak ada yang butuh
   pembuktian CI dari komit ini.

## 1. Angka utama + cara ukur

### 1.1 Dex di dalam APK v3 (zipfile, ukuran terkompresi/deflate)

| | arm64-v8a | armeabi-v7a |
|---|---|---|
| File APK | 11.085.727 B | 9.669.005 B |
| `classes.dex` terkompresi | 5.300.677 B (stored 12.210.064 B) | sama persis |
| `classes2.dex` terkompresi | 1.261.926 B (stored 3.045.080 B) | sama persis |
| **Dex terkompresi total** | **6.562.603 B (59,6% APK)** | **6.562.603 B (68,4% APK)** |
| Dex stored total | 15.255.144 B | 15.255.144 B |
| res + resources.arsc terkompresi | 424.966 B | 424.966 B |

Dex **identik byte-per-byte di kedua APK** (ukuran terkompresi sama);
dex tidak bergantung ABI.

### 1.2 Byte kode per paket (dexmap.py — jumlah `insns_size * 2` semua method)

Parser membaca header DEX → `string_ids` → `type_ids` → `class_defs` →
`class_data` → `code_item.insns_size` per kelas, lalu mengelompokkan
per paket. Total: **12.426 kelas, 4.009.140 B byte kode**.

| Paket | Kelas | Byte kode | % kode dex |
|---|---|---|---|
| `androidx.compose.ui` | 1.880 | 551.044 | 13,7% |
| `androidx.compose.foundation` | 1.130 | 312.022 | 7,8% |
| `androidx.compose.runtime` | 434 | 190.542 | 4,8% |
| `androidx.compose.material3` | 196 | 128.734 | 3,2% |
| `androidx.compose.animation` | 276 | 80.098 | 2,0% |
| `androidx.compose.material` (ripple, lama) | 44 | 12.624 | 0,3% |
| **Compose total** | **3.960** | **1.275.064** | **31,8%** |
| `androidx.media3` (pembanding, terbesar) | 3.276 | 1.119.984 | 27,9% |
| `com.musictoday` (kode aplikasi) | 502 | 205.164 | 5,1% |

### 1.3 Dari byte kode ke ukuran APK (estimasi, diberi label jujur)

Byte kode bukan seluruh isi dex (ada string/method-ref/anotasi/debug-info),
jadi kontribusi Compose ke dex terkompresi diestimasi dengan skala:

- Rasio dex terkompresi per byte kode = 6.562.603 / 4.009.140 ≈ **1,637**.
- Compose: 1.275.064 × 1,637 ≈ **2.087.000 B ≈ 2,0 MB** dex terkompresi.
- ≈ **19,0%** dari APK arm64 (11.009.981 B total ZIP) dan **21,7%** dari
  APK armv7 (9.597.729 B total ZIP).

Asumsi skala ini: pangsa Compose atas section dex non-kode ≈ pangsa
atas byte kode. Angka keras yang terverifikasi adalah **31,8% byte kode**;
angka **2,09 MB** adalah estimasi dengan metode di atas, bukan hasil
ukur langsung per-byte dex (parser tidak mengatribusikan string/ref
per kelas — lihat §6).

### 1.4 Sub-paket Compose terbesar (byte kode)

| Sub-paket | Kelas | Byte kode | Keterangan |
|---|---|---|---|
| `foundation.text` | 448 | 132.270 | TextField/seleksi — ditarik `OutlinedTextField` (§4) |
| `ui.text` | 430 | 121.300 | Mesin teks Compose |
| `ui.platform` | 318 | 97.354 | `AndroidComposeView`, aksesibilitas |
| `ui.node` | 176 | 82.940 | Layout/modifier node |
| `ui.graphics` | 321 | 74.852 | Grafis/vektor |
| `foundation.lazy` | 186 | 53.970 | `LazyColumn`/`LazyRow` (dipakai) |
| `animation.core` | 180 | 52.184 | Inti animasi (lihat P1) |
| `ui.focus` | 76 | 47.600 | Sistem fokus (dibutuhkan text field) |
| `runtime.snapshots` | 53 | 37.410 | Snapshot state (inti runtime) |
| `foundation.gestures` | 137 | 36.340 | Gestur/scroll |
| `foundation.layout` | 130 | 33.678 | `Column`/`Row`/`Box` (dipakai) |
| `material3.internal` + `tokens` | 57 | 30.020 | Internal + design token material3 |
| `ui.window` | 66 | 15.262 | Dialog/window (dipakai `Dialog`? tidak — lihat §3) |
| `ui.semantics` | 48 | 12.988 | Aksesibilitas |
| `material.ripple` | 44 | 12.624 | Ripple material lama, dipakai material3 |
| `foundation.contextmenu` | 30 | 12.212 | Menu konteks teks (ditarik text field) |
| `material3 OutlinedTextFieldKt` | 1 | 11.270 | Kelas tunggal terbesar material3 |
| `ui.contentcapture` | 17 | 7.844 | Referensi internal `AndroidComposeView` |
| `ui.scrollcapture` | 25 | 4.068 | Referensi internal `AndroidComposeView` |
| `ui.autofill` | 30 | 3.384 | Referensi internal `AndroidComposeView` |
| `ui.draganddrop` | 14 | 1.658 | Referensi internal `AndroidComposeView` |

## 2. R8 sudah memangkas Compose (perbandingan vs pra-R8)

| | Pra-R8 (DEX-AUDIT-GILA.md, CI run #6) | Pasca-R8 (APK v3, ukur ini) |
|---|---|---|
| Byte kode Compose | 3.411.926 B (43,4%) | **1.275.064 B (31,8%)** |
| Byte kode dex total | 7.857.724 B | **4.009.140 B** |
| Dex terkompresi | 13.255.134 B | **6.562.603 B** |
| `androidx.compose.material` (lama) | 340 kelas / 232.104 B | **44 kelas / 12.624 B** (hanya ripple) |
| `ui-tooling-preview` | 19 kelas | **0 kelas** |
| `material3.TimePickerKt` / `AppBarKt` | hadir (25 KB+) | **absen** |

Kesimpulan: **R8 full mode + `proguard-android-optimize.txt` sudah
membuang semua yang tidak terjangkau.** Sisa Compose di dex v3 adalah
kode yang terjangkau dari entry point aplikasi + consumer rules AAR.
Tidak ada lagi "lemak" yang bisa dibuang dengan aturan R8 tambahan
tanpa menyentuh kode yang terjangkau — lihat §5.

## 3. Yang sudah nol (tidak ada yang bisa dipangkas di sini)

- **`androidx.compose.ui.tooling.preview`: 0 kelas, 0 B kode.**
  `debugImplementation` + 0 pemakaian `@Preview` di main+test
  (grep) → R8 membuang semuanya bahkan di build debug.
- **`androidx.compose.material.icons`: 0 kelas.** Aplikasi memakai
  0 ikon Compose (grep `Icons.` kosong).
- **Komponen material3 tak terpakai — SEMUA absen dari dex:**
  DatePicker, TimePicker, NavigationBar, NavigationRail, Snackbar,
  AlertDialog, Dialog, SearchBar, Carousel, SwipeToDismiss, PullToRefresh,
  ModalBottomSheet/BottomSheet, SegmentedButton, Slider, Switch, Checkbox,
  RadioButton, TabRow, TopAppBar, ListItem, Divider, Badge, IconButton,
  FloatingActionButton, DropdownMenu, ExposedDropdown, ModalDrawer,
  ModalNavigationDrawer, DateRangePicker, TimeInput, LinearProgress.
  Yang hadir hanya yang dipakai: Button, TextButton, Card, Text,
  CircularProgressIndicator, FilterChip, MaterialTheme, OutlinedTextField,
  Scaffold, Surface (grep import main, §4).
- **Resource Compose: dapat diabaikan.** `res/` + `resources.arsc`
  terkompresi total 424.966 B; entri terbesar adalah `resources.arsc`
  (335.804 B) dan drawable Media3/notifikasi — tidak ada drawable
  Compose yang besar. `DebugProbesKt.bin` hanya 777 B terkompresi.

## 4. Dependensi Compose langsung — semua terpakai (grep `app/src/main`)

| Dependensi (`app/build.gradle.kts`) | Bukti pakai |
|---|---|
| `androidx.compose.ui:ui` | 12 file, `Modifier` di 12 file |
| `androidx.compose.material3:material3` | 11 komponen (§3) |
| `androidx.activity:activity-compose` | `MainActivity` setContent |
| `androidx.navigation:navigation-compose` | `NavHost` + 6+ `composable` (`NavGraph.kt:212`) |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | `viewModel()` di NavGraph |
| `androidx.lifecycle:lifecycle-runtime-compose` | `collectAsState` |
| `androidx.compose.ui:ui-tooling-preview` | `debugImplementation` saja; 0 kelas di dex (§3) |
| `io.coil-kt.coil3:coil-compose` | `AsyncImage` 9 call site (bukan Compose inti) |

Tidak ada dependensi Compose langsung yang menganggur. `compose-bom
2024.12.01` hanya BOM (bukan artefak).

## 5. Kandidat pangkas + usulan (TIDAK diimplementasikan — butuh keputusan)

### P1 — `androidx.compose.animation` via NavHost [USULAN, bukan komit]

- **Ukuran:** 276 kelas / **80.098 B kode** ≈ 80.098 × 1,637 ≈
  **131.000 B dex terkompresi** (≈2,0% dex, ≈1,2% APK arm64).
- **Fakta:** aplikasi memakai **0 API animasi** (grep import
  `androidx.compose.animation.*` di `app/src/main` = kosong; grep
  `AnimatedContent|AnimatedVisibility|animate*` = kosong).
  Modul animation masuk dex karena `NavHost` (`navigation-compose`
  2.8.4) memakai `AnimatedContent` untuk transisi antar-destinasi —
  `NavGraph.kt:212` memanggil `NavHost` **tanpa** argumen
  `enterTransition`/`exitTransition` (transisi default aktif).
- **Mengapa tidak saya implementasikan:** menghapus animation butuh
  mengganti `NavHost` dengan navigasi manual (state + `when`) atau
  mematikan transisi lewat `enterTransition = { EnterTransition.None }`
  dkk. — itu **perubahan perilaku** (transisi antar-tab hilang) dan
  perubahan arsitektur navigasi, di luar mandat audit saya. Hematnya
  pun kecil (±131 KB) dibanding risiko regresi navigasi.
- **Bila koordinator/Malik menyetujui,** langkahnya: (a) coba dulu
  yang paling kecil — set transisi NavHost ke `None` di
  `NavGraph.kt` dan lihat apakah R8 lalu membuang `animation`
  (butuh CI + ukur ulang dex; tidak dijamin karena `AnimatedContent`
  mungkin tetap dirujuk `NavHost` secara statis); (b) bila (a) tidak
  memangkas, ganti NavHost dengan navigasi manual — keputusan
  arsitektur, wajib smoke test navigasi lengkap di perangkat.
- **Tidak ada diff persis yang saya tawarkan** untuk P1 karena
  bentuk akhirnya (opsi a vs b) adalah keputusan koordinator.

### P2 — `foundation.text` + `ui.text` via `OutlinedTextField` [DITOLAK]

- **Ukuran:** `foundation.text` 132.270 B + `ui.text` 121.300 B kode
  ≈ **415 KB dex terkompresi** gabungan (bagian terbesar Compose).
- **Mengapa ditolak:** `OutlinedTextField` dipakai untuk kolom
  pencarian (`SearchScreen`); tumpukan teks (`BasicTextField`,
  seleksi, `contextmenu`, `focus`) adalah dependensi langsungnya.
  Menghapusnya = menghapus fitur pencarian atau menulis input teks
  sendiri di luar Compose — perubahan perilaku besar, hemat tidak
  sebanding. **Tidak diusulkan.**

### P3 — Aturan R8 baru [TIDAK ADA YANG AMAN]

- Kelas-kelas kecil yang tampak "tidak dipakai" (`ui.contentcapture`,
  `ui.scrollcapture`, `ui.autofill`, `ui.draganddrop`,
  `foundation.MagnifierNode`, `ui.window`) dirujuk internal oleh
  `AndroidComposeView` / `foundation.text`; membuangnya lewat
  `-keep` negatif / `-assumenosideeffects` berisiko merusak framework
  saat runtime dan **tidak bisa dibuktikan aman tanpa perangkat**.
  Total gabungannya pun hanya ±20 KB kode (≈33 KB dex terkompresi).
- `proguard-rules.pro` **tidak diubah** (milik B11). Tidak ada diff
  yang saya usulkan untuk file ini maupun `app/build.gradle.kts`.

### P4 — `DebugProbesKt.bin` (777 B) [DITOLAK]

Terlalu kecil; artefak tooling Compose runtime di build debug.
Tidak layak dikejar.

## 6. Batasan ukur (jujur)

1. Parser `dexmap.py` menghitung **byte kode saja** (`insns_size × 2`).
   Kontribusi ke dex terkompresi (§1.3) adalah estimasi berskala, bukan
   atribusi per-byte atas string/method-ref/anotasi/debug-info per kelas.
   Atribusi penuh butuh `map_list` + analisis referensi silang — di luar
   mandat B1 dan tidak mengubah kesimpulan (tidak ada lemak tersisa).
2. Angka ini dari **APK debug v3**. Build rilis akan lebih kecil lagi
   (tanpa `DEBUG_INFO` ±10% dex pra-R8, tanpa `ui-tooling-preview` —
   yang di dex debug v3 ini pun sudah 0 kelas).
3. **Kompilasi Kotlin tidak dibuktikan di sini** — Gradle rusak di VM
   ini; komit ini dokumen saja sehingga tidak ada yang perlu dibuktikan
   CI. Usulan P1, bila diambil, wajib dibuktikan CI + smoke test
   perangkat sebelum dianggap selesai.
4. `kotlinx.serialization` (256 kelas / 53.640 B kode) dan Guava
   tercatat di luar mandat B1 (bukan Compose) — diserahkan ke worker
   pemilik paket itu; dicatat di sini hanya supaya tidak dobel-hitung.

## 7. File komit ini

- `docs/analysis/COMPOSE-SIZE-AUDIT-2026-12-22.md` (laporan ini)
- `docs/analysis/tools/dexmap.py` (parser DEX + pengelompok per paket;
  jalankan: `python3 dexmap.py classes.dex classes2.dex` di direktori
  berisi dex hasil `unzip` APK)

Reproduksi: `unzip -o app-arm64-v8a-debug.apk classes.dex classes2.dex`
lalu `python3 docs/analysis/tools/dexmap.py classes.dex classes2.dex`.
