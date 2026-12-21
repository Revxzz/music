# Review Error-Handling — Rust Core (RUST4)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal review:** 2026-12-21 (02:00 WIB)
- **Ruang lingkup:** baca-saja, `core/src/*.rs` (2.410 baris: `api.rs`, `body_limit.rs`,
  `bridge.rs`, `cache.rs`, `lib.rs`, `local.rs`, `models.rs`). Tidak ada kode diubah,
  tidak ada Gradle dijalankan, tidak ada commit.
- **Metode:** baca penuh ketujuh file; grep `unwrap` / `expect` / `panic!` / `todo!` /
  `let _ =`; lacak setiap varian `Error` dari sumber sampai ke `BridgeError` dan
  pemakaian Kotlin (`BridgeException`, `RustAudioSource.kt`, `PlayerRepository.kt`,
  `*ViewModel.kt`). Klaim test Rust (`cargo test` 115/0/18, clippy 0 warning)
  dikutip dari konteks tugas, **tidak** diverifikasi ulang di sini (tidak ada
  `cargo test` dijalankan).
- **Verdict singkat:** fondasi error-handling **kuat dan sadar-risiko** — hampir semua
  jalur kegagalan mengembalikan `Result`, `success:false` ditolak di dua lapis,
  retry/deadline/batas-body diterapkan konsisten di jalur ytapi. Ditemukan
  **0 panic yang dapat dipicu dari input normal**, **1 `unwrap()` yang terbukti aman**,
  **7 celah** (2 berdampak ke pengguna, 5 internal/laten) dan **8 hal meragukan**.

---

## 1. Peta error: dari sumber ke Kotlin

### 1.1 `enum Error` — `core/src/models.rs:361-372`

| Varian | Dibuat di | Arti |
|---|---|---|
| `Http(u16)` | `api.rs:306`, `local.rs:180` | status non-2xx yang bodinya bukan JSON `ApiError` |
| `Api(ApiError)` | `models.rs:448-461` (`check_success`), `models.rs:467-477` (`envelope`), `models.rs:420-444` (`require_https_url`), `api.rs:191-199` (deadline), `api.rs:92-97` (`fallback_err`), `body_limit.rs:45-53`, `local.rs:831-919` (player) | semua error "terjemahan" + deadline + body-terlalu-besar + fallback gabungan |
| `Json(serde_json::Error)` | `From` di `models.rs:393-397`, semua `serde_json::from_str/from_value` dengan `?` | JSON tidak bisa di-parse / field wajib hilang |
| `Network(reqwest::Error)` | `From` di `models.rs:400-404`, `api.rs:262`, `local.rs:146-193` | gagal kirim/terima, timeout, TLS, DNS |
| `RateLimited { retry_after_secs }` | `api.rs:300-303` | 429 setelah semua retry habis |

`Display` (`models.rs:375-389`) lengkap dan membedakan tiap varian; `source()` benar
untuk `Json`/`Network` (`models.rs:391-399`). `From<serde_json::Error>` dan
`From<reqwest::Error>` ada, sehingga `?` tidak pernah menelan error diam-diam.

### 1.2 Pemetaan ke Kotlin — `core/src/bridge.rs:17-44`

| `Error` | `BridgeError` | Payload sampai ke Kotlin? |
|---|---|---|
| `Http(s)` | `Http(u16)` | ✅ status utuh |
| `Api(e)` | `Api(String)` | ⚠️ **hanya `e.message`; `e.status` DIBUANG** (lihat Celah C-1) |
| `Json(e)` | `Json(String)` | ✅ string error serde (bahasa Inggris, teknis) |
| `Network(e)` | `Network(String)` | ✅ string error reqwest (bahasa Inggris, teknis) |
| `RateLimited { retry_after_secs }` | `RateLimited(Option<u64>)` | ✅ `Retry-After` utuh |

Semua 14 method `MusicToday` di `bridge.rs:59-164` meneruskan error dengan `?`
(`Ok(self.client.x()? )`) — tidak ada yang menelan error di bridge. Konstruktor
`new()` / `new_with_cache()` (`bridge.rs:53-76`) juga meneruskan kegagalan
`YtapiClient::new()`.

**Namun `BridgeError` punya dua lapis pesan yang berbeda nasibnya:**

- `#[error(...)]` di `bridge.rs:20-30` (`"HTTP {0}"`, `"API error: {0}"`,
  `"rate limited (429), retry after {0:?}s"`) **tidak pernah sampai ke Kotlin**:
  binding UniFFI yang digenerasi mensintesis `message` sendiri sebagai
  `"v1=${v1}"` (terbukti di
  `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2950-2995`).
  Jadi yang dilihat Kotlin adalah `Http.message == "v1=404"`,
  `RateLimited.message == "v1=30"`, `Api.message == "v1=<isi pesan>"`.
- Satu-satunya kode Kotlin yang memakai `BridgeException` secara tipikal adalah
  `RustAudioSource.kt:85` (hanya `Network` → `IOException`); `PlayerRepository.kt:235-240`
  (`errorMessageFor`) memetakan **semua** error ke 3 pesan generik Indonesia dan
  membuang `RateLimited`/`retry_after_secs` maupun pesan `Api` yang spesifik.
- ViewModel detail (`AlbumViewModel.kt:59-62`, `PlaylistViewModel.kt:59-62`,
  `ArtistViewModel.kt:77`, `MoodsViewModel.kt:64-86`, `LibraryViewModel.kt:78-114`)
  menampilkan mentah `"Gagal memuat album: ${e.message}"` — untuk `BridgeException`
  hasilnya harfiah `"Gagal memuat album: v1=404"` / `"v1=missing field 'id' …"`.
  Pesan Rust yang sudah bagus (lihat §5) rusak di lapis presentasi Kotlin.
  Ini **bukan** bug Rust, tapi celah di kontrak Rust→Kotlin (Celah C-2).

---

## 2. BENAR — yang sudah tepat (dengan bukti)

### B-1. `success:false` pada HTTP 200 ditolak, dua lapis
- `api.rs:275-281` (`get_json_deadline`): setiap respons 2xx di-parse ke `Value`
  lalu `check_success(&value)?` **sebelum** dikembalikan ke pemanggil.
- `models.rs:448-461` (`check_success`): hanya `success` yang eksplisit `false`
  yang error; field `success` yang hilang diperlakukan OK (terdokumentasi, benar
  karena tidak semua endpoint mengirimkannya); pesan memakai `error` envelope
  bila ada, fallback `"API returned success:false"`, `status` envelope ikut dibawa.
- Parser turunan mengulang cek yang sama (`parse_home`/`parse_search`/`envelope`/
  `parse_download`, `models.rs:466-477, 480-503, 571-575`) — redundan tapi
  konsisten, dan mencegah pemakaian langsung parser tanpa cek.
- Tes: `core/tests/success_flag.rs` (4 tes).

### B-2. Retry/backoff 429/5xx benar dan berbatas
- `api.rs:28-35`: `DEFAULT_MAX_RETRIES = 3`, base 500 ms, `MAX_BACKOFF_MS = 5_000`.
- `api.rs:290-299`: hanya 429 dan 5xx yang di-retry; 4xx **tidak pernah** di-retry.
- `api.rs:204-214` (`backoff_wait`): eksponensial `base << attempt` (dibatasi
  `attempt.min(10)` — tidak bisa overflow shift), `Retry-After` (detik) menimpa
  hitungan, keduanya di-cap 5 detik. `saturating_mul` dipakai — tidak overflow.
- `api.rs:300-303`: setelah retry habis, 429 menjadi `Error::RateLimited`
  dengan `retry_after_secs` dari header (parsing header gagal → `None`, tidak
  crash — `api.rs:264-268` memakai `.ok()` berantai).
- Tes: `core/tests/retry.rs` (4 tes).

### B-3. Deadline operasi: 30 dtk umum, 20 dtk audio, 15 dtk per-attempt
- Konstanta `api.rs:39,48,51`: `PER_ATTEMPT_TIMEOUT_SECS = 15`,
  `DEFAULT_OPERATION_DEADLINE_SECS = 30`, `AUDIO_OPERATION_DEADLINE_SECS = 20`.
- `api.rs:227-324` (`get_json_deadline`): deadline diperiksa **sebelum** tiap
  attempt (`api.rs:236-239`); attempt dibatasi `min(15 dtk, sisa)` (`api.rs:247-248`);
  backoff tidak pernah tidur melewati deadline (`api.rs:291-295`).
- `api.rs:259-261`: timeout pada attempt yang *deadline-bound* dilaporkan sebagai
  `deadline_err`, bukan `Network` — klasifikasi benar.
- `deadline_err` (`api.rs:191-199`): pesan Indonesia jelas
  (`"batas waktu operasi 30 detik terlampaui — server terlalu lambat, coba lagi"`),
  sengaja `Api` status 0 sehingga **tidak** fallback-eligible (komentar menjelaskan
  alasannya: jangan bakar waktu di jalur Lokal setelah ytapi lambat).
- `audio()` memakai deadline 20 dtk (`api.rs:403-423`); `home/search/song/lyrics/
  detail/download` memakai 30 dtk.
- Tes: `core/tests/operation_deadline.rs` (4 tes).

### B-4. Batas body 10 MB diterapkan di semua jalur JSON jaringan
- `body_limit.rs:36`: `MAX_RESPONSE_BODY_BYTES = 10 MiB`; baca streaming 8 KB
  per chunk dengan hitungan byte sendiri (`body_limit.rs:61-85`); `Content-Length`
  sengaja diabaikan (alasan keamanan didokumentasi); berhenti segera saat melewati
  batas; ambang tepat-batas lolos, 1 byte lebih ditolak.
- Dipakai di `api.rs:274` (semua GET ytapi) **dan** `local.rs:176` (semua POST
  Innertube). Error-nya `Api` status 0 → tidak fallback-eligible (sengaja,
  `body_limit.rs:38-44`) dan pesan Indonesianya jelas (`body_limit.rs:45-53`).
- Pengecualian yang didokumentasi dan benar: unduhan audio/stream itu sendiri dan
  baca cache lokal memang tidak dibatasi (`body_limit.rs:28-34`).
- Tes: `core/tests/response_size_limit.rs` (6 tes).

### B-5. Fallback ytapi → Lokal: eligible-set tepat, error gabungan informatif
- `fallback_eligible` (`api.rs:78-85`): hanya `Network` dan `Http(403 | 5xx)`.
  400/404/429/JSON **tidak** difallback — benar, fallback tidak akan memperbaikinya.
- `fallback_err` (`api.rs:88-97`): menggabungkan **kedua** error
  (`"ytapi tidak tersedia ({primary}); jalur Lokal juga gagal: {local_err}"`)
  — error primer tidak hilang.
- Hanya `home()`/`search()`/`audio()` yang punya fallback (`api.rs:348-374, 403-423`),
  sesuai cakupan Task 8; method lain gagal terus-terang tanpa fallback
  (lihat M-6 untuk implikasinya).
- Flag `fallback_active` di-reset tiap sukses primer (`api.rs:177-182, 282-284`)
  dan di-set hanya saat fallback sukses (`api.rs:173-175`) — tidak sticky.
- Tes: `core/tests/local_fallback.rs`, `core/tests/fallback_flag.rs`.

### B-6. Validasi URL https (S-05) di jalur ytapi
- `require_https_url` (`models.rs:420-444`): cek leksikal `https://` + host
  tak-kosong + tolak spasi/kontrol; URL dipotong 80 karakter di pesan error
  agar log tidak dibanjiri.
- Diterapkan di `parse_audio` (`models.rs:508-515`, `best.url` kosong **dan**
  non-https ditolak) dan `parse_download` (`models.rs:591-597`, `download.url`
  dan `proxyUrl`).
- `https_only(true)` di client builder bila base https (`api.rs:103-115`,
  `local.rs:125-139`).

### B-7. Field kunci wajib (bug M6) — gagal parse lebih baik dari data bisu
- `MusicItem.id/title`, `SongDetail.id/title`, `AudioFormat.itag/url`,
  `AlbumDetail/ArtistDetail/PlaylistDetail.id/title/url`, `Mood.name/browse_id/
  params` **tanpa** `#[serde(default)]` (`models.rs:38-64, 114-143, 206-274`) —
  field hilang → `Error::Json`, bukan string kosong yang lolos ke ExoPlayer.
- `parse_audio` menolak `best.url` kosong; `parse_download` menolak daftar
  format kosong (`models.rs:598-604`); `envelope()` melaporkan key yang hilang
  **dengan nama** (`models.rs:467-477`).

### B-8. Cache: gagal-tulis tidak menggagalkan panggilan; baca rusak → jaringan
- `api.rs:343`: `let _ = cache.put(...)` — best-effort, didokumentasi
  (`api.rs:341-342`); `put()` sendiri **mengembalikan** error-nya, bukan menelan
  (`cache.rs:66-72`, komentar bug M8 eksplisit).
- `cache.rs:51-63` (`get`): metadata/mtime/baca gagal → `None` → ambil jaringan;
  TTL kedaluwarsa → `None`. Arah gagalnya aman.
- Kunci cache disanitasi ke `[A-Za-z0-9_-]` (`cache.rs:40-50`); eviksi melindungi
  entri yang baru ditulis (`cache.rs:75-110`).

### B-9. Parser Lokal toleran tanpa panic
- Semua helper (`obj`/`arr`/`s`/`u`, `local.rs:262-289`) mengembalikan `Option`;
  field hilang → dilewati/default, bukan crash. Shelf tak-dikenal dilewati
  (`local.rs:692-750`); `parse_duration_str` (`local.rs:386-397`) mengembalikan
  `None` untuk format aneh.
- `parse_player_response` (`local.rs:831-919`): `playabilityStatus != "OK"`
  → error `"player: {status}: {reason}"`; `streamingData` hilang → error
  Indonesia jelas; tidak ada format audio → error jelas; format
  `signatureCipher` (tanpa URL) dilewati, bukan dipakai (`local.rs:861-865`).

### B-10. Tidak ada `unwrap`/`expect`/`panic!`/`todo!` yang berbahaya
Hasil grep seluruh `core/src/*.rs`: **nol** `expect`, `panic!`, `todo!`,
`unimplemented!`. Satu-satunya `unwrap()` ada di `local.rs:890` (lihat §4).
Sisanya `unwrap_or`/`unwrap_or_default`/`unwrap_or_else` — semuanya pada
`Option` dengan default yang aman.

---

## 3. MERAGUKAN — perlu keputusan / verifikasi lanjut

### M-1. Error jaringan (termasuk timeout) TIDAK PERNAH di-retry di Rust
`api.rs:227-324`: retry hanya terjadi untuk **respons** 429/5xx. Kegagalan
`send()` — DNS gagal, koneksi di-reset, TLS gagal, timeout 15 dtk pada attempt
yang *tidak* deadline-bound — langsung `return Err(e.into())` (`api.rs:262`)
tanpa satu pun percobaan ulang. Padahal putusnya jaringan sesaat adalah kasus
retry paling umum di HP, dan deadline 30 dtk masih memberi ruang 1–2 attempt
tambahan. Kotlin hanya me-retry `IOException` sekali dan **hanya** untuk audio
(`PlayerRepository.kt:334-344`, `fetchAudio`); home/search/detail tidak di-retry
di sisi mana pun. **Rekomendasi:** retry `Error::Network` yang bersifat
sementara (timeout, reset) 1–2× dalam sisa deadline, atau dokumentasikan
sebagai keputusan sadar.

### M-2. Cache rusak meracuni panggilan sampai TTL habis
`api.rs:328-346` (`get_cached_q_ttl`): isi cache yang berhasil dibaca tapi
gagal di-parse (`serde_json::from_str(&body)?`, `api.rs:334`) langsung menjadi
`Error::Json` — **tanpa** menghapus/mengabaikan entri rusak itu dan **tanpa**
fallback ke jaringan. Karena `put()` memakai `fs::write` langsung
(`cache.rs:66-72`, bukan tulis-atomik tmp+rename), crash/mati-lampu di tengah
tulis dapat meninggalkan file setengah-jadi; akibatnya home gagal selama
maks. 1 jam (`CACHE_TTL_SECS`, `api.rs:20`) dan search 5 menit, dan error
`Json` itu juga bukan `fallback_eligible` sehingga jalur Lokal tidak pernah
dicoba. **Rekomendasi:** saat parse cache gagal, hapus entri itu dan lanjut
ke jaringan.

### M-3. Jalur Lokal (Innertube) tanpa retry, tanpa deadline operasi
`local.rs:146-193` (`post`): satu percobaan, tanpa retry 429/5xx, tanpa
backoff, tanpa deadline total — hanya timeout 15 dtk per request
(`local.rs:135`). `audio()` mencoba 2 profil berurutan (`local.rs:228-253`),
jadi worst-case **2 × 15 dtk = 30 dtk** sebelum error kembali — melampaui
deadline audio 20 dtk yang dijanjikan `api.rs:51`, dan `fallback_err` baru
dibentuk setelah itu. `home()`/`search()` Lokal juga bisa menggantung 15 dtk
penuh setelah ytapi sudah menghabiskan deadline-nya. **Rekomendasi:** beri
`LocalClient::post` deadline sisa (mis. 10 dtk) atau minimal retry 429 sekali.

### M-4. Respons Lokal kosong = sukses diam-diam
`parse_home_response` (`local.rs:692-750`) dan `parse_search_response`
(`local.rs:752-812`) selalu `Ok(...)`, bahkan bila **semua** shelf gagal
diparse (mis. Innertube mengubah format): hasilnya `HomeResponse { success:
true, sections: [] }`. Di Kotlin, `HomeViewModel` hanya mengecek `success`
dan `sections.isEmpty()` → tampil `Empty` tanpa pesan error dan tanpa tombol
coba-lagi yang bermakna; pengguna mengira beranda memang kosong. Untuk
search, hasil kosong memang sah (tidak ada yang cocok), tapi untuk home,
0 section dari server yang merespons 200 adalah anomali. **Rekomendasi:**
kembalikan error bila `sections` kosong pada home Lokal (atau tandai
`success: false`).

### M-5. `success` hilang = Rust "OK", Kotlin "Error" (inkonsistensi kontrak)
`HomeResponse.success` punya `#[serde(default)]` (`models.rs:88-97`): bila
ytapi menghilangkan field `success` tapi mengirim `sections`, Rust
mengembalikan `Ok` dengan `success == false`. `HomeViewModel.kt:85` mengecek
`!response.success` → menampilkan Error **padahal datanya ada**.
`check_success` (`models.rs:448-461`) memang mendokumentasikan "hilang =
OK", tapi Kotlin tidak sepakat. Jalur Lokal menutupi ini dengan selalu
mengisi `success: true` (`local.rs:746-749, 806-812`). **Rekomendasi:**
samakan — isi `success = true` di `parse_home`/`parse_search` bila field
hilang dan parse berhasil, atau ubah Kotlin agar tidak mengandalkan flag itu.

### M-6. Sembilan method tanpa fallback — sadar, tapi pengguna merasakan
`explore()`, `charts()`, `song()`, `lyrics()`, `album()`, `artist()`,
`playlist()`, `moods()`, `mood()`, `download()` (`api.rs:377-486`,
`bridge.rs:106-164`) tidak punya fallback Lokal. Sesuai cakupan Task 8
(home/search/audio), tapi konsekuensinya: saat ytapi mati total, halaman
detail/album/lirik gagal total sementara beranda tetap jalan lewat Lokal —
pengalaman yang membingungkan. Bukan bug; catat sebagai batas cakupan yang
perlu diputuskan (perluas fallback vs. terima).

### M-7. Pesan error `Api` bisa kosong
`ApiError.message` punya `#[serde(default)]` (`models.rs:355-360`): bodi
error non-2xx seperti `{"status": 400}` tanpa field `error` di-parse menjadi
`Error::Api` dengan **pesan kosong** (`api.rs:303-305`). Sampai ke Kotlin
sebagai `Api("")` → ViewModel menampilkan `"Gagal memuat album: v1="`.
`check_success` sudah punya fallback `"API returned success:false"`
(`models.rs:453`) — pola yang sama tidak diterapkan di jalur ini.
**Rekomendasi:** bila pesan kosong, isi `"API error {status}"` / pesan
default Indonesia.

### M-8. Dua `let _ =` yang menyembunyikan kegagalan infrastruktur (dapat diterima, tapi bisu)
- `cache.rs:28`: `let _ = fs::create_dir_all(&dir)` — bila direktori cache
  gagal dibuat (penyimpanan penuh/read-only), kegagalan tidak pernah
  dilaporkan; aplikasi diam-diam berjalan tanpa cache selamanya, dan
  `MusicToday::new_with_cache` (`bridge.rs:69-76`) tidak punya cara
  melaporkan ini (konstruktor `FileCache::new` tidak mengembalikan `Result`).
- `api.rs:343`: `let _ = cache.put(...)` — disengaja dan didokumentasi
  (best-effort), tapi dikombinasikan dengan M-2: tulis yang gagal sebagian
  tidak terdeteksi sampai dibaca kembali sebagai cache rusak.
Keduanya sesuai desain best-effort cache; yang hilang hanya observabilitas
(log/metrics). Bukan alasan mengubah perilaku.

---

## 4. CELAH — jalur error yang hilang / ditelan / tidak sampai ke pengguna

### C-1. `Error::Api.status` dibuang saat menyeberang ke Kotlin (dampak: sedang)
`bridge.rs:32-44` (`From<Error> for BridgeError`): `Error::Api(e)` hanya
mengambil `e.message`; `e.status` hilang. Akibatnya Kotlin **tidak bisa
membedakan** 400 (permintaan salah) dari 404 (tidak ditemukan) dari 500,
dan tidak bisa membedakan error API sungguhan dari error sintetis ber-status
0 (deadline `api.rs:191-199`, body-terlalu-besar `body_limit.rs:45-53`,
`fallback_err` `api.rs:88-97`, S-05 `models.rs:420-444`). Padahal
`Display` Rust (`models.rs:377`) sudah menulis `"API {status}: {message}"`
— `From` ini tidak memakainya. **Rekomendasi:** sertakan status, mis.
`BridgeError::Api` membawa pesan `"API {status}: {message}"` atau tambah
field status (perubahan ini mengubah binding — perlu regenerasi `.so`/Kotlin).

### C-2. Pesan Rust yang bagus tidak pernah tampil ke pengguna (dampak: tinggi, sisi Kotlin)
Seperti di §1.2: `#[error]` `BridgeError` tidak dipakai binding generik
(`message == "v1=..."`), dan tidak ada pemeta `BridgeException` → pesan
Indonesia di Kotlin kecuali `errorMessageFor` (`PlayerRepository.kt:235-240`)
yang justru **membuang semua detail** (termasuk `RateLimited` dan
`retry_after_secs`). Konsekuensi konkret yang terverifikasi:
- Detail/album/playlist/artis/mood: `"Gagal memuat album: v1=404"`,
  `"v1=missing field 'id' at line 1 column …"` (bahasa Inggris teknis).
- Pemutaran: semua kegagalan Rust tampil sebagai 1 dari 3 kalimat generik;
  pengguna yang kena rate-limit tidak diberi tahu "coba lagi dalam X detik"
  padahal `retry_after_secs` sudah dibawa sampai Kotlin.
Perbaikan ada di sisi Kotlin (pemeta pesan per-varian + pakai `v1` dengan
benar); dari sisi Rust, yang bisa dilakukan adalah C-1 dan memastikan pesan
`Api` selalu bermakna (M-7).

### C-3. `RateLimited.retry_after_secs` tidak dipakai siapa pun (dampak: sedang)
Nilai diteruskan dengan benar sampai Kotlin (`bridge.rs:29,39`), tapi grep
seluruh `app/src/main/java` (di luar binding generik) tidak menemukan satu
pun pemakaian `RateLimited` / `retryAfter`: tidak ada penjadwalan retry
otomatis, tidak ada hitung-mundur, tidak ada pesan "coba lagi dalam N detik".
Rate-limit hanya tampil sebagai error generik. Nilai yang sudah dihitung
dengan benar di Rust (`api.rs:264-268, 300-303`, hormat `Retry-After`)
terbuang di ujung. **Rekomendasi (Kotlin):** tangkap `RateLimited`,
tampilkan pesan dengan detiknya, dan/atau retry otomatis setelah
`retry_after_secs`.

### C-4. URL audio jalur Lokal tidak divalidasi https — inkonsistensi S-05 (dampak: rendah)
`parse_audio` (ytapi) menolak `best.url` non-https (`models.rs:508-515`),
tapi `parse_player_response` (Lokal) **tidak** memanggil `require_https_url`
(`local.rs:831-919`): URL `http://` dari Innertube akan lolos ke ExoPlayer.
Dalam praktik URL Innertube adalah https, tapi jaminan S-05 ("player tidak
pernah fetch stream cleartext") hanya ditegakkan di satu dari dua jalur yang
menghasilkan stream. **Rekomendasi:** panggil `require_https_url` untuk
`best.url` di `parse_player_response` juga.

### C-5. `itag` hilang menjadi 0, bukan dilewati (dampak: rendah)
`local.rs:867`: `itag: u(f, "itag").unwrap_or(0) as u32`. Format audio tanpa
`itag` mendapat `itag = 0` — nilai yang bukan itag valid — dan tetap bisa
terpilih sebagai `best`. Di jalur ytapi, `AudioFormat.itag` wajib ada
(`models.rs:137-143`, bug M6) sehingga format seperti itu gagal parse;
di jalur Lokal ia lolos diam-diam. **Rekomendasi:** lewati format tanpa
`itag` (seperti format tanpa URL di `local.rs:861-865`).

### C-6. Kunci cache bisa bertabrakan antar query berbeda (dampak: rendah)
Sanitasi kunci di `cache.rs:40-50` memetakan **semua** karakter non-alfanumerik
menjadi `'_'`: query search `"a b"` dan `"a_b"` (dan `"a-b"` vs `"a_b"` — tanda
`-` dipertahankan, tapi spasi vs underscore bertabrakan) berbagi satu file
cache. Akibatnya hasil search yang salah bisa ditampilkan untuk query lain
dalam TTL 300 dtk. Perlu dicatat `filter` sudah dibedakan di kunci
(`api.rs:379`, `search:<q>:<filter>`), jadi tabrakan hanya antar query yang
berbeda setelah sanitasi. **Rekomendasi:** hash kunci (mis. sertakan panjang
atau hash sederhana) atau petakan `' '` ke urutan escape yang berbeda dari `'_'`.

### C-7. `parse_error` mati di produksi; error envelope tanpa `error` jadi `Json`
`models.rs:624-626` (`parse_error`) hanya dipakai tes
(`core/tests/api_parsing.rs:120`) — tidak ada pemanggil produksi. Bukan
celah perilaku, tapi penanda: tidak ada jalur produksi yang memakai parser
error khusus; semua mengandalkan `ApiError` generik. Terkait M-7: bodi error
yang tidak berbentuk `{"error": "..."}` (mis. `{"message": "..."}` dari
proxy/CDN) gagal di-parse sebagai `ApiError`? — tidak: field `message` di
`ApiError` di-rename dari `"error"` (`models.rs:355-360`), jadi
`{"message": "..."}` **tidak** terbaca; hasilnya `Api("")` (M-7) atau, bila
bentuknya bukan objek, jatuh ke `Http(status)` (`api.rs:303-306`) dan pesan
asli hilang. **Rekomendasi:** terima juga field `"message"` sebagai alias
di `ApiError`.

---

## 5. PANIC — audit

| Lokasi | Konstruksi | Penilaian |
|---|---|---|
| `local.rs:890` | `audio.into_iter().next().unwrap()` | **Aman (terbukti).** Tepat di atasnya `local.rs:878-884` mengembalikan error bila `audio.is_empty()`; `sort_by` di antaranya tidak mengubah panjang. Rapuh terhadap edit masa depan (bila cek dihapus, panic) — pertimbangkan `ok_or_else` eksplisit, tapi hari ini bukan bug. |
| `local.rs:247-252` | `last_err.unwrap_or_else(...)` | **Aman.** Loop `0..2` selalu berjalan 2× dan tiap iterasi yang gagal mengisi `last_err`; fallback closure tidak pernah tercapai, hanya penahan kompilator. |
| `local.rs:386-397` | `parse_duration_str`: `secs = secs * 60 + p.parse::<u64>().ok()?` | **Meragukan — overflow aritmetik.** `p` hanya digit (`local.rs:389-392` memvalidasi), tapi `"99999999999999999999:59"` lolos validasi digit lalu `parse::<u64>()` gagal → `None` (aman). Namun `"18446744073709551615:59"`? `parse` sukses untuk segmen pertama (u64::MAX), lalu `secs * 60` overflow: **panic di build debug** (overflow-checks aktif), wrap diam-diam di release. Input datang dari server, bukan pengguna, tapi tetap jalur panic yang bisa dipicu data server. **Rekomendasi:** pakai `checked_mul`/`checked_add` atau `saturating_*`. |
| `api.rs:211` | `1u64 << attempt.min(10)` | **Aman.** Shift dibatasi 10. |
| `models.rs:341` | `bitrate_kbps.unwrap_or(u32::MAX).abs_diff(71)` | **Aman.** `abs_diff` tidak overflow. |
| `models.rs:128-131` | `now_unix_secs().unwrap_or(0)` | **Aman.** Jam yang rusak → 0, bukan panic. |
| `local.rs:408-427` | `iso8601_utc` (aritmetika Hinnant) | **Aman** untuk input u64 wajar; pembagian i64 dengan pembilang negatif ditangani (`z - 146096` sebelum bagi). |
| `body_limit.rs:74` | `buf.len() + n > limit_bytes` | **Aman.** `buf.len()` ≤ batas + 8 KB. |
| Lainnya | semua `unwrap_or`/`unwrap_or_default`/`map_or` | **Aman** — default eksplisit, tidak ada panic. |

**Kesimpulan panic:** tidak ada panic yang dapat dipicu dari input normal /
respons API yang wajar. Satu-satunya kandidat adalah overflow di
`parse_duration_str` (`local.rs:386-397`) dengan durasi raksasa dari server.

---

## 6. Bahasa pesan error — audit

Pesan yang **sudah Indonesia / dimengerti pengguna** (sampai ke Kotlin sebagai
`Api(...)`, bila tidak dirusak `v1=` — lihat C-2):

| Pesan | Lokasi |
|---|---|
| `"batas waktu operasi 30 detik terlampaui — server terlalu lambat, coba lagi"` | `api.rs:191-199` |
| `"ytapi tidak tersedia (…); jalur Lokal juga gagal: …"` | `api.rs:88-97` |
| `"respons server melebihi batas 10 MB (… byte) — ditolak agar tidak membanjiri memori"` | `body_limit.rs:45-53` |
| `"gagal membaca respons server: …"`, `"respons server bukan UTF-8 valid: …"` | `body_limit.rs:61-85` |
| `"player: tidak ada streamingData"`, `"player: tidak ada stream audio"` | `local.rs:831-919` |
| `"{field} bukan https (ditolak S-05): …"` | `models.rs:420-444` |
| `"download response has no available formats"` — **Inggris** | `models.rs:598-604` |

Pesan yang **masih Inggris/teknis** dan bisa sampai ke pengguna lewat
ViewModel detail (C-2):

- `Display` Rust: `"HTTP 404"`, `"JSON: missing field 'id' …"`,
  `"network: error sending request …"`, `"rate limited (429), retry after 30s"`
  (`models.rs:375-389`) — benar sebagai log, kurang sebagai UI.
- `check_success` fallback `"API returned success:false"` (`models.rs:453`);
  `"missing key 'song' in response"` (`models.rs:467-477`);
  `"audio response has an empty best.url"` (`models.rs:508-515`);
  pesan `reason` Innertube apa adanya (`local.rs:836-847`, Inggris dari YouTube,
  mis. `"LOGIN_REQUIRED"` — ini sudah diputuskan sebagai keterbatasan yang
  diterima, F2).
- Pesan error `reqwest`/`serde_json` mentah (Inggris) di `Network`/`Json`.

Tidak ada pesan error yang membocorkan secret/token/keystore; satu-satunya
data yang disisipkan ke pesan adalah potongan URL ≤80 karakter
(`models.rs:437-441`) dan status HTTP.

---

## 7. Worst-case waktu sebelum pengguna mendengar error (jalur ytapi)

| Operasi | Hitungan | Total |
|---|---|---|
| home/search (ytapi saja) | deadline 30 dtk | ≤ ~30 dtk (+ overrun 1 request in-flight) |
| audio (ytapi saja) | deadline 20 dtk | ≤ ~20 dtk |
| home/search/audio (ytapi gagal → Lokal) | deadline ytapi + 15 dtk Lokal (tanpa deadline, M-3) | ≤ ~45 dtk / audio ≤ ~50 dtk (2×15 dtk Lokal) |
| 429/5xx | 4 attempt × ≤15 dtk + backoff ≤5 dtk, dipotong deadline | ≤ deadline |

Worst-case gabungan melebihi janji deadline karena jalur Lokal tidak
mengenal deadline (M-3). Di luar itu, deadline ditegakkan dengan benar.

---

## 8. Rekomendasi prioritas

**P0 — sebelum rilis (berdampak ke pengguna):**
1. **(Kotlin, didukung Rust C-1)** Sertakan `status` di `BridgeError::Api`
   dan buat pemeta `BridgeException` → pesan Indonesia di Kotlin yang memakai
   `v1` dengan benar; tampilkan `RateLimited` sebagai "Terlalu banyak
   permintaan, coba lagi dalam N detik" (C-2, C-3).
2. **(Rust)** Saat parse cache gagal, hapus entri rusak dan lanjut ke jaringan
   (M-2); idealnya tulis cache atomik (tmp + rename).
3. **(Rust)** Beri deadline sisa pada `LocalClient::post` agar fallback tidak
   melampaui deadline operasi (M-3).

**P1 — perbaikan Rust langsung:**
4. Retry error jaringan sementara 1–2× dalam sisa deadline (M-1).
5. `checked_mul`/`saturating_mul` di `parse_duration_str` (`local.rs:386-397`).
6. `require_https_url` untuk `best.url` Lokal (C-4); lewati format tanpa
   `itag` (C-5).
7. Pesan default bila `ApiError.message` kosong; terima field `"message"`
   sebagai alias (M-7, C-7).
8. Samakan makna `success` hilang antara Rust dan Kotlin (M-5); error bila
   home Lokal menghasilkan 0 section (M-4).

**P2 — hygiene:**
9. Kunci cache anti-tabrakan (hash/escape) (C-6).
10. Ganti `unwrap()` di `local.rs:890` dengan `ok_or_else` agar tahan terhadap
    edit masa depan; pertimbangkan log saat `create_dir_all` cache gagal (M-8).
11. Hapus atau tandai `parse_error` (`models.rs:624-626`) bila memang hanya
    untuk tes.

---

## 9. Catatan batas review

- Kotlin **tidak dieksekusi** (353 `@Test`, 0 dieksekusi; Gradle blokir total —
  tidak dijalankan, tidak didiagnosis, sesuai tugas). Semua klaim Kotlin di
  atas berasal dari baca statis file `.kt` dan binding generik.
- `cargo test` / `clippy` tidak dijalankan ulang; status 115/0/18 dikutip
  dari konteks tugas.
- Tidak ada file lain yang ditulis/diubah; laporan ini satu-satunya output.
