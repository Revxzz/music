# Cold Start + RAM — Hasil Pass Optimasi (Worker Cold Start + RAM)

- **Tanggal:** 2026-12-21 WIB
- **Agen:** worker cold start + RAM (pass optimasi APK + sapu bug, gelombang datar)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `0d622ae`
  (saat kerja ini ditulis; worker lain di gelombang yang sama sedang mengubah
  `app/build.gradle.kts`, `app/proguard-rules.pro`, `core/Cargo.toml`, `docs/PLAN.md`
  — file-file itu BUKAN milik worker ini dan tidak disentuh di sini)
- **Target (Task 6):** cold start < 2 dtk di HP RAM 2–3 GB; RAM < 100 MB saat memutar
- **Status dokumen ini:** HASIL KERJA + PETA, **bukan** hasil ukur. **Tidak ada satu
  pun angka cold start atau RAM di dokumen ini yang terukur** — tidak ada
  emulator/perangkat di VM ini dan Gradle dilarang dijalankan (rusak di VM ini).
  Semua dampak perubahan di bawah ini adalah **alasan berbasis kode**, bukan klaim
  angka. Bagian §5 adalah tabel jujur "diukur vs diperkirakan" dan rencana ukurnya.
- **Dokumen lama yang dibaca:** `docs/analysis/PERF-COLDSTART-PLAN.md` (P4),
  `docs/analysis/PERF-RAM-PLAN.md` (P5). Dokumen ini melaksanakan sebagian P0/P2
  dari rencana P4 dan mencatat sisanya sebagai kerja tersisa — bukan menggantikan
  kedua dokumen itu.
- **Pass "optimasi gila" 2026-12-22 (§8):** dokumen ini diperbarui di tempat
  (bukan file `COLDSTART-RAM-GILA.md` baru) supaya tidak ada dua dokumen
  dengan isi yang sama. §8 menilai ulang tiap item tertunda §3: mana yang
  aman dikerjakan sekarang, mana yang ditunda dan kenapa.

---

## 1. Peta startup (setelah perubahan ini)

Urutan eksekusi cold start, dari proses dibuat sampai Beranda tampil. "Blocking"
= menahan main thread sebelum frame pertama (TTID) atau sebelum konten tampil
(TTFD). Semua referensi file:baris diperiksa pada HEAD `0d622ae` + diff worker ini.

### 1.1 `Application.onCreate` — `MusicTodayApp.kt:73-91`

| # | Pekerjaan | Blocking main thread? | Keterangan |
|---|---|---|---|
| 1 | `MusicToday.newWithCache(cacheDir)` (`MusicTodayApp.kt:87`) | **YA — tersisa** | JNA memuat `.so` arm64 (~5,7 MB, `core/jniLibs/arm64-v8a/libmusictoday_core.so`, terukur `ls` 5.759.288 B, 20 Des) — binding UniFFI memanggil `loadIndirect` dua kali (integrity check + load). Lalu Rust membangun `YtapiClient::new()` (pool reqwest) + `FileCache::new()` (mkdir bila perlu). Ini pekerjaan berat pertama dan paling awal di proses. Lihat §3.1 kenapa tetap sinkron. |
| 2 | `RustMusicRepository(sharedCore)`, `RustAudioSource(sharedCore)`, `RustDownloadUrlProvider(sharedCore)` | Tidak (trivial) | Konstruktor hanya menyimpan referensi `sharedCore`; tidak ada IO, tidak ada alokasi besar. |
| 3 | `PlaybackService.audioSourceFactory = { audioSource }` | Tidak (trivial) | Satu assignment lambda. |
| — | Room (`MusicDatabase`) | **Tidak dibangun** | `workManagerConfiguration` hanya dievaluasi saat WorkManager pertama diinisialisasi (lazy, `Configuration.Provider`); auto-init dimatikan di manifest. Tidak ada `WorkManager.getInstance()` di jalur start (grep: hanya `DownloadWorker.kt:364`, jalur enqueue unduhan). |
| — | WorkManager | **Tidak diinisialisasi** | Sama seperti di atas. |

### 1.2 `MainActivity.onCreate` + komposisi pertama — `MainActivity.kt`

| # | Pekerjaan | Blocking main thread? | Keterangan |
|---|---|---|---|
| 4 | `PlaybackService.getEngine(context).repository` (`remember`, komposisi pertama) | **YA — tersisa** | `ExoPlayer.Builder(appContext).build()` + `PlayerRepository(...)` — satu-satunya pemanggilan pertama yang mahal; hasilnya di-cache `@Volatile` untuk panggilan berikutnya. Terjadi di komposisi pertama karena `MusicTodayNavGraph` menerima `playerRepository: PlayerRepository` non-null dan MainActivity harus memasoknya sebelum `NavHost` di-compose. Lihat §3.2. |
| 5 | `startService(PlaybackService)` | **TIDAK LAGI — diperbaiki §2.1** | Dulu di `onCreate` sebelum `setContent` (jalur TTID). Sekarang di `LaunchedEffect` setelah frame pertama (`withFrameNanos`). `PlaybackService.onCreate` (MediaSession build + executor resolve) keluar dari jalur frame pertama. |
| 6 | `MediaController.Builder(...).buildAsync()` | **TIDAK LAGI — diperbaiki §2.2** | Dulu dibangun di setiap komposisi pertama. Sekarang hanya saat lagu pertama dibuka (`nowPlaying.songId != null`). |
| 7 | `HomeViewModel.init → load()` | Tidak blocking main thread; **menentukan TTFD** | Tiga request paralel `home()` + `explore()` + `charts()` (`HomeViewModel.kt:70-76`) di `viewModelScope` (async). Semua pemanggilan repository berjalan di `Dispatchers.IO` (`MusicRepository.kt:190-192`: `withContext(Dispatchers.IO) { bridge.home() }` dst — FFI blocking reqwest, tapi di thread IO). **Tidak ada network call sinkron di startup** — diverifikasi dengan grep, bukan asumsi. Namun `Success` baru di-emit setelah ketiganya selesai (`exploreDeferred.await()` + `chartsDeferred.await()`), jadi TTFD = request paling lambat dari ketiganya (rencana P4 §5.4). Mengubah itu butuh `HomeViewModel` — bukan file worker ini. Lihat §3.3. |
| 8 | Coil `AsyncImage` di Home (`HomeScreen.kt:213-220`) | Tidak | Hanya di-compose untuk item yang terlihat (`LazyRow`/`LazyColumn`); Coil memuat + decode di thread background dan men-downsample ke ukuran tampil 120 dp; URL memakai `smallThumbnail()` (w60/w120). Tidak ada preload, tidak ada `ImageLoader` kustom. **Tidak ada perubahan** — sudah lazy. Lihat §2.3. |

### 1.3 Ringkasan jalur kritis (TTID → TTFD)

```
proses dibuat
  → Application.onCreate:  newWithCache (.so load + reqwest + FileCache)   [BLOCKING, tersisa]
  → MainActivity.onCreate: setContent
      → komposisi pertama: getEngine → ExoPlayer.build()                    [BLOCKING, tersisa]
      → komposisi pertama: NavHost → HomeViewModel.load() → 3× IO         [async, tentukan TTFD]
      → frame pertama digambar (TTID)
  → LaunchedEffect setelah frame pertama: startService(PlaybackService)     [ditunda, §2.1]
  → Home Success → AsyncImage (Coil, background)                            [lazy]
  → (nanti, saat lagu pertama dibuka): MediaController.buildAsync()         [ditunda, §2.2]
```

**Yang TIDAK ada di jalur start** (verifikasi grep, HEAD `0d622ae`): splash screen
(tidak ada `installSplashScreen` / `reportFullyDrawn` di mana pun — lihat §3.4),
`ContentProvider` pihak ketiga, `BOOT_COMPLETED`, `largeHeap`, pemanggilan
`MusicDatabase.getInstance` di jalur start (hanya rute Library + `DownloadWorker`),
dan network sinkron.

---

## 2. Perubahan yang dibuat

Hanya `MainActivity.kt` (kode) + komentar penjelas di `MusicTodayApp.kt`. Tidak ada
perubahan perilaku/fitur; tidak ada file worker lain yang disentuh. Gradle **tidak**
dijalankan (dilarang) — jadi perubahan ini **belum terkompilasi** dan **belum terukur**;
verifikasi kompilasi menunggu CI/Gradle lolos.

### 2.1 `startService(PlaybackService)` ditunda sampai setelah frame pertama

- **Sebelum:** `MainActivity.onCreate` memanggil `startService(...)` sebelum
  `setContent` — `PlaybackService.onCreate` (rencana P4 §5.2: `getEngine()` +
  `MediaSession.Builder(...).build()` + `Executors.newSingleThreadExecutor`) berjalan
  di main thread sebelum frame pertama.
- **Sesudah:** `onCreate` hanya memanggil `setContent`. Di dalam komposisi, sebuah
  `LaunchedEffect(Unit)` menunggu satu frame lewat `withFrameNanos { }`, lalu
  memanggil `context.startService(Intent(context, PlaybackService::class.java))`.
- **Kenapa aman (tidak ubah perilaku):**
  - Penundaan hanya ~1 frame; tidak ada yang bisa mengetuk putar sebelum UI tergambar.
  - Service tetap *started service* (bukan hanya bound) — jaminan "playback lanjut
    saat activity dihancurkan" tidak berubah, hanya waktunya bergeser satu frame.
  - Bila pengguna mengetuk lagu sebelum service sempat di-start, `getEngine` sudah
    memasang `onPlaybackStarted` yang me-start service sendiri
    (`PlaybackService.kt`, `getEngine`) — tidak ada jalur putar yang kehilangan service.
  - Bila activity dihancurkan sebelum frame pertama (effect dibatalkan), service
    tidak di-start — benar, karena tidak ada playback yang diminta.
- **Batas perubahan ini:** `getEngine()` sendiri masih dipanggil di komposisi pertama
  (butir 4 di §1.2) — ExoPlayer tetap dibangun sebelum frame pertama. Yang keluar
  dari jalur TTID hanyalah `PlaybackService.onCreate` di atas engine yang sudah
  di-cache (MediaSession build + executor). Lihat §3.2.

### 2.2 `MediaController.buildAsync()` ditunda sampai lagu pertama dibuka

- **Sebelum:** `controllerFuture = remember { MediaController.Builder(...).buildAsync() }`
  di setiap komposisi pertama — IPC bind ke service yang baru dibuat, padahal
  controller hanya dipakai MiniPlayer.
- **Sesudah:** `remember(needsController)` dengan `needsController = nowPlaying.songId
  != null`; future hanya dibuat bila ada lagu dibuka, dan `LaunchedEffect` /
  `DisposableEffect` menangani future `null` (return lebih awal / `releaseFuture`
  bersyarat). Saat lagu pertama dibuka, `needsController` jadi true, future dibuat,
  dan controller terhubung seperti sebelumnya.
- **Kenapa aman:** MiniPlayer hanya tampil bila `songId != null`, dan jalur fallback
  "controller null → pakai repository bersama" sudah ada di kode sebelumnya (tombol
  putar/jeda MiniPlayer). `songId` tidak pernah kembali null setelah dibuka, jadi
  controller yang sudah dibangun tidak pernah dibongkar oleh gating ini.

### 2.3 Coil / layar Home: TIDAK diubah (sudah lazy)

- `AsyncImage` di `HomeScreen.kt:213` hanya di-compose untuk kartu yang terlihat
  (di dalam `LazyRow` → `LazyColumn`); pemuatan + decode Coil berjalan di thread
  background; ukuran decode mengikuti `Modifier.size(120.dp)`; URL sudah varian
  kecil (`smallThumbnail()`, w60/w120).
- Tidak ada preload, tidak ada `ImageLoader`/`SingletonImageLoader` kustom, tidak ada
  `ImageRequest` eksplisit yang perlu ditambahkan — Coil 3 sudah men-downsample ke
  ukuran layout. Menambahkan konfigurasi Coil (mis. batas memory cache, `RGB_565`)
  adalah tuning RAM, bukan pemindahan kerja blocking — dan tanpa angka ukur, itu
  tebakan. Dicatat sebagai kerja tersisa §3.5, bukan dilakukan di sini.

### 2.4 `MusicTodayApp.kt`: TIDAK ada perubahan kode, hanya komentar

- `onCreate` tetap sinkron (lihat §3.1). Satu komentar ditambahkan di `onCreate`
  yang mendokumentasikan biaya `newWithCache` dan alasan ia tidak dipindah —
  supaya worker berikutnya tidak "memperbaiki" ini dengan lazy yang merusak
  invarian satu-core F1/F4.

---

## 3. Kerja blocking yang TERSISA + kenapa belum dikerjakan

| # | Kerja blocking tersisa | Lokasi | Kenapa belum dikerjakan di pass ini |
|---|---|---|---|
| 1 | `MusicToday.newWithCache()` di main thread (JNA `.so` load ganda + reqwest + FileCache) | `MusicTodayApp.kt:87` | Butuh kontrak "core belum siap": `musicRepository`/`audioSource` dibaca **sinkron** oleh MainActivity/NavGraph di komposisi pertama, dan `lateinit` yang belum terisi akan crash. Lebih parah: `PlaybackService.getEngine` punya fallback `RustAudioSource()` bila `app.audioSource` belum siap — init latar yang lambat bisa membuat instance `MusicToday` **kedua**, melanggar invarian satu-core F1/F4 (satu pool reqwest, satu flag fallback). Perbaikan yang benar: core di-init di thread IO + repository diekspos sebagai `StateFlow`/Deferred + NavGraph/ViewModel menunggu kesiapan — itu menyentuh `NavGraph.kt` + ViewModel, di luar file worker ini. Opsi murah yang **ditolak**: `by lazy` — hanya memindahkan blokir yang sama ke komposisi pertama, tanpa keuntungan, plus risiko crash di atas. |
| 2 | `PlaybackService.getEngine()` (ExoPlayer build) di komposisi pertama | `MainActivity.kt` (`remember`) + `NavGraph.kt` (parameter non-null) | `MusicTodayNavGraph` menerima `playerRepository: PlayerRepository` non-null dan hanya memakainya di rute player — tapi MainActivity harus memasok instance sebelum `NavHost` di-compose. Menunda engine butuh mengubah tanda tangan NavGraph (mis. `() -> PlayerRepository` atau nullable + guard di rute player) — `NavGraph.kt` bukan file worker ini. Risiko yang harus diukur bila nanti dilakukan: tap pertama → putar bisa jadi lebih lambat (engine dibangun saat itu juga) — ukur tap→putar sebelum/sesudah. |
| 3 | TTFD = request paling lambat dari `home()` + `explore()` + `charts()` | `HomeViewModel.kt:74-76,93-99` | Perlu `HomeViewModel` diubah (P0-4 rencana P4): emit `Success` setelah `home()` saja, `explore`/`charts` menyusul sebagai update state. Itu perubahan perilaku UI (section muncul bertahap) + file ViewModel — bukan milik worker ini; perlu persetujuan UX/koordinator. |
| 4 | Tidak ada SplashScreen API + tidak ada `reportFullyDrawn()` | `themes.xml`, `AndroidManifest.xml`, `HomeScreen`/`NavGraph` | SplashScreen butuh `themes.xml` + manifest (bukan file worker ini); `reportFullyDrawn()` butuh sinyal "Home Success pertama tampil" dari `HomeScreen`/`HomeViewModel` (bukan file worker ini). Keduanya tidak mempercepat TTFD, tapi membuat TTID terasa instan dan memberi sinyal `Fully drawn` resmi untuk pengukuran — kerjakan sebelum batch ukur resmi (P0-3 rencana P4). |
| 5 | Coil tanpa `ImageLoader` kustom (memory cache default) + ExoPlayer tanpa `LoadControl` kustom + `.so` belum di-strip + R8 mati | `MusicTodayApp.kt` (Coil), `PlaybackService.kt` (LoadControl — bukan file ini), `app/build.gradle.kts` + `core/Cargo.toml` (bukan file ini) | Ini tuning RAM/ukuran, bukan kerja blocking startup. Rencana P5 §7 sudah mengurutkannya (Coil cap → LoadControl → JSON → Room → `.so`); masing-masing butuh angka `dumpsys meminfo` dulu (P5 §6) sebelum diputuskan. Catatan: worker lain di gelombang yang sama sedang mengubah `build.gradle.kts`/`proguard-rules.pro`/`Cargo.toml` — kemungkinan P1-1/P1-2 rencana P4 sedang dikerjakan di sana; jangan duplikasi. |
| 6 | `.so` dimuat dua ABI di APK (arm64 + armeabi-v7a) | `app/build.gradle.kts` (bukan file ini) | Keputusan produk (single-ABI vs split) + file build — bukan milik worker ini. Dampaknya ke cold start (page-in + relokasi) hanya bisa dibuktikan setelah APK ada. |

---

## 4. Dampak RAM dari perubahan ini

- **Tidak ada pengurangan RAM tunak yang diklaim.** Kedua penundaan (§2.1, §2.2)
  hanya **menggeser kapan** memori dialokasikan (MediaSession + executor resolve
  dan IPC controller pindah ke setelah frame pertama / setelah lagu dibuka), bukan
  menghilangkan alokasi itu. Setelah lagu diputar, jejak RAM sama seperti sebelumnya.
- **Tidak ada alokasi baru** yang ditambahkan: `LaunchedEffect` + `withFrameNanos`
  dan `remember(needsController)` tidak menambah objek berat; tidak ada thread,
  cache, atau buffer baru.
- **Puncak RAM saat cold start** secara teori sedikit lebih rendah pada momen frame
  pertama (service + controller belum ada), tapi tanpa `dumpsys meminfo` ini hanya
  penalaran — lihat §5.

---

## 5. Tabel JUJUR: diukur vs diperkirakan + rencana pengukuran

### 5.1 Status pengukuran

| Metrik | Target Task 6 | Status |
|---|---|---|
| Cold start (TTFD median, skenario A cache hangat) | < 2.000 ms (p90 < 2.500 ms) | **BELUM DIUKUR** — tidak ada APK, tidak ada perangkat/emulator di VM ini, Gradle tidak dijalankan |
| TTID (`TotalTime` `am start -W` / `Displayed`) | < 1.000 ms (anggaran internal P4) | **BELUM DIUKUR** — sama seperti di atas |
| RAM PSS TOTAL saat memutar | < 100 MB | **BELUM DIUKUR** — sama seperti di atas |
| Dampak perubahan §2.1 + §2.2 terhadap TTID/TTFD | — | **DIPERKIRAKAN SAJA, bukan diukur** (lihat §5.2) |
| Kompilasi perubahan ini (Kotlin) | harus lolos | **BELUM DIVERIFIKASI** — Gradle dilarang di VM ini; verifikasi menunggu CI / Gradle lolos / APK pertama |

**Tidak ada angka di dokumen ini yang boleh dikutip sebagai hasil ukur.** Bila ada
yang mengutip dokumen ini sebagai bukti "< 2 detik" atau "< 100 MB", kutipan itu
salah.

### 5.2 Yang diperkirakan (hipotesis berbasis kode — wajib dibuktikan angka)

| Perubahan | Perkiraan arah dampak | Keyakinan | Cara membuktikan / menggagalkan |
|---|---|---|---|
| §2.1 startService setelah frame pertama | TTID turun sebesar biaya `PlaybackService.onCreate` (MediaSession build + executor). Besarnya **tidak diketahui** — belum pernah diukur; di HP kentang bisa puluhan–ratusan ms, bisa juga kecil. | Rendah (arah benar, besar tidak tahu) | Bandingkan batch ukur A/B (§5.3) sebelum vs sesudah commit ini: `TotalTime` + `Displayed` |
| §2.2 MediaController ditunda | TTID turun sebesar biaya `buildAsync` + IPC bind pertama. Kemungkinan kecil (async), tapi menghilangkan satu bind dari jalur start. | Rendah | Sama; bila tidak ada delta, revert dipertimbangkan |
| §2.1 + §2.2 gabungan | TTFD **tidak** berubah signifikan — TTFD ditentukan jaringan/cache Home (§1.2 butir 7), bukan service/controller | Sedang | TTFD skenario A sebelum vs sesudah; bila TTFD ikut turun banyak, penyebabnya bukan perubahan ini — cari penyebab lain |
| RAM puncak saat frame pertama | Sedikit lebih rendah (service + controller belum dialokasikan) | Rendah | `dumpsys meminfo` sesaat setelah TTID, sebelum vs sesudah |

### 5.3 Rencana pengukuran (eksekusi setelah APK pertama ada)

Ikuti **rencana P4** (`docs/analysis/PERF-COLDSTART-PLAN.md` §3) dan **rencana P5**
(`docs/analysis/PERF-RAM-PLAN.md` §4) — jangan buat rencana baru. Tambahan khusus
untuk memverifikasi pass ini:

1. **Baseline vs sesudah, APK yang sama konfigurasinya.** Ukur dulu HEAD `0d622ae`
   (sebelum commit ini) lalu HEAD sesudah commit ini, masing-masing skenario A
   (cache hangat, `force-stop` saja — **jangan** `pm clear` untuk skenario A),
   10 ulangan, buang ulangan pertama, laporkan median + p90 `TotalTime`, TTID
   logcat, dan TTFD (setelah `reportFullyDrawn()` ada, §3.4 — sampai saat itu pakai
   stempel log sementara P4 §4.3).
2. **Ukur tap→putar pertama.** Karena §2.1 menunda service, ukur waktu dari tap
   lagu pertama di Beranda sampai audio berbunyi, sebelum vs sesudah. Bila tap
   pertama menjadi lebih lambat secara signifikan, penundaan ini merugikan UX
   nyata demi TTID — laporkan ke koordinator, jangan sembunyikan.
3. **Ukur PSS di dua titik:** (a) sesaat setelah Beranda tampil (S0 rencana P5),
   (b) saat memutar (S2-A, angka gate). Perubahan ini tidak diharapkan mengubah
   (b) — bila (b) berubah, cari penyebab lain.
4. **Perangkat:** HP fisik RAM 2–3 GB (gate resmi); emulator arm64 RAM 2 GB hanya
   untuk regresi relatif. Catat model/API/RAM, SHA-256 APK, hasil
   `scripts/measure-apk.sh`, jaringan, dan baterai di setiap batch (P4 §3.4).
5. **Keputusan revert:** bila batch ukur menunjukkan TTID/TTFD tidak membaik
   (delta dalam noise antar-ulangan) **dan** tap→putar memburuk, revert §2.1
   (kembalikan `startService` ke `onCreate`) — perubahan tanpa bukti angka tidak
   dipertahankan. Bila §2.2 tidak menunjukkan delta, biarkan (biayanya nol,
   kodenya lebih jujur tentang kapan controller dibutuhkan) kecuali ada regresi.

### 5.4 Hal yang perlu diukur untuk kerja tersisa (§3)

- **Butir §3.1 (core init):** stempel `SystemClock.elapsedRealtime()` di sekitar
  `createSharedCore()` di `Application.onCreate` (log sementara, hapus sebelum
  rilis) atau Perfetto — pisahkan waktu load `.so` vs `newWithCache`. Bila
  < 100 ms di HP 2 GB, **jangan** kerjakan async-init (P0-2 rencana P4) —
  kompleksitas tidak sebanding.
- **Butir §3.2 (engine):** stempel di sekitar `getEngine()` di komposisi pertama
  vs `PlaybackService.onCreate` — putuskan porsi masing-masing sebelum mengubah
  NavGraph.
- **Butir §3.3 (Home 3 request):** durasi `home()` vs `explore()` vs `charts()`
  per ulangan (log sementara di `HomeViewModel`/repository) — bila satu endpoint
  konsisten paling lambat, itu bukti P0-4.

---

## 6. File yang diubah worker ini

| File | Perubahan |
|---|---|
| `app/src/main/java/com/musictoday/MainActivity.kt` | §2.1 (startService setelah frame pertama) + §2.2 (MediaController ditunda sampai lagu dibuka) + komentar |
| `app/src/main/java/com/musictoday/MusicTodayApp.kt` | Hanya komentar di `onCreate` (§2.4); **tidak ada** perubahan kode |
| `docs/analysis/COLDSTART-RAM.md` | File ini (baru) |
| Tidak disentuh | `player/` (milik worker PlaybackService), ViewModel lain, `core/`, `app/build.gradle.kts`, `LEDGER.md`, `docs/GRADLE-GATE-LOG.md`, `.github/`, keystore/secret. `HomeScreen.kt` dibaca, tidak diubah. |

## 7. Verifikasi yang dilakukan worker ini (tanpa Gradle, tanpa perangkat)

- [x] Baca `MusicTodayApp.kt`, `MainActivity.kt`, `HomeScreen.kt`, `NavGraph.kt`,
      `HomeViewModel.kt` (bagian `load()`), `MusicRepository.kt` (dispatcher),
      `PlaybackService.kt` (`onCreate`/`getEngine`), `PERF-COLDSTART-PLAN.md`,
      `PERF-RAM-PLAN.md` dari disk sebelum mengedit.
- [x] `git status`/`git diff` sebelum edit: file milik worker ini bersih di HEAD
      `0d622ae` (hanya `docs/GRADLE-GATE-LOG.md` yang sudah diubah worker lain —
      tidak disentuh).
- [x] Grep: tidak ada `reportFullyDrawn`/`installSplashScreen`; tidak ada network
      sinkron di startup (semua repository call `Dispatchers.IO`); tidak ada
      `WorkManager.getInstance()`/`MusicDatabase.getInstance()` di jalur start;
      Coil hanya `AsyncImage` default (8 call-site, tanpa `ImageLoader` kustom).
- [x] `git diff` setelah edit diperiksa: hanya perubahan §2.1/§2.2 + komentar.
- [ ] Kompilasi Kotlin — **TIDAK DAPAT DILAKUKAN** (Gradle dilarang/rusak di VM ini).
- [ ] Pengukuran cold start / RAM — **TIDAK DAPAT DILAKUKAN** (tidak ada perangkat/emulator).

---

## 8. Pass "optimasi gila" — penilaian ulang tiap item tertunda (2026-12-22)

- **Tanggal:** 2026-12-22 WIB
- **Agen:** worker COLDSTART-RAM, tim "optimasi gila"
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`,
  HEAD `e96cdd5`, tree bersih untuk file milik worker ini (saat kerja ini
  dimulai, `app/build.gradle.kts` sudah diubah worker R8/JNA/DEX dan ada
  direktori untracked `target-strip/` — keduanya BUKAN milik worker ini dan
  tidak disentuh).
- **Prinsip pass ini:** implementasikan HANYA yang aman + beralasan kuat.
  Yang berisiko didokumentasikan kenapa ditunda — tidak dipaksakan.
  Tidak ada perubahan perilaku pemutaran, antrean, atau fallback (ytapi
  tetap jalur utama, base URL `https://yt.apime.cyou`). Hilt, TLS pinning
  S-01, keystore, dan API tidak disentuh. `app/build.gradle.kts` tidak
  disentuh. Perbaikan NavGraph `val onBack: () -> Unit` (commit `2d4b447`)
  tidak dirusak — NavGraph tidak diubah sama sekali di pass ini.
- **Dokumen ini diperbarui di tempat** (bukan file `COLDSTART-RAM-GILA.md`
  baru) — satu dokumen hidup, tidak ada duplikasi isi.

### 8.1 Tabel keputusan per item §3

| # | Item tertunda §3 | Keputusan pass ini | Ringkasnya |
|---|---|---|---|
| 1 | `newWithCache()` sinkron di main thread | **DITUNDA** (init async) — **DIKERJAKAN** stempel waktu | Kontrak "core belum siap" belum ada; stempel ukur dulu, putuskan dari angka |
| 2 | `getEngine()` (ExoPlayer build) di komposisi pertama | **DITUNDA** (lazy/NavGraph) — **DIKERJAKAN** stempel waktu | Menyentuh 3 call-site + tanda tangan NavGraph; tap→putar bisa melambat; ukur dulu |
| 3 | TTFD = request paling lambat `home()` + `explore()` + `charts()` | **DITUNDA** | Perubahan perilaku UI + file `HomeViewModel` bukan milik worker ini; perlu persetujuan UX/koordinator |
| 4 | SplashScreen + `reportFullyDrawn()` | **`reportFullyDrawn()` DIKERJAKAN**; `installSplashScreen()` **DITUNDA** | Sinyal ukur aman dan aditif; SplashScreen butuh dep baru di `build.gradle.kts` (milik worker lain) + tampilan tak bisa diverifikasi tanpa perangkat |
| 5 | Coil cap / LoadControl / `.so` strip / R8 | **DITUNDA** | Tuning tanpa angka = tebakan; LoadControl + build file milik worker lain |
| 6 | `.so` dua ABI di APK | **DITUNDA** | Keputusan produk + build file, bukan milik worker ini |

### 8.2 Yang dikerjakan

#### 8.2.1 `reportFullyDrawn()` saat Home pertama tampil — `HomeScreen.kt`

- `LaunchedEffect(uiState)` di `HomeScreen`: saat `uiState` pertama kali
  keluar dari `Loading` (jadi `Success` / `Empty` / `Error` — konten
  pertama yang dilihat pengguna), tunggu satu frame lewat
  `withFrameNanos { }` lalu panggil
  `(context as? Activity)?.reportFullyDrawn()`, sekali saja per proses
  (guard `remember { mutableStateOf(false) }`). Tanpa tunggu frame,
  `LaunchedEffect` jalan setelah rekomposisi commit tapi sebelum frame
  berisi konten itu digambar — sinyal mendahului gambar sampai satu
  frame (D4, gelombang 50 agent, 2026-12-22). Thumbnail sengaja tidak
  ditunggu (placeholder sudah tampil; menunggu gambar jaringan membuat
  TTFD tak terbatas jaringan).
- **Kenapa aman:** `reportFullyDrawn()` adalah API framework murni sinyal
  pengukuran — tidak mengubah tampilan, navigasi, atau perilaku apa pun.
  Tidak ada dependensi baru, tidak ada perubahan tema/manifest, tidak ada
  perubahan NavGraph. `HomeScreen` tidak diubah selain efek ini + import.
- **Kenapa `Success`/`Empty`/`Error` semua dihitung:** ketiganya adalah
  konten pertama yang dilihat pengguna; TTFD dalam kasus error adalah
  waktu-sampai-UI-error, dan itu ukuran yang jujur.
- **Batasnya:** bila Home tidak pernah keluar dari `Loading` (jaringan
  menggantung) atau pengguna pergi dari Home sebelum load selesai, sinyal
  tidak dikirim — pengukuran TTID tetap tersedia lewat `Displayed` frame
  pertama, jadi tidak ada yang hilang.
- **Gunanya:** logcat mencatat `Fully drawn ... in ...ms` — sinyal resmi
  untuk batch ukur §5.3 (sebelumnya §3.4 mencatat sinyal ini belum ada).

#### 8.2.2 Stempel waktu `Log.d("ColdStart", ...)` — `MusicTodayApp.kt` + `MainActivity.kt`

- `MusicTodayApp.onCreate`: `SystemClock.elapsedRealtime()` di sekitar
  `createSharedCore()` (JNA `.so` load + reqwest + FileCache).
- `MainActivity` komposisi pertama: stempel di sekitar
  `PlaybackService.getEngine(context)` di dalam `remember { }`.
- **Kenapa aman:** murni logging, nol perubahan perilaku, nol alokasi
  berat, nol thread baru. Komentar di kode menandainya SEMENTARA.
- **Kenapa dikerjakan (bukan sekadar "nice to have"):** §5.4 sudah
  merencanakan stempel ini sebagai prasyarat keputusan butir 1 dan 2 —
  tanpa angka, async-init dan lazy-engine adalah tebakan. Stempel ini
  yang membuat batch ukur §5.3 bisa memisahkan porsi core vs engine.
- **Yang harus dilakukan nanti:** hapus kedua `Log.d` ini sebelum rilis
  (ditandai "Hapus sebelum rilis" di komentar kode).

### 8.3 Yang ditunda + kenapa (detail)

#### Butir 1 — init core async: DITUNDA

- Alasan §3.1 tetap berlaku penuh: `musicRepository`/`audioSource`
  adalah `lateinit` yang dibaca **sinkron** oleh MainActivity/NavGraph di
  komposisi pertama; init latar tanpa kontrak "core belum siap" akan
  crash, dan fallback `RustAudioSource()` di `getEngine` bisa membuat
  instance `MusicToday` **kedua** bila `audioSource` belum siap —
  melanggar invarian satu-core F1/F4.
- Alasan tambahan yang ditemukan di pass ini: `MusicToday.newWithCache`
  adalah **satu** panggilan UniFFI — load `.so`, `YtapiClient::new()`,
  dan `FileCache::new()` tidak bisa dipecah dari sisi Kotlin tanpa
  mengubah Rust core (wilayah worker lain). Opsi murah `by lazy` tetap
  ditolak: hanya memindahkan blokir yang sama ke komposisi pertama.
- **Kriteria lanjut (dari §5.4, ditegaskan di sini):** kerjakan async-init
  HANYA bila stempel §8.2.2 menunjukkan `createSharedCore` ≥ 100 ms di HP
  2 GB. Bila < 100 ms, kompleksitas tidak sebanding — tutup item ini.

#### Butir 2 — engine lazy / NavGraph `() -> PlayerRepository`: DITUNDA

- Lebih besar dari yang tampak di §3.2: `playerRepository` tidak hanya
  dipakai NavGraph (rute player) — MainActivity sendiri memakainya di
  **tiga** tempat: `controllerListener` (`playerRepository.currentSongId`
  saat `STATE_ENDED`), fallback MiniPlayer (`pause()`/`play()`), dan
  parameter NavGraph. Supplier lazy harus di-threading ke ketiganya,
  bukan satu tanda tangan.
- `ExoPlayer.Builder.build()` harus dipanggil di thread yang punya
  Looper (praktisnya main thread); memindahkannya ke thread background
  butuh `HandlerThread` khusus + verifikasi — bukan pemindahan sebaris.
- Risiko UX nyata: tap lagu pertama → putar bisa **lebih lambat** karena
  engine dibangun saat itu juga. Tanpa angka baseline tap→putar (§5.3
  butir 2), perubahan ini tidak bisa dinilai — stempel §8.2.2 adalah
  langkah pertama, bukan pengganti ukur tap→putar.
- Tugas ini juga melarang perubahan struktur navigasi besar-besaran dan
  perbaikan `onBack` NavGraph baru saja mendarat — mengubah tanda tangan
  `MusicTodayNavGraph` sekarang menambah risiko regresi CI tanpa bukti
  angka yang membenarkannya.

#### Butir 3 — Home progresif (emit `Success` setelah `home()` saja): DITUNDA

- Ini perubahan **perilaku UI** (section muncul bertahap, bukan
  sekaligus) + menyentuh `HomeViewModel.kt` — file di luar cakupan
  worker ini. Perlu persetujuan UX/koordinator, bukan keputusan worker
  optimasi. Dicatat tetap sebagai P0-4 rencana P4.

#### Butir 4 (bagian SplashScreen) — `installSplashScreen()`: DITUNDA

- Butuh dependensi `androidx.core:core-splashscreen` yang **belum ada**
  (grep: tidak ada di `app/build.gradle.kts`) — menambahkannya berarti
  mengedit build file milik worker R8/JNA/DEX, yang dilarang tugas ini
  kecuali benar-benar perlu.
- Manfaatnya terbatas tanpa perangkat: di Android 12+ sistem sudah
  menampilkan splash otomatis dari tema launcher, jadi
  `installSplashScreen()` terutama memberi kontrol dismissal +
  back-compat — bukan percepatan. Dan tanpa perangkat, tampilan splash
  (ikon/latar) **tidak bisa diverifikasi**; splash yang salah akan
  langsung terlihat pengguna di setiap cold start.
- Yang dikerjakan sebagai gantinya (§8.2.1) memberi sinyal ukur yang
  sama pentingnya tanpa risiko itu. Resep lengkap untuk yang
  mengerjakan nanti ada di §8.4.

#### Butir 5 — Coil cap / LoadControl / `.so` strip / R8: DITUNDA

- Tuning tanpa angka adalah tebakan (alasan §2.3 tetap berlaku):
  belum ada `dumpsys meminfo` baseline, jadi batas memory cache Coil
  atau `LoadControl` kustom tidak bisa dipilih berbasis bukti.
- Pembagian kerja: `LoadControl` ada di `PlaybackService.kt` (milik
  worker PlaybackService); `.so` strip + R8 ada di `app/build.gradle.kts`
  / `core/Cargo.toml` (milik worker lain di gelombang yang sama).
- Tidak ada satu pun dari butir ini yang memindahkan kerja blocking
  dari main thread — semuanya tuning RAM/ukuran, bukan cold start.

#### Butir 6 — `.so` dua ABI: DITUNDA

- Keputusan produk (single-ABI vs split ABI) + file build — bukan milik
  worker ini. Dampak ke cold start (page-in + relokasi) hanya bisa
  dibuktikan setelah APK ada.

### 8.4 Resep yang ditinggalkan untuk kerja tersisa (bukan dikerjakan di sini)

- **`installSplashScreen()`:** tambah
  `implementation("androidx.core:core-splashscreen:1.0.1")` di
  `app/build.gradle.kts` (milik worker R8 — koordinasikan), panggil
  `installSplashScreen()` di `MainActivity.onCreate` sebelum
  `setContent`, opsional tema splash di `themes.xml`. Catatan: tema saat
  ini `android:Theme.Material.Light.NoActionBar` (platform, bukan
  Material3) — periksa tampilan splash di perangkat sebelum rilis.
- **Async-init core:** core di-init di thread IO + repository diekspos
  sebagai `StateFlow`/Deferred + NavGraph/ViewModel menunggu kesiapan;
  hapus/ubah fallback `RustAudioSource()` kedua di `getEngine` supaya
  tidak melanggar F1/F4. Kerjakan hanya bila stempel §8.2.2 ≥ 100 ms
  di HP 2 GB.
- **Lazy engine:** ubah `MusicTodayNavGraph` menerima
  `() -> PlayerRepository` (atau nullable + guard rute player);
  MainActivity: `controllerListener` + fallback MiniPlayer memakai
  supplier yang sama; ukur tap→putar sebelum/sesudah.
- **Home progresif:** emit `Success` setelah `home()` saja;
  `explore`/`charts` menyusul sebagai update state — butuh persetujuan
  UX (P0-4 rencana P4).
- **Coil cap:** `SingletonImageLoader.Factory` di `MusicTodayApp`
  dengan batas memory cache — hanya setelah baseline `dumpsys meminfo`.

### 8.5 Apa yang masih butuh perangkat (jujur)

- **Semua angka masih BELUM TERUKUR:** cold start, TTID, TTFD, RAM
  — tidak ada perangkat/emulator di VM ini, dan Gradle lokal rusak.
  Tidak ada angka di §8 ini yang boleh dikutip sebagai hasil ukur.
- Yang disiapkan pass ini justru **alat ukurnya**: stempel
  `Log.d("ColdStart", ...)` (§8.2.2) + `reportFullyDrawn()` (§8.2.1)
  — batch ukur §5.3 sekarang bisa membaca `TotalTime`/`Displayed`,
  `Fully drawn ... in ...ms`, dan porsi core vs engine dari satu
  logcat yang sama.
- **Kompilasi Kotlin BELUM TERVERIFIKASI** (Gradle dilarang/rusak di VM
  ini; CI adalah ground truth). Perubahan pass ini kecil (3 file,
  ~50 baris tambahan, tanpa API baru kecuali `Activity.reportFullyDrawn`
  framework + `SystemClock`), tapi tetap menunggu CI.

### 8.6 File yang diubah pass "optimasi gila" ini

| File | Perubahan |
|---|---|
| `app/src/main/java/com/musictoday/ui/home/HomeScreen.kt` | §8.2.1 `reportFullyDrawn()` sekali saat Home pertama keluar dari Loading + import |
| `app/src/main/java/com/musictoday/MusicTodayApp.kt` | §8.2.2 stempel waktu `createSharedCore()` (Log.d sementara) + import `SystemClock` |
| `app/src/main/java/com/musictoday/MainActivity.kt` | §8.2.2 stempel waktu `getEngine()` di komposisi pertama (Log.d sementara) + import `SystemClock` |
| `docs/analysis/COLDSTART-RAM.md` | File ini (§8; diperbarui di tempat, bukan dokumen kedua) |
| Tidak disentuh | `NavGraph.kt` (perbaikan `onBack` utuh), `PlaybackService.kt`, `HomeViewModel.kt`, `app/build.gradle.kts`, `LEDGER.md`, `themes.xml`, `AndroidManifest.xml`, `core/` |

### 8.7 Verifikasi yang dilakukan worker ini (tanpa Gradle, tanpa perangkat)

- [x] Baca ulang `MusicTodayApp.kt`, `MainActivity.kt`, `HomeScreen.kt`,
      `NavGraph.kt`, `PlaybackService.kt` (`getEngine`), `themes.xml`,
      `AndroidManifest.xml` dari disk sebelum mengedit; grep memastikan
      tidak ada `reportFullyDrawn`/`installSplashScreen`/`core-splashscreen`
      sebelumnya.
- [x] `git status` sebelum edit: file milik worker ini bersih di HEAD
      `e96cdd5` (`app/build.gradle.kts` + `target-strip/` milik worker
      lain — tidak disentuh).
- [x] `git diff` setelah edit diperiksa: hanya §8.2.1 + §8.2.2 + komentar
      di 3 file Kotlin + §8 dokumen ini.
- [ ] Kompilasi Kotlin — **TIDAK DAPAT DILAKUKAN** (Gradle dilarang/rusak di VM ini).
- [ ] Pengukuran cold start / RAM — **TIDAK DAPAT DILAKUKAN** (tidak ada perangkat/emulator).

### 8.8 D2 lazy-init `downloadUrlProvider` — gelombang 50 agent (2026-12-22)

- **Yang ditunda:** konstruksi `downloadUrlProvider` di `MusicTodayApp.onCreate`
  → dibangun malas saat pertama dibaca (getter + `buildDownloadUrlProvider()`,
  disinkronkan; setter seam tes dipertahankan).
- **Justifikasi:** satu-satunya pembaca adalah `workManagerConfiguration`,
  yang baru dievaluasi saat WorkManager pertama diinisialisasi (dari
  `DownloadWorker.enqueue` — pengguna menekan unduh, jauh setelah start).
  Getter membangun dari `sharedCore` yang sudah final di `onCreate`;
  bila core gagal, dibangun `UnavailableDownloadUrlProvider` (melempar
  `IllegalStateException` seperti sebelumnya, ditangkap `DownloadWorker.doWork`).
  Tidak ada jalur baca sebelum `onCreate` selesai (auto-init WorkManager
  dimatikan di manifest).
- **Jujur soal dampak:** konstruktor `RustDownloadUrlProvider` trivial
  (hanya menyimpan referensi core) — waktu yang dipindah dari `onCreate`
  praktis **nol**; nilainya struktural (`onCreate` kini hanya berisi yang
  dibutuhkan frame pertama / pemutaran pertama). Jangan klaim angka cold
  start dari perubahan ini.
- **Yang sengaja TIDAK ditunda (diperiksa ulang):** `createSharedCore()`
  (butir §3.1 — tetap sinkron, kontrak "core belum siap" belum ada),
  `musicRepository` + `audioSource` (dibaca sinkron MainActivity di
  komposisi pertama; menunda hanya memindahkan blokir + berisiko lateinit
  crash / instance `MusicToday` kedua dari fallback `getEngine`, F1/F4),
  `PlaybackService.audioSourceFactory` (satu assignment), Room/WorkManager
  (sudah lazy sejak dulu). `getEngine()` di komposisi pertama (butir §3.2)
  tetap tersisa — butuh ubah tanda tangan NavGraph, di luar file worker ini.
- **Kompilasi:** belum terverifikasi — Gradle rusak di VM ini; CI run #15
  sedang jalan dan TIDAK disentuh. Tes yang membaca `app.downloadUrlProvider`
  (`SharedCoreWiringTest`, `CoreUnavailableTest`) tidak diubah: keduanya
  membaca setelah `onCreate`, jadi getter malas memenuhi mereka identik.
