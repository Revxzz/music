# Rencana Tes — Rebuild MusicToday

- **Penulis:** QA LEAD (agen #10)
- **Tanggal:** 2026-12-20
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **Acuan:** `docs/PLAN.md`, `docs/API-CONTRACT.md`, `LEDGER.md`,
  `docs/analysis/BUG-LIST.md` (§ Penilaian TDD + Cakupan tes yang hilang),
  `docs/analysis/REVISION-LOG.md`
- **Status dokumen ini:** rencana. Dokumen ini TIDAK mengklaim satu pun tes
  lolos kecuali yang dicatat di § 0 dengan perintah + hasil yang dijalankan.

## 0. Baseline terverifikasi saat dokumen ini ditulis

| Suite | Perintah | Hasil | Kapan / oleh siapa |
|---|---|---|---|
| Rust offline | `cargo test --manifest-path core/Cargo.toml` | **52 passed, 0 failed** (26 parsing + 7 bridge + 6 cache + 5 local_fallback + 4 retry + 4 success_flag), 0 ignored di jalur offline | 2026-12-20, dijalankan QA LEAD saat menyusun dokumen ini |
| Rust live | `cargo test --test live_api --test bridge --test local_fallback -- --ignored` | **10 passed, 0 failed** (4 bridge + 2 live_api + 4 local_fallback) | 2026-12-20 ~23:00 WIB, diverifikasi koordinator (LEDGER.md, Task 8) — QA LEAD **tidak** menjalankannya ulang di sini |
| Kotlin | `:app:testDebugUnitTest` | **0 dieksekusi — BELUM TERVERIFIKASI** | Blocker Gradle (I7): approval timeout 3x, lihat LEDGER.md. Total tertulis 74 tes (bukan 70+ seperti briefing awal — lihat koreksi di § 1) |

**Koreksi angka terhadap briefing tugas ini:** briefing menyebut
PlayerRepositoryTest 8 dan LibraryTest 8. Di disk saat ini keduanya
**10** `@Test` (putaran revisi 2 menambah 2 tes tiap file, lihat
REVISION-LOG.md). Total Kotlin tertulis = **74** (10 + 10 + 50 ViewModel +
4 DownloadWorker), semuanya BELUM dieksekusi.

**Peringatan — tim paralel sedang menulis saat dokumen ini disusun:**
antara pemeriksaan awal QA LEAD dan penulisan dokumen ini, agen paralel
menambah file tes baru yang belum ada di baseline § 0: `core/tests/
search_cache.rs` (6 tes, M7 — status RED, lihat § 1a), `core/tests/
live_filters.rs` (4 tes live, `#[ignore]`), `app/src/test/.../player/
AudioSourceContractTest.kt` (7 tes), `app/src/test/.../data/ParseLrcTest.kt`
(25 tes). Total Kotlin tertulis menjadi **106** (74 + 7 + 25). Angka-angka
di § 1/§ 3b sudah diperbarui untuk file-file ini; bila agen paralel
menambah file lagi setelah dokumen ini ditulis, angka di sini kedaluwarsa
dan yang berlaku adalah hitungan dari laporan XML saat eksekusi (§ 3a
langkah 4).

**Aturan membaca dokumen ini:** kolom "Status" hanya mengenal tiga nilai —
`HIJAU (terverifikasi)` (ada perintah + exit 0 yang dijalankan),
`TERTULIS, BELUM DIEKSEKUSI` (file ada, belum pernah jalan),
`TIDAK ADA` (tidak ada file tesnya). Tidak ada nilai keempat.

---

## 1. Matriks cakupan

### 1a. Rust core (`core/`)

| Modul | File tes | Jumlah | Status eksekusi | Celah |
|---|---|---|---|---|
| `models.rs` — parsing home/search/song/audio/lyrics/album/artist/playlist/moods/mood/download | `core/tests/api_parsing.rs` | 26 | HIJAU (offline) | Tidak ada tes parsing untuk `explore`/`charts` sebagai bentuk sendiri (hanya diasumsikan sama dengan home); tidak ada tes `parse_lyrics` untuk `syncedLyrics` LRC (hanya `plainLyrics`) |
| `api.rs` — `YtapiClient` (home/search/song/audio/lyrics/album/artist/playlist/moods/mood/download, timeout 15 dtk) | `api_parsing.rs` (parse), `success_flag.rs`, `retry.rs`, `live_api.rs` | 26 + 4 + 4 + 2 live | HIJAU (offline + live) | `lyrics()` hanya teruji lewat parsing + live bridge; **tidak ada tes offline** (mock server) yang membuktikan `artist`+`title` selalu dikirim dan 400-nya ditangani — lihat celah P1-1 |
| `api.rs` — retry/backoff 429/5xx | `core/tests/retry.rs` | 4 | HIJAU | Tidak ada tes retry pada jalur fallback (ytapi 429 lalu Lokal), dan tidak ada tes `Retry-After` > 5 dtk (cap) |
| `api.rs` — flag `success:false` di HTTP 200 | `core/tests/success_flag.rs` | 4 | HIJAU | `download` hanya tercakup lewat `get_json` generik, bukan tes khusus 200 + `success:false` untuk endpoint download |
| `cache.rs` — `FileCache` (TTL 1 jam, eviction 10 MB, `put` → `Result`) | `core/tests/cache.rs` | 6 | HIJAU | Tidak ada tes TTL untuk kunci per-id/per-params (`album:{id}`, `mood:{params}`); tidak ada tes eviction saat satu entri > batas sendirian |
| `bridge.rs` — UniFFI (song/lyrics/download/album/artist/playlist/moods/mood) | `core/tests/bridge.rs` | 7 offline + 4 live (ignored) | HIJAU (offline 7; live 4 lolos per LEDGER) | Tes offline hanya memeriksa **bentuk** record dari sampel JSON, bukan pemanggilan nyata lewat FFI; tidak ada tes `BridgeError::RateLimited` sampai ke Kotlin |
| `local.rs` — `LocalClient` Innertube (Task 8) + `with_fallback()` | `core/tests/local_fallback.rs` | 5 offline + 4 live (ignored) | HIJAU (offline 5; live 4 lolos per LEDGER, termasuk ytapi-mati → Lokal) | Tidak ada tes offline untuk: ytapi 403 Cloudflare → fallback; ytapi 429 → fallback (bukan retry dulu?); **keduanya gagal** → pesan error menyebut kedua sumber (hanya diklaim di kode, belum ada tesnya); `fallback_active()` belum teruji berubah dari false → true |
| `api.rs` — search cache TTL 300 dtk (ruling M7, 22:56 WIB) | `core/tests/search_cache.rs` | 6 (5 jalan + 1 `#[ignore]` manual) | **MERAH — RED state, dikerjakan agen paralel saat dokumen ini ditulis:** `cargo test --test search_cache` → 3 passed, 2 failed (`same_query_and_filter_is_cached_within_ttl`, `same_query_and_filter_with_filter_is_cached`), 1 ignored | Implementasi cache di `search()` belum ada (`api.rs:223` masih `get_json` langsung). Tes ke-6 (kedaluwarsa setelah 300 dtk) di-`ignore` dengan alasan tertulis: "manual: menunggu TTL 300 detik penuh; butuh TTL yang bisa disuntik agar cepat" — itu celah tersendiri: TTL harus bisa disuntik agar tes expiry bisa jalan cepat (lihat P0-4) |
| `api.rs` — search filter albums/artists/playlists | `core/tests/live_filters.rs` | 4 live (`#[ignore]`) | TERTULIS, BELUM DIEKSEKUSI (live) | Menutup catatan LEDGER Task 5A (filter selain songs/all belum ter-probe); sampel `docs/api-samples/search_filter_{albums,artists,playlists}.json` sudah ada di disk |
| `lib.rs` | — (0 unit test) | 0 | — | Tidak ada unit test di `src/` sama sekali (semua tes adalah integration test di `core/tests/`). Diterima: logika tinggal di `api`/`models`/`cache`/`local`. |

**Total Rust: 52 offline HIJAU + 10 live HIJAU (per LEDGER) = 62 `@[test]`
di 7 file — ditambah 6 tes `search_cache` (MERAH, dalam pengerjaan) dan
4 tes live `live_filters` (belum dieksekusi).** Tidak ada tes Rust yang
di-`#[ignore]` selain 10 live itu + 1 tes expiry search_cache yang
di-ignore dengan alasan tertulis; tidak ada tes yang di-skip diam-diam.

### 1b. Kotlin — playback & data (`app/src/main/.../player`, `.../data`)

| Modul | File tes | Jumlah | Status eksekusi | Celah |
|---|---|---|---|---|
| `PlayerRepository` (play/refresh/sleep timer/next/stop, retry network 1x) | `app/src/test/.../player/PlayerRepositoryTest.kt` | 10 | TERTULIS, BELUM DIEKSEKUSI | Lihat § 2 (P0-3, P1-4): `getAudio()` melempar error non-IO belum teruji; `close()`/shutdown executor (M12) belum teruji; `stop()` (#15) belum teruji |
| `PlaybackService` (MediaSession callback, foreground service) | — | 0 | TIDAK ADA | **Tidak ada tes sama sekali.** Jalur crash I2/C3 (callback tanpa try/catch, factory null) hanya diperbaiki di kode, belum pernah dibuktikan oleh tes — lihat P0-2 |
| `RustAudioSource` (mapping `SongStream` → `StreamInfo`) | — | 0 | TIDAK ADA | **Tidak ada tes sama sekali.** Mapping `ULong→Long`, `UInt→Int`, `fetchedAtUnix` → sisa umur tidak teruji — lihat P0-1. Catatan: `AudioSourceContractTest.kt` (baris di bawah) menguji kontrak `AudioSource`, bukan mapping UniFFI ini |
| `AudioSource` — kontrak (getAudio melempar, validasi URL/expiry) | `app/src/test/.../player/AudioSourceContractTest.kt` | 7 | TERTULIS, BELUM DIEKSEKUSI (ditulis agen paralel saat dokumen ini disusun) | Menutup sebagian P0-5: `getAudio_melemparSaatApiGagal`, `..._bukanHanyaIOException`, validasi URL kosong/blank, expiry negatif, dua pemanggilan bersamaan. Yang masih hilang: propagasi sampai `PlaybackService`/UI (P0-2) |
| `parseLrc` kanonis (lapisan data) | `app/src/test/.../data/ParseLrcTest.kt` | 25 | TERTULIS, BELUM DIEKSEKUSI (ditulis agen paralel saat dokumen ini disusun) | File tes khusus untuk `parseLrc` kanonis di `com.musictoday.data` (sebelumnya hanya 3 tes parseLrc di dalam `LyricsViewModelTest`); menutup sebagian P2-3 |
| `RustDownloadUrlProvider` (`download/v3`, proxyUrl vs downloadUrl, label Opus 71 kbps) | — | 0 | TIDAK ADA | **Tidak ada tes sama sekali** — lihat P1-5 |
| `LibraryRepository` + Room 7 tabel (favorit/riwayat/playlist/queue/download) | `app/src/test/.../data/local/LibraryTest.kt` | 10 | TERTULIS, BELUM DIEKSEKUSI | Race `@Transaction` (M4) hanya tertulis, belum dieksekusi; tidak ada tes konkurensi (dua `enqueue` bersamaan → posisi unik) |
| `DownloadWorker` (unduh, resume Range, 200-vs-206, HTTP gagal) | `app/src/test/.../player/DownloadWorkerTest.kt` | 4 (Robolectric + `TestListenableWorkerBuilder` + interceptor OkHttp) | TERTULIS, BELUM DIEKSEKUSI | Tidak ada tes: batal di tengah (`CancellationException` dilempar ulang, I10), storage penuh, progres dilaporkan, file lengkap tidak dihapus saat re-download gagal (M11b), enqueue ulang setelah FAILED (`ExistingWorkPolicy.KEEP`) — lihat P1-6 |
| `MusicRepository` / `RustMusicRepository` (mapping record bridge → model UI) | — (hanya `FakeMusicRepository` pribadi di tiap file tes ViewModel) | 0 | TIDAK ADA | **Tidak ada tes integrasi** untuk repository asli; semua tes ViewModel memakai fake — lihat P1-3 |
| `MusicTodayApp` (wiring: `audioSourceFactory`, WorkManager `Configuration.Provider`) | — | 0 | TIDAK ADA | Regresi C3 (factory null → crash) tidak akan ketahuan oleh tes apa pun — lihat P1-7 |

### 1c. Kotlin — ViewModel (`app/src/main/.../ui`)

| ViewModel | File tes | Jumlah | Status eksekusi | Celah |
|---|---|---|---|---|
| `HomeViewModel` | `ui/home/HomeViewModelTest.kt` | 5 | TERTULIS, BELUM DIEKSEKUSI | Tidak ada tes state loading/error kosong (home gagal → UI apa?) |
| `SearchViewModel` | `ui/search/SearchViewModelTest.kt` | 8 | TERTULIS, BELUM DIEKSEKUSI | `collect` (bukan `collectLatest`) — pencarian lama tidak dibatalkan; filter albums/artists/playlists belum ter-probe live (LEDGER Task 5A) |
| `ArtistViewModel` | `ui/detail/ArtistViewModelTest.kt` | 6 | TERTULIS, BELUM DIEKSEKUSI | Header memakai thumbnail w540 (terkecil yang ada) — tidak ada tes fallback bila thumbnail kosong |
| `AlbumViewModel` | `ui/detail/AlbumViewModelTest.kt` | 5 | TERTULIS, BELUM DIEKSEKUSI | — |
| `PlaylistViewModel` | `ui/detail/PlaylistViewModelTest.kt` | 5 | TERTULIS, BELUM DIEKSEKUSI | — |
| `MoodsViewModel` | `ui/detail/MoodsViewModelTest.kt` | 7 | TERTULIS, BELUM DIEKSEKUSI | — |
| `PlayerViewModel` | `ui/player/PlayerViewModelTest.kt` | 6 | TERTULIS, BELUM DIEKSEKUSI | `coverUrl` opsional (SongStream tanpa thumbnail) — tidak ada tes lagu tanpa cover |
| `LyricsViewModel` (+ `parseLrc` kanonis di lapisan data) | `ui/player/LyricsViewModelTest.kt` | 8 | TERTULIS, BELUM DIEKSEKUSI | `parseLrc` teruji (multi-tag, fraksi 1–3 digit, metadata dilewati); **tidak ada tes** jalur `lyrics()` gagal → "lirik tidak tersedia" (bukan error) |

**Total Kotlin: 106 tertulis (74 + 7 `AudioSourceContractTest` + 25
`ParseLrcTest`, keduanya dari agen paralel), 0 dieksekusi.** Tidak ada tes UI Compose
(`createComposeRule`), tidak ada tes instrumented, tidak ada tes navigasi
(`NavGraph`), tidak ada tes performa Task 6 (cold start / RAM / ukuran APK
hanya diukur manual lewat `scripts/measure-apk.sh`, itu pun belum pernah
jalan terhadap APK nyata karena APK belum bisa di-build).

### 1d. Yang sengaja tidak ada (bukan celah, dicatat agar tidak ditagih)

- Tes UI Compose / screenshot: belum diputuskan tim; bila diputuskan,
  masuk sebagai pekerjaan baru, bukan celah dari rencana ini.
- Tes performa otomatis (cold start < 2 dtk, RAM < 100 MB, APK ≤ 5 MB):
  gate-nya pengukuran manual Task 6, bukan suite unit.
- Tes live Kotlin terhadap API asli: tidak ada dan tidak direncanakan
  (tes Kotlin memakai fake/mock; live hanya di Rust).

---

## 2. Daftar celah tes prioritas

Diurutkan: P0 = menahan kebenaran rilis (bug crash/data-salah bisa lolos
tanpa ketahuan) → P1 = menahan kepercayaan pada fitur → P2 = pengerasan.
"Celah" di sini berarti **tesnya tidak ada ATAU ada tapi belum pernah
dieksekusi** — keduanya sama-sama berarti "belum terbukti", dan dokumen ini
tidak membedakan keduanya dalam klaim.

### P0

- **P0-1 — `RustAudioSource`: mapping UniFFI tanpa tes (BUG-LIST § Cakupan).**
  File: `app/src/main/.../rust/RustAudioSource.kt`. Yang belum teruji:
  `ULong→Long` (`expiresInSeconds`, `contentLength`), `UInt→Int` (itag,
  bitrate), dan `fetchedAtUnix` → sisa umur (`expiresInSeconds - elapsed`,
  perbaikan R2). Satu overflow/salah konversi = player memutar URL basi
  atau crash. Tes yang dibutuhkan: unit test dengan `MusicToday` fake —
  stream segar → `StreamInfo` membawa sisa umur yang benar; stream
  `fetchedAtUnix` 6 jam lalu → sisa 0 / ditolak; `contentLength` besar
  tidak overflow ke negatif.
- **P0-2 — `PlaybackService`: 0 tes; jalur crash I2/C3 tidak terbukti.**
  File: `app/src/main/.../player/PlaybackService.kt`. Yang belum teruji:
  `onPlayFromMediaId` saat `getAudio()` melempar (harus `RESULT_ERROR`,
  bukan crash); `onStop` benar-benar stop + batalkan sleep timer +
  `stopSelf()` (#15); service berjalan tanpa `audioSourceFactory`
  (regresi C3). Tes yang dibutuhkan: Robolectric + `MediaSession` fake
  atau pemisahan callback ke kelas yang bisa diuji tanpa service.
- **P0-3 — Eksekusi 106 tes Kotlin: 0 dieksekusi (I7).**
  Ini bukan satu celah, ini celah yang menutupi semua celah lain: 10 tes
  `PlayerRepositoryTest` (termasuk M2 refresh-kedua-basi dan retry network
  #16), 10 tes `LibraryTest` (termasuk M4 transaksi, M9 cascade, M10
  anti-N+1, M15 tanpa `Thread.sleep`), 50 tes ViewModel, 4 tes
  `DownloadWorkerTest`, 7 tes `AudioSourceContractTest`, 25 tes `ParseLrcTest` — semuanya klaim tertulis, nol bukti. Menutup
  celah ini = menjalankan § 3 begitu blocker Gradle teratasi, bukan
  menulis tes baru. (Total tertulis saat dokumen ini ditulis: 106,
  termasuk 7 `AudioSourceContractTest` + 25 `ParseLrcTest` dari agen
  paralel — lihat § 0.)
- **P0-4 — M7: tes sudah ditulis dan MERAH, implementasi belum ada.**
  Temuan QA LEAD (diperbarui saat dokumen ditulis): LEDGER mencatat ruling
  M7 baru 2026-12-20 22:56 WIB (search DI-CACHE, TTL 300 detik, kunci per
  query+filter). Agen paralel sudah menulis `core/tests/search_cache.rs`
  (6 tes) — `cargo test --test search_cache` yang dijalankan QA LEAD:
  **3 passed, 2 failed** (`same_query_and_filter_is_cached_within_ttl`,
  `same_query_and_filter_with_filter_is_cached`), 1 ignored — tetapi
  `core/src/api.rs:223` (`search()`) **masih memanggil `get_json`
  langsung**; tidak ada TTL 300 di kode. Jadi ini RED state TDD yang
  benar, dan implementasi adalah langkah GREEN yang ditunggu. Celah
  tambahan di dalam celah ini: tes ke-6 (kedaluwarsa setelah 300 dtk)
  di-`ignore` karena "menunggu TTL 300 detik penuh; butuh TTL yang bisa
  disuntik agar cepat" — **TTL harus bisa disuntik** (parameter atau
  clock fake) agar tes expiry jalan dalam hitungan detik, bukan 5 menit;
  tes yang di-ignore manual tidak boleh dihitung sebagai cakupan.
  Kriteria tutup: 6/6 hijau termasuk tes expiry yang tidak lagi
  di-ignore (atau TTL tersuntik + tes expiry hijau).
- **P0-5 — `getAudio()` melempar: kontrak teruji, propagasi ke service/UI belum.**
  Sebagian tertutup oleh agen paralel saat dokumen ini ditulis:
  `AudioSourceContractTest.kt` (7 tes) menguji `getAudio()` melempar saat
  API gagal (termasuk error bukan-`IOException`) dan validasi URL/expiry.
  Yang masih hilang: tidak ada tes di sisi `PlaybackService` yang
  membuktikan error itu sampai ke UI sebagai pesan, bukan crash
  (berkaitan dengan P0-2; bila P0-2 dikerjakan, celah ini tertutup).

### P1

- **P1-1 — `YtapiClient::lyrics()` tanpa tes offline (BUG-LIST § Cakupan).**
  Hanya ada `lyrics_parses_plain_text` (parsing) + live bridge. Belum
  teruji offline (mock server lokal seperti `retry.rs`): `lyrics()`
  selalu mengirim `artist` DAN `title`; respons tanpa `syncedLyrics`
  → `plainLyrics` dipakai; lagu tanpa lirik → error yang jelas (bukan
  panic, bukan string kosong yang dikira lirik).
- **P1-2 — Fallback Task 8: `fallback_active()` dan penanda UI "mode cadangan"
  tanpa tes.**
  Rust: tidak ada tes offline untuk ytapi 403 Cloudflare → fallback;
  ytapi 429 → fallback vs retry (urutan mana dulu?); keduanya gagal →
  error menyebut kedua sumber; `fallback_active()` false → true.
  Kotlin: penanda UI "mode cadangan" belum dikerjakan sama sekali
  (LEDGER Task 8) — dan karena `fallback_active` belum diekspos lewat
  bridge, tidak ada tes yang bisa ditulis untuknya sampai bridge
  diperluas. Tes bridge untuk `fallback_active` masuk P1 ini.
- **P1-3 — `RustMusicRepository`: mapping bridge → model UI tanpa tes.**
  Semua tes ViewModel memakai `FakeMusicRepository` pribadi per file.
  Mapping nyata (record UniFFI → `MusicItem`/`SongDetail`, `MoodItem.id
  = params`, `parseLrc` dari `syncedLyrics`) belum pernah diuji
  terhadap satu pun respons asli. Tes yang dibutuhkan: repository
  dengan bridge fake yang mengembalikan record dari
  `docs/api-samples/*.json` → assert model UI-nya benar.
- **P1-4 — `PlayerRepository`: `close()`/shutdown (M12) dan `stop()` (#15)
  tanpa tes.**
  `close()` memanggil `shutdown()` executor sleep timer; tidak ada tes
  yang membuktikan thread `"sleep-timer"` berhenti dan `setSleepTimer`
  setelah `close()` tidak menjadwalkan lagi. `stop()` (player.stop +
  batalkan timer + `stopSelf()`) juga belum teruji.
- **P1-5 — `RustDownloadUrlProvider`: 0 tes.**
  Belum teruji: memakai `proxyUrl` (resumable, Range → 206) bila ada,
  fallback `downloadUrl` bila tidak ada; `selectedFormat` Opus 71 kbps
  hanya label (caveat I6 LEDGER) — tes harus menegaskan perilaku ini,
  bukan mengasumsikan URL per format ada.
- **P1-6 — `DownloadWorker`: batal, storage penuh, progres, re-download
  (I8/I10/M11).**
  4 tes yang ada menutup selesai/resume/200/404. Belum ada tes:
  pembatalan di tengah → `CancellationException` dilempar ulang (bukan
  FAILED); storage penuh → FAILED + file parsial dibersihkan; progres
  dilaporkan berkala; re-download yang gagal HTTP tidak menghapus file
  COMPLETED yang terverifikasi (M11b); enqueue ulang setelah FAILED
  dengan `ExistingWorkPolicy.KEEP` — jalan atau tertahan work lama
  (dugaan belum terbukti di BUG-LIST).
- **P1-7 — Wiring `MusicTodayApp`: 0 tes (regresi C3).**
  `audioSourceFactory = { RustAudioSource() }` + WorkManager
  `Configuration.Provider` untuk `DownloadWorker.Factory` hanya ada di
  kode. Tidak ada tes (Robolectric `Application` atau tes wiring)
  yang gagal bila seseorang menghapus satu baris itu. Minimal: tes
  yang menegaskan factory ter-assign dan `DownloadWorker.Factory`
  bisa membuat worker dengan provider nyata.
- **P1-8 — `SearchViewModel`: `collect` vs `collectLatest` + filter
  belum ter-probe.**
  Pencarian yang berjalan tidak dibatalkan mid-flight (LEDGER Task 5A);
  belum ada tes yang membuktikan hasil pencarian lama tidak menimpa
  hasil pencarian baru (race). Filter albums/artists/playlists belum
  ter-probe live — tes harus memakai sampel JSON nyata bila probe
  sudah ada, atau ditandai BELUM TERVERIFIKASI sampai probe ada.

### P2

- **P2-1 — Cache: kunci per-id/per-params dan eviction ekstrem.**
  Tidak ada tes TTL untuk `album:{id}`/`artist:{id}`/`mood:{params}`;
  tidak ada tes satu entri > batas 10 MB sendirian; tidak ada tes
  `put` gagal tulis → panggilan API tetap sukses (best-effort).
- **P2-2 — Retry: `Retry-After` > 5 dtk (cap) dan retry di jalur fallback.**
  `retry.rs` menguji `Retry-After: 0`; belum ada tes cap 5 dtk dan
  belum ada tes 429 di `local.rs` (Innertube) — apakah Lokal ikut
  me-retry atau langsung gagal?
- **P2-3 — `parse_lyrics` untuk `syncedLyrics` (LRC).**
  Sebagian tertutup oleh agen paralel: `ParseLrcTest.kt` (25 tes) menguji
  `parseLrc` kanonis di lapisan data. Yang masih hilang: tes Rust yang
  mem-parse `syncedLyrics` dari sampel `lyrics.json` menjadi `LyricLine`
  ber-stempel waktu (sisi `YtapiClient::lyrics()`, bukan parser Kotlin).
- **P2-4 — `LibraryRepository` konkurensi.**
  M4 (`withTransaction`) tertulis tapi belum dieksekusi; belum ada tes
  konkurensi eksplisit (dua `enqueue`/`addToPlaylist` bersamaan →
  posisi tetap unik; dua `addHistory` bersamaan → `playCount` +2).
- **P2-5 — `LyricsViewModel`: lagu tanpa lirik.**
  Belum ada tes jalur `lyrics()` gagal/kosong → UI menampilkan "lirik
  tidak tersedia" (bukan error, bukan layar kosong).
- **P2-6 — `HomeViewModel` / `PlayerViewModel` edge.**
  Home gagal total → state error (bukan sections kosong diam-diam);
  lagu tanpa cover (`coverUrl` null) → player tetap jalan tanpa crash.
- **P2-7 — Tes `explore`/`charts` sebagai bentuk sendiri.**
  Saat ini hanya diasumsikan sama dengan home; satu tes parsing per
  endpoint dari sampel akan menutup asumsi ini.

---

## 3. Strategi eksekusi

### 3a. Urutan menjalankan suite (saat blocker Gradle teratasi)

Jalankan **dalam urutan ini** — tiap langkah harus hijau sebelum lanjut,
agar sumber kegagalan tidak tercampur. Semua perintah dari root repo
`~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`.

| # | Perintah | Yang dibuktikan | Catatan |
|---|---|---|---|
| 1 | `export PATH="$HOME/.cargo/bin:$PATH" && cargo test --manifest-path core/Cargo.toml` | Rust offline: 52 passed, 0 failed | Sudah hijau saat dokumen ini ditulis (dijalankan QA LEAD). Ulangi tiap ada perubahan Rust. |
| 2 | `cargo test --manifest-path core/Cargo.toml -- --ignored` | Rust live: 10 passed, 0 failed (API asli + Innertube) | Butuh jaringan. Boleh gagal karena jaringan/API, **bukan** karena kode — bila gagal, catat penyebabnya di LEDGER, jangan diam-diam mengulang sampai hijau. |
| 3 | `cd ~/workspace/musictoday-rebuild && JAVA_HOME=~/jdk17 ~/gradle-8.9/bin/gradle --no-daemon :app:testDebugUnitTest` (dengan `GRADLE_OPTS` proxy + truststore seperti LEDGER.md) | Kotlin: 106 tes tertulis → semua hijau | **Perintah yang menunggu approval user** (blocker I7). Jangan ganti dengan `gradle` lain tanpa mencatatnya. |
| 4 | Bila langkah 3 hijau: `find app/build/test-results/testDebugUnitTest -name '*.xml' -exec grep -l 'failures="[1-9]' {} \;` harus kosong, dan `grep -h 'tests='` dijumlahkan = 106 | Tidak ada kegagalan tersembunyi di XML hasil (bukan hanya "BUILD SUCCESSFUL") | Gradle bisa hijau bila modul tes tidak jalan; angka 106 adalah pemeriksaannya — hitung ulang dari XML bila agen paralel menambah tes setelah dokumen ini ditulis. |
| 5 | Ulangi langkah 1–3 **tiga kali berturut-turut** bila ada tes yang flaky (pernah gagal lalu lolos tanpa perubahan kode) | Stabilitas, bukan sekali-lolos | Flaky = gagal; lihat § 4. |

**Yang TIDAK dijalankan di sini:** `./gradlew` (tidak ada di repo),
`cargo test` dengan filter yang menyembunyikan suite lain, dan
`-- --ignored` tanpa jaringan (hasilnya bukan bukti).

### 3b. Kriteria "siap rilis" (terukur — semua harus terpenuhi, bukan sebagian)

1. **Rust hijau:** `cargo test` → 52 passed, 0 failed; `cargo test -- --ignored`
   → 10 passed, 0 failed. Angka boleh naik bila tes baru ditambah, tidak
   boleh turun; `ignored` di luar 10 live + 1 tes expiry search_cache
   (manual, beralasan tertulis) = 0. **Catatan saat dokumen ditulis:
   `cargo test --test search_cache` sedang MERAH (3 passed, 2 failed) —
   suite penuh belum hijau sampai M7 diimplementasikan (P0-4).**
2. **Kotlin hijau:** `:app:testDebugUnitTest` → **106 passed, 0 failed,
   0 skipped** (angka 106 = hitungan saat dokumen ditulis; diperbarui bila
   tes P0/P1 ditulis — pembaruan angka dicatat di dokumen ini, bukan
   diam-diam; yang berlaku saat eksekusi adalah jumlah dari laporan XML,
   § 3a langkah 4).
3. **Tidak ada tes yang di-skip diam-diam:** `grep -rn '@Ignore\|@Disabled'
   app/src/test core/tests` → kosong; bila satu pun `@Ignore` ditambah,
   harus disertai alasan + nomor celah (§ 2) di komentarnya dan dicatat
   di LEDGER oleh koordinator.
4. **Tidak ada tes yang tidak dieksekusi:** setiap file di `app/src/test`
   dan `core/tests` muncul di laporan hasil (XML/JUnit). File tes yang
   tidak muncul di laporan = belum dieksekusi = gagal kriteria ini.
5. **Celah P0 tertutup atau di-waiver tertulis:** P0-1, P0-2, P0-4, P0-5
   punya tes + hijau, atau Malik memberi waiver tertulis yang dicatat
   di LEDGER (bukan keputusan agen). P0-3 tertutup oleh kriteria 2.
6. **Tidak ada klaim tanpa bukti:** setiap "lolos" di LEDGER/laporan
   disertai perintah + exit status + angka (lihat § 4).
7. **`cargo build` 0 warning** (status quo sejak audit; warning baru =
   gagal kriteria ini sampai dibersihkan atau dicatat alasannya).

**Yang BUKAN kriteria rilis (jangan dipakai sebagai pengganti):**
"kode sudah dibaca dan terlihat benar", "tes tertulis" (tanpa eksekusi),
"lolos di mesin lain tanpa log", dan hasil live yang diulang sampai hijau
tanpa mencatat kegagalan di antaranya.

### 3c. Setelah suite hijau — apa yang masih BELUM terbukti oleh tes

Bahkan bila semua kriteria 3b terpenuhi, ini tetap di luar jangkauan
suite unit dan harus diuji manual sebelum rilis (Task 6/7):

- Cold start < 2 dtk, RAM < 100 MB saat memutar, APK ≤ 5 MB (Task 6).
- Putar lagu → kunci layar → notifikasi media muncul, audio jalan di
  background (Task 3 Step 5).
- Alur utama di HP kentang: cari → putar → lirik → favorit → unduh
  (Task 7 Step 2).
- Navigasi 10 layar di emulator RAM 2 GB tanpa OOM (Task 5 Step 5).

---

## 4. Aturan TDD untuk tim + larangan klaim tanpa bukti

### 4a. Siklus TDD (wajib untuk setiap perbaikan, Rust maupun Kotlin)

1. **RED — tulis tes yang gagal dulu.** Tes baru harus gagal dengan
   cara yang membuktikan ia menguji hal yang benar: gagal kompilasi
   karena fungsi belum ada (E0599 / unresolved reference), atau gagal
   assert karena perilaku lama. Tes yang langsung hijau tanpa perubahan
   kode = tes yang tidak menguji apa-apa — tulis ulang.
2. **GREEN — perbaikan minimal.** Ubah kode seminimal mungkin sampai
   tes baru hijau. Jangan refactor, jangan tambah fitur, jangan
   "sekalian perbaiki" hal lain dalam commit yang sama.
3. **SUITE HIJAU — jalankan seluruh suite, bukan hanya tes baru.**
   Rust: `cargo test` penuh. Kotlin: `:app:testDebugUnitTest` penuh.
   Satu tes lama yang merah = perbaikan ditolak, bukan "nanti saja".
4. **Catat RED + GREEN di laporan/LEDGER** (perintah + hasil, seperti
   REVISION-LOG.md putaran 1–2). Tanpa catatan RED, klaim "mengikuti
   TDD" **tidak dapat diverifikasi** (persis temuan BUG-LIST § Penilaian
   TDD untuk Task 2–4) — dan karena itu tidak diakui.

### 4b. Larangan mengklaim tes lolos tanpa bukti eksekusi

- **Dilarang menulis** "tes lolos", "sudah dites", "terverifikasi", atau
  "PASS" untuk tes yang belum pernah dieksekusi. Frasa yang benar:
  "**TERTULIS, BELUM DIEKSEKUSI** (blocker Gradle, I7)" atau
  "**BELUM TERVERIFIKASI**".
- **Bukti eksekusi = perintah + exit status + angka.** Minimal:
  perintah persis yang dijalankan, `exit 0`, dan jumlah passed/failed/
  ignored. "Saya sudah menjalankan" tanpa ketiganya = tidak ada bukti.
- **Dilarang menyembunyikan kegagalan** dengan menjalankan ulang sampai
  hijau tanpa mencatat kegagalan pertama. Kegagalan transien dicatat
  dengan penyebabnya (contoh baik: insiden Task 8 di LEDGER — 2 gagal
  lalu 5 hijau, dinilai transien karena mtime file saat edit).
- **Dilarang menandai tes `@Ignore`/`#[ignore]`** untuk menyembunyikan
  kegagalan. `#[ignore]` hanya untuk tes live (butuh jaringan/API),
  dan jumlahnya dicatat (§ 3b kriteria 3). Tes live yang gagal =
  diselidiki, bukan di-ignore.
- **Dilarang mengklaim cakupan dari membaca kode.** "Logika refresh
  sudah benar" setelah membaca `PlayerRepository.kt` bukan bukti;
  bukti adalah `play_refreshBilaUrlHampirKedaluwarsa` hijau di laporan
  XML.
- **Flaky = gagal.** Tes yang kadang merah tanpa perubahan kode
  (mis. `Thread.sleep` di M15 — sudah diperbaiki putaran 2) harus
  diperbaiki atau dihapus, bukan dibiarkan dan diulang sampai hijau.
- **Perubahan struktur UniFFI = rebuild + regenerate + tes ulang.**
  Bila field `SongStream`/model berubah, `.so` di-rebuild dan binding
  di-regenerate (perintah di `docs/RUST-BRIDGE-STATUS.md`), lalu
  langkah 1–3 di § 3a diulang penuh. Binding lama + model baru =
  celah P0-1 yang kembali terbuka.

### 4c. Tanggung jawab QA LEAD (agen ini)

- Dokumen ini adalah rencana, bukan hasil. QA LEAD tidak mengubah kode,
  tidak menjalankan Gradle, dan tidak mengklaim apa pun di luar § 0.
- Bila blocker Gradle teratasi, langkah pertama QA adalah menjalankan
  § 3a langkah 3–4 dan memperbarui § 0/§ 1 dengan hasil nyata — bukan
  mengasumsikan 74 tes akan hijau.
- Bila ada celah baru ditemukan saat eksekusi (mis. tes gagal karena
  asumsi fake salah), celah itu masuk § 2 sebagai P0/P1 baru dengan
  nomor berikutnya, bukan menimpa celah lama.
