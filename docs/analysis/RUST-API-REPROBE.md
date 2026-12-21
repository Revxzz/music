# Re-Probe API ytapi — Laporan Worker RUST2

- **Tanggal/waktu probe:** 2026-12-21 02:00–02:10 WIB (2026-12-20 19:00–19:10 UTC)
- **Worker:** RUST2 (Rust — probe ulang API ytapi live)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Base URL:** `https://ytapi.apime.cyou`
- **Metode:** `curl` langsung dengan User-Agent browser
  (`Mozilla/5.0 (Linux; Android 13; Pixel 7) ... Chrome/120.0.0.0 Mobile Safari/537.36`)
  + `Accept: application/json`, timeout 25 dtk per request. Respons mentah disimpan di
  `/tmp/reprobe/*.body` (bukan di repo).
- **Yang TIDAK dilakukan:** `scripts/probe_api.py` / `scripts/probe-api.sh` TIDAK dijalankan,
  karena skrip itu menimpa `docs/api-samples/*.json` — dan tugas ini melarang menimpa sampel.
  Sampel harus stabil, jadi probe ini hanya-baca terhadap repo. Tidak ada kode diubah,
  tidak ada Gradle dijalankan, tidak ada file lain ditulis.
- **Pembanding:** `docs/API-CONTRACT.md` + `docs/api-samples/*.json` (sampel Task 1, 2026-12-20).
  Perbandingan dilakukan per endpoint: status HTTP, kunci top-level, dan skema
  (tipe tiap field, termasuk null vs non-null) secara rekursif; untuk `audio`, `song`,
  `lyrics`, dan `download_v3` juga dibandingkan nilai field kuncinya.

## Ringkasan hasil

| Kategori | Jumlah |
|---|---|
| Endpoint utama diprobe | 15 (14 JSON + 1 stream Range) |
| HTTP 200 (JSON) | 14 dari 14 |
| Stream Range | 502 pada percobaan pertama, **206 pada retry** (transien, lihat §4) |
| Edge case (error 400, sesuai kontrak) | 5 dari 5 identik dengan sampel |
| Endpoint tanpa perubahan skema | 12 dari 14 JSON |
| Endpoint DENGAN perubahan skema/nilai | 2 (`audio`, `song`) |
| Temuan kritis (breaking untuk Rust) | 1 (`/api/music/audio`, `itag: null`) |

**Kesimpulan satu kalimat:** API ytapi masih hidup dan 12 dari 14 endpoint JSON tidak berubah,
tetapi **sumber stream audio sudah berganti total** (YouTube Innertube → SnapYT MP3),
dan perubahan itu **memecahkan parsing Rust `parse_audio` saat ini** — `track.best.itag`
kini `null`, padahal `AudioFormat.itag: u32` wajib diisi.

## 1. Tabel per endpoint

Lagu uji tetap sama seperti Task 1: `BLQPNaBklGA` ("Negoro Angin" — Denny Caknan),
album `MPREb_Td7gsVHlRUa`, artis `UCrXRY_7SVVmc6TykwhRGUNQ`. Playlist diambil dari
respons `home` live pertama (`VLRDCLAK5uy_nNGk2yOsNF2AWjk3FbtO8FjvQhT1FUi_c`).
Mood memakai `params` dari respons `moods` live (`ggMPOg1uX1JOQWZFeDByc2Jm…`).

| # | Endpoint | HTTP | vs sampel Task 1 | Keterangan |
|---|---|---|---|---|
| 1 | `GET /api/music/home` | 200 | Skema identik (0 diff tipe) | `sections[]`, isi berubah wajar (konten harian) |
| 2 | `GET /api/music/explore` | 200 | Skema identik | `sections[]` |
| 3 | `GET /api/music/charts` | 200 | Skema identik | `sections[]` |
| 4 | `GET /api/music/moods` | 200 | Skema identik | `total: 36`, `moods[]` |
| 5 | `GET /api/music/mood?params=…&browseId=FEmusic_moods_and_genres_category` | 200 | Skema identik | `sections[]` (220 KB, paling besar) |
| 6 | `GET /api/music/search?q=payung teduh` | 200 | Skema identik | `topResult`, `results[]`, `continuation`, `page: 1`, `filter: "all"` |
| 7 | `GET /api/music/search?q=payung teduh&filter=songs` | 200 | Skema identik | `filter: "songs"`, `topResult: null` (sama seperti sampel) |
| 8 | `GET /api/music/song?id=BLQPNaBklGA` | 200 | **BERUBAH** (§3) | `song.stream.bestAudio` field null, `bestVideo: null` |
| 9 | `GET /api/music/album?id=MPREb_Td7gsVHlRUa` | 200 | Skema identik | — |
| 10 | `GET /api/music/artist?id=UCrXRY_7SVVmc6TykwhRGUNQ` | 200 | Skema identik | — |
| 11 | `GET /api/music/playlist?id=VLRDCLAK5uy_…` | 200 | Skema identik | Respons mengembalikan `id` tanpa prefix `VL` (`RDCLAK5uy_…`), sama seperti perilaku sampel |
| 12 | `GET /api/music/audio?id=BLQPNaBklGA` | 200 | **BERUBAH — BREAKING** (§2) | `itag: null`, sumber stream SnapYT, `expiresInSeconds` 3600 |
| 13 | `GET /api/music/lyrics?id=…&artist=Denny Caknan&title=Negoro Angin` | 200 | Skema identik, isi identik | `plainLyrics` + `syncedLyrics` sama persis dengan sampel, `source: "lrclib"`, `duration: 312` |
| 14 | `GET /api/download/v3?id=BLQPNaBklGA&type=audio` | 200 | Skema identik, nilai identik | Engine `v3`/`SnapYT`, `availableFormats.total: 27`, resolved `MP3 · 320 kbps`, 11,94 MB |
| 15 | `GET /api/download/stream?id=BLQPNaBklGA` (`Range: bytes=0-1023`) | **502 lalu 206** | Bentuk akhir sama | Lihat §4 |

Latensi (pengukuran ulang terpisah, 1x tiap endpoint): audio 0,71 dtk; home 0,81 dtk;
search 1,14 dtk; stream 0,77 dtk. Semua jauh di bawah deadline operasi Rust
(20 dtk audio / 30 dtk umum). Total 20 request probe ±37 dtk termasuk startup.

## 2. TEMUAN KRITIS — `/api/music/audio`: `itag: null` (verifikasi independen)

Laporan worker lain ("respons `/api/music/audio` kini membawa null di field u32 —
`invalid type: null, expected u32`") **TERKONFIRMASI secara independen** lewat dua
panggilan live yang hasilnya identik byte-per-byte (retry beberapa menit kemudian
mengembalikan body yang sama persis, termasuk `nonce` dan `expiresAt` yang sama).

### 2.1 Field null yang terdeteksi (lagu `BLQPNaBklGA`, HTTP 200, `success: true`)

Di `track.best` **dan** di `track.audio[0]` (satu-satunya format di array, keduanya
objek yang sama persis):

| Field | Sampel Task 1 (2026-12-20) | Live 2026-12-21 02:0x WIB | Dampak Rust |
|---|---|---|---|
| `itag` | `251` (int) | **`null`** | **BREAKING** — `AudioFormat.itag: u32` wajib (`core/src/models.rs:115`, tanpa `Option`, tanpa `#[serde(default)]`) |
| `codecs` | `"opus"` | `null` | Tidak dipakai Rust (`AudioFormat` tidak punya field ini) |
| `averageBitrate` | `140671` | `null` | Tidak dipakai Rust |
| `quality` | `"tiny"` | `null` | Rust: `Option<String>` — aman |
| `audioSampleRate` | `48000` | `null` | Tidak dipakai Rust |
| `audioChannels` | `2` | `null` | Tidak dipakai Rust |
| `qualityLabel` | `null` | `"MP3 · 320 kbps"` (str) | Tidak dipakai Rust; arah berubah null → string |

Field lain yang tetap non-null dan aman: `mimeType` (`"audio/mp3"`), `bitrate`
(`320000`), `audioQuality` (`"AUDIO_QUALITY_HIGH"`), `contentLength` (`12520000`),
`approxDurationMs` (`313000`), `url` (non-empty, HTTPS — lolos `require_https_url`).
`track.durationSeconds` tetap `313`, `expiresInSeconds` tetap int (lihat §2.2).

### 2.2 Jalur gagal di Rust (inspeksi kode, bukan eksekusi)

`YtapiClient::audio()` (`core/src/api.rs:403-409`) → `parse_audio()` (`core/src/models.rs:497`)
→ `envelope(json, "track")` (`models.rs:461-471`) → `serde_json::from_value::<SongStream>()`.
`SongStream.best: AudioFormat` wajib, dan `AudioFormat.itag: u32` wajib. Serde menolak
`null` untuk `u32` dengan error persis seperti yang dilaporkan worker lain:

> `invalid type: null, expected u32`

Artinya **setiap panggilan `audio()` ke ytapi live saat ini gagal di parse** — sebelum
mencapai pengecekan `best.url` kosong. Ini bukan kegagalan jaringan dan bukan 4xx/5xx:
HTTP 200, `success: true`, tetapi payload tidak bisa di-deserialize oleh model sekarang.
Dampak produk: pemutaran via ytapi tidak bisa dimulai (tidak ada `SongStream`), dan —
tergantung `fallback_eligible` — kemungkinan jatuh ke jalur Lokal atau error ke user.
Perbaikan ada di tangan pemilik model Rust (mis. `itag: Option<u32>` / `#[serde(default)]`
atau `deserialize_with` null→0), **bukan** di probe ini; saya tidak mengubah kode apa pun.

### 2.3 Perubahan yang lebih besar di balik null itu: sumber stream berganti

`itag: null` bukan satu-satunya perubahan — seluruh isi `track.best` menunjukkan
**backend audio sudah berpindah dari YouTube Innertube ke SnapYT**:

| Aspek | Sampel Task 1 | Live sekarang |
|---|---|---|
| `best.mimeType` | `audio/webm; codecs="opus"` | `audio/mp3` |
| `best.itag` | `251` (Opus) | `null` |
| `best.bitrate` | `152514` (~152 kbps) | `320000` (320 kbps) |
| `best.contentLength` | `5.495.333` byte | `12.520.000` byte |
| `best.approxDurationMs` | `312521` | `313000` |
| `best.url` host | `rr4---sn-4g5ednsl.googlevideo.com` (`/videoplayback?...&itag=251…`) | `www.snapyt.app` (`/wp-admin/admin-ajax.php?action=snapyt_force_download&…&fmt=22&…&mp3=320`) |
| `audio[]` | 5 format (itag 139/140/251/dll, Opus + AAC) | **1 format saja** (MP3 320 kbps, duplikat `best`) |
| `expiresInSeconds` | `21540` (~6 jam) | **`3600` (~1 jam)** |
| `expiresAt` | `2026-12-20T20:13:32.516Z` | `2026-12-20T19:53:03.394Z` (konsisten dengan 3600 dtk dari waktu fetch ±19:00 UTC) |
| `serverAbrStreamingUrl` | `null` (sudah null di sampel) | `null` (tidak berubah) |
| Kunci `track.*` | 10 kunci | 10 kunci yang sama — tidak ada kunci baru/hilang |

Konsekuensi yang harus dicatat pemilik rencana (bukan keputusan probe ini):

1. **Aturan refresh URL kedaluwarsa di rencana/API-CONTRACT ("refresh bila expiry < 60 dtk",
   margin besar karena 6 jam) kini bermargin jauh lebih kecil: 1 jam.** Logika
   `remaining_secs()` / `is_expired_soon()` di `SongStream` tetap benar secara mekanis
   (membaca `expires_in_seconds` apa adanya), tetapi asumsi "6 jam" di
   `docs/API-CONTRACT.md` § Audio dan di komentar rencana sudah kedaluwarsa.
2. **URL stream bukan lagi `googlevideo.com` langsung**, melainkan endpoint SnapYT
   (`snapyt.app/wp-admin/admin-ajax.php?...`). Ini satu sumber dengan engine
   `download/v3` (SnapYT) — konsisten, tetapi: (a) format kini **MP3 320 kbps, ~12,5 MB
   per lagu 5 menit** (bukan Opus ~152 kbps / ~5,5 MB) — memori/bandwidth/kuota HP kentang
   naik ±2,3x untuk stream; (b) `bitrate`/`contentLength`/`approxDurationMs` kini
   tampak seperti nilai nominal MP3 320 kbps, bukan hasil ukur per-format YouTube.
3. **Satu-satunya format audio adalah MP3 320 kbps** — tidak ada lagi pilihan Opus/AAC
   bitrate rendah. Bila player/Kotlin memilih format dari `track.audio[]`, pilihannya
   tinggal satu.
4. **Stabilitas respons:** dua panggilan berjarak beberapa menit mengembalikan body
   **identik** (termasuk `nonce` dan timestamp `t=BLQPNaBklGA.1797879183.…` di URL).
   URL tampak di-cache/ditentukan per lagu di sisi server, bukan dibuat segar tiap
   request — bagus untuk reproduksibilitas, tetapi `expiresAt` yang dikembalikan
   tetap harus dihormati (bukan di-cache oleh client; audio memang tidak di-cache
   Rust — `CACHE_TTL` tidak berlaku untuk audio).

## 3. Perubahan kedua — `/api/music/song`: `stream.bestVideo` dan `bestAudio` null

Skema `song` berubah di satu tempat: `song.stream` (7 kunci, sama seperti sampel).

| Field | Sampel Task 1 | Live sekarang |
|---|---|---|
| `stream.bestVideo` | objek format lengkap (itag int, `qualityLabel`, `width`/`height`/`fps` int, `url`, …) | **`null`** |
| `stream.bestAudio.itag` | int | **`null`** |
| `stream.bestAudio.codecs` | str | `null` |
| `stream.bestAudio.averageBitrate` | int | `null` |
| `stream.bestAudio.audioSampleRate` | int | `null` |
| `stream.bestAudio.audioChannels` | int | `null` |
| `stream.bestAudio.quality` | str | `null` |
| `stream.bestAudio.qualityLabel` | `null` | `"MP3 · 320 kbps"` (str) |
| `stream.audio`, `stream.video`, `stream.expiresAt`, `stream.expiresInSeconds`, `stream.serverAbrStreamingUrl` | — | tidak berubah (skema sama) |

Pola null-nya **persis sama** dengan §2 (format SnapYT MP3 tanpa itag/codecs/sample-rate),
jadi ini hampir pasti satu perubahan backend yang sama, bukan dua insiden terpisah.
**Dampak Rust: TIDAK ADA** — `SongDetail` (`core/src/models.rs:97-109`) tidak memuat
field `stream`/`bestVideo`/`bestAudio`, jadi parse `song` tetap lolos. Dampak Kotlin:
perlu diperiksa oleh worker Kotlin apakah ada model non-null yang membaca
`song.stream.bestVideo` / `bestAudio.itag` — bila ada, itu titik gagal kedua yang sama
persis polanya. Saya tidak memeriksa kode Kotlin dalam tugas ini.

## 4. Insiden transien — `/api/download/stream`: 502 sekali, lalu 206

- Percobaan pertama (Range `bytes=0-1023`): **HTTP 502**, body 16 byte berisi teks
  `error code: 502` (gaya halaman error Cloudflare), tanpa header JSON.
- Retry ±1 menit kemudian: **HTTP 206**, `Content-Type: video/mp4`, tepat 1024 byte,
  isi `ftypdash … iso6av01mp41 … moov` (DASH MP4, AV1) — sesuai kontrak
  (Range didukung, resume/progressive OK).
- Latensi ulang: 0,77 dtk. Verifikasi ketiga (pengukuran latensi) juga 206.
- **Penilaian:** insiden transien sisi server/proxy, **bukan perubahan kontrak**.
  Satu 502 di antara ~25 request bukanlah pola. Namun karena endpoint ini adalah
  jalur unduhan/streaming, Rust/Kotlin tetap harus memperlakukannya sebagai
  retryable 5xx (bukan error fatal) — sesuai desain retry yang sudah ada.
  Tidak ada perubahan yang perlu dicatat di API-CONTRACT untuk endpoint ini.

## 5. Yang TIDAK berubah (dicatat eksplisit agar tidak diragukan)

- **Error 400 (5 edge case) identik byte-per-byte dengan sampel:**
  `lyrics` tanpa artist → `missing required query parameter 'artist'`;
  `search?q=` → `missing required query parameter 'q'`;
  `song`/`audio` id invalid → `invalid video id or url`;
  `song` tanpa id → `missing required query parameter 'id'`.
  Semua `{"success": false, "error": "...", "status": 400}`.
- **Lirik identik total** dengan sampel (teks, LRC sinkron, `source: "lrclib"`,
  `duration: 312`, album/artis/judul sama). Aturan "artist+title wajib" tetap berlaku.
- **Download v3 identik** dengan sampel: engine `v3`/`SnapYT`, `availableFormats.total: 27`,
  resolved `MP3 · 320 kbps` / 12.520.000 byte / ≈11,94 MB, `proxyUrl` dan
  `mp3ProxyUrl` sama polanya (hanya nilai `tunnel` googlevideo yang berubah karena
  URL bertanda-tangan baru — wajar).
- **Home/explore/charts/moods/mood/search/album/artist/playlist:** 0 perbedaan tipe
  field vs sampel (perbandingan skema rekursif; isi konten seperti judul lagu
  berubah wajar mengikuti katalog harian — itu data, bukan perubahan API).
- **Tidak ada header/field rate-limit baru yang terlihat** (tidak ada `X-RateLimit`;
  status tetap 200 di semua percobaan; total ~25 request dalam ±10 menit tanpa 429).
- **Tidak ada endpoint baru, tidak ada kunci top-level baru/hilang** di endpoint mana pun.

## 6. Daftar perubahan API yang terdeteksi (untuk API-CONTRACT.md — diusulkan, bukan diterapkan)

> Catatan: saya hanya menulis laporan ini (tugas melarang mengubah file lain).
> Daftar di bawah adalah usulan pembaruan kontrak untuk pemilik Task 2 / koordinator.

1. **[BREAKING] `/api/music/audio` — `track.best.itag` (dan `track.audio[].itag`) kini `null`.**
   Model Rust `AudioFormat.itag: u32` gagal parse (`invalid type: null, expected u32`).
   Perlu `Option<u32>` / default / deserializer null-tolerant.
2. **[BREAKING-SAMA] `/api/music/song` — `song.stream.bestVideo: null`,
   `song.stream.bestAudio.*` (itag/codecs/sample-rate/channels/bitrate/quality) null.**
   Rust aman (field tidak diparse); periksa model Kotlin.
3. **[PERILAKU] Sumber stream audio berpindah Innertube → SnapYT MP3 320 kbps.**
   `best.url` kini `snapyt.app/wp-admin/admin-ajax.php?...&mp3=320`, satu-satunya format.
   `mimeType: "audio/mp3"`, `bitrate: 320000`, `contentLength: 12520000`.
4. **[PERILAKU] `expiresInSeconds` audio: 21540 (~6 jam) → 3600 (~1 jam).**
   Asumsi "margin besar" di kontrak § Audio tidak lagi berlaku; aturan refresh
   (< 60 dtk) tetap aman tetapi jendela pakai URL jauh lebih pendek.
5. **[PERILAKU] `track.audio[]` menyusut dari 5 format menjadi 1 format.**
   Tidak ada lagi pilihan Opus/AAC bitrate rendah untuk streaming.
6. **[TRANSIEN, bukan kontrak] `/api/download/stream` sempat 502 sekali** (`error code: 502`),
   retry langsung 206. Perlakukan 5xx sebagai retryable.
7. **[TETAP] Semua aturan lain di API-CONTRACT.md terkonfirmasi masih berlaku:**
   UA browser wajib, tanpa API key, bentuk sukses/error, ID YouTube, lirik wajib
   artist+title, download v3 27 format, stream Range 206.

## 7. Batasan dan hal yang tidak diverifikasi

- Probe ini **tidak menjalankan kode Rust/Kotlin dan tidak mengeksekusi `parse_audio`**
  terhadap payload live (tugas: hanya-baca, tanpa ubah kode). Klaim error serde
  didasarkan pada: (a) payload live yang memuat `itag: null` (dua panggilan identik),
  dan (b) inspeksi `core/src/models.rs:112-122, 461-471, 497-507` — `itag: u32` tanpa
  `Option`/`default` pasti ditolak serde untuk `null` dengan pesan
  `invalid type: null, expected u32`. Verifikasi eksekusi (mis. unit test dengan
  fixture payload live) diserahkan ke worker perbaikan Rust.
- Perbandingan skema membandingkan **tipe field dan struktur**, plus nilai untuk
  endpoint kunci; isi katalog (judul/playlist harian) sengaja tidak dibandingkan
  nilai-per-nilai karena berubah setiap hari.
- Latensi hanya diukur 1x per endpoint pada pengukuran ulang (§1); bukan benchmark.
- `bc` tidak tersedia di VM sehingga durasi per-request pada probe utama tidak
  tercatat; total 20 request ±37 dtk.
- Sampel `docs/api-samples/*.json` **tidak disentuh** — `git status` setelah probe
  tidak menunjukkan perubahan apa pun pada sampel (hanya file laporan ini yang baru).
  Respons mentah hanya ada di `/tmp/reprobe/*.body` (ephemeral, bukan artefak repo).
