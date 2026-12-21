# Audit Dex — MusicToday Rebuild (Pass "Optimasi Gila")

- **Tanggal:** 2026-12-22 ~06:05–06:20 WIB
- **Worker:** AUDIT-DEX (tim "optimasi gila")
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `e96cdd5`
- **Sumber ukur:** `~/workspace/musictoday-apk/extracted/` — `app-arm64-v8a-debug.apk`
  dan `app-armeabi-v7a-debug.apk` (CI run #6, sudah diverifikasi Task 6)
- **Alat:** Androguard (diinstal di venv `/tmp/dexaudit/venv`, bukan di sistem),
  parser header + `map_list` DEX tulisan sendiri (Python `struct`),
  `zipfile` Python. **Gradle TIDAK dijalankan** (rusak di VM ini);
  tidak ada klaim kompilasi Kotlin lolos. CI adalah ground truth.
- **Dokumen acuan (WAJIB dibaca dulu — sudah dibaca):**
  `docs/analysis/DEPS-AUDIT.md` (audit dependensi, HEAD `0d622ae`) dan
  `docs/analysis/R8-STRIP-MEASURE.md` (R8 + strip `.so`, HEAD `0d622ae`).
  Laporan ini **melanjutkan** keduanya, bukan mengulanginya.

## 0. Yang BARU di laporan ini vs DEPS-AUDIT.md / R8-STRIP-MEASURE.md

Kedua dokumen acuan **tidak pernah mengukur dex sama sekali**:
DEPS-AUDIT memakai angka `.class` P1 (bahan mentah dex, bukan dex),
R8-STRIP-MEASURE §4.4 menyatakan eksplisit "Dex BELUM TERVERIFIKASI".
Semua angka dex di bawah ini adalah **hasil ukur pertama dari APK nyata**
(CI run #6), bukan estimasi P1:

| Temuan baru | Di dokumen lama? |
|---|---|
| Total dex **33.867.300 B** stored / **13.255.134 B** terkompresi (deflate) di dalam APK; dex identik byte-per-byte di kedua APK (md5 cocok semua 11 file) — dex tidak bergantung ABI | Tidak ada |
| `classes.dex` (16,95 MB) isinya **86,9% Compose** menurut byte kode; Compose = **43,4% dari seluruh byte kode** dex | Tidak ada (P1 hanya menebak "Compose TIDAK TERUKUR") |
| **Guava (`com.google.common`): 2.134 kelas / 16.093 method / 503.044 B kode** — payload transitif terbesar ke-3, tidak pernah disebut di kedua dokumen (bukan dependensi langsung) | Tidak ada |
| `kotlinx.serialization`: **255 kelas / 56.010 B kode**, ditarik `navigation-compose` 2.8.4; kode aplikasi memakai **0** `@Serializable` (rute string + `NavType.StringType` saja) | Tidak ada |
| `androidx.compose.material` (Material lama): **340 kelas / 232.104 B kode**, ditarik `material3`; kode aplikasi memakai **0** API-nya | Tidak ada |
| `androidx.collection`: **145 kelas tapi 319.738 B kode** (4,1% — peta hasil generate yang padat); `androidx.emoji2` 120 kelas; `ExifInterface` 1 kelas 31.390 B kode; `android.support.v4` legacy 153 kelas — semuanya transitif, sebelumnya tak terdaftar | Tidak ada |
| Anatomi section dex (`map_list`): **STRING_DATA 35,4% > CODE 30,2%**; **DEBUG_INFO 3.399.561 B (10,0%)** — hanya ada karena ini build debug, hilang/berkurang besar pada build rilis + R8 | Tidak ada |
| `ui-tooling-preview`: tepat **19 kelas preview** di dex debug (dari 28 kelas `*tooling*`; 9 sisanya `runtime.tooling` milik compose runtime dan tetap ada di rilis) — membatasi hemat rilis dari pemindahan DEPS-AUDIT §2.1 ke **hitungan KB** | DEPS-AUDIT hanya menebak "puluhan KB" |
| Kode aplikasi sendiri (`com.musictoday`): **551 kelas / 224.346 B kode = 2,9%** dari seluruh kode dex | Tidak ada |
| JNA di dex ternyata kecil: **69.340 B kode (0,9%)** — biaya JNA adalah `.so`-nya, bukan dex | DEPS-AUDIT §2.2 hanya memberi angka `.class` |
| OkHttp+Okio gabungan **304.206 B kode (3,9%)** pre-R8 — menguatkan estimasi DEPS-AUDIT §4.1 (hemat pasca-R8 < 1 MB bila diganti `HttpURLConnection`) | Hanya estimasi `.class` |
| **Koreksi model anggaran (penting, §5):** dex di dalam APK **di-deflate** (rasio terukur 39,1%), sementara `.so` disimpan tanpa kompresi (STORED). R8-STRIP-MEASURE §4.2 menghitung sisa anggaran dex seolah dex disimpan tanpa kompresi — itu konservatif ~2,5×. Sisa file 1.302.440 B (arm64) setara dex stored ~3,3 MB, bukan 1,24 MB | Koreksi terhadap R8-STRIP-MEASURE §4.2 |
| **NOL penghapusan dependensi baru yang aman** di pass ini (lihat §4) — semua dependensi langsung terkonfirmasi dipakai pada HEAD `e96cdd5` (grep ulang, bukan kutip DEPS-AUDIT) | DEPS-AUDIT sudah menghapus satu-satunya yang menganggur |

## 1. Ringkasan eksekutif

1. **Dex adalah 65,7% isi file APK debug arm64** (13.255.134 B terkompresi
   dari 20.567.273 B). `.so` Rust + `libandroidx.graphics.path.so`
   5.769.384 B (28,1%, STORED); residu (resources.arsc, manifest,
   META-INF, dll) ~1.542.755 B (7,5%, dari pengurangan).
2. **Dominasi dex: Compose dulu, baru Media3, lalu Guava.**
   Dari 7.857.724 B byte kode (insns) di semua dex: Compose 3.411.926 B
   (43,4%), Media3 1.116.756 B (14,2%), Kotlin stdlib 544.932 B (6,9%),
   Guava 503.044 B (6,4%), `androidx.collection` 319.738 B (4,1%).
   Kode aplikasi sendiri hanya 2,9%.
3. **Per dex: `classes.dex` = Compose, `classes10.dex` = Guava+Media3,
   `classes11.dex` = Kotlin stdlib+coroutines+OkHttp/Okio.** Delapan dex
   kecil (`classes2`–`classes9`, total 1.289.480 B) hampir seluruhnya
   kode aplikasi + binding UniFFI + `R$styleable`.
4. **Tidak ada dependensi langsung yang bisa dihapus di pass ini.**
   Semua 21 dependensi `implementation` terkonfirmasi dipakai (grep ulang
   §4). Satu-satunya penghapusan aman sudah dilakukan DEPS-AUDIT
   (`room-testing`, `ui-tooling-preview` → `debugImplementation`).
   Sisa kandidat adalah **transitif** (Guava, serialization, material
   lama, emoji2) — tidak bisa dihapus dari blok `dependencies` tanpa
   `exclude` berisiko; penanganannya adalah **R8** (milik worker R8),
   bukan penghapusan. Proposal dicatat di §4.3, tidak diterapkan.
5. **`app/build.gradle.kts` TIDAK diubah di pass ini** (tidak ada
   penghapusan aman baru; blok `buildTypes`/`packaging` memang bukan
   milik worker ini). Commit ini hanya berisi laporan ini.

## 2. Breakdown per file dex (terukur dari APK arm64-v8a)

Total: **11 file dex, 33.867.300 B stored, 13.255.134 B deflate,
20.746 kelas, 139.399 method, 7.857.724 B byte kode** (insns; dihitung
dari `CodeItem.get_length()` × 2 — diverifikasi terhadap `get_raw()`,
lihat Lampiran A). Dex di APK armv7 **identik byte-per-byte**
(md5 sama untuk ke-11 file); hanya `.so` yang berbeda antar ABI.

| File dex | Ukuran stored | % total dex | Kelas | Method | Byte kode | Paket dominan (share byte kode dex itu) |
|---|---:|---:|---:|---:|---:|---|
| `classes.dex` | 16.951.844 | 50,0% | 9.110 | 59.755 | 3.926.992 | **Compose 86,9%** (material3 26,1% + ui 22,7% + foundation 20,5% + runtime 7,6% + material 5,9% + animation 4,0%) |
| `classes10.dex` | 10.689.672 | 31,6% | 8.248 | 55.069 | 2.530.030 | **Media3 44,0%** (exoplayer 16,5% + extractor 9,8% + session 9,1% + common 6,4%) + **Guava 19,9%** |
| `classes11.dex` | 5.002.356 | 14,8% | 2.508 | 19.937 | 1.119.164 | **Kotlin stdlib 46,8%** (kelas tunggal `ArraysKt___ArraysKt` 147.932 B) + coroutines 21,0% + OkHttp 15,7% + Okio 11,4% + serialization 5,0% |
| `classes2.dex` | 70.844 | 0,2% | 169 | 178 | 3.394 | `R$styleable` berbagai library (hampir tanpa kode) |
| `classes3.dex` | 64.352 | 0,2% | 37 | 149 | 13.096 | `com.musictoday.ui.navigation` 100% |
| `classes4.dex` | 155.012 | 0,5% | 80 | 422 | 40.080 | `com.musictoday.ui.player` 100% |
| `classes5.dex` | 129.104 | 0,4% | 90 | 567 | 32.500 | `com.musictoday.data` 100% |
| `classes6.dex` | 278.668 | 0,8% | 163 | 880 | 68.786 | `com.musictoday.ui` 63% + `player` 23% + `data` 14% |
| `classes7.dex` | 239.784 | 0,7% | 164 | 1.648 | 52.830 | `uniffi.musictoday_core` 100% (binding hasil generate) |
| `classes8.dex` | 220.360 | 0,7% | 139 | 626 | 59.322 | `com.musictoday.ui` 100% |
| `classes9.dex` | 65.304 | 0,2% | 38 | 168 | 10.530 | `com.musictoday` (MainActivity dkk) 100% |

Catatan soal `classes2.dex`: 169 kelas tapi hanya 178 method dan 3.394 B
kode — isinya hampir semua kelas `R$styleable` (konstanta atribut XML),
bukan kode. Ukurannya (70.844 B) didominasi tabel string/field, bukan kode.

### Kelas individual terbesar (byte kode, seluruh dex)

| Kelas | Byte kode | Keterangan |
|---|---:|---|
| `kotlin.collections.ArraysKt___ArraysKt` | 147.932 | stdlib Kotlin, 1.668 method |
| `kotlin.collections.unsigned.UArraysKt___UArraysKt` | 62.734 | stdlib unsigned, 701 method |
| `androidx.exifinterface.media.ExifInterface` | 31.390 | 1 kelas, 89 method — dipakai Coil (orientasi EXIF) |
| `androidx.compose.material3.TimePickerKt` | 25.364 | komponen Material3 yang tidak dipakai aplikasi (?) — lihat §4.3 |
| `androidx.compose.material3.AppBarKt` | 25.298 | idem |
| `androidx.compose.material3.ChipKt` | 24.440 | idem |
| `kotlinx.coroutines.channels.BufferedChannel` | 23.962 | coroutines |
| `androidx.media3.exoplayer.ExoPlayerImplInternal` | 20.836 | Media3 |
| `androidx.navigation.NavController` | 20.214 | navigation |
| `androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat` | 27.184 | Compose UI (aksesibilitas) |

Pola yang terlihat: kelas-kelas Material3 terbesar (`TimePickerKt`,
`AppBarKt`, `ChipKt`, `DatePickerKt` 23.262 B, `NavigationDrawerKt`
19.222 B) adalah komponen yang **aplikasi hampir pasti tidak memakai**
(DEPS-AUDIT §1.1 mencatat pemakaian Material3 hanya `Text`,
`MaterialTheme`, `TextButton`, `Button`, `Surface`, `Scaffold`,
`OutlinedTextField`, `FilterChip`, `CircularProgressIndicator`).
Ini bukan alasan menghapus Material3 — ini alasan R8: tree-shaking
akan membuang kelas-kelas itu karena tidak terjangkau dari kode aplikasi.

## 3. Dominasi dex per pustaka (gabungan semua dex)

Dikelompokkan dari nama paket kelas. "Byte kode" = insns × 2 (terukur).
Persentase = share dari total byte kode 7.857.724 B. (Bukan share ukuran
file dex — lihat §5 untuk anatomi section, di mana string justru lebih
besar dari kode.)

| Pustaka | Kelas | Method | Byte kode | % kode |
|---|---:|---:|---:|---:|
| **Compose (`androidx.compose.*`)** | 8.108 | 51.735 | 3.411.926 | **43,4%** |
| └ ui | 2.325 | 18.367 | 892.762 | 11,4% |
| └ material3 | 1.741 | 10.362 | 1.026.510 | 13,1% |
| └ foundation | 2.543 | 13.904 | 805.698 | 10,3% |
| └ runtime | 657 | 5.284 | 298.358 | 3,8% |
| └ material (lama) | 340 | 902 | 232.104 | 3,0% |
| └ animation | 477 | 2.891 | 156.294 | 2,0% |
| **Media3 (`androidx.media3.*`)** | 3.081 | 20.634 | 1.116.756 | **14,2%** |
| └ exoplayer | 1.172 | 8.241 | 416.954 | 5,3% |
| └ extractor | 495 | 2.753 | 248.344 | 3,2% |
| └ session | 824 | 5.428 | 229.904 | 2,9% |
| └ common | 386 | 3.156 | 161.256 | 2,1% |
| └ datasource + container | 151 | 923 | 55.712 | 0,7% |
| **Kotlin stdlib (`kotlin.*`)** | 1.011 | 10.127 | 544.932 | **6,9%** |
| **Guava (`com.google.common`)** | 2.134 | 16.093 | 503.044 | **6,4%** |
| **`androidx.collection`** | 145 | 2.906 | 319.738 | **4,1%** |
| **`androidx.core`** | 1.072 | 6.703 | 255.246 | 3,2% |
| **kotlinx.coroutines** | 876 | 4.784 | 235.088 | 3,0% |
| **Kode aplikasi (`com.musictoday`)** | 551 | 2.816 | 224.346 | 2,9% |
| **OkHttp (`okhttp3`)** | 320 | 2.764 | 176.116 | 2,2% |
| **WorkManager (`androidx.work`)** | 520 | 2.662 | 157.354 | 2,0% |
| **Okio (`okio`)** | 114 | 1.516 | 128.090 | 1,6% |
| **Navigation (`androidx.navigation`)** | 298 | 1.941 | 123.630 | 1,6% |
| **Coil (`coil3`)** | 415 | 2.227 | 112.046 | 1,4% |
| **JNA (`com.sun.jna`)** | 128 | 1.028 | 69.340 | 0,9% |
| **Room + SQLite** | 282 | 1.480 | 63.806 | 0,8% |
| **kotlinx.serialization** | 255 | 1.637 | 56.010 | 0,7% |
| **Lifecycle (`androidx.lifecycle`)** | 276 | 1.092 | 55.384 | 0,7% |
| **Binding UniFFI (`uniffi.musictoday_core`)** | 164 | 1.648 | 52.830 | 0,7% |
| **android.support.v4 (legacy)** | 153 | 1.405 | 50.300 | 0,6% |
| **ExifInterface** | 14 | 178 | 37.174 | 0,5% |
| **Emoji2 (`androidx.emoji2`)** | 120 | 889 | 33.686 | 0,4% |
| **Activity (`androidx.activity`)** | 211 | 932 | 33.522 | 0,4% |
| **VectorDrawable** | 47 | 329 | 20.156 | 0,3% |
| **AppCompat (sisa)** | 38 | 389 | 14.186 | 0,2% |
| **Startup + ProfileInstaller** | 40 | 199 | 12.258 | 0,2% |
| **Concurrent-futures (`androidx.concurrent`)** | 23 | 111 | 5.300 | 0,1% |
| Lainnya (tak terklasifikasi) | 350 | 1.174 | 44.460 | 0,6% |

### Dari mana datangnya payload transitif besar (bukti referensi)

Dihitung dengan merujuk: kelas mana yang menyebut paket target di
superclass / interface / tipe field / tipe method (batas bawah — referensi
dari badan method tidak dihitung):

- **Guava** — dirujuk 398 kelas: `androidx.media3` 350, `androidx.work`
  29, `androidx.concurrent` 8, `com.musictoday` 7, lain-lain 4.
  Jadi Guava ditarik terutama oleh **Media3 + WorkManager**. Pemakaian
  langsung aplikasi: `PlaybackService.kt:9-10,262-263`
  (`ListenableFuture`/`SettableFuture` — wajib, karena API
  `MediaSession.Callback.onAddMediaItems` mengembalikannya). Guava
  lengkap (2.134 kelas) tidak bisa di-`exclude`; yang dipakai aplikasi
  hanya `concurrent-futures` + sebagian kecil Media3/WorkManager pakai
  `ImmutableList` dkk. Ini pekerjaan R8.
- **kotlinx.serialization** — dirujuk 10 kelas, semuanya
  `androidx.navigation` (rute type-safe Navigation 2.8.x). Aplikasi
  memakai rute string biasa (`NavGraph.kt`: `NavType.StringType` di
  7+ tempat, 0 `@Serializable`). Serialisasi ikut terbawa transitif
  tapi tidak dipakai aplikasi.
- **androidx.compose.material (lama)** — dirujuk 4 kelas, semuanya
  `androidx.compose.*` (internal Material3). Aplikasi: 0 import
  `androidx.compose.material.*` (grep, §4).
- **androidx.emoji2** — dirujuk 2 kelas `androidx.compose.*`
  (dukungan emoji di teks Compose). Aplikasi tidak memakai API emoji
  langsung.
- **androidx.exifinterface** — 0 referensi deskriptor (hanya dipakai
  dari badan method — konsisten dengan pemakaian oleh Coil untuk
  orientasi EXIF JPEG). Dipertahankan.
- **androidx.fragment / androidx.appcompat (penuh) / material Google** —
  tidak ada di dex (hanya sisa `appcompat/graphics` + `resources`,
  38 kelas). Tidak ada Fragment di aplikasi; navigation-compose tidak
  menarik `navigation-fragment` ke dex ini.

## 4. Audit dependensi `app/build.gradle.kts` (HEAD `e96cdd5`)

Grep ulang di `app/src/main` + `app/src/test` pada HEAD saat ini
(bukan mengutip DEPS-AUDIT). Hasil: **semua dependensi langsung dipakai**
— tidak ada penghapusan aman baru.

### 4.1 Dependensi yang DIPERTAHANKAN (dengan bukti pemakaian baru)

| Dependensi (koordinat persis) | Bukti pemakaian (grep ulang HEAD `e96cdd5`) | Vonis |
|---|---|---|
| `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0` | `viewModelScope` di 5+ ViewModel, `flow`/`launch` luas | Pertahankan |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0` | `viewModelScope` → `Dispatchers.Main.immediate` (lihat DEPS-AUDIT §4.4) | Pertahankan |
| `androidx.core:core-ktx:1.13.1` | `ContextCompat` di `MainActivity.kt` | Pertahankan |
| `androidx.compose:compose-bom:2024.12.01` (platform) | BOM | Pertahankan |
| `androidx.compose.ui:ui` | 12+ file layar | Pertahankan |
| `androidx.compose.ui:ui-tooling-preview` | Sudah `debugImplementation` (DEPS-AUDIT §2.1); 19 kelas preview terkonfirmasi ADA di dex debug ini — bukti pemindahan itu nyata dan hemat rilisnya hanya kelas-kelas itu (hitungan KB, §4.2) | Pertahankan sebagai `debugImplementation` |
| `androidx.compose.material3:material3` | `Text`/`MaterialTheme`/`TextButton`/`Button`/`Surface`/`Scaffold`/`OutlinedTextField`/`FilterChip`/`CircularProgressIndicator` | Pertahankan |
| `androidx.activity:activity-compose:1.9.3` | `setContent` di `MainActivity.kt` | Pertahankan |
| `androidx.navigation:navigation-compose:2.8.4` | `NavHost` di `NavGraph.kt:22`, `NavHostController`, `rememberNavController` di `MainActivity.kt` | Pertahankan |
| `androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7` | `viewModel()`/`viewModelFactory` di `NavGraph.kt` | Pertahankan |
| `androidx.lifecycle:lifecycle-runtime-compose:2.8.7` | `collectAsStateWithLifecycle` di 5+ layar (Player, Lyrics, Artist, Album, Playlist, …) | Pertahankan |
| `io.coil-kt.coil3:coil-compose:3.0.4` | `AsyncImage` di 5+ layar (Home, Player, Artist, Album, Playlist, …) | Pertahankan |
| `androidx.media3:media3-exoplayer:1.5.0` | `PlaybackService.kt` | Pertahankan |
| `androidx.media3:media3-session:1.5.0` | `MediaSession`/`MediaSessionService` di `PlaybackService.kt` | Pertahankan |
| `androidx.media3:media3-common:1.5.0` | `MediaItem`/`Player`/`ForwardingPlayer` | Pertahankan |
| `androidx.room:room-runtime:2.6.1` | 7 `@Entity`, `MusicDatabase`, DAO (10 file) | Pertahankan |
| `androidx.room:room-ktx:2.6.1` | suspend DAO / Flow | Pertahankan |
| `androidx.work:work-runtime-ktx:2.10.0` | `DownloadWorker.kt` + provider `Configuration` di `MusicTodayApp.kt` | Pertahankan |
| `com.squareup.okhttp3:okhttp:4.12.1` | `DownloadWorker.kt` (`OkHttpClient`, `Request`, header `Range`) | Pertahankan |
| `net.java.dev.jna:jna:5.16.0` | 26 referensi `com.sun.jna` di binding UniFFI hasil generate | Pertahankan |
| `junit:junit:4.13.2`, `androidx.test:core:1.6.1`, `org.robolectric:robolectric:4.13`, `kotlinx-coroutines-test:1.9.0`, `androidx.work:work-testing:2.10.0` | test only, tidak masuk APK | Pertahankan |

### 4.2 Yang DIHAPUS di pass ini

**Tidak ada.** Satu-satunya kandidat yang sudah bersih adalah hasil
DEPS-AUDIT (`room-testing` dihapus, `ui-tooling-preview` dipindah ke
`debugImplementation`). Pengukuran pass ini justru membatasi klaim
hemat DEPS-AUDIT §2.1: 19 kelas preview di dex debug ini hampir semua
anotasi/interface tanpa kode (total byte kode 19 kelas preview terukur
hanya **446 B**; ukuran file dex yang mereka sumbang — string + class
def — tidak diukur per kelas, tapi orde **hitungan KB, bukan puluhan KB**).
DEPS-AUDIT menebak "puluhan KB"; pengukuran ini mengoreksinya ke bawah.
`app/build.gradle.kts` **tidak diubah**.

### 4.3 PROPOSAL (tidak diterapkan — butuh keputusan koordinator/Malik + uji CI)

| # | Proposal | Bukti | Perkiraan hemat (jujur: estimasi) | Risiko |
|---|---|---|---|---|
| P1 | Turunkan `navigation-compose` 2.8.4 → 2.7.7 untuk membuang `kotlinx.serialization` transitif | App 0 `@Serializable`, rute string saja (§3) | ~56 KB byte kode + string data terkait, pre-R8; pasca-R8 mendekati 0 (R8 sudah membuang serializer tak terjangkau) | **Tidak direkomendasikan.** Downgrade versi tanpa build yang bisa diuji (Gradle rusak); hematnya kecil dan kemungkinan besar sudah tercakup R8. Hanya dicatat. |
| P2 | `exclude` `androidx.compose.material` (lama) dari `material3` | App 0 import material lama; hanya 4 kelas Compose internal yang merujuknya | ~232 KB byte kode pre-R8; pasca-R8 mendekati 0 | **Tidak direkomendasikan tanpa uji.** Material3 mungkin memakai kelas material lama di runtime (ripple/ikon internal); `exclude` yang salah = crash runtime. R8 adalah cara yang aman. |
| P3 | `exclude` Guava penuh, sisakan `concurrent-futures` | Hanya `ListenableFuture`/`SettableFuture` dipakai langsung; Media3/WorkManager merujuk Guava luas (§3) | Tidak dapat dihitung tanpa `usage.txt` R8; pre-R8 503 KB kode | **Ditolak untuk pass ini.** Media3 memakai `ImmutableList`/`ImmutableMap` dkk di dalam; exclude akan merusak ExoPlayer. R8 yang memangkas. |
| P4 | Ganti OkHttp → `HttpURLConnection` di `DownloadWorker` (ulangan DEPS-AUDIT §4.1) | OkHttp+Okio = 304.206 B kode pre-R8, hanya dipakai 1 file | < 1 MB dex pasca-R8 (tetap estimasi DEPS-AUDIT, tidak terukur di sini) | Penulisan ulang fitur unduh + uji ulang; pasca-v1.0.0 saja. |
| P5 | Emoji2 / ExifInterface via `exclude` | Kecil (33.686 B + 37.174 B kode); ExifInterface dipakai Coil | Puluhan KB pre-R8; pasca-R8 ~0 | Tidak sepadan; ExifInterface dibutuhkan Coil untuk orientasi gambar. |

Kesimpulan audit: **jalan ke ≤ 5 MB bukan lewat penghapusan dependensi
lagi** — tidak ada yang tersisa untuk dihapus. Jalannya adalah R8
(tree-shaking Compose/Material3/Guava/Media3 yang sebagian besar tidak
terjangkau) + strip `.so` (sudah) + split ABI (sudah). Itu konsisten
dengan kesimpulan DEPS-AUDIT §5, kini didukung angka dex nyata.

## 5. Anatomi section dex + koreksi model anggaran

Parse `map_list` tiap dex (tipe data 0x2000–0x2006 pada dex D8 ini
teridentifikasi lewat kolom count — lihat Lampiran A). Total semua dex
(33.867.300 B):

| Section | Byte | % dex | Keterangan |
|---|---:|---:|---|
| `STRING_DATA` | 11.979.976 | **35,4%** | Data string (nama kelas/method/field + literal). Terbesar — R8 mengecilkannya lewat penghapusan kelas + rename. |
| `CODE` | 10.242.035 | **30,2%** | Insns 7.857.724 B + header code item + try-handler + padding. |
| `DEBUG_INFO` | 3.399.561 | **10,0%** | **Hanya build debug.** Info baris + variabel lokal. Pada build rilis + R8 sebagian besar hilang (draf R8 hanya `-keepattributes SourceFile,LineNumberTable`). Besaran pastinya hanya dari APK rilis CI. |
| `ANNOTATION` | 1.856.729 | 5,5% | Anotasi runtime (Compose, Room, dkk). R8 memangkas sebagian. |
| `METHOD_ID` | 1.257.856 | 3,7% | 139.399 method × 8 B. |
| `CLASS_DATA` | 1.156.335 | 3,4% | |
| `STRING_ID` | 803.604 | 2,4% | 200.901 string × 4 B. |
| `ANNOTATIONS_DIRECTORY` | 676.792 | 2,0% | |
| `CLASS_DEF` | 663.872 | 2,0% | 20.746 kelas × 32 B. |
| `FIELD_ID` | 504.432 | 1,5% | |
| `PROTO_ID` | 458.220 | 1,4% | |
| `ANNOTATION_SET` | 455.028 | 1,3% | |
| `TYPE_LIST` | 276.942 | 0,8% | |
| `TYPE_ID` | 101.960 | 0,3% | |
| `ENCODED_ARRAY` | 29.250 | 0,1% | |
| Header + `MAP_LIST` + `ANNOTATION_SET_REF_LIST` | 3.476 | 0,0% | |

Dua hal penting yang belum ada di dokumen sebelumnya:

1. **String lebih besar dari kode.** 35,4% dex adalah string, hanya
   30,2% kode. Menghapus dependensi yang "kecil kodenya" tetap
   menghemat string (nama kelas/method ikut hilang). Sebaliknya, R8
   yang memangkas kelas tak terpakai memangkas kedua-duanya.
2. **Koreksi model anggaran R8-STRIP-MEASURE §4.2.** Dokumen itu
   menghitung "sisa 1.302.440 B (arm64) untuk dex+lainnya" dengan model
   `APK ≈ .so (tanpa kompresi) + dex + …` — seolah dex disimpan tanpa
   kompresi. **Terukur: dex di-deflate** (33.867.300 B stored →
   13.255.134 B di dalam zip APK, rasio **39,1%**), sementara `.so`
   memang STORED tanpa kompresi (terverifikasi `compress_type=0` untuk
   `libmusictoday_core.so` dan `libandroidx.graphics.path.so` di kedua
   APK). Artinya sisa file 1.302.440 B setara dex stored sekitar
   **1.302.440 / 0,391 ≈ 3,3 MB** (estimasi — rasio kompresi dex rilis
   bisa sedikit berbeda karena R8 mengubah redundansi string/kode).
   Estimasi dex R8 P1 (2,2–5,7 MB stored) dengan demikian tidak lagi
   "hampir pasti meluber": ujung bawahnya (2,2 MB) muat, ujung atasnya
   tetap tidak. **Verdict akhir tetap menunggu dex rilis nyata dari CI,**
   tapi model anggaran (PERF-BUDGET / R8-STRIP-MEASURE §4.2) sebaiknya
   diperbarui koordinator: dex dihitung dengan rasio deflate terukur,
   `.so` dihitung stored.

## 6. Perkiraan dampak ukuran (jujur: terukur vs estimasi)

| Item | Status | Angka |
|---|---|---|
| Total dex debug (stored) | **Terukur** | 33.867.300 B |
| Total dex debug (di dalam APK, deflate) | **Terukur** | 13.255.134 B (39,1% dari stored) |
| Dex = share file APK debug arm64 | **Terukur** | 13.255.134 / 20.567.273 = 64,4% |
| DEBUG_INFO (hilang/berkurang di rilis+R8) | **Terukur (debug)** | 3.399.561 B stored |
| Penghapusan dependensi di pass ini | **Terukur: 0** | Tidak ada perubahan `build.gradle.kts` |
| Hemat rilis dari `ui-tooling-preview` → debug (DEPS-AUDIT) | **Terukur sebagian** | 19 kelas preview di dex debug; byte kode ~1 KB; total kontribusi file orde hitungan KB (koreksi ke bawah dari "puluhan KB") |
| Ukuran dex rilis + R8 | **TIDAK TERUKUR** | Tidak ada build rilis; Gradle rusak di VM ini. Hanya CI yang bisa menjawab. |
| Hemat tiap proposal P1–P5 | **Estimasi** | Lihat §4.3; semuanya kecil pasca-R8 dan tidak direkomendasikan sebagai prioritas |

## 7. Yang butuh log CI / build pertama

1. **Ukuran dex rilis per ABI** (`unzip -l` + `measure-apk.sh <apk>`) —
   satu-satunya angka yang menentukan verdict 5 MB; bandingkan dengan
   baseline debug di §2.
2. **`mapping.txt` / `usage.txt` dari build R8 pertama** — untuk
   memverifikasi kelas Material3/Guava/Media3 yang tak terjangkau
   benar-benar terbuang (prediksi §2: `TimePickerKt`, `AppBarKt`,
   `ChipKt`, `DatePickerKt`, `NavigationDrawerKt` dkk hilang).
3. **Perbarui model anggaran** (PERF-BUDGET / R8-STRIP-MEASURE §4.2)
   dengan rasio deflate dex terukur 39,1% (§5 butir 2) — tugas
   koordinator, bukan pass ini.
4. **Konfirmasi `ui-tooling-preview` hilang dari dex rilis**
   (19 kelas §4.2 tidak boleh muncul di APK rilis).

## Lampiran A — Metode & reprodusibilitas

- APK: `~/workspace/musictoday-apk/extracted/app-{arm64-v8a,armeabi-v7a}-debug.apk`.
- Androguard: `python3 -m venv /tmp/dexaudit/venv && venv/bin/pip install androguard`;
  `DEX(open(p,'rb').read())`, `get_classes()` → `get_methods()` →
  `get_code().get_length()`. **Verifikasi satuan:** `get_length()`
  mengembalikan `insns_size` (satuan kode 16-bit); dicek terhadap
  `get_raw()`: mis. method `<clinit>` `get_length()=8`,
  `len(get_raw())=32` (= 16 header + 8×2 insns). Jadi byte kode =
  `get_length() × 2`. Total byte kode 7.857.724 B vs section CODE
  10.242.035 B (selisih = header code item 16 B × ~120 ribu method
  + try-handler + padding) — konsisten.
- Header DEX: ada field `file_size` setelah signature (20 `uint32`
  setelah signature, bukan 19 — sumber kesalahan parse awal).
- `map_list`: dex D8 ini memakai kode tipe data **0x2000–0x2006**
  (bukan 0x1004–0x100a pada spesifikasi lama). Identifikasi lewat kolom
  count: `0x2002` count = `string_ids_size` (86.139) → STRING_DATA;
  `0x2001` count 57.850 ≈ method berkode → CODE;
  `0x2000` count 8.937 ≈ class def → CLASS_DATA;
  `0x2006` count 8.753 ≈ class beranotasi → ANNOTATIONS_DIRECTORY.
  Byte per section = selisih offset entri terurut.
- Referrer (§3): superclass + interface + tipe field + tipe method
  (deskriptor). Referensi dari badan method tidak dihitung — angka
  referrer adalah batas bawah.
- Agregasi paket: prefix 3 segmen (`androidx/compose/material3`,
  `com/google/common`, …) lalu dikelompokkan ke pustaka (§3).
- Skrip analisis (tidak di-commit, di `/tmp/dexaudit/`):
  `analyze.py`, `aggregate.py`, `sections.py`, `maplist.py`,
  `referrers.py`. Hasil mentah: `/tmp/dexaudit/results.json`.

## Lampiran B — Perintah grep (reprodusibilitas, HEAD `e96cdd5`)

```bash
cd app/src
grep -rn "androidx.compose.material\." main --include='*.kt' | grep -v material3  # 0
grep -rn "Serializable\|kotlinx.serialization" main test --include='*.kt'        # 0
grep -rn "ListenableFuture\|com.google.common" main --include='*.kt'             # PlaybackService.kt saja
grep -rln "collectAsStateWithLifecycle" main --include='*.kt'                    # 5+ layar
grep -rln "AsyncImage" main --include='*.kt'                                     # 5+ layar
grep -rn "NavHost\|NavHostController" main --include='*.kt'                      # NavGraph.kt, MainActivity.kt
```
