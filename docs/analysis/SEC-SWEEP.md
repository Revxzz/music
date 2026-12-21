# Sapu Bug B2 — FR3 + Keamanan (S-01/S-02/S-05)

- **Tanggal:** 2026-12-21 WIB (~10:00–10:20 WIB)
- **Worker:** B2 (FR3 + keamanan), pass optimasi APK + sapu bug — satu gelombang datar, 8 worker paralel
- **Repo/branch:** `~/workspace/musictoday-rebuild`, `plan/rebuild-2026-12-20`
- **HEAD saat mulai:** `0d622ae` ("Finalisasi ringkasan fix pass Kotlin")
- **HEAD saat selesai:** `7ce8881` — HEAD BERUBAH di tengah kerja karena worker paralel lain commit ke branch yang sama (lihat §0). Semua vonis "di HEAD" di bawah diukur ulang pada working tree + HEAD akhir; bila suatu vonis mengacu pada `0d622ae`, disebut eksplisit.
- **Acuan yang dibaca:** `docs/analysis/FINAL-REVIEW-3.md`, `docs/analysis/SECURITY-AUDIT.md`, `docs/analysis/SECURITY-FIXES.md`, `docs/analysis/SEC-TLS-FOLLOWUP.md`, `docs/analysis/FIX-PASS-KOTLIN.md` (§3 butir 33).
- **Aturan yang dipatuhi:** Gradle TIDAK dijalankan (rusak di VM ini); tidak ada klaim kompilasi Kotlin hijau — ground truth adalah log CI. File larangan tidak disentuh (`core/src/api.rs`, `PlaybackService.kt`, `PlayerRepository.kt`, `MusicTodayApp.kt`, `MainActivity.kt`, `app/build.gradle.kts`, `core/Cargo.toml`, file tes, `LEDGER.md`, `docs/GRADLE-GATE-LOG.md`, `.github/`, keystore/secret). `cargo test` dijalankan untuk perubahan Rust (hasil §6).

## 0. Catatan gelombang paralel (penting untuk koordinator)

Empat commit worker lain mendarat di branch ini SELAMA sapu B2 berjalan
(`0d622ae` → `7ce8881`), plus diff tak-ter-commit worker B1 di 3 file.
Sapu ini TIDAK menimpa satu pun dari mereka; file yang saya ubah
 diverifikasi bersih (`git status`) sebelum diedit, dan diff saya hanya
berisi perubahan saya sendiri.

| Commit / diff | Isi | Dampak pada vonis B2 |
|---|---|---|
| `7043e92` | Audit dependensi APK: ui-tooling-preview ke debug, OkHttp 4.12.1, hapus room-testing | S-10 (OkHttp) TERTUTUP oleh worker lain — bukan oleh B2 |
| `18c1fec` | Pindah base URL API ke `https://yt.apime.cyou` | Domain proxy kini BARU. Dokumen lama (SECURITY-AUDIT, SECURITY-FIXES, SEC-TLS-FOLLOWUP, FINAL-REVIEW-3) masih menyebut `ytapi.apime.cyou` — itu kini basi; vonis S-01/S-02 di bawah memakai domain baru |
| `226b33d` | `[profile.release] strip = true` + draf R8 + ukur ulang anggaran APK | **FR3-15 TERTUTUP oleh worker lain** — bukan oleh B2 (B2 dilarang sentuh `core/Cargo.toml`) |
| `7ce8881` | Tunda startService + MediaController sampai setelah frame pertama | **FR3-16 sebagian TERTUTUP oleh worker startup** — bukan oleh B2 (B2 dilarang sentuh `MainActivity.kt`/`MusicTodayApp.kt`) |
| Diff tak-ter-commit B1 | `RustDownloadUrlProvider.kt` (return `url.trim()`), `NavGraph.kt` (encode id + navArgument), `MusicRepository.kt` | Bukan milik B2; tidak disentuh, tidak dinilai di sini |
| `977b1fb` (PlaybackService) | `markPlayingFromSession()` baru + pause kondisional di jalur error `onAddMediaItems` | Menutup SEPARUH butir 33 (divergensi resume dari notifikasi) — lihat §3 FR3-07 |
| `6ad5e5c` (B1) | FR3-11: B-2/B-3/B-4 **oleh worker FR3-11 (= B2)** + B-5 oleh B1 | **Perubahan Kotlin B2 untuk FR3-11 disapu ke commit ini** (B1 melakukan commit working-tree-wide; pesan commitnya mengakui "B-2/B-3/B-4 oleh worker FR3-11"). B2 TIDAK mengulang commit — kodenya utuh di commit ini, terverifikasi via `git show` |
| `c0edc83` (B1) | FR3-12: filter `songQueueTracks` **oleh worker FR3-12 (= B2)** + pemetaan ulang indeks tampil→antrean oleh B1 | Sama seperti di atas: perubahan B2 disapu ke commit ini; B1 melengkapi dengan perbaikan indeks yang WAJIB (lihat §3 FR3-12) |
| `15c1e74`, `efd1b7a`, `8b2767c`, `2968fcb` (B1 / tes regresi) | parseLrc tahan angka raksasa, `requireHttps` trim, encode id rute, laporan B1, tes regresi domain switch + audio SnapYT + fallback + seam sesi | Di luar cakupan B2; dicatat karena mendarat di branch yang sama. Tes regresi baru (`core/tests/audio_snapyt_client.rs`, `domain_switch_loopback.rs`, `fallback_domain.rs`) ikut terhitung di angka `cargo test` §6 |

Interferensi paralel lain: `cargo test` pertama B2 sempat gagal kompilasi
`tests/fallback_domain.rs` (file tes tak-ter-commit worker API, sedang
ditulis saat itu) dan tes `cache::eviction_removes_oldest` sempat gagal —
keduanya terbukti BUKAN dari perubahan B2: file tes eviction memakai
direktori tetap `/tmp/musictoday-cache-test-evict` yang dipakai bersama
oleh proses `cargo test` worker lain yang berjalan bersamaan (PID 10339,
terlihat di `ps`); tes yang sama lolos 3/3 saat dijalankan sendiri
(§6). Pelajaran untuk koordinator: **jangan jalankan `cargo test` dua
worker bersamaan di VM yang sama** — tes memakai `/tmp` tetap + `target/`
bersama dan bisa saling merusak hasil.

## 1. Ringkasan vonis

| Vonis | Jumlah | ID |
|---|---|---|
| DIPERBAIKI oleh B2 (commit §5) | 3 | FR3-13, FR3-11 (B-2/B-3/B-4), FR3-12 (B5) — perbaikan Kotlin B2 disapu ke commit B1 `6ad5e5c`/`c0edc83` (lihat §0); perbaikan Rust B2 di commit `ca5bd29` |
| DIPERBAIKI BERSAMA B1 (B1 melengkapi keputusan yang B2 tahan) | 2 | FR3-11 B-5 (B1: `fail()` melempar `CancellationException` untuk CANCELLED), FR3-12 B5-pemetaan-indeks (B1: tap memakai indeks antrean, bukan indeks tampil) |
| TERTUTUP SEPARUH oleh worker PlaybackService | 1 | Butir 33 — divergensi resume dari notifikasi ditutup `markPlayingFromSession()` (`977b1fb`); inti FR3-07 tetap terbuka |
| TERTUTUP di HEAD — sudah diperbaiki sebelum sapu ini (verifikasi §2) | 7 | FR3-01, FR3-02, FR3-03, FR3-04, FR3-05, FR3-06, FR3-09 (sebagian) |
| TERTUTUP oleh worker paralel lain selama sapu ini | 2 (+1 sebagian) | FR3-15, FR3-08 (parse; §3), FR3-16 (sebagian) |
| BUTUH KEPUTUSAN / PATCH WORKER LAIN — tidak dipaksakan | 6 | FR3-07 (+sisa butir 33), FR3-10, FR3-12 B6, FR3-14 (= S-01), S-01 pinning/platform-verifier, S-02 allowlist host |
| BUTUH LOG CI (Kotlin, tidak bisa diputus di VM ini) | semua perbaikan Kotlin §5 + FR3-03 | — |

## 2. Verifikasi FR3 yang sudah tertutup di HEAD `0d622ae` (tidak dikerjakan ulang)

| ID | Vonis | Bukti di HEAD |
|---|---|---|
| FR3-01 | ✅ TERTUTUP | `PlaybackService.kt:97` `.setCallback(SessionCallback(repository, executor))` 1 argumen; grep `onPlay\|onPlayFromMediaId\|RESULT_ERROR\|setCallback` hanya menemukan penyebutan di KDoc/komentar (`:23,66,90,94-95,232-233,279,306`), 0 sebagai kode. Rewrite Media3 commit `e572954` terverifikasi masih ada. |
| FR3-02 | ✅ TERTUTUP | `PlayerViewModel.kt:7` `import com.musictoday.data.smallThumbnail`, `:69` `coverUrl = smallThumbnail()?.url`. |
| FR3-03 | ✅ TERTUTUP (kode; eksekusi tetap butuh CI) | 5 titik diperiksa ulang: (a) `PlayerViewModelTest.kt:181` `fetchedAtUnix = 0uL` ada; grep `313u[^L]\|280u[^L]\|180u[^L]` di `app/src/test/` = 0 hasil; (b) `DownloadWorkerTest.kt:84,112,245` memakai `object : DownloadUrlProvider`; (c) `@RunWith(RobolectricTestRunner::class)` ada di `LibraryTest.kt:20` dan `LibraryViewModelTest.kt:35`. Sisa: 353 tes 0 dieksekusi — hanya CI yang bisa membuktikan lolos. |
| FR3-04 | ✅ TERTUTUP | `AndroidManifest.xml:34` `tools:node="remove"` pada `InitializationProvider`; KDoc pengaman `MusicTodayApp.kt:99-104`. |
| FR3-05 | ✅ TERTUTUP | Plugin `org.jetbrains.kotlin.plugin.compose` 2.1.0 diterapkan (`build.gradle.kts:5`, `app/build.gradle.kts:4`); grep `kotlinCompilerExtensionVersion` = 0 hasil. |
| FR3-06 | ✅ TERTUTUP | `app/build.gradle.kts:81` `implementation("androidx.core:core-ktx:1.13.1")`. |
| FR3-09 | ✅ TERTUTUP, kecuali 1 file | 71 file `docs/analysis/` ter-commit (termasuk `FINAL-REVIEW-3.md`, commit `8666c9f`). Sisa: `docs/GRADLE-GATE-LOG.md` termodifikasi +26 baris belum commit — file itu LARANGAN bagi B2, dicatat di sini untuk koordinator. |

## 3. FR3 yang diperbaiki atau diputuskan B2

### FR3-07 — Tidak ada `Player.Listener` di ExoPlayer → BUTUH PATCH WORKER PLAYBACKSERVICE (b)

- **Status di HEAD:** masih terbuka penuh untuk intinya. Grep `addListener|Player.Listener` di `app/src/main/java/com/musictoday/player/` = 0 hasil kode (hanya komentar `PlayerRepository.kt:310` + KDoc `resolveStreamForSession` yang mengakui keterbatasan ini). Satu-satunya `Player.Listener` di aplikasi ada di `MainActivity.kt:179` (MediaController, bukan ExoPlayer).
- **Perubahan paralel (bukan B2):** commit `977b1fb` (worker PlaybackService) menambahkan `PlayerRepository.markPlayingFromSession()` (`:353`, KDoc menegaskan "Ini BUKAN pengganti `Player.Listener` (FR3-07)") yang dipanggil `SessionPlayer.play()/setPlayWhenReady()` (`PlaybackService.kt:358-373`) — ini menutup SEPARUH butir 33 (resume dari notifikasi kini menyentuh `repository.playing`, jadi PlayerViewModel tidak memutar ulang lagu dari awal). `onPlayerError` tetap tidak diamati siapa pun; `playing` masih bisa tertinggal `true` bila sesi tidak memutar item yang sudah di-resolve. Patch di bawah tetap diperlukan.
- **Dampak yang sama seperti FR3-01:** `onPlayerError` (URL tak bisa dibuka, format tak didukung, jaringan putus) tidak masuk `playbackError`, tidak tampil ke user; `playing` bisa tertinggal `true`.
- **Mengapa tidak diperbaiki B2:** perbaikan menyentuh `PlayerRepository.kt` + `PlaybackService.kt` — keduanya milik worker PlaybackService (larangan eksplisit tugas ini).
- **Patch persis untuk worker PlaybackService** (ditulis di sini + di laporan koordinator):
  1. `PlaybackService.kt:207-228` (`ExoPlayerPlayer`, satu-satunya adapter ExoPlayer): pasang listener sekali saat adapter dibuat:
     ```kotlin
     init {
         exoPlayer.addListener(object : Player.Listener {
             override fun onPlayerError(error: PlaybackException) {
                 onPlayerError?.invoke(error)
             }
             override fun onIsPlayingChanged(isPlaying: Boolean) {
                 onPlayingChanged?.invoke(isPlaying)
             }
             override fun onPlaybackStateChanged(state: Int) {
                 if (state == Player.STATE_ENDED) onEnded?.invoke()
             }
         })
     }
     ```
     dengan tiga callback konstruktor `(onPlayerError: ((PlaybackException) -> Unit)?, onPlayingChanged: ((Boolean) -> Unit)?, onEnded: (() -> Unit)?)` — atau, lebih rapi, tambah ke interface `Player` (`PlayerRepository.kt:13-30`) dua metode default no-op `setErrorListener` / `setPlayingChangedListener` supaya fake di tes tetap kompilasi.
  2. `PlayerRepository.kt`: sambungkan `onPlayerError` → `playbackError` (aliran yang sudah diamati `PlayerViewModel`), `onIsPlayingChanged` → sinkronkan field `playing`, `onEnded` → sinyal auto-advance (pengganti STATE_ENDED dari Activity, menutup juga C3).
  3. Lokasi pembuatan engine tidak berubah: `PlaybackService.getEngine` (`:165`) tetap satu-satunya tempat `ExoPlayer.Builder(...).build()`.
- **Butir 33 FIX-PASS-KOTLIN (keterbatasan rewrite PlaybackService)** — SEPARUH TERTUTUP oleh `977b1fb`, separuh tetap bagian dari FR3-07: divergensi resume-dari-notifikasi kini ditutup `markPlayingFromSession()`; yang tersisa adalah `repository.playing` bisa tertinggal `true` bila sesi tidak memutar item yang sudah di-resolve. Hanya `Player.Listener` yang menutup sisanya. KDoc `PlayerRepository.kt:320-335,349-353` sudah mendokumentasikan ini dengan jujur.

### FR3-08 — Live memburuk (13/5) → PARSE TERTUTUP (`beea47e`); TES LIVE PIN SHAPE BARU KINI GAGAL (butuh keputusan tes)

- **Parse:** TERTUTUP. Commit `beea47e` adalah ancestor HEAD; `models.rs:113-118` `AudioFormat.itag: Option<u32>` + komentar SnapYT. Error `invalid type: null, expected u32` tidak bisa terulang untuk field ini.
- **Angka 13/5 basi:** `README.md:18,96,101,171,175` + `LEDGER.md:879,930-955` masih mengutip pengukuran ~01:58 WIB (SEBELUM `beea47e` 02:14 WIB). Jangan jadikan 13/5 sebagai fakta saat ini. (LEDGER.md larangan bagi B2 — tidak diperbarui di sini.)
- **Pengukuran live baru oleh B2 (2026-12-21 ~10:11–10:17 WIB, `cargo test --no-fail-fast -- --ignored`, durasi total ~325 dtk karena satu tes TTL 301 dtk): 19 lolos, 1 gagal dari 20 tes live.** Rincian: `api_domain_switch` 2/2, `bridge` 5/6, `bridge_cache` 1/1, `live_api` 2/2 (`live_home_search_audio_lyrics`, `live_detail_moods_and_download`), `live_filters` 4/4, `local_fallback` 4/4, `search_cache` 1/1. Satu-satunya gagal adalah `live_bridge_audio_returns_fresh_stream` (lihat bawah). Catatan: `live_local_home_search_audio` dan `live_fallback_search_and_audio_when_ytapi_dead` LOLOS kali ini — audio Lokal (F2) memang intermiten, bukan mati permanen; jangan simpulkan dari satu run.
- **Gagal live baru (deterministik, 2× ulangan):** `tests/bridge.rs:188` `live_bridge_audio_returns_fresh_stream` — `assert_eq!(audio.best.itag, None)` gagal, `left: Some(251)`. Artinya proxy (kini `yt.apime.cyou`) SAAT INI mengembalikan bentuk LAMA (Opus itag 251), bukan bentuk SnapYT-MP3 (itag null, `audio/mp3`, expiry 3600) yang dipatok tes itu. Parsing produksi TETAP LOLOS (itag `Option<u32>` menerima keduanya) — yang gagal hanya assertion tes yang mengunci satu bentuk. Lagu yang sama (`BLQPNaBklGA`) gagal 2×, jadi bukan flake satu kali.
- **Keputusan yang dibutuhkan (bukan perbaikan B2 — file tes larangan):** longgarkan tes itu agar menerima KEDUA bentuk yang sah (Opus 251 / 21540 dtk ATAU MP3 null / 3600 dtk), atau kunci ulang ke bentuk yang sedang disajikan proxy dan catat bahwa proxy bisa berpindah bentuk tanpa pemberitahuan (skenario SEC-PROXY-TRUST §3.6 — terbukti benar 2× dalam sehari: 02:09 WIB MP3, ~10:15 WIB Opus lagi).
- **Yang lolos live saat pengukuran B2 (19):** `live_bridge_audio_carries_fetch_time`, `live_bridge_audio_invalid_id_is_api_error`, `live_bridge_home_and_search`, `live_bridge_explore_and_charts`, `live_bridge_song_lyrics_download`, `live_home_search_audio_on_new_domain`, `live_song_lyrics_download_on_new_domain`, `live_bridge_home_second_call_served_from_cache`, `live_home_search_audio_lyrics`, `live_detail_moods_and_download`, `live_search_filter_songs/albums/artists/playlists`, `live_both_dead_returns_clear_error_not_panic`, `live_fallback_home_when_ytapi_dead`, `live_fallback_search_and_audio_when_ytapi_dead`, `live_local_home_search_audio`, `search_is_fetched_again_after_ttl_expires` (lihat §6 untuk tally lengkap).

### FR3-10 — `setSleepTimer` mati + `close()` mati + ExoPlayer tak pernah di-release → SEBAGIAN TERTUTUP BY DESIGN, sisa (b)

- **Sleep timer dari UI BERFUNGSI (tertutup):** `PlayerScreen.kt:166,177` → `PlayerViewModel.setSleepTimer` (`:742-746`) → `PlayerRepository.setSleepTimer` (`:617`) → pause + `onElapsed` (UI menghapus penanda timer). Rantai ini utuh di HEAD.
- **Sisa 1 — `PlaybackService.setSleepTimer` (`:125-126`) tanpa pemanggil (b):** wrapper ini (`repository.setSleepTimer(minutes) { stopSelf() }`) tidak dipanggil siapa pun di `app/src/main/`. Akibatnya keluhan FR3-10 yang tersisa masih benar dari sisi perilaku: timer habis dari UI hanya `pause()`, service/notifikasi TETAP ADA (tidak `stopSelf()`). Perbaikan butuh worker PlaybackService: sambungkan wrapper ini ke jalur UI (mis. ViewModel memanggil service lewat callback yang sudah ada `onPlaybackStarted`, atau service mengamati timer repository) ATAU hapus wrapper + perbarui KDoc `:124`. B2 tidak bisa memperbaikinya (file larangan).
- **Sisa 2 — `PlayerRepository.close()` (`:431`) mati (tertutup by design):** hanya memanggil `shutdownTimers()`; `PlaybackService.onDestroy` (`:103-116`) memanggil `shutdownTimers()` langsung + `mediaSession?.release()`. KDoc service menjelaskan keputusan ini: mesin process-scoped, sengaja tidak dilepas. `close()` adalah alias redundan — biarkan atau hapus atas keputusan worker PlaybackService.
- **Sisa 3 — `exoPlayer.release()` tidak pernah dipanggil (tertutup by design):** hanya muncul di komentar (`PlaybackService.kt:40,114-115`) yang justru MELARANG mengganti `onDestroy` dengan `close() + release()`. Keputusan desain yang didokumentasikan (mesin bersama UI + service); bukan bug untuk sapu ini.

### FR3-11 — Jalur unduhan B-2–B-5 → DIPERBAIKI B-2/B-3/B-4; B-5 BUTUH KEPUTUSAN PRODUK (b)

Perubahan di `app/src/main/java/com/musictoday/player/DownloadWorker.kt`
(ground truth kompilasi = log CI; Gradle tidak bisa jalan di VM ini):

| Butir | Vonis | Perbaikan / alasan |
|---|---|---|
| B-2 — pembatalan coroutine tidak mencatat CANCELLED, tidak menghapus parsial | ✅ DIPERBAIKI | `catch (CancellationException)` di `doWork()` kini memanggil `fail(songId, targetFile, CANCELLED)` di dalam `withContext(NonCancellable)` SEBELUM `throw e` (import `NonCancellable` ditambah). Baris DB tidak lagi macet DOWNLOADING; parsial dihapus. `Result` dari `fail()` sengaja dibuang — WorkManager mencatat pembatalan dari exception yang dilempar ulang (I10 tetap berlaku). Sesuai KDoc kelas yang sudah menjanjikan "gagal / dibatalkan → file parsial dihapus dan status dicatat FAILED / CANCELLED". |
| B-3 — `fail()` jalur provider-gagal hardcode `.opus`; COMPLETED `.mp3` tertimpa FAILED | ✅ DIPERBAIKI (bagian kehilangan data) | Guard `complete` di `fail()` kini memakai file yang dicatat baris DB (`existing.filePath`, `DownloadEntity.kt:18,40`) bila ada dan masih ada di disk, bukan tebakan `targetFile` pemanggil. Bila lengkap via `filePath` sementara `targetFile` menunjuk file lain, `targetFile` dihapus sebagai parsial basi. Bila TIDAK lengkap, semua parsial yatim `"$safeId.*"` di direktori yang sama ikut dihapus (bukan hanya tebakan `.opus`) — dengan guard `stem.isNotBlank()` agar `safeId` kosong (S-07) tidak menghapus file lain (prefix `"."` akan mencocokkan semua file bertitik). |
| B-4 — resume 206 tidak memvalidasi `Content-Range`; `contentLength() == -1` merusak `totalSize` | ✅ DIPERBAIKI | Blok `totalSize` ditulis ulang: baca header `Content-Range` (`bytes <start>-<end>/<total>`); total pakai angka header bila bisa di-parse, else `downloadedSize + contentLength` bila `>= 0`, else `0` (progres 0, bukan lompat ke 100%). Bila `start` eksplisit != `downloadedSize`: `start == 0` → hapus parsial + mulai segar (`rangeIgnored = true`, blok M11 yang sudah ada me-reset baris DB); `start` lain → `fail(FAILED)` daripada append merusak file. Header hilang/rusak = tidak bisa divalidasi (perilaku lama), bukan gagal. |
| B-5 — `fail()` selalu `Result.failure()`, bahkan untuk CANCELLED | ✅ DIPERBAIKI OLEH B1 (bukan B2) — `6ad5e5c` | B1 memutuskan yang B2 tahan: `fail()` kini melempar `CancellationException("Unduhan $songId dibatalkan")` bila `status == CANCELLED`, supaya CoroutineWorker mencatat CANCELLED (bukan FAILED). Koherensi dengan B-2 B2 diverifikasi: komentar B1 di `fail()` menyebut eksplisit "Aman terhadap perbaikan FR3-11 B-2: catch CancellationException di doWork() memanggil fail(CANCELLED) lalu melempar ulang — bila fail() melempar duluan, hasilnya sama (pembatalan tetap sampai ke WorkManager)". Berlaku juga untuk jalur `isStopped` di loop baca + catch IOException/Exception (bila `isStopped`, `fail(CANCELLED)` kini melempar, bukan mengembalikan `Result.failure()`). |
| B-2/B-3/B-4 — catatan komposisi | — | Perbaikan B2 + tambahan B-5 B1 hidup berdampingan di `DownloadWorker.kt` yang sama (commit `6ad5e5c`). B2 memverifikasi via `git show`: kode B2 utuh, tidak diubah B1. |

### FR3-12 — Antrean album/playlist tak terfilter + antrean sekali-pakai hilang → B5 DIPERBAIKI; B6 BUTUH KEPUTUSAN DESAIN (b)

- **B5 ✅ DIPERBAIKI (bersama B1):** `AlbumScreen.kt:53` dan `PlaylistScreen.kt:53` kini memakai `songQueueTracks(album/playlist.tracks)` (`PlayerViewModel.kt:77-78`, sudah memfilter `::isSongItem`) — seragam dengan Artist/Home/Search. Import `toQueueTrack` diganti `songQueueTracks` di kedua file; grep memastikan 0 sisa pemakaian `toQueueTrack` di keduanya. Item non-lagu (video) tidak lagi masuk antrean.
  - **Koreksi penting dari B1 (commit `c0edc83`, "Filter songQueueTracks oleh worker FR3-12; B1 melengkapi…"):** filter saja TIDAK CUKUP — `tracks` yang terfilter membuat indeks tampil ≠ indeks antrean, sehingga tap track setelah item non-lagu akan memutar lagu yang salah. B1 menambahkan pemetaan ulang di `onClick` kedua layar: baris non-lagu tidak memutar apa-apa (`if (isSongItem(track))`), dan indeks antrean dihitung sebagai `album/playlist.tracks.take(index).count(::isSongItem)` (benar juga bila id lagu duplikat). Versi filter-saja B2 tanpa ini akan memperkenalkan bug tap-salah-lagu; perbaikan lengkap = filter B2 + pemetaan indeks B1.
- **B6 ❌ TIDAK DIPERBAIKI — butuh keputusan desain (b):** `PendingQueueState.take()` (`NavGraph.kt:130-149`) mengosongkan antrean setelah satu ambil; MiniPlayer (`MainActivity.kt:224-228`) + pemulihan back-stack bernavigasi tanpa menyentuh `pendingQueue`. Repository SEBENARNYA masih menyimpan antrean (`PlayerViewModel.init` memanggil `player.setQueue`, `PlayerRepository` memegang `queueIds`/`orderPos`) — jadi perbaikan kecil yang mungkin adalah ViewModel memakai antrean repository bila `pendingQueue` kosong. Tapi itu mengubah perilaku init `PlayerViewModel` yang dikunci 53 tes + menyangkut keputusan produk (antrean lama dipertahankan vs antrean segar saat buka dari MiniPlayer). Diluar keberanian sapu kecil; serahkan ke koordinator + pemilik PlayerViewModel.

### FR3-13 — URL stream jalur Lokal tidak divalidasi `https` → ✅ DIPERBAIKI (F-01)

- **Perubahan di `core/src/local.rs` (milik B2):** helper baru `require_https_stream_url` (kembaran leksikal `require_https_url` di `models.rs:423-446` — aturan sama persis: skema `https`, `://`, host tak kosong, tanpa spasi/karakter kontrol, pesan error memotong URL 80 karakter) + pemanggilan di `parse_player_response` tepat setelah `best` dipilih: `require_https_stream_url(&best.url, "player best.url")?` — respons ditolak seluruhnya, tanpa fallback diam-diam (konsisten dengan `parse_audio`/`parse_download`).
- **Mengapa diduplikasi, bukan dipakai ulang:** `require_https_url` di `models.rs` adalah `fn` privat dan `models.rs` di luar file yang boleh B2 ubah. Duplikasi dicatat di komentar helper (bila allowlist host diterapkan suatu hari, kedua tempat harus disatukan).
- **Bukti:** `cargo check` lolos; `rustfmt --check src/local.rs` bersih; `cargo test` penuh hijau (§6). Tes khusus (2 tes R-05: `player_rejects_http_best_url` / `player_accepts_https_best_url`) TIDAK ditambahkan — file tes yang sudah ada adalah larangan bagi B2. Tes itu tetap harus ditulis pemilik tes (lihat §7).
- **Sisa pertahanan berlapis (R-05 butir 3) — patch untuk worker PlaybackService, B2 tidak boleh edit `PlayerRepository.kt`:** di `PlayerRepository.resolveStream` (`:359-360`, saat ini hanya `require(info.url.isNotBlank())`), tambah tepat setelahnya:
  ```kotlin
  // S-05 / FR3-13 (R-05 butir 3): tolak cleartext sebelum ke ExoPlayer —
  // menutup celah untuk SEMUA sumber URL (ytapi + Lokal + prefetch).
  val urlHost = info.url.trim().substringAfter("https://", "")
  require(info.url.trim().startsWith("https://", ignoreCase = true) &&
      urlHost.isNotEmpty() && !urlHost.startsWith("/")) {
      "URL stream bukan https untuk $songId"
  }
  ```

### FR3-14 — S-01 perilaku TLS di perangkat tidak berubah → BUTUH KEPUTUSAN MALIK (b)

- Sama dengan S-01 di §4. Tidak ada yang diperbaiki B2 (pinning / platform-verifier butuh ruling Malik, R-02/R-03).

### FR3-15 — Profil release Rust → ✅ TERTUTUP OLEH WORKER LAIN

- Commit `226b33d` (selama sapu ini): `[profile.release] strip = true` (`core/Cargo.toml:66-67`) + draf R8 + ukur ulang anggaran di `docs/analysis/R8-STRIP-MEASURE.md`. B2 dilarang sentuh `core/Cargo.toml`, jadi ini bukan perbaikan B2 — hanya dicatat tertutup. Sisa dari rekomendasi lama (`lto = "fat"`, `codegen-units = 1`) tidak diterapkan di commit itu; tetap butuh ukur APK pertama (tugas ukur, bukan sapu ini).

### FR3-16 — Cold start → SEBAGIAN TERTUTUP OLEH WORKER STARTUP (b untuk sisa)

- Commit `7ce8881` (selama sapu ini): `startService(PlaybackService)` tidak lagi sebelum `setContent` — ditunda lewat `LaunchedEffect` + `withFrameNanos` setelah frame pertama (`MainActivity.kt:113-114,138-145`); MediaController baru dibangun saat lagu pertama dibuka. Detail + rencana ukur di `docs/analysis/COLDSTART-RAM.md`.
- **Sisa untuk worker startup / keputusan:** init Rust core tetap sinkron di `MusicTodayApp.onCreate` (didokumentasikan alasannya di commit itu); splash screen (`installSplashScreen` / `windowSplashScreenBackground`) — B2 tidak menemukan jejaknya di diff `7ce8881` (hanya `MainActivity.kt` + `MusicTodayApp.kt` + dok). Perlu konfirmasi pemilik startup apakah splash sudah / akan ditambahkan; dampaknya baru terukur setelah APK pertama ada.

## 4. Keamanan S-01 / S-02 / S-05

### S-01 — Model kepercayaan TLS Rust → TETAP TERBUKA PENUH, butuh keputusan Malik (R-02/R-03/R-01/R-04)

Verifikasi ulang di HEAD akhir (tidak ada yang berubah sejak SEC-TLS-FOLLOWUP):

| Butir | Status | Bukti |
|---|---|---|
| Komentar `Cargo.toml` jujur (trust = webpki-roots, bukan Android store) | ✅ Sudah (Fix Pass 3) | `core/Cargo.toml:20-37` |
| Tidak ada bypass verifikasi TLS | ✅ Terverifikasi | grep `danger\|NoVerifier\|accept_invalid` di `core/src/`, `app/src/` = 0 di kode produksi |
| Certificate pinning (SPKI) | ❌ Belum — **butuh keputusan Malik (R-02)** | Tidak ada pin di repo mana pun (grep `pin` hanya menemukan `pin-project-lite` di lockfile + kata "pinned" soal bentuk field di `models.rs:2` — bukan pinning TLS). JANGAN diimplementasikan sapu ini, sesuai instruksi + SEC-TLS-FOLLOWUP R-02: pin mengunci aplikasi ke kunci proxy saat ini; operator tak dikenal bisa rotasi tanpa pemberitahuan → aplikasi mati total sampai rilis darurat. Keputusan yang ditunggu: pin ya/tidak, pin primer + cadangan, hanya `yt.apime.cyou` (bukan `*.googlevideo.com` yang berotasi agresif). |
| `rustls-platform-verifier` | ❌ Belum — **butuh keputusan Malik (R-03)** | Tidak ada di `Cargo.toml`/`Cargo.lock`. Butuh Gradle (blokir) + init JNI + ProGuard `-keep` — tidak bisa dikerjakan sapu ini apa pun keputusannya. |
| Uji TLS di HP nyata (R-01, wajib sebelum rilis) | ❌ Belum pernah | Tidak ada dokumen hasil uji perangkat di repo |
| Jadwal pembaruan `webpki-roots` (R-04) | ❌ Belum ada | `webpki-roots 1.0.12` beku di `Cargo.lock` (`name = "webpki-roots"`, `version = "1.0.12"`); tanpa jadwal, root dicabut tetap dipercaya sampai ada update + rebuild + rilis |
| Network Security Config | ❌ Tidak ada file NSC | Tidak ada `res/xml/`, tidak ada `android:networkSecurityConfig` di manifest; yang berlaku hanya default platform + `usesCleartextTraffic=false` (manifest :19) — dan NSC tetap tidak mengikat jalur Rust |

### S-02 — Kepercayaan penuh pada proxy + SnapYT → SEBAGIAN TERTUTUP, sisa butuh keputusan

| Butir | Status | Bukti |
|---|---|---|
| Batas body JSON 10 MB (Fix Pass 4) | ✅ Tertutup | `core/src/body_limit.rs:36` `MAX_RESPONSE_BODY_BYTES = 10 MiB`; dipakai `core/src/api.rs:274` (semua GET ytapi) + `core/src/local.rs:176` (semua POST Innertube) |
| `.https_only` kondisional di kedua builder reqwest | ✅ Tertutup | `core/src/api.rs:102-116`, `core/src/local.rs:130-136` (kondisional pada skema base — sah, base dikontrol kode; mock loopback `http://127.0.0.1` tetap hidup) |
| Validasi `https` URL hasil server (ytapi) | ✅ Tertutup | `models.rs:508` (audio), `:597,599` (download); `RustDownloadUrlProvider.requireHttps` (+ perbaikan trim oleh worker B1, diff tak-ter-commit — bukan B2) |
| Validasi `https` URL stream Lokal | ✅ **Tertutup oleh B2** | FR3-13 di atas |
| Allowlist host URL server | ❌ Belum — **butuh keputusan / pemetaan host** | Alasan penundaan di SECURITY-FIXES.md tetap sah: host SnapYT tidak stabil/terdokumentasi (`www.snapyt.app`, `redirector.googlevideo.com` hanya sampel). Allowlist yang salah mematikan fitur. Yang ditegakkan: skema harus `https`. |
| Pinning `yt.apime.cyou` | ❌ Belum — R-02, lihat S-01 | Pinning tidak melindungi dari operator proxy itu sendiri (operator memegang kunci privat yang sah) |
| Risiko operator tak dikenal | ⚠️ Keputusan sadar (ruling F2) | Didokumentasikan SECURITY-FIXES.md § S-02. **Catatan domain:** semua dokumen lama menyebut `ytapi.apime.cyou`; sejak commit `18c1fec` base URL produksi adalah **`https://yt.apime.cyou`** (`core/src/api.rs:16`). Dokumen lama basi soal domain — jangan pakai domain lama untuk allowlist/pinning kelak. |
| Perilaku proxy berubah tanpa pemberitahuan | ⚠️ Terbukti 2× sehari | 02:09 WIB bentuk MP3 (itag null) → ~10:15 WIB bentuk Opus lagi (itag 251) — lihat FR3-08. Ini skenario SEC-PROXY-TRUST §3.6 yang disebut "paling mungkin" |

### S-05 — URL tanpa validasi + redirect → JALUR RUST TERTUTUP PENUH; sisa Kotlin = patch worker lain

| Jalur | Status | Bukti |
|---|---|---|
| `parse_audio` / `parse_download` (ytapi) | ✅ Tertutup (Fix Pass 3) | `require_https_url` di `models.rs:508,597,599`; tes Rust 5/5 di `security_url_validation.rs` (lolos di run §6) |
| `parse_player_response` (Lokal) | ✅ **Tertutup oleh B2** | FR3-13 di atas |
| `RustDownloadUrlProvider.requireHttps` (Kotlin) | ✅ Tertutup (Fix Pass 3 + trim B1) | `requireHttps` menolak `http://`; worker B1 menambahkan `return url.trim()` (diff tak-ter-commit) |
| `PlayerRepository` → ExoPlayer | ❌ Belum — **patch di FR3-13** (worker PlaybackService) | `:359-360` hanya `require(isNotBlank())` |
| Tes redirect https→http runtime (D-02) | ❌ Belum ada | Grep `redirect` di `core/tests/` hanya menemukan komentar + nama host fixture. Butuh server TLS di tes atau uji perangkat (R-01 butir 3b / R-06) |
| `https_only` tanpa syarat | ❌ Sengaja tidak (keputusan sah) | Kondisional sudah benar; jangan diubah |

## 5. Commit B2

| # | Commit | Isi |
|---|---|---|
| 1 | `ca5bd29` | `core/src/local.rs`: validasi https URL stream Lokal (FR3-13/S-05) — commit B2 |
| 2 | `6ad5e5c` + `c0edc83` (oleh B1) | Perbaikan Kotlin B2 disapu ke sini: `DownloadWorker.kt` (FR3-11 B-2/B-3/B-4) + `AlbumScreen.kt`/`PlaylistScreen.kt` (FR3-12 B5) + pelengkap B1 (B-5 throw, pemetaan indeks tap). B2 tidak membuat commit terpisah untuk file-file ini karena sudah ter-commit utuh |
| 3 | `bf574b1` | Dokumen ini (`docs/analysis/SEC-SWEEP.md`) |

Pesan commit Bahasa Indonesia singkat, dikelompokkan per atas. File yang
diubah B2 HANYA: `core/src/local.rs`, `app/src/main/java/com/musictoday/player/DownloadWorker.kt`,
`app/src/main/java/com/musictoday/ui/detail/AlbumScreen.kt`,
`app/src/main/java/com/musictoday/ui/detail/PlaylistScreen.kt`,
`docs/analysis/SEC-SWEEP.md` (baru).

## 6. Bukti eksekusi

- `cargo check` (lib): lolos — `Finished dev profile` (perubahan `local.rs` kompil).
- `rustfmt --check src/local.rs`: bersih.
- `cargo test` penuh (working tree saat run, termasuk file tes tak-ter-commit worker API — `api_domain_switch.rs`, `audio_snapyt_client.rs`, `domain_switch_loopback.rs`, `fallback_domain.rs`): **136 lolos, 0 gagal, 20 ignored** (angka lama di HEAD `0d622ae` adalah 121/0/18; selisih +15 lolos/+2 ignored berasal dari file tes worker API, bukan dari B2).
- Gangguan paralel yang terdokumentasi: run pertama gagal kompilasi `tests/fallback_domain.rs` (file sedang ditulis worker lain) + `cache::eviction_removes_oldest` gagal sekali (direktori `/tmp` tetap dipakai bersama proses `cargo test` worker lain, PID 10339); eviction lolos 3/3 saat dijalankan sendiri; run penuh kedua hijau.
- **Live (`cargo test --no-fail-fast -- --ignored`, 2026-12-21 ~10:11–10:17 WIB, ~325 dtk): 19 lolos, 1 gagal dari 20 tes live.**
  - `api_domain_switch`: 2/2 (`live_home_search_audio_on_new_domain`, `live_song_lyrics_download_on_new_domain`)
  - `bridge`: 5/6 — gagal hanya `live_bridge_audio_returns_fresh_stream` (`bridge.rs:188`, itag `Some(251)` vs ekspektasi `None` — lihat FR3-08)
  - `bridge_cache`: 1/1 (`live_bridge_home_second_call_served_from_cache`)
  - `live_api`: 2/2 (`live_home_search_audio_lyrics`, `live_detail_moods_and_download`)
  - `live_filters`: 4/4 (songs/albums/artists/playlists)
  - `local_fallback`: 4/4 (`live_both_dead_returns_clear_error_not_panic`, `live_fallback_home_when_ytapi_dead`, `live_fallback_search_and_audio_when_ytapi_dead`, `live_local_home_search_audio`)
  - `search_cache`: 1/1 (`search_is_fetched_again_after_ttl_expires`, 301 dtk — tes TTL, durasi wajar)

## 7. Yang masih butuh orang lain (koordinator / Malik / CI)

**Butuh keputusan Malik:**
1. R-02 pinning SPKI untuk `yt.apime.cyou` (ya/tidak, pin primer + cadangan) — S-01/S-02.
2. R-03 `rustls-platform-verifier` (ya/tidak; alternatif/complement R-02) — S-01.
3. R-04 jadwal pembaruan `webpki-roots` (murah; tetapkan di release checklist) — S-01.
4. Allowlist host URL server (ya/tidak; butuh pemetaan host SnapYT dari sampel live dulu) — S-02.
5. FR3-12 B6: antrean lama dipertahankan saat buka player dari MiniPlayer/back-stack, atau antrean segar.
6. FR3-10 sisa 1: sambungkan `PlaybackService.setSleepTimer` (stopSelf saat timer habis) ke jalur UI, atau hapus wrapper + perbarui KDoc.

**Butuh worker lain:**
- Worker PlaybackService: patch FR3-07 (§3, kode persis) + patch R-05 Kotlin di `resolveStream` (§3 FR3-13) + putuskan nasib `close()` / `PlaybackService.setSleepTimer`.
- Pemilik tes: 2 tes R-05 untuk `parse_player_response` (`player_rejects_http_best_url`, `player_accepts_https_best_url`) di `core/tests/security_url_validation.rs`; longgarkan `live_bridge_audio_returns_fresh_stream` agar menerima kedua bentuk audio proxy (Opus 251 / MP3 null) — FR3-08.
- Worker startup: konfirmasi splash screen FR3-16 (sudah / akan).
- Koordinator: commit-kan `docs/GRADLE-GATE-LOG.md` (+26 baris, FR3-09 sisa) + perbarui `README.md`/`LEDGER.md` soal angka live 13/5 yang basi (LEDGER larangan bagi B2); jangan jalankan `cargo test` dua worker bersamaan (interferensi `/tmp` + `target/`).

**Butuh log CI (Gradle — tidak bisa di VM ini):**
- `./gradlew :app:assembleDebug` + `:app:testDebugUnitTest` untuk SEMUA perbaikan Kotlin B2 (§3 FR3-11/FR3-12) + FR3-03 (353 tes, 0 dieksekusi sampai saat ini) + 8 butir BUTUH-LOG-CI di FIX-PASS-KOTLIN §2 (KSP Room, tipe unsigned UniFFI, Robolectric vs SDK 35, determinisme urutan favorit).
- Tes perangkat R-01 (TLS di HP nyata: `yt.apime.cyou`, `music.youtube.com`, `www.youtube.com`, `*.googlevideo.com`, perilaku CA pengguna, redirect downgrade) — wajib sebelum rilis pertama.
- Ukur APK pertama (strip sudah diterapkan `226b33d`) sebelum memutuskan N6 / `lto`.

## 8. Yang TIDAK dilakukan (sengaja)

- Certificate pinning (S-01/S-02) — butuh keputusan Malik (R-02).
- `rustls-platform-verifier` — butuh keputusan Malik (R-03).
- Allowlist host — butuh pemetaan host resmi (S-02).
- Ubah base URL / domain apa pun — `core/src/api.rs` larangan; migrasi ke `yt.apime.cyou` sudah dilakukan worker API (`18c1fec`).
- Edit `PlaybackService.kt` / `PlayerRepository.kt` / `MusicTodayApp.kt` / `MainActivity.kt` / `core/Cargo.toml` / `app/build.gradle.kts` / file tes / `LEDGER.md` / `docs/GRADLE-GATE-LOG.md` — semua larangan; perbaikannya ditulis sebagai patch persis di §3.
- Diagnosis Gradle — tidak diulang (blokir total masih berlaku).
- Tidak ada secret/keystore yang dibaca atau ditulis.
