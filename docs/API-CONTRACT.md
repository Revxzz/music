# Kontrak API — simple-ytapi

- **Base URL:** `https://yt.apime.cyou` (pindah dari `ytapi.apime.cyou` 2026-12-21 — alias domain yang sama, diverifikasi live: home/search/song/audio/lyrics/download OK)
- **Diberikan oleh:** developer MusicToday langsung ke Malik (2026-12-20)
- **Diprove:** 2026-12-20, skrip `scripts/probe_api.py` (jalankan ulang: `scripts/probe-api.sh`)
- **Hasil probe:** 16/16 endpoint utama OK; semua sampel JSON valid (`python3 -m json.tool`)
- **Sampel respons:** `docs/api-samples/*.json`
- **Dokumen interaktif:** `https://yt.apime.cyou/docs` (tidak ada OpenAPI JSON — `/openapi.json`, `/api/openapi.json`, `/docs/openapi.json`, `/swagger.json` semua 404)

## Aturan umum (wajib diikuti Rust client, Task 2)

1. **User-Agent browser wajib.** Cloudflare menolak User-Agent `Python-urllib/*`
   dengan **403 `error code: 1010`**. Yang lolos: UA browser biasa, mis.
   `Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36`.
   Header `Accept: application/json`.
2. **Tanpa API key, tanpa auth header.** Tidak ada token di APK asli, tidak ada
   di dokumentasi halaman utama.
3. **Bentuk sukses:** `{"success": true, ...data}`. **Bentuk error:**
   `{"success": false, "error": "<pesan>", "status": 400}` dengan HTTP 400.
   Error harus ditampilkan ke user, bukan crash.
4. **Semua ID adalah ID YouTube:** video `BLQPNaBklGA`, channel `UC...`,
   album `MPRE...`, playlist `PL...`/`OLAK...`. ID tidak valid →
   `400 "invalid video id or url"`.
5. **HTTPS saja.** `usesCleartextTraffic=false` di aplikasi.

## Endpoint

| # | Endpoint | Parameter | Respons (kunci utama) | Catatan |
|---|---|---|---|---|
| 1 | `GET /api/music/home` | — | `sections[]` (`title`, `items[]` bertipe `song`/`artist`/`album`/`playlist`) | Dipakai layar Home |
| 2 | `GET /api/music/explore` | — | `sections[]` | Sama bentuknya dengan home |
| 3 | `GET /api/music/charts` | — | `sections[]` | Tangga lagu |
| 4 | `GET /api/music/moods` | — | `moods[]` (`params`, `title`), `total` | Daftar mood/genre |
| 5 | `GET /api/music/mood` | `params` (dari moods), `browseId` (default `FEmusic_moods_and_genres_category`) | `sections[]` | Playlist per mood |
| 6 | `GET /api/music/search` | `q` (wajib), `filter` (opsional; `songs` teruji) | `topResult`, `results[]`, `continuation`, `page` | `q` kosong → 400 |
| 7 | `GET /api/music/song` | `id` | `song` (`id`, `title`, `artists[]`, `album`, `durationSeconds`, `thumbnails[]`) | — |
| 8 | `GET /api/music/album` | `id` | `album` (detail + daftar lagu) | — |
| 9 | `GET /api/music/artist` | `id` | `artist` (detail + lagu/album teratas) | — |
| 10 | `GET /api/music/playlist` | `id` | `playlist` (detail + daftar lagu) | — |
| 11 | `GET /api/music/audio` | `id` | `track` — lihat § Audio | **Satu-satunya sumber URL stream** |
| 12 | `GET /api/music/lyrics` | `id`, **`artist` (wajib)**, **`title` (wajib)** | `lyrics` (`plainLyrics`, `syncedLyrics` bila ada, `duration`) | Lihat § Lirik |
| 13 | `GET /api/download/v3` | `id`, `type` (default `audio`) | `download` + `availableFormats` (27 format) — lihat § Download | Engine pihak ketiga (SnapYT) |
| 14 | `GET /api/download/stream` | `id` | Byte stream audio/video | Range request didukung (206) |

## Audio (§ 11) — paling penting untuk Task 3

### Bentuk LAMA (sampel `audio.json`, masih disimpan — JANGAN ditimpa)

Lagu "Negoro Angin", 5:13, diambil 2026-12-20:

- `track.best`: itag 251, `audio/webm; codecs="opus"`, bitrate ~152 kbps,
  sample rate 48000, 2 channel, `contentLength` 5.495.333 byte.
- **`expiresInSeconds: 21540` (~6 jam), `expiresAt` berupa timestamp ISO.**
- URL stream adalah `googlevideo.com/videoplayback?...` (langsung ke Google).
- Client harus memakai `track.best.url`, bukan menebak format lain.

### Bentuk BARU sejak 2026-12-21 — backend audio pindah ke SnapYT

Diverifikasi live 2026-12-21 (lagu `BLQPNaBklGA` "Negoro Angin" dan
`jAYviJQYcAo`; fixture: `core/tests/fixtures/audio-snapyt.json`):

- `track.best`: **`itag: null`** (tidak ada itag YouTube lagi),
  `mimeType: "audio/mp3"`, **`bitrate: 320000`**, `contentLength`
  12.520.000 byte (~12,5 MB untuk lagu 5:13), `qualityLabel:
  "MP3 · 320 kbps"`, `audioQuality: "AUDIO_QUALITY_HIGH"`.
- **`expiresInSeconds: 3600` (1 jam, bukan ~6 jam)**, `expiresAt`
  timestamp ISO. Aturan refresh (refresh bila sisa umur < 60 detik)
  TETAP BERLAKU dan terverifikasi — dengan expiry 1 jam, lagu yang
  diputar langsung masih punya margin ~59 menit; refresh hanya terjadi
  bila stream disimpan > 59 menit sebelum diputar. `is_expired_soon` /
  `remaining_secs` tidak berubah.
- URL stream kini **`www.snapyt.app/wp-admin/admin-ajax.php?...`**
  (bukan googlevideo.com) — tetap https, tetap dipakai apa adanya dari
  `track.best.url`. Validasi https (S-05) tetap berlaku.
- Daftar `track.formats` HILANG; diganti `track.audio`: array berisi
  SATU format yang sama persis dengan `best`. Parser Rust mengabaikan
  keduanya (hanya `best` yang dipakai) — tidak ada perubahan perilaku.
- Key baru **`track.serverAbrStreamingUrl`**: hadir tapi `null` pada
  kedua lagu yang diprobe. Belum dipakai; jangan dipakai sebelum jelas
  isinya (kemungkinan URL ABR alternatif bila SnapYT mati).
- **Dampak ke Rust:** `AudioFormat.itag` kini `Option<u32>` (null →
  `None`, 251 lama → `Some(251)`). Aturan M6 dipertahankan: `best.url`
  kosong tetap ditolak sebagai error. Tidak ada lagi asumsi itag 251 /
  Opus di jalur audio. Record UniFFI berubah (`itag: UInt?`) → `.so`
  di-rebuild + binding diregenerasi; Kotlin `RustAudioSource` memetakan
  null → `0` (`StreamInfo.itag`, hanya penanda "tidak ada itag").
- **Dampak ke pengguna (HP kentang):** stream audio kini MP3 320 kbps
  ~12,5 MB/lagu (dulu Opus ~152 kbps ~5,5 MB) — lebih boros kuota saat
  streaming, dan URL hanya hidup 1 jam. Ini perilaku server, bukan
  pilihan client; tidak ada format lebih hemat yang ditawarkan endpoint
  ini. Unduhan tetap hemat lewat `download/v3` (Opus 71 kbps, § Download).

## Lirik (§ 12) — koreksi terhadap asumsi rencana

- **Wajib `artist` DAN `title`.** Hanya `id` → `400 "missing required query
  parameter 'artist'"`. Hanya `artist` tanpa `title` → `400 "missing
  required query parameter 'title'"`. Ini berbeda dari interface APK asli
  (`MusicApiService.getLyrics`) yang menandai keduanya opsional (default
  null) — API-nya ternyata mewajibkan. **Rust client harus selalu mengisi
  keduanya dari data lagu (Task 2), jangan pernah memanggil lirik hanya
  dengan `id`.**
- Lirik yang dikembalikan: `plainLyrics` lengkap; `syncedLyrics` (LRC)
  tersedia bila ada — player memakai yang sinkron bila ada, jatuh ke teks
  biasa bila tidak ada. Bila lagu tidak punya lirik, tampilkan "lirik tidak
  tersedia", jangan error.

## Download (§ 13–14)

- `download/v3` memakai engine **`v3` / `SnapYT`** (pihak ketiga di balik
  ytapi) — 27 format: MP4 video+audio (144p–1080p, AV1/WEBM/MP4),
  MP3 128/192/320 kbps, Opus 54/71/141 kbps, M4A 49/130 kbps.
  Format yang direkomendasikan API: `360p MP4` video+audio.
  Untuk unduhan audio-only di HP kentang: **Opus 71 kbps (~2,65 MB per lagu
  5 menit)** adalah titik hemat terbaik; MP3 128 kbps (~4,78 MB) bila butuh
  kompatibilitas maksimal.
- `download/stream` mendukung `Range: bytes=0-1023` → **206**,
  `Content-Type: video/mp4` — jadi unduhan bisa di-resume dan diputar
  progresif.
- **Diverifikasi ulang 2026-12-21: `download/v3` TIDAK berubah** saat
  endpoint audio berubah — 27 format identik dengan sampel lama
  (engine v3, URL SnapYT MP3 320 kbps 11,94 MB, Opus 71 kbps masih
  tersedia). Tidak ada tindak lanjut di DownloadWorker.

## Batas waktu operasi (F7, FINAL-REVIEW-2)

Timeout 15 detik berlaku **per percobaan** (bug I4). Di atasnya ada
**deadline total per operasi** di Rust client (`core/src/api.rs`,
`DEFAULT_OPERATION_DEADLINE_SECS` / `AUDIO_OPERATION_DEADLINE_SECS`):

| Operasi | Deadline total | Keterangan |
|---|---|---|
| home, search, song, lyrics, album, artist, playlist, moods, mood, download | **30 detik** | Mencakup semua percobaan retry + backoff |
| audio | **20 detik** | Lebih pendek agar pemutaran gagal cepat |

Aturan: sebelum tiap percobaan, sisa waktu dihitung; satu percobaan
dibatasi `min(15 dtk, sisa)` sehingga server lambat tidak bisa
menarik panggilan melewati deadline; bila deadline habis sebelum
percobaan berikut (termasuk backoff), client mengembalikan error
`"batas waktu operasi N detik terlampaui — server terlalu lambat,
coba lagi"` (`Error::Api`, status 0). Error ini **bukan**
fallback-eligible — deadline yang habis tidak dilanjutkan ke jalur
Lokal, karena jawabannya memang "server terlalu lambat". Tanpa
deadline ini, kasus terburuk adalah ~67 detik (4 × 15 dtk + backoff)
sebelum error kembali. Respons dari cache (home/search) tidak kena
deadline karena tidak memanggil jaringan.

## Error yang teruji (semua 400, `success: false`, tidak crash)

| Kasus | Respons |
|---|---|
| `search?q=` (kosong) | `missing required query parameter 'q'` |
| `song?id=invalid123xyz` | `invalid video id or url` |
| `song` tanpa `id` | `missing required query parameter 'id'` (bentuk sama) |
| `audio?id=invalid123xyz` | `invalid video id or url` |
| `lyrics?id=...` tanpa artist/title | `missing required query parameter 'artist'` / `'title'` |
| User-Agent `Python-urllib/*` | **403 Cloudflare `error code: 1010`** (bukan JSON) |

## Yang belum teruji (dicatat, bukan diklaim)

- Rate limit / kuota: tidak ada header `X-RateLimit` yang terlihat; batas
  pemakaian belum diketahui — Task 2 harus menangani 429 dengan backoff.
- Pagination: `search` mengembalikan `continuation` — cara memakainya belum
  diprove (Task 2).
- Perilaku saat API lambat/timeout: belum diukur latensinya.
- Isi server proxy di luar endpoint di atas (mis. apakah ada logging) tidak
  bisa dibuktikan dari statis/probe saja.
