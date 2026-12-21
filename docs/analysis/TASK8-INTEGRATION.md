# Task 8 — Integrasi Mode Cadangan Lokal (Laporan Fallback Coordinator)

- **Tanggal:** 2026-12-20 ~23:05 WIB
- **Penulis:** Fallback Coordinator (agen #23, pemilik integrasi Task 8)
- **Branch:** `plan/rebuild-2026-12-20` (tidak pindah branch)
- **Aturan dipatuhi:** tidak ada commit, tidak ada edit `LEDGER.md` / `docs/TEAM.md`,
  tidak ada Gradle, tidak ada edit file milik agen Task 8 sejajar
  (`core/src/local.rs`, `core/src/api.rs`, `core/src/lib.rs`,
  `core/tests/local_fallback.rs` — hanya dibaca).

## 1. Status Task 8 — KODE SELESAI, TES INTI HIJAU, INTEGRASI BELUM ADA

### 1.1 File — semua ada dan lengkap (belum commit)

| File | Status | Isi |
|---|---|---|
| `core/src/local.rs` | ✅ ada, belum commit (`??` di `git status`) | 838 baris, `LocalClient` Innertube langsung (konteks WEB_REMIX/iOS, `/youtubei/v1/browse\|search` + `/v1/player`), parser `parse_home_response` / `parse_search_response` / `parse_player_response` |
| `core/tests/local_fallback.rs` | ✅ ada, belum commit (`??`) | 174 baris, 5 tes offline + 4 tes live (`#[ignore]`) |
| `core/tests/fixtures/innertube-browse.json` | ✅ ada (404.453 B) | Respons Innertube asli, direkam 2026-12-20 |
| `core/tests/fixtures/innertube-search.json` | ✅ ada (190.724 B) | Respons Innertube asli, direkam 2026-12-20 |
| `core/tests/fixtures/innertube-player.json` | ✅ ada (73.080 B) | Respons Innertube asli, direkam 2026-12-20 |
| `core/src/api.rs` | ✅ ada, termodifikasi | `YtapiClient::with_fallback()`, `with_local_client()`, `fallback_active()`; home/search/audio fallback ke Lokal bila ytapi gagal (network / HTTP 403 / 5xx); bila keduanya gagal, error menyebut kedua sumber, bukan panic |
| `core/src/lib.rs` | ✅ ada | `pub mod local;` + `pub use local::LocalClient;` |

### 1.2 Hasil `cargo test` penuh — dijalankan 2026-12-20 ~23:05 WIB

Perintah: `cd core && cargo test --no-fail-fast` (PATH mencakup `~/.cargo/bin`).

| Suite | Hasil |
|---|---|
| `api_parsing` | 26 passed, 0 failed |
| `bridge` | 7 passed, 0 failed, 4 ignored |
| `cache` | 6 passed, 0 failed |
| `live_api` | 0 passed, 2 ignored |
| `live_filters` | 0 passed, 4 ignored |
| **`local_fallback` (Task 8)** | **5 passed, 0 failed, 4 ignored** |
| `regression_r2` | 14 passed, 0 failed |
| `retry` | 4 passed, 0 failed |
| `search_cache` | **3 passed, 2 FAILED, 1 ignored** |
| `success_flag` | 4 passed, 0 failed |
| **Total** | **69 passed, 2 failed, 11 ignored** |

Tes live Task 8 dijalankan ulang secara terpisah
(`cargo test --test local_fallback -- --ignored`, ~23:05 WIB):
**4 passed, 0 failed** — `live_local_home_search_audio`,
`live_fallback_home_when_ytapi_dead`, `live_fallback_search_and_audio_when_ytapi_dead`,
`live_both_dead_returns_clear_error_not_panic`. Artinya saat ini: ytapi mati
(base URL tak terjangkau) → home/search/audio tetap kembali dari jalur Lokal
dan flag `fallback_active()` terset; keduanya mati → error jelas menyebut
"ytapi" dan "Lokal", bukan panic.

### 1.3 Dua tes gagal — BUKAN Task 8 (diagnosis, tanpa perbaikan)

- `search_cache::same_query_and_filter_is_cached_within_ttl` — gagal:
  `left: 2, right: 1` (2 panggilan jaringan, diharapkan 1).
- `search_cache::same_query_and_filter_with_filter_is_cached` — gagal, sama.
- **Diagnosis:** `YtapiClient::search()` di `core/src/api.rs` masih memanggil
  `get_json()` langsung tanpa cache, sedangkan tes mengharapkan cache search
  TTL 300 detik per query+filter. Ini adalah **ruling M7** (LEDGER.md,
  2026-12-20 22:56 WIB: search DI-CACHE, TTL 300 detik) yang menurut LEDGER
  **ditugaskan ke agen revisi berikutnya, bukan ke Task 8**. Fallback
  coordinator tidak memperbaikinya (file Task 8 + `api.rs` dilarang disentuh).
- Dampak ke Task 8: tidak ada — `local_fallback` 5/5 offline dan 4/4 live
  hijau; kegagalan ini tidak menyentuh jalur fallback.

### 1.4 Catatan verifikasi koordinator sebelumnya

LEDGER.md mencatat verifikasi koordinator ~23:00 WIB: `cargo test` penuh
52 passed, 0 failed + live 10 passed. Angka saat ini berbeda (69 passed,
2 failed) karena sejak itu agen revisi putaran 2 menambah suite
(`regression_r2`, `search_cache`, `live_filters`) dan tes M7 yang gagal.
Status Task 8 sendiri tidak berubah: tetap hijau.

## 2. Celah integrasi — TIGA CELAH, SEMUANYA BELUM DIKERJAKAN

### Celah 1 — KRITIS: fallback tidak pernah aktif lewat bridge (aplikasi)

`core/src/bridge.rs` (dibaca saja):

- `MusicToday::new()` membangun klien dengan `YtapiClient::new()` —
  **tanpa `with_fallback()`**. Field `fallback` di `api.rs` default `false`.
- Akibat: semua pemanggil Kotlin (`RustMusicRepository`,
  `RustAudioSource`, `RustDownloadUrlProvider` — ketiganya memakai
  `MusicToday()` default) **tidak pernah memakai jalur Lokal**. Bila ytapi
  mati di HP pengguna, aplikasi gagal total meski kode fallback sudah ada
  dan teruji di Rust. Ini membuat Task 8 saat ini **mati di tingkat
  produksi** — hanya hidup di tes Rust.
- Bukti: `grep fallback_active|with_fallback` pada binding Kotlin
  `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`
  → **0 hasil**; `grep` di seluruh `app/src/main/java` untuk
  `fallback`/`cadangan` (di luar komentar tak terkait dan
  `fallbackToDestructiveMigration` Room) → **0 hasil**.

### Celah 2 — `fallback_active()` belum ter-expose lewat UniFFI

`core/src/bridge.rs` tidak punya metode `fallback_active()` (atau
`is_fallback_active()`). `YtapiClient::fallback_active()` hanya ada di
sisi Rust (`api.rs`) dan dipakai oleh tes live. Kotlin tidak punya cara
apa pun untuk mengetahui mode cadangan sedang aktif, sehingga Step 4
PLAN.md ("penanda di UI bila fallback aktif") **tidak mungkin
diimplementasikan** sebelum celah ini ditutup.

### Celah 3 — Penanda UI "mode cadangan" belum ada

Tidak ada string, Composable, badge, atau state apa pun bernama
"mode cadangan" / "cadangan" / "fallback" di `app/src/main/java/com/musictoday/ui/`
maupun `data/MusicRepository.kt`. Pengguna tidak akan tahu bahwa data yang
ia lihat berasal dari jalur Lokal (kualitas/kelengkapan bisa berbeda dari
ytapi), dan tidak ada jalan untuk membedakan error ytapi vs error Lokal di UI.

### Celah tambahan (catatan desain, bukan blocker)

- **Semantik `fallback_active` menempel (sticky):** `AtomicBool` di `api.rs`
  hanya pernah di-set `true` oleh `mark_fallback()` dan tidak pernah
  di-reset ke `false` saat request ytapi berikutnya sukses. Setelah satu
  fallback sukses, penanda UI akan menampilkan "mode cadangan" selamanya
  sampai aplikasi di-restart, meski ytapi sudah pulih. Saat menutup Celah 2,
  putuskan: (a) reset flag di tiap sukses ytapi, atau (b) dokumentasikan
  bahwa flag berarti "fallback pernah aktif sejak aplikasi jalan".
  Rekomendasi: (a) — reset di `home()`/`search()`/`audio()` saat jalur
  ytapi sukses.
- **Cakupan fallback terbatas (sesuai PLAN):** hanya home/search/audio.
  `song()`, `lyrics()`, `album()`, `artist()`, `playlist()`, `moods()`,
  `download()` tidak punya jalur fallback — bila ytapi mati, layar
  detail/lirik tetap gagal. Ini sesuai spesifikasi Task 8 ("hanya untuk
  home/search/audio — bukan seluruh API"), bukan bug; catat sebagai
  batasan yang diketahui.
- **Artefak `.so` / binding ketinggalan:** `core/jniLibs/*.so` dan binding
  Kotlin ter-modifikasi di working tree, tetapi dibangun sebelum kode
  Task 8 — setelah bridge diubah (Celah 1–2), `.so` dan binding **wajib**
  di-regenerasi dan diuji ulang, atau Kotlin akan memanggil binding lama
  tanpa metode baru.

## 3. Rencana penyelesaian (langkah-demi-langkah, belum diimplementasikan)

Urutan wajib: Rust dulu → bridge → `.so`/binding → Kotlin → UI → tes.
Jangan melompat ke UI sebelum bridge selesai (Celah 2 memblokir Celah 3).

### Langkah 1 — Aktifkan fallback di bridge (pemilik: agen bridge / Task 8)

- File: `core/src/bridge.rs` (baca-ubah, bukan file terlarang).
- Ubah `MusicToday::new()` agar klien dibangun dengan
  `YtapiClient::new()?.with_fallback()` — atau tambah konstruktor
  `MusicToday::new_with_fallback()` bila ada alasan mempertahankan mode
  tanpa fallback (mis. tes). Rekomendasi: aktifkan selalu; tidak ada
  skenario produksi yang diuntungkan ytapi-gagal-tanpa-cadangan.
- Tes pembukti (Rust): tes di `core/tests/bridge.rs` — konstruksi
  `MusicToday` lalu panggil `home()` dengan base URL ytapi yang dimatikan
  (butuh injeksi base URL atau mock; bila `MusicToday` tidak mengekspos
  base URL, uji lewat `YtapiClient::with_base(...).with_fallback()` yang
  sudah ada di `local_fallback.rs` + tes integrasi bridge yang menegaskan
  `new()` memakai fallback — rancang saat implementasi).
- Verifikasi: `cargo test --test bridge` hijau.

### Langkah 2 — Expose `fallback_active()` lewat UniFFI (pemilik: agen bridge)

- File: `core/src/bridge.rs`.
- Tambah metode pada `impl MusicToday`:
  ```rust
  /// True bila request terakhir yang berhasil datang dari jalur Lokal.
  pub fn fallback_active(&self) -> bool {
      self.client.fallback_active()
  }
  ```
- Sekalian putuskan dan implementasikan semantik reset (lihat §2 catatan
  desain) sebelum metode ini dipakai UI — mengubah semantik setelah UI
  rilis lebih mahal.
- Tes pembukti (Rust): `core/tests/bridge.rs` — assert `fallback_active()`
  `false` di awal; setelah fallback sukses (base ytapi mati) assert `true`.
  Tes ini butuh `MusicToday` yang bisa diarahkan ke base mati; bila tidak
  memungkinkan, uji lewat `YtapiClient` (sudah tercakup
  `live_fallback_home_when_ytapi_dead`) dan catat keterbatasan di tes bridge.
- Verifikasi: `cargo test` penuh hijau (kecuali 2 gagal M7 yang sudah
  diketahui, milik agen revisi).

### Langkah 3 — Regenerasi `.so` + binding Kotlin (pemilik: agen bridge)

- Build ulang `core` untuk `arm64-v8a` + `armeabi-v7a` ke `core/jniLibs/`,
  regenerasi binding dengan `uniffi-bindgen` ke
  `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`.
- Verifikasi: `grep fallback_active` pada binding hasil regenerasi → ada;
  `cargo test --test bridge` tetap hijau; pastikan tidak ada file lain yang
  ikut berubah di luar `.so`/binding (jangan commit di langkah ini bila
  commit ditahan koordinator — simpan sebagai working-tree change seperti
  Task 8 sekarang).

### Langkah 4 — Expose status ke lapisan repository Kotlin (pemilik: agen UI/Task 5)

- File: `app/src/main/java/com/musictoday/data/MusicRepository.kt`
  (`RustMusicRepository` memegang `MusicToday`).
- Tambah akses, mis. `fun isFallbackActive(): Boolean = bridge.fallback_active()`
  pada interface `MusicRepository` (atau pada `RustMusicRepository` saja bila
  interface tidak boleh berubah — putuskan saat implementasi), lalu
  teruskan ke ViewModel yang relevan (Home dan Search minimal; Player bila
  audio dari Lokal).
- Tes pembukti (Kotlin, tertunda sampai blocker Gradle selesai — lihat §4):
  unit test `RustMusicRepository` dengan bridge mock: `fallback_active()`
  `true` → repository melaporkan `true`.
- Verifikasi: `:app:testDebugUnitTest` untuk tes repository terkait.

### Langkah 5 — Penanda UI "mode cadangan" (pemilik: agen UI/Task 5)

- File: `app/src/main/java/com/musictoday/ui/home/HomeScreen.kt` dan
  `HomeViewModel.kt` (minimal), `SearchScreen.kt`/`SearchViewModel.kt`
  (bila search juga ditandai) — satu sumber state, mis. field
  `isFallbackMode: Boolean` di UiState, diisi dari repository tiap
  selesai memuat home/search.
- Tampilan (bahasa UI Indonesia, mengikuti APK asli): badge/chip kecil di
  atas layar Home (dan Search), teks mis. **"Mode cadangan — data dari
  sumber lokal"**, tidak mengganggu konten, hilang otomatis saat
  `fallback_active()` kembali `false` (tergantung keputusan semantik
  Langkah 2).
- Tes pembukti (Kotlin): `HomeViewModelTest` — mock repository
  `isFallbackActive() = true` → UiState `isFallbackMode == true`;
  `false` → tidak tampil. Uji manual: matikan ytapi (base URL palsu di
  build debug) → aplikasi tetap bisa cari dan putar, badge muncul
  (ini Step 5 PLAN.md).
- Verifikasi: `:app:testDebugUnitTest` + uji manual sesuai PLAN.md Step 5.

### Langkah 6 — Tutup M7 (bukan Task 8, dicatat agar tidak tertukar)

- 2 tes `search_cache` yang gagal adalah implementasi ruling M7
  (cache search TTL 300 detik), milik agen revisi berikutnya. Jangan
  dicampur ke PR/langkah Task 8; koordinasikan agar tidak bentrok di
  `core/src/api.rs` (file yang sama disentuh Langkah 1–2 dan M7).

### Langkah 7 — Commit (koordinator yang memutuskan)

- Task 8 + integrasi ini belum commit (LEDGER: commit menunggu agen
  revisi putaran 2 selesai agar tidak tercampur pekerjaan setengah jalan).
- Saat koordinator memberi lampu hijau: satu commit berisi `core/src/local.rs`,
  `core/tests/local_fallback.rs`, `core/tests/fixtures/`, perubahan
  `api.rs`/`lib.rs`/`bridge.rs`, `.so` + binding hasil regenerasi, dan
  perubahan Kotlin/UI — tanpa secret/keystore/password/token.

## 4. Blocker dan hal yang BELUM TERVERIFIKASI

- **Gradle terblokir (blocker tim, bukan Task 8):** `:app:testDebugUnitTest`
  belum pernah dieksekusi — approval Gradle timeout (LEDGER.md, Blocker).
  Akibat: tes Kotlin Langkah 4–5 **BELUM TERVERIFIKASI** sampai approval
  diberikan dan perintah dijalankan ulang. Jangan klaim tes Kotlin lolos.
- **Uji manual aplikasi (PLAN.md Step 5) BELUM TERVERIFIKASI:** butuh APK +
  perangkat/emulator + base URL ytapi palsu; tidak dilakukan di tugas ini
  (di luar lingkup coordinator + butuh Gradle/APK).
- **Perilaku fallback di perangkat nyata BELUM TERVERIFIKASI:** tes live
  Rust membuktikan jalur Lokal bekerja dari VM ini; latensi/kuota/batasan
  Innertube di HP kentang belum diukur.
- **Kondisi repo saat penulisan:** working tree berisi banyak perubahan
  agen lain yang belum commit (Task 5, revisi putaran 2, `.so`, binding);
  dokumen ini hanya membaca keadaan dan tidak mengubah apa pun di luar
  file ini.

## 5. Ringkasan untuk koordinator

- **Kode Task 8: LENGKAP.** `local.rs` + `local_fallback.rs` + 3 fixture ada;
  Rust offline 5/5 hijau, live 4/4 hijau (dijalankan ulang ~23:05 WIB);
  total `cargo test` 69 passed / 2 failed — 2 gagal itu M7 (`search_cache`),
  bukan Task 8.
- **Integrasi: BELUM ADA (3 celah).** (1) KRITIS — `MusicToday::new()` tidak
  memanggil `with_fallback()`, jadi aplikasi produksi tidak pernah memakai
  jalur Lokal. (2) `fallback_active()` tidak ter-expose lewat UniFFI.
  (3) Tidak ada penanda UI "mode cadangan" di mana pun.
- **Rencana:** 7 langkah di §3 (bridge → expose flag → regenerasi `.so`/binding
  → repository Kotlin → badge UI → M7 terpisah → commit atas izin koordinator).
