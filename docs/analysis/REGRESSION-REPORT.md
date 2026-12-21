# REGRESSION REPORT — MusicToday Rebuild (Rust core)

- **Agen:** #26 Regression Tester
- **Tanggal:** 2026-12-20 (WIB; waktu UTC dicatat per pengukuran)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD (tidak berubah sepanjang tugas):** `ed5bd80778c05d253e8ec90b64a1136f71b653d2`
  (`ed5bd80 Task 6 prep: scripts/measure-apk.sh …`)
- **Cakupan:** Rust core saja (`cargo test --manifest-path core/Cargo.toml`,
  `-- --ignored`, `./scripts/probe-api.sh`). Tes Kotlin/Gradle TIDAK dijalankan
  (blocker approval Gradle, sesuai aturan tim). Tidak ada commit, tidak ada
  edit kode, tidak ada instalasi APK.
- **PATH:** `~/.cargo/bin` ditambahkan ke `PATH` untuk semua perintah cargo.

## Ringkasan eksekutif

- **Default run (`cargo test`): NET MEMBAIK — 69 lolos / 2 gagal (baseline)
  → 93 lolos / 0 gagal (final).** Dua kegagalan cache baseline SUDAH DIPERBAIKI.
- **Live run (`-- --ignored`): 1 REGRESI FLAKY — 15 lolos / 0 gagal (baseline)
  → 15 lolos / 1 gagal (final, `--no-fail-fast`).** Tes yang gagal BERGANTI
  antar run (`local_fallback`); penyebabnya bot-check YouTube
  (`LOGIN_REQUIRED`) di jalur fallback lokal, bukan perubahan kode tim.
- **Probe API: STABIL — 15/15 endpoint utama OK di baseline dan final.**
- **Kesimpulan: suite membaik secara keseluruhan; ada 1 regresi live yang
  flaky (lingkungan/upstream), bukan regresi kode.**

## 1. Baseline — 2026-12-20 16:01–16:07 UTC (23:01–23:07 WIB)

HEAD: `ed5bd80778c05d253e8ec90b64a1136f71b653d2`. Working tree sudah kotor
(banyak file `M`/`??` dari agen lain) sejak awal.

### 1a. `cargo test --manifest-path core/Cargo.toml` (plain, fail-fast)

| Suite | Lolos | Gagal | Diabaikan |
|---|---|---|---|
| lib (unittests) | 0 | 0 | 0 |
| api_parsing | 26 | 0 | 0 |
| bridge | 7 | 0 | 4 |
| cache | 6 | 0 | 0 |
| live_api | 0 | 0 | 2 |
| live_filters | 0 | 0 | 4 |
| local_fallback | 5 | 0 | 4 |
| regression_r2 | 14 | 0 | 0 |
| retry | 4 | 0 | 0 |
| search_cache | 3 | **2** | 1 |
| success_flag | — tidak dijalankan (fail-fast berhenti) | — | — |
| **Total (plain)** | **65** | **2** | **15** |

Dengan `--no-fail-fast` (angka lengkap): **69 lolos, 2 gagal, 15 diabaikan**
(success_flag menambah 4 lolos). Exit code plain run: gagal (1 target failed).

**Kegagalan baseline (2):** `tests/search_cache.rs`
- `same_query_and_filter_is_cached_within_ttl` — `tests/search_cache.rs:105`:
  `assertion left == right failed: M7: same query+filter within 300s must hit
  the cache (1 network call)` — `left: 2, right: 1`
- `same_query_and_filter_with_filter_is_cached` — `tests/search_cache.rs:120`:
  pesan sama, `left: 2, right: 1`
- Artinya: query yang sama tidak mengenai cache; terjadi 2 network call,
  seharusnya 1.

### 1b. `cargo test --manifest-path core/Cargo.toml -- --ignored` (live)

**15 lolos, 0 gagal** (total durasi ±314 dtk; tes TTL 301,18 dtk):

| Suite | Lolos |
|---|---|
| bridge (live) | 4 (`live_bridge_audio_invalid_id_is_api_error`, `live_bridge_audio_returns_fresh_stream`, `live_bridge_home_and_search`, `live_bridge_song_lyrics_download`) |
| live_api | 2 (`live_home_search_audio_lyrics`, `live_detail_moods_and_download`) |
| live_filters | 4 (`live_search_filter_{artists,playlists,albums,songs}`) |
| local_fallback | 4 (`live_both_dead_returns_clear_error_not_panic`, `live_fallback_home_when_ytapi_dead`, `live_fallback_search_and_audio_when_ytapi_dead`, `live_local_home_search_audio`) |
| search_cache (TTL) | 1 (`search_is_fetched_again_after_ttl_expires`, 301,18 dtk) |

### 1c. `./scripts/probe-api.sh`

**15/15 endpoint utama OK; failed: none; exit 0.**
`home, explore, charts, moods, mood, search, search_filter_songs, song, album,
artist, playlist, audio, lyrics, download_v3` → 200 `success=True`;
`download_stream_range` → 206. **23 samples, bad: none.**
Edge cases (perilaku invalid-input yang diharapkan, HTTP 400):
`edge_lyrics_id_only, edge_search_empty, edge_song_invalid, edge_song_no_param,
edge_audio_invalid` → 400 `success=False`.

> Catatan: konteks awal menyebut "52 lolos, 0 gagal" — angka itu sudah usang
> saat baseline ini dijalankan; repo sudah memuat suite baru
> (`search_cache`, `success_flag`, `retry`, `local_fallback`,
> `regression_r2`). Angka di atas adalah hasil perintah yang benar-benar
> saya jalankan.

## 2. Watch — menunggu pekerjaan mendarat

Pemeriksaan `git log --oneline | head -5` + `git status --short` tiap 5 menit.
HEAD tidak pernah berubah (tetap `ed5bd80`); tidak ada commit baru selama
watch. Total watch ±39 menit (16:07 → 16:46 UTC).

| Waktu (UTC) | Hasil |
|---|---|
| 16:12 | Tidak ada perubahan vs snapshot baseline (diff 0 baris) |
| 16:15 | **1 baris status berubah (110 → 109 baris).** File dengan mtime 16:13–16:14: `core/src/api.rs`, `core/src/models.rs`, `docs/api-samples/playlist.json` (playlist.json kini tracked + bersih). Penyebab pasti 1 baris hilang tidak dapat dipastikan: snapshot `/tmp` baseline hilang akibat restart runtime ±16:15 (lihat Caveat). Jam tenang direset. |
| 16:20 | Tidak ada perubahan |
| 16:25 | Tidak ada perubahan |
| 16:30 | **Perubahan: file baru `?? docs/analysis/SECURITY-AUDIT.md`.** Jam tenang direset. |
| 16:35 | Tidak ada perubahan |
| 16:41 | Tidak ada perubahan |
| 16:46 | Tidak ada perubahan — **15+ menit tenang tercapai (16:30 → 16:46), stop.** |

**Perubahan working-tree yang mendarat selama watch (belum di-commit, HEAD
tetap):** suite baru `core/tests/edge_cases.rs` (18 tes); `bridge.rs` +4 tes
(+1 ignored, termasuk live `live_bridge_audio_carries_fetch_time`);
perbaikan cache di `core/src/api.rs` + `core/src/models.rs` (mtime 16:14);
`docs/analysis/SECURITY-AUDIT.md` baru; plus banyak file lain (UI/player,
`core/BRIDGE.md`, `docs/api-samples/*.json`, berbagai `docs/analysis/*`).

## 3. Final — 2026-12-20 16:46–16:53 UTC (23:46–23:53 WIB)

HEAD: `ed5bd80778c05d253e8ec90b64a1136f71b653d2` (sama dengan baseline).

### 3a. `cargo test --manifest-path core/Cargo.toml` (plain + `--no-fail-fast`)

Plain run: **exit 0** (semua suite lolos). `--no-fail-fast`:

| Suite | Lolos | Gagal | Diabaikan | Δ vs baseline |
|---|---|---|---|---|
| lib (unittests) | 0 | 0 | 0 | — |
| api_parsing | 26 | 0 | 0 | — |
| bridge | 11 | 0 | 5 | **+4 lolos, +1 ignored (tes baru)** |
| cache | 6 | 0 | 0 | — |
| edge_cases | 18 | 0 | 0 | **suite baru, +18** |
| live_api | 0 | 0 | 2 | — |
| live_filters | 0 | 0 | 4 | — |
| local_fallback | 5 | 0 | 4 | — |
| regression_r2 | 14 | 0 | 0 | — |
| retry | 4 | 0 | 0 | — |
| search_cache | 5 | 0 | 1 | **+2 lolos, −2 gagal (DIPERBAIKI)** |
| success_flag | 4 | 0 | 0 | +4 (di baseline tidak sempat jalan karena fail-fast) |
| **Total** | **93** | **0** | **16** | **+24 lolos, −2 gagal** |

### 3b. `cargo test --manifest-path core/Cargo.toml -- --ignored` (live)

Plain run: **exit 101** — gagal di `local_fallback`, fail-fast berhenti
sebelum `search_cache` (TTL) dan suite lain selesai: 14 lolos, 1 gagal.
`--no-fail-fast` (lengkap, ±311 dtk): **15 lolos, 1 gagal.**

| Suite | Lolos | Gagal |
|---|---|---|
| bridge (live) | 5 (+1 baru: `live_bridge_audio_carries_fetch_time`) | 0 |
| live_api | 2 | 0 |
| live_filters | 4 | 0 |
| local_fallback | 3 | **1 (berganti antar run — lihat §4)** |
| search_cache (TTL) | 1 (301,07 dtk) | 0 |

### 3c. `./scripts/probe-api.sh`

**Identik dengan baseline: 15/15 endpoint utama OK; failed: none; exit 0;
23 samples, bad: none;** 5 edge case tetap 400 seperti baseline.

## 4. Daftar regresi

### 4a. DIPERBAIKI — bukan regresi (peningkatan)

Kedua kegagalan `search_cache` baseline SUDAH HILANG di final:
`same_query_and_filter_is_cached_within_ttl` dan
`same_query_and_filter_with_filter_is_cached` kini lolos (5/5 di suite).
Konsisten dengan edit `core/src/api.rs` + `core/src/models.rs` pukul 16:14 UTC
selama watch.

### 4b. REGRESI BARU — 1 kegagalan live yang FLAKY di `local_fallback`

Baseline `--ignored`: suite ini 4/4 lolos. Final: 1 gagal di setiap run
`--ignored`, **tapi tes yang gagal berganti-ganti**:

| Run | Waktu (UTC) | Hasil `local_fallback` |
|---|---|---|
| Final `--ignored` (plain) | 16:47 | `live_fallback_search_and_audio_when_ytapi_dead` **FAILED**; 3 lolos |
| Rerun single test (konfirmasi) | 16:47:27 | `live_fallback_search_and_audio_when_ytapi_dead` **FAILED lagi** (reproduksibel saat itu) |
| Final `--ignored --no-fail-fast` | ±16:52 | `live_fallback_search_and_audio_when_ytapi_dead` **lolos**, `live_local_home_search_audio` **FAILED**; 3 lolos |
| Rerun single test (konfirmasi) | 16:52:54 | `live_local_home_search_audio` **lolos** (exit 0) |

**Output gagal (16:47:27, `live_fallback_search_and_audio_when_ytapi_dead`,
`tests/local_fallback.rs:155:45`):**

```
called `Result::unwrap()` on an `Err` value: Api(ApiError { message:
"ytapi tidak tersedia (network: error sending request for url
(http://127.0.0.1:9/api/music/audio?id=BLQPNaBklGA)); jalur Lokal juga
gagal: API 0: player: LOGIN_REQUIRED: Sign in to confirm you're not a bot",
status: 0 })
```

**Analisis penyebab:**
- Tes ini sengaja mengarahkan ytapi ke `http://127.0.0.1:9` (mati) dan
  mengharapkan jalur Lokal (panggilan langsung ke YouTube) mengambil alih.
  Jalur Lokal gagal karena YouTube mengembalikan `LOGIN_REQUIRED`
  ("Sign in to confirm you're not a bot") pada endpoint player.
- **Bukan perubahan kode tim:** `core/src/local.rs` (mtime 15:57 UTC) dan
  `core/tests/local_fallback.rs` (mtime 15:55 UTC) keduanya terakhir diubah
  SEBELUM baseline (16:01 UTC). Tidak ada edit pada file-file itu selama watch.
- **Flaky / lingkungan:** tes yang sama gagal 2x lalu lolos; tes saudaranya
  gagal 1x lalu lolos — pola khas bot-check YouTube yang intermiten
  (terkadang memblokir, terkadang tidak). Tes ini sendiri sudah mengenal
  `LOGIN_REQUIRED` sebagai respons YouTube yang mungkin
  (`tests/local_fallback.rs:93`).
- Dampak: hanya jalur fallback-lokal-untuk-audio saat ytapi mati; jalur utama
  via ytapi (probe 15/15 OK, live_api/live_filters semua lolos) tidak terdampak.

### 4c. Tidak ada regresi lain

Semua suite lain stabil atau membaik; probe API identik baseline vs final;
tidak ada kegagalan baru di luar §4b.

## 5. Kesimpulan

- **Default suite: STABIL + MEMBAIK.** 93 lolos / 0 gagal (final) vs 69 lolos /
  2 gagal (baseline, `--no-fail-fast`). Tidak ada regresi di default run.
- **Live suite: ADA 1 REGRESI FLAKY.** `local_fallback` 4/4 (baseline) →
  3/4 (final) dengan tes gagal yang berganti antar run; akar masalah adalah
  bot-check YouTube (`LOGIN_REQUIRED`) yang intermiten pada jalur fallback
  lokal, bukan kode yang diubah tim.
- **Probe API: STABIL.** 15/15 OK di kedua pengukuran.
- **Rekomendasi tindak lanjut (untuk koordinator):** jangan jadikan
  `local_fallback` live sebagai gate yang memblokir — pertimbangkan
  retry otomatis, karantina tes live lokal tersebut, atau mock respons
  YouTube untuk jalur fallback; dan pantau apakah `LOGIN_REQUIRED` menjadi
  permanen (bila ya, jalur Lokal butuh strategi anti-bot-check / auth).

## 6. Caveat / batas pengukuran

- Working tree kotor (uncommitted) pada baseline maupun final; perbandingan
  ini mengukur keadaan working tree, bukan dua commit. HEAD tidak berpindah.
- Runtime restart ±16:15 UTC menghapus snapshot `/tmp` baseline; angka
  baseline di §1 berasal dari output perintah yang saya jalankan langsung
  (tersimpan di konteks), dan snapshot check 16:15+ tersimpan persisten di
  `~/workspace/regression-watch/`. Satu baris status yang hilang antara
  16:12–16:15 tidak dapat diidentifikasi filenya dengan pasti.
- Tes Kotlin/Gradle tidak dijalankan (blocker approval, sesuai aturan tim).
- Tes live bergantung pada jaringan/YouTube/ytapi sehingga hasilnya dapat
  berbeda antar waktu; itulah yang teramati pada §4b.
