# Log Revisi — Rebuild MusicToday

- **Putaran 1:** 2026-12-20 ~22:43–23:00 WIB, agen REVISI.
- **Gate:** TERBUKA — Task 3/4/5 ter-commit, `BUG-LIST.md` dan
  `RATING-ANALYSIS.md` ada. Yang sudah diperbaiki koordinator TIDAK
  dikerjakan ulang: C1, C2, C3, I1/I2, I4, I9, I10, M13, I3.
- **Aturan putaran ini:** tidak commit, tidak edit `LEDGER.md`, tidak
  sentuh keystore/password/token. Tiap perbaikan Rust mengikuti TDD
  (tes gagal dulu → perbaikan minimal → suite hijau).
- **Status verifikasi Kotlin:** SEMUA perubahan Kotlin di putaran ini
  BELUM TERVERIFIKASI — tes Kotlin tidak bisa dieksekusi di VM ini
  (Gradle memicu approval yang timeout; blocker yang sama seperti
  Task 3/4/5, lihat LEDGER.md). Jangan klaim lolos sebelum
  `./gradlew :app:testDebugUnitTest` berhasil dijalankan.

## Putaran R1 — I5: retry/backoff 429/5xx (Rust, TERVERIFIKASI)

- **RED:** `cargo test --test retry` gagal kompilasi, 2 error
  (`with_retry_policy` dan `Error::RateLimited` belum ada).
- **Perbaikan:**
  - `core/src/models.rs`: varian baru `Error::RateLimited {
    retry_after_secs: Option<u64> }` + Display.
  - `core/src/api.rs`: policy retry di `YtapiClient` (default 3x,
    base 500 ms, backoff eksponensial, satu jeda max 5 detik;
    `Retry-After` dihormati tapi di-cap 5 detik); `get_json`
    me-retry 429/5xx saja, tidak pernah 4xx; setelah retry habis,
    429 → `Error::RateLimited`, 5xx → `Error::Api`/`Http` seperti dulu.
    `with_retry_policy(max, base_ms)` untuk tes (base kecil).
  - `core/src/bridge.rs`: `BridgeError::RateLimited(Option<u64>)`
    agar Kotlin bisa membedakan rate-limit dari error lain.
- **Tes baru:** `core/tests/retry.rs` — server lokal TcpListener,
  loopback saja: 429-dua-kali-lalu-sukses, 429-habis (error
  RateLimited + `Retry-After: 0` terbawa), 400-tidak-di-retry
  (1 percobaan), 500-lalu-sukses.
- **GREEN:** `cargo test --test retry` → 4 passed, 0 failed.

## Putaran R2 — M1: stempel waktu fetch + operator batas (Rust, TERVERIFIKASI)

- **RED:** `cargo test --test api_parsing` gagal kompilasi, 6 error
  (`fetched_at_unix` dan `remaining_secs` belum ada).
- **Perbaikan:**
  - `core/src/models.rs`: `SongStream.fetched_at_unix: u64`
    (`#[serde(default)]`, 0 = tidak diketahui); `remaining_secs()`
    = `expires_in_seconds - elapsed` sejak fetch (0 bila sudah
    lewat); `is_expired_soon` kini memakai `remaining_secs()` dan
    operator `<` (dulu `<=`) agar sama dengan Kotlin `< 60`.
  - `core/src/api.rs`: `audio()` mengisi `fetched_at_unix` dengan
    waktu saat ini. `parse_audio` (JSON murni) tetap 0 → berperilaku
    seperti dulu (dianggap baru di-fetch).
  - Dampak jembatan: `SongStream` (record UniFFI) bertambah satu
    field + `BridgeError` bertambah varian `RateLimited` (dari R1),
    jadi `.so` di-rebuild dan binding di-regenerate (perintah di
    `docs/RUST-BRIDGE-STATUS.md`): `cargo ndk -t arm64-v8a -t
    armeabi-v7a -o jniLibs build --release` (arm64 5.624.840 B,
    armv7 3.877.396 B), lalu bindgen → `musictoday_core.kt`
    3.307 baris. Terverifikasi di file hasil generate:
    `fetchedAtUnix` ada di record `SongStream`, `RateLimited` ada
    di `BridgeException`.
  - `app/.../rust/RustAudioSource.kt`: `expiresInSeconds` yang
    diteruskan ke `StreamInfo` kini sisa umur sebenarnya
    (`expiresInSeconds - elapsed` sejak `fetchedAtUnix`).
    [BELUM TERVERIFIKASI — Kotlin, lihat catatan di atas.]
- **Tes baru:** 3 tes di `core/tests/api_parsing.rs` — stream tanpa
  stempel dianggap segar; stream menua dari waktu fetch (sisa 30
  detik → expiring soon; lewat total → 0); batas 60 detik memakai
  `<` (tepat 60 = belum expiring soon, 59 = ya).
- **GREEN:** bagian dari suite penuh di bawah (18 parsing).

## Putaran R3 — M8: batas ukuran + eviction FileCache (Rust, TERVERIFIKASI)

- **RED:** `cargo test --test cache` gagal kompilasi, 5 error
  (`with_limit` dan `put` yang mengembalikan `Result` belum ada).
- **Perbaikan:**
  - `core/src/cache.rs`: `DEFAULT_MAX_BYTES` 10 MB; `FileCache::new`
    memakai batas itu; `FileCache::with_limit(dir, max_bytes)` untuk
    tes; `put()` kini mengembalikan `io::Result<()>` (tidak lagi
    menelan error tulis) dan memanggil eviction: hapus entri
    `*.json` tertua (mtime) sampai total ≤ batas; entri yang baru
    ditulis tidak pernah di-evict.
  - `core/src/api.rs`: pemanggil cache memakai `let _ =` (cache
    tetap best-effort — gagal tulis tidak menggagalkan panggilan API).
- **Tes baru:** 2 tes di `core/tests/cache.rs` — eviction menghapus
  entri tertua saat 3×40 byte > batas 100 byte (2 terbaru bertahan);
  batas default mempertahankan entri-entri kecil. Catatan: satu
  kegagalan di tengah jalan karena tes saya sendiri salah hitung
  panjang body (42, bukan 40) — diperbaiki di tes, bukan di kode.
- **GREEN:** `cargo test --test cache` → 6 passed, 0 failed.

## Kotlin — M2, M3, I6, I8 (ditulis, BELUM TERVERIFIKASI)

- **M2 (`PlayerRepository.play`):** bila refresh kedua juga
  `expiresInSeconds < 60`, lempar `IllegalStateException` yang
  jelas — URL basi tidak dimainkan. URL kosong/blank ditolak
  (`require`) sebelum `setMediaUrl`.
- **M3 (`PlayerRepository`):** `playing` dan `sleepTimerHandle`
  hanya dibaca/ditulis di dalam `synchronized(lock)`; pemanggilan
  jaringan `getAudio()` sengaja di luar lock agar thread lain
  tidak terblokir selama request. `@Volatile` dihapus (diganti
  lock tunggal).
- **Tes baru (`PlayerRepositoryTest`, +2 = 8 tes):**
  `play_refreshKeduaJugaBasi_melemparDanTidakMemutar`,
  `play_urlKosong_melemparSebelumSetMediaUrl`.
- **I6 (`RustDownloadUrlProvider`, file baru):** implementasi
  `DownloadUrlProvider` lewat jembatan UniFFI `download(id)`;
  memakai `proxyUrl` (resumable, Range → 206) bila ada, fallback
  `downloadUrl`; `selectedFormat` Opus 71 kbps hanya label (respons
  tidak membawa URL per format — caveat I6 di LEDGER.md).
  `MusicTodayApp.downloadUrlProvider` kini memakai provider ini
  (sebelumnya stub yang melempar).
- **I8 (`DownloadWorkerTest`, file baru, 4 tes):** Robolectric +
  `TestListenableWorkerBuilder` + Room in-memory + interceptor
  OkHttp sebagai server fake: unduh sampai selesai (COMPLETED +
  badge terunduh), resume dari file parsial (Range `bytes=2-` →
  206), server abaikan Range (200 → mulai dari nol, file akhir
  tetap utuh), HTTP 404 → failure + file dihapus + status FAILED.
  Perubahan pendukung: `DownloadWorker.Factory` menerima
  `httpClient` opsional (default `DEFAULT_CLIENT`) agar tes bisa
  injeksi client fake; dep tes baru
  `androidx.work:work-testing:2.10.0` di `app/build.gradle.kts`.

## Hasil tes akhir putaran 1 (Rust, perintah nyata)

- `cargo test --manifest-path core/Cargo.toml` → **35 passed,
  0 failed**: 18 parsing + 7 bridge (4 ignored) + 6 cache +
  4 retry; 2 live_api ignored.
- `cargo test --manifest-path core/Cargo.toml -- --ignored` (live,
  API asli) → **6 passed, 0 failed**: 4 bridge live + 2 live_api
  (home/search/audio/lyrics/error + album/artist/playlist/download).
  Perubahan retry tidak merusak panggilan live.
- `cargo build` setelah `touch core/src/lib.rs` → **0 warning**.
- Tes Kotlin: 0 dieksekusi (blocker Gradle, di luar kendali putaran
  ini). Total tes Kotlin tertulis kini: PlayerRepositoryTest 8,
  LibraryTest 8, ViewModel 50, DownloadWorkerTest 4.

## Sisa untuk putaran 2 (dari BUG-LIST.md & REVISION-CANDIDATES.md)

- Belum ditangani: I7 (blocker Gradle — bukan kode; butuh approval
  user), M4 (transaksi `addToPlaylist`/`enqueue`/`addHistory`),
  M5 (`get_json` tidak memeriksa flag `success`), M6 (default
  serde longgar — `AudioFormat.url` kosong lolos; sebagian sudah
  ditutup M2 di sisi Kotlin), M7 (search tanpa cache — butuh ruling
  LEDGER), M9 (delete playlist tanpa cascade), M10 (N+1
  `getPlaylists`), M11 (`fail()` tidak reset `fileSize` + hapus
  file lengkap), M12 (executor sleep timer tanpa shutdown),
  M14 (kolom `streamUrl` mati), M15 (`Thread.sleep(10)` di
  LibraryTest), REVISION #12 (permission `RECEIVE_BOOT_COMPLETED`
  tak terpakai), #15 (`onStop` hanya pause), #16 (retry network
  di `PlayerRepository.play`).
- Catatan: REVISION-CANDIDATES #2 (pakai `envelope()` di `api.rs`)
  tumpang tindih dengan M5 — kerjakan bersamaan di putaran 2.

## Putaran 2 — M4, M5, M6, M9, M10, M11, M12, M14, M15, #12, #15, #16

- **Putaran 2:** 2026-12-20 ~22:52–23:05 WIB, agen REVISI.
- **Aturan putaran ini:** sama seperti putaran 1 — tidak commit, tidak
  edit `LEDGER.md`, tidak sentuh keystore/password/token. Tiap perbaikan
  Rust mengikuti TDD (tes gagal dulu → perbaikan minimal → suite hijau).
  Semua perubahan Kotlin BELUM TERVERIFIKASI (blocker Gradle yang sama).
- **M7 DILEWATI (sesuai instruksi):** `search()` tanpa cache butuh
  ruling LEDGER — bukan diputuskan agen revisi. M7 tetap menunggu ruling.

### R4 — M5: flag `success:false` di HTTP 200 + #2 `envelope()` (Rust, TERVERIFIKASI)

- **RED:** `cargo test --test success_flag` 0 passed / 4 failed
  (200 + `success:false` lolos sebagai sukses kosong; kunci hilang jadi
  "invalid type: null"); `cargo test --test api_parsing` 5 gagal baru.
- **Perbaikan:**
  - `core/src/models.rs`: helper baru `check_success()` — hanya
    `success == false` eksplisit yang ditolak (field hilang = OK),
    membawa pesan `error` + `status` dari envelope; dipakai
    `parse_home`/`parse_search`/`parse_moods`/`envelope`.
  - `core/src/api.rs`: `get_json` memeriksa `check_success` pada
    setiap 200 sebelum mengembalikan Value (jalur live tertutup untuk
    semua endpoint, termasuk `download`); `song`/`audio`/`lyrics`/
    `album`/`artist`/`playlist` kini memakai `parse_song`/
    `parse_audio`/… (envelope) — tidak ada lagi
    `unwrap_or(Value::Null)`, kunci hilang dilaporkan dengan nama.
- **Tes baru:** `core/tests/success_flag.rs` (server lokal, 4 tes:
  home/search 200+success:false → `Error::Api("boom")` + tepat 1
  request; song/audio tanpa key → error menyebut
  "missing key 'song'/'track'") + 5 tes di `api_parsing.rs`
  (tolak success:false di parse_home/search/song; nama kunci hilang).
- **GREEN:** bagian dari suite penuh di bawah.

### R5 — M6: field kunci serde wajib (Rust, TERVERIFIKASI)

- **RED:** 5 tes baru di `api_parsing.rs` gagal (respons kosong lolos).
- **Perbaikan (`core/src/models.rs`):** hapus `#[serde(default)]` dari
  `MusicItem.id`/`title`, `SongDetail.id`/`title`,
  `AudioFormat.itag`/`url`, `SongStream.best`. Verifikasi sampel:
  semua item di `docs/api-samples/*.json` punya id+title (di-scan
  sebelum mengubah) — tidak ada sampel yang rusak.
- **Tes baru:** 4 tes di `api_parsing.rs` — item tanpa id/title,
  format tanpa url/itag, track tanpa `best`, song tanpa id/title →
  semuanya error.
- **GREEN:** bagian dari suite penuh di bawah.

### Kotlin — M4, M9, M10, M11, M12, M14, M15, #12, #15, #16 (ditulis, BELUM TERVERIFIKASI)

- **M4 (`LibraryRepository`):** `addHistory`/`addToPlaylist`/`enqueue`
  dibungkus `db.withTransaction` (room-ktx sudah ada) — baca-tulis
  tidak bisa lagi balapan posisi/`playCount`.
- **M9 (`LibraryRepository.deletePlaylist` baru + `PlaylistSongDao.
  deleteSongsForPlaylist`):** hapus lagu playlist + hapus playlist
  dalam satu transaksi — tidak ada lagi baris `playlist_songs` yatim.
- **M10 (`PlaylistSongDao.getAllSongsByPlaylist` + `PlaylistSongPair`):**
  `getPlaylists()` kini 2 query total (semua playlist + satu JOIN
  semua lagu semua playlist, ORDER BY posisi), dikelompokkan di memori
  — bukan lagi N+1.
- **M11 (`DownloadWorker`):** (1) setelah server abaikan Range (200),
  baris DB langsung di-upsert ulang (`downloadedSize=0`,
  `fileSize=totalSize`) — tidak menunggu `reportProgress` berikutnya;
  (2) `fail()` me-reset `fileSize=0` bila file dihapus, DAN tidak
  menghapus unduhan yang sudah COMPLETED dan terverifikasi
  (panjang file == `fileSize`) — re-download yang gagal HTTP tidak
  boleh menghancurkan file bagus.
- **M12 (`SleepTimerScheduler.shutdown()` + `PlayerRepository.close()`):**
  executor sleep timer kini bisa dimatikan; `PlaybackService.onDestroy`
  memanggil `repository.close()`.
- **M14 (`SongEntity`):** kolom mati `streamUrl`/`streamUrlExpiry`
  dihapus (tidak pernah dibaca/ditulis siapa pun); DB naik v1→v2 +
  `fallbackToDestructiveMigration()` (belum ada rilis — tidak ada DB
  produksi yang perlu diselamatkan).
- **M15 (`LibraryTest`):** `Thread.sleep(10)` dihapus;
  `addHistory(song, playedAt)` — tes memakai playedAt eksplisit
  (1000L/2000L) sehingga urutan DESC deterministik.
- **#12 (manifest):** permission `RECEIVE_BOOT_COMPLETED` dihapus —
  tidak ada BootReceiver di kode (di-grep sebelum menghapus).
- **#15 (`PlayerRepository.stop()` + `PlaybackService.onStop`):**
  onStop kini benar-benar stop (player.stop + batalkan sleep timer +
  `stopSelf()`), bukan hanya pause.
- **#16 (retry network di `PlayerRepository.play`):** `fetchAudio()`
  me-retry SEKALI hanya untuk `IOException` (jeda 500 ms, 0 di tes);
  error API tidak di-retry (Rust sudah me-retry 429/5xx); refresh
  tidak ikut di-retry (sudah percobaan kedua). `RustAudioSource`
  memetakan `BridgeException.Network` → `IOException` agar retry ini
  terpicu oleh error jaringan nyata.
- **Tes baru (BELUM TERVERIFIKASI):** `LibraryTest` +2
  (`deletePlaylist_menghapusLaguPlaylistJuga`,
  `getPlaylists_duaPlaylist_laguTidakTertukar` → total 10 tes);
  `PlayerRepositoryTest` +2 (`FlakyAudioSource`:
  `play_retrySekaliSaatNetworkError_laluSukses`,
  `play_networkErrorDuaKali_melemparDanTidakMemutar` → total 10 tes).
  Total tes Kotlin tertulis kini: PlayerRepositoryTest 10,
  LibraryTest 10, ViewModel 50, DownloadWorkerTest 4.

### Hasil tes akhir putaran 2 (Rust, perintah nyata)

- Baseline sebelum putaran: **35 passed, 0 failed**.
- `cargo test --manifest-path core/Cargo.toml --test api_parsing
  --test success_flag --test retry --test cache --test bridge` →
  **47 passed, 0 failed**: 26 parsing + 7 bridge (4 ignored) +
  6 cache + 4 retry + 4 success_flag (baru).
- `cargo test --manifest-path core/Cargo.toml --test live_api
  --test bridge -- --ignored` (live, API asli) → **6 passed,
  0 failed** (4 bridge live + 2 live_api).
- `cargo build` setelah `touch core/src/lib.rs` → **0 warning**.
- **Catatan gangguan tim paralel:** `cargo test` TANPA `--test`
  saat ini gagal kompilasi — BUKAN karena putaran ini, melainkan
  `core/tests/local_fallback.rs` (Task 8, tim 25+ agent paralel)
  yang ditambahkan di tengah putaran ini dan belum lengkap
  (`musictoday_core::local` + `YtapiClient::with_fallback` belum ada).
  File itu TIDAK disentuh putaran ini. Semua target tes putaran 2
  diverifikasi satu per satu dengan `--test` eksplisit (angka di atas).
- Tes Kotlin: 0 dieksekusi (blocker Gradle, di luar kendali putaran
  ini).

## Sisa setelah putaran 2

- M7 (search tanpa cache — MENUNGGU RULING LEDGER, dilewati putaran 2).
- I7 (blocker Gradle — bukan kode; butuh approval user).
- `core/tests/local_fallback.rs` (Task 8, tim paralel) belum kompilasi
  — pemilik Task 8 yang menyelesaikan; setelah itu `cargo test` penuh
  bisa jalan lagi tanpa `--test`.
- Dari BUG-LIST/REVISION-CANDIDATES: semua item putaran 1+2 selesai
  kecuali M7 dan I7. Sisa pekerjaan adalah verifikasi Kotlin
  (`./gradlew :app:testDebugUnitTest`) begitu blocker Gradle teratasi,
  dan rebuild `.so` + regenerate binding UniFFI bila struktur
  `SongStream`/model berubah di tangan tim lain (putaran ini tidak
  mengubah field UniFFI — hanya `#[serde(default)]` yang dihapus,
  field tetap sama).
