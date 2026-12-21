# Tes + Regresi — Pass Optimasi APK + Sapu Bug

- **Tanggal:** 2026-12-21
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD saat kerja:** `0d622ae` (commit baru dari worker lain masuk selama
  pass ini; lihat "Catatan gelombang" di bawah)
- **Peran:** worker tes + regresi (satu gelombang datar, 8 worker)

Tugas: tambah tes untuk perilaku yang berubah/dipertahankan dalam pass
ini dan kunci regresi. Hanya file BARU yang dibuat — tidak ada file tes
atau file produksi yang sudah ada yang diubah.

## 1. Tes Rust (baru, 14 tes — semuanya LOLOS)

### `core/tests/domain_switch_loopback.rs` — 4 tes

Mengunci wiring base URL di level loopback (pola `retry.rs`). Tes
konstanta `BASE_URL` + tes live `#[ignore]` atas domain baru sudah
dikunci worker lain di `core/tests/api_domain_switch.rs` — sengaja
TIDAK diduplikasi di sini.

| Tes | Yang dikunci |
|---|---|
| `home_uses_configured_base_url_path` | `home()` request ke `/api/music/home` pada base yang dikonfigurasi |
| `search_sends_query_to_configured_base` | `search()` ke `/api/music/search?q=...` pada base yang dikonfigurasi |
| `audio_uses_configured_base_url_path` | `audio()` ke `/api/music/audio?id=...` pada base yang dikonfigurasi |
| `trailing_slash_base_does_not_double_slash` | base ber-`/` akhir tidak jadi `//api/...` (`with_base` memangkas `/`) |

### `core/tests/audio_snapyt_client.rs` — 5 tes

Regresi client-level bentuk audio SnapYT. `audio_snapyt.rs` sudah
mengunci PARSING (`parse_audio`); file ini mengunci satu tingkat di
atasnya (`YtapiClient::audio()` ujung-ke-ujung lewat loopback).

| Tes | Yang dikunci |
|---|---|
| `client_audio_returns_snapyt_shape_with_fetch_stamp` | itag `None`, `audio/mp3`, bitrate 320.000, URL `snapyt.app` https, `expiresInSeconds` 3600, `expiresAt` ada, `fetched_at_unix` (M1) distempel waktu fetch, `remaining_secs()` ~3600, tidak `is_expired_soon(60)` |
| `client_audio_legacy_opus_shape_still_works` | bentuk lama tetap jalan: itag `Some(251)`, `audio/webm`, expiry 21540 |
| `client_audio_empty_best_url_rejected` | M6 di jalur client: `best.url` kosong tetap error |
| `client_audio_http_best_url_rejected` | S-05 di jalur client: `best.url` http ditolak |
| `snapyt_fixture_envelope_shape_locked` | amplop SnapYT: `track.audio` 1 entri identik `best`, `serverAbrStreamingUrl` null, key `formats` hilang |

### `core/tests/fallback_domain.rs` — 5 tes

Regresi fallback (ytapi → Lokal) setelah pindah domain — perilaku
Task 8 tidak boleh berubah karena ganti domain. Versi offline
(loopback) dari tes live `#[ignore]` di `local_fallback.rs`.

| Tes | Yang dikunci |
|---|---|
| `fallback_home_on_500_uses_local` | primer 500 → home pulang dari Lokal, `fallback_active` true |
| `fallback_search_and_audio_on_500_use_local` | primer 500 → search + audio pulang dari Lokal |
| `no_fallback_on_400` | 400 TIDAK fallback: `Error::Api` primer dipertahankan, Lokal 0 kali dipanggil, flag tetap false |
| `no_fallback_on_429` | 429 TIDAK fallback: `Error::RateLimited`, Lokal 0 kali dipanggil |
| `both_dead_returns_combined_error` | primer 500 + Lokal mati → error menyebut "ytapi" dan "Lokal", bukan panic |

Aturan reset flag F5 sudah dikunci `fallback_flag.rs` — tidak
diduplikasi.

## 2. Tes Kotlin (baru, 15 `@Test` — DITULIS SAJA, 0 dieksekusi)

Gradle rusak di VM ini (socket Java→Java loopback mati) dan aturan
keras pass ini melarang menjalankannya. **Tidak ada klaim tes Kotlin
lolos.** Ground truth adalah log CI
(`./gradlew :app:testDebugUnitTest`). Tidak ada `kotlinc` di VM ini,
jadi cek sintaks pun tidak bisa dilakukan lokal — tes ditulis dengan
membaca signature sumber dari disk dan meniru pola fake file tes yang
sudah ada.

### `app/src/test/java/com/musictoday/player/ResolveStreamForSessionTest.kt` — 10 `@Test`

Seam Media3 FR3-01 (`PlayerRepository.resolveStreamForSession`,
ditulis ulang di `e572954`) sebelumnya punya **0 tes** — celah
terbesar dari fix pass Kotlin. Mengunci kontrak KDoc
`PlayerRepository.kt:320-335` dengan fake `AudioSource`/`Player`/
`SleepTimerScheduler` (pola `PlayerRepositoryTest`):

| Tes | Yang dikunci |
|---|---|
| `..._mengembalikanStreamTanpaMenyentuhPlayer` | kembalikan `StreamInfo`, player 0 panggilan (sesi yang memutar) |
| `..._menandaiPlayingDanCurrentSongId` | `isPlaying` true, `currentSongId` terisi |
| `..._menyinkronkanPosisiAntrean` | lagu di antrean → `peekNextId`/`peekPreviousId` mengikuti posisi baru |
| `..._memanggilOnPlaybackStarted` | callback dipanggil 1x di jalur sukses |
| `..._streamHampirKedaluwarsa_refreshSekali` | M2: stream 30 dtk di-refresh sekali, `getAudio` 2x |
| `..._refreshJugaBasi_melemparDanTidakMenandaiPlaying` | refresh juga basi → throw, `playing` false, player/callback tak tersentuh |
| `..._urlKosong_melemparDanTidakMenandaiPlaying` | URL blank → `IllegalArgumentException`, `playing` false |
| `..._audioGagal_melemparDanPlaybackErrorTetapNull` | `getAudio` gagal → throw (retry #16 1x), `playbackError` tetap null — yang mengisinya pemanggil (`PlaybackService`), bukan seam ini |
| `..._laguDiLuarAntrean_posisiAntreanTidakBerubah` | lagu di luar antrean tidak menggeser `orderPos` (perilaku saat ini, sama seperti `playInternal`) |
| `..._networkError_retrySekaliLaluSukses` | `IOException` sekali → retry → sukses |

Stream uji memakai `itag = 0` (= itag null SnapYT yang dipetakan
`RustAudioSource` ke 0), jadi jalur "tanpa itag" ikut terkunci di
level repository.

### `app/src/test/java/com/musictoday/data/LrcHourLikeTimestampTest.kt` — 5 `@Test`

Mengunci perilaku `parseLrc` (`MusicRepository.kt`) yang dicatat
`FIX-PASS-KOTLIN.md` §3a butir 3–4 (keputusan produk "kunci perilaku
saat ini dengan tes, atau ubah regex"):

| Tes | Yang dikunci |
|---|---|
| `tigaKomponenJamSemu_dibacaSebagaiMenitDetikFraksi` | `[01:02:03]` → 62_030 ms (1 mnt + 2 dtk + 3 centidetik), BUKAN 1 jam |
| `tigaKomponenJamSemuDenganFraksiTitik_dilewati` | `[01:02:03.456]` → baris dilewati (seperti format jam 4 komponen) |
| `jamSemuMultiTag_denganTagNormal_diurutkan` | `[01:02:03][00:05.00]` → [5_000, 62_030] |
| `jamSemuNol_dibacaNol` | `[00:00:00]` → 0 ms |
| `angkaRaksasa_barisDilewatiLirikLainTetapJalan` | angka meluap → baris dilewati, lirik lain tetap jalan (lihat "Catatan gelombang") |

Tidak menduplikasi `ParseLrcTest` (`colonAsFractionSeparator`,
`minutesAreNotCappedAt59`, `hourFormatLineIsSkipped`,
`secondsSixtyOrMoreAreSkipped`).

## 3. Hasil verifikasi

- `cargo test --manifest-path core/Cargo.toml` (penuh): **136 passed,
  0 failed, 20 ignored**. Baseline sebelum pass ini 121 passed /
  18 ignored; selisih = 14 tes baru saya + 1 tes + 2 live-ignore dari
  `api_domain_switch.rs` (worker lain).
- `cargo clippy --manifest-path core/Cargo.toml --all-targets`:
  **0 warning**.
- `cargo fmt --manifest-path core/Cargo.toml --check`: **bersih**
  (2 diff fmt di file saya diperbaiki dengan `rustfmt` pada 3 file
  baru saja — tidak menyentuh file lain).
- Tes Kotlin: **15 `@Test` ditulis, 0 dieksekusi** (Gradle rusak di
  VM ini; larangan keras pass ini). Butuh `./gradlew
  :app:testDebugUnitTest` di CI / mesin lain.

### Insiden: tes `cache.rs` flaky (bukan file saya)

Pada run penuh pertama, `eviction_removes_oldest_when_over_limit`
(`core/tests/cache.rs:56`) GAGAL sekali, lalu LOLOS saat dijalankan
sendiri dan pada dua run penuh berikutnya. `core/src/cache.rs` tidak
diubah siapa pun (tidak ada di `git status`); tes itu sensitif beban
paralel. Tidak diperbaiki — dicatat di sini untuk koordinator:
bila gagal lagi di CI, itu flake yang sudah ada, bukan regresi pass
ini.

## 4. Catatan gelombang (perubahan worker lain selama saya bekerja)

- **Switch domain sudah mendarat** saat saya bekerja: `core/src/api.rs`
  `BASE_URL` → `https://yt.apime.cyou` (worker lain, uncommitted lalu
  ter-commit di tengah pass) + `core/tests/api_domain_switch.rs`
  (konstanta + 2 live test). File itu milik worker lain — tidak
  disentuh, tidak diduplikasi; file loopback saya melengkapi sisinya
  yang belum teruji (wiring path + trailing slash).
- **`parseLrc` diubah worker BUG-SWEEP-B1 di tengah jalan**
  (`MusicRepository.kt`, working tree saat laporan ini ditulis):
  angka raksasa tidak lagi melempar `NumberFormatException` —
  `toLongOrNull`/`toIntOrNull` + `break` (baris dilewati, REVIEW-TEST-LRC
  B2). Draf pertama tes saya mengunci perilaku lama (throw); sudah
  disesuaikan dengan yang ada di disk — tes ke-5 di atas kini mengunci
  perilaku BARU (baris dilewati + lirik lain tetap jalan). Bila
  perubahan itu di-revert, tes ke-5 akan merah dan harus ikut diubah.
- `PlayerRepository.kt` / `AudioSource.kt` tidak berubah selama pass
  ini (0 diff) — `ResolveStreamForSessionTest` konsisten dengan disk.
- File lain yang sedang diubah worker lain saat laporan ini ditulis
  (`DownloadWorker.kt`, `RustDownloadUrlProvider.kt`, `NavGraph.kt`,
  `AlbumScreen.kt`, `PlaylistScreen.kt`, `core/src/local.rs`,
  `docs/GRADLE-GATE-LOG.md`) tidak disentuh file ini.

## 5. File yang dibuat (hanya ini yang di-commit)

- `core/tests/domain_switch_loopback.rs` (4 tes Rust)
- `core/tests/audio_snapyt_client.rs` (5 tes Rust)
- `core/tests/fallback_domain.rs` (5 tes Rust)
- `app/src/test/java/com/musictoday/player/ResolveStreamForSessionTest.kt` (10 `@Test`)
- `app/src/test/java/com/musictoday/data/LrcHourLikeTimestampTest.kt` (5 `@Test`)
- `docs/analysis/TEST-REGRESSION.md` (file ini)

Tidak ada file yang sudah ada yang diubah. TDD: tes-tes ini mengunci
perilaku yang sudah ada di HEAD — hijau pada run pertama, tanpa
perubahan produksi dari worker ini (tidak ada fase RED yang bermakna
kecuali draf tes LRC angka-raksasa yang sempat merah terhadap
perubahan `parseLrc` worker lain, lalu disesuaikan).
