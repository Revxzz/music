# Arsitektur — Rebuild MusicToday

Dokumen ini menjelaskan arsitektur rebuild aplikasi musik ringan untuk HP
kentang. Status: 2026-12-21 ~01:51 WIB (HEAD `4126baf`; angka di-refresh
setelah Fix Pass 4 + fmt + gate script). Sumber kebenaran status & ruling:
[`LEDGER.md`](../LEDGER.md); kontrak API: [`API-CONTRACT.md`](API-CONTRACT.md);
rencana: [`PLAN.md`](PLAN.md).

Prinsip: **logika berat di Rust core, Kotlin tipis untuk UI & playback.**
Satu sumber data utama: `https://ytapi.apime.cyou` (simple-ytapi, diberikan
developer). Tidak ada scraping Innertube langsung sebagai jalur utama;
Innertube hanya jalur cadangan (Task 8).

## 1. Diagram alur

```
┌─────────────────────────────────────────────────────────────────────┐
│  LAPISAN UI — Kotlin + Jetpack Compose (app/src/main/.../ui/)       │
│  HomeScreen · SearchScreen · Artist/Album/Playlist/MoodsScreen      │
│  PlayerScreen · LyricsScreen · MiniPlayer · NavGraph · MainActivity │
│  ViewModel per layar (Home/Search/Artist/Album/Playlist/Moods/      │
│  Player/Lyrics) — bergantung pada interface MusicRepository,        │
│  bukan pada implementasi konkret (fake pribadi di tes).             │
└──────────────────────────────┬──────────────────────────────────────┘
                               │ ViewModel → Repository (coroutine)
                               ▼
┌─────────────────────────────────────────────────────────────────────┐
│  LAPISAN REPOSITORY — Kotlin (app/.../data/)                        │
│  MusicRepository (interface) + RustMusicRepository (implementasi)   │
│  PlayerRepository (play/pause/next/sleep timer, refresh URL)        │
│  LibraryRepository (favorit/riwayat/playlist/antrian/unduhan)       │
│  parseLrc kanonis (lapisan data; ui.player.parseLrc mendelegasikan) │
└───────┬──────────────────────────────┬──────────────────────────────┘
        │ audio / stream URL           │ home/search/detail/lyrics/
        │                              │ download (via bridge)
        ▼                              ▼
┌──────────────────────────────┐  ┌──────────────────────────────────┐
│  PLAYBACK — Media3 (Kotlin)  │  │  JEMBATAN UniFFI                 │
│  PlaybackService (Media-     │  │  RustAudioSource : AudioSource   │
│  Session + foreground        │  │  (mapping SongStream →          │
│  service mediaPlayback)      │  │  StreamInfo)                     │
│  AudioSource (interface;     │  │  Binding hasil generate:        │
│  RustAudioSource / fake)     │  │  uniffi/musictoday_core/         │
│  ExoPlayer memutar URL dari  │  │  musictoday_core.kt              │
│  RustAudioSource; refresh    │  │  (3.451 baris, 122.665 B,       │
│  bila expiry < 60 detik.     │  │  package uniffi.musictoday_core)│
│  Sleep timer: coroutine      │  │  .so: core/jniLibs/<abi>/        │
│  delay → hentikan playback   │  │  libmusictoday_core.so          │
│  + lepas service.            │  │  (arm64-v8a 5.760.176 B,         │
│                              │  │  armeabi-v7a 3.995.888 B,       │
│                              │  │  teramati di disk 2026-12-21;   │
│                              │  │  strip 3.782.632 / 2.420.676 B) │
└──────────────────────────────┘  └──────────────┬───────────────────┘
                                                  │ JNI / UniFFI
                                                  ▼
┌─────────────────────────────────────────────────────────────────────┐
│  RUST CORE — core/ (reqwest + serde + UniFFI 0.29)                  │
│  bridge.rs  — 16 entry point terekspos: konstruktor new +            │
│               new_with_cache + 14 method: fallback_active, song,    │
│               audio, home, search, lyrics, download, album, artist, │
│               playlist, moods, explore, charts, mood. Error:        │
│               BridgeError → BridgeException (Kotlin):                │
│               Http(u16) / Api(String) / Json(String) /              │
│               Network(String) / RateLimited(Option<u64>) (429       │
│               setelah semua retry).                                 │
│  api.rs     — YtapiClient: search/home/explore/charts/moods/mood/   │
│               song/album/artist/playlist/audio/lyrics/download;     │
│               with_fallback() / with_local_client() /               │
│               fallback_active(); timeout 15 dtk; 429 → backoff.    │
│  models.rs  — MusicItem, Section, SongDetail, SongStream,           │
│               LyricLine/Lyrics, DownloadInfo (+ derive              │
│               uniffi::Record untuk tipe yang diekspos bridge).      │
│  cache.rs   — FileCache: TTL 1 jam untuk home/search (dan explore/  │
│               charts); TANPA cache untuk URL audio (selalu segar).  │
│               Search: ruling M7 — DI-CACHE, TTL 300 dtk, kunci per  │
│               query+filter; implementasi Rust ADA di HEAD (api.rs   │
│               SEARCH_TTL_SECS, tes search_cache 5 passed) — dan     │
│               FileCache SUDAH di-wire sejak Fix Pass 2 Wave 1       │
│               (commit 08e5d59): bridge `new_with_cache(cache_dir)`  │
│               → `with_cache(...)`; `MusicTodayApp.createSharedCore` │
│               membangun satu instance bersama via `newWithCache` —  │
│               jadi cache AKTIF di aplikasi (catatan lama FINAL-      │
│               REVIEW-2 F1 sudah tertutup; aktivasi runtime belum    │
│               terverifikasi karena butuh build + run pertama).       │
│  local.rs   — LocalClient (Task 8): Innertube langsung              │
│               (WEB_REMIX/iOS context, /youtubei/v1/browse|search    │
│               + /v1/player); parser parse_home/search/player.       │
└───────────────┬───────────────────────────────┬─────────────────────┘
                │ HTTPS (UA browser wajib;      │ HTTPS (Innertube)
                │ Cloudflare 403 bila UA         │
                │ Python-urllib)                 │
                ▼                                ▼
┌───────────────────────────────┐  ┌───────────────────────────────┐
│  ytapi — https://ytapi.       │  │  FALLBACK LOKAL (Task 8)      │
│  apime.cyou (UTAMA)           │  │  Innertube /youtubei/v1       │
│  13 endpoint musik + 2        │  │  + /v1/player (pola            │
│  download (lihat §3).         │  │  LocalScraper APK asli).      │
│  Satu-satunya sumber URL      │  │  Hanya home/search/audio.     │
│  stream: /api/music/audio.    │  │  Aktif bila ytapi gagal       │
│                               │  │  (network/5xx/Cloudflare 403  │
│                               │  │  berulang). Bila keduanya     │
│                               │  │  gagal: error menyebut kedua  │
│                               │  │  sumber, bukan panic.         │
└───────────────────────────────┘  └───────────────────────────────┘
```

### Alur baca (contoh: buka Home)

1. `HomeViewModel` memanggil `MusicRepository.home()`.
2. `RustMusicRepository` memanggil bridge `MusicToday.home()`.
3. Rust: cek `FileCache` (TTL 1 jam) → bila miss, `YtapiClient.home()`
   `GET /api/music/home` → parse `sections[]` → simpan cache → kembalikan.
4. Bila ytapi gagal dengan error yang layak difallback → `LocalClient`
   Innertube `/youtubei/v1/browse` → parse ke bentuk `sections` yang sama
   → `fallback_active()` = true (penanda UI "mode cadangan" SUDAH ADA:
   `fallbackActive()` diekspos via UniFFI → `HomeViewModel.isFallbackActive`
   → banner di `HomeScreen`, commit `47499a3`).
5. ViewModel mengekspos sections ke `HomeScreen` (thumbnail kecil w60/w120,
   Coil, tanpa animasi berat).

### Alur putar (contoh: putar lagu)

1. `PlayerRepository.play(songId)` → `RustAudioSource` → bridge
   `audio(id)` → `GET /api/music/audio` → `track.best.url` (itag 251 Opus
   ~152 kbps, `expiresInSeconds` ~21540 / ~6 jam).
2. URL **tidak pernah di-cache** (Rust side); repository me-refresh bila
   expiry < 60 detik (mock expiry 5 detik lalu → repository harus refresh;
   tes ditulis, belum dieksekusi — blocker Gradle).
3. ExoPlayer memutar URL; `PlaybackService` (MediaSession + foreground
   service) menampilkan notifikasi media; audio jalan di background
   (kunci layar). Lagu berikut jalan otomatis: `Player.Listener`
   `.onPlaybackStateChanged(STATE_ENDED)` di `MainActivity` →
   `PlayerViewModel` auto-advance (Fix Pass 3 item 3, memakai
   `peekNextId`; tes Kotlin belum terverifikasi — Gradle).
4. Lirik: `lyrics(id, artist, title)` — **artist DAN title wajib**
   (kontrak API; hanya `id` → 400). `syncedLyrics` (LRC) bila ada, jatuh ke
   `plainLyrics` bila tidak; lagu tanpa lirik → "lirik tidak tersedia",
   bukan error.

### Alur unduhan

`DownloadWorker` (WorkManager `CoroutineWorker`, OkHttp + Range resume) →
`GET /api/download/v3` (engine SnapYT, 27 format; default Opus 71 kbps,
~2,65 MB/lagu 5 menit) → file lokal → status di tabel `downloads`.
Caveat I6: `availableFormats` TIDAK membawa URL per format;
`DownloadInfo.download_url` adalah file hasil resolve server (sampel:
MP3 320 kbps); `proxy_url` (`/api/download/stream`) adalah jalur resumable
(Range → 206). Unduhan dibatalkan / storage penuh → parsial dibersihkan,
status kembali "belum diunduh". `createRequest(songId, song)` membawa
metadata lagu agar `doWork` memastikan baris `songs` ada sebelum
`markDownloaded`; `CancellationException` dilempar ulang (bukan FAILED).

## 2. Lapisan data

### Room — 7 tabel (`app/.../data/local/`, database `music_today_database`)

| Tabel | Entity | Isi |
|---|---|---|
| `songs` | `SongEntity` | Lagu (detail lagu yang pernah dilihat/diputar) |
| `downloads` | `DownloadEntity` | Status unduhan (file lokal, format, progres) |
| `favorites` | `FavoriteEntity` | Lagu favorit |
| `history` | `HistoryEntity` | Riwayat putar |
| `playlists` | `PlaylistEntity` | Playlist buatan pengguna |
| `playlist_songs` | `PlaylistSongEntity` | Relasi playlist ↔ lagu (PK komposit `playlistId` + `songId`) |
| `queue` | `QueueEntity` | Antrian putar |

`MusicDao` + `MusicDatabase` + `LibraryRepository`
(favorite/history/playlist/queue/download). Tes: `LibraryTest` 8 tes
(in-memory Room) — ditulis, **belum dieksekusi** (blocker Gradle).

### FileCache — Rust (`core/src/cache.rs`)

- Home/explore/charts: TTL 1 jam.
- Search: ruling M7 — DI-CACHE, TTL 300 detik, kunci per query+filter.
  Implementasi Rust ADA di HEAD (`core/src/api.rs`, `SEARCH_TTL_SECS = 300`;
  tes `search_cache` 5 passed, 1 ignored). `FileCache` SUDAH di-wire
  sejak Fix Pass 2 Wave 1 (commit `08e5d59`): bridge `new_with_cache` →
  `with_cache(...)`, dan `MusicTodayApp.createSharedCore()` membangun satu
  instance bersama via `newWithCache(cacheDir)` — jadi cache AKTIF di
  aplikasi (catatan lama FINAL-REVIEW-2 F1 sudah tertutup; aktivasi
  runtime belum terverifikasi karena butuh build + run pertama).
- URL audio: **tanpa cache** — selalu segar (expiry ~6 jam, refresh < 60 dtk).

### Jembatan UniFFI — sinkronisasi `.so` ↔ binding

- `.so` dibangun per ABI dengan `cargo ndk` (NDK 27.2.12479018,
  `--platform 24`); binding diregenerasi dari `.so` arm64 (ABI-independent).
- `app/build.gradle.kts`: `jniLibs.srcDirs` → `../core/jniLibs` (tanpa
  menyalin `.so`); dependensi JNA 5.16.0 (binding hasil generate mengimpor
  `com.sun.jna`).
- Aturan: **bila `core/src/bridge.rs` berubah → rebuild `.so` + regenerate
  binding** (perintah lengkap di `docs/RUST-BRIDGE-STATUS.md` dan
  `core/BRIDGE.md`; regenerate WAJIB dijalankan dari `core/`).
- Terakhir terverifikasi sinkron: HEAD `4126baf` (2026-12-21 ~01:51 WIB)
  — binding 3.451 baris (122.665 B), konstruktor `new` + `new_with_cache`
  + 14 method (termasuk `fallbackActive`); `.so` arm64-v8a 5.760.176 B /
  armeabi-v7a 3.995.888 B (terakhir rebuild + regenerate binding commit
  `08e5d59`, Fix Pass 2 Wave 1; `bridge.rs` sesudahnya hanya diformat
  ulang, commit `006b9a3`, interface tidak berubah); `cargo test`
  115 passed / 0 failed / 18 ignored (diukur 2026-12-21 ~01:51 WIB).
  Ukuran/bilangan baris di disk dapat berubah tiap rebuild, lihat §1.
- `HttpAudioSource` (OkHttp langsung ke ytapi) TIDAK diimplementasikan —
  UniFFI berhasil, jadi tidak dibutuhkan. Bila `.so` suatu saat tidak bisa
  dibangun (mis. CI tanpa NDK), implementasikan per
  `docs/API-CONTRACT.md` dan evaluasi ulang.

## 3. Endpoint ytapi yang dipakai

Base URL `https://ytapi.apime.cyou` (jangan hardcode URL lain sebagai sumber
musik utama). Detail lengkap + contoh respons + error teruji:
[`API-CONTRACT.md`](API-CONTRACT.md) (sampel di `docs/api-samples/`).

| Endpoint | Dipakai oleh |
|---|---|
| `GET /api/music/home`, `/explore`, `/charts` | Home / Explore / Charts (cache 1 jam) |
| `GET /api/music/moods`, `/mood` | Layar Moods (grid 2 kolom; tap → sections) |
| `GET /api/music/search?q&filter` | Search (debounce 300 ms; filter Semua/Lagu/Album/Artis/Playlist — filter albums/artists/playlists **belum ter-probe live**, hanya songs/all) |
| `GET /api/music/song?id` | Detail lagu |
| `GET /api/music/album?id`, `/artist?id`, `/playlist?id` | Layar detail |
| `GET /api/music/audio?id` | **Satu-satunya sumber URL stream** (`track.best.url`) |
| `GET /api/music/lyrics?id&artist&title` | Lirik (artist+title wajib) |
| `GET /api/download/v3?id&type` | Info unduhan (SnapYT, 27 format) |
| `GET /api/download/stream?id` | Byte stream unduhan (Range/resume, 206) |

Aturan umum: User-Agent browser wajib (Cloudflare 403 error 1010 bila UA
`Python-urllib/*`); tanpa API key/auth; sukses `{"success": true, ...}`;
error `{"success": false, "error": "...", "status": 400}` (tampilkan ke
user, bukan crash); semua ID adalah ID YouTube; HTTPS saja
(`usesCleartextTraffic=false`, `allowBackup=false`).

## 4. Keputusan arsitektur penting + ruling

| # | Keputusan / ruling | Alasan | Status |
|---|---|---|---|
| 1 | **Rust core untuk logika berat; Kotlin tipis untuk UI** | Rust: HTTP, parsing, cache, antrian — satu implementasi, performa & ukuran terkendali di HP kentang. Kotlin: UI Compose + Media3 (notification/foreground service paling matang). | Diterapkan (Task 2–5) |
| 2 | **Playback tetap Media3/ExoPlayer di Kotlin** | Integrasi notification/foreground service; Rust hanya memasok URL stream + expiry via `RustAudioSource`. | Diterapkan (Task 3) |
| 3 | **Satu sumber data utama: ytapi** | Diberikan langsung developer; tidak ada scraping Innertube di jalur utama. | Diterapkan |
| 4 | **TLS native-roots, bukan webpki-roots** | Egress proxy sandbox menandatangani ulang TLS dengan CA-nya sendiri (hanya ada di system store). Di HP: Android system store. | Ruling (Task 2) |
| 5 | **Target APK ≤ 5 MB, RAM < 100 MB** (diperketat dari ≤10 MB / <150 MB) | APK asli hanya 4,0 MB; target lama 2,5× lebih longgar dari yang dikalahkan. Bila Rust core + Media3 tidak muat ≤5 MB, Task 6 mencatat pengecualian. | Target; **belum terukur** (APK belum di-build) |
| 6 | **Fallback Lokal (Task 8)** | Tanpa fallback, rebuild mati total bila ytapi mati sementara varian Lokal asli tetap jalan. Hanya home/search/audio; penanda UI "mode cadangan" SUDAH ADA (banner `HomeScreen`, commit `47499a3`). | Kode selesai, ter-commit `3eb15f0` (Task 8) + `47499a3` (penanda UI) |
| 7 | **Search DI-CACHE, TTL 300 dtk, kunci per query+filter** (ruling M7 baru 22:56 WIB) | Hasil cari harus segar (TTL 1 jam terlalu basi), tapi navigasi bolak-balik dengan query sama dalam 5 menit tidak perlu memanggil jaringan lagi di HP kentang. Menggantikan ruling M7 lama (search tanpa cache). | Implementasi Rust ada di HEAD (`api.rs`, `SEARCH_TTL_SECS = 300`; `search_cache` 5 passed, 1 ignored); wiring SUDAH ada sejak Fix Pass 2 Wave 1 (commit `08e5d59`): `new_with_cache` + `sharedCore` via `newWithCache(cacheDir)` — FINAL-REVIEW-2 F1 tertutup (aktivasi runtime belum terverifikasi, butuh build + run pertama) |
| 8 | **Thumbnail kecil (w60/w120), cache dibatasi** | HP kentang kehabisan RAM saat gambar besar dimuat. Pengecualian: header artis w540 (terkecil yang ada di `artist.json`). | Diterapkan (Task 5) |
| 9 | **URL audio tidak di-cache; refresh bila expiry < 60 dtk** | Stream kedaluwarsa ~6 jam (`expiresInSeconds` ~21540); refresh memberi margin besar. | Diterapkan (Task 3) |
| 10 | **Lirik: artist+title wajib di client** | Kontrak API mewajibkan keduanya (400 bila kurang), berbeda dari interface APK asli yang menandainya opsional. | Diterapkan (Task 2/5) |
| 11 | **Download default Opus 71 kbps** | Titik hemat terbaik (~2,65 MB/lagu 5 menit); MP3 128 kbps (~4,78 MB) bila butuh kompatibilitas maksimal. | Diterapkan (Task 4) |
| 12 | **Error API ditampilkan, bukan crash** | API bisa mati/berubah respons tanpa pemberitahuan; layar kosong/crash dilarang. Lirik kosong → "lirik tidak tersedia". | Diterapkan |
| 13 | **Pekerja TIDAK commit / TIDAK edit LEDGER.md / TIDAK menjalankan Gradle** | Hanya koordinator yang commit + mencatat; gate run Gradle 00:49 WIB gagal ("The first result from the daemon was empty") meski approval sudah diberikan; diagnosis daemon 01:09 WIB 0 output (exit 124), approval diagnosis timeout — diagnosis TIDAK boleh diulang tanpa Malik meminta; jangan retry tanpa Malik meminta. | Aturan tim (TEAM.md) |
| 14 | **Keystore rilis di luar repo; tanpa secret di repo** | Keamanan rilis (Task 7); fingerprint SHA-256 dicatat di `docs/RELEASE.md` §3.3 (dokumen SUDAH ADA; fingerprint masih BELUM ADA karena keystore belum dibuat). | Aturan; Task 7: draf `RELEASE.md` sudah ada (2 BLOKIR, 9 BELUM dari 13 item), keystore + keputusan K1–K6 belum ada |

## 5. Yang belum bisa didokumentasikan (informasi belum ada)

Hal-hal berikut **tidak ada** di dokumen ini karena datanya belum ada —
bukan karena lupa ditulis. Jangan mengisi dengan tebakan:

1. **Angka performa nyata** (ukuran APK, cold start, RAM, frame terlewat):
   APK belum pernah di-build; `scripts/measure-apk.sh` belum pernah
   dijalankan terhadap APK nyata; cold start & RAM butuh emulator/perangkat
   (dicatat SKIP di skrip). Target ≤5 MB / <2 dtk / <100 MB masih target,
   bukan hasil ukur. → Task 6 (agen #14, `docs/PERF-BUDGET.md` SUDAH ADA;
   angka `.so` komponen terbaru ada di §1 dokumen ini — PERF-BUDGET.md
   masih memakai angka `.so` lama).
2. **Hasil tes Kotlin** (353 `@Test` di 23 file: `PlayerRepositoryTest` 48,
   `LibraryTest` 10, 156 tes ViewModel, `ParseLrcTest` 25, `LrcParserTest`
   21, `EntityTest` 20, dst.): 0 dieksekusi — blocker Gradle (gate run
   00:49 WIB gagal meski approval diberikan; diagnosis 01:09 WIB 0
   output, exit 124). Tidak ada klaim lolos/gagal di dokumen ini.
3. **Rilis**: `docs/RELEASE.md` SUDAH ADA (agen #22, draf rilis);
   versionName/versionCode, fingerprint keystore, dan kanal update belum
   diputuskan. Keystore rilis baru belum dibuat (dan bila dibuat, disimpan
   di luar repo).
4. **Penanda UI "mode cadangan"**: SUDAH ADA — `fallback_active()` di Rust
   diekspos lewat bridge sebagai `MusicToday.fallbackActive()` (binding
   `musictoday_core.kt:1514,1759`) → `MusicRepository.isFallbackActive()`
   → `HomeViewModel.isFallbackActive` → banner `FallbackBanner` di
   `HomeScreen` ("Mode cadangan — memakai jalur lokal, sebagian fitur
   mungkin terbatas").
5. **Filter search albums/artists/playlists**: belum ter-probe live
   (hanya songs/all terverifikasi); suite `live_filters` (4 tes) ada tapi
   ignored — belum pernah dijalankan lolos. Perilaku pastinya belum bisa
   didokumentasikan.
6. **Rate limit / kuota ytapi**: tidak ada header `X-RateLimit` yang
   terlihat; batas pemakaian belum diketahui — Task 2 menangani 429 dengan
   backoff, tapi angkanya belum terukur.
7. **Pagination search** (`continuation`): cara memakainya belum diprove.
8. **Latensi/timeout API**: perilaku saat API lambat belum diukur.
9. **URL Opus 71 kbps yang sebenarnya untuk DownloadWorker**: caveat I6 —
   `availableFormats` tidak membawa URL per format; perlu probe lanjutan
   apakah `download/v3` menerima parameter quality/format.

## 6. Peta file (ringkas)

```
musictoday-rebuild/
├── README.md                     # gambaran proyek, build & tes, status Task 1–8
├── LEDGER.md                     # sumber kebenaran status, bukti tes, ruling
├── core/
│   ├── Cargo.toml                # uniffi 0.29, reqwest (rustls native-roots), serde
│   ├── src/{api,models,cache,body_limit,local,bridge,lib}.rs
│   ├── tests/                    # api_parsing, bridge, bridge_cache, cache,
│   │                           # edge_cases, fallback_flag, local_fallback,
│   │                           # live_api, live_filters, operation_deadline,
│   │                           # regression_r2, response_size_limit, retry,
│   │                           # search_cache, security_url_validation,
│   │                           # success_flag
│   ├── tests/fixtures/           # innertube-{browse,search,player}.json (direkam 2026-12-20)
│   ├── bindgen/                  # wrapper lokal uniffi-bindgen 0.29.5
│   └── jniLibs/{arm64-v8a,armeabi-v7a}/libmusictoday_core.so
├── app/src/main/java/com/musictoday/
│   ├── MainActivity.kt, MusicTodayApp.kt
│   ├── ui/{home,search,detail,player,navigation}/
│   ├── player/{PlaybackService,PlayerRepository,AudioSource,RustAudioSource,
│   │          DownloadWorker,RustDownloadUrlProvider}.kt
│   ├── data/{MusicRepository}.kt
│   ├── data/local/               # 7 entity + MusicDao + MusicDatabase + LibraryRepository
│   └── rust/uniffi/musictoday_core/musictoday_core.kt   # binding hasil generate
├── app/src/test/                 # tes Kotlin (ditulis, belum dieksekusi)
├── docs/
│   ├── PLAN.md, API-CONTRACT.md, ARCHITECTURE.md (dokumen ini),
│   │   RUST-BRIDGE-STATUS.md, TEAM.md
│   ├── PERF-BUDGET.md            # agen #14 (angka diperbarui 2026-12-21)
│   ├── RELEASE.md                # agen #22 (draf rilis)
│   ├── api-samples/*.json        # 20 sampel respons API (valid JSON)
│   └── analysis/                 # BUG-LIST, RATING-ANALYSIS, REVISION-*,
│   │                           # TEST-PLAN, PLAYBACK-REVIEW, + laporan agen tim
├── scripts/{probe-api.sh,probe_api.py,probe_filters.py,measure-apk.sh}
└── core/BRIDGE.md                # catatan build & regen bridge (detail teknis)
```
