# Verifikasi Putaran Revisi 2 — R2-VERIFICATION

- **Verifikator:** BUG FIXER A (agen #16), 2026-12-20 ~23:00–23:10 WIB
- **Repo/branch:** `~/workspace/musictoday-rebuild`, `plan/rebuild-2026-12-20`
  (branch tidak dipindah; tidak ada commit oleh verifikator)
- **Acuan:** `docs/analysis/REVISION-LOG.md` (§ Putaran 2), `docs/analysis/BUG-LIST.md`
- **Metode:** review diff/kode per item + tes Rust dieksekusi nyata.
  Tes Kotlin HANYA review kode — **tidak ada satu pun klaim Kotlin
  yang terverifikasi eksekusi** (blocker Gradle, sama seperti putaran 1).
- **File verifikator:** `core/tests/regression_r2.rs` (baru, 14 tes),
  dokumen ini (baru). Tidak ada file lain yang disentuh verifikator.
- **Catatan gangguan tim paralel:** selama verifikasi ini, tim 25+ agen
  masih aktif di working tree yang sama — `core/tests/search_cache.rs`
  (M7, ruling LEDGER baru 22:56 WIB) dan `core/tests/edge_cases.rs`
  muncul di `git status` setelah pemeriksaan dimulai. Keduanya BUKAN
  file putaran 2 dan TIDAK disentuh verifikator.

## Ringkasan

| Item | Status | Cara verifikasi |
|---|---|---|
| M5 — flag `success:false` di HTTP 200 | **SUDAH DIPERBAIKI** | Tes Rust dieksekusi (baru + lama hijau) |
| M6 — field kunci serde wajib | **SUDAH DIPERBAIKI, dengan catatan** | Tes Rust dieksekusi; celah string kosong tersisa, lihat catatan |
| M4 — transaksi `addHistory`/`addToPlaylist`/`enqueue` | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| M9 — delete playlist + cascade | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| M10 — N+1 `getPlaylists` | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| M11 — `fail()` + reset ukuran saat 200 | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| M12 — shutdown executor sleep timer | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| M14 — kolom `streamUrl` mati | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| M15 — `Thread.sleep(10)` di LibraryTest | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| #12 — permission `RECEIVE_BOOT_COMPLETED` | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| #15 — `onStop` hanya pause | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |
| #16 — retry network di `PlayerRepository.play` | **KODE ADA — BELUM TERVERIFIKASI** (Kotlin) | Review kode saja |

**Tidak ada satu pun item putaran 2 yang "belum dikerjakan sama sekali".**
Semua 12 item ada kodenya di working tree.

## M5 — SUDAH DIPERBAIKI (terverifikasi eksekusi)

Bukti kode:

- `core/src/api.rs:147-153` — `get_json`, jalur 2xx: body di-parse ke
  `Value` lalu `check_success(&value)?` SEBELUM dikembalikan. Berlaku
  untuk semua endpoint (termasuk `download`), dan 200 tidak pernah
  di-retry (return langsung).
- `core/src/models.rs:414-428` — `check_success()`: hanya
  `success == false` eksplisit yang ditolak (field hilang = OK),
  membawa `error` + `status` dari envelope; pesan default
  `"API returned success:false"` bila field `error` hilang.
- `core/src/models.rs:430-438` — `envelope()`: memanggil
  `check_success` lalu mengembalikan `missing key '<key>' in response`
  bila kunci hilang (bukan `"invalid type: null"`).
- `core/src/models.rs:441-490` — `parse_home`/`parse_search`/
  `parse_moods` memanggil `check_success`; `parse_song`/`parse_audio`/
  `parse_lyrics`/`parse_album`/`parse_artist`/`parse_playlist` lewat
  `envelope()`.
- `core/src/api.rs:175-196` — `get_cached_q`: body cache hanya ditulis
  SETELAH `get_json` lolos `check_success`, jadi body `success:false`
  tidak pernah masuk cache; jalur baca cache tidak perlu cek ulang.

Bukti eksekusi (tes baru verifikator, `core/tests/regression_r2.rs`,
14 tes — semuanya di luar cakupan `success_flag.rs` yang hanya
menguji home/search/song/audio):

- `lyrics_200_success_false_returns_api_error`,
  `album_artist_playlist_moods_200_success_false_returns_api_error`
  (4 endpoint, masing-masing tepat 1 request),
  `success_false_without_error_field_uses_default_message`,
  `success_false_status_is_carried_into_api_error` (status 429 terbawa),
  `parse_lyrics_album_artist_playlist_moods_reject_success_false`,
  `parse_home_without_success_field_parses_ok`,
  `parse_search_success_true_empty_parses_ok`.
- Tes lama putaran 2 tetap hijau: `core/tests/success_flag.rs` 4/4.

## M6 — SUDAH DIPERBAIKI, dengan catatan (terverifikasi eksekusi)

Bukti kode — `#[serde(default)]` dihapus dari field kunci
(`core/src/models.rs`):

- `MusicItem.id`/`title` (:43-44), `SongDetail.id`/`title` (:99-100),
  `AudioFormat.itag`/`url` (:115, :118), `SongStream.best` (:146),
  `AlbumDetail.id`/`title`/`url` (:198-199, :208),
  `Mood.name`/`browse_id`/`params` (struct `Mood`, field wajib).
- Sampel `docs/api-samples/*.json` diklaim sudah di-scan putaran 2
  (tidak diulang verifikator — klaim REVISION-LOG; suite parsing
  26 tes hijau, termasuk tes dari sampel, mendukung klaim ini).

Bukti eksekusi (tes baru verifikator di `regression_r2.rs`):

- `parse_audio_track_format_missing_url_is_an_error`,
  `parse_search_item_missing_title_is_an_error`,
  `parse_home_section_item_missing_id_is_an_error`,
  `parse_song_detail_missing_title_is_an_error`,
  `parse_album_missing_url_is_an_error`,
  `parse_moods_mood_missing_params_is_an_error`,
  `parse_playlist_track_missing_id_is_an_error`.
- Tes lama putaran 2 tetap hijau: 4 tes M6 di `api_parsing.rs`
  (bagian dari 26 parsing).

**Catatan / celah tersisa (bukan blocker klaim putaran 2, tapi perlu
diketahui koordinator):** perbaikan M6 hanya membuat field WAJIB
ADA — tidak ada validasi pasca-parse bahwa nilainya tidak kosong.
`AudioFormat` dengan `"url": ""` tetap lolos parsing (tidak ada
pemeriksaan `is_empty` di `core/src/models.rs` — grep mengembalikan
nihil di luar `select_audio_format`). BUG-LIST M6 menawarkan dua
opsi ("field wajib ATAU validasi pasca-parse tolak url kosong");
putaran 2 memilih opsi pertama. Jadi URL kosong secara harfiah masih
bisa sampai ke player; pertahanan yang tersisa adalah M2 di sisi
Kotlin (`require` URL tidak blank di `PlayerRepository`, putaran 1,
BELUM TERVERIFIKASI eksekusi). Bila koordinator mau menutup celah
ini di Rust, itu pekerjaan susulan, bukan kegagalan putaran 2.

## M4 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt:40`
  `addHistory`, `:64` `addToPlaylist`, `:105` `enqueue` — ketiganya
  dibungkus `db.withTransaction { ... }` (import
  `androidx.room.withTransaction` di :3). Pasangan baca-tulis
  (`getById`→upsert `playCount`, `getMaxPosition()+1`→insert) kini
  atomik di dalam transaksi. Sesuai definisi BUG-LIST M4.
- Tidak ada tes konkurensi baru untuk M4 (tes yang ada tidak menguji
  dua pemanggilan bersamaan) — celah verifikasi, bukan celah kode.
- Status eksekusi: **BELUM TERVERIFIKASI** (Gradle tidak bisa jalan).

## M9 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `LibraryRepository.kt:73-80` `deletePlaylist()` baru: dalam satu
  `withTransaction`, `deleteSongsForPlaylist(playlistId)` lalu
  `playlistDao().delete(playlistId)`.
- `MusicDao.kt:93-95` `PlaylistSongDao.deleteSongsForPlaylist`
  (`DELETE FROM playlist_songs WHERE playlistId = :playlistId`).
- Tes baru: `LibraryTest.kt:112`
  `deletePlaylist_menghapusLaguPlaylistJuga` (tertulis, belum dieksekusi).
- Status eksekusi: **BELUM TERVERIFIKASI**.

## M10 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `MusicDao.kt:102-108` `getAllSongsByPlaylist()`: satu query JOIN
  `playlist_songs × songs`, `ORDER BY ps.playlistId, ps.position ASC`,
  hasil `PlaylistSongPair` (:111-114, `playlistId` + `@Embedded song`).
- `LibraryRepository.kt:84-96` `getPlaylists()`: 2 query total
  (`getAll()` + `getAllSongsByPlaylist()`), dikelompokkan di memori
  via `groupBy`, urutan posisi terjaga oleh ORDER BY di DAO.
  N+1 terhapus dari kode. Satu catatan review: `groupBy` memakai
  urutan hasil query (bukan `sortedBy` eksplisit di memori) — benar
  selama ORDER BY DAO dipertahankan; rapuh bila query diubah tanpa
  sadar.
- Tes baru: `LibraryTest.kt:126`
  `getPlaylists_duaPlaylist_laguTidakTertukar` (tertulis, belum dieksekusi).
- Status eksekusi: **BELUM TERVERIFIKASI**.

## M11 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `DownloadWorker.kt:118-136`: saat respons 200 (server abaikan
  Range) dan `downloadedSize > 0`, baris DB langsung di-upsert ulang
  (`downloadedSize = 0L, fileSize = totalSize, progress = 0`) — tidak
  menunggu `reportProgress` berikutnya. Sesuai BUG-LIST M11 bagian 1.
- `DownloadWorker.kt:210-239` `fail()`: `fileSize = 0L` +
  `downloadedSize = 0L` bila file dihapus; DAN file TIDAK dihapus bila
  baris sudah COMPLETED dan `targetFile.length() == fileSize`
  (baris COMPLETED dibiarkan utuh). Sesuai BUG-LIST M11 bagian 2.
  Satu catatan review: pemeriksaan "lengkap" memakai `fileSize` dari
  baris DB sebagai kebenaran — bila `fileSize` itu sendiri salah
  (mis. totalSize dari header yang keliru), file rusak bisa dianggap
  lengkap; tidak ada checksum. Di luar cakupan M11.
- Tidak ada tes baru khusus M11 di `DownloadWorkerTest` (4 tes lama
  dari putaran 1 tidak menutup jalur ini) — celah verifikasi.
- Status eksekusi: **BELUM TERVERIFIKASI**.

## M12 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `PlayerRepository.kt:43-44` `RealSleepTimerScheduler.shutdown()` →
  `executor.shutdownNow()`; `:132-137` `PlayerRepository.close()` →
  batalkan handle + `sleepTimerScheduler.shutdown()`.
- `PlaybackService.kt:71-79` `onDestroy()`: `if
  (::repository.isInitialized) repository.close()`.
- Status eksekusi: **BELUM TERVERIFIKASI**.

## M14 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `SongEntity.kt:26` komentar: kolom `streamUrl`/`streamUrlExpiry`
  DIHAPUS. `grep -rn "streamUrl" app/src/main/java/` hanya
  mengembalikan komentar itu — tidak ada pembaca/penulis tersisa.
- `MusicDatabase.kt:22,25,49`: DB v1→v2 +
  `fallbackToDestructiveMigration()` (alasan di komentar: belum ada
  rilis, tidak ada DB produksi yang perlu diselamatkan — konsisten
  dengan REVISION-LOG).
- Status eksekusi: **BELUM TERVERIFIKASI** (termasuk migrasi Room —
  butuh tes instrumented/Gradle; `LibraryTest` memakai DB in-memory
  dan tidak menguji migrasi v1→v2).

## M15 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `grep Thread.sleep` di `LibraryTest.kt`: nihil (hanya komentar
  penjelas di :81-82). `addHistory(song, playedAt)` kini memakai
  playedAt eksplisit 1000L/2000L (`LibraryTest.kt:83-84, 91-92`),
  urutan DESC deterministik tanpa jeda jam sistem.
- Status eksekusi: **BELUM TERVERIFIKASI**.

## #12 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `AndroidManifest.xml:9-10`: tidak ada lagi elemen
  `<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />`;
  yang tersisa hanya komentar penjelas penghapusan. Permission lain
  (INTERNET, FOREGROUND_SERVICE, dsb.) utuh.
- Status eksekusi: **BELUM TERVERIFIKASI** (dampaknya di build
  AAPT/manifest merger — butuh Gradle).

## #15 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `PlaybackService.kt:147-156` `onStop`: `repository.stop()` +
  `stopService()` (bukan lagi hanya pause).
- `PlayerRepository.kt:122-130` `stop()`: `player.stop()` +
  `playing = false` + batalkan `sleepTimerHandle`, semua dalam
  `synchronized(lock)`.
- Status eksekusi: **BELUM TERVERIFIKASI**.

## #16 — KODE ADA — BELUM TERVERIFIKASI (Kotlin, review kode saja)

- `PlayerRepository.kt:99-114` `fetchAudio()`: try `getAudio()`,
  catch `IOException` → tidur `retryDelayMillis` (500 ms, 0 di tes)
  → satu percobaan ulang. Error non-IOException (API) tidak di-retry;
  refresh (panggilan kedua) tidak ikut di-retry — sesuai klaim
  REVISION-LOG dan komentar kode.
- `RustAudioSource.kt:47-54`: `BridgeException.Network` dipetakan ke
  `IOException` agar retry terpicu error jaringan nyata.
- Tes baru: `PlayerRepositoryTest.kt:206`
  `play_retrySekaliSaatNetworkError_laluSukses` dan `:228`
  `play_networkErrorDuaKali_melemparDanTidakMemutar` (dengan
  `FlakyAudioSource`, :28) — tertulis, belum dieksekusi.
- Status eksekusi: **BELUM TERVERIFIKASI**.

## Hasil tes Rust (perintah nyata, dieksekusi verifikator)

### Tes baru verifikator

- `cargo test --manifest-path core/Cargo.toml --test regression_r2`
  → **14 passed, 0 failed** (0,60 dtk).

### Suite penuh (dengan `--no-fail-fast`)

`cargo test --manifest-path core/Cargo.toml --no-fail-fast` →
**exit 101, 1 target gagal** (bukan dari putaran 2 — lihat bawah):

| Target | Hasil |
|---|---|
| lib (unittests) | 0 passed, 0 failed |
| api_parsing | **26 passed**, 0 failed |
| bridge | **7 passed**, 0 failed, 4 ignored |
| cache | **6 passed**, 0 failed |
| live_api | 0 passed, 2 ignored |
| live_filters | 0 passed, 4 ignored |
| local_fallback | **5 passed**, 0 failed, 4 ignored |
| regression_r2 (baru, verifikator) | **14 passed**, 0 failed |
| retry | **4 passed**, 0 failed |
| search_cache | **3 passed, 2 FAILED**, 1 ignored |
| success_flag | **4 passed**, 0 failed |

Total non-ignored: **69 passed, 2 failed** (semua kegagalan di
`search_cache`, di luar putaran 2).

### Tentang `search_cache` (BUKAN regresi putaran 2)

- File `core/tests/search_cache.rs` ditulis tim paralel (M7) SETELAH
  putaran 2 selesai, berdasarkan ruling LEDGER baru 2026-12-20
  22:56 WIB: "`search()` DI-CACHE dengan TTL 300 detik".
- Header file itu sendiri menyatakan status RED yang disengaja:
  "`search()` di `core/src/api.rs` masih memakai `get_json`
  langsung (tanpa cache), jadi tes (a) GAGAL terhadap kode saat ini."
- Verifikator mengonfirmasi: `core/src/api.rs:223-240` `search()`
  masih memanggil `get_json` langsung. Dua tes yang gagal:
  `same_query_and_filter_is_cached_within_ttl` dan
  `same_query_and_filter_with_filter_is_cached` (keduanya: 2 request
  jaringan, diharapkan 1).
- M7 memang DILEWATI putaran 2 secara eksplisit (menunggu ruling
  LEDGER). Ruling kini ada; implementasi M7 adalah pekerjaan pemilik
  M7, bukan temuan verifikasi putaran 2. Catatan REVISION-LOG lama
  ("`cargo test` gagal kompilasi karena `local_fallback.rs`") sudah
  kedaluwarsa — `local_fallback` kini kompil dan hijau (5 passed);
  kegagalan suite penuh kini berasal dari `search_cache` (M7 RED).

### Tes Kotlin

- **0 dieksekusi.** Blocker Gradle tidak berubah (tidak ada `gradlew`
  di repo; perintah Gradle tidak dijalankan verifikator sesuai aturan
  tim). Total tes Kotlin tertulis kini (klaim REVISION-LOG, dihitung
  ulang verifikator dari nama fungsi tes): PlayerRepositoryTest 10,
  LibraryTest 10, ViewModel 50, DownloadWorkerTest 4.

## Yang tidak diperiksa (di luar paket kerja ini)

- M7 (search tanpa cache) — dilewati putaran 2, kini ada ruling baru;
  bukan bagian verifikasi ini kecuali sebagai penjelasan `search_cache`.
- I7 (blocker Gradle) — bukan kode.
- Rebuild `.so` / regenerate binding UniFFI — putaran 2 tidak mengubah
  field UniFFI (hanya `#[serde(default)]` yang dihapus; field tetap
  sama), jadi tidak ada yang perlu di-rebuild dari sisi ini.
- Tes live API (`--ignored`) tidak dijalankan verifikator.
