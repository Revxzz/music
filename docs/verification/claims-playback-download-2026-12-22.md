# Verifikasi klaim lama — playback & downloads

Worker G2, gelombang 50 agent, 2026-12-22 ~12:41 WIB.
Tangga bukti (skill `verify-delegated-claims`): L1 tertulis · L2 terkompilasi ·
L3 tereksekusi · L4 terhubung/wired (jalur produksi benar-benar mencapai klaim).

## Batasan verifikasi (baca dulu)

- **Kotlin TIDAK BISA dikompilasi di VM ini** (Gradle rusak: socket Java→Java
  loopback mati; diagnosis 2026-12-21 03:15 WIB). Karena itu **semua klaim
  Kotlin maksimal L1** di laporan ini — kode ada dan jalur pemanggil
  terverifikasi statis (grep), tapi kompilasi + eksekusi tes HANYA bisa
  dibuktikan CI. CI run #15 sedang jalan saat laporan ditulis — JANGAN
  sentuh; run itulah pembuktian L2/L3 Kotlin.
- **Rust DIVERIFIKASI SENDIRI (L3):** `cargo test --manifest-path
  core/Cargo.toml` dijalankan worker ini 2026-12-22 ~12:50 WIB:
  **139 passed, 0 failed, 20 ignored** (bukan 136/0/20 — lihat §4).
- **Tree bergerak selama verifikasi.** HEAD lokal pindah `ddfdd51` →
  `38f9b8e` → `889c01f` dan working tree berisi perubahan belum commit dari
  worker lain (mis. perbaikan audio focus C12, `TrackMeta`, `StreamInfo`
  +title/artist). Setiap klaim di bawah dicatat terhadap keadaan file
  saat dibaca (~12:41–13:00 WIB, HEAD akhir `889c01f`); nomor baris bisa
  bergeser satu-dua baris. Bila CI #15 gagal kompilasi, grade L1 di sini
  TIDAK menutupi kegagalan itu.
- Tidak ada kode produksi diubah oleh worker ini (temuan = laporan saja).

## Ringkasan

| Kelompok | Klaim diperiksa | L3 | L1 | Gagal / kadaluwarsa | Terbuka |
|---|---|---|---|---|---|
| Playback / Media3 | 13 | 0 | 12 | 0 | 1 (FR3-07) |
| Audio (Rust + Kotlin) | 8 | 4 | 4 | 0 | 0 |
| Downloads | 10 | 1 | 8 | 1 klaim lama kadaluwarsa* | 1 (putar file lokal) |
| **Total** | **31** | **5** | **24** | **1** | **2** |

\* Klaim lama "0 pemanggil `DownloadWorker.enqueue()`" (AUDIT-KOTLIN-DOWNLOAD,
FINAL-REVIEW, LEDGER) **sudah kadaluwarsa**: komit C5 `6719c2c` menambahkan
tombol Unduh — diverifikasi langsung di kode saat ini. Bukan kegagalan kode,
tapi klaim yang disusul histori.

**Tidak ada klaim "selesai" yang terbukti palsu terhadap kode saat ini.**
Semua klaim Kotlin berhenti di L1 hanya karena Gradle/CI, bukan karena kode
tidak ada. Satu-satunya angka klaim yang salah adalah "cargo test 136/0/20"
(kini 139/0/20 — drift, bukan regresi).

---

## 1. Playback / Media3 — semua L1 (butuh CI #15 untuk L2/L3)

### 1.1 WIRING §4.1 — satu mesin playback (satu ExoPlayer + satu PlayerRepository)
- **Klaim:** `PlaybackService.getEngine()` pemilik tunggal; MainActivity memakai
  mesin yang sama; tidak ada ExoPlayer kedua.
- **Bukti:** `grep ExoPlayer.Builder app/src/main/java` → 1 kemunculan
  (`PlaybackService.kt:180` saat dibaca; kini ~:195 setelah C12).
  `grep "PlayerRepository(" app/src/main` → 1 konstruksi
  (`PlaybackService.kt:181`). `getEngine` dipanggil dari
  `PlaybackService.onCreate` (`:82`), `MainActivity.kt:130`,
  `LyricsScreen.kt:69` (positionMs). `MainActivity.kt:88-89` menegaskan
  tidak ada lagi `ExoPlayer.Builder`/`PlayerRepository(...)` di Activity.
- **Grade: L1.** Jalur pemanggil lengkap secara statis; kompilasi belum
  terbukti (CI #15). Catatan: klaim LEDGER lama "PlaybackService.kt:140/141"
  bergeser nomor barisnya karena edit C12 — isi sama.

### 1.2 MediaSession ditulis ulang pola Media3 (FR3-01)
- **Klaim:** tidak ada lagi `onPlay`/`onPause`/`onStop`/`onPlayFromMediaId`
  API lama; intersepsi lewat `onAddMediaItems` + `ForwardingPlayer`.
- **Bukti:** `PlaybackService.kt` — `SessionCallback.onAddMediaItems`
  (`:322` saat dibaca), `SessionPlayer : ForwardingPlayer` dengan
  override `play`/`setPlayWhenReady`/`pause`/`stop`. Komentar KDoc
  menjelaskan ketiadaan `setCallback(callback, Handler)` di Media3 1.5.0.
  `grep onPlayFromMediaId|onPlay\(|onPause\(` di file: hanya override
  `ForwardingPlayer` (bukan `MediaSession.Callback`).
- **Grade: L1.** Perbaikan atas 6 error kompilasi pasti temuan A2
  (AUDIT-KOTLIN-PLAYER) ada di kode; pembuktian kompilasi = CI #15.

### 1.3 Resolve stream di executor latar (pengganti HandlerThread "playback-session")
- **Klaim:** resolve jaringan blocking (~1–4 dtk) tidak di main thread → tanpa ANR.
- **Bukti:** `PlaybackService.kt` — `resolveExecutor =
  Executors.newSingleThreadExecutor { Thread(r, "playback-resolve") }`,
  dibuat di `onCreate`, `shutdownNow()` di `onDestroy`; `onAddMediaItems`
  hanya mengembalikan `ListenableFuture` dan kerja blocking jalan di executor.
  Tidak ada lagi `HandlerThread` di file.
- **Grade: L1.**

### 1.4 MediaSession.Builder.build() dibungkus try/catch (perbaikan crash APK v3)
- **Klaim:** bila build MediaSession gagal, service lanjut tanpa sesi
  (bukan crash); pemutaran UI tetap jalan via mesin bersama.
- **Bukti:** `PlaybackService.kt onCreate` — `mediaSession = try {
  MediaSession.Builder(this, sessionPlayer).setCallback(...).build() }
  catch (e: Exception) { Log.e(...); null }`; `onGetSession` mengembalikan
  nullable (diizinkan `MediaSessionService`).
- **Grade: L1.**

### 1.5 I2 — jalur error bersama `playbackError`
- **Klaim:** kegagalan `play()`/resolve mengisi `playbackError: StateFlow<String?>`
  (pesan Indonesia) + melempar; `PlayerViewModel` menampilkan ke user.
- **Bukti:** `PlayerRepository.kt` — `_playbackError`, `reportPlaybackError()`,
  `errorMessageFor()` (IOException/IllegalState/IllegalArgument → pesan ID),
  `playGuarded` mengisi error lalu melempar. `PlaybackService.SessionCallback`
  memanggil `repository.reportPlaybackError(...)` saat resolve gagal.
  `PlayerViewModel.kt:255` `player.playbackError.collect { ... }` + dibaca di
  `:396,422,469,568,595` — pengamat ada di produksi.
- **Grade: L1.**

### 1.6 BUG-SWEEP-A #B1 — pause hanya bila lagu gagal = lagu berjalan
- **Klaim:** resolve A gagal tidak mematikan lagu B yang sedang diputar.
- **Bukti:** `PlaybackService.kt` SessionCallback catch-block:
  `if (repository.currentSongId == failingId) { repository.pause() }`
  dengan komentar penjelas.
- **Grade: L1.**

### 1.7 BUG-SWEEP-A #B2 — sinkronisasi resume tanpa mediaId
- **Klaim:** `SessionPlayer.play()` / `setPlayWhenReady(true)` memanggil
  `repository.markPlayingFromSession()` supaya `playing` tidak tertinggal
  false (penyebab putar-ulang dari awal saat PlayerScreen dibuka).
- **Bukti:** `PlaybackService.kt` — `SessionPlayer.play()` dan
  `setPlayWhenReady()` memanggil `markPlayingFromSession()`/`pause()`;
  `PlayerRepository.markPlayingFromSession()` idempotent, memanggil
  `onPlaybackStarted` di luar lock.
- **Grade: L1.**

### 1.8 C12 — audio focus (BARU, masih uncommitted di working tree saat dibaca)
- **Klaim:** sebelumnya ExoPlayer tanpa `setAudioAttributes` (default Media3
  `handleAudioFocus=false`) sehingga musik tidak pernah meminta audio focus;
  kini focus ditangani ExoPlayer + pause saat headset dicabut.
- **Bukti:** `PlaybackService.kt getEngine` — `.setAudioAttributes(
  AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
  .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
  /* handleAudioFocus = */ true).setHandleAudioBecomingNoisy(true)`.
  Listener `Media3Player.Listener.onPlayWhenReadyChanged` menyinkronkan
  `repository.markPlayingFromSession()`/`pause()` saat focus/noisy menjeda
  player mentah.
- **Grade: L1.** Perhatian: klaim "default Media3 handleAudioFocus=false"
  di komentar kode diterima apa adanya (tidak diverifikasi terhadap sumber
  Media3 1.5.0); perilaku focus tetap butuh perangkat.

### 1.9 C12 — metadata lagu di MediaItem (notifikasi / lock screen / Android Auto)
- **Klaim:** MediaItem kini membawa mediaId + MediaMetadata (judul/artis)
  sehingga notifikasi menampilkan judul lagu.
- **Bukti:** `PlayerRepository.kt` — interface `Player.setMediaUrl(url,
  metadata: TrackMeta?)` (default delegasi ke 1-argumen), `data class
  TrackMeta(id, title, artist, artworkUri?)`, `currentMeta` diisi di
  `playInternal`/`resolveStreamForSession` dari `StreamInfo.title/artist`
  (field baru `StreamInfo`, `AudioSource.kt:35-41`); `PlaybackService.
  ExoPlayerPlayer.setMediaUrl(url, metadata)` membangun `MediaItem.Builder
  .setMediaId(...).setMediaMetadata(...)`; jalur sesi memakai
  `repository.currentTrackMeta` (`PlaybackService.kt:396-407`).
- **Grade: L1.** Terbuka di dalam kode sendiri: `artworkUri` belum dirutekan
  (cover dari cache ViewModel belum masuk; `SongStream` tidak membawa
  thumbnail) — notifikasi tanpa cover art sampai itu dikerjakan.

### 1.10 Notifikasi media via MediaSessionService
- **Klaim:** ada notifikasi media + background playback + kontrol lock-screen.
- **Bukti:** `AndroidManifest.xml:48-50` — service `.player.PlaybackService`
  dengan `android:foregroundServiceType="mediaPlayback"` + permission
  `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (`:6-7`); `onPlaybackStarted`
  memanggil `startService` idempotent dari UI. Tidak ada kode notifikasi
  eksplisit — mengandalkan default `MediaSessionService`
  (DefaultMediaNotificationProvider).
- **Grade: L1** (framework default; tampil/tidaknya notifikasi + isinya
  hanya terbukti di perangkat).

### 1.11 Autoplay STATE_ENDED (Fix Pass 3 item 3)
- **Klaim:** timer durasi dihapus; lagu berikut dipicu `STATE_ENDED` dari
  ExoPlayer + fallback pengamat posisi.
- **Bukti:** `MainActivity.kt:147,196-201` — `playbackEnded =
  MutableSharedFlow`, `onPlaybackStateChanged` emit saat
  `Player.STATE_ENDED`; diteruskan ke NavGraph (`:297`) →
  `PlayerViewModel(playbackEnded)` (`:194,274`); fallback pengamat posisi
  hanya jalan bila `playbackEnded` null (`:217`).
- **Grade: L1.**

### 1.12 Sleep timer + `shutdownTimers()` (Fix Pass 3 item 4)
- **Klaim:** `onDestroy` service hanya mematikan executor sleep timer
  (bukan `close()` + `exoPlayer.release()`); scheduler dibuat ulang malas
  bila timer dipasang lagi.
- **Bukti:** `PlayerRepository.shutdownTimers()` + `RealSleepTimerScheduler`
  (lazy recreate setelah `shutdown()`); `PlaybackService.onDestroy`
  memanggil `repository.shutdownTimers()`; `setSleepTimer(minutes)` pause +
  `onElapsed`; `stop()` penuh membatalkan timer (perbaikan #15).
- **Grade: L1.**

### 1.13 L2 — `positionMs` nyata untuk highlight lirik
- **Klaim:** `Player.positionMs()` → `ExoPlayer.currentPosition`;
  LyricsScreen polling tiap 500 ms dari mesin bersama.
- **Bukti:** `PlayerRepository.kt` — `positionMs` delegasi
  `player.positionMs()`; `ExoPlayerPlayer.positionMs()` mengembalikan
  `exoPlayer.currentPosition`; `LyricsScreen.kt:69` memanggil
  `PlaybackService.getEngine(context).repository.positionMs`.
- **Grade: L1.**

### 1.14 FR3-07 — Player.Listener penuh — TERBUKA
- **Klaim lama (FINAL-REVIEW-3):** sinkronisasi penuh (error pemutaran,
  STATE_ENDED, sesi tak memutar item ter-resolve) butuh `Player.Listener`.
- **Status:** masih terbuka. C12 menambahkan listener
  `onPlayWhenReadyChanged` saja; tidak ada listener `onPlaybackStateChanged`
  / `onPlayerError` di repository. KDoc `PlayerRepository` sendiri
  menyatakan FR3-07 di luar pass ini; `resolveStreamForSession` bisa
  meninggalkan `playing=true` bila sesi akhirnya tidak memutar item.
- **Grade: — (bukan klaim selesai; celah yang diketahui).**

---

## 2. Audio — 4× L3 (Rust, dieksekusi sendiri), 4× L1 (Kotlin)

### 2.1 itag `Option<u32>` — server SnapYT `best.itag = null` (MP3 320 kbps)
- **Klaim:** `AudioFormat.itag: Option<u32>`; parsing lolos bentuk baru
  (null) maupun lama (251 Opus); Kotlin memetakan null → 0.
- **Bukti:** `core/src/models.rs:112-118` (`pub itag: Option<u32>`,
  komentar SnapYT); fixture `core/tests/fixtures/audio-snapyt.json`;
  `core/tests/audio_snapyt.rs:31 snapyt_audio_parses_null_itag_mp3_320`;
  `RustAudioSource.kt toStreamInfo()` — `itag = best.itag?.toInt() ?: 0`.
  Perintah: `cargo test --manifest-path core/Cargo.toml` → 139 passed,
  0 failed (termasuk suite `api_parsing` 29 passed — di antaranya
  `audio_format_missing_url_is_an_error_but_missing_itag_parses` — dan
  suite `audio_snapyt`).
- **Grade: L3** (Rust). Bagian Kotlin (null → 0) L1 — `RustAudioSourceTest`
  10 @Test tertulis, 0 dieksekusi (Gradle).

### 2.2 `expiresInSeconds` 3600 (~1 jam, dulu 21540) + refresh < 60 dtk (M2)
- **Klaim:** URL stream hidup ~1 jam; repository refresh sekali bila
  `< 60 dtk`, batal bila hasil refresh juga hampir kedaluwarsa; URL
  kosong ditolak sebelum menyentuh player.
- **Bukti:** `PlayerRepository.resolveStream()` — `if
  (info.expiresInSeconds < 60) { info = audioSource.getAudio(songId);
  if (info.expiresInSeconds < 60) throw IllegalStateException(...) }`
  + `require(info.url.isNotBlank())`. `AudioSource.kt` KDoc mencatat
  "~1 jam sejak 2026-12-21 (dulu ~6 jam)".
- **Grade: L1** (Kotlin; `PlayerRepositoryTest` 48 @Test tertulis, 0
  dieksekusi). Angka 3600 adalah perilaku server yang dilaporkan live
  2026-12-21, bukan konstanta kode — tidak ada yang perlu diubah di kode.

### 2.3 M1 — koreksi umur URL (`fetchedAtUnix`)
- **Klaim:** `expiresInSeconds` dikurangi waktu sejak fetch, bukan snapshot
  mentah; di-clamp ke 0.
- **Bukti:** `RustAudioSource.kt toStreamInfo()` — `elapsedSecs` dari
  `System.currentTimeMillis()/1000 - fetchedAtUnix`, `coerceAtLeast(0)`.
- **Grade: L1** (tes `RustAudioSourceTest` 10 @Test ada, belum dieksekusi).

### 2.4 M5/M6 + S-05 — URL kosong / non-https ditolak (Rust)
- **Klaim:** `parse_audio` menolak `best.url` kosong dan non-https.
- **Bukti:** `core/src/models.rs:496-508` (`parse_audio`: empty →
  error; `require_https_url(&stream.best.url, ...)`); tes
  `parse_audio_empty_best_url_is_an_error`,
  `parse_audio_empty_best_object_is_an_error`,
  `parse_audio_null_best_is_an_error` lolos dalam run cargo test worker
  ini (suite `edge_cases` 18 passed).
- **Grade: L3** (Rust).

### 2.5 S-05 jalur unduhan (Kotlin) — lihat §3.3.
### 2.6 F7 — deadline total retry 30 dtk / audio 20 dtk
- **Klaim:** operasi dibatasi deadline total; server 429 terus → error
  ~2,5 dtk, bukan ~67 dtk.
- **Bukti:** `core/src/api.rs:48-51`
  (`DEFAULT_OPERATION_DEADLINE_SECS = 30`,
  `AUDIO_OPERATION_DEADLINE_SECS = 20`), `get_json_deadline()` memeriksa
  sisa deadline tiap percobaan (`:227-239`); suite `operation_deadline`
  4 passed dalam run cargo test worker ini.
- **Grade: L3** (Rust).

### 2.7 Audio tidak pernah di-cache
- **Klaim:** URL audio tidak di-cache (kedaluwarsa); setiap `getAudio`
  mengambil yang segar.
- **Bukti:** `bridge.rs` KDoc (`audio URLs are never cached`),
  `RustAudioSource.kt` KDoc; tidak ada pemakaian `FileCache` untuk audio
  di `api.rs` (`audio()` memanggil `get_json_deadline` langsung, `:419`).
- **Grade: L1** (tidak ada tes langsung; keyakinan dari ketiadaan jalur cache).

### 2.8 N9 — `audio()` 1× per lagu (`playWithStream` / `peekNextId`)
- **Klaim:** `playWithStream`/`nextWithStream` memakai stream prefetched;
  `peekNextId()`/`peekPreviousId()` murni (tanpa `getAudio`) sehingga
  `advance()` tanpa argumen total 1× `audio()`.
- **Bukti:** `PlayerRepository.kt` — `playWithStream`, `nextWithStream`,
  `peekNextId`/`peekPreviousId` via `computeStepLocked` yang sama dengan
  `next()`/`previous()`; `PlayerViewModel` menyimpan `prefetchedStream`.
  Dua jalur 2× yang diakui LEDGER tetap ada: (a) `next(id)`/`previous(id)`
  berargumen bila trackMeta miss; (b) prefetch gagal → fallback jalur lama.
- **Grade: L1** (tes `PlayerRepositoryTest` 9 + `PlayerViewModelTest` 5
  untuk ini, tertulis, 0 dieksekusi).

---

## 3. Downloads — 1× L3, 8× L1, 1 klaim lama kadaluwarsa, 1 celah

### 3.1 Tombol Unduh → `DownloadWorker.enqueue()` (C5) — KOREKSI KLAIM LAMA
- **Klaim lama (AUDIT-KOTLIN-DOWNLOAD, FINAL-REVIEW-3, LEDGER, U1 N-02):**
  "tidak ada pemanggil `DownloadWorker.enqueue()` di kode main — unduhan
  tidak bisa dimulai dari UI mana pun".
- **Status saat ini: KADALUWARSA — klaim ini SALAH pada HEAD sekarang.**
  Komit C5 `6719c2c` ("tombol Unduh di Player + retry terbatas saat
  jaringan putus") menambahkan: `PlayerScreen.kt:177-178`
  `DownloadWorker.enqueue(context, song.id, song)` di dalam `TextButton`
  "Unduh" (`enabled = state.songId.isNotBlank() && !state.isLoading`),
  + `PlayerViewModel.currentSongForDownload()` (`:440`) yang membangun
  metadata `Song` lengkap untuk I9. Koreksi yang sama sudah dicatat
  komit `38f9b8e` (B9). `grep DownloadWorker.enqueue app/src/main/java`
  kini mengembalikan 1 pemanggil produksi.
- **Grade klaim C5: L1** (jalur UI → enqueue → worker → Room lengkap
  secara statis; eksekusi butuh perangkat/CI).

### 3.2 `RustDownloadUrlProvider` — proxyUrl → opus, downloadUrl → mp3 (I6 + N5)
- **Klaim:** `proxyUrl` (resumable `/api/download/stream`) dipakai bila ada
  → `.opus`; fallback `downloadUrl` (file resolve server, sampel MP3 320)
  → `.mp3`; `proxyUrl` blank/spasi ikut fallback; URL non-https ditolak
  (S-05, trim dulu baru kembalikan).
- **Bukti:** `RustDownloadUrlProvider.kt:31-77` — persis seperti klaim,
  termasuk `takeIf { isNotBlank() }` dan `requireHttps` (trim +
  `java.net.URI`, skema https + host tidak kosong).
- **Grade: L1** (`RustDownloadUrlProviderTest` 16 @Test tertulis, 0
  dieksekusi). Catatan jujur dari kode sendiri: pemetaan downloadUrl→mp3
  bertumpu pada sampel download/v3; bila server me-resolve format lain,
  pemetaan harus direvisi.

### 3.3 `DownloadUrlProvider.getDownloadUrlWithExtension` (N5)
- **Klaim:** default interface mengembalikan `getDownloadUrl() to "opus"`
  (SAM tetap tidak kompil — interface biasa, bukan `fun interface`).
- **Bukti:** `DownloadWorker.kt:51-58` — default seperti klaim, dengan
  KDoc yang menjelaskan larangan SAM. `DownloadWorker` memakai ekstensi
  itu untuk `targetFile`, `markDownloaded`, label `quality`.
- **Grade: L1.**

### 3.4 `DownloadWorker` — Range/resume, validasi 206, progres (FR3-11)
- **Klaim:** OkHttp + header `Range`, resume dari parsial; 200 saat resume
  → mulai dari nol; validasi `Content-Range` pada 206 (start tak cocok →
  gagal daripada korup); progres dilaporkan tiap ~1 MB ke tabel `downloads`.
- **Bukti:** `DownloadWorker.kt` — `Range: bytes=$downloadedSize-`,
  penanganan 200/206 + `Content-Range` parse, `PROGRESS_REPORT_BYTES =
  1_048_576L`, `reportProgress()` (progress 0–100, total −1 → 0).
- **Grade: L1** (`DownloadWorkerTest` 8 @Test tertulis — naik dari 7 yang
  dicatat T4 — 0 dieksekusi).

### 3.5 I9 — baris `songs` dipastikan ada sebelum `markDownloaded`
- **Klaim:** metadata dari `createRequest(songId, song)` → `insertIfAbsent`
  sebelum `markDownloaded` (UPDATE yang tadinya mengenai 0 baris).
- **Bukti:** `DownloadWorker.kt doWork` — `insertIfAbsent(SongEntity(...))`
  bila `KEY_SONG_TITLE` ada; `createRequest` membawa title/artist/album/
  durasi/thumbnail.
- **Grade: L1.**

### 3.6 I10 + FR3-11 B-2 — pembatalan dilempar ulang, bukan FAILED
- **Klaim:** `CancellationException` dilempar ulang (WorkManager mencatat
  CANCELLED); `fail(CANCELLED)` melempar `CancellationException`; efek
  samping DB/file dicatat dulu dalam `NonCancellable`.
- **Bukti:** `DownloadWorker.kt` — catch `CancellationException` →
  `withContext(NonCancellable) { fail(..., CANCELLED) }` → `throw e`;
  `fail()` melempar bila status CANCELLED.
- **Grade: L1.**

### 3.7 C5-2 — retry terbatas saat jaringan putus
- **Klaim:** `IOException` di tengah unduhan → `Result.retry()` terbatas
  (`runAttemptCount < 3`, backoff eksponensial 10 dtk eksplisit di
  `createRequest`), parsial TIDAK dihapus, status tetap DOWNLOADING;
  setelah batas habis tetap FAILED; HTTP gagal / provider gagal tetap
  FAILED langsung.
- **Bukti:** `DownloadWorker.kt:270-280` (retry + komentar), `:421-423`
  (`MAX_NETWORK_RETRIES`), `:458-462`
  `.setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)`.
- **Grade: L1** (tes baru `doWork_ioException_retryDanParsialTetapAda`
  tertulis, belum dieksekusi).

### 3.8 M11 / B-3 / B-5 — guard file lengkap di `fail()`
- **Klaim:** file COMPLETED yang terverifikasi tidak dihapus oleh percobaan
  re-download yang gagal; file lengkap dinilai dari `filePath` DB (bukan
  tebakan ekstensi); `fileSize` di-reset bila file dihapus; parsial yatim
  ekstensi lain dibersihkan (guard `safeId` kosong, S-07).
- **Bukti:** `DownloadWorker.kt fail()` — persis seperti klaim.
- **Grade: L1.**

### 3.9 FileCache Rust (F1) — L3
- **Klaim:** `MusicToday::new_with_cache(cache_dir)` (UniFFI) + `FileCache`
  file-based; request home ke-2 dilayani cache (hitungan request server
  tetap 1); TTL home 1 jam, search 300 dtk (ruling M7 baru).
- **Bukti:** `core/src/bridge.rs:72 new_with_cache` (doc: home 1h, search
  300s); `core/src/cache.rs:14,20,51,75` (`FileCache::new/get/put`);
  `core/src/api.rs:21,27` (`CACHE_TTL_SECS = 3600`, `SEARCH_TTL_SECS =
  300`); `core/tests/bridge_cache.rs:177` (`assert_eq!(count, 1,
  "second call must hit cache")`). Run cargo test worker ini:
  suite `bridge_cache` + `cache` (6 passed) lolos, 0 failed.
  Sisi Kotlin: `MusicTodayApp.createSharedCore()` memakai
  `MusicToday.newWithCache(cacheDir.absolutePath)` (`:178`), gagal →
  fallback `MusicToday()` tanpa cache + `Log.w` (kini di dalam try
  sendiri + `catch (Throwable)`).
- **Grade: L3 (Rust) / L1 (wiring Kotlin).**

### 3.10 T4 A1 — konversi SAM `DownloadUrlProvider { ... }` — SUDAH DIPERBAIKI
- **Klaim lama (REVIEW-TEST-DOWNLOAD):** `DownloadWorkerTest.kt:108`
  memakai SAM pada interface biasa → seluruh 7 tes file itu tidak kompil.
- **Status saat ini:** diperbaiki. `grep "DownloadUrlProvider {"` di
  `app/src/test` + `app/src/main` → 0 pemakaian (hanya komentar penjelas);
  tes memakai `object : DownloadUrlProvider { ... }`
  (`DownloadWorkerTest.kt:85,113,246`; KDoc `:43` mencatat perbaikan A1).
- **Grade: klaim perbaikan L1** (pembuktian kompilasi = CI #15).

### 3.11 Pemutaran file lokal hasil unduhan — CELAH (bukan klaim selesai)
- **Fakta:** tidak ada kode yang memutar file di `filesDir/downloads/`.
  `grep filesDir|DOWNLOADS_DIR app/src/main/java` di luar `DownloadWorker`
  → 0 pemakaian; tidak ada `file://` / pemutar lokal. LEDGER
  ("file unduhan tidak pernah dipakai pemutar lokal") masih benar.
  Library hanya menampilkan daftar unduhan + progress; tap unduhan
  memutar lewat stream (bukan file lokal).
- **Grade: — (fitur belum ada; jangan diklaim selesai).**

---

## 4. Angka yang drift — "cargo test 136/0/20"

Klaim 136/0/20 muncul berulang di LEDGER (optimasi gila, gelombang perbaiki
tes, perbaikan 13 tes). **Pengukuran worker ini pada tree saat ini:
139 passed, 0 failed, 20 ignored.** Selisih +3 passed berasal dari tes
Rust baru yang masuk lewat working tree belum commit milik worker lain
(`core/tests/bridge_cache.rs`, `core/tests/cache.rs` dimodifikasi;
`git status` menunjukkan `M core/src/api.rs, cache.rs, local.rs,
models.rs` + tes). Bukan regresi (0 failed) dan bukan perbaikan oleh
worker ini — hanya drift hitungan antar gelombang. Setiap laporan berikut
wajib memakai angka yang diukur ulang pada HEAD-nya sendiri.

Perintah yang dijalankan (PATH `~/.cargo/bin`):
`cargo test --manifest-path core/Cargo.toml` → 11 suite, total
139 passed / 0 failed / 20 ignored (termasuk `api_parsing` 29,
`edge_cases` 18, `bridge` 14 + 6 ignored, `cache` 6, `bridge_cache`
2 + 1 ignored, `operation_deadline` 4, `response_size_limit` 6
— angka per-suite dari output yang sama; total dijumlah dari
baris `test result`).

## 5. Tes Kotlin — tertulis vs dieksekusi (lingkup tugas ini)

| File tes | @Test tertulis | Dieksekusi |
|---|---|---|
| PlayerRepositoryTest | 48 | 0 (Gradle) |
| RustDownloadUrlProviderTest | 16 | 0 |
| DownloadWorkerTest | 8 | 0 |
| ResolveStreamForSessionTest | 10 | 0 |
| PlaybackEngineWiringTest | 8 | 0 |
| AudioSourceContractTest | 7 | 0 |
| RustAudioSourceTest | 10 | 0 |
| SharedCoreWiringTest | 3 | 0 |
| PlayerViewModelTest (player) | 53 | 0 |
| **Total lingkup** | **163** | **0** |

Semua 163 tes di atas adalah L1 sampai CI #15 mengeksekusinya.

## 6. Yang masih butuh CI / perangkat

1. **CI run #15** (berjalan): kompilasi `:app:compileDebugKotlin` +
   `:app:compileDebugUnitTestKotlin` (khususnya `open` binding 1701/1735/
   1769/1802, fake `FakeMusicToday` di 4 file tes, SAM-free
   `DownloadWorkerTest`, C12 `TrackMeta`/`setMediaUrl` 2-argumen, dan
   semua edit working tree yang belum commit saat laporan ini ditulis),
   lalu `testDebugUnitTest` lolos.
2. **Perangkat:** audio focus nyata (telepon/navigasi menimpa lagu?),
   headset dicabut → pause, notifikasi media menampilkan judul (C12)
   + cover (belum dirutekan), background playback setelah activity
   dihancurkan, tombol Unduh → worker → Room → badge "terunduh",
   resume unduhan Range/206 terhadap server nyata, crash JNA 5.17.0
   (APK v3 crash diduga SIGSEGV JNA 5.16.0 di Android 15 16 KB — belum
   terbukti tanpa model HP/logcat Malik).
3. **Live API:** bentuk audio server sempat berbalik ke Opus lama
   (2026-12-21 10:20 WIB); parser lolos keduanya (L3 offline), tapi
   verifikasi live bentuk saat ini belum diulang worker ini.

## 7. Yang masih terbuka (untuk parent/Malik)

- FR3-07 `Player.Listener` penuh (error pemutaran, STATE_ENDED di
  repository, sesi tak memutar item ter-resolve) — §1.14.
- Cover art di notifikasi media (C12 `artworkUri` belum dirutekan) — §1.9.
- Pemutaran file lokal hasil unduhan — §3.11.
- Dua jalur 2× `audio()` yang diakui (next/previous berargumen saat
  trackMeta miss; prefetch gagal → fallback) — §2.8.
- Klaim "0 pemanggil enqueue" di dokumen lama (AUDIT-KOTLIN-DOWNLOAD,
  FINAL-REVIEW-3, U1 N-02, LEDGER lama) perlu dikoreksi silang ke C5
  supaya gelombang berikut tidak mengulanginya — seperti yang sudah
  dilakukan B9 untuk DEX-AUDIT.
- Angka cargo test di LEDGER (136/0/20) sudah drift → 139/0/20 pada
  tree ini; ukur ulang tiap gelombang.
