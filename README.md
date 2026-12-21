# MusicToday — Rebuild Ringan untuk HP Kentang

Rebuild aplikasi musik (pengganti MusicToday v1.0.0) yang ringan untuk HP RAM
2–3 GB, memakai API resmi dari developer (`simple-ytapi`), dengan inti Rust +
UI Kotlin Compose yang tipis.

- **Biaya tambahan: Rp0** — tanpa layanan berbayar, tanpa Firebase, tanpa Ads SDK.
- **Tanpa iklan, tanpa login/akun, tanpa tracking.**
- **Bahasa UI: Indonesia.**
- **Target performa HP kentang:** APK rilis ≤ 5 MB, cold start < 2 detik,
  memori resident < 100 MB saat memutar. (APK asli 4,0 MB — target ini
  diperketat dari ≤10 MB / <150 MB, lihat `LEDGER.md`, ruling 2026-12-20.)
- **Platform:** Android, minSdk 24, targetSdk 35.

> **Status kejujuran (2026-12-21 ~01:51 WIB, HEAD `4126baf`):** kode Task 1–8
> selesai dan ter-commit; tes Rust hijau (`cargo test` **115 passed, 0 failed,
> 18 ignored** — diukur ulang 2026-12-21 ~01:51 WIB; live `-- --ignored`
> **13 passed, 5 failed** — diukur ulang 2026-12-21 ~01:58 WIB, HEAD ini
> (3 gagal baru di audio ytapi, lihat bawah).
> **Tes Kotlin 353 `@Test` di 23 file sudah ditulis tapi 0 dieksekusi** —
> gate run Gradle 00:49 WIB gagal ("The first result from the daemon was
> empty") meski approval sudah diberikan; diagnosis daemon 01:09 WIB
> menghasilkan 0 output (exit 124) dan approval diagnosis timeout — diagnosis
> TIDAK boleh diulang tanpa Malik meminta. Jadi belum ada yang bisa mengklaim
> tes Kotlin lolos.
> **APK belum pernah di-build**, jadi ukuran APK, cold start, dan RAM
> **belum terukur**. Jangan klaim angka-angka itu sampai Task 6 selesai.
> Detail status tiap Task ada di tabel di bawah, dan sumber kebenaran status
> adalah [`LEDGER.md`](LEDGER.md).

## Arsitektur singkat

```
UI Compose (Kotlin, tipis) ──► Repository ──► UniFFI bridge ──► Rust core
                                                              ├─► ytapi (utama)
                                                              └─► Innertube Lokal (fallback, Task 8)
Playback: Media3 / ExoPlayer (Kotlin) ◄── RustAudioSource (stream URL + expiry)
Data lokal: Room (7 tabel) + FileCache (Rust) + DownloadWorker (WorkManager)
```

- **Rust core** (`core/`): semua logika berat — HTTP client ke ytapi, parsing
  JSON (serde), cache, antrian, dan fallback Lokal. Satu sumber data utama:
  `https://ytapi.apime.cyou`; tidak ada scraping Innertube langsung sebagai
  jalur utama.
- **Kotlin tipis** (`app/`): UI Jetpack Compose, ViewModel, Media3 playback
  (notification + foreground service paling matang di Kotlin), Room, Hilt.
- **Jembatan UniFFI** (`core/src/bridge.rs` → binding Kotlin hasil generate):
  `.so` per ABI di `core/jniLibs/`; `app/build.gradle.kts` mengarahkan
  `jniLibs.srcDirs` ke `../core/jniLibs` (tanpa menyalin `.so`).
- **Fallback Lokal (Task 8):** bila ytapi gagal (network/5xx/Cloudflare 403
  berulang), Rust core otomatis mencoba Innertube langsung; bila keduanya
  gagal, aplikasi mengembalikan error yang jelas, bukan crash. Penanda UI
  "mode cadangan" **SUDAH ADA**: `MusicToday.fallbackActive()` diekspos via
  UniFFI → `MusicRepository.isFallbackActive()` → `HomeViewModel.isFallbackActive`
  → banner di `HomeScreen` ("Mode cadangan — memakai jalur lokal, sebagian
  fitur mungkin terbatas", commit `47499a3`).

Detail lengkap: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Struktur repo

| Jalur | Isi |
|---|---|
| `app/src/main/java/com/musictoday/` | UI Compose, ViewModel, PlaybackService (Media3), Room, bridge Kotlin |
| `app/src/test/` | Tes unit Kotlin (ViewModel, repository) — ditulis, **belum dieksekusi** |
| `core/` | Rust crate: `src/api.rs` (client ytapi), `src/models.rs`, `src/cache.rs`, `src/body_limit.rs` (batas body respons 10 MB), `src/local.rs` (fallback), `src/lib.rs`, `src/bridge.rs` (UniFFI: `new` + `new_with_cache` + 14 method) |
| `core/tests/` | Tes Rust (api_parsing, bridge, bridge_cache, cache, edge_cases, fallback_flag, local_fallback, operation_deadline, regression_r2, response_size_limit, retry, search_cache, security_url_validation, success_flag; live_api/live_filters live-only) + fixture JSON |
| `core/jniLibs/` | `libmusictoday_core.so` per ABI (arm64-v8a, armeabi-v7a) |
| `docs/` | PLAN, API-CONTRACT, ARCHITECTURE, RUST-BRIDGE-STATUS, TEAM, `api-samples/`, `analysis/` |
| `scripts/` | `probe-api.sh` / `probe_api.py` (probe API), `measure-apk.sh` (ukur APK) |

## Cara build & tes

### Prasyarat

- Rust (toolchain di `~/.cargo/bin`), `cargo-ndk`, Android NDK 27.2.12479018
  di `~/android-sdk/ndk/27.2.12479018` (lihat `docs/RUST-BRIDGE-STATUS.md`).
- JDK 17 (`~/jdk17`), Gradle 8.9 (`~/gradle-8.9`), Android SDK
  (`~/android-sdk`: platform-tools, platforms android-35, build-tools 35.0.0).
  Penanda `.sdk-ready` di root repo (gitignored) menandai setup selesai.

### Tes Rust (berjalan, hijau)

```sh
cargo test --manifest-path core/Cargo.toml
# 115 passed, 0 failed, 18 ignored (terakhir diukur 2026-12-21 ~01:51 WIB,
# HEAD 4126baf; per suite: api_parsing 26, bridge 14 + 6 ignored,
# bridge_cache 2 + 1 ignored, cache 6, edge_cases 18, fallback_flag 2,
# local_fallback 5 + 4 ignored, operation_deadline 4, regression_r2 14,
# response_size_limit 6, retry 4, search_cache 5 + 1 ignored,
# security_url_validation 5, success_flag 4; live_api/live_filters 0 +
# 2/4 ignored — live only). Clippy 0 warning, cargo fmt bersih (LEDGER,
# 2026-12-21 00:44–00:46 WIB; test tetap 115/0/18).

cargo test --manifest-path core/Cargo.toml -- --ignored
# live: 13 passed, 5 failed — diukur ulang 2026-12-21 ~01:58 WIB, HEAD
# 4126baf (per suite live: bridge 4 passed/2 failed, bridge_cache 1,
# live_api 1/1, live_filters 4, local_fallback 2/2, search_cache 1 —
# TTL 300 dtk, 301 dtk).
# 3 gagal BARU vs HEAD 1f2c9c8 (dulu 13/2): audio ytapi mengembalikan
# null di field u32 — Json("invalid type: null, expected u32"):
# live_bridge_audio_returns_fresh_stream,
# live_bridge_audio_carries_fetch_time, live_home_search_audio_lyrics.
# Kemungkinan bentuk respons live /api/music/audio berubah; BUKAN
# kegagalan offline (cargo test non-live tetap 115/0/18).
# 2 gagal lama (F2, sudah diketahui): audio fallback Lokal
# live_local_home_search_audio dan
# live_fallback_search_and_audio_when_ytapi_dead (LOGIN_REQUIRED di
# /v1/player — lihat docs/analysis/FINAL-REVIEW-2.md F2). Home/search
# fallback live LOLOS.
```

### Tes Kotlin — ⚠️ BLOKIR, belum pernah dieksekusi

```sh
cd ~/workspace/musictoday-rebuild
JAVA_HOME=~/jdk17 ~/gradle-8.9/bin/gradle --no-daemon :app:testDebugUnitTest
# + GRADLE_OPTS proxy & truststore (lihat LEDGER.md, bagian BLOCKER)
```

Gradle di VM ini memicu approval yang **timeout 3x** (daemon tidak bisa
terhubung / hasil pertama kosong, proses dimatikan setelah ~10 menit).
Gate run 00:49 WIB — setelah approval DIBERIKAN — tetap gagal dengan
"The first result from the daemon was empty" (log:
`docs/GRADLE-GATE-LOG.md`); diagnosis daemon 01:09 WIB menghasilkan
0 output dalam 170 dtk (exit 124) dan approval diagnosis timeout.
**Jangan retry tanpa Malik meminta, dan jangan mengulang diagnosis
tanpa Malik meminta.** Akibatnya: `PlayerRepositoryTest` (48),
`LibraryTest` (10), `EntityTest` (20), `ParseLrcTest` (25),
`LrcParserTest` (21), `PlayerViewModelTest` (53), dan 176 tes lainnya —
total **353 `@Test` di 23 file** (termasuk 156 tes ViewModel +
`SearchCancelTest` 3; dihitung ulang 2026-12-21 ~01:51 WIB, HEAD
`4126baf`) — **0 dieksekusi**. Jangan klaim lolos sebelum perintah di
atas dijalankan ulang setelah approval diberikan. Skrip gate
`scripts/run-gradle-gate.sh` (tes + build + ukur, commit `497519e`)
sudah disiapkan, tapi belum pernah jalan sukses — dipakai HANYA setelah
Malik menyetujui Gradle.

### Build `.so` Rust + regenerate binding (bila `core/src/bridge.rs` berubah)

```sh
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_NDK_HOME="$HOME/android-sdk/ndk/27.2.12479018"
cd core
cargo ndk -t arm64-v8a -t armeabi-v7a -o jniLibs build --release
# Generate ulang binding — WAJIB dari core/ (cargo metadata gagal dari root):
cargo run --manifest-path bindgen/Cargo.toml -- generate \
  --library target/aarch64-linux-android/release/libmusictoday_core.so \
  --language kotlin --out-dir ../app/src/main/java/com/musictoday/rust
```

Versi `uniffi-bindgen` HARUS sama dengan `uniffi` di `core/Cargo.toml`
(0.29.5; tidak ada binary crate yang bisa `cargo install` — `core/bindgen/`
adalah wrapper lokal). Detail: [`core/BRIDGE.md`](core/BRIDGE.md).

### Build APK — ⚠️ belum pernah berhasil

APK debug/rilis belum pernah di-build (blocker Gradle yang sama). Perintah
dan pengukuran ada di `scripts/measure-apk.sh` (ukuran APK, dump badging,
daftar `.so`/dex; cold start & RAM TIDAK bisa diukur di VM ini — butuh
emulator/perangkat, dicatat SKIP di skrip).

## Status Task 1–8 (bukti di `LEDGER.md`)

| Task | Status | Bukti |
|---|---|---|
| 1 — Kontrak API | ✅ Selesai | Commit `e1ad901`; `scripts/probe-api.sh` exit 0, 15/15 endpoint OK, 20 sampel JSON valid; `docs/API-CONTRACT.md` |
| 2 — Rust core (client + model + cache) | ✅ Selesai | Commit `bdff892`; `cargo test` hijau; live smoke vs API asli OK |
| 3 — Playback (Media3 + jembatan Rust) | ⚠️ Kode selesai, tes Kotlin **belum dieksekusi** | Commit `b65f2ec` + fix pass 2–3 (satu mesin playback, satu `sharedCore`, autoplay via `STATE_ENDED`, `peekNextId`); `PlayerRepositoryTest` 48 tes ditulis, 0 dieksekusi (blocker Gradle) |
| 4 — Library lokal (Room 7 tabel + unduhan) | ⚠️ Kode selesai, tes Kotlin **belum dieksekusi** | Commit `b65f2ec`; `LibraryTest` 10 tes ditulis, 0 dieksekusi (blocker Gradle) |
| Bridge UniFFI (+ I3 perluasan Rust) | ✅ Selesai | Commit `b65f2ec` + `671e01a` + `08e5d59` (`new_with_cache`); `cargo test` 115 passed / 0 failed / 18 ignored (diukur 2026-12-21 ~01:51 WIB, HEAD `4126baf`); live `-- --ignored` 13 passed / 5 failed (diukur ~01:58 WIB, HEAD ini — 3 gagal baru audio ytapi `invalid type: null, expected u32`, 2 gagal lama audio fallback F2); `.so` + binding sinkron (binding 3.451 baris, 122.665 B; `.so` terakhir rebuild commit `08e5d59`) |
| 5 — UI Compose (Home, Cari, Detail, Player, Lirik) | ⚠️ Kode selesai, tes Kotlin **belum dieksekusi** | Commit `45eee38` + fix pass 2–4 (UI Library + penanda mode cadangan + autoplay `STATE_ENDED` + `peekNextId` + batas body 10 MB); 156 tes ViewModel (+ `SearchCancelTest` 3) ditulis, 0 dieksekusi (blocker Gradle) |
| 6 — Anggaran performa HP kentang | ⏳ Prep saja | Commit `ed5bd80`: hanya `scripts/measure-apk.sh`; **belum pernah dijalankan terhadap APK nyata** (APK belum di-build); mode komponen diukur ulang 2026-12-21 ~01:51 WIB, HEAD `4126baf`: `.so` total 9.756.064 B mentah / 6.203.308 B setelah strip (arm64 5.760.176 → 3.782.632 B; armeabi-v7a 3.995.888 → 2.420.676 B; `llvm-strip` NDK) — lihat `docs/PERF-BUDGET.md` (catatan: dokumen itu masih memakai angka `.so` lama; sinkronisasinya di luar cakupan ini); cold start & RAM butuh emulator/perangkat |
| 7 — Rilis (signing, versi, kanal update) | ⏳ Draf ditulis, belum siap rilis | `docs/RELEASE.md` **SUDAH ADA** (agen #22, draf rilis — 2 item BLOKIR Gradle, 9 BELUM dari 13 item checklist; angka tes/`.so` di dokumen itu sudah diperbarui ke HEAD `4126baf`); **keystore rilis baru wajib disimpan di luar repo**, jangan commit keystore/password |
| 8 — Mode cadangan Lokal (fallback) | ✅ Selesai + ter-commit | Commit `3eb15f0` (fallback + cache search) + `47499a3` (penanda UI); `cargo test` 115 passed / 0 failed / 18 ignored (HEAD `4126baf`); live `-- --ignored` 13 passed / 5 failed (diukur ~01:58 WIB, HEAD ini) — home/search dari Lokal saat ytapi mati LOLOS live, audio gagal live (`LOGIN_REQUIRED`, F2); penanda UI "mode cadangan" **SUDAH ADA** (banner `HomeScreen`) |

**Catatan status tambahan:**

- Ruling M7 (2026-12-20 22:56 WIB): `search()` **DI-CACHE, TTL 300 detik,
  kunci per query+filter** — menggantikan ruling lama (search tanpa cache).
  Implementasi Rust **sudah ada di HEAD** (`core/src/api.rs`,
  `SEARCH_TTL_SECS = 300`; tes `search_cache` 5 passed, 1 ignored).
  **FileCache SUDAH di-wire sejak Fix Pass 2 Wave 1 (commit `08e5d59`)**:
  bridge mengekspos `new_with_cache(cache_dir)` →
  `with_cache(FileCache::new(...))`, dan `MusicTodayApp.createSharedCore()`
  membangun satu instance bersama (`sharedCore`) lewat
  `newWithCache(cacheDir)` yang dipakai `RustMusicRepository` +
  `RustAudioSource` + `RustDownloadUrlProvider` — jadi cache home/search
  aktif di aplikasi. Bila `newWithCache` gagal, fallback ke `MusicToday()`
  tanpa cache (Log.w, bukan crash). Catatan lama FINAL-REVIEW-2 F1
  (cache belum di-wire) **sudah tertutup**; aktivasi runtime-nya belum
  terverifikasi karena butuh build + run pertama (Gradle).
- Caveat I6: `availableFormats` di `download/v3` TIDAK membawa URL per
  format; `DownloadInfo.download_url` adalah file hasil resolve server
  (sampel: MP3 320 kbps), `proxy_url` (`/api/download/stream`) adalah jalur
  resumable. Bila `DownloadWorker` butuh URL Opus 71 kbps yang sebenarnya,
  perlu probe lanjutan.
- Filter search `albums`/`artists`/`playlists` belum ter-probe live (hanya
  `songs`/all terverifikasi); `SearchViewModel` memakai `collect` (bukan
  `collectLatest`) — pencarian berjalan tidak dibatalkan mid-flight.
- Header artis memakai w540 (terkecil yang ada di `artist.json`); `SongStream`
  tidak membawa thumbnail — `PlayerViewModel` menerima `coverUrl` opsional
  dari pemanggil.

## Aturan API (ringkas — lengkap di `docs/API-CONTRACT.md`)

- Base URL: `https://ytapi.apime.cyou`. **User-Agent browser wajib**
  (Cloudflare menolak `Python-urllib/*` dengan 403 error 1010).
- Tanpa API key, tanpa auth header. Sukses: `{"success": true, ...}`;
  error: `{"success": false, "error": "...", "status": 400}`.
- `audio(id)` → pakai `track.best.url` (itag 251 Opus ~152 kbps,
  `expiresInSeconds` ~21540 / ~6 jam); refresh URL bila expiry < 60 detik.
- `lyrics(id)` **wajib** `artist` DAN `title` (400 bila kurang).
- Download: `download/v3` (engine SnapYT, 27 format) — Opus 71 kbps
  (~2,65 MB/lagu 5 menit) paling hemat; `download/stream` mendukung
  Range/resume (206).

## Dokumen

- [Rencana implementasi (PLAN)](docs/PLAN.md) — 8 Task, constraint global, review focus.
- [Kontrak API](docs/API-CONTRACT.md) — 14 endpoint + download, contoh respons, error teruji.
- [Arsitektur](docs/ARCHITECTURE.md) — alur UI → Rust → ytapi/fallback, lapisan data, keputusan + ruling.
- [Status jembatan Rust](docs/RUST-BRIDGE-STATUS.md) — perintah build `.so` & regenerate binding.
- [Tim profesional](docs/TEAM.md) — 25+ agen, aturan tim, file panas.
- [Anggaran performa](docs/PERF-BUDGET.md) — SUDAH ADA (agen #14);
  angka `.so`/binding di README/ARCHITECTURE diperbarui 2026-12-21
  (HEAD `4126baf`); PERF-BUDGET.md sendiri masih memakai angka `.so`
  lama (5.743.688/3.977.696 B) — sinkronisasinya di luar cakupan ini.
  Target ≤5 MB / <2 dtk / <100 MB.
- [Rilis](docs/RELEASE.md) — SUDAH ADA (agen #22); draf rilis, 2 gate masih
  BLOKIR (Gradle); signing & catatan rilis.
- [Analisis APK asli & laporan rating/revisi](docs/analysis/) — `RATING-ANALYSIS.md`,
  `REVISION-CANDIDATES.md`, `BUG-LIST.md`, `TEST-PLAN.md`.
- [Status & ruling (sumber kebenaran)](LEDGER.md) — status tiap Task, bukti tes, blocker Gradle.

## Risiko yang diterima

Ini klien YouTube Music **tidak resmi**; API proxy milik developer bisa
berubah/mati tanpa pemberitahuan (Malik menerima risiko ini, 2026-12-20).
Task 8 (fallback Lokal) adalah rencana cadangan, bukan fitur utama. Bila
ytapi dan Lokal sama-sama gagal, aplikasi menampilkan error yang jelas,
bukan crash atau layar kosong.
