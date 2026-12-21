# RUST3 — Review Cache / Fallback (baca-saja)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal review:** 2026-12-21 02:00 WIB
- **Ruang lingkup:** `core/src/cache.rs`, `core/src/api.rs` (caching + fallback wiring),
  `core/src/local.rs`, `core/src/bridge.rs` (`new_with_cache`, `fallback_active`, `clear_fallback`)
- **Sifat:** review baca-saja; tidak ada kode yang diubah, tidak ada commit, tidak ada Gradle yang dijalankan.
- **Ruling yang dipakai sebagai acuan:** M7 (search TTL 300 dtk), FileCache 10 MB + eviksi,
  fallback Lokal hanya home/search/audio, audio Lokal gagal live = keterbatasan diterima (F2).

## Ringkasan eksekutif

| Area | Putusan |
|---|---|
| TTL home 3600 / search 300 / audio tidak di-cache | ✅ Benar, konsisten |
| Eviksi 10 MB | ✅ Benar (dengan 2 catatan kecil) |
| Fallback hanya untuk error yang memenuhi syarat | ⚠️ **Celah utama (C1):** 403/5xx dengan body JSON tidak memicu fallback |
| `fallback_active` di-reset saat ytapi pulih | ✅ Benar untuk jalur jaringan; ⚠️ tidak di-reset oleh cache hit (M1) |
| Hasil fallback tidak ditulis ke cache | ✅ Benar |
| Kunci cache | ⚠️ **Celah (C2):** sanitasi nama file bisa menabrakkan dua query berbeda |
| Ketahanan cache rusak | ⚠️ **Celah (C3):** entri rusak = gagal keras, bukan cache-miss |

Temuan terberat adalah **C1**: aturan "403/5xx layak fallback" yang tertulis di komentar
`api.rs:75-77` hanya berlaku bila body respons **bukan** JSON object. Bila ytapi/Cloudflare
mengembalikan 403/5xx dengan body JSON (mis. `{"success":false,...}`), error berubah menjadi
`Error::Api` dan fallback **tidak** terjadi — persis pada kondisi yang seharusnya ditangani
fallback. Tes yang ada (`core/tests/fallback_flag.rs:25-27`) secara eksplisit memakai body 500
non-JSON agar tes lolos, jadi perilaku ini diketahui secara implisit tetapi belum diperbaiki.

---

## 1. BENAR — terverifikasi dari kode

### B1. TTL diterapkan konsisten

- Home TTL 3600 dtk: konstanta `CACHE_TTL_SECS = 3600` (`core/src/api.rs:21`); `home()` memakai
  `get_cached` → `get_cached_q` → `get_cached_q_ttl(..., CACHE_TTL_SECS)`
  (`core/src/api.rs:312-323,348`).
- Search TTL 300 dtk (ruling M7): konstanta `SEARCH_TTL_SECS = 300` (`core/src/api.rs:27`);
  `search()` memanggil `get_cached_q_ttl(&key, "/api/music/search", &query, SEARCH_TTL_SECS)`
  (`core/src/api.rs:380`). Kunci `search:<query>:<filter>`, filter `None` dikunci sebagai `none`
  (`core/src/api.rs:379`) sehingga `None` vs `Some("songs")` tidak berbagi entri.
- Endpoint lain yang di-cache semuanya memakai TTL 3600 via `get_cached`/`get_cached_q`:
  `explore` (`api.rs:362`), `charts` (`api.rs:367`), `album` (`api.rs:437`),
  `artist` (`api.rs:443`), `playlist` (`api.rs:449`), `moods` (`api.rs:459`),
  `mood` (`api.rs:468`).
- Batas TTL di `FileCache::get`: entri dianggap kedaluwarsa bila `age >= max_age_secs`
  (`core/src/cache.rs:51-60`); TTL 0 selalu miss (diuji `core/tests/cache.rs:21-25`).
- TTL search diuji end-to-end mock: `core/tests/search_cache.rs:188`
  (`search_is_fetched_again_after_ttl_expires`), dan pemisahan kunci per query/filter diuji
  (`search_cache.rs:97-183`).

### B2. Audio (dan download/song/lyrics) tidak di-cache

- `audio()` memakai `get_json_deadline` langsung, tanpa `get_cached*` (`core/src/api.rs:403-413`),
  dengan komentar eksplisit "Never cached: stream URLs expire" dan deadline audio 20 dtk.
- `download()` memakai `get_json` langsung (`core/src/api.rs:482`), `song()` (`api.rs:395`)
  dan `lyrics()` (`api.rs:428`) juga tanpa cache. Sesuai komentar "home/search/explore/charts/
  moods only" di `get_cached` (`api.rs:311`).

### B3. Eviksi 10 MB benar

- Cap `DEFAULT_MAX_BYTES = 10 * 1024 * 1024` (`core/src/cache.rs:12`); `FileCache::new`
  memakai cap itu (`cache.rs:20-21`).
- `put()` menulis lalu memanggil `evict_if_needed` (`cache.rs:66-74`); eviksi menghapus entri
  `*.json` tertua berdasarkan mtime sampai total ≤ cap, dan entri yang baru ditulis tidak
  pernah dieviksi (`cache.rs:76-...`, logika `keep`).
- Total dihitung dari ukuran seluruh file `*.json` di direktori; gagal baca direktori/metadata
  ditangani dengan diam-diam kembali (best-effort, bukan gagal keras).
- Gagal tulis cache dikembalikan sebagai `io::Result` (bukan ditelan) dan pemanggil
  mengabaikannya dengan `let _ =` (`api.rs:343-345`) — cache tetap best-effort.
- Diuji: `core/tests/cache.rs:44-59` (`eviction_removes_oldest_when_over_limit`, limit 100 byte,
  3 entri 40 byte → entri tertua terhapus, 2 terbaru bertahan).

### B4. Fallback hanya untuk error yang memenuhi syarat — pada jalur non-JSON

- `fallback_eligible` (`core/src/api.rs:78-84`): `Error::Network` → ya; `Error::Http(403)`
  atau `500..=599` → ya; sisanya (termasuk `Error::Api`, `Error::Json`, `Error::RateLimited`)
  → tidak.
- Akibatnya 400/404 tidak memicu fallback (menjadi `Error::Api`/`Error::Http`, bukan eligible),
  dan 429 tidak memicu fallback (dikembalikan sebagai `Error::RateLimited` di `api.rs:299-303`
  setelah retry habis). Sesuai ruling.
- Deadline error (`deadline_err`, `api.rs:209-...`) berupa `Error::Api` status 0 → sengaja
  tidak eligible, dengan alasan terdokumentasi (ytapi yang lambat tidak boleh membakar waktu
  lagi di jalur Lokal).
- Fallback hanya ada di tiga endpoint, sesuai cakupan Task 8: `home()` (`api.rs:351-358`),
  `search()` (`api.rs:382-389`), `audio()` (`api.rs:415-421`). `explore`/`charts`/`album`/
  `artist`/`playlist`/`moods`/`mood`/`song`/`lyrics`/`download` tidak punya lengan fallback.
- Bila ytapi gagal (eligible) dan Lokal juga gagal, error gabungan yang jelas dikembalikan
  via `fallback_err` (`api.rs:86-91`).

### B5. Hasil fallback tidak ditulis ke cache

- Ketiga lengan fallback (`home`/`search`/`audio`) mengembalikan hasil `LocalClient` secara
  langsung (`api.rs:353-356, 385-388, 417-420`) tanpa memanggil `cache.put`.
- Satu-satunya tempat `put` dipanggil adalah `get_cached_q_ttl` setelah `get_json` (primer)
  sukses (`api.rs:340-346`). Jadi data Innertube tidak pernah mengotori cache ytapi, dan
  URL audio Lokal (yang juga kedaluwarsa) tidak pernah tersimpan.
- `mark_fallback()` hanya dipanggil bila Lokal sukses (`api.rs:154-156, 353, 385, 417`).

### B6. `fallback_active` di-reset saat ytapi pulih (jalur jaringan)

- `clear_fallback()` dipanggil pada **setiap** `get_json_deadline` yang sukses (HTTP 2xx +
  envelope `success` valid) di `api.rs:283`, tepat sebelum `return Ok(value)`.
- Artinya sukses primer apa pun — `home`/`search`/`song`/`audio`/`lyrics`/`download` —
  mengembalikan flag ke `false`. Ini implementasi F5 yang terdokumentasi di `api.rs:158-164`.
- Diuji mock: `core/tests/fallback_flag.rs:149-...`
  (`fallback_flag_resets_after_primary_search_success`,
  `fallback_flag_resets_after_primary_home_success`).
- Wiring bridge benar: `new()` (`core/src/bridge.rs:57-60`) dan `new_with_cache`
  (`bridge.rs:72-78`) sama-sama mengaktifkan fallback (`.with_fallback()`), dan
  `new_with_cache` memakai `FileCache::new(cache_dir)` dengan cap default 10 MB
  (`bridge.rs:75`). `fallback_active()` diekspos ke Kotlin (`bridge.rs:83-85`); binding
  UniFFI-nya ada (`app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:776,865,1025`).

### B7. Jalur Lokal (local.rs) sesuai cakupan

- Hanya `home`/`search`/`audio` (`core/src/local.rs`, `home()`/`search()`/`audio()`),
  sesuai cakupan minimal Task 8.
- `audio()` mencoba player IOS_PRODUCER di `www.youtube.com` dulu, lalu player iOS di
  `music.youtube.com` (`local.rs`, `audio()`), sesuai urutan `LocalScraper.getPlayerInfo`.
- `parse_player_response` mengembalikan error jelas bila `playabilityStatus != OK`
  (mis. `LOGIN_REQUIRED`) atau bila tidak ada `streamingData`/stream audio — ini adalah
  keterbatasan yang diterima per ruling F2, bukan celah yang harus diperbaiki sekarang.
- Body respons Lokal juga dibatasi 10 MB (`read_body_limited`, `local.rs` di `post()`).

---

## 2. MERAGUKAN — bukan celah pasti, perlu keputusan

### M1. Cache hit tidak me-reset `fallback_active`

- `get_cached_q_ttl` (`api.rs:328-346`) mengembalikan body cache langsung tanpa memanggil
  `get_json`, sehingga `clear_fallback()` (`api.rs:283`) tidak terpanggil.
- Skenario: request terakhir sukses via Lokal (flag `true`), lalu `home()` berikutnya
  terlayani dari cache ytapi yang masih segar — banner "mode cadangan" tetap menyala padahal
  data yang ditampilkan berasal dari ytapi, bukan Lokal. Flag baru reset saat ada request
  jaringan primer yang sukses.
- Dampak: kosmetik (indikator UI), bukan data salah. Perbaikan yang mungkin: panggil
  `clear_fallback()` juga pada cache hit — tetapi itu mengubah makna flag dari "request
  jaringan terakhir" menjadi "asal data terakhir", perlu diputuskan (F5 menulis "tiap request
  ytapi (primer) yang sukses"; cache hit bukan request ytapi).

### M2. `fallback_active` global per-client, bukan per-endpoint

- Satu `AtomicBool` (`api.rs:70-72`) untuk semua endpoint. Sukses primer `home()` akan
  mematikan banner yang dinyalakan oleh fallback `audio()` sebelumnya, dan sebaliknya.
- Ini sesuai semantik F5 yang tertulis ("request terakhir"), jadi bukan bug — tetapi perlu
  disadari: banner tidak menjawab "apakah *layar ini* sedang memakai data cadangan".

### M3. Tidak ada `clear_fallback` manual di bridge

- Tugas menyebut `bridge.rs (..., clear_fallback)`, tetapi **tidak ada** `clear_fallback`
  di `bridge.rs`: `grep` hanya menemukan `clear_fallback` di `api.rs:161` (definisi privat)
  dan `api.rs:283` (pemakaian). Kotlin tidak bisa me-reset flag secara manual — mis. saat
  aplikasi start, saat pengguna pull-to-refresh, atau saat ganti jaringan.
- Satu-satunya reset adalah otomatis via sukses primer (B6). Bila ytapi pulih tetapi pengguna
  hanya membuka layar yang ter-cache (lihat M1), flag tidak pernah reset sampai ada request
  jaringan. Saran: ekspos `clear_fallback()` di `MusicToday` bila diinginkan; bukan wajib.

### M4. Eviksi hanya berjalan saat `put`

- `evict_if_needed` hanya dipanggil dari `put()` (`cache.rs:66-74`). Bila direktori cache
  sudah over-cap saat aplikasi start (mis. sisa dari versi lama, atau file ditulis manual),
  tidak ada pembersihan sampai ada `put` berikutnya.
- Dampak rendah: `put` berikutnya langsung membereskannya. Perbaikan murah: jalankan eviksi
  sekali di `FileCache::new`/`with_limit`.

### M5. Retry 5xx/429 menghabiskan anggaran waktu sebelum fallback dicoba

- `get_json_deadline` me-retry 429/5xx sampai 3x dengan backoff (`api.rs:290-298`) sebelum
  error mencapai lengan fallback. ytapi yang mati total baru dicoba ke Lokal setelah retry +
  deadline (maks. 30 dtk umum, 20 dtk audio) habis — padahal untuk 5xx persisten, percobaan
  Lokal kemungkinan besar lebih berguna daripada retry ke-2/ke-3.
- Ini trade-off yang disengaja (I5 vs Task 8), bukan bug. Bila latensi fallback penting,
  pertimbangkan: fallback lebih awal untuk 5xx yang jelas persisten, atau kurangi retry bila
  `fallback` aktif.

### M6. Entri cache kedaluwarsa dibuang meski ytapi mati dan Lokal gagal

- `get()` mengembalikan `None` untuk entri kedaluwarsa (`cache.rs:56-58`); tidak ada
  stale-while-revalidate. Bila ytapi mati (eligible) dan Lokal juga gagal, pengguna mendapat
  error padahal ada data home/search lama yang mungkin masih berguna sebagai tampilan darurat.
- Bukan pelanggaran ruling; dicatat sebagai peluang ketahanan offline.

### M7. Kunci cache `mood` tidak memuat `browse_id`

- `mood()` memakai kunci `format!("mood:{params}")` (`api.rs:471`) tetapi query menyertakan
  `browseId` (`api.rs:473-476`). Dua panggilan dengan `params` sama dan `browse_id` berbeda
  akan berbagi satu entri cache dan menyajikan data yang salah.
- Dampak praktis kecil: `browse_id` default konstan
  (`FEmusic_moods_and_genres_category`, `api.rs:470`) dan Kotlin kemungkinan selalu memakai
  default — tetapi kunci yang tidak lengkap adalah cacat yang sama kategorinya dengan C2.

### M8. Urutan eviksi saat mtime identik tidak tentu

- `evict_if_needed` mengurutkan berdasarkan mtime (`cache.rs`, `sort_by_key(mtime)`).
  Dua `put` dalam milidetik yang sama (filesystem dengan granularitas kasar) punya mtime
  sama; `sort_by_key` stabil sehingga urutannya mengikuti urutan `read_dir` yang arbitrer.
  Dampak minimal (hanya menentukan *mana* yang terhapus lebih dulu saat over-cap).

---

## 3. CELAH — harus diperbaiki

### C1. [BERAT] 403/5xx dengan body JSON tidak memicu fallback

**Bukti:**

1. `get_json_deadline` (`core/src/api.rs:304-307`): untuk status non-2xx, body **dulu** dicoba
   parse sebagai `ApiError`; bila berhasil, error yang dikembalikan adalah `Error::Api`,
   dan status HTTP asli **hilang** (tidak disimpan ke mana pun):
   ```rust
   if let Ok(err) = serde_json::from_str::<ApiError>(&text) {
       return Err(Error::Api(err));
   }
   return Err(Error::Http(status.as_u16()));
   ```
2. `ApiError` (`core/src/models.rs:353-358`) memakai `#[serde(default)]` pada **kedua**
   field (`message` dengan `rename = "error"`, dan `status`). Akibatnya **JSON object apa
   pun** berhasil di-parse sebagai `ApiError` — bahkan `{}` atau `{"success":false}`.
3. `fallback_eligible` (`core/src/api.rs:78-84`) mengembalikan `false` untuk `Error::Api`
   (hanya `Error::Network` dan `Error::Http(403 | 5xx)` yang eligible).

**Akibat:** aturan yang tertulis di komentar `api.rs:75-77` — "server/proxy menolak
(Cloudflare 403, 5xx)" layak fallback — hanya berlaku bila body error **bukan** JSON object.
Bila ytapi mengembalikan 500 dengan body `{"success":false,"error":"..."}` (format envelope
yang sama dipakai di jalur sukses, `check_success` di `models.rs:448-459`), atau Cloudflare
mengembalikan 403 dengan body JSON, maka `home()`/`search()`/`audio()` langsung gagal
dengan `Error::Api` tanpa pernah mencoba jalur Lokal. Ini persis skenario yang dirancang
untuk ditangani fallback.

**Bukti tes yang ada mengonfirmasi celah ini diketahui secara implisit:** komentar di
`core/tests/fallback_flag.rs:25-27` berbunyi *"Non-JSON 500 body: `get_json` cannot parse
it as `ApiError`, so it surfaces `Error::Http(500)` — which IS fallback-eligible"* — tes
sengaja memakai body 500 non-JSON (`"internal error"`, `fallback_flag.rs:27`) agar fallback
terpicu. Tidak ada tes untuk 403/5xx ber-body JSON, dan tidak ada tes yang menyatakan
perilaku itu benar.

**Perbaikan yang disarankan (pilih satu):**
- (a) Di `get_json_deadline`, periksa status **sebelum** parse `ApiError`: bila status 403
  atau 5xx, kembalikan `Error::Http(status)` langsung (atau sertakan status HTTP ke dalam
  `ApiError` yang dikembalikan, lalu buat `fallback_eligible` juga menerima
  `Error::Api` dengan `status == 403 | 500..=599`).
- (b) Minimal: buat `fallback_eligible` memeriksa `Error::Api` yang status-nya 403/5xx —
  tetapi ini rapuh karena status di `ApiError` hasil parse body sering 0/default, bukan
  status HTTP (lihat poin 1: status HTTP tidak pernah diteruskan ke `ApiError` pada jalur
  ini). Opsi (a) lebih benar.

**Catatan:** 400/404 ber-body JSON tetap tidak eligible setelah perbaikan (a) — benar,
karena hanya 403/5xx yang dikecualikan dari parse `ApiError`.

### C2. [SEDANG] Tabrakan kunci cache akibat sanitasi nama file

**Bukti:** `FileCache::path` (`core/src/cache.rs:35-48`) memetakan **semua** karakter
non-alphanumeric (kecuali `-` dan `_`) menjadi `_`. Pemisah kunci (`:` dan pemisah lain)
ikut hilang, sehingga kunci berbeda bisa menghasilkan nama file yang sama:

| Kunci logis 1 | Kunci logis 2 | File hasil sanitasi |
|---|---|---|
| `search:a b:none` | `search:a_b:none` | `search_a_b_none.json` |
| `search:a/b:none` | `search:a b:none` | `search_a_b_none.json` |
| `search:a:b:c` (query `a:b`, filter `c`) | `search:a:b:c` (query `a`, filter `b:c`) | `search_a_b_c.json` |

Dampak: pengguna yang mencari `"a b"` dapat menerima hasil cache dari pencarian `"a_b"`
(dalam TTL 300 dtk) — data salah yang disajikan sebagai hasil benar. Tes yang ada hanya
memeriksa sanitasi traversal (`unsafe_key_characters_are_sanitized`,
`core/tests/cache.rs:34-41`), bukan keunikan kunci.

**Perbaikan yang disarankan:** hash kunci (mis. SHA-256 atau hash sederhana dari string
kunci penuh) sebagai nama file, atau escape karakter pemisah secara injektif (mis. percent-
encoding) alih-alih menggantinya dengan `_`. Kunci `home`/`explore`/dst. tidak terdampak
secara praktis karena tidak mengandung input pengguna; yang terdampak adalah `search`
(query bebas), `album`/`artist`/`playlist` (id), dan `mood` (params).

### C3. [SEDANG] Entri cache rusak menyebabkan gagal keras, bukan cache-miss

**Bukti:**

1. `put()` memakai `fs::write` langsung (`core/src/cache.rs:66-68`) — penulisan **tidak
   atomik** (tanpa tulis-ke-file-temporer + rename). Crash/kehabisan ruang di tengah tulis
   meninggalkan file JSON terpotong.
2. `get_cached_q_ttl` (`core/src/api.rs:334-338`) melakukan `serde_json::from_str(&body)?`
   pada cache hit; error parse **dipropagasikan** sebagai `Error::Json`, bukan diperlakukan
   sebagai miss.
3. `Error::Json` tidak fallback-eligible (`api.rs:78-84`), sehingga satu entri cache rusak
   membuat `home()`/`search()` gagal total meski jaringan dan ytapi sehat — dan kegagalan
   ini berulang pada setiap panggilan sampai TTL entri habis (sampai 1 jam untuk home) atau
   file dihapus manual.

**Perbaikan yang disarankan:** pada cache hit yang gagal parse, hapus entri rusak dan
perlakukan sebagai miss (lanjut fetch jaringan). Dan/atau tulis atomik (temp file + rename)
di `put()`.

---

## 4. Yang diperiksa dan dinyatakan TIDAK bermasalah

- **Retry tidak memicu fallback untuk 429** — benar; 429 dikembalikan sebagai
  `RateLimited` (`api.rs:299-303`) dan tidak eligible, sesuai ruling.
- **Error deadline tidak memicu fallback** — benar dan disengaja (`api.rs:209-...`).
- **Kunci search memisahkan `None` vs `Some(filter)`** — benar (`api.rs:379`).
- **Kunci album/artist/playlist per-id** — benar (`api.rs:437-449`).
- **`with_limit(max_bytes = None)` tidak pernah dipakai** — `with_limit` selalu
  `Some(...)` (`cache.rs:26-33`); cabang `None` di `evict_if_needed` adalah kode mati
  yang tidak berbahaya.
- **Satu entri raksasa tidak pernah dihapus paksa** — disengaja dan terdokumentasi
  (`cache.rs`, komentar `keep`); praktisnya tidak bisa melebihi cap secara signifikan
  karena body respons sudah dibatasi 10 MB (`MAX_RESPONSE_BODY_BYTES`, `api.rs`/`local.rs`).
- **Audio Lokal gagal live (`LOGIN_REQUIRED`)** — diterima per ruling F2; error dari
  `parse_player_response` jelas dan dibungkus `fallback_err` di `api.rs`. Bukan temuan.

## 5. Daftar periksa (checklist) terhadap pertanyaan tugas

| Pertanyaan | Jawaban |
|---|---|
| TTL konsisten (home 3600 / search 300 / audio tidak di-cache)? | Ya — B1, B2 |
| Eviksi 10 MB benar? | Ya — B3 (catatan M4, M8) |
| Fallback hanya untuk error yang memenuhi syarat (bukan 400/404/429)? | Ya pada jalur non-JSON; **tidak** pada 403/5xx ber-body JSON — C1 |
| `fallback_active` di-reset saat ytapi pulih? | Ya, pada sukses jaringan primer — B6 (catatan M1, M3) |
| Hasil fallback tidak ditulis ke cache? | Ya — B5 |
| Celah lain? | C2 (tabrakan kunci), C3 (cache rusak = gagal keras), M7 (kunci mood tanpa browse_id) |

## 6. Rekomendasi prioritas

1. **Perbaiki C1 dulu** — ini satu-satunya celah yang mematikan fitur fallback pada kondisi
   yang justru menjadi alasan fallback ada. Tambah tes mock: 403 dan 500 dengan body JSON
   (`{"success":false,"error":"..."}`) harus tetap memicu fallback.
2. **Perbaiki C3** — perlakukan cache rusak sebagai miss (+ tulis atomik bila murah).
3. **Perbaiki C2** — kunci cache berbasis hash/encoding injektif; tambah tes tabrakan
   (`"a b"` vs `"a_b"` harus file berbeda).
4. **Putuskan M1/M3** — apakah cache hit boleh me-reset `fallback_active`, dan apakah
   `clear_fallback` perlu diekspos ke Kotlin.
5. **Perbaiki M7** — sertakan `browse_id` dalam kunci cache `mood` (satu baris).
