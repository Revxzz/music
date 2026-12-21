# Final Review — Rebuild MusicToday (agen #25, reviewer independen)

- **Tanggal review:** 2026-12-20 (malam WIB)
- **Reviewer:** Final Reviewer (agen #25), fresh eyes, read-only terhadap kode
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD yang direview:** `ed5bd80` — "Task 6 prep: scripts/measure-apk.sh (APK <=5MB budget check; cold start/RAM need device)"
- **Ruang lingkup:** HANYA kode yang sudah ter-commit di HEAD. Working tree saat review
  berisi banyak modifikasi uncommitted (agen lain masih bekerja) — **tidak direview**,
  sesuai instruksi.
- **Acuan:** `docs/PLAN.md`, `docs/API-CONTRACT.md`, `LEDGER.md`, `docs/analysis/BUG-LIST.md`,
  `docs/analysis/RATING-ANALYSIS.md`. Catatan: **`docs/analysis/REVISION-LOG.md` yang
  diminta dalam paket kerja TIDAK ADA di HEAD** — yang ada hanya
  `docs/analysis/REVISION-CANDIDATES.md`. Jadi tidak ada revision log yang bisa diverifikasi;
  klaim revisi hanya bisa dicek lewat LEDGER dan kode.

## Batas metode (jujur)

- **Gradle TIDAK dijalankan** (dilarang untuk agen ini) dan **`gradlew` tidak ada di repo**,
  jadi tidak ada satu pun klaim kompilasi/tes Kotlin yang bisa saya verifikasi independen.
  Semua verdict "TERTUTUP" di bawah ini adalah **verifikasi level kode** (kode yang
  memperbaikinya ada dan konsisten), BUKAN bukti runtime — kecuali dinyatakan lain.
- **`cargo` tidak tersedia di VM ini** (`cargo: command not found`), jadi klaim tes Rust
  di LEDGER (26 passed, live tests) **tidak saya jalankan ulang**; saya hanya memverifikasi
  keberadaan tes + implementasinya di kode.
- Hanya yang saya buktikan dari kode HEAD yang saya laporkan sebagai fakta. Dugaan tanpa
  bukti dipisah di §5 dan diberi label **DUGAAN**.

## Ringkasan eksekutif

- **Bug lama (BUG-LIST):** dari 3 Critical → **0 masih terbuka** (semua tertutup di level
  kode). Dari 10 Important → **3 TERBUKA (I5, I7, I8) + 2 SEBAGIAN (I6, I9)**.
  Dari 15 Minor → **13 TERBUKA + 1 SEBAGIAN (M6)**; hanya M13 yang tertutup.
- **Temuan baru:** **2 Critical, 5 Important, 4 Minor** (§3). Yang paling berat:
  layar-layar Task 5B/5C **sudah ditulis tapi tidak pernah di-wire ke NavGraph**
  (N1), dan **tidak ada sama sekali UI Library** (favorit/riwayat/playlist/unduhan) (N2).
  Artinya aplikasi di HEAD **tidak bisa dipakai ujung-ke-ujung**: tap lagu di Home/Search
  hanya menampilkan placeholder.
- **Keputusan: BELUM SIAP lanjut ke Task 6/7.** Yang harus diperbaiki dulu ada di §4
  (fix pass). Task 6 (pengukuran) bahkan **tidak bisa dijalankan** saat ini: tidak ada
  APK (Gradle terblokir), tidak ada `.so` x86_64 untuk emulator, dan `.so` arm64 saja
  sudah melampaui anggaran APK ≤5 MB (N6).

---

## 1. Review per modul — kesesuaian dengan PLAN + kontrak API

### 1.1 Rust core (`core/src/api.rs`, `models.rs`, `cache.rs`)

Sesuai PLAN Task 2 dan kontrak API, dengan deviasi di bawah.

| Aspek | Status | Bukti |
|---|---|---|
| 14 endpoint kontrak (13 musik + download) | ✅ Ada semua di `api.rs` | `home/explore/charts/search/song/audio/lyrics/album/artist/playlist/moods/mood/download` — `core/src/api.rs` |
| Browser UA + tanpa API key | ✅ | `api.rs:13-16` (`USER_AGENT` Chrome Android), tidak ada header auth |
| `lyrics()` wajib artist+title | ✅ | `api.rs:125-133` mengirim ketiganya |
| Timeout 15 dtk (I4) | ✅ | `api.rs:33-36` `.timeout(Duration::from_secs(15))` |
| Cache TTL 1 jam home/explore/charts/moods/detail | ✅ | `api.rs:88-96`, `get_cached_q`, `CACHE_TTL_SECS = 3600` (`api.rs:20`) |
| Audio tidak di-cache | ✅ | `api.rs:111` komentar + `audio()` pakai `get_json` langsung |
| Download tidak di-cache, default Opus 71 kbps | ✅ | `api.rs:188-196`, `models.rs: select_audio_format` |
| Retry/backoff 429/5xx (kontrak: "Task 2 harus menangani 429 dengan backoff") | ❌ TIDAK ADA | `api.rs:49-61` `get_json` langsung `Err` — lihat I5 |
| Cek flag `success:false` pada HTTP 200 (M5) | ❌ TIDAK ADA | `api.rs:54-60` hanya cek status HTTP |
| Cache search (rencana Task 2 Step 4: TTL 1 jam untuk home/search) | ❌ `search()` tanpa cache, tanpa ruling di LEDGER | `api.rs:99-106` — lihat M7 |
| Batas ukuran/eviction `FileCache` (Review Focus: "cache dibatasi") | ❌ TIDAK ADA | `cache.rs` — lihat M8 |
| `expiresInSeconds` tanpa `fetched_at` (M1) | ❌ | `models.rs:139-150` |
| Field wajib vs `#[serde(default)]` longgar (M6) | ⚠️ SEBAGIAN | `AlbumDetail/ArtistDetail/PlaylistDetail/Mood` kini wajibkan kunci; tapi `MusicItem.id/title`, `AudioFormat.url/itag` masih `#[serde(default)]` (`models.rs:44-50, 130-136`) |
| `explore`/`charts` | ⚠️ Ada di Rust, tidak diekspos bridge, tidak dipakai UI | `api.rs:88-96` ada; `bridge.rs` tidak punya method `explore`/`charts`; `MusicRepository.kt` tidak punya |

### 1.2 Bridge UniFFI (`core/src/bridge.rs`, binding, `.so`)

| Aspek | Status | Bukti |
|---|---|---|
| 11 method diekspos | ✅ | `bridge.rs`: `song/audio/home/search/lyrics/download/album/artist/playlist/moods/mood` |
| Binding Kotlin hasil generate | ✅ | `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`, **3.273 baris** (saya hitung), interface `MusicToday` berisi ke-11 method |
| `.so` per ABI | ✅ | `core/jniLibs/arm64-v8a/libmusictoday_core.so` **5.593.832 B**, `armeabi-v7a` **3.854.548 B** (ukuran blob HEAD, cocok dengan LEDGER) |
| Packaging `.so` | ✅ | `app/build.gradle.kts`: `jniLibs.srcDirs("../core/jniLibs")` |
| Dependensi JNA | ✅ | `app/build.gradle.kts`: `net.java.dev.jna:jna:5.16.0` |
| ABI x86_64 (emulator standar) | ❌ TIDAK ADA | hanya `arm64-v8a` + `armeabi-v7a` di `core/jniLibs/` — lihat N6 |

### 1.3 Playback (`PlaybackService.kt`, `PlayerRepository.kt`, `RustAudioSource.kt`)

| Aspek | Status | Bukti |
|---|---|---|
| MediaSession + foreground service `mediaPlayback` | ✅ | `PlaybackService.kt`, `AndroidManifest.xml` |
| `audioSourceFactory` dipasang (C3) | ✅ | `MusicTodayApp.kt: onCreate()` + manifest `android:name=".MusicTodayApp"` |
| Play di `Dispatchers.IO` (I1) | ✅ | `PlaybackService.kt: serviceScope` + `scope.launch` di `onPlayFromMediaId` |
| Exception ditangkap, bukan crash (I2) | ✅ level kode | `PlaybackService.kt: try/catch` + `Log.e` + `repository.pause()`; catatan: tetap return `RESULT_SUCCESS` dan error tidak sampai ke UI — lihat N10 |
| Refresh URL bila expiry < 60 dtk | ✅ (sekali, tanpa cek hasil kedua — M2) | `PlayerRepository.kt:59-62` |
| Sleep timer | ✅ | `PlayerRepository.kt:82-88`, `RealSleepTimerScheduler` |
| Shuffle / repeat / queue (PLAN Task 5 Step 4: "Player (shuffle, repeat, queue, sleep timer)") | ❌ TIDAK ADA | `grep shuffle|repeat` di `app/src/main` = 0 hasil — lihat N3 |
| `next()` stop dulu | ✅ | `PlayerRepository.kt:74-79` |
| Sinkronisasi `playing`/`sleepTimerHandle` (M3) | ❌ | tidak ada `@Synchronized`/kunci |
| Shutdown executor sleep timer (M12) | ❌ | `RealSleepTimerScheduler` tanpa `shutdown()` |

### 1.4 Room / Library lokal (`data/local/`)

| Aspek | Status | Bukti |
|---|---|---|
| 7 tabel + DAO + database | ✅ | `MusicDatabase.kt`: `songs, favorites, history, playlists, playlist_songs, queue, downloads`, versi 1 |
| `LibraryRepository` (favorit/riwayat/playlist/antrean/unduhan) | ✅ sebagai kode; ❌ **tidak pernah dipakai UI** | hanya `DownloadWorker.kt:161` yang memanggil `markDownloaded`; tidak ada pemanggil lain di `app/src/main` — lihat N2 |
| `DownloadWorker` (OkHttp + Range resume) | ✅ kode; ❌ tanpa tes, tanpa pemicu UI | `DownloadWorker.kt`; `enqueue()` tidak pernah dipanggil — lihat N5 |
| `DownloadUrlProvider` nyata (I6) | ❌ stub melempar | `MusicTodayApp.kt`: default `throw IllegalStateException("DownloadUrlProvider belum dipasang — wiring Task 5")` |
| `markDownloaded` no-op bila baris lagu tak ada (I9) | ⚠️ SEBAGIAN | `DownloadWorker.kt:71-88` `insertIfAbsent` bila metadata dibawa; `LibraryRepository.markDownloaded` sendiri tetap tidak menjamin baris ada |
| `CancellationException` dilempar ulang (I10) | ✅ | `DownloadWorker.kt: catch (e: CancellationException) { throw e }` |
| Cascade delete playlist (M9) | ❌ | `MusicDao.kt: PlaylistDao.delete` hanya `DELETE FROM playlists`, tanpa FK cascade |
| Transaksi read-modify-write (M4) | ❌ | `LibraryRepository.kt: addHistory/addToPlaylist/enqueue` tanpa `@Transaction` |
| N+1 `getPlaylists()` (M10) | ❌ | `LibraryRepository.kt:62-69` |
| Kolom mati `streamUrl`/`streamUrlExpiry` (M14) | ❌ | `SongEntity.kt:40-43`, tidak ada pembaca/penulis |

### 1.5 UI Compose + navigasi (`ui/`, `MainActivity.kt`, `NavGraph.kt`)

| Aspek | Status | Bukti |
|---|---|---|
| Home + Search + ViewModel + tes (50 tes ditulis) | ✅ kode | `ui/home/`, `ui/search/`; tes: 5+8+6+5+5+7+8+6+6+8 = **64 tes Kotlin ditulis** (saya hitung `@Test` per file; LEDGER menyebut 50 ViewModel + 14 Task 3/4 = 64 — konsisten) |
| Detail Artist/Album/Playlist/Moods + Player + Lyrics + MiniPlayer | ✅ file ada; ❌ **TIDAK PERNAH DI-WIRE ke NavGraph** | `NavGraph.kt:109-131` — rute `ARTIST/ALBUM/PLAYLIST/PLAYER/LYRICS` semuanya `PlaceholderScreen("… — segera hadir.")`; tidak ada rute Moods sama sekali — lihat N1 |
| Tap lagu → Player | ❌ rute Player tanpa id lagu | `NavGraph.kt: Routes.PLAYER = "player"` (tanpa `{id}`); `navigateToItem` lagu → `Routes.PLAYER` tanpa argumen; `PlayerViewModel` butuh `songId` di constructor — lihat N1 |
| Thumbnail kecil w60/w120 | ✅ | `MusicRepository.kt:127 smallThumbnail()`; `HomeScreen.kt`, `AlbumScreen.kt`, `ArtistScreen.kt:41` (ekstensi `List<Thumbnail>`) |
| Bahasa Indonesia, error sebagai teks | ✅ | semua ViewModel memakai pesan Indonesia + state Error |
| Lirik sinkron + "lirik tidak tersedia" | ⚠️ SEBAGIAN | `LyricsScreen.kt` + `LyricsViewModel.kt` benar untuk lirik sinkron; tapi **fallback teks biasa dibuang** dan **tanpa fallback lrclib/lyrics.ovh** — lihat N4 |
| Hilt (PLAN Tech Stack: "Kotlin + Compose + Media3 + Room + Hilt") | ❌ TIDAK ADA | `grep -i hilt` di `app/` = 0; factory manual (`PlayerViewModelFactory`, `LyricsViewModelFactory`) — lihat N7 |
| Bottom bar | ⚠️ hanya Beranda/Cari; tanpa Library/Moods/Player | `MainActivity.kt: BottomNavBar` |
| `collectLatest` untuk pencarian (catatan LEDGER 5A) | ❌ masih `collect` | `SearchViewModel.kt`: `combine(...).collect` — pencarian lama tidak dibatalkan mid-flight |

### 1.6 Build / Task 6 prep

| Aspek | Status | Bukti |
|---|---|---|
| `scripts/measure-apk.sh` | ✅ ada di HEAD (`ed5bd80`) | mengukur ukuran APK vs ≤5 MB + badging; cold start & RAM dicatat SKIP (butuh perangkat) |
| `docs/PERF-BUDGET.md` | ❌ TIDAK ADA | tidak ada di tree HEAD |
| APK untuk diukur | ❌ TIDAK ADA | belum pernah di-build (blocker Gradle); tidak ada APK di repo |
| `gradlew` | ❌ TIDAK ADA | tidak ada di tree HEAD |
| `docs/RUST-BRIDGE-STATUS.md` + `core/BRIDGE.md` (M13) | ✅ ada | tapi angka di dalamnya basi — lihat N11 |

---

## 2. Verifikasi klaim penutupan bug BUG-LIST.md

Metode: saya baca ulang kode HEAD untuk tiap item; **tidak percaya klaim LEDGER tanpa bukti
kode**. "TERTUTUP" = perbaikan ada di kode dan konsisten; tetap level kode karena tidak ada
tes Kotlin yang pernah dieksekusi dan tidak ada build yang pernah jalan.

### Critical

| ID | Verdict | Bukti |
|---|---|---|
| C1 — Binding UniFFI hilang | **TERTUTUP** | Binding ada (`musictoday_core.kt`, 3.273 baris, 11 method di interface `MusicToday`); `.so` arm64 5.593.832 B + armeabi-v7a 3.854.548 B di `core/jniLibs/`; `jniLibs.srcDirs("../core/jniLibs")` di `app/build.gradle.kts`; `RustAudioSource.kt` mengimpor `uniffi.musictoday_core.MusicToday`. Catatan: kompilasi tetap belum terbukti (Gradle terblokir). |
| C2 — Ikon launcher hilang | **TERTUTUP** | `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher{,_round}.png` ada di HEAD; manifest `android:icon="@mipmap/ic_launcher"` kini terpenuhi. |
| C3 — `audioSourceFactory` tak pernah di-assign | **TERTUTUP** | `MusicTodayApp.kt: onCreate()` memasang `PlaybackService.audioSourceFactory = { RustAudioSource() }`; manifest mendeklarasikan `android:name=".MusicTodayApp"`. Fallback di `PlaybackService.kt` tetap melempar `IllegalStateException` yang jelas bila factory null — itu pengaman, bukan bug. |

### Important

| ID | Verdict | Bukti |
|---|---|---|
| I1 — Network blocking di main thread | **TERTUTUP** (level kode) | `PlaybackService.kt`: `serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)`; `onPlayFromMediaId` memakai `scope.launch`. `PlayerViewModel` juga menjalankan `player.play()` di `Dispatchers.IO`. |
| I2 — Exception AudioSource tidak ditangkap | **TERTUTUP** (level kode) | `PlaybackService.kt: try/catch (e: Exception)` di `onPlayFromMediaId`, log + `repository.pause()`. Kelemahan sisa: tetap return `RESULT_SUCCESS` dan error tidak diteruskan ke UI/controller (lihat N10, Minor). |
| I3 — Client tak ekspos album/artist/playlist/moods/mood/download | **TERTUTUP** | `api.rs` punya keenam method + `download()`; `bridge.rs` mengekspos semuanya; `RustMusicRepository` memanggil bridge asli untuk album/artist/playlist/moods/mood/lyrics. Tes parsing dari sampel JSON ada di `core/tests/api_parsing.rs` (tidak saya jalankan ulang — cargo tak tersedia di VM ini). |
| I4 — Tanpa timeout reqwest | **TERTUTUP** | `api.rs:33-36`: `.timeout(Duration::from_secs(15))`. |
| I5 — Tanpa retry/backoff 429/5xx | **TERBUKA** | `api.rs:49-61` `get_json` langsung `Err` saat status tidak sukses; tidak ada loop retry/backoff di `api.rs` maupun `bridge.rs`. Kontrak API-CONTRACT.md ("Yang belum teruji") menuntut penanganan 429 dengan backoff. |
| I6 — `DownloadUrlProvider` tanpa implementasi | **SEBAGIAN** | Yang tertutup: `DownloadWorker.Factory` terdaftar lewat `Configuration.Provider` di `MusicTodayApp.kt` (`workManagerConfiguration`). Yang masih terbuka: provider bawaannya melempar `IllegalStateException` ("wiring Task 5"); **tidak ada satu pun implementasi yang memanggil `api/download/v3`** di repo (`grep DownloadUrlProvider` hanya menemukan interface + default stub); dan tidak ada pemanggil `DownloadWorker.enqueue()`. Fitur unduh tetap tidak bisa jalan end-to-end. |
| I7 — Tes Kotlin tidak pernah dieksekusi | **TERBUKA** | `gradlew` tidak ada di tree HEAD; 64 tes ditulis (`@Test` saya hitung: LibraryTest 8, PlayerRepositoryTest 6, ViewModel 50) dan **0 dieksekusi**. Blocker Gradle (approval timeout) masih tercatat di LEDGER dan belum terselesaikan. |
| I8 — `DownloadWorker` tanpa tes | **TERBUKA** | `app/src/test/` tidak berisi tes worker apa pun; file 241+ baris dengan I/O, Range/resume, dan status DB tetap tanpa jaring pengaman. |
| I9 — `markDownloaded` no-op | **SEBAGIAN** | `DownloadWorker.kt:71-88` kini `insertIfAbsent` bila metadata dibawa lewat `createRequest(songId, song)`. Tapi: (a) `LibraryRepository.markDownloaded` sendiri tetap tidak menjamin baris lagu ada; (b) bila `song == null`, tidak ada insert dan UPDATE tetap mengenai 0 baris diam-diam; (c) saat ini **tidak ada pemanggil `createRequest`/`enqueue` sama sekali**, jadi jalur perbaikan ini belum pernah terpakai. |
| I10 — `CancellationException` ditelan | **TERTUTUP** | `DownloadWorker.kt`: `catch (e: CancellationException) { throw e }` sebelum `catch (e: IOException)` / `catch (e: Exception)`. |

### Minor

| ID | Verdict | Bukti |
|---|---|---|
| M1 — `expires_in_seconds` tanpa `fetched_at`; batas `<=` vs `< 60` inkonsisten | **TERBUKA** | `models.rs:144-146` `is_expired_soon` masih `<=`, tanpa `fetched_at`; `PlayerRepository.kt:60` masih `< 60`. |
| M2 — Refresh sekali, hasil kedua tak dicek | **TERBUKA** | `PlayerRepository.kt:59-62` tidak berubah: refresh kedua langsung dipakai tanpa pemeriksaan ulang. |
| M3 — Race `playing`/`sleepTimerHandle` | **TERBUKA** | `PlayerRepository.kt:53-56,82-88` masih tanpa sinkronisasi. |
| M4 — Read-modify-write tanpa `@Transaction` | **TERBUKA** | `LibraryRepository.kt:34-44,56,77` masih baca-lalu-tulis tanpa transaksi. |
| M5 — `get_json` tak cek flag `success` | **TERBUKA** | `api.rs:49-61` hanya cek status HTTP. `song()/audio()/lyrics()` memakai `v.get("song").cloned().unwrap_or(Null)` sehingga 200 + `success:false` menghasilkan error JSON membingungkan; `home()/search()` akan sukses diam-diam dengan sections kosong. |
| M6 — Default serde terlalu longgar | **SEBAGIAN** | `AlbumDetail/ArtistDetail/PlaylistDetail/Mood` kini mewajibkan kunci (`models.rs`). Masih longgar: `MusicItem.id/title` (`models.rs:44-50`), `AudioFormat.url/itag` (`models.rs:130-136`), `SongStream` tidak memvalidasi `best.url` kosong — respons `{}` masih bisa lolos jadi item kosong / URL kosong. |
| M7 — `search()` tanpa cache | **TERBUKA** | `api.rs:99-106` masih `get_json` langsung; **tidak ada ruling di LEDGER** yang memutuskan "search memang tanpa cache" seperti disarankan BUG-LIST. |
| M8 — `FileCache` tanpa batas/eviction; `put()` menelan error | **TERBUKA** | `cache.rs: put()` masih `let _ = fs::write(...)`; tidak ada batas jumlah/ukuran maupun eviction. |
| M9 — `PlaylistDao.delete` tanpa cascade | **TERBUKA** | `MusicDao.kt: PlaylistDao.delete` hanya `DELETE FROM playlists`; tidak ada FK cascade di entity, tidak ada penghapusan `playlist_songs` dalam transaksi. |
| M10 — `getPlaylists()` N+1 | **TERBUKA** | `LibraryRepository.kt:62-69` masih 1 query + 1 query per playlist. |
| M11 — Range 200 → DB menyimpan ukuran lama; `fail()` hapus file lengkap | **TERBUKA** | `DownloadWorker.kt:96-99` reset `downloadedSize = 0` lokal tanpa upsert ulang DB; `fail()` (`:172-186`) tetap `targetFile.delete()` tanpa kecuali. |
| M12 — Executor sleep timer tak pernah di-shutdown | **TERBUKA** | `PlayerRepository.kt: RealSleepTimerScheduler` tetap tanpa `shutdown()`/`close()`. |
| M13 — `docs/RUST-BRIDGE-STATUS.md` hilang | **TERTUTUP** | Dokumen ada di HEAD; `core/BRIDGE.md` juga ada. (Angka di dalamnya basi — lihat N11.) |
| M14 — Kolom `streamUrl`/`streamUrlExpiry` mati | **TERBUKA** | `SongEntity.kt:40-43` masih ada; `grep streamUrl` di `app/src/main` hanya menemukan deklarasi + komentar. |
| M15 — `LibraryTest` pakai `Thread.sleep(10)` | **TERBUKA** | `LibraryTest.kt:83,92` masih `Thread.sleep(10)` untuk determinisme urutan `playedAt DESC`. |

**Rekap BUG-LIST:** Critical 3/3 tertutup. Important: tertutup 5 (I1, I2, I3, I4, I10),
sebagian 2 (I6, I9), terbuka 3 (I5, I7, I8). Minor: tertutup 1 (M13), sebagian 1 (M6),
terbuka 13.

---

## 3. Temuan baru (tidak ada di BUG-LIST)

### Critical

#### N1 — [Critical] Layar detail/player/lirik Task 5B/5C tidak pernah di-wire ke NavGraph; tap lagu berujung placeholder
- **Bukti:**
  - `ui/navigation/NavGraph.kt:109-131` — rute `ARTIST`, `ALBUM`, `PLAYLIST`, `PLAYER`,
    `LYRICS` semuanya `PlaceholderScreen("… — segera hadir.")`. Tidak ada satu pun impor
    `ArtistScreen/AlbumScreen/PlaylistScreen/PlayerScreen/LyricsScreen/MoodsScreen` di file itu
    (`grep` di `app/src/main` mengonfirmasi layar-layar itu hanya dirujuk dari filenya sendiri).
  - `NavGraph.kt: Routes.PLAYER = "player"` — tanpa argumen `{id}`; `navigateToItem()` untuk
    lagu (`else -> navController.navigate(Routes.PLAYER)`) tidak membawa id lagu, padahal
    `PlayerViewModel` wajib menerima `songId` di constructor (`ui/player/PlayerViewModel.kt:47-52`).
    Jadi bahkan setelah layar di-wire, rute ini harus diubah dulu agar player tahu lagu apa yang diputar.
  - Tidak ada rute Moods sama sekali (`Routes` hanya punya HOME/SEARCH/ARTIST/ALBUM/PLAYLIST/
    PLAYER/LYRICS); `MoodsScreen`/`MoodsViewModel` tidak punya pintu masuk dari mana pun.
- **Dampak:** alur inti "cari → tap lagu → putar" mati di HEAD. Task 5 **belum selesai
  secara fungsional** meski LEDGER mencatat "Task 5: code complete". Ini bukan kekurangan
  kosmetik — ini integrasi yang belum terjadi.
- **Perbaikan:** wire semua layar ke NavGraph dengan argumen id (`player/{id}`,
  `lyrics/{id}` bila perlu), tambah rute `moods`, dan uji navigasi end-to-end.

#### N2 — [Critical] Tidak ada UI Library sama sekali — favorit/riwayat/playlist/antrean/unduhan tidak bisa diakses pengguna
- **Bukti:** tree HEAD tidak berisi satu pun file UI library (`app/src/main/java/com/musictoday/ui/`
  hanya berisi `detail/`, `home/`, `navigation/`, `player/`, `search/`). `grep LibraryRepository`
  di `app/src/main` hanya menemukan definisi + pemakaian di `DownloadWorker.kt:161`.
  `MainActivity.kt` hanya membuat `RustMusicRepository`; bottom bar hanya Beranda/Cari.
- **Dampak:** seluruh Task 4 (Room 7 tabel) adalah kode mati dari sudut pandang pengguna.
  Fitur yang dijanjikan PLAN Self-Review ("semua fitur APK asli … punya tugasnya — Task 3, 4, 5")
  tidak tercapai di sisi pengguna: tidak ada cara menambah/melihat favorit, riwayat, playlist,
  antrean, atau unduhan. RATING-ANALYSIS juga mencatat favorit/riwayat/playlist sebagai fitur
  yang harus menyamai APK asli.
- **Perbaikan:** layar Library (favorit, riwayat, playlist buatan, antrean, unduhan) + entri
  navigasi; hubungkan ke `LibraryRepository` dan `DownloadWorker.enqueue()`.

### Important

#### N3 — [Important] Player tanpa shuffle / repeat / queue
- **Bukti:** `grep -rn "shuffle\|repeat" app/src/main` di HEAD = 0 hasil. `PlayerRepository`
  hanya punya `play/pause/next/setSleepTimer`; `PlayerScreen.kt` hanya punya tombol
  Putar/Berikutnya/Lirik + sleep timer. PLAN Task 5 Step 4 mewajibkan
  "Player (shuffle, repeat, queue, sleep timer)".
- **Dampak:** fitur inti pemutar APK asli hilang; `next()` pun tidak punya antrean untuk
  menentukan "lagu berikutnya" — `onNext` di `PlayerScreen` default `{}` (tidak melakukan apa-apa).
- **Perbaikan:** tambah mode shuffle/repeat + antrean di `PlayerRepository` (atau pakai
  antrean Room `queue`), tampilkan di `PlayerScreen`, dan sambungkan `onNext` ke antrean nyata.

#### N4 — [Important] Fallback lirik teks biasa dibuang; tanpa fallback lrclib/lyrics.ovh
- **Bukti:** `RustMusicRepository.lyrics()` (`data/MusicRepository.kt:219-224`) hanya
  `parseLrc(bridge.lyrics(...).syncedLyrics.orEmpty())` — `plainLyrics` dari respons API
  tidak pernah dipakai. Bila lagu punya `plainLyrics` tapi tidak punya `syncedLyrics`,
  UI menampilkan "lirik tidak tersedia" padahal teks lirik ada. `grep lrclib|lyrics.ovh`
  di `app/src/main` dan `core/src` = 0 hasil (hanya disebut di komentar
  `LyricsViewModel.kt:46` sebagai "mis. sumber fallback"). PLAN Task 5 Step 4 mewajibkan
  "fallback lrclib/lyrics.ovh bila endpoint kosong"; API-CONTRACT.md § Lirik mewajibkan
  "player memakai yang sinkron bila ada, jatuh ke teks biasa bila tidak ada".
- **Perbaikan:** bila `syncedLyrics` kosong, tampilkan `plainLyrics` sebagai teks biasa
  (perlu tipe hasil lirik yang membawa keduanya, bukan hanya `List<LyricsLine>`); lalu
  implementasikan fallback lrclib/lyrics.ovh sesuai PLAN.

#### N5 — [Important] Unduhan mati end-to-end + jebakan format: `download_url` (MP3 320) disimpan sebagai `.opus`
- **Bukti:** (a) `DownloadUrlProvider` masih stub yang melempar (`MusicTodayApp.kt`);
  (b) `DownloadWorker.enqueue()` tidak pernah dipanggil dari UI mana pun;
  (c) `DownloadWorker.kt` selalu menulis ke `filesDir/downloads/<songId>.opus`, sementara
  LEDGER mencatat caveat I6: "`DownloadInfo.download_url` adalah file hasil resolve server
  (sampel: MP3 320 kbps)" dan "`selected_format` Opus 71 kbps hanya pilihan yang dicatat".
  Bila provider nanti naif mengembalikan `download_url`, file MP3 akan tersimpan berekstensi
  `.opus` dan pemutar lokal bisa gagal membukanya; bila memakai `proxy_url`, itu jalur
  resumable yang benar tapi belum diputuskan/didokumentasikan sebagai pilihan implementasi.
- **Perbaikan:** implementasikan provider dengan keputusan eksplisit (pakai `proxy_url`
  resumable atau minta `download/v3` dengan parameter format — perlu probe lanjutan seperti
  dicatat LEDGER), samakan ekstensi file dengan konten sebenarnya, dan sambungkan tombol
  unduh di UI.

#### N6 — [Important] Anggaran APK ≤5 MB sudah dilampaui oleh `.so` arm64 saja; tanpa `.so` x86_64, Task 6 tidak bisa diukur di emulator
- **Bukti (saya ukur dari blob HEAD):**
  - `core/jniLibs/arm64-v8a/libmusictoday_core.so` = **5.593.832 byte (5,33 MiB)**;
    anggaran 5 MB = 5.242.880 byte → **sudah melampaui 350.952 byte sebelum dex, resource,
    dan manifest dihitung**. `.so` di APK disimpan tanpa kompresi, jadi APK satu ABI arm64
    tidak mungkin ≤5 MB dengan `.so` ini.
  - `readelf` pada blob HEAD menunjukkan section `.symtab` masih ada — `.so` belum di-strip.
    (Saya tidak bisa mengukur penghematan strip di VM ini: `strip` host menolak format
    Android; perlu `llvm-strip` dari NDK.)
  - Tidak ada `core/jniLibs/x86_64/` — emulator Android standar (x86_64) tidak bisa memuat
    library ini; Task 6 mensyaratkan pengukuran di emulator/HP RAM 2–3 GB.
- **Perbaikan:** strip `.so` dengan `llvm-strip` NDK + ukur ulang; bila masih > anggaran,
  pertimbangkan `android:extractNativeLibs`/ABI split per APK atau minta pengecualian
  tercatat di `docs/PERF-BUDGET.md` (sesuai ruling LEDGER: "bila Rust core + Media3 tidak
  muat ≤5 MB, Task 6 mencatat pengecualian"). Tambah build `.so` x86_64 untuk emulator.

#### N7 — [Important] Hilt tidak dipakai padahal PLAN Tech Stack mewajibkannya — tanpa ruling
- **Bukti:** PLAN.md: "Kotlin 2.x + Jetpack Compose + Media3 + Room + **Hilt** (UI & playback)".
  `grep -i hilt` di `app/` HEAD = 0; tidak ada dependensi Hilt di `app/build.gradle.kts`;
  ViewModel memakai factory manual (`PlayerViewModelFactory`, `LyricsViewModelFactory`) dan
  `MainActivity`/`MusicTodayApp` membuat dependensi secara manual. Tidak ada ruling di
  LEDGER yang memutuskan "tanpa Hilt".
- **Dampak:** fungsional tidak rusak hari ini, tapi wiring manual sudah menimbulkan
  inkonsistensi (mis. `PlayerRepository` tidak punya jalan dari UI ke `PlaybackService` —
  lihat N1/N3) dan memperbesar risiko wiring salah di fix pass. Keputusan arsitektur
  sebesar ini harus eksplisit.
- **Perbaikan:** putuskan eksplisit — pakai Hilt sesuai PLAN, atau tulis ruling di LEDGER
  bahwa factory manual adalah keputusan sadar + pastikan semua wiring manual terdokumentasi.

### Minor

#### N8 — [Minor] `explore()`/`charts()` ada di Rust tapi tidak diekspos bridge dan tidak dipakai UI
- **Bukti:** `api.rs:88-96` ada; `bridge.rs` tidak punya method `explore`/`charts`;
  `MusicRepository.kt` tidak punya. Kontrak mendefinisikan kedua endpoint; PLAN
  Self-Review menyebut charts & explore sebagai fitur ("Charts & Explore — ✅ (endpoint ada)").
- **Perbaikan:** ekspos di bridge + `MusicRepository`, atau putuskan eksplisit tidak dipakai.

#### N9 — [Minor] `PlayerViewModel.load()` memanggil `audio()` lewat jaringan hanya untuk metadata, lalu `play()` memanggilnya lagi
- **Bukti:** `PlayerViewModel.kt: load()` → `repository.audio(id)` untuk judul/artis/durasi;
  `togglePlayPause()` → `player.play(currentSongId)` → `audioSource.getAudio()` lagi
  (`PlayerRepository.kt:59`). Dua panggilan `GET /api/music/audio` per satu kali putar.
- **Perbaikan:** pakai `repository.song(id)` untuk metadata (sudah ada di bridge), atau
  teruskan `SongStream` dari `load()` ke pemutaran.

#### N10 — [Minor] `onPlayFromMediaId` gagal tetap mengembalikan `RESULT_SUCCESS`; error tidak sampai ke UI
- **Bukti:** `PlaybackService.kt: SessionCallback.onPlayFromMediaId` — `catch` hanya
  `Log.e` + `repository.pause()`, lalu fungsi sudah lebih dulu `return RESULT_SUCCESS`.
  Controller media / UI tidak pernah tahu pemutaran gagal.
- **Perbaikan:** kembalikan `SessionResult.RESULT_ERROR` saat gagal, atau teruskan error
  lewat state yang bisa dibaca UI.

#### N11 — [Minor] Dokumen bridge basi (angka tidak cocok dengan HEAD)
- **Bukti:** `core/BRIDGE.md:30-31,37` dan `docs/RUST-BRIDGE-STATUS.md:10-11,14` menulis
  `.so` 5.382.168 / 3.700.380 B dan binding "2.346 baris". Blob HEAD sebenarnya:
  5.593.832 / 3.854.548 B, binding **3.273 baris** (saya hitung). Dokumen ditulis
  sebelum regenerasi bridge follow-up dan tidak diperbarui.
- **Perbaikan:** perbarui angka di kedua dokumen saat `.so`/binding diregenerasi berikutnya.

---

## 4. Penilaian: siap lanjut ke Task 6/7?

**Tidak. Branch ini belum siap lanjut ke Task 6/7.** Alasan utama bukan bug kecil —
melainkan aplikasi belum bisa dipakai ujung-ke-ujung dan belum bisa diukur:

1. **Task 5 belum selesai secara fungsional** (N1, N2, N3): layar detail/player/lirik
   tidak di-wire, tidak ada UI Library, tidak ada shuffle/repeat/queue.
2. **Task 6 tidak bisa dijalankan**: tidak ada APK (Gradle terblokir, I7), tidak ada
   `.so` x86_64 untuk emulator, dan anggaran ≤5 MB sudah dilampaui `.so` arm64 saja (N6).
3. **Tidak ada bukti eksekusi sama sekali di sisi Kotlin**: 64 tes ditulis, 0 dieksekusi;
   tidak ada build yang pernah berhasil di repo ini (I7). Semua verdict "TERTUTUP" saya
   adalah verifikasi kode, bukan bukti jalan.
4. **Fallback dan ketahanan API (I5, M5, M7, M8) belum dikerjakan**, padahal itu inti
   dari Review Focus PLAN (API mati/berubah, rate-limit, cache).

### Fix pass yang HARUS selesai dulu (berurutan)

**P0 — sebelum apa pun (tanpa ini tidak ada yang bisa diuji):**
1. Selesaikan blocker Gradle (I7): dapatkan approval + jalankan
   `:app:testDebugUnitTest` dan build debug; tanpa ini semua klaim tetap klaim.
   Tambahkan `gradlew` ke repo agar build bisa direproduksi.
2. Wire NavGraph (N1): semua layar 5B/5C + rute `player/{id}` + rute `moods`.
3. Layar Library + tombol unduh (N2, N5): sambungkan `LibraryRepository` dan
   `DownloadWorker.enqueue()`; implementasikan `DownloadUrlProvider` nyata dengan
   keputusan format/URL yang eksplisit (proxy vs `download_url`).
4. Player lengkap (N3): shuffle/repeat/queue; sambungkan `onNext` ke antrean nyata.

**P1 — sebelum Task 6:**
5. Lirik fallback teks biasa + (bila sempat) lrclib/lyrics.ovh (N4).
6. Retry/backoff 429/5xx + cek `success:false` (I5, M5).
7. `.so` x86_64 + strip `.so` (llvm-strip NDK) + ukur ulang vs anggaran 5 MB (N6);
   bila tetap melampaui, catat pengecualian resmi di `docs/PERF-BUDGET.md`.
8. Tes `DownloadWorker` (I8) + perbaiki I9/M11 di jalur unduh.
9. Keputusan eksplisit Hilt vs factory manual (N7) + ruling search-tanpa-cache (M7).

**P2 — boleh menyertai Task 6/7, jangan menahan rilis internal:**
10. Minor yang masih terbuka: M1, M2, M3, M4, M6 (sisa), M8, M9, M10, M12, M14, M15;
    perbarui angka dokumen bridge (N11); ekspos `explore`/`charts` atau putuskan tidak (N8);
    kurangi panggilan `audio()` ganda (N9); `RESULT_ERROR` saat play gagal (N10).

**Yang sudah benar dan tidak perlu diulang:** Rust core + bridge (model, parsing, timeout,
semua endpoint, binding 11 method sinkron dengan `.so`), C1/C2/C3, I1/I2/I3/I4/I10,
struktur Room 7 tabel, UI Home/Search + 50 tes ViewModel (tertulis dengan baik — hanya
belum pernah dieksekusi), error berbahasa Indonesia yang konsisten, dan
`docs/RUST-BRIDGE-STATUS.md` (M13).

---

## 5. DUGAAN (belum terbukti — perlu uji runtime, bukan fakta)

- **DUGAAN —** Pasangan Kotlin 2.1.0 + `kotlinCompilerExtensionVersion = "1.5.15"`
  (`build.gradle.kts` root vs `app/build.gradle.kts`) mungkin tidak cocok dan bisa
  menggagalkan build. Belum terbukti karena tidak ada build yang pernah jalan; hanya
  bisa dipastikan dengan menjalankan Gradle.
- **DUGAAN —** `DownloadWorker.enqueue` + `ExistingWorkPolicy.KEEP` mungkin mempertahankan
  work FAILED lama saat di-enqueue ulang (sudah dicatat sebagai dugaan di BUG-LIST;
  tetap belum terbukti dari kode saja).
- **DUGAAN —** Nilai filter search `albums`/`artists`/`playlists` (`SearchViewModel.kt`)
  mungkin ditolak API — hanya `songs` yang teruji live (dicatat LEDGER 5A; perlu probe).
- **DUGAAN —** Kunci cache `mood:{params}` bisa bertabrakan setelah sanitasi karakter
  di `cache.rs` (semua karakter non-alfanumerik jadi `_`); belum terbukti ada dua `params`
  berbeda yang bertabrakan di data nyata.
- **DUGAAN —** Besaran penghematan dari strip `.so` (N6) tidak saya ketahui — perlu
  `llvm-strip` dari NDK untuk mengukur; jangan klaim anggaran 5 MB bisa tercapai hanya
  dengan strip sebelum diukur.

---

## 6. Yang saya periksa dan TIDAK bermasalah (agar tidak dilaporkan ulang)

- Rust: `get_json` mem-parse envelope error API dengan benar saat HTTP non-sukses;
  `lyrics()` selalu mengirim artist+title; audio/download tidak di-cache; tidak ada
  `unwrap()`/`expect()` di `core/src/` (hanya di tes).
- `MusicDatabase` singleton `synchronized` benar; `SongDao.insertIfAbsent` (IGNORE)
  menjaga metadata cache tidak tertimpa REPLACE.
- `DownloadWorker`: sanitasi `safeId`, logika Range/resume 206 benar, progres tiap ~1 MB,
  `isStopped` dicek di loop baca.
- Manifest: `allowBackup=false`, `usesCleartextTraffic=false`, permission foreground
  service + notifikasi lengkap, `PlaybackService` terdaftar dengan
  `foregroundServiceType="mediaPlayback"`.
- `parseLrc` kanonis di satu tempat (`data/MusicRepository.kt`) dan didelegasikan dari
  `ui.player` — tidak ada dua parser yang bisa divergen.
- Jumlah tes Kotlin yang saya hitung dari HEAD (64 `@Test`) cocok dengan klaim LEDGER
  (50 ViewModel + 6 PlayerRepository + 8 Library); masalahnya bukan jumlah tes, melainkan
  0 yang dieksekusi.
