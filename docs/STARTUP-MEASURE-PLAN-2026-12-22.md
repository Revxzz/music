# Rencana Pengukuran Cold Start + RAM — Siap Eksekusi (Worker D6)

- **Agen:** D6 (paket cold start + performa), gelombang 50 agent rebuild MusicToday
- **Tanggal:** 2026-12-22 WIB
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD saat pengukuran:** `38f9b8e` (HEAD bergerak cepat — 50 agent komit bersamaan; angka
  §2 diukur terhadap APK v3 + kode pada HEAD ini, lihat §2.0 soal kebasahan APK)
- **Target (Task 6):** cold start **< 2 detik** (TTFD median skenario A, HP RAM 2–3 GB);
  RAM resident **< 100 MB saat memutar** (PSS TOTAL)
- **Status dokumen ini:** RENCANA EKSEKUSI + HASIL UKUR TANPA-PERANGKAT. **Tidak ada satu
  pun angka waktu (ms) di dokumen ini yang terukur** — tidak ada perangkat/emulator di
  VM ini dan Gradle rusak di VM ini, jadi kompilasi Kotlin HANYA bisa dibuktikan CI
  (run #15 sedang jalan saat dokumen ini ditulis — JANGAN disentuh). Semua angka
  waktu adalah TARGET/DEFINISI, bukan hasil. Semua angka di §2 adalah **angka nyata
  yang terukur hari ini dari APK + kode** (ukuran dex, jumlah kelas, daftar init),
  bukan perkiraan.

## Hubungan dengan dokumen sebelumnya (baca dulu, jangan ulangi)

| Dokumen | Isi | Hubungan dengan dokumen ini |
|---|---|---|
| `docs/analysis/PERF-COLDSTART-PLAN.md` (P4, 2026-12-21) | Rencana cold start lengkap: definisi TTID/TTFD, skenario A/B/C, daftar potensi pelambat, rencana optimasi P0–P2 | **Acuan utama.** Dokumen ini TIDAK menulis ulang analisis P4 — ia mengambil definisi + skenario P4 dan menambahkan: (a) perintah adb siap-tempel (§5), (b) metrik "lagu pertama" yang belum ada di P4 (§4.4), (c) angka tanpa-perangkat yang terukur hari ini (§2–§3). Bila ada konflik definisi, P4 yang berlaku. |
| `docs/analysis/PERF-RAM-PLAN.md` (P5, 2026-12-21) | Rencana ukur RAM: PSS vs RSS, skenario S0–S8, diagnosis per kategori `dumpsys` | **Acuan RAM.** §5.4 dokumen ini hanya meminjam S0/S2 P5 sebagai titik sampling yang menyertai tiap batch cold start; detail skenario RAM tetap di P5. |
| `docs/analysis/COLDSTART-RAM.md` (§1–§8) | Peta startup + optimasi yang sudah diterapkan (startService ditunda, MediaController ditunda, `reportFullyDrawn()`, stempel `Log.d`) | **Koreksi penting di §3.5:** stempel `Log.d("ColdStart", …)` yang diklaim §8.2.2 dokumen itu **TIDAK ADA di kode saat ini** (grep nol hasil). Batch ukur harus mengandalkan `Displayed`/`Fully drawn`/Perfetto, atau stempel ditambahkan ulang dulu. |
| `docs/analysis/DEX-AUDIT-GILA.md` + `docs/SIZE-TABLE-2026-12-22.md` (B12) | Ukuran dex/APK v3 per modul | **Sumber pembanding §2.** Angka §2 diukur ulang independen oleh D6 dengan parser header DEX sendiri dan cocok dengan B12 (dex terkompresi 6.562.603 B, Compose 3.960 kelas). |
| `docs/analysis/R8-STRIP-MEASURE.md` | R8 + strip `.so`, sisa anggaran | Dirujuk untuk konteks anggaran 5 MB; bukan dokumen ukur waktu. |

---

## 1. Ringkasan eksekutif

1. **Yang bisa diukur tanpa perangkat sudah diukur sekarang (§2–§3):** dex APK v3
   (12.426 kelas / 79.888 metode / 15.255.144 B stored / 6.562.603 B terkompresi),
   `.so` (arm64 strip 3.780.896 B), inventaris init jalur startup dari kode
   (Application → MainActivity → Home), dan daftar hal yang TIDAK bisa diukur
   tanpa perangkat.
2. **Yang butuh perangkat (§4–§5):** semua angka waktu — TTID, TTFD, PSS, frame
   pertama, lagu pertama. Rencana eksekusinya ada di §5 sebagai perintah
   siap-tempel; pelaksana tidak perlu merancang apa pun lagi, hanya menjalankan
   dan mengisi lembar hasil §6.
3. **Keadaan jalur startup saat ini (dari kode, §3):** sudah jauh lebih ramping
   dari yang digambarkan P4 — `startService` ditunda sampai setelah frame pertama,
   `MediaController` ditunda sampai lagu pertama dibuka, `DownloadUrlProvider`
   lazy, splash berbasis tema sudah ada, `reportFullyDrawn()` sudah ada. Yang
   **tersisa di jalur kritis**: `newWithCache()` sinkron di `Application.onCreate`
   (load `.so` JNA + reqwest + FileCache) dan `getEngine()` (ExoPlayer build) di
   komposisi pertama. Keduanya belum terukur waktunya — itulah yang diukur §5.
4. **Satu metrik baru yang ditambahkan dokumen ini (§4.4): "tap → lagu pertama
   berbunyi".** Karena mesin playback sengaja ditunda dari jalur start, cold start
   yang cepat tidak boleh dibayar dengan tap pertama yang lambat. Metrik ini
   wajib dilaporkan berdampingan dengan TTFD di setiap batch.
5. **Kompilasi Kotlin belum terverifikasi** (Gradle rusak di VM ini; CI run #15
   berjalan). Dokumen ini tidak mengubah satu baris kode pun — tidak ada yang
   perlu dikompilasi dari pekerjaan D6.

---

## 2. Pengukuran tanpa perangkat — HASIL NYATA (diukur 2026-12-22)

### 2.0 Apa yang diukur, dan kebasahannya — baca ini sebelum mengutip angka

- **APK yang diukur:** `~/workspace/musictoday-apk/v3/` — artifact CI 16,8 MB
  (run 50926788960, commit 9f6ca40, 2026-12-21 17:06 WIB), build **debug + R8**
  (`isMinifyEnabled = true`, `isShrinkResources = true` di `debug`), split per ABI.
- **Kebasahan (penting):** APK v3 **lebih tua dari HEAD saat ini.** Perubahan
  sesudah v3 yang memengaruhi isi dex/APK: JNA 5.16.0 → 5.17.0@aar, tambah
  `coil-network-okhttp:3.0.4` (commit ceb2e1a2), perbaikan KSP mirror
  (commit 7e06948). Dampak yang diharapkan pada angka §2: kecil (coil-network
  menambah ratusan kelas Coil; JNA 5.17 tidak mengubah dex secara material),
  tapi **angka §2 adalah angka APK v3, bukan angka HEAD**. Begitu artifact CI
  run #15 (head 7e06948) tersedia, ulangi §2.1–§2.3 pada APK baru dengan perintah
  yang sama dan catat delta di `docs/SIZE-TABLE-2026-12-22.md` (milik B12).
- **Alat ukur:** parser header DEX murni Python (ditulis D6 untuk tugas ini,
  membaca `class_defs_size`/`method_ids_size`/`field_ids_size` dari header
  tiap `classes*.dex` + nama kelas dari `type_ids`/`string_ids`) dan `unzip -l`
  untuk ukuran entri. TIDAK memakai Gradle, TIDAK mengubah APK.
  Peringatan metodologi: `scripts/measure-dex.sh` (milik B12) **menggantung**
  bila dijalankan dari shell ini — heredoc Python-nya jatuh ke `tee`, bukan ke
  `python3 -`, sehingga `python3` menunggu stdin tanpa akhir (proses terlihat
  diam, CPU 0%). Jangan jalankan `measure-dex.sh` lewat wrapper itu sampai
  B12 memperbaiki pengalihan stdin-nya; jalankan parser Python-nya langsung,
  atau pakai perintah §2.1 di bawah. Temuan ini dilaporkan ke koordinator,
  bukan diperbaiki di sini (file milik B12).
- **Pembanding pra-R8:** APK `extracted/` (21 Des 07:18, artifact 30,9 MB,
  tanpa R8): 11 file dex, **20.746 kelas / 139.399 metode / 33.867.300 B stored
  / 13.255.134 B terkompresi** (DEX-AUDIT-GILA.md §2). Dipakai hanya sebagai
  baseline "sebelum R8".

### 2.1 APK v3 — identitas dan ukuran (terukur)

| Item | arm64-v8a | armeabi-v7a |
|---|---|---|
| File | `app-arm64-v8a-debug.apk` | `app-armeabi-v7a-debug.apk` |
| Ukuran file | **11.085.727 B** (~10,57 MiB) | **9.669.005 B** (~9,22 MiB) |
| SHA-256 | `c99e4e1eb6b9ef391e5b6c4e3cd4f8c4aec0999067040827f7a06654bc320c3a` | `09cb3d2da1bbe992bfcd79b7ee1c081ce0e19c6f6835c626d118a1962742467c` |
| Target Malik ≤ 5 MiB per ABI | **FAIL** (+5,57 MiB) | **FAIL** (+4,22 MiB) |
| Dex (2 file, identik di kedua APK) | stored **15.255.144 B**, terkompresi **6.562.603 B** | sama |
| `.so` total di APK | 3.959.320 B | 2.547.068 B |

Rincian per file dex (identik byte-per-byte di kedua APK):

| File dex | Stored | Terkompresi | Kelas | Metode | Field | Tipe | String |
|---|---|---|---|---|---|---|---|
| `classes.dex` | 12.210.064 B | 5.300.677 B | 10.432 | 65.533 | 31.242 | 11.900 | 85.960 |
| `classes2.dex` | 3.045.080 B | 1.261.926 B | 1.994 | 14.355 | 4.546 | 2.493 | 21.893 |
| **TOTAL** | **15.255.144 B** | **6.562.603 B** | **12.426** | **79.888** | **35.788** | **14.393** | **107.853** |

Catatan: `classes.dex` tepat 65.533 metode — nyaris batas 64K per dex (65.536),
itulah alasan ada `classes2.dex`. Normal, bukan cacat (sama seperti temuan
DEX-AUDIT-GILA.md).

**Delta vs baseline pra-R8 (APK `extracted/`):** kelas 20.746 → 12.426 (**−40,1%**),
metode 139.399 → 79.888 (**−42,7%**), dex stored 33.867.300 → 15.255.144 B
(**−55,0%**), dex terkompresi 13.255.134 → 6.562.603 B (**−50,5%**). R8 debug
terbukti memangkas dex sekitar separuh. Sisa jarak ke target 5 MiB per ABI
bukan lagi didominasi dex semata (lihat §2.3).

### 2.2 Dex — jumlah kelas per modul (terukur dari APK v3 arm64)

| Modul | Kelas | % kelas dex |
|---|---|---|
| Jetpack Compose | 3.960 | 31,9% |
| Media3 / ExoPlayer | 3.276 | 26,4% |
| kotlinx-coroutines | 885 | 7,1% |
| AndroidX inti (core/activity/appcompat/dll) | 633 | 5,1% |
| WorkManager | 535 | 4,3% |
| OkHttp + Okio | 472 | 3,8% |
| **Kode aplikasi (`com.musictoday.*`)** | **502** | 4,0% |
| Coil 3 | 433 | 3,5% |
| Kotlin stdlib | 401 | 3,2% |
| kotlinx-serialization | 256 | 2,1% |
| Guava | 254 | 2,0% |
| Navigation | 196 | 1,6% |
| **UniFFI binding Rust (`uniffi.musictoday_core`)** | **167** | 1,3% |
| Room + SQLite | 148 | 1,2% |
| JNA | 130 | 1,0% |
| Lifecycle | 128 | 1,0% |
| Lainnya / android-stub / Accompanist | 88 | 0,7% |
| **TOTAL** | **12.426** | 100% |

Cocok silang dengan B12: Compose 3.960 kelas / 31,8–31,9% (selisih 0,1% hanya
pembulatan). **Kode aplikasi sendiri hanya 669 kelas di dex** (502
`com.musictoday.*` + 167 binding UniFFI) = **5,4% dari seluruh kelas dex**.
Sisanya 94,6% adalah library — jadi "beban class loading saat startup" secara
dominan ditentukan library (Compose + Media3 = 58,3% kelas), bukan kode aplikasi.

25 paket terbesar (kelas): `androidx.media3.session` 639, `kotlinx.coroutines.flow`
299, `androidx.compose.ui.platform` 298, `androidx.media3.common` 276,
`androidx.media3.exoplayer` 255, `androidx.compose.runtime` 212,
`androidx.media3.session.legacy` 211, `androidx.compose.ui.graphics` 194,
`androidx.compose.foundation.text` 190, `kotlinx.coroutines` 181,
`androidx.compose.animation.core` 180, `androidx.compose.ui.node` 176,
`uniffi.musictoday_core` 167, `androidx.media3.exoplayer.source` 164,
`androidx.media3.exoplayer.analytics` 150, `androidx.compose.foundation` 146,
`com.google.common.collect` 143, `androidx.compose.material3` 139,
`androidx.compose.foundation.gestures` 137, `kotlinx.serialization.internal` 136,
`androidx.compose.foundation.layout` 130, `kotlinx.coroutines.channels` 129,
`androidx.compose.foundation.lazy.layout` 127, `androidx.navigation` 125,
`androidx.work` 121.

Paket kode aplikasi di dex (`com.musictoday.*`): root 38, `data` 22,
`data.local` 84, `player` 38, `rust` 2, `ui.detail` 69, `ui.home` 42,
`ui.library` 55, `ui.navigation` 36, `ui.player` 79, `ui.search` 37.

**Kelas di jalur startup langsung** (paket yang dieksekusi sebelum frame pertama
atau konten Home — definisi §3): root 38 + `data` 22 + `data.local` 84
(Room, hanya bila dipakai — lihat §3.3) + `player` 38 + `rust` 2 + `ui.home` 42
+ `ui.navigation` 36 = **262 kelas aplikasi**, ditambah **167 kelas binding
UniFFI** yang dimuat saat `newWithCache`. Angka ini adalah *batas atas paket*,
bukan jumlah kelas yang benar-benar di-load ART saat cold start — jumlah
sebenarnya hanya bisa diketahui dari trace class loading di perangkat
(§5.6). Jangan klaim "262 kelas di-load saat startup" — klaim yang benar:
"262 kelas aplikasi berada di paket jalur startup".

### 2.3 Native libs `.so` (terukur dari APK v3 + file repo)

| Library | arm64-v8a | armeabi-v7a | Status strip |
|---|---|---|---|
| `libmusictoday_core.so` (Rust core) | **3.780.896 B** | **2.413.320 B** | `stripped` (terverifikasi `file`, cocok dengan `core/jniLibs/` di repo) |
| `libjnidispatch.so` (JNA 5.17.0@aar) | 168.328 B | 126.496 B | dari AAR, ikut terpaket AGP |
| `libandroidx.graphics.path.so` | 10.096 B | 7.252 B | dari Compose UI graphics |
| **Total `.so` di APK** | **3.959.320 B** | **2.547.068 B** | — |

`.so` disimpan STORED (tanpa kompresi) di APK — ukurannya di APK sama dengan
ukuran file. `.so` core sudah strip (dulu 5.759.288 B mentah → 3.780.896 B,
−34,3% arm64). Yang di-`mmap` saat load hanya halaman yang tersentuh
(`.text` arm64 ~2,39 MB per PERF-BUDGET.md §2.1) — ukuran file ≠ RAM resident;
angka RAM efektif baru terlihat di `dumpsys meminfo` kategori `.so mmap` (§5.4).

### 2.4 Sumber Kotlin — ukuran kode aplikasi (terukur dari repo, HEAD 38f9b8e)

| Item | Angka |
|---|---|
| File Kotlin `app/src/main/java` | **40 file, 441.204 B** total |
| Deklarasi top-level (class/interface/object/enum) di main | **182** |
| File tes `app/src/test/java` | **27 file** |
| Anotasi `@Test` di tes | **413** (naik dari 353 yang dicatat dokumen lama — hitungan ulang hari ini) |
| Dependensi `implementation` di `app/build.gradle.kts` | **20 baris** (coroutines ×2, core-ktx, Compose BOM + ui + material3, activity-compose, navigation-compose, lifecycle ×2, coil-compose, coil-network-okhttp, media3 ×3, room-runtime, room-ktx, work-runtime-ktx, okhttp, jna@aar) + `ksp` room-compiler |
| Call-site `AsyncImage` (Coil) | **20** (naik dari 8–9 yang dicatat COLDSTART-RAM.md — layar bertambah; semua masih default, tanpa `ImageLoader` kustom) |

File jalur startup (baris + deklarasi, terukur):

| File | Baris | Deklarasi top-level |
|---|---|---|
| `MusicTodayApp.kt` | 366 | 4 |
| `MainActivity.kt` | 390 | 3 |
| `player/PlaybackService.kt` | 412 | 5 |
| `ui/navigation/NavGraph.kt` | 425 | 2 |
| `ui/home/HomeViewModel.kt` | 216 | 6 |
| `ui/home/HomeScreen.kt` | 292 | 0 (hanya composable top-level) |
| `data/MusicRepository.kt` | 293 | 9 |
| `rust/RustAudioSource.kt` | 97 | 1 |
| **Total 8 file jalur startup** | **2.491** | **30** |

### 2.5 Yang TIDAK bisa diukur tanpa perangkat — daftar jujur

| Yang tidak bisa diukur | Kenapa | Diukur nanti dengan |
|---|---|---|
| TTID / TTFD / TotalTime (ms) | Butuh proses Android + layar | §5.2 |
| Waktu `Application.onCreate`, `newWithCache`, `getEngine` | Butuh runtime ART + `.so` load di SoC ARM | §5.3 (stempel/Perfetto) |
| PSS/RSS, Java/Native Heap, Graphics, `.so mmap` | Butuh proses hidup di perangkat | §5.4 |
| Frame pertama, jank, waktu tap → lagu pertama berbunyi | Butuh interaksi + audio | §4.4, §5.2 |
| Jumlah kelas yang benar-benar di-load ART saat cold start | Butuh trace class loading / Perfetto | §5.6 |
| Efek R8/Baseline Profile terhadap waktu (bukan ukuran) | Ukuran ≠ waktu load; butuh A/B di perangkat | §5.5 |
| Perilaku di HP RAM 2 GB (LMK, throttle, storage lambat) | VM ini bukan HP | Perangkat §4.1 |

---

## 3. Inventaris jalur startup dari kode (HEAD 38f9b8e — dibaca, bukan diasumsikan)

Urutan eksekusi cold start, dari proses dibuat sampai Beranda tampil.
"Blocking" = menahan main thread sebelum frame pertama (TTID) atau sebelum
konten tampil (TTFD). Semua referensi file:baris diperiksa hari ini.

### 3.1 Manifest — komponen yang ada (dan yang sengaja tidak ada)

`app/src/main/AndroidManifest.xml` (terukur): **1 activity** (`MainActivity`,
tema `Theme.MusicToday.Splash` — splash berbasis tema, worker F3), **1 service**
(`PlaybackService`, `foregroundServiceType="mediaPlayback"`), **1 provider
yang dihapus** (`androidx.startup.InitializationProvider`, `tools:node="remove"`
— auto-init WorkManager dimatikan). **Tidak ada:** `ContentProvider` aplikasi
(grep `ContentProvider` di main = 0), `BroadcastReceiver`, `BOOT_COMPLETED`
(permission dihapus), `android:largeHeap` (tidak dipakai — tetap dilarang,
PERF-RAM-PLAN.md §7).

Artinya: tidak ada inisialisasi provider pihak ketiga sebelum
`Application.onCreate`. Satu-satunya "provider" yang pernah ada (WorkManager
via androidx-startup) sudah dimatikan — verifikasi ini penting karena
`InitializationProvider` adalah penyebab klasik `Application.onCreate` yang
terasa lambat tanpa terlihat di kode aplikasi.

### 3.2 `MusicTodayApp.onCreate` — satu blokir besar tersisa

`MusicTodayApp.kt:158-247` (dibaca hari ini):

| # | Pekerjaan | Blocking main thread? | Keterangan |
|---|---|---|---|
| 1 | `createSharedCore()` → `MusicToday.newWithCache(cacheDir)` | **YA — tersisa** | JNA memuat `.so` (load ganda `loadIndirect`: integrity check + load, binding UniFFI `musictoday_core.kt:818-831`) + Rust membangun `YtapiClient::new()` (pool reqwest) + `FileCache::new()`. Satu-satunya pekerjaan berat di `onCreate`. `catch (e: Throwable)` — gagal total → mode terdegradasi (core `null`, repository `Unavailable*`), aplikasi TIDAK crash (perbaikan crash-on-launch APK v3). |
| 2 | `RustMusicRepository(sharedCore)`, `RustAudioSource(sharedCore)` | Tidak (trivial) | Konstruktor hanya menyimpan referensi. |
| 3 | `downloadUrlProvider` | **Tidak lagi dibangun di `onCreate`** (lazy, worker D2) | Getter `synchronized` membangun saat pertama dibaca — satu-satunya pembaca adalah `workManagerConfiguration`, yang baru dievaluasi saat WorkManager pertama diinisialisasi (dari `DownloadWorker.enqueue`, jauh setelah start). |
| — | Room / WorkManager | **Tidak dibangun** | `workManagerConfiguration` lazy via `Configuration.Provider`; auto-init mati (manifest). `MusicDatabase.getInstance` hanya di `DownloadWorker` (factory) + rute Library (`NavGraph.kt:265`). `WorkManager.getInstance` hanya di `DownloadWorker.kt:469` (jalur enqueue unduhan). |

### 3.3 `MainActivity.onCreate` + komposisi pertama

`MainActivity.kt:115-200` (dibaca hari ini):

| # | Pekerjaan | Blocking main thread? | Keterangan |
|---|---|---|---|
| 4 | `setTheme(R.style.Theme_MusicToday)` sebelum `super.onCreate` | Tidak | Mengembalikan tema dari tema splash; splash hilang otomatis saat frame pertama tergambar, tanpa delay buatan. |
| 5 | `PlaybackService.getEngine(context).repository` di `remember` (komposisi pertama) | **YA — tersisa** | `ExoPlayer.Builder(appContext).build()` + `PlayerRepository(...)`, di-cache `@Volatile`. Terjadi sebelum frame pertama karena `MusicTodayNavGraph` butuh `playerRepository` non-null sebelum `NavHost` di-compose. |
| 6 | `startService(PlaybackService)` | **TIDAK LAGI** | Di `LaunchedEffect` setelah `withFrameNanos` (satu frame diproduksi dulu). `PlaybackService.onCreate` (MediaSession build + executor) keluar dari jalur TTID. |
| 7 | `MediaController.Builder(...).buildAsync()` | **TIDAK LAGI** | Hanya bila `nowPlaying.songId != null` (lagu pertama dibuka). `remember(needsController)` + `null` saat belum ada lagu; fallback repository sudah ada. |
| 8 | `HomeViewModel.init → load()` | Tidak blocking main thread; **menentukan TTFD** | Tiga request paralel `home()` + `explore()` + `charts()` di `viewModelScope`; `Success` baru setelah ketiganya selesai (`exploreDeferred.await()` + `chartsDeferred.await()`) — TTFD = request paling lambat. Semua pemanggilan repository di `Dispatchers.IO` (FFI blocking reqwest, bukan main thread). Tidak ada network sinkron di startup. |
| 9 | Coil `AsyncImage` di Home | Tidak | Hanya item terlihat (`LazyRow`/`LazyColumn`), load + decode di background, downsample ke ukuran tampil, URL `smallThumbnail()` (w60/w120). 20 call-site, tanpa `ImageLoader` kustom, tanpa preload. |

### 3.4 Sinyal pengukuran yang sudah ada di kode

| Sinyal | Status (terverifikasi hari ini) | Gunanya |
|---|---|---|
| `reportFullyDrawn()` | **ADA** — `HomeScreen.kt` (`FullyDrawnReporter`, di `LaunchedEffect(uiState)`) saat Home pertama keluar dari `Loading` (Success/Empty), guard sekali per proses, menunggu **DUA frame** supaya sinyal tidak mendahului gambar (worker E3; **koreksi 2026-12-22 terhadap deskripsi D4** yang menulis satu `withFrameNanos`: frame N menggambar konten, frame N+1 memastikan draw frame N selesai; flag baru disetel setelah keduanya lolos) | Logcat `Fully drawn ... in ...ms` = TTFD resmi. Thumbnail sengaja TIDAK ditunggu (placeholder sudah tampil). |
| Splash berbasis tema | **ADA** — `MainActivity` bertema `Theme.MusicToday.Splash` di manifest (starting window teal + play putih, worker F3); `setTheme` sebelum `super.onCreate` | TTID terasa instan (bukan jendela putih). Bukan `installSplashScreen` (library `core-splashscreen` belum ada). |
| Stempel waktu `Log.d("ColdStart", …)` | **TIDAK ADA** — grep `ColdStart|SystemClock` di `app/src/main/java` = 0 hasil | **Koreksi terhadap COLDSTART-RAM.md §8.2.2** (mengklaim stempel ditambahkan di `MusicTodayApp` + `MainActivity`): stempel itu tidak ada di kode saat ini — kemungkinan di-revert atau tidak pernah mendarat. Akibatnya pemisahan waktu core-vs-engine (§5.3) TIDAK bisa dilakukan dari logcat begitu saja. |

### 3.5 Daftar init lengkap (checklist untuk pelaksana — cocokkan dengan logcat/Perfetto)

Init yang terjadi sebelum/saat frame pertama, berdasarkan kode:

- [ ] `Application.onCreate`: `newWithCache` (JNA `.so` load ×2 + reqwest pool + FileCache mkdir)
- [ ] `Application.onCreate`: konstruktor `RustMusicRepository` + `RustAudioSource` (trivial)
- [ ] `MainActivity.onCreate`: `setTheme` + `super.onCreate` + `setContent`
- [ ] Komposisi pertama: `rememberNavController`, `getEngine` (ExoPlayer build + `PlayerRepository`), `NavHost` → `HomeViewModel.load()` (3× async IO)
- [ ] Setelah frame pertama: `startService(PlaybackService)` → `MediaSession.Builder.build` + `HandlerThread("playback-session")`
- [ ] Saat lagu pertama dibuka: `MediaController.buildAsync()` + IPC bind
- [ ] **Tidak terjadi:** Room build, WorkManager init, `DownloadUrlProvider` build, network sinkron, `ContentProvider` pihak ketiga, `ImageLoader` kustom Coil

Bila trace perangkat menunjukkan init di luar daftar ini, itu temuan — catat
sebagai penyimpangan dari peta ini, bukan sebagai "sudah diketahui".

---

## 4. Apa yang diukur di perangkat (definisi + gate)

Definisi dan gate mengikuti P4 §1.2 + P5 §2.2; yang ditambahkan di sini hanya
§4.4 (lagu pertama) dan §4.5 (pemisahan komponen yang bisa dieksekusi tanpa
stempel kode, mengingat §3.4).

### 4.1 Perangkat

- **Wajib:** HP Android fisik **RAM 2–3 GB**, API 24+ (ideal API 30–34), ABI
  **arm64-v8a** (ukur APK arm64; bila sempat, ukur juga armeabi-v7a di HP 32-bit
  dan laporkan terpisah — jangan dirata-rata). Verifikasi RAM:
  `adb shell cat /proc/meminfo | grep MemTotal`. Baterai > 50%, battery saver
  mati, suhu normal, orientasi portrait terkunci.
- **Cadangan:** emulator arm64-v8a RAM 2048 MB, 2 vCPU, API 33/34 — hanya untuk
  regresi relatif, **bukan** bukti lolos < 2 detik. Emulator x86_64 **dilarang**
  (APK hanya membawa `.so` arm64/armv7).
- **Host:** `adb` (platform-tools) + kabel/USB debugging atau Wi-Fi adb.

### 4.2 Metrik utama dan gate

| Metrik | Definisi operasional | Sumber | Gate |
|---|---|---|---|
| **TTID** | `am start -W` → `TotalTime`; dikonfirmasi logcat `Displayed com.musictoday/.MainActivity: +Xms` | `am start -W`, logcat | < 1.000 ms (anggaran internal P4) |
| **TTFD** | `am start` → Beranda keluar dari Loading (konten pertama tampil, thumbnail tidak ditunggu) | logcat `Fully drawn ... in ...ms` (`reportFullyDrawn`, sudah ada §3.4) | **Median < 2.000 ms, p90 < 2.500 ms, skenario A** |
| **PSS TOTAL** | RAM resident setelah Beranda tampil (S0) dan saat memutar (S2-A, gate RAM) | `dumpsys meminfo com.musictoday` | S2-A **< 100 MB** (P5 §2.2); S0 dicatat, tidak digagalkan |
| **Tap → lagu pertama berbunyi** | Ketuk lagu pertama di Beranda → audio terdengar | §4.4 | Dilaporkan; gate: **< 3.000 ms** (usul D6 — belum diputuskan koordinator; bila ditolak, tetap laporkan angkanya tanpa gate) |
| **Frame pertama / jank** | Frame > 16,7 ms saat scroll Home (pelengkap Task 6 Step 1) | Macrobenchmark `FrameTimingMetric` atau `dumpsys gfxinfo framestats` | Dilaporkan; bukan gate cold start |

**Keputusan gate rilis (P4 §1.2, dipertahankan):** Task 6 Step 2/4 lolos bila
**median TTFD skenario A < 2.000 ms DAN p90 < 2.500 ms**. Skenario B (instal
baru/cache dingin) dan C (offline) dilaporkan terpisah, tidak digagalkan
dengan ambang yang sama. Bila median A > 2.000 ms: jalankan optimasi P4 §6
satu per satu (P0 dulu), ukur ulang tiap item, revert yang tidak terbukti.
Bila P0–P2 habis dan tetap > 2.000 ms: catat pengecualian dengan angka nyata
(P4 §6 P2-5) — keputusan koordinator/Malik, bukan agen ukur.

### 4.3 Skenario (P4 §1.3 — dipertahankan tanpa perubahan)

| Skenario | Persiapan tiap ulangan | Yang diukur |
|---|---|---|
| **A — cache hangat (UTAMA, digagalkan)** | Buka sekali sampai Beranda tampil, tunggu 5 dtk, `am force-stop` saja (**JANGAN** `pm clear` — itu menghapus FileCache Rust) | Startup lokal murni + baca cache disk |
| **B — instal baru / cache dingin** | `pm clear` sebelum tiap ulangan | Startup lokal + 3 request jaringan pertama |
| **C — offline** | Mode pesawat ON, cache hangat | Apakah Beranda tetap tampil dari cache; berapa lama sampai Error bila cache kosong |

**Ulangan dan statistik (P4 §3.3):** A = **10 ulangan**, B dan C = 5 ulangan
masing-masing. **Buang ulangan pertama** tiap skenario dari median (pemanasan
JIT/ART + page cache OS + DNS) — tapi **laporkan juga angka ulangan pertama
secara terpisah** (itulah yang dialami pengguna nyata). Laporkan per skenario:
**min, median, p90, maks** (bukan rata-rata). Jeda antar ulangan ≥ 5 detik
setelah force-stop; bila perangkat hangat, jeda 2 menit. Ulangi seluruh batch
bila kondisi berubah di tengah jalan (ganti Wi-Fi, update OS, perangkat panas).

### 4.4 Metrik baru: tap → lagu pertama berbunyi

Alasan: `getEngine()` masih dibangun di komposisi pertama, tapi `startService`
dan `MediaController` sengaja ditunda (§3.3). Cold start yang cepat tidak boleh
menutupi tap pertama yang lambat. Ukur di **setiap batch** (skenario A, setelah
Beranda Success tampil):

1. **Metode utama (tanpa ubah kode):** rekam layar + audio.
   `adb shell screenrecord --time-limit 30 /sdcard/tap1.mp4` mulai sebelum tap;
   tap lewat `adb shell input tap x y` (koordinat kartu lagu pertama — tentukan
   sekali per perangkat dari `adb shell dumpsys window` / observasi, catat di
   lembar hasil); waktu akhir = frame pertama notifikasi media / MiniPlayer
   berubah ke state playing + audio terdengar di rekaman (atau speaker).
   Ketelitian metode ini ~±100 ms (frame 30 fps) — cukup untuk gate 3 detik.
2. **Metode akurat (butuh satu baris log sementara, di branch ukur saja):**
   `Log.d("TapToPlay", …)` di `PlayerRepository` saat `onIsPlayingChanged`
   pertama true setelah tap; TTFP = stempel itu − stempel `input tap`.
   Hapus sebelum rilis. Bila metode 1 sudah memberi angka < 2 detik dengan
   jelas, metode 2 opsional.
3. Laporkan median 5 ulangan + maks. Bila median > 3.000 ms, itu temuan
   tersendiri (kemungkinan `getEngine`/`MediaController` yang ditunda) —
   laporkan ke koordinator bersama angka TTFD, jangan sembunyikan di balik
   "cold start lolos".

### 4.5 Pemisahan komponen waktu (tanpa stempel kode — karena stempel tidak ada)

Karena `Log.d("ColdStart")` tidak ada (§3.4), pemisahan TTFD berikut memakai
alat sistem, bukan log aplikasi:

```
TTFD = T_proses+load dex/.so + T_Application.onCreate + T_MainActivity.onCreate
     + T_TTID→TTFD (jaringan/cache Home + render)
```

- **Alat utama:** Perfetto system trace (§5.6) — seksi `Application.onCreate`,
  `MainActivity.onCreate`, `PlaybackService.onCreate`, plus atrace
  `am start -W` / `Displayed` / `Fully drawn` sebagai jangkar waktu.
- **Alat cadangan (bila Perfetto belum tersedia):** tambah **sementara** stempel
  `Log.d("ColdStart", …)` + `SystemClock.elapsedRealtime()` di sekitar
  `createSharedCore()` (`MusicTodayApp.kt`) dan `getEngine()` (`MainActivity.kt`)
  — persis resep COLDSTART-RAM.md §8.2.2, di branch ukur, **hapus sebelum
  rilis**. Kriteria lanjut yang sudah disepakati: async-init core hanya
  dikerjakan bila stempel menunjukkan `createSharedCore` ≥ 100 ms di HP 2 GB.
- Jangan menebak komponen mana yang dominan dari angka total saja.

---

## 5. Perintah eksekusi (siap tempel — tidak perlu merancang lagi)

Semua perintah dijalankan dari host. Package: `com.musictoday`, activity:
`.MainActivity`. Ganti `<apk>` dengan file APK yang diukur.

### 5.1 Persiapan sesi (sekali per sesi)

```bash
# 1. Perangkat + identitasnya (catat semuanya di lembar hasil §6)
adb devices
adb shell getprop ro.product.model ro.build.version.sdk ro.build.version.release
adb shell cat /proc/meminfo | grep MemTotal
adb shell df -h /data | tail -1

# 2. Identitas biner yang diukur — JANGAN ukur APK tanpa identitas
sha256sum <apk>
unzip -l <apk> | grep -E 'classes.*dex|lib/.*\.so'

# 3. Instal + beri izin notifikasi bila perlu (tanpa membuka aplikasi dulu)
adb install -r <apk>

# 4. Kondisi perangkat
adb shell settings put global low_power 0
adb shell dumpsys battery | grep -i saver

# 5. Skenario A: buat cache hangat — buka sekali sampai Beranda tampil,
#    tunggu 8 detik, lalu force-stop (JANGAN pm clear)
adb shell am start -n com.musictoday/.MainActivity
sleep 8
adb shell am force-stop com.musictoday
```

### 5.2 Satu ulangan cold start (skenario A) — ulangi 10×

```bash
# Proses harus mati (verifikasi, jangan asumsi)
adb shell pidof com.musictoday || echo "proses mati — OK"

# Bersihkan logcat agar baris Displayed/Fully drawn mudah ditemukan
adb logcat -c

# Ukur: -W menunggu sampai draw pertama; TotalTime = TTID sisi sistem
adb shell am start -W -n com.musictoday/.MainActivity
# Catat: ThisTime / TotalTime / WaitTime

# TTID + TTFD dari logcat
adb logcat -d | grep -E "Displayed com.musictoday|Fully drawn" | tail -3

# RAM setelah Beranda tampil (S0, P5): PSS TOTAL + kategori
adb shell dumpsys meminfo com.musictoday | grep -E "^ *TOTAL|Java Heap|Native Heap|Graphics|\.so mmap"

# Tutup untuk ulangan berikutnya (proses dingin lagi, cache tetap hangat)
adb shell am force-stop com.musictoday
sleep 5
```

Untuk skenario B, sisipkan `adb shell pm clear com.musictoday` sebelum
`am start -W` (dan ulangi `pm clear` sebelum tiap ulangan B — setelah satu run
B, cache sudah hangat). Untuk skenario C:
`adb shell cmd connectivity airplane-mode enable` sebelum run,
`adb shell cmd connectivity airplane-mode disable` sesudahnya.

### 5.3 Skrip batch (opsional, simpan sebagai `scripts/measure-startup.sh` bila koordinator menyetujui)

Kerangka — belum ada di repo, dan D6 tidak membuatnya (tugas ini hanya dokumen):

```bash
#!/usr/bin/env bash
# Kerangka batch ukur skenario A: 10 ulangan, buang ulangan pertama.
PKG=com.musictoday
for i in $(seq 1 10); do
  adb shell pidof $PKG >/dev/null 2>&1 && adb shell am force-stop $PKG
  adb logcat -c
  adb shell am start -W -n $PKG/.MainActivity | grep -E "TotalTime|ThisTime"
  adb logcat -d | grep -E "Displayed $PKG|Fully drawn" | tail -2
  adb shell dumpsys meminfo $PKG | grep -E '^ *TOTAL'
  adb shell am force-stop $PKG
  sleep 5
done
```

### 5.4 Sampling RAM menyertai tiap batch (P5 S0 + S2)

- **S0 (baseline idle):** dari ulangan cold start §5.2, setelah Beranda tampil
  + 30 detik stabil: `adb shell dumpsys meminfo com.musictoday` penuh, simpan
  ke file `meminfo-S0-<tanggal>-<ulangan>.txt`. Ambil 3 sampel berjeda 30 detik,
  laporkan median PSS TOTAL + Private Dirty + Java Heap + Native Heap +
  Graphics + `.so mmap`.
- **S2-A (gate RAM, saat memutar):** dari cold start → Home → cari lagu → putar
  sampai benar-benar berbunyi → 30 detik → 3 sampel berjeda 30 detik.
  **Gate: median PSS TOTAL < 100 MB** (100 MB ≈ 102.400 KB di `dumpsys`).
  S2-B (background, layar menyala), S2-C (background, layar mati), S2-D (ganti
  lagu 3×) mengikuti P5 §4 — dicatat sebagai pendukung; bila D naik > 15 MB
  dari A, ada retensi antar-lagu (laporkan meski gate lolos).
- Aturan baca angka (P5 §2.3): median 3 sampel, tunggu stabil 30 detik,
  pisahkan cold vs warm, APK release untuk angka gate (bila hanya debug yang
  ada — seperti APK v3 — catat sebagai caveat dan jangan klaim angka rilis),
  satu variabel berubah per pengukuran.

### 5.5 Macrobenchmark (metode akurat — SETELAH Gradle lolos)

Satu-satunya metode yang memberi TTFD stabil dengan kompilasi terkontrol.
Belum bisa dibuat sekarang (butuh Gradle + APK). Begitu gate Gradle lolos,
buat modul `:benchmark` baru:

```kotlin
// benchmark/src/main/java/com/musictoday/benchmark/StartupBenchmark.kt
// (kerangka — sesuaikan dengan API Macrobenchmark saat dibuat)
@OptIn(ExperimentalMetricApi::class)
class StartupBenchmark {
    @get:Rule val benchmarkRule = MacrobenchmarkRule()

    @Test fun startupCold() = benchmarkRule.measureRepeated(
        packageName = "com.musictoday",
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(), // + ulangi dengan Full()
        startupMode = StartupMode.COLD,
        iterations = 10,
    ) { pressHome(); startActivityAndWait() }
}
```

Jadikan angka Macrobenchmark sebagai sumber resmi berikutnya dan bandingkan
dengan angka `am start -W` batch #1 — bila keduanya jauh berbeda, selidiki
dulu sebelum memutuskan gate mana yang dipakai. Baseline Profile
(`baseline-prof.txt`, modul `:baselineprofile`) diukur terpisah di skenario B
(instal baru) — efeknya hanya terlihat di sana.

### 5.6 Perfetto (bila TTFD > 2 detik dan penyebabnya belum jelas)

```bash
# Trace sistem 15 detik sambil cold start (jalankan di dua terminal:
# terminal 1 mulai trace, terminal 2 jalankan am start -W)
adb shell perfetto -c - --txt -o /data/misc/perfetto-traces/coldstart.trace <<'EOF'
buffers: { size_kb: 63488 }
data_sources: {
  config { name: "linux.ftrace"
    ftrace_config { ftrace_events: "sched/sched_switch" ftrace_events: "power/cpu_frequency" } } }
data_sources: { config { name: "linux.process_stats" } }
duration_ms: 15000
EOF
adb pull /data/misc/perfetto-traces/coldstart.trace .
# Buka di https://ui.perfetto.dev — cari seksi Application.onCreate,
# MainActivity.onCreate, PlaybackService.onCreate, dan jangkar
# Displayed / Fully drawn.
```

Bila Perfetto belum tersedia, pakai stempel `Log.d` sementara (§4.5).

### 5.7 Yang TIDAK dipakai sebagai metrik cold start

Waktu build, waktu instal APK, `adb install` time, angka profiler desktop/VM
(runtime ini bukan HP), Task Manager / Settings → Apps → Memory di HP
(dibulatkan, tidak membedakan PSS/RSS), dan angka emulator x86_64.

---

## 6. Lembar hasil (template — isi per batch, simpan di `docs/analysis/`)

| Ulangan | Skenario | TotalTime (ms) | TTID logcat (ms) | TTFD / Fully drawn (ms) | PSS S0 (MiB) | Keterangan |
|---|---|---|---|---|---|---|
| 1 | A | | | | | dibuang dari median / dilaporkan terpisah |
| 2–10 | A | | | | | |
| 1–5 | B | | | | | |
| 1–5 | C | | | | | |

**Blok konteks (wajib di setiap batch):** perangkat (model/API/RAM/SoC),
APK (file, SHA-256, debug/release, R8 ya/tidak, `.so` strip ya/tidak,
commit sumber), jaringan (Wi-Fi SSID/pita atau 4G + operator/sinyal),
baterai + battery saver, suhu, tap → lagu pertama (median 5 ulangan + maks),
file log `dumpsys` mentah (lampirkan), dan verdict vs gate §4.2.
Simpan lembar hasil sebagai file baru di `docs/analysis/` (jangan menimpa
dokumen ini) dan ringkas verdictnya ke `docs/PERF-BUDGET.md` (milik koordinator).

**Statistik yang dilaporkan per skenario:** min, median, p90, maks untuk
TotalTime, TTID, TTFD; median PSS S0 dan S2-A. Jangan laporkan rata-rata
saja — rata-rata menyembunyikan outlier lambat di HP kentang.

---

## 7. Urutan kerja (checklist eksekusi)

1. [ ] **Sekarang (tanpa APK baru / tanpa perangkat):** dokumen ini selesai.
   Angka §2 sudah terukur dari APK v3.
2. [ ] **CI run #15 selesai → artifact APK baru (head 7e06948):** unduh artifact
   (via Chrome Malik, seperti APK sebelumnya), ulangi §2.1–§2.3 pada APK baru,
   catat delta vs APK v3 (khususnya kelas Coil baru dari `coil-network-okhttp`
   dan JNA 5.17.0).
3. [ ] **Siapkan perangkat** (§4.1) + lembar hasil (§6).
4. [ ] **Batch ukur #1 (baseline):** skenario A (10×), B (5×), C (5×) + S0/S2-A
   RAM + tap → lagu pertama (5×). Tulis hasilnya ke `docs/analysis/` +
   ringkas ke `docs/PERF-BUDGET.md`.
5. [ ] **Keputusan:** median A < 2.000 ms → Task 6 Step 2 selesai, lanjut
   Task 7. Median A ≥ 2.000 ms → P4 §6 P0 satu per satu + ukur ulang tiap item.
6. [ ] **(Setelah Gradle lolos)** Buat modul `:benchmark` (§5.5); jadikan angka
   Macrobenchmark sumber resmi berikutnya; bandingkan dengan batch #1.
7. [ ] **Gate rilis:** median A < 2.000 ms + p90 < 2.500 ms di HP 2 GB (atau
   pengecualian tercatat P4 §6 P2-5) + PSS S2-A < 100 MB → Task 6 Step 4 selesai.

---

## 8. Terbuka / yang masih butuh perangkat, CI, atau keputusan

- **Semua angka waktu BELUM TERUKUR** — TTID, TTFD, PSS, tap → lagu pertama.
  Dokumen ini adalah rencana + angka tanpa-perangkat; bukan bukti lolos.
- **APK v3 kedaluwarsa terhadap HEAD** — angka §2 harus diulang pada artifact
  CI run #15 begitu tersedia (langkah 2 di §7).
- **`scripts/measure-dex.sh` menggantung** (heredoc jatuh ke `tee`, §2.0) —
  perlu perbaikan pemiliknya (B12) sebelum dipakai sebagai alat resmi batch
  ukur; sampai saat itu pakai parser langsung / `unzip -l`.
- **Stempel `Log.d("ColdStart")` tidak ada** (§3.4) — batch ukur butuh Perfetto
  (§5.6) atau stempel ditambahkan ulang sementara di branch ukur (§4.5).
  Keputusan: pakai Perfetto dulu; tambah stempel hanya bila Perfetto tidak
  memberi pemisahan core-vs-engine.
- **Gate tap → lagu pertama 3.000 ms (§4.4) adalah usul D6**, belum diputuskan
  koordinator/Malik. Bila ditolak, metriknya tetap dilaporkan tanpa gate.
- **Kompilasi Kotlin perubahan lain (bukan dokumen ini) hanya bisa dibuktikan
  CI** — Gradle rusak di VM ini; dokumen ini tidak mengubah kode, jadi tidak
  menambah beban verifikasi itu.
- **Baseline Profile belum ada** (tidak ada `baseline-prof.txt` /
  `profileinstaller` di repo) — efeknya hanya terukur di skenario B; jangan
  klaim angka sebelum modulnya dibuat (§5.5).
- Bila APK pertama yang tersedia untuk batch #1 ternyata **debug** (bukan
  release), catat itu di lembar hasil: dex tanpa R8 penuh + `.so` debug membuat
  angka debug lebih lambat dari release — jangan bandingkan angka debug dengan
  target 2 detik tanpa kualifikasi; gate resmi memakai **release** (atau debug
  dengan catatan eksplisit bila release belum ada).
