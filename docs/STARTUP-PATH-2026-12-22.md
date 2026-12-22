# Peta Jalur Startup (Critical Path) — Analisis Saja

- **Tanggal:** 2026-12-22 WIB
- **Agen:** worker D1 (paket cold start + performa), gelombang 50 agent rebuild MusicToday
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD saat analisis:** `2024444` (HEAD lokal sudah bergerak dari `eb97e89` yang
  tertulis di tugas — agen lain di gelombang yang sama sedang komit; file-file yang
  dibaca di sini diverifikasi dari disk pada saat analisis, bukan dari HEAD tugas)
- **Sifat dokumen:** **ANALISIS SAJA.** Tidak ada satu baris kode produksi pun yang
  diubah worker ini. Semua biaya di bawah ini adalah **perkiraan berbasis pembacaan
  kode** (blocking vs I/O vs bisa-ditunda), **BUKAN hasil ukur** — tidak ada
  perangkat/emulator di VM ini dan Gradle rusak di VM ini, jadi tidak ada satu pun
  angka milidetik di dokumen ini yang terukur. Dokumen pendahulu:
  `docs/analysis/COLDSTART-RAM.md` (§1–§8, sudah melaksanakan penundaan
  `startService` + `MediaController` dan memasang stempel `Log.d("ColdStart", …)` +
  `reportFullyDrawn()`). Dokumen ini **melengkapi**, bukan menggantikan, dokumen itu:
  ia memetakan jalur sampai **frame pertama + lagu pertama**, menelusuri sampai ke
  dalam Rust core (`bridge.rs` / `api.rs` / `local.rs` / `cache.rs`), dan mengurutkan
  semua init di jalur kritis dari yang paling mahal.
- **Target (Task 6):** cold start < 2 detik, RAM < 100 MB di HP RAM 2–3 GB —
  **keduanya BELUM TERUKUR di perangkat** (status sama seperti PERF-BUDGET.md).

---

## 1. Peta ujung-ke-ujung (proses dibuat → lagu pertama berbunyi)

```
proses dibuat (zygote fork + load dex + class-load Application)
  → MusicTodayApp.onCreate                                   [MAIN, BLOCKING]
      → createSharedCore()
          → MusicToday.newWithCache(cacheDir)                [FFI, BLOCKING]
              → JNA Native.load (loadIndirect ×2: integrity check + load)
              → dlopen libmusictoday_core.so (arm64 3.780.896 B strip)
              → YtapiClient::new()  (reqwest Client #1 + LocalClient reqwest #2)
              → FileCache::new()    (create_dir_all, I/O disk ringan)
          → fallback MusicToday() bila newWithCache gagal (load .so lagi? TIDAK —
            .so sudah termuat; hanya YtapiClient + FileCache dibangun ulang)
      → RustMusicRepository / RustAudioSource / RustDownloadUrlProvider (trivial)
      → PlaybackService.audioSourceFactory = { audioSource } (trivial)
  → MainActivity.onCreate                                    [MAIN]
      → setContent { MaterialTheme { … } }                   [komposisi pertama]
          → remember { PlaybackService.getEngine(context) }  [MAIN, BLOCKING]
              → ExoPlayer.Builder(appContext).build()
              → PlayerRepository(audioSource, ExoPlayerPlayer, onPlaybackStarted)
          → rememberNavController + NavHost → Home
              → HomeViewModel() → init → load()             [async, TTFD]
                  → async home() + async explore() + async charts()
                    (Dispatchers.IO → FFI reqwest blocking; cache file 1 jam bila hangat)
              → HomeScreen komposisi (Loading → Success/Empty/Error)
                  → reportFullyDrawn() saat pertama keluar dari Loading
                  → AsyncImage Coil (lazy, background, w60/w120)
          → frame pertama digambar (TTID)
      → LaunchedEffect: withFrameNanos {} → startService(PlaybackService)
          → PlaybackService.onCreate (di luar jalur TTID)
              → getEngine() [cache] + Executors.newSingleThreadExecutor
              → MediaSession.Builder.build() (+ SessionCallback)
  → (nanti, saat lagu pertama dibuka)
      → MediaController.Builder.buildAsync() (baru saat nowPlaying.songId != null)
      → PlayerViewModel.load(id) → repository.audio(id) [IO, jaringan]
      → player.playWithStream(id, stream) → ExoPlayer setMediaItem + prepare + play
      → audio pertama berbunyi
```

**Yang TIDAK ada di jalur start** (verifikasi grep + baca kode, bukan asumsi):
- Splash screen API (`installSplashScreen` tidak ada; Android 12+ hanya menampilkan
  splash sistem dari tema launcher — `android:Theme.Material.Light.NoActionBar`).
- `ContentProvider` pihak ketiga: `androidx.startup.InitializationProvider`
  di-`remove` di manifest — WorkManager **tidak** auto-init.
- WorkManager: `workManagerConfiguration` hanya dievaluasi saat `getInstance()`
  pertama (jalur enqueue unduhan, `DownloadWorker.kt:364`) — bukan di start.
- Room (`MusicDatabase.getInstance`): hanya rute Library + `DownloadWorker` —
  bukan di start.
- Network sinkron di main thread: **tidak ada**. Semua panggilan repository
  (`RustMusicRepository`) dibungkus `withContext(Dispatchers.IO)`; FFI reqwest
  blocking jalan di thread IO.
- `BOOT_COMPLETED`, `largeHeap`: tidak ada.

---

## 2. Daftar tiap init di jalur kritis (dengan biaya + sifat)

### 2.1 `Application.onCreate` — `MusicTodayApp.kt`

| # | Init | Thread | Sifat | Perkiraan biaya | Keterangan |
|---|---|---|---|---|---|
| A1 | `MusicToday.newWithCache(cacheDir)` — **keseluruhan** | main | blocking + FFI + I/O disk ringan, **tanpa jaringan** | **PALING MAHAL di TTID** (lihat §3) | Satu panggilan UniFFI; di dalamnya A2–A5. Stempel `Log.d("ColdStart", "createSharedCore: … ms")` sudah ada (COLDSTART-RAM §8.2.2) — baca angkanya di logcat batch ukur sebelum memutuskan async-init. |
| A2 | JNA `Native.load` — `loadIndirect` **dua kali** | main | blocking, mmap + relokasi `.so` | puluhan–ratusan ms di HP kentang (perkiraan) | Binding UniFFI hasil generate (`musictoday_core.kt:805-830`): load pertama sebagai `IntegrityCheckingUniffiLib` (cek integritas), load kedua sebagai `UniffiLib` — tidak bisa sekali karena JNA tidak bisa cast proxy. Komentar UniFFI sendiri: satu `loadIndirect` ~50 ms di Mac M1; di HP kentang ARM + page-in dari flash hampir pasti lebih lambat. `.so` arm64 hasil strip **3.780.896 B** (`.text` ~2,40 MB, terukur `ls` + PERF-BUDGET §2.1); armeabi-v7a 2.413.320 B. Hanya satu ABI yang dimuat per perangkat (split ABI). |
| A3 | `YtapiClient::new()` — reqwest `Client::builder().build()` | main | blocking, CPU (init TLS) + alokasi pool | puluhan ms (perkiraan) | `core/src/api.rs:94-127`: builder + `user_agent` + `https_only` + `timeout(15s)`. Tidak ada I/O jaringan di sini (komentar `bridge.rs`: "No network access happens here"). Biaya utamanya inisialisasi stack TLS (rustls/native-tls) + connection pool — sekali per proses. |
| A4 | `LocalClient::new()` — reqwest `Client` **kedua** | main | blocking, CPU (init TLS) + alokasi pool | puluhan ms (perkiraan) | `core/src/local.rs:120-146`: `YtapiClient::new()` selalu membangun `LocalClient` juga (`local: LocalClient::new()?` di `api.rs`), **meskipun fallback belum dipakai**. Jadi konstruksi core membangun **dua** reqwest client + dua TLS stack — biaya A3 dibayar dua kali. Ini biaya yang paling mudah dipangkas secara teori (lazy `LocalClient`), tapi butuh ubahan Rust core — bukan keputusan worker analisis ini. |
| A5 | `FileCache::new(cacheDir)` | main | I/O disk ringan | < 5 ms bila direktori sudah ada (perkiraan) | `core/src/cache.rs:20-31`: hanya `fs::create_dir_all` (no-op bila sudah ada) + simpan path + cap 10 MB. Tidak ada scan direktori di konstruksi — eviksi hanya terjadi saat `put`. Murah; bukan target optimasi. |
| A6 | `RustMusicRepository(core)` / `RustAudioSource(core)` / `RustDownloadUrlProvider(core)` | main | trivial | ~0 ms | Konstruktor hanya menyimpan referensi `sharedCore`; tidak ada I/O, tidak ada alokasi besar. |
| A7 | `PlaybackService.audioSourceFactory = { audioSource }` | main | trivial | ~0 ms | Satu assignment lambda. |

**Jalur gagal di `onCreate` (mode terdegradasi, perbaikan crash APK v3):**
bila `newWithCache` melempar `Throwable` (termasuk `java.lang.Error` dari JNA/
`.so`), dicoba `MusicToday()` tanpa cache — `.so` sudah termuat bila load
berhasil, jadi percobaan kedua hanya mengulang A3–A4. Bila itu pun gagal,
`sharedCore = null`, repository/audio/download diisi stub `Unavailable*` yang
melempar `IllegalStateException` — aplikasi tetap tampil, semua layar jadi
state Error + tombol coba lagi. **Biaya jalur gagal:** dua kali A3–A4 + dua
kali log; tetap tanpa jaringan.

### 2.2 `MainActivity.onCreate` + komposisi pertama — `MainActivity.kt`

| # | Init | Thread | Sifat | Perkiraan biaya | Keterangan |
|---|---|---|---|---|---|
| B1 | `PlaybackService.getEngine(context)` di `remember` (komposisi pertama) — **keseluruhan** | main | blocking | **PALING MAHAL KEDUA di TTID** (lihat §3) | `PlaybackService.kt: getEngine` — singleton `@Volatile` + `synchronized`; dibangun sekali per proses. Di dalamnya B2–B3. Stempel `Log.d("ColdStart", "getEngine komposisi pertama: … ms")` sudah ada — pisahkan porsi engine vs core dari logcat. |
| B2 | `ExoPlayer.Builder(appContext).build()` | main | blocking, alokasi berat | puluhan ms (perkiraan) | Membangun player lengkap: renderer video/audio, `DefaultLoadControl`, `AudioSink`, `BandwidthMeter`, thread internal ExoPlayer. Harus di thread ber-Looper (praktisnya main thread) — memindahkannya ke background butuh `HandlerThread` + verifikasi, bukan pemindahan sebaris (COLDSTART-RAM §8.3 butir 2). Sekali per proses; `onDestroy` service sengaja TIDAK me-release engine (process-scoped). |
| B3 | `PlayerRepository(audioSource, ExoPlayerPlayer, onPlaybackStarted)` | main | trivial–ringan | < 5 ms (perkiraan) | Konstruktor menyimpan referensi + state awal; tidak ada I/O, tidak ada thread baru di konstruksi (executor sleep timer dibuat malas). |
| B4 | `rememberNavController()` + `NavHost` + `HomeViewModel()` | main | ringan | beberapa ms (perkiraan) | NavGraph + `viewModel { HomeViewModel(repository) }` (`NavGraph.kt:218-220`). `HomeViewModel.init` langsung memanggil `load()` — tapi `load()` hanya me-launch coroutine; **tidak ada** kerja sinkron di sini. |
| B5 | Komposisi `HomeScreen` (state `Loading`) + `Scaffold` + `BottomNavBar` | main | ringan | beberapa ms (perkiraan) | Layout awal kecil: teks + tombol navigasi bawah (tanpa ikon). Tidak ada gambar di state Loading. |

### 2.3 Setelah frame pertama — sengaja ditunda (sudah dikerjakan pass sebelumnya)

| # | Init | Thread | Sifat | Perkiraan biaya | Keterangan |
|---|---|---|---|---|---|
| C1 | `startService(PlaybackService)` → `PlaybackService.onCreate` | main (service) | blocking, **di luar jalur TTID** | puluhan ms (perkiraan) | `LaunchedEffect` + `withFrameNanos {}` — jalan setelah 1 frame. Isinya: `getEngine()` (cache, ~0), `Executors.newSingleThreadExecutor` (thread "playback-resolve"), `MediaSession.Builder(...).setCallback(...).build()` (IPC + notifikasi MediaSession). Bila build MediaSession gagal, service lanjut tanpa sesi (perbaikan crash v3) — playback UI tetap jalan. |
| C2 | `MediaController.Builder.buildAsync()` | main + IPC async | async, **ditunda sampai lagu pertama dibuka** | kecil, async | `remember(needsController)` dengan `needsController = nowPlaying.songId != null`. Tidak ada IPC bind di cold start. |

### 2.4 Jalur data Beranda — penentu TTFD (async, bukan main thread)

| # | Init / kerja | Thread | Sifat | Perkiraan biaya | Keterangan |
|---|---|---|---|---|---|
| D1 | `home()` + `explore()` + `charts()` paralel | IO (3 coroutine `async`) | **jaringan** (atau baca cache file bila hangat) | **PALING MAHAL KESELURUHAN — menentukan TTFD** (lihat §3) | `HomeViewModel.kt: load()` — ketiganya `async` paralel; `Success` baru di-emit setelah **ketiganya** selesai (`homeDeferred.await()` lalu `exploreDeferred.await()` + `chartsDeferred.await()`). Jadi **TTFD = request paling lambat dari ketiganya**, bukan yang tercepat. `home()` menentukan Error/Empty; `explore`/`charts` best-effort (gagal → grup tidak tampil, bukan Error). |
| D2 | Cache file Rust (bila hangat) | IO | I/O disk (baca `*.json`) | beberapa–puluhan ms (perkiraan) | TTL home/explore/charts **1 jam**, search 300 dtk (`api.rs`, ruling M7). Skenario A (cache hangat, `force-stop` saja) praktis tanpa jaringan — TTFD ditentukan baca disk + parse JSON + komposisi. Skenario dingin = jaringan penuh. |
| D3 | Jaringan dingin: `GET /api/music/home|explore|charts` → `https://yt.apime.cyou` | IO | jaringan + TLS + retry | ratusan ms – detik (perkiraan; worst case 30 dtk) | Per-attempt timeout 15 dtk, retry maks 3× untuk 429/5xx (backoff eksponensial dari 500 ms, maks 5 dtk), **deadline total operasi 30 dtk** (F7, `api.rs`). Bila ytapi gagal dengan error layak-fallback (network/403/5xx), dicoba jalur Lokal (Innertube langsung ke `music.youtube.com` / `www.youtube.com`) — menggandakan waktu worst-case. Fallback Lokal untuk audio pernah gagal live (`LOGIN_REQUIRED`) — keterbatasan F2 yang diterima, bukan untuk diperbaiki di sini. |
| D4 | Parse JSON → Record UniFFI → `Section` Compose | IO + main | CPU parse + komposisi | puluhan ms (perkiraan) | Parse `serde_json` di Rust (blocking, di thread IO), lalu pemetaan ke model UI di Kotlin + komposisi `LazyColumn`/`LazyRow`. Hanya item terlihat yang di-compose. |
| D5 | Coil `AsyncImage` cover art | background | jaringan + decode + downsample | di luar TTFD inti | `HomeScreen.kt`: hanya item terlihat; decode di thread background; URL varian kecil `smallThumbnail()` (w60/w120); tanpa preload, tanpa `ImageLoader` kustom. Sejak perbaikan 2026-12-22, `coil-network-okhttp` terpasang — sebelumnya semua cover gagal diam-diam. `reportFullyDrawn()` dipanggil saat Home pertama keluar dari `Loading` — **sebelum** semua gambar selesai, jadi TTFD resmi tidak menunggu gambar. |

### 2.5 Jalur lagu pertama — tap lagu → audio berbunyi

| # | Init / kerja | Thread | Sifat | Perkiraan biaya | Keterangan |
|---|---|---|---|---|---|
| E1 | `MediaController.Builder.buildAsync()` (saat lagu pertama dibuka) | main + IPC async | async | kecil, async | Baru dibuat saat `nowPlaying.songId != null` (C2). MiniPlayer punya fallback controller-null → repository bersama, jadi tidak memblokir putar. |
| E2 | `PlayerViewModel.load(id)` → `repository.audio(id)` | IO | **jaringan** | ratusan ms – detik (perkiraan; deadline 20 dtk) | `GET /api/music/audio` — **tidak di-cache** (URL kedaluwarsa ~6 jam). Deadline operasi audio **20 dtk** (lebih pendek dari 30 dtk umum). N9: `load()` menyimpan `SongStream` untuk `playWithStream`, jadi `audio()` hanya dipanggil **sekali** per lagu (bukan sekali metadata + sekali putar). |
| E3 | `PlayerRepository.playWithStream(id, stream)` → `resolveStream` | pemanggil (IO) | CPU + validasi | ~0 ms bila stream segar | Bila `expiresInSeconds < 60`, refresh sekali lewat `getAudio` (E2 lagi) — bila hasil refresh juga hampir kedaluwarsa, batal dengan error (M2). URL kosong ditolak sebelum menyentuh player. |
| E4 | `ExoPlayer.setMediaItem + prepare + play` | main | blocking ringan + jaringan (buffering) | puluhan ms + waktu buffering (perkiraan) | `ExoPlayerPlayer.setMediaUrl` → `setMediaItem` + `prepare()`; `play()` memicu `onPlaybackStarted` → `startService` (idempotent bila service sudah jalan). Waktu sampai audio berbunyi = E2 + buffering awal ExoPlayer (default `LoadControl`, tanpa kustomisasi). |
| E5 | `PlaybackService.onCreate` (bila belum jalan) | main (service) | blocking | puluhan ms (perkiraan) | Hanya bila service belum di-start dari `LaunchedEffect` (mis. tap sangat cepat sebelum frame pertama) — `getEngine` sudah me-start service sendiri lewat `onPlaybackStarted`. |

---

## 3. Urutan dari yang paling mahal (ranking)

Ranking ini **berdasarkan posisi di jalur kritis + sifat biaya** (jaringan >
mmap/relokasi native > konstruksi framework berat > CPU init > I/O disk >
trivial). Angka ms adalah **perkiraan ordo** dari pembacaan kode, **bukan
ukur** — urutan relatifnya lebih dapat dipercaya daripada angka absolutnya.

| Rank | Init / kerja | Jalur | Ordo perkiraan | Kenapa di peringkat ini |
|---|---|---|---|---|
| 1 | **D1+D3 — `home()` + `explore()` + `charts()` dingin (jaringan, TTFD = yang paling lambat)** | TTID→TTFD | **100 ms – detik; worst case 30 dtk** (deadline F7) | Satu-satunya komponen yang menyentuh jaringan di cold start, dan satu-satunya yang bisa detik-an. Menentukan apakah target < 2 dtk tercapai di skenario dingin. Cache hangat (D2) menghilangkannya — itu sebabnya skenario A vs dingin harus diukur terpisah. |
| 2 | **A2 — JNA `loadIndirect` ×2 + dlopen `.so` 3,78 MB** | TTID, main, blocking | **puluhan–ratusan ms** di HP kentang | `mmap` + page-in + relokasi ~2,40 MB `.text` dari flash lambat, **dua kali** (integrity check + load). Terjadi sebelum satu piksel pun tergambar. Satu-satunya biaya TTID yang sebanding dengan jaringan — dan tidak bisa di-cache (page cache membantu di warm start, tidak di cold start). |
| 3 | **B2 — `ExoPlayer.Builder.build()`** | TTID, main, blocking | **puluhan ms** | Konstruksi player lengkap di main thread, di komposisi pertama. Tidak bisa ditunda tanpa mengubah tanda tangan NavGraph + 3 call-site MainActivity (COLDSTART-RAM §8.3 butir 2). |
| 4 | **A3+A4 — dua reqwest `Client::builder().build()` (ytapi + Lokal)** | TTID, main, blocking | **puluhan ms** (×2 client) | Init TLS + pool, dibayar dua kali karena `LocalClient` selalu dibangun meski fallback belum dipakai. Kandidat lazy-init paling murah secara teori — tapi butuh ubahan Rust core. |
| 5 | **D4 — parse JSON + komposisi Home** | TTFD | **puluhan ms** | Parse `serde_json` 3 respons + komposisi daftar. Membesar sebanding dengan jumlah section/item; LazyColumn membatasi ke item terlihat. |
| 6 | **E2 — `audio(id)` lagu pertama (jaringan)** | lagu pertama | **ratusan ms – detik; deadline 20 dtk** | Di luar cold start, tapi menentukan "tap → bunyi". Tidak di-cache; satu panggilan berkat N9. |
| 7 | **C1 — `PlaybackService.onCreate` (MediaSession + executor)** | pasca-frame | **puluhan ms** | Sudah di luar jalur TTID. Hanya relevan bila tap lagu terjadi sebelum service selesai dibuat. |
| 8 | **B4+B5 — NavController + komposisi awal** | TTID, main | **beberapa ms** | Kecil; Compose + Material3 sudah dimuat saat class-load. |
| 9 | **A5 — `FileCache::new`** | TTID, main | **< 5 ms** | Hanya `create_dir_all`. |
| 10 | **A6+A7+B3 — konstruktor wrapper + assignment** | TTID, main | **~0 ms** | Hanya simpan referensi. |

**Catatan ranking:** biaya #1 (jaringan) dan #2 (`.so` load) berada di ordo yang
berbeda dari #3 ke bawah — keduanya adalah satu-satunya yang bisa sendirian
menjebol anggaran 2 detik. Segala optimasi di #3–#10 tanpa mengukur #1–#2
dulu adalah optimasi buta.

### 3.1 Biaya tersembunyi yang tidak muncul sebagai satu baris kode

- **Class-load + verifikasi dex saat proses dibuat.** Dex terkompresi ~13,25 MB
  (PERF-BUDGET / DEX-AUDIT-GILA: dex mentah ~33,9 MB, 11 dex, tanpa R8 saat itu;
  R8 `minifyEnabled` kini aktif di debug sejak "optimasi gila" — ukuran dex final
  **belum terukur** di APK terbaru). Class-load Compose + Material3 + Media3 +
  Room + WorkManager + OkHttp + JNA terjadi sebelum `Application.onCreate` dan
  tidak tercatat di stempel `ColdStart` mana pun — ia muncul sebagai selisih
  antara `TotalTime` (`am start -W`) dan jumlah stempel. **Ukur selisih ini,
  jangan ditebak.**
- **Page-in `.so` + relokasi dinamis.** `.so` disimpan tanpa kompresi di APK
  (mmap langsung) — cold start membayar page fault per halaman `.text` yang
  disentuh JNI saat pertama dipakai, bukan hanya saat `dlopen`. Stempel
  `createSharedCore` menangkap `dlopen`-nya; page-in susulan saat pemanggilan
  FFI pertama tersebar.
- **TLS handshake pertama (D3/E2).** Di luar konstruksi client (A3/A4): handshake
  + TCP ke `yt.apime.cyou` terjadi di request pertama — termasuk di TTFD dingin.
- **Coil memory cache default + ExoPlayer `LoadControl` default.** Bukan biaya
  cold start, tapi penentu puncak RAM (lihat §4).

---

## 4. RAM — apa yang dialokasikan di jalur start (belum terukur)

Tidak ada angka RAM di dokumen ini — `dumpsys meminfo` belum pernah jalan
(tidak ada perangkat). Yang bisa dikatakan dari kode:

| Komponen | Kapan dialokasikan | Sifat |
|---|---|---|
| `.so` Rust (mmap, 3,78 MB file arm64) | A2, `dlopen` | Page-in malas; PSS tumbuh seiring halaman `.text` disentuh FFI |
| `libjnidispatch.so` (JNA 5.17.0 AAR) | A2, `Native.<clinit>` | Kecil; wajib ada — tanpanya `UnsatisfiedLinkError` (JNA-DISPATCH-FIX) |
| Dua reqwest client + pool + TLS | A3+A4 | Tetap selama proses; pool idle kecil |
| FileCache (cap 10 MB di disk, bukan RAM) | A5 | Bukan RAM — tapi respons home yang dibaca (D2) transient di RAM saat parse |
| ExoPlayer + renderer + buffer | B2 | Buffer `LoadControl` default mulai terisi saat `prepare()` (E4), bukan saat `build()` |
| MediaSession + executor resolve | C1 | Setelah frame pertama |
| Compose + Material3 + NavGraph | B4+B5 | Baseline framework; tidak ada `ImageLoader` kustom, tidak ada preload |
| Coil memory cache (default) | D5 | Tumbuh dengan gambar yang tampil; tanpa cap kustom (COLDSTART-RAM §3.5 — tuning tanpa angka = tebakan) |
| **Tidak dialokasikan di start** | — | Room, WorkManager, `DownloadWorker`, `MusicDatabase` — semuanya lazy |

**Target < 100 MB saat memutar** tidak bisa dinilai dari tabel ini — butuh
`dumpsys meminfo` di dua titik (P5 §6): (a) sesaat setelah Beranda tampil,
(b) saat memutar. Perubahan "optimasi gila" sudah menurunkan ukuran APK
(~30,9 MB → ~16,1 MB artifact) tapi itu ukuran file, bukan PSS.

---

## 5. Keputusan yang sudah dibuat sebelumnya (jangan diulang tanpa angka)

Dicatat supaya worker berikutnya tidak mengulang perdebatan yang sama:

1. **`newWithCache()` tetap sinkron di main thread** — butuh kontrak "core belum
   siap" (repository sebagai `StateFlow`/Deferred + NavGraph/ViewModel menunggu)
   dan penghapusan fallback `RustAudioSource()` kedua di `getEngine` (F1/F4).
   Kriteria lanjut (COLDSTART-RAM §8.3): kerjakan async-init **hanya bila**
   stempel `createSharedCore` ≥ 100 ms di HP 2 GB.
2. **`getEngine()` tetap di komposisi pertama** — lazy butuh ubah tanda tangan
   `MusicTodayNavGraph` + 3 call-site MainActivity; risiko tap→putar melambat.
3. **Home tidak progresif** — `Success` setelah ketiganya selesai adalah
   keputusan UX (P0-4 rencana P4); mengubahnya butuh persetujuan koordinator.
4. **`installSplashScreen()` ditunda** — butuh dep `core-splashscreen` baru +
   tampilan tak bisa diverifikasi tanpa perangkat; `reportFullyDrawn()` sudah
   ada sebagai pengganti sinyal ukur.
5. **Stempel `Log.d("ColdStart", …)` SEMENTARA — hapus sebelum rilis**
   (dua titik: `createSharedCore`, `getEngine` komposisi pertama).

---

## 6. Yang masih butuh perangkat untuk mengukur (checklist batch ukur)

Semua item ini **tidak bisa** dikerjakan di VM ini. Daftar ini adalah
serah-terima ke whoever memegang perangkat + APK:

- [ ] **Stempel `ColdStart`**: `createSharedCore` (A1) dan `getEngine` (B1) dari
      satu logcat yang sama — pisahkan porsi core vs engine; putuskan butir
      §5.1 (async-init bila ≥ 100 ms di HP 2 GB).
- [ ] **TTID**: `am start -W` (`TotalTime` + `Displayed`) vs jumlah stempel —
      selisihnya = class-load dex + proses (biaya tersembunyi §3.1).
- [ ] **TTFD**: logcat `Fully drawn ... in ...ms` (`reportFullyDrawn` HomeScreen)
      — skenario A (cache hangat, `force-stop` saja, 10 ulangan, buang pertama,
      median + p90) vs skenario dingin (`pm clear` / TTL kedaluwarsa).
- [ ] **Durasi per endpoint**: `home()` vs `explore()` vs `charts()` per ulangan
      — bila satu endpoint konsisten paling lambat, itu bukti P0-4 (Home
      progresif) dan target optimasi TTFD.
- [ ] **Tap → bunyi pertama**: dari tap lagu di Beranda sampai audio berbunyi
      (E2+E4) — sebelum/sesudah bila C1/B1 diubah; jangan korbankan ini demi TTID.
- [ ] **RAM PSS**: `dumpsys meminfo` (a) setelah Beranda tampil, (b) saat
      memutar — gate < 100 MB adalah (b).
- [ ] **Perangkat**: HP fisik RAM 2–3 GB (gate resmi); emulator arm64 RAM 2 GB
      hanya regresi relatif. Catat model/API/RAM, SHA-256 APK, jaringan.

## 7. Yang masih terbuka

- **S-01 TLS pinning**, **keystore K1–K6**, **ruling Hilt (N7)**, dan 7 pertanyaan
  terbuka `docs/API-OWN-DESIGN.md` §9 — tidak terkait langsung jalur startup,
  dicatat di MEMORY.md sebagai keputusan Malik yang belum dijawab.
- **Target ≤ 5 MB per APK TIDAK tercapai** bahkan dengan semua optimasi
  (verdict tim "optimasi gila": dex saja 13,25 MB terkompresi = 2,53× target) —
  berimplikasi ke class-load (§3.1) tapi bukan ranah dokumen ini; keputusan
  Malik: "lakukan semaksimal mungkin".
- **CI run #15 sedang jalan** saat dokumen ini ditulis — kompilasi Kotlin
  (termasuk dokumen ini tidak menyentuh kode, jadi tidak ada risiko kompilasi
  dari worker ini) hanya bisa dibuktikan CI.
- **Kompilasi dokumen ini**: bukan kode — tidak butuh CI. Satu-satunya artefak
  worker ini adalah file ini + komit lokalnya.

---

## 8. Verifikasi yang dilakukan worker ini (tanpa Gradle, tanpa perangkat)

- [x] Baca dari disk: `MusicTodayApp.kt`, `MainActivity.kt`, `PlaybackService.kt`
      (`onCreate`/`getEngine`), `HomeViewModel.kt` (`load()`),
      `MusicRepository.kt` (dispatcher `Dispatchers.IO`),
      `RustAudioSource.kt`, `PlayerRepository.kt` (`play`/`playWithStream`/
      `resolveStream`/`fetchAudio`), `NavGraph.kt` (rute Home),
      `HomeScreen.kt` (`reportFullyDrawn`), `core/src/bridge.rs`
      (`new`/`new_with_cache`), `core/src/api.rs` (`YtapiClient::new`,
      timeout/retry/deadline), `core/src/local.rs` (`LocalClient::new`),
      `core/src/cache.rs` (`FileCache::new`), binding UniFFI
      (`loadIndirect` ×2), `AndroidManifest.xml`, `app/build.gradle.kts`,
      `docs/analysis/COLDSTART-RAM.md`, `docs/PERF-BUDGET.md`.
- [x] `ls` terukur: `.so` arm64 3.780.896 B, armeabi-v7a 2.413.320 B
      (sudah strip, 2026-12-21 23:12).
- [x] Grep: tidak ada `installSplashScreen`, tidak ada network sinkron di
      main thread, tidak ada `WorkManager.getInstance()`/`MusicDatabase.getInstance()`
      di jalur start.
- [x] Tidak ada file produksi yang diubah — hanya dokumen ini.
- [ ] Kompilasi Kotlin — **tidak relevan** (tidak ada kode diubah) dan
      **tidak dapat dilakukan** (Gradle rusak di VM ini; CI adalah ground truth).
- [ ] Pengukuran cold start / RAM — **tidak dapat dilakukan** (tidak ada
      perangkat/emulator).
