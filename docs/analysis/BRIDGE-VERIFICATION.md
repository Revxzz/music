# Verifikasi sinkronisasi jembatan UniFFI — 2026-12-20 ~23:05 WIB

Oleh: Rust Bridge Engineer (agen #3). Repo `~/workspace/musictoday-rebuild`,
branch `plan/rebuild-2026-12-20`. File Rust yang diverifikasi adalah working
tree saat ini (revisi putaran 2 masih berjalan — `bridge.rs`, `models.rs`,
`api.rs`, `lib.rs` termodifikasi, belum commit).

## Vonis

| Artefak | Status |
|---|---|
| Binding Kotlin ↔ `core/src/bridge.rs` + `core/src/models.rs` (working tree) | **SINKRON** |
| `.so` Android (arm64-v8a + armeabi-v7a) ↔ interface Rust | **SINKRON (interface)** |
| `.so` Android ↔ perilaku `api.rs`/`lib.rs` saat ini | **STALE — wajib rebuild setelah revisi putaran 2 mendarat** |

Artinya: method, record, dan error yang dilihat Kotlin sudah sama persis
dengan Rust saat ini. Tetapi `.so` di `core/jniLibs/` dibangun 22:47 WIB,
sebelum perubahan `api.rs`/`lib.rs`/`local.rs` (22:53–22:57 WIB) — ia TIDAK
mengandung kode fallback Task 8 dan perubahan perilaku revisi putaran 2
lainnya. Jangan rilis APK dari `.so` ini tanpa rebuild.

## Bukti sinkronisasi interface (binding ↔ Rust)

1. **11/11 method** ada di `MusicTodayInterface` dengan signature yang sama
   (`bridge.rs`): `album`, `artist`, `audio`, `download`, `home`, `lyrics`,
   `mood(params, browseId?)`, `moods`, `playlist`, `search(query, filter?)`,
   `song` + constructor `new()`.
2. **18/18 record** `uniffi::Record` di `models.rs` ada sebagai `data class`
   di binding, **nama + urutan + tipe field cocok semua** (dicek
   field-per-field dengan skrip; `Vec<T>` ↔ `List<T>`, `Option<T>` ↔ `T?`,
   `u64` ↔ `ULong`, dst.). Termasuk `SongStream.fetchedAtUnix: ULong`
   (baris 2713 binding) — Kotlin sudah bisa memakainya, dan
   `RustAudioSource.kt:59` memang sudah mengonsumsinya.
3. **5/5 varian `BridgeError`** ada sebagai `BridgeException` di Kotlin:
   `Http(UShort)`, `Api(String)`, `Json(String)`, `Network(String)`,
   `RateLimited(ULong?)` — varian `RateLimited` (bug I5, tambahan revisi
   putaran 2 di `bridge.rs` 22:46 WIB) sudah masuk binding, indeks varian 5,
   payload `Option<u64>` ↔ `ULong?`. Mapping `From<Error>` diuji di
   `core/tests/bridge.rs` (lihat § Tes).
4. **Checksum UniFFI 12/12 cocok.** Binding berisi
   `uniffiCheckApiChecksums` dengan nilai ekspektasi untuk 11 method +
   constructor. Host lib (`core/target/debug/libmusictoday_core.so`,
   di-rebuild dari source saat ini via `cargo build`) di-`dlopen` dengan
   Python `ctypes` dan ke-12 fungsi `uniffi_musictoday_core_checksum_*`
   mengembalikan nilai yang sama persis (mis. `audio` 47858, `song` 22947,
   `constructor_new` 13423). Kedua `.so` Android mengekspor ke-12 nama
   simbol checksum yang sama (`nm -D`).
5. **Stempel waktu mendukung:** `bridge.rs` terakhir diubah 22:46 WIB,
   `.so` + binding di-generate 22:47 WIB — setelah perubahan `bridge.rs`
   terakhir. Perubahan `models.rs` sesudahnya (22:53 WIB) hanya pencabutan
   `#[serde(default)]` pada key field (bug M6) + komentar — tidak mengubah
   tipe/field FFI, terbukti oleh poin 2 dan 4 di atas.

### Batasan verifikasi

- Nilai checksum hanya bisa dieksekusi pada host build x86_64; `.so`
  Android (aarch64/armv7) tidak bisa di-`dlopen` di VM ini. Untuk `.so`
  Android, yang terverifikasi adalah **nama** simbol checksum + isi
  binding + stempel waktu. Pemeriksaan nilai pada `.so` Android terjadi
  saat runtime lewat `uniffiCheckApiChecksums` di binding — bila `.so`
  tidak cocok, aplikasi gagal di `uniffiEnsureInitialized()` dengan
  "UniFFI API checksum mismatch", bukan diam-diam salah.
- `api.rs`/`local.rs` tidak memengaruhi checksum (bukan bagian interface
  FFI), jadi stale-nya `.so` di sana tidak tertangkap checksum — harus
  dicek lewat simbol, lihat di bawah.

## Bukti `.so` stale (perilaku)

- `core/src/api.rs` (22:56 WIB), `core/src/lib.rs` (22:57 WIB),
  `core/src/local.rs` (baru, 22:57 WIB) semuanya lebih baru dari `.so`
  (22:47 WIB).
- Simbol jalur fallback Task 8 **absen total** di `.so` arm64-v8a:
  `mark_fallback` 0, `fallback_eligible` 0, `fallback_active` 0,
  `LocalClient` 0 — sementara host lib dari source saat ini mengandungnya
  (masing-masing 3, 3, 2, 48 kemunculan `strings`). 7 hit `fallback` di
  `.so` Android semuanya dari dependency (`ring`/`hyper`/`rustls`,
  mis. `ConnectingTcpFallback`), bukan kode aplikasi.
- `YtapiClient::audio()` di `api.rs` saat ini men-stamp
  `stream.fetched_at_unix = now_unix_secs()` pada jalur sukses (baris 257)
  — perilaku ini sudah ada sebelum `.so` dibangun, jadi stamp
  `fetchedAtUnix` di `.so` saat ini diasumsikan ada, tapi **BELUM
  TERVERIFIKASI** pada `.so` Android (tidak bisa dieksekusi di sini).
  Yang terverifikasi live adalah kode Rust host (tes live di § Tes).
- **Tindak lanjut:** setelah revisi putaran 2 selesai dan `api.rs`/
  `lib.rs`/`models.rs`/`bridge.rs` final, rebuild kedua ABI + regenerate
  binding (perintah di `core/BRIDGE.md`), lalu verifikasi ulang dengan
  metode dokumen ini.

## Tes (core/tests/bridge.rs)

Tes baru (4 offline + 1 live), ditulis 2026-12-20 ~23:00 WIB:

- `bridge_error_maps_rate_limited_with_retry_after` — `Error::RateLimited
  { Some(30) }` → `BridgeError::RateLimited(Some(30))`, pesan mengandung
  "429" dan "30".
- `bridge_error_maps_rate_limited_without_retry_after` — `None` tetap
  varian `RateLimited`, pesan mengandung "429".
- `bridge_audio_sample_has_no_fetch_time_until_audio_sets_it` —
  `parse_audio` sampel → `fetched_at_unix == 0`, `remaining_secs()` =
  TTL penuh (kontrak "bare JSON = fresh").
- `bridge_song_stream_remaining_secs_counts_from_fetch_time` — TTL sampel
  21540 dtk: baru di-fetch → sisa ≈ TTL (±5 dtk); umur 1 jam → sisa
  TTL−3600 (±1 dtk); kedaluwarsa → 0 dan `is_expired_soon(60)` true.
- `live_bridge_audio_carries_fetch_time` (ignored/live) — `audio()` API
  asli → `fetched_at_unix > 0`, `0 < remaining_secs() <= expires_in_seconds`,
  tidak `is_expired_soon(60)`.

Catatan TDD: keempat tes offline lolos pada run pertama — mereka mem-pin
perilaku yang sudah ada (`From<Error>` RateLimited dari revisi putaran 2,
`remaining_secs()` dari perbaikan M1), bukan perilaku baru; jadi tidak ada
perbaikan minimal yang diperlukan. Tes live baru membuktikan jalur
`audio()` nyata men-stamp waktu fetch.

### Hasil nyata

```text
cargo test --test bridge
  11 passed; 0 failed; 5 ignored   (sebelumnya 7 passed, 4 ignored)

cargo test --test bridge -- --ignored
  5 passed; 0 failed                (termasuk live_bridge_audio_carries_fetch_time)
```

### Full suite (cargo test --no-fail-fast, 2026-12-20 ~23:04 WIB)

89 passed, **4 failed**, 16 ignored. Angka "52 lolos, 0 gagal" di brief
sudah kedaluwarsa. Keempat gagal itu **pre-existing, bukan dari perubahan
agen ini** (agen ini hanya menyentuh `core/tests/bridge.rs`, binary tes
terpisah) — konflik revisi putaran 2 vs tes lama di file agen lain:

- `edge_cases::parse_audio_empty_best_url_is_an_error` — `AudioFormat`
  dengan `url: ""` kini lolos parse (`Ok`) padahal tes menuntut error.
  Terkait jembatan: URL kosong bisa menyeberang ke Kotlin (ExoPlayer
  dapat URL tak-terpakai). Detail + usulan perbaikan:
  `docs/analysis/fixes/bridge-empty-url.md`.
- `edge_cases::parse_download_success_false_is_api_error` — envelope
  `{"success": false}` tanpa `videoId` kini gagal sebagai `Json("missing
  field videoId")`, bukan `Error::Api` — konsekuensi M6 (field wajib).
  Efek jembatan: Kotlin menerima `BridgeException.Json`, bukan `.Api`.
- `search_cache::same_query_and_filter_is_cached_within_ttl` dan
  `same_query_and_filter_with_filter_is_cached` — gagal terkait cache
  pencarian (perubahan `cache.rs`/`api.rs` revisi putaran 2).

## Temuan lain untuk koordinator

- `core/BRIDGE.md` diperbarui (lihat git diff): daftar method lengkap
  (11), `RateLimited`, ukuran `.so`/binding terbaru (binding 3.307 baris;
  `.so` 5.624.840 / 3.877.396 B), hitungan tes terbaru, koreksi checklist
  (tidak perlu copy `.so` ke `app/src/main/jniLibs` — `app/build.gradle.kts:42`
  sudah `jniLibs.srcDirs("../core/jniLibs")`), dan peringatan `.so` stale.
- `RustAudioSource.kt:23,36` masih berkomentar bahwa `.so` "must be
  packaged under `app/src/main/jniLibs/`" — komentar kedaluwarsa (bukan
  file agen ini; tidak diubah).
- `docs/RUST-BRIDGE-STATUS.md` masih menyebut binding "2.346 baris" dan
  hitungan tes lama ("4 offline, 3 live") — perlu sinkronisasi oleh
  pemilik dokumen itu (bukan file agen ini).
