# Rebuild Aplikasi Musik Ringan untuk HP Kentang — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Membangun ulang aplikasi musik (pengganti MusicToday) yang ringan untuk HP kentang, memakai API resmi dari developer (`simple-ytapi` di `https://yt.apime.cyou`), dengan inti Rust + UI Kotlin Compose tipis.

**Architecture:** UI tetap Kotlin + Jetpack Compose (terbukti ringan, 3,9 MB di APK asli). Semua logika berat pindah ke Rust core via JNI/UniFFI: HTTP client ke ytapi, parsing JSON, cache, dan antrian. Playback tetap Media3/ExoPlayer di Kotlin karena integrasi notification/foreground service-nya paling matang. Satu sumber data: ytapi; tidak ada scraping Innertube langsung di aplikasi baru.

**Tech Stack:** Kotlin 2.x + Jetpack Compose + Media3 + Room + Hilt (UI & playback); Rust (reqwest, serde, serde_json) via UniFFI/JNI (core: API client, model, cache); Gradle 8.7.3, Java 17, minSdk 24, targetSdk 35.

**Spec:** Laporan analisis `ANALYSIS.md` (arsitektur APK asli), hasil decode `decode-zip/` (khususnya `MusicApiService.java` — 13 endpoint), dan API live `https://yt.apime.cyou` (terverifikasi 2026-12-20: `/api/music/home` dan `/api/music/search?q=payung teduh` mengembalikan JSON `{"success":true,...}`). Dokumen interaktif: `https://yt.apime.cyou/docs`.

## Global Constraints

- Biaya tambahan Rp0 — tanpa layanan berbayar, tanpa Firebase, tanpa Ads SDK.
- Tanpa iklan, tanpa login/akun, tanpa tracking.
- APK rilis target ≤ 5 MB per APK per ABI — split per ABI (diputuskan Malik 2026-12-21 02:12 WIB; APK universal ditinggalkan, arm64-only hanya fallback; analisis docs/analysis/PERF-ABI-SPLIT.md); cold start target < 2 detik di HP RAM 2–3 GB; memori resident target < 100 MB saat memutar.
- minSdk 24, targetSdk 35, `usesCleartextTraffic=false`, `allowBackup=false`.
- Base URL API: `https://yt.apime.cyou` (diberikan langsung oleh developer, 2026-12-20; pindah dari `ytapi.apime.cyou` 2026-12-21, alias domain yang sama) — jangan hardcode URL lain sebagai sumber musik utama.
- Semua endpoint dipakai persis seperti di `MusicApiService.java`: `api/music/{search,home,explore,charts,moods,mood,song,album,artist,playlist,audio,lyrics}`, `api/download/{v3,stream}`.
- Bahasa UI: Indonesia (mengikuti APK asli).
- Kualitas di atas kecepatan: tiap tahap lolos QC sebelum lanjut (ponytail: ukur dulu, baru optimasi).
- Risiko yang diterima dan dicatat: ini klien YouTube Music tidak resmi; API proxy milik developer bisa berubah/mati — Task 8 menyiapkan fallback (mode Lokal/Innertube) sebagai rencana cadangan, bukan fitur utama. (Koreksi 2026-12-20: rencana awal salah menyebut "Task 9" padahal tugas itu tidak ada; temuan RATING-ANALYSIS.md.)

## Review Focus

- API mati/berubah respons tanpa pemberitahuan → aplikasi harus menampilkan error yang jelas, bukan crash atau layar kosong.
- HP kentang kehabisan RAM saat gambar besar dimuat → thumbnail harus diminta dalam ukuran kecil (w60/w120) dan cache dibatasi.
- Stream audio kedaluwarsa (`streamUrlExpiry`) → player harus refresh URL sebelum memutar, bukan memutar URL basi.
- Lirik tidak sinkron / tidak ada → player tetap jalan, lirik menampilkan "lirik tidak tersedia", bukan error.
- Download dibatalkan / storage penuh → unduhan parsial dibersihkan, status kembali ke "belum diunduh".

## File Structure (proyek baru `musictoday-rebuild/`)

- `app/src/main/java/com/musictoday/` — UI Compose, ViewModel, PlaybackService (Media3), Room
- `core/` (Rust crate) — `src/api.rs` (client ytapi), `src/models.rs`, `src/cache.rs`, `src/lib.rs` (UniFFI interface)
- `core/tests/` — tes Rust (parsing JSON contoh dari API live)
- `app/src/test/` — tes unit Kotlin (ViewModel, repository)
- `docs/` — `API-CONTRACT.md` (hasil Task 1), `PERF-BUDGET.md` (hasil Task 8)
- `scripts/` — skrip probe API (curl) dan pengukuran APK

## Tasks

### Task 1: Kontrak API (probe & dokumentasi)

**Files:**
- Create: `docs/API-CONTRACT.md`
- Create: `scripts/probe-api.sh`
- Test: `scripts/probe-api.sh` (manual, keluaran JSON tersimpan di `docs/api-samples/`)

**Interfaces:**
- Consumes: `https://yt.apime.cyou/docs`, `MusicApiService.java` hasil decode
- Produces: daftar endpoint + parameter + contoh respons + error, dipakai Task 2 dan 3

- [ ] **Step 1: Probe semua 13 endpoint musik + 2 endpoint download dengan curl, simpan respons contoh ke `docs/api-samples/`**
- [ ] **Step 2: Catat di `docs/API-CONTRACT.md`: parameter wajib/opsional, bentuk JSON sukses, bentuk error, dan apakah perlu header khusus (cek: APK asli tidak memakai API key)**
- [ ] **Step 3: Uji batas: query kosong, id tidak ada, dan respons saat API lambat/timeout — catat perilaku errornya**
- [ ] **Step 4: Verifikasi: `scripts/probe-api.sh` berjalan ulang dan semua sampel JSON valid (cek dengan `python3 -m json.tool`)**

### Task 2: Rust core — API client + model + cache

**Files:**
- Create: `core/Cargo.toml`, `core/src/api.rs`, `core/src/models.rs`, `core/src/cache.rs`, `core/src/lib.rs`
- Test: `core/tests/api_parsing.rs`

**Interfaces:**
- Consumes: `docs/API-CONTRACT.md` (Task 1)
- Produces: `YtapiClient::search(query) -> Vec<MusicItem>`, `home() -> Vec<Section>`, `audio(id) -> SongStream`, `lyrics(id) -> Vec<LyricLine>`, plus `Cache::get/put` — dipakai Task 3 dan 5

- [ ] **Step 1: Write the failing test** — `core/tests/api_parsing.rs`: parse contoh JSON `docs/api-samples/home.json` dan `search.json` menjadi `Section`/`MusicItem`; assert judul lagu pertama sama dengan isi sampel
- [ ] **Step 2: Run test to verify it fails** — `cargo test` → FAIL (modul belum ada)
- [ ] **Step 3: Implement model + parsing JSON dengan serde di `core/src/models.rs` dan `core/src/api.rs` (reqwest blocking/async sesuai pilihan implementer)**
- [ ] **Step 4: Implement cache di `core/src/cache.rs` (SQLite atau file JSON, TTL 1 jam untuk home/search, tanpa cache untuk audio URL)**
- [ ] **Step 5: Run test to verify it passes** — `cargo test` → PASS; tambah tes parsing error (JSON rusak → error, bukan panic)
- [ ] **Step 6: Commit**

### Task 3: Playback — Media3 + jembatan Rust

**Files:**
- Create: `app/src/main/java/com/musictoday/player/PlaybackService.kt`, `app/src/main/java/com/musictoday/player/PlayerRepository.kt`
- Test: `app/src/test/.../PlayerRepositoryTest.kt`

**Interfaces:**
- Consumes: `YtapiClient::audio(id)` (Task 2), stream URL + expiry
- Produces: `PlayerRepository.play(songId)`, `pause()`, `next()`, `setSleepTimer(minutes)` — dipakai Task 5

- [ ] **Step 1: Write the failing test** — `play(songId)` memanggil `audio(id)`, lalu ExoPlayer menerima URL hasil; assert URL yang dipakai bukan URL kedaluwarsa (mock `audio()` mengembalikan expiry 5 detik lalu → repository harus refresh)
- [ ] **Step 2: Run test to verify it fails**
- [ ] **Step 3: Implement `PlaybackService` (MediaSession + foreground service mediaPlayback) dan `PlayerRepository` dengan refresh URL saat expiry < 60 detik**
- [ ] **Step 4: Implement sleep timer (WorkManager atau coroutine delay, matikan playback + lepas service)**
- [ ] **Step 5: Run test to verify it passes; uji manual: putar lagu, kunci layar, pastikan notifikasi media muncul dan audio jalan di background**
- [ ] **Step 6: Commit**

### Task 4: Library lokal — Room (favorit, riwayat, playlist, unduhan)

**Files:**
- Create: `app/src/main/java/com/musictoday/data/local/` (7 entity + DAO + database, mengikuti skema di `ANALYSIS.md` § Room)
- Test: `app/src/test/.../LibraryTest.kt` (in-memory Room)

**Interfaces:**
- Consumes: model `MusicItem`/`SongDetail` (Task 2)
- Produces: `LibraryRepository` (favorite/history/playlist/queue/download) — dipakai Task 5

- [ ] **Step 1: Write the failing test** — tambah favorit lalu baca kembali; assert lagu ada; hapus → assert tidak ada
- [ ] **Step 2: Run test to verify it fails**
- [ ] **Step 3: Implement 7 tabel (`songs`, `downloads`, `favorites`, `history`, `playlists`, `playlist_songs`, `queue`) + DAO + `MusicDatabase`**
- [ ] **Step 4: Implement unduhan via `api/download/v3` + WorkManager (`DownloadWorker`), file tersimpan lokal, status tercatat di tabel `downloads`**
- [ ] **Step 5: Run test to verify it passes**
- [ ] **Step 6: Commit**

### Task 5: UI Compose — home, cari, detail, player, lirik

**Files:**
- Create: `app/src/main/java/com/musictoday/ui/` (Home, Search, Artist, Album, Playlist, Player, Lyrics screens + ViewModel)
- Test: `app/src/test/.../HomeViewModelTest.kt`

**Interfaces:**
- Consumes: `YtapiClient` (Task 2), `PlayerRepository` (Task 3), `LibraryRepository` (Task 4)
- Produces: aplikasi yang bisa dipakai ujung-ke-ujung

- [ ] **Step 1: Write the failing test** — `HomeViewModel` memuat `home()` dan mengekspos sections; assert jumlah section > 0 dari data mock
- [ ] **Step 2: Run test to verify it fails**
- [ ] **Step 3: Implement layar Home (sections + mixes), Search (dengan topResult), dan detail Artist/Album/Playlist — thumbnail kecil (w60/w120), Coil, tanpa animasi berat**
- [ ] **Step 4: Implement Player (shuffle, repeat, queue, sleep timer) dan Lirik sinkron (parser LRC, sumber: endpoint `api/music/lyrics`, fallback lrclib/lyrics.ovh bila endpoint kosong)**
- [ ] **Step 5: Run test to verify it passes; uji manual di emulator RAM 2 GB: navigasi 10 layar tanpa OOM**
- [ ] **Step 6: Commit**

### Task 6: Anggaran performa HP kentang (pengukuran, bukan tebak-tebakan)

**Files:**
- Create: `docs/PERF-BUDGET.md`, `scripts/measure-apk.sh`
- Test: pengukuran di emulator/HP RAM 2–3 GB

**Interfaces:**
- Consumes: APK debug dari Task 5
- Produces: angka cold start, memori, ukuran APK — gate rilis

- [ ] **Step 1: Ukur APK debug: ukuran APK, cold start (adb), memori resident saat memutar, jumlah frame yang terlewat saat scroll Home**
- [ ] **Step 2: Catat di `docs/PERF-BUDGET.md` dan bandingkan dengan target (≤5 MB, <2 detik, <100 MB)**
- [ ] **Step 3: Perbaiki hanya yang melanggar target, berdasarkan hasil profiling (bukan asumsi) — ulangi pengukuran**
- [ ] **Step 4: Verifikasi: semua target terpenuhi atau dicatat sebagai pengecualian dengan alasan**

**Keputusan N6 (Malik, 2026-12-21 02:12 WIB): split per ABI.** Target ≤5 MB berlaku
per APK per ABI (`splits.abi` di `app/build.gradle.kts`: arm64-v8a + armeabi-v7a,
`universalApk = false`); APK universal ditinggalkan; arm64-only hanya fallback bila
split terbukti tidak bisa dioperasikan. Prasyarat yang belum diterapkan: strip `.so`
sebagai bagian build + R8 aktif (lihat `docs/PERF-BUDGET.md` §5). Ukur tiap varian
dengan `scripts/measure-apk.sh`.

### Task 7: Rilis — signing, versi, kanal update

**Files:**
- Create: `docs/RELEASE.md`
- Modify: `app/build.gradle.kts` (versionName/versionCode)

**Interfaces:**
- Consumes: APK yang lolos Task 6
- Produces: APK rilis bertanda tangan + catatan rilis

- [ ] **Step 1: Buat keystore rilis baru (bukan kunci debug APK asli), simpan di luar repo; catat fingerprint SHA-256 di `docs/RELEASE.md`**
- [ ] **Step 2: Build APK rilis, verifikasi signature dan ukuran, instal di HP kentang dan uji alur utama (cari → putar → lirik → favorit → unduh)**
- [ ] **Step 3: Tulis catatan rilis (fallback dikerjakan di Task 8)**
- [ ] **Step 4: Commit (tanpa keystore dan tanpa password di repo)**

### Task 8: Mode cadangan Lokal (fallback bila ytapi mati)

**Files:**
- Create: `core/src/local.rs`, `core/tests/local_fallback.rs`
- Modify: `core/src/api.rs` (pemilihan sumber: ytapi dulu, Lokal bila ytapi gagal), `core/src/lib.rs`
- Test: `core/tests/local_fallback.rs`

**Interfaces:**
- Consumes: `YtapiClient` (Task 2), `LocalScraper` hasil decode (`decode-zip/local-com-musictoday/data/api/LocalScraper.java` — pola Innertube langsung + User-Agent iOS)
- Produces: `YtapiClient::with_fallback()` — bila request ytapi gagal (network/5xx/Cloudflare 403 berulang), otomatis coba jalur Lokal; bila keduanya gagal, kembalikan error yang jelas, bukan crash

- [ ] **Step 1: Write the failing test** — mock ytapi mati (base URL tidak terjangkau) → client tetap mengembalikan home dari jalur Lokal; assert hasilnya sama bentuknya (`sections` tidak kosong)
- [ ] **Step 2: Run test to verify it fails**
- [ ] **Step 3: Implement jalur Lokal minimal (Innertube `/youtubei/v1` + `/v1/player`, mengikuti pola `LocalScraper`) hanya untuk home/search/audio — bukan seluruh API**
- [ ] **Step 4: Implement pemilihan sumber + penanda di UI ("mode cadangan") bila fallback aktif**
- [ ] **Step 5: Run test to verify it passes; uji manual: matikan ytapi (base URL palsu) → aplikasi tetap bisa cari dan putar**
- [ ] **Step 6: Commit**

## Self-Review

- **Cakupan:** semua fitur APK asli (cari, home, artis, album, playlist, favorit, riwayat, lirik, unduhan, sleep timer) punya tugasnya — Task 3, 4, 5. Kontrak API (Task 1) mendahului semua pemakaian API. Performa HP kentang (Task 6) dan rilis (Task 7) menutup.
- **Konsistensi tipe:** `MusicItem`, `Section`, `SongStream`, `LyricLine` didefinisikan Task 2 dan dipakai apa adanya di Task 3–5.
- **Proporsi:** rencana ini lebih pendek dari kode yang akan ditulis — tidak ada badan fungsi, hanya signature, tes, dan perintah verifikasi.
