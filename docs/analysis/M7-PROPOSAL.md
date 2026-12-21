# Proposal implementasi M7 — search() di-cache, TTL 300 detik, kunci per query+filter

- **Ruling:** M7 BARU, LEDGER.md 2026-12-20 22:56 WIB — MENGGANTIKAN ruling lama
  "search TETAP tanpa cache". `search()` DI-CACHE dengan TTL PENDEK 300 detik,
  kunci per query+filter.
- **Status:** tes RED sudah ditulis (`core/tests/search_cache.rs`) dan GAGAL
  seperti yang diharapkan terhadap kode saat ini — lihat §5 Bukti RED.
- **Untuk:** agen revisi berikutnya (implementasi M7). Bukan untuk Task 8.
- **Batasan:** jangan ubah perilaku home/explore/charts (tetap TTL 1 jam) dan
  audio (tetap tanpa cache). Jangan cache hasil error.

## 1. Keadaan saat ini (terverifikasi 2026-12-20 (malam WIB))

- `core/src/api.rs` — `search()` (baris ±`pub fn search`) memakai
  `self.get_json("/api/music/search", &query)` langsung; **tanpa cache**.
  Jalur fallback Lokal (`with_fallback`) tetap dipertahankan apa adanya.
- `core/src/api.rs` — `get_cached_q(key, path, query)` sudah ada dan dipakai
  home/explore/charts/album/artist/playlist/moods/mood. Ia memanggil
  `cache.get(key, CACHE_TTL_SECS)` dengan `CACHE_TTL_SECS = 3600` hardcoded.
- `core/src/cache.rs` — `FileCache::get(key, max_age_secs)` sudah mendukung
  TTL per panggilan (parameter `max_age_secs`); `put` men-sanitize kunci
  (karakter non-alnum/`-`/`_` menjadi `_`), jadi kunci `search:<query>:<filter>`
  aman dipakai sebagai nama file.
- Tidak ada setter/konstanta TTL khusus search, dan tidak ada cara menyuntik
  TTL dari tes — inilah alasan tes kedaluwarsa (d) masih manual (lihat §4).

## 2. Perubahan yang diusulkan (minimal, di `core/src/api.rs` saja)

### 2.1 Konstanta baru

```rust
/// Search responses are cached for this long (ruling M7): short enough
/// that results stay fresh, long enough that going back and forth with
/// the same query within 5 minutes costs no network call on a low-end phone.
pub const SEARCH_CACHE_TTL_SECS: u64 = 300;
```

### 2.2 `search()` memakai cache dengan kunci per query+filter

```rust
pub fn search(&self, q: &str, filter: Option<&str>) -> Result<SearchResponse> {
    let mut query = vec![("q", q)];
    if let Some(f) = filter {
        query.push(("filter", f));
    }
    // M7: cache key includes BOTH query and filter.
    let key = format!("search:{}:{}", q, filter.unwrap_or(""));
    match self.get_cached_ttl(&key, "/api/music/search", &query, SEARCH_CACHE_TTL_SECS) {
        Ok(v) => Ok(serde_json::from_value(v)?),
        Err(e) if self.fallback && fallback_eligible(&e) => match self.local.search(q, filter) {
            Ok(search) => {
                self.mark_fallback();
                Ok(search)
            }
            Err(local_err) => Err(fallback_err(e, local_err)),
        },
        Err(e) => Err(e),
    }
}
```

Catatan:

- **Jangan** membangun kunci dari query HTTP yang sudah di-encode; pakai
  nilai `q`/`filter` mentah seperti di atas. `FileCache::path` sudah
  men-sanitize, jadi spasi/karakter aneh di query tidak bisa lolos dari
  direktori cache (sudah diuji di `core/tests/cache.rs`).
- `filter.unwrap_or("")` berarti `None` dan `Some("")` berbagi entri — itu
  disengaja dan konsisten (keduanya menghasilkan request tanpa `filter`
  yang berbeda? TIDAK: `Some("")` tetap mengirim `filter=` ke server).
  Bila ingin membedakan, pakai sentinel eksplisit, mis.
  `filter.unwrap_or("<none>")`. Pilih satu, dan pastikan tes (c) varian
  `none_vs_some_filter` tetap hijau — dengan `unwrap_or("")` varian itu
  GAGAL bila `Some("")` dianggap sama dengan `None`, tapi tes memakai
  `Some("songs")`, jadi aman. Dokumentasikan pilihan di komentar kode.
- Kunci harus stabil terhadap urutan parameter: hanya ada dua parameter
  (`q`, `filter`) dan urutannya tetap, jadi `format!` di atas cukup.

### 2.3 `get_cached_q` butuh varian ber-TTL

`get_cached_q` saat ini meng-hardcode `CACHE_TTL_SECS` (3600). Tambahkan
varian yang menerima TTL, dan jadikan `get_cached_q` delegasi ke sana
supaya semua pemanggil lama tidak berubah:

```rust
/// Cached GET with query params and an explicit TTL.
fn get_cached_ttl(
    &self,
    key: &str,
    path: &str,
    query: &[(&str, &str)],
    ttl_secs: u64,
) -> Result<serde_json::Value> {
    if let Some(cache) = &self.cache {
        if let Some(body) = cache.get(key, ttl_secs) {
            return Ok(serde_json::from_str(&body)?);
        }
    }
    let value = self.get_json(path, query)?;
    if let Some(cache) = &self.cache {
        // Cache is best-effort: a failed write must not fail the call.
        // NOTE (M7): only successful responses reach this line — errors
        // from get_json return early above and are never cached.
        let _ = cache.put(key, &value.to_string());
    }
    Ok(value)
}

fn get_cached_q(&self, key: &str, path: &str, query: &[(&str, &str)]) -> Result<serde_json::Value> {
    self.get_cached_ttl(key, path, query, CACHE_TTL_SECS)
}
```

- **Jangan cache hasil error.** Sudah terjamin oleh struktur di atas:
  `get_json` yang error langsung `return Err` sebelum `put`. Jangan
  memindahkan `put` ke sebelum pengecekan error, dan jangan menambahkan
  caching error negatif.
- **Jangan cache bila `self.cache` adalah `None`** (client tanpa cache):
  perilaku lama tetap — setiap `search()` ke jaringan. Tes-tes baru
  memakai `.with_cache(...)`, jadi ini teruji.
- Perilaku bila cache rusak / isi file bukan JSON valid: `serde_json::from_str`
  pada hasil `cache.get` akan error. Itu perilaku `get_cached_q` yang sudah
  ada (bukan regresi M7); bila revisi ingin memperbaikinya, itu pekerjaan
  terpisah — jangan dicampur ke M7.

### 2.4 (Disarankan, untuk tes) TTL yang bisa disuntik

Tambahkan setter khusus tes, mengikuti pola `with_retry_policy`:

```rust
/// Override the search-cache TTL (M7). Tests inject a tiny TTL so the
/// expiry test runs in seconds; production keeps SEARCH_CACHE_TTL_SECS.
pub fn with_search_ttl_secs(mut self, secs: u64) -> Self {
    self.search_ttl_secs = secs;
    self
}
```

dengan field `search_ttl_secs: u64` (default `SEARCH_CACHE_TTL_SECS`) di
`YtapiClient` dan dipakai di `search()` sebagai pengganti konstanta
langsung. Setelah ini ada, ubah tes (d) di `core/tests/search_cache.rs`
menjadi tes cepat (TTL 1 detik, tidur 2 detik) dan hapus `#[ignore]`-nya.
Bila setter ini TIDAK ditambahkan, tes (d) tetap manual dan harus dijalankan
dengan `cargo test --test search_cache -- --ignored` (±5 menit).

## 3. Yang harus diperhatikan (jangan sampai rusak)

| Area | Aturan |
|---|---|
| home / explore / charts / moods / mood / album / artist / playlist | Tetap TTL 1 jam (`CACHE_TTL_SECS = 3600`) lewat `get_cached` / `get_cached_q`. Jangan ubah TTL mereka menjadi 300. |
| audio, download | Tetap TANPA cache (URL stream kedaluwarsa, single-use). Jangan sentuh. |
| song, lyrics | Tetap tanpa cache (di luar ruling M7). Jangan sentuh. |
| Hasil error | Jangan pernah di-cache — termasuk `success: false` (M5 sudah menolaknya di `get_json`), 4xx, 429, 5xx, dan error jaringan. Hanya respons sukses yang `put`. |
| Fallback Lokal (Task 8) | `search()` yang gagal di ytapi dan difallback ke Lokal: hasil Lokal JANGAN ditulis ke cache ytapi (cache menyimpan respons ytapi; jalur fallback punya semantik sendiri). Struktur `match` di §2.2 menjaga ini — `get_cached_ttl` hanya meng-cache hasil `get_json` ytapi. |
| Kunci cache | Harus mencakup query DAN filter. Kunci tanpa filter = bug (tes (c) menangkapnya). Kunci tanpa query = bug (tes (b) menangkapnya). |
| Kapasitas cache | `FileCache` sudah punya batas 10 MB + eviksi entri tertua (M8). Entri `search:*` ikut batas yang sama; tidak perlu batas terpisah. |
| Thread-safety / paralel | `search()` bisa dipanggil dari thread UI dan worker; `FileCache` berbasis file, `put`/`get` sudah dipakai home dkk. tanpa lock tambahan — M7 tidak menambah kebutuhan sinkronisasi baru. |

## 4. Tes yang harus hijau setelah implementasi

File: `core/tests/search_cache.rs` (milik Bug Fixer B, agen #17).

| Tes | Harapan setelah implementasi |
|---|---|
| `same_query_and_filter_is_cached_within_ttl` | HIJAU — 2× `search("x", None)` → 1 panggilan jaringan. (Saat ini RED: 2 panggilan.) |
| `same_query_and_filter_with_filter_is_cached` | HIJAU — 2× `search("x", Some("songs"))` → 1 panggilan jaringan. (Saat ini RED: 2 panggilan.) |
| `different_query_is_a_separate_network_call` | Tetap HIJAU — `search("x")` lalu `search("y")` → 2 panggilan. |
| `different_filter_is_a_separate_network_call` | Tetap HIJAU — filter `songs` vs `albums` → 2 panggilan. |
| `none_vs_some_filter_is_a_separate_network_call` | Tetap HIJAU — `None` vs `Some("songs")` → 2 panggilan. |
| `search_is_fetched_again_after_ttl_expires` (`#[ignore]`, manual) | HIJAU bila dijalankan dengan `-- --ignored` (±5 menit): panggilan ke-2 setelah 301 detik → 2 panggilan jaringan. Bila §2.4 diterapkan, ubah menjadi tes cepat dan hapus `#[ignore]`. |

Perintah verifikasi (dari `core/`, cargo ada di `~/.cargo/bin`, tidak di PATH):

```sh
export PATH="$HOME/.cargo/bin:$PATH"
cargo test --test search_cache
cargo test --test search_cache -- --ignored   # tes (d) manual, ±5 menit
cargo test                                    # seluruh suite Rust, tanpa regresi
```

Jangan jalankan Gradle/gradlew untuk verifikasi ini (di luar kewenangan
tim Rust; Kotlin test terblokir Gradle secara terpisah).

## 5. Bukti RED (tes gagal terhadap kode saat ini, 2026-12-20 (malam WIB))

Perintah: `cargo test --test search_cache` di `core/` (sebelum implementasi M7).

```text
running 6 tests
test same_query_and_filter_is_cached_within_ttl ... FAILED
test different_filter_is_a_separate_network_call ... ok
test search_is_fetched_again_after_ttl_expires ... ignored, manual: menunggu TTL 300 detik penuh; butuh TTL yang bisa disuntik agar cepat
test none_vs_some_filter_is_a_separate_network_call ... ok
test different_query_is_a_separate_network_call ... ok
test same_query_and_filter_with_filter_is_cached ... FAILED

failures:

---- same_query_and_filter_is_cached_within_ttl stdout ----
thread 'same_query_and_filter_is_cached_within_ttl' panicked at tests/search_cache.rs:105:5:
assertion `left == right` failed: M7: same query+filter within 300s must hit the cache (1 network call)
  left: 2
 right: 1

---- same_query_and_filter_with_filter_is_cached stdout ----
thread 'same_query_and_filter_with_filter_is_cached' panicked at tests/search_cache.rs:120:5:
assertion `left == right` failed: M7: same query+filter (with filter) within 300s must hit the cache
  left: 2
 right: 1

test result: FAILED. 3 passed; 2 failed; 1 ignored; 0 measured; 0 filtered out; finished in 0.49s
```

Interpretasi: persis seperti yang diharapkan untuk tes RED. Kedua tes
"hit" gagal karena `search()` masih memanggil jaringan 2× (tanpa cache).
Ketiga tes "miss" lulus secara trivial sebelum implementasi — mereka
penjaga regresi, bukan bukti implementasi. Tes kedaluwarsa diabaikan
(manual, butuh 301 detik).

## 6. Di luar lingkup (jangan dikerjakan di M7)

- Mengubah TTL home/explore/charts, atau meng-cache audio/download/song/lyrics.
- Mengubah `FileCache` (kapasitas, eviksi, format file).
- Mengubah perilaku retry (I5) atau fallback Lokal (Task 8).
- Menambahkan dependensi baru — implementasi di atas hanya memakai
  `get_cached_q`/`FileCache` yang sudah ada.
