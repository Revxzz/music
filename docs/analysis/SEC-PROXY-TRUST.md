# Kepercayaan pada Proxy ytapi — Analisis S-02 (Worker S2)

- **Tanggal:** 2026-12-21
- **Penulis:** worker S2 — Keamanan (S-02 kepercayaan proxy), tim 50 agent rebuild MusicToday
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Acuan:** `docs/analysis/SECURITY-AUDIT.md` (§2 S-02, S-01, S-05), `docs/analysis/SECURITY-FIXES.md` (Fix Pass 3 + Fix Pass 4), `docs/API-CONTRACT.md`, `core/src/api.rs`, `core/src/models.rs` (`parse_audio`, `parse_download`, `require_https_url`, `check_success`), `core/src/body_limit.rs`, `core/src/local.rs`, `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt`, `app/src/main/java/com/musictoday/player/DownloadWorker.kt`, `app/src/main/java/com/musictoday/player/PlayerRepository.kt`
- **Sifat tugas:** baca-saja — tidak ada kode yang diubah, tidak ada commit, tidak ada Gradle yang dijalankan (blocker Gradle tetap berlaku).

> **Prinsip laporan ini:** tidak ada klaim "proxy aman" atau "proxy tidak aman" tanpa bukti. Setiap pernyataan dipisah menjadi **DIKETAHUI** (dibuktikan dari kode/dokumen/probe yang dibaca), **TIDAK DIKETAHUI** (tidak bisa dibuktikan dari posisi ini), dan **DUGAAN** (masuk akal tapi belum terbukti). Bila suatu risiko mensyaratkan operator yang sudah jahat, itu dinyatakan eksplisit — bukan disamarkan sebagai kerentanan yang berdiri sendiri.

---

## 1. Ringkasan eksekutif

Aplikasi ini **bergantung penuh pada satu proxy pihak ketiga, `https://ytapi.apime.cyou`**, untuk seluruh fungsi intinya: home, search, detail lagu/album/artis/playlist, lirik, URL stream audio, dan resolusi unduhan. Proxy diberikan langsung oleh developer MusicToday ke Malik (keputusan sadar, ruling F2: ytapi adalah jalur utama; jalur Lokal/Innertube hanya fallback). Operator proxy **tidak dikenal** — tidak ada nama, tidak ada perjanjian, tidak ada audit atas logging server, dan tidak ada OpenAPI/schema resmi (hanya halaman `/docs` interaktif).

**Yang sudah benar:** tidak ada kredensial apa pun yang dikirim ke proxy (tanpa API key, tanpa auth header, tanpa login — audit §5, grep bersih). Jalur Rust kini punya pertahanan berlapis yang nyata: validasi `https` atas semua URL hasil server (`parse_audio`, `parse_download`, `RustDownloadUrlProvider`), `.https_only(true)` kondisional pada kedua builder reqwest, batas body respons JSON 10 MB dengan pembacaan streaming, `check_success` atas envelope `success:false`, timeout per percobaan 15 detik + deadline operasi 30/20 detik, dan retry/backoff terbatas. Semua itu **terbukti dari kode yang dibaca dan dari tes Rust yang hijau** (115 lolos, 0 gagal — termasuk 5 tes `security_url_validation`).

**Yang tetap terbuka:** semua mitigasi di atas melindungi dari **URL/cleartext/respons raksasa**, bukan dari **operator proxy itu sendiri**. Operator yang jahat atau terkompromi tetap bisa: melihat seluruh perilaku mendengarkan pengguna, menyajikan metadata/lirik/URL arbitrer (selama masih `https`), mengarahkan unduhan ke file arbitrer, dan mengubah perilaku API tanpa pemberitahuan. Tidak ada pinning, tidak ada allowlist host, tidak ada verifikasi integritas konten (hash/signature), tidak ada pemantauan perilaku proxy, dan tidak ada telemetri yang bisa mendeteksi perubahan itu. Jalur fallback Innertube ada dan berfungsi sebagai jalan keluar — tetapi fallback itu sendiri adalah impersonasi klien iOS palsu (S-03) dan bisa mati mendadak bila YouTube memblokir versi client yang beku.

**Penilaian keseluruhan:** S-02 tetap **Important** (sesuai audit). Bukan karena ada bukti proxy berbuat jahat — **tidak ada bukti semacam itu** — melainkan karena **satu titik kepercayaan tunggal tanpa kontrak, tanpa verifikasi konten, dan tanpa deteksi perubahan perilaku**. Risiko ini sudah diterima Malik sebagai keputusan sadar (F2); tugas laporan ini adalah memastikan keputusan itu diambil dengan gambaran lengkap, bukan mengubahnya.

---

## 2. Data apa saja yang melewati proxy

### 2.1 Permintaan keluar (apa yang dilihat operator proxy)

Setiap panggilan `YtapiClient` (`core/src/api.rs`) adalah `GET https://ytapi.apime.cyou<path>?<query>` dengan header `User-Agent` browser Android palsu (`Mozilla/5.0 (Linux; Android 13; Pixel 7) ... Chrome/120.0.0.0`) dan `Accept: application/json`. Tidak ada header auth.

| Endpoint (kode) | Data yang dikirim | Yang bisa disimpulkan operator |
|---|---|---|
| `GET /api/music/home` (`home()`) | — (tanpa parameter) | Pengguna membuka aplikasi |
| `GET /api/music/search?q=...&filter=...` (`search()`) | **Kueri pencarian verbatim** (teks bebas pengguna) | Minat, bahasa, kemungkinan identitas dari kueri spesifik |
| `GET /api/music/song?id=...` (`song()`) | ID video YouTube | Lagu spesifik yang dibuka |
| `GET /api/music/audio?id=...` (`audio()`) | ID video YouTube | Lagu spesifik yang diputar (+ waktu pemutaran) |
| `GET /api/music/lyrics?id=...&artist=...&title=...` (`lyrics()`) | ID + **nama artis + judul lagu** | Lagu spesifik yang liriknya dibaca |
| `GET /api/music/album?id=...`, `/artist?id=...`, `/playlist?id=...` | ID album/artis/playlist | Preferensi musik |
| `GET /api/music/moods`, `/mood?params=...` | `params` (opaque, dari respons moods) | Kategori mood yang dijelajahi |
| `GET /api/download/v3?id=...&type=audio` (`download()`) | ID video YouTube | Lagu spesifik yang diunduh |
| `GET /api/download/stream?id=...` (via `proxyUrl`, dipakai `DownloadWorker`) | ID video (dalam URL) + header `Range` | Lagu yang diunduh + progres byte unduhan |

Selain isi permintaan, operator secara inheren melihat (karena ia adalah ujung TLS):

- **Alamat IP pengguna** dan perkiraan lokasi/ISP dari IP itu.
- **Waktu dan pola akses**: kapan aplikasi dibuka, urutan lagu, frekuensi pemutaran, durasi sesi — yaitu **profil perilaku mendengarkan lengkap** bila dikorelasikan antar-request dari IP yang sama.
- **User-Agent** (browser Android palsu — bukan identitas perangkat nyata, tapi sidik jari yang konsisten per aplikasi).
- **Ukuran dan waktu respons** (metadata trafik).

**DIKETAHUI — yang TIDAK melewati proxy:**

- Tidak ada nama pengguna, email, token, API key, password, atau cookie akun — aplikasi tidak punya login, dan audit §5 memverifikasi grep `password|api[_-]?key|secret|token|bearer|keystore|credential` di `app/src`, `core/src`, `*.kts`, `gradle.properties`, `local.properties` menghasilkan nol.
- Tidak ada data perangkat sensitif (IMEI, Android ID, dsb.) yang dikirim — tidak ada kode yang membaca/mengirimnya.
- **Byte audio saat streaming TIDAK melewati proxy**: `track.best.url` adalah URL `googlevideo.com/videoplayback?...` langsung ke Google (kontrak § Audio; sampel `audio.json`). ExoPlayer mengambil stream dari Google, bukan dari proxy. Proxy hanya **me-resolve** URL-nya.
- **Byte audio saat unduhan MELEWATI proxy** bila `proxyUrl` dipakai (jalur utama — lihat §2.2). Ini pengecualian penting dari butir sebelumnya.

### 2.2 Respons masuk (apa yang dipercaya aplikasi dari proxy)

| Data dari proxy | Dipakai di mana | Validasi yang ada |
|---|---|---|
| Metadata home/search/detail (judul, artis, durasi, ID) | UI (Compose), Room DB (`SongEntity`, dsb.) | `check_success` (tolak `success:false`); struktur JSON harus cocok dengan struct serde — field yang hilang/tipe salah → error parse, bukan crash |
| `thumbnails[]` (URL gambar) | Coil memuat gambar dari URL itu | **Tidak ada validasi skema/host** atas URL thumbnail (lihat §5.3) |
| `track.best.url` (URL stream, `googlevideo.com`) | `PlayerRepository` → ExoPlayer (`setMediaUrl`) | `require_https_url` di `parse_audio` (Rust); `PlayerRepository.kt:314` hanya cek `isNotBlank()` — validasi https di titik ini **tidak ada**, pertahanan bertumpu pada Rust |
| `track.expiresInSeconds` / `expiresAt` | Logika refresh URL (`PlayerRepository`: refresh bila < 60 detik) | Tidak ada validasi kewarasan nilai (mis. `expiresInSeconds` negatif/raksasa diterima apa adanya) |
| `lyrics.plainLyrics` / `syncedLyrics` (LRC) | UI lirik | Tidak ada validasi isi — teks arbitrer ditampilkan |
| `download.url` + `download.proxyUrl` (unduhan) | `RustDownloadUrlProvider` → `DownloadWorker` (OkHttp) | `require_https_url` di `parse_download` (Rust) **dan** `requireHttps` di `RustDownloadUrlProvider` (Kotlin, pertahanan berlapis di batas UniFFI) |
| `download.availableFormats[]` + `selectedFormat` (Opus 71 kbps) | Pemilihan format + label kualitas + ekstensi file | `select_audio_format` memilih dari daftar; **tidak ada verifikasi bahwa byte yang diunduh benar-benar Opus 71 kbps** (lihat §4.4) |
| `download.size_bytes` / `size_mb` / `content_type` / `filename` | Metadata unduhan; `filename` **tidak** dipakai untuk nama file (nama file dari `safeId` + ekstensi) | `size_bytes` tidak diverifikasi terhadap byte yang benar-benar diterima (lihat §4.4) |
| Header HTTP (`Retry-After`, status 429/5xx) | Logika retry/backoff | `Retry-After` di-parse sebagai `u64` detik, **di-cap** `MAX_BACKOFF_MS` 5 detik — server tidak bisa memaksa tidur bermenit-menit |

### 2.3 Alur byte: mana yang lewat proxy, mana yang langsung

```
Pencarian / metadata / lirik / audio-resolve / download-resolve
  Aplikasi ──TLS──> ytapi.apime.cyou ──> (YouTube / SnapYT di belakangnya)
                    │  operator melihat: query, ID, IP, pola waktu
                    ▼
Stream pemutaran (ExoPlayer)
  Aplikasi ──TLS──> *.googlevideo.com   (LANGSUNG — proxy hanya memberi URL)
                    │  Google melihat IP + ID video (dari URL videoplayback)
Download (DownloadWorker, OkHttp)
  Aplikasi ──TLS──> proxyUrl (ytapi /api/download/stream)  ← JALUR UTAMA,
                    │  byte audio MELEWATI proxy; atau
                    └─> downloadUrl (file hasil resolve SnapYT, host lain)
Fallback (bila ytapi gagal: network/403/5xx)
  Aplikasi ──TLS──> youtubei.googleapis.com / www.youtube.com (Innertube,
                    UA iOS palsu) — TIDAK melewati proxy sama sekali
```

**DIKETAHUI:** pemisahan ini penting untuk menilai blast radius. Kompromi proxy **tidak** memberi operator akses ke byte stream pemutaran (itu ke Google), tetapi **memberi** akses ke byte unduhan via `proxyUrl` — jalur yang dipakai secara default karena mendukung resume (`Range` → 206). Bila `proxyUrl` kosong, fallback ke `downloadUrl` (file hasil resolve SnapYT, host di luar ytapi — juga pihak ketiga, juga tanpa allowlist).

---

## 3. Skenario konkret: apa yang bisa dilakukan operator proxy yang jahat/cacat

Setiap skenario di bawah diberi label **prasyarat**-nya. Semua skenario operator-jahat mensyaratkan operator yang memang jahat/terkompromi — itu adalah inti S-02, bukan kerentanan kode. Skenario "cacat" (bug/konfigurasi salah di sisi server, tanpa niat jahat) dicantumkan terpisah karena probabilitasnya lebih tinggi dan dampaknya sama nyatanya.

### 3.1 Pengintaian / profiling pengguna (prasyarat: operator mencatat log — TIDAK DIKETAHUI apakah dilakukan)

- **Skenario:** operator menyimpan log request (IP + `q` + `id` + timestamp) dan membangun profil selera musik per IP, atau menjual/membagikan log itu.
- **Dampak:** privasi perilaku mendengarkan bocor. Kueri pencarian teks bebas bisa mengandung informasi sensitif (mis. pencarian lagu berbahasa/tema tertentu). Korelasi antar-IP (rumah/kantor/HP yang sama) memperluas profil.
- **Status bukti:** **TIDAK DIKETAHUI** apakah proxy mencatat log, berapa lama disimpan, atau kepada siapa dibagikan. Tidak ada kebijakan privasi, tidak ada perjanjian, tidak ada audit. Yang DIKETAHUI: secara teknis operator **bisa** mencatat semuanya — tidak ada mekanisme di sisi klien yang mencegahnya (enkripsi TLS melindungi dari pihak ketiga di tengah jalan, bukan dari ujung TLS itu sendiri).
- **Mitigasi yang ada:** tidak ada. Tidak ada penyamaran IP (tanpa Tor/VPN — di luar cakupan aplikasi), tidak ada minimisasi query (aplikasi harus mengirim `q`/`id` apa adanya agar API bekerja).

### 3.2 Penyajian metadata/lirik palsu atau menyesatkan (prasyarat: operator jahat/cacat)

- **Skenario:** `search` mengembalikan lagu dengan judul/artis yang diubah, `lyrics` mengembalikan teks lirik yang dimodifikasi (mis. disisipi pesan, tautan, atau propaganda), `song` mengembalikan durasi/thumbnail yang salah.
- **Dampak:** integritas konten rusak; pengguna melihat konten yang bukan dari YouTube. Lirik palsu adalah vektor misinformasi yang halus karena tampil sebagai "lirik resmi lagu".
- **Status bukti:** secara teknis mungkin penuh — respons JSON diterima dan ditampilkan tanpa verifikasi silang terhadap sumber independen. **Tidak ada** checksum/signature atas konten, dan tidak ada perbandingan dengan jalur fallback.
- **Mitigasi yang ada:** hanya `check_success` (menolak `success:false`) dan validasi struktur serde (field hilang/tipe salah → error). Keduanya **tidak mendeteksi konten yang valid secara struktur tapi palsu secara isi**. Lirik arbitrer yang berbentuk string valid akan lolos.

### 3.3 Pengalihan URL stream/unduhan ke host arbitrer (prasyarat: operator jahat/cacat)

- **Skenario:** `track.best.url` atau `download.proxyUrl`/`download.url` diisi URL `https://` ke host milik penyerang (mis. `https://evil.example/lagu.opus`), atau ke host yang menyajikan konten lain.
- **Dampak:**
  - *Streaming:* ExoPlayer memutar audio dari host penyerang — penyerang mendapat IP + perilaku pemutaran, dan bisa menyajikan audio apa pun (iklan, pesan, audio berbahaya secara sosial — bukan malware eksekusi, karena ExoPlayer hanya mem-decode media).
  - *Unduhan:* `DownloadWorker` menulis byte apa pun dari host itu ke `filesDir/downloads/<safeId>.opus` dan menandainya COMPLETED. File itu kemudian diputar sebagai "lagu yang diunduh".
- **Mitigasi yang ada (nyata, tapi terbatas pada skema):**
  - `require_https_url` (Rust, `parse_audio`/`parse_download`) + `requireHttps` (Kotlin, `RustDownloadUrlProvider`) menolak skema non-`https` — penyerang **tidak bisa** memakai `http://` (cleartext) atau `file://`.
  - `.https_only(true)` di builder reqwest mencegah downgrade redirect https→http.
  - **Yang TIDAK ada:** allowlist host. URL `https://` ke **host mana pun** diterima. Audit menyarankan allowlist (`ytapi.apime.cyou`, `*.googlevideo.com`, host SnapYT terdaftar); Fix Pass 3 **sengaja tidak menerapkannya** karena daftar host SnapYT tidak stabil/terdokumentasi — sampel memakai `www.snapyt.app` + `redirector.googlevideo.com`, tapi host resolve bisa berubah tanpa pemberitahuan dan allowlist yang salah mematikan unduhan/streaming sah. Keputusan ini dicatat di `SECURITY-FIXES.md` § S-02 butir 2 sebagai "sisa — butuh keputusan Malik".
- **Batas dampak (penting, jangan dilebih-lebihkan):** file unduhan disimpan di internal storage aplikasi (`MODE_PRIVATE`), tidak diekspos lewat FileProvider/MediaStore, dan tidak dieksekusi — hanya di-decode sebagai media oleh ExoPlayer. Jadi skenario ini **bukan** eksekusi kode jarak jauh (RCE). Dampaknya adalah integritas konten + privasi, bukan pengambilalihan perangkat. Path traversal lewat nama file juga sudah terbukti mustahil (audit §6: `safeId` menyaring semua pemisah path).

### 3.4 Penyuntikan konten berbahaya ke byte unduhan (prasyarat: operator jahat/cacat)

- **Skenario:** `proxyUrl` (`/api/download/stream`) menyajikan file yang bukan audio — mis. HTML phishing, skrip, atau file media yang dimodifikasi (audio dengan metadata ID3/iklan yang disisipkan, atau file yang sengaja dibuat untuk mengeksploitasi bug decoder).
- **Dampak:**
  - File non-audio berekstensi `.opus`/`.mp3` akan gagal diputar (ExoPlayer menolak) — gangguan ketersediaan, bukan kompromi.
  - File media yang dibuat khusus untuk memicu bug decoder (mis. bug di codec Opus/MP3) adalah risiko teoretis: decoder media Android pernah memiliki CVE, tetapi **tidak ada bukti** kerentanan yang berlaku di sini, dan menyerang lewat jalur ini membutuhkan bug decoder yang belum ditambal di perangkat target. Dinilai **rendah dan spekulatif** — dicatat sebagai DUGAAN, bukan temuan.
- **Mitigasi yang ada:** tidak ada verifikasi isi file unduhan sama sekali — tidak ada pengecekan magic bytes/header format, tidak ada verifikasi `content_type` terhadap byte, tidak ada verifikasi `size_bytes` terhadap ukuran akhir, tidak ada hash/checksum dari server untuk dibandingkan. `DownloadWorker` hanya memeriksa `response.isSuccessful` dan menulis byte apa adanya sampai EOF. Satu-satunya "verifikasi" implisit adalah ExoPlayer gagal memutar file yang bukan audio — itu deteksi pasca-fakta, bukan pencegahan.
- **Cacat (tanpa niat jahat):** server SnapYT yang salah me-resolve format (mis. mengembalikan video MP4 padahal diminta audio Opus) akan menghasilkan file `.opus` berisi video — sudah ada mekanisme terkait di `RustDownloadUrlProvider` (pemetaan ekstensi dari sumber URL, perbaikan N5) yang **bertumpu pada sampel** dan diakui rapuh bila server mengubah perilaku resolve.

### 3.5 Respons raksasa / banjir memori (prasyarat: operator jahat/cacat, atau bug server)

- **Skenario:** proxy mengembalikan JSON ratusan MB (mis. `search` dengan `results[]` raksasa) untuk OOM-kan aplikasi di HP kentang (target RAM < 150 MB).
- **Mitigasi yang ada (terbukti di kode):** `core/src/body_limit.rs` — `read_body_limited` membaca body secara streaming dengan hitungan byte sendiri (8 KB per chunk), menolak bila melewati **10 MB** (`MAX_RESPONSE_BODY_BYTES`), mengabaikan `Content-Length` (yang dikontrol penyerang dan bisa berbohong/absen pada chunked). Dipakai di `get_json_deadline` (`api.rs`, semua GET ytapi) **dan** `post()` (`local.rs`, semua POST Innertube). Error-nya `Error::Api` status 0 — sengaja **bukan** fallback-eligible, jadi respons raksasa tidak memicu percobaan jalur Lokal yang sia-sia.
- **Sisa celah:** batas 10 MB berlaku untuk **body JSON**, bukan untuk **unduhan/stream audio** — itu disengaja dan benar (audio di-streaming ke disk oleh `DownloadWorker`/ExoPlayer, bukan dibaca ke memori Rust). Tetapi `DownloadWorker` **tidak punya batas ukuran file unduhan**: bila proxy mengembalikan `Content-Length` raksasa atau stream tanpa akhir, worker menulis ke disk sampai storage habis atau dibatalkan. Yang membatasi secara tidak langsung: constraint WorkManager `setRequiresStorageNotLow(true)` (menolak mulai bila storage hampir habis — bukan batas per-file), dan pengguna bisa membatalkan. Tidak ada cap "file lagu wajar" (mis. tolak bila `contentLength` > 50 MB untuk audio-only).
- **Catatan jujur:** batas JSON 10 MB **bukan** bagian dari Fix Pass 3 (dokumen `SECURITY-FIXES.md` masih menulis "Batas ukuran respons JSON: TIDAK diterapkan" sebagai sisa S-02 butir 1). Implementasi `body_limit.rs` datang dari Fix Pass 4 — bukti bahwa dokumen FIXES sudah kedaluwarsa di titik ini dan perlu sinkronisasi (lihat §7).

### 3.6 Perubahan perilaku API tanpa pemberitahuan (prasyarat: operator mengubah server — PALING MUNGKIN, tanpa perlu niat jahat)

- **Skenario (cacat/operasional, bukan serangan):** proxy mengubah bentuk respons (field di-rename, `success` hilang, endpoint dipindah), menambahkan iklan ke respons, memberlakukan rate limit baru, atau mati total. Atau: sertifikat TLS proxy dirotasi ke CA yang tidak ada di bundle webpki-roots (lihat S-01) sehingga seluruh aplikasi gagal TLS.
- **Dampak:** aplikasi rusak sebagian/total sampai ada rilis perbaikan. Karena tidak ada pinning, rotasi sertifikat yang sah tidak memutus aplikasi — tetapi rotasi ke CA di luar bundle webpki-roots **akan** memutus jalur Rust (dan sebaliknya, pencabutan root oleh Mozilla tidak diikuti sampai ada rilis baru karena bundle membeku saat compile — S-01).
- **Mitigasi yang ada:**
  - Retry/backoff 429/5xx (maks 3x, backoff eksponensial cap 5 detik, `Retry-After` di-cap) + deadline operasi 30/20 detik + timeout 15 detik per percobaan — mencegah aplikasi menggantung, tetapi **tidak memperbaiki** API yang berubah bentuk.
  - `fallback_eligible` (network/403/5xx → jalur Lokal Innertube) + flag `fallback_active` (banner "mode cadangan" di UI) — jalan keluar fungsional bila proxy mati atau diblokir Cloudflare. **Tetapi:** error 400/404/429 dan JSON rusak **bukan** fallback-eligible (benar secara desain — fallback tidak akan memperbaiki JSON rusak), sehingga perubahan bentuk respons yang menghasilkan 400/JSON-invalid **tidak** memicu fallback dan langsung menjadi error ke pengguna.
  - Cache home/search (TTL 1 jam / 300 detik) memberi ketahanan sementara bila proxy mati sebentar — tetapi cache hanya untuk home/search, bukan audio/download (URL stream memang tidak boleh di-cache — benar).
- **Yang tidak ada:** tidak ada health-check proaktif, tidak ada versioning/negosiasi versi API, tidak ada deteksi "bentuk respons berubah" selain error parse yang muncul ke pengguna.

### 3.7 MITM oleh pihak ketiga (bukan operator) — prasyarat: penyerang memegang CA yang dipercaya client

- **Skenario:** penyerang dengan sertifikat yang ditandatangani CA di bundle webpki-roots (atau CA yang disusupkan ke system store — yang di Android **tidak** dipercaya jalur Rust, lihat S-01) melakukan MITM atas koneksi ke `ytapi.apime.cyou`.
- **Mitigasi yang ada:** verifikasi TLS penuh (rustls default; tidak ada `dangerous_accept_invalid_certs`/`NoVerifier`/`HostnameVerifier` kustom — grep bersih, audit §10). **Tidak ada certificate pinning** di mana pun — keputusan yang belum diambil Malik (S-01 butir 1, S-02 butir 3). Tanpa pinning, MITM tetap mungkin bagi siapa pun yang memegang/menyusupkan CA yang dipercaya bundle.
- **Batas yang harus dinyatakan jujur:** pinning **tidak melindungi dari operator proxy itu sendiri** (operator memegang kunci privat sertifikatnya yang sah). Pinning hanya melindungi dari MITM pihak ketiga. Jangan menjual pinning sebagai solusi S-02.

### 3.8 Penyalahgunaan sebagai oracle / pemblokiran (prasyarat: operator atau YouTube bertindak)

- **Skenario:** operator memblokir IP/aplikasi tertentu, atau YouTube memblokir pola akses proxy sehingga seluruh pengguna aplikasi kehilangan layanan sekaligus (single point of failure). Atau sebaliknya: operator memakai trafik aplikasi untuk melatih/menguji sesuatu.
- **Status bukti:** **TIDAK DIKETAHUI** apakah ada rate limit/kuota (kontrak: "tidak ada header `X-RateLimit` yang terlihat; batas pemakaian belum diketahui"). Yang DIKETAHUI: aplikasi menangani 429 dengan backoff + `RateLimited` error, dan Cloudflare di depan proxy sudah terbukti menolak UA non-browser (403 error 1010 — kontrak Aturan 1). Ketergantungan pada satu domain berarti satu pemblokiran = seluruh fungsi mati, kecuali fallback Innertube.

---

## 4. Mitigasi yang sudah ada — inventaris lengkap dengan penilaian

### 4.1 Yang terbukti ada dan bekerja (berdasarkan kode + tes)

| # | Mitigasi | Lokasi | Penilaian |
|---|---|---|---|
| M-1 | Tanpa kredensial ke proxy (tanpa API key/auth/login) | `api.rs:15-17`, kontrak Aturan 2; audit §5 grep bersih | **Kuat.** Tidak ada yang bisa dicuri dari sisi klien. Ini mitigasi privasi terpenting dan sudah benar. |
| M-2 | Validasi skema `https` atas URL stream | `models.rs:497-510` (`parse_audio` → `require_https_url`) | **Baik.** Tes Rust membuktikan penolakan `http://` (`security_url_validation.rs`, 5/5 hijau). |
| M-3 | Validasi skema `https` atas URL unduhan (`download.url` + `proxyUrl`) | `models.rs:582-596` (`parse_download`); penolakan seluruh respons, tanpa fallback diam-diam ke URL lain | **Baik.** Menolak respons sebagai satu kesatuan adalah keputusan yang benar — respons dengan satu URL cleartext sudah mencurigakan. |
| M-4 | Validasi skema lapis kedua di Kotlin | `RustDownloadUrlProvider.kt` (`requireHttps`, `java.net.URI`) | **Baik sebagai pertahanan berlapis** — menutup celah bila validasi Rust suatu hari regresi. 3 tes Kotlin ditulis, **belum terverifikasi** (blocker Gradle). |
| M-5 | `.https_only(true)` kondisional di builder reqwest | `api.rs:77-80` (`with_base`), `local.rs:117-119` | **Baik, dengan catatan.** Kondisional pada skema base (base `https` → aktif; base `http` loopback tes → nonaktif) — perilaku produksi identik dengan tanpa syarat, dan 9 file tes mock-server tetap hijau. Base dikontrol kode, bukan server, jadi server tidak bisa mengubahnya. |
| M-6 | Batas body respons JSON 10 MB, streaming, abaikan `Content-Length` | `body_limit.rs` (`read_body_limited`, `MAX_RESPONSE_BODY_BYTES`); dipakai `api.rs` + `local.rs` | **Baik.** Menutup vektor OOM via JSON raksasa. Catatan: dokumen `SECURITY-FIXES.md` masih menyatakan batas ini "TIDAK diterapkan" — dokumen kedaluwarsa, lihat §7. |
| M-7 | `check_success` — tolak envelope `success:false` | `models.rs:448-460`; dipakai semua parser + `get_json_deadline` | **Baik, tapi terbatas.** Menolak error eksplisit; tidak mendeteksi konten palsu yang strukturnya valid. Field `success` yang hilang diperlakukan sebagai OK (alasan: tidak semua endpoint mengirimnya) — celah kecil: respons tanpa envelope yang seharusnya punya envelope akan diterima bila strukturnya cocok. |
| M-8 | Timeout 15 dtk/percobaan + deadline operasi 30/20 dtk | `api.rs` (I4, F7) | **Baik.** Server lambat/jahat tidak bisa menggantung aplikasi > deadline. Error deadline sengaja bukan fallback-eligible. |
| M-9 | Retry terbatas: 429/5xx saja, maks 3x, backoff eksponensial cap 5 dtk, `Retry-After` di-cap | `api.rs:131-172` (I5) | **Baik.** Server tidak bisa memaksa tidur bermenit-menit atau retry tanpa batas. 4xx tidak pernah di-retry. |
| M-10 | Jalur fallback Innertube (Task 8) + flag `fallback_active` | `api.rs` (`fallback_eligible`, `home`/`search`/`audio`); UI banner mode cadangan | **Baik sebagai jalan keluar ketersediaan**, dengan dua catatan: (a) fallback adalah impersonasi klien iOS (S-03, risiko ToS/pemblokiran sendiri); (b) hanya error network/403/5xx yang fallback-eligible — perubahan bentuk respons (400/JSON rusak) tidak memicu fallback. |
| M-11 | URL stream tidak disimpan di DB / tidak di-cache | Audit §5 (M14); `api.rs:audio()` "Never cached" | **Baik.** Membatasi umur paparan URL kedaluwarsa (~6 jam) dan mencegah URL basi dipakai ulang. |
| M-12 | Sanitasi path unduhan (`safeId`) + tidak ada FileProvider/MediaStore | `DownloadWorker.kt:88-89`; audit §6 terbukti | **Baik.** URL jahat tidak bisa menulis ke luar `filesDir/downloads/`. (Tabrakan nama bila `safeId` kosong — S-07, Minor, bukan isu proxy.) |
| M-13 | Verifikasi TLS penuh, tanpa bypass | Audit §10; grep `dangerous_`/`NoVerifier` bersih (FIXES S-01) | **Baik.** Tidak ada jalan pintas verifikasi yang bisa dimanfaatkan MITM. |
| M-14 | `usesCleartextTraffic=false` di manifest | `AndroidManifest.xml:19` | **Baik untuk jalur Kotlin/OkHttp** (menurut audit D-01, diasumsikan ditegakkan OkHttp 4.x — belum diuji runtime di perangkat). **Tidak berlaku** untuk jalur Rust (bypass Network Security Config — S-01); jalur Rust dilindungi M-5, bukan manifest. |

### 4.2 Yang sengaja tidak diterapkan (dengan alasan yang tercatat — bukan kelalaian)

| # | Yang tidak diterapkan | Alasan tercatat | Penilaian S2 |
|---|---|---|---|
| N-1 | Allowlist host URL hasil server | Daftar host SnapYT tidak stabil/terdokumentasi; allowlist yang salah mematikan unduhan/streaming sah (FIXES § S-02 butir 2) | **Alasan sah, tetapi risiko sisa nyata** (§3.3). Jalan tengah yang belum dipertimbangkan: allowlist **longgar berbasis pola** (mis. izinkan `*.googlevideo.com` + `ytapi.apime.cyou` + host apa pun yang sudah terlihat di sampel live, dengan pencatatan host baru) atau allowlist yang **dipelajari dari sampel live** lalu dibekukan. Perlu pemetaan host dari sampel live terlebih dahulu — lihat §6 R-2. |
| N-2 | Certificate pinning (SPKI) untuk `ytapi.apime.cyou` / `*.googlevideo.com` | Butuh keputusan Malik + rencana rotasi (FIXES § S-01 butir 1, § S-02 butir 3) | **Benar ditunda sampai ada keputusan**, tetapi penundaan ini berarti jendela MITM pihak ketiga tetap terbuka. Perlu dicatat: pinning **bukan** solusi S-02 (tidak melindungi dari operator). Jangan biarkan penundaan pinning menunda mitigasi lain yang tidak butuh keputusan (mis. pemantauan §6). |
| N-3 | Batas ukuran body JSON di Fix Pass 3 | Dinilai over-engineering saat itu; butuh streaming manual (FIXES § S-02 butir 1) | **Sudah kedaluwarsa sebagai "sisa"** — Fix Pass 4 menerapkannya (`body_limit.rs`). Dokumen FIXES perlu diperbarui agar tidak menyesatkan (lihat §7). |

### 4.3 Celah yang masih terbuka (diurutkan berdasarkan prioritas)

| # | Celah | Dampak | Tingkat |
|---|---|---|---|
| G-1 | **Tidak ada allowlist host** — URL `https://` ke host arbitrer diterima untuk stream dan unduhan | §3.3: pengalihan ke host penyerang | Important (bagian dari S-02) |
| G-2 | **Tidak ada verifikasi integritas konten unduhan** — tanpa hash/signature/magic-bytes/`size_bytes` check | §3.4: file arbitrer ditulis + ditandai COMPLETED | Important (bagian dari S-02) |
| G-3 | **Tidak ada batas ukuran file unduhan** di `DownloadWorker` | §3.5: stream tanpa akhir menghabiskan storage | Minor–Important (butuh `Content-Length` raksasa/stream tanpa akhir; mitigasi tidak langsung: `setRequiresStorageNotLow`) |
| G-4 | **Tidak ada pemantauan/deteksi perubahan perilaku proxy** | §3.6: perubahan API/sertifikat/konten terdeteksi hanya lewat keluhan pengguna | Important (operasional) — lihat §6 |
| G-5 | **Tidak ada pinning** | §3.7: MITM pihak ketiga yang memegang CA tepercaya | Important (S-01, bukan S-02 murni) |
| G-6 | **URL thumbnail tanpa validasi skema/host** — Coil memuat dari URL apa pun yang dikembalikan proxy | Gambar dari host arbitrer (pelacakan via URL gambar + IP; konten gambar arbitrer di UI). Dampak lebih rendah daripada audio (gambar tidak dieksekusi), tetapi tetap permukaan pelacakan | Minor |
| G-7 | **`PlayerRepository` hanya cek `isNotBlank()` sebelum `setMediaUrl`** — tidak ada validasi `https` di titik konsumsi ExoPlayer | Pertahanan bertumpu sepenuhnya pada `parse_audio` di Rust; bila validasi Rust regresi, tidak ada jaring pengaman kedua di jalur pemutaran (berbeda dengan jalur unduhan yang punya `requireHttps` di Kotlin) | Minor (pertahanan berlapis; FIXES § S-05 "Sisa" butir 3 sudah mencatatnya) |
| G-8 | **Tidak ada validasi kewarasan nilai metadata** (`expiresInSeconds`, `durationSeconds`, `size_bytes`, `contentLength`) | Nilai ekstrem/raksasa dari server diterima apa adanya (mis. `expiresInSeconds` negatif → refresh loop; `contentLength` raksasa → progres/UI aneh) | Minor |
| G-9 | **Tidak ada verifikasi silang konten** (proxy vs fallback) | Konten palsu yang valid secara struktur tidak terdeteksi | Minor–Important (mahal diimplementasikan; lihat §6 R-5 sebagai deteksi, bukan pencegahan) |
| G-10 | **Tidak ada pencatatan/log perilaku proxy** (host baru, perubahan bentuk respons, error baru) | Buta terhadap perubahan bertahap (drift) sebelum menjadi kegagalan total | Minor (operasional; lihat §6) |

---

## 5. Analisis per komponen (jejak kode)

### 5.1 `core/src/api.rs` — satu-satunya pintu ke proxy

- `BASE_URL = "https://ytapi.apime.cyou"` (baris 15) adalah **satu-satunya** base URL primer; seluruh endpoint dibangun dari `format!("{}{}", self.base_url, path)`. Tidak ada base URL cadangan, tidak ada rotasi domain.
- `get_json_deadline` adalah choke point yang baik: semua GET ytapi melewati timeout + deadline + retry + body-limit + `check_success` di satu tempat. Ini arsitektur yang benar untuk mitigasi — satu tempat untuk diaudit, satu tempat untuk ditambah deteksi (§6).
- `fallback_eligible` sempit secara sadar: hanya `Network` dan HTTP 403/5xx. Konsekuensinya: **proxy yang "hidup tapi berbohong" (200 + JSON valid tapi palsu) tidak pernah memicu fallback** — dan memang tidak ada cara murah untuk mendeteksi "berbohong" dari klien. Ini batas fundamental, bukan bug.

### 5.2 `core/src/models.rs` — `parse_audio` / `parse_download`

- `require_https_url` (baris 420-446): cek leksikal — skema persis `https`, diikuti `://`, host tidak kosong, tanpa spasi/karakter kontrol. Tanpa crate `url` (bukan dependensi langsung). **Penilaian:** memadai untuk tujuannya (menolak cleartext). Kelemahan yang diketahui dan diterima: bukan allowlist host; tidak mem-parse URL secara penuh (mis. `https://host@evil.example/` — userinfo — akan lolos cek leksikal karena host "tidak kosong" secara leksikal; reqwest/OkHttp akan mengurai userinfo itu sebagai kredensial ke `evil.example`. Ini celah kecil yang layak ditutup bila suatu hari memakai parser URL sungguhan — dicatat sebagai catatan, bukan temuan baru).
- `parse_audio` (497-510): menolak `best.url` kosong (M6) dan non-https (S-05). Tidak memvalidasi `expiresInSeconds`/`expiresAt`.
- `parse_download` (582-…): menolak seluruh respons bila `download.url` atau `proxyUrl` non-https — tanpa fallback diam-diam. Memilih format via `select_audio_format` dari `availableFormats`. **Tidak ada verifikasi** bahwa `download.url`/`proxyUrl` benar-benar mengarah ke format yang dipilih (label Opus 71 kbps vs byte sebenarnya).
- `check_success` (448-460): hanya menolak `success` yang **eksplisit `false`**; field yang hilang = OK. Semua parser memakainya (langsung atau via `envelope`).

### 5.3 `RustDownloadUrlProvider.kt` — batas UniFFI

- Memilih `proxyUrl` (stream resumable ytapi) bila ada, bila tidak `downloadUrl` (file resolve SnapYT). Pemetaan ekstensi: `proxyUrl` → `.opus`, `downloadUrl` → `.mp3` — **bertumpu pada sampel** `download/v3` dan diakui di komentar kode sendiri sebagai rapuh bila server mengubah resolve.
- `requireHttps` (Kotlin, `java.net.URI`): pertahanan berlapis yang benar; URL `http://` ditolak dengan `IllegalArgumentException`, bukan fallback diam-diam. **Belum terverifikasi runtime** (3 tes Kotlin menunggu Gradle).
- Celah: tidak ada pemeriksaan bahwa host `proxyUrl` benar-benar `ytapi.apime.cyou` (host arbitrer `https://` lolos — konsisten dengan G-1).

### 5.4 `DownloadWorker.kt` — konsumen byte unduhan

- Mengambil URL dari provider (sudah tervalidasi https), lalu `OkHttpClient` default (timeout 30/60 detik, **tanpa** konfigurasi redirect/https-only eksplisit — mengandalkan Network Security Config `usesCleartextTraffic=false`, yang menurut audit D-01 diasumsikan ditegakkan OkHttp tetapi **belum diuji runtime**).
- Menulis byte apa adanya ke disk (buffer 8 KB), resume via `Range`, menghapus file parsial bila server mengabaikan Range (200, bukan 206). **Tidak ada**: batas ukuran total, verifikasi `contentLength` vs byte diterima, verifikasi magic bytes, verifikasi `content_type` header vs ekstensi.
- `safeId` menyaring path traversal (terbukti, audit §6) — tetapi `safeId` kosong (S-07) membuat semua ID non-alfanumerik berbagi file `downloads/.opus`; dalam konteks proxy jahat, ID lagu datang dari pengguna/UI, bukan dari proxy — jadi ini bukan vektor S-02, hanya dicatat agar tidak tertukar.
- Status COMPLETED dicatat oleh `markDownloaded` tanpa verifikasi isi — file yang bukan audio tetap "terunduh" sampai pengguna mencoba memutarnya.

### 5.5 `PlayerRepository.kt` / ExoPlayer — konsumen URL stream

- `PlayerRepository.kt:314`: hanya `require(info.url.isNotBlank())` sebelum `player.setMediaUrl(info.url)`. Validasi https sepenuhnya dipercayakan pada `parse_audio` di Rust. Bila suatu hari ada jalur lain yang memasok URL ke `PlayerRepository` (mis. dari cache/DB — saat ini tidak ada, URL stream memang tidak disimpan), jaring pengaman ini hilang. Rekomendasi FIXES § S-05 "Sisa" butir 3 (validasi tepat sebelum `setMediaUrl`) masih berlaku.
- ExoPlayer mengambil stream langsung dari `googlevideo.com` — di luar kendali proxy, tetapi URL-nya sepenuhnya ditentukan proxy.

### 5.6 Yang TIDAK melewati proxy tetapi relevan sebagai pembanding

- Jalur fallback Innertube (`core/src/local.rs`): POST ke `youtubei.googleapis.com`/`www.youtube.com` dengan UA iOS palsu. Tidak melewati proxy — jadi fallback adalah jalan keluar nyata dari S-02. Tetapi fallback ini membawa risikonya sendiri (S-03: impersonasi klien, versi client beku `21.03.38`/`0.147.945`, tanpa mekanisme rotasi) dan memakai body-limit yang sama (`local.rs:176`). **Jangan mengandalkan fallback sebagai "solusi" S-02 tanpa menjaga kesehatannya** — fallback yang mati diam-diam sama dengan tidak ada fallback.

---

## 6. Rencana pemantauan / deteksi bila proxy berubah perilaku

**Prinsip:** karena konten palsu yang valid secara struktur **tidak bisa** dideteksi dari klien secara murah, pemantauan di sini bertujuan mendeteksi **perubahan yang teramati** (drift) sedini mungkin dan memberi sinyal yang bisa ditindaklanjuti — bukan membuktikan kebenaran konten. Semua item di bawah adalah **rencana** (belum diimplementasikan) dan butuh keputusan/penugasan terpisah; tidak ada satu pun yang diklaim sudah berjalan.

### 6.1 Sinyal yang bisa dideteksi dari klien (tanpa server sendiri)

| # | Sinyal | Cara mendeteksi | Ambang / tindakan |
|---|---|---|---|
| P-1 | **Host baru pada URL hasil server** | Catat (log lokal, bukan telemetri keluar) host dari `best.url`, `proxyUrl`, `downloadUrl`, dan thumbnail setiap kali berbeda dari yang pernah terlihat; bandingkan dengan daftar host yang dipetakan dari sampel live (`googlevideo.com`, `ytapi.apime.cyou`, `www.snapyt.app`, `redirector.googlevideo.com`) | Host baru pertama kali → log peringatan + tampilkan di log debug; host baru yang persisten → tinjau manual; host baru + lonjakan error → pertimbangkan fallback |
| P-2 | **Perubahan bentuk respons** | Hitung error parse (`serde` gagal) dan `success:false` per endpoint per hari; `check_success` sudah mengembalikan pesan error envelope — agregasikan pesannya (pesan error baru = sinyal perubahan API) | Lonjakan error parse pada satu endpoint → alert; pesan error baru yang belum pernah terlihat → catat sebagai kandidat perubahan API |
| P-3 | **Perubahan status/error baru** | Agregasi kode HTTP per endpoint (terutama 403 Cloudflare baru, 429 baru, 5xx berkepanjangan) | 403 massal → kemungkinan pemblokiran Cloudflare/YouTube; 429 massal → rate limit baru (kontrak: batas belum diketahui) |
| P-4 | **URL stream/unduhan yang gagal diputar/diunduh** | Rasio `parse_audio` sukses tapi ExoPlayer gagal / `DownloadWorker` gagal setelah URL diterima (bedakan dari gagal jaringan: URL diterima tapi byte-nya tidak bisa dipakai) | Kenaikan rasio "URL diterima tapi tidak bisa dipakai" → kandidat URL menunjuk ke konten salah/host mati |
| P-5 | **Perubahan ukuran/durasi metadata** | Perbandingan `size_bytes`/`durationSeconds` dari proxy vs durasi yang dilaporkan ExoPlayer saat memutar (selisih besar = kandidat konten salah) | Selisih > ambang (mis. 10%) pada banyak lagu → tinjau |
| P-6 | **Sertifikat TLS proxy berubah** | Catat fingerprint/SPKI sertifikat `ytapi.apime.cyou` yang terlihat saat koneksi berhasil (dari sisi klien, tanpa pinning — hanya pencatatan); perubahan fingerprint → log | Perubahan fingerprint di luar jadwal rotasi yang diketahui → tinjau (bisa rotasi sah, bisa MITM — tidak bisa dibedakan dari klien tanpa pinning; pencatatan hanya memberi jejak waktu) |
| P-7 | **Fallback aktif berkepanjangan** | `fallback_active` sudah ada (flag + banner UI) — agregasikan durasinya: fallback yang aktif berhari-hari berarti proxy mati/berubah, bukan gangguan sesaat | Fallback > 24 jam → eskalasi ke Malik/tim; tinjau apakah proxy mati permanen atau API berubah |

### 6.2 Pemantauan di luar aplikasi (probe berkala — butuh penugasan)

| # | Kegiatan | Frekuensi yang disarankan | Tujuan |
|---|---|---|---|
| Q-1 | **Probe API berkala** (`scripts/probe-api.sh` / `scripts/probe_api.py` — sudah ada, hasil 2026-12-20: 16/16 OK) dijalankan ulang secara terjadwal dari luar perangkat | Mingguan, atau setiap ada laporan gangguan | Mendeteksi perubahan endpoint/bentuk respons/rate limit sebelum pengguna melapor; menyimpan sampel respons sebagai baseline |
| Q-2 | **Arsip sampel respons** (`docs/api-samples/*.json`) diperbarui tiap probe; diff terhadap baseline | Tiap probe | Perubahan field/struktur/host terlihat sebagai diff, bukan sebagai tebakan |
| Q-3 | **Pemetaan host live** — kumpulkan semua host yang muncul di URL hasil server dari sampel live selama 1–2 minggu | Sekali (lalu ulangi tiap rilis) | Prasyarat untuk memutuskan allowlist host (N-1/G-1): tanpa peta ini, allowlist tidak bisa dibuat dengan aman |
| Q-4 | **Uji TLS di HP nyata** (S-01 butir 3 — wajib sebelum rilis pertama) | Sekali sebelum rilis + tiap pergantian `webpki-roots` | Membuktikan perilaku TLS di perangkat (sandbox Linux TIDAK membuktikan — CA egress sandbox ada di `/etc/ssl/certs`, di HP tidak) |
| Q-5 | **Uji redirect https→http live** (dugaan D-02 audit; FIXES "Sisa" S-05 butir 1) | Sekali sebelum rilis | Membuktikan `https_only` bekerja runtime, bukan hanya dari dokumentasi reqwest |
| Q-6 | **Periksa `/docs` proxy berkala** (halaman interaktif `https://ytapi.apime.cyou/docs`) | Bulanan | Perubahan dokumentasi/endpoint/versioning yang diumumkan operator — satu-satunya "changelog" yang tersedia |

### 6.3 Yang TIDAK bisa dipantau dari posisi ini (dinyatakan eksplisit)

- **Apakah proxy mencatat/membagikan log pengguna** — tidak ada endpoint, header, atau sinyal klien yang bisa membuktikannya. Satu-satunya "deteksi" adalah membaca kebijakan privasi/ketentuan operator — yang **tidak ditemukan** (tidak ada dokumen semacam itu yang dirujuk di kontrak/APK). Jangan mengklaim "proxy tidak mencatat" hanya karena tidak ada bukti mencatat.
- **Apakah byte unduhan dimodifikasi di tengah jalan** — tanpa hash/signature dari server, klien tidak punya pembanding. Deteksi hanya pasca-fakta (file tidak bisa diputar / durasi tidak cocok, P-5).
- **Apakah operator berubah kepemilikan** — domain `apime.cyou` bisa berpindah tangan tanpa pemberitahuan; pemantauan sertifikat (P-6) dan probe (Q-1) hanya memberi sinyal tidak langsung.

### 6.4 Rencana respons bila sinyal muncul (playbook singkat)

1. **Proxy mati total (5xx/timeout berkepanjangan):** fallback Innertube aktif otomatis (network/403/5xx) — pastikan fallback sehat (uji berkala); beri tahu pengguna lewat banner mode cadangan (sudah ada).
2. **Bentuk respons berubah (error parse massal):** jangan buru-buru "memperbaiki" parser agar menerima bentuk baru tanpa memahami perubahannya — bentuk baru bisa berarti API berubah, bisa berarti konten disusupi. Bekukan dulu, bandingkan dengan sampel arsip (Q-2), lalu putuskan.
3. **Host baru pada URL (P-1):** tinjau manual sebelum memasukkannya ke allowlist (bila allowlist sudah ada) atau ke daftar host yang dipercaya; host baru + konten mencurigakan → tolak dan eskalasi.
4. **Sertifikat berubah (P-6):** tanpa pinning, tidak ada tindakan otomatis yang benar — catat waktunya, periksa apakah perubahan bersamaan dengan gangguan lain; bila pinning sudah diterapkan suatu hari, rotasi yang tidak direncanakan = blokir + eskalasi.
5. **Indikasi konten dimodifikasi (P-4/P-5):** hentikan unduhan massal, verifikasi manual beberapa lagu, eskalasi ke Malik — ini satu-satunya skenario yang menyentuh keputusan "lanjut pakai proxy atau tidak".

---

## 7. Koreksi dan catatan atas dokumen sebelumnya

1. **`SECURITY-FIXES.md` § S-02 butir 1 sudah kedaluwarsa.** Dokumen itu menyatakan "Batas ukuran respons JSON: TIDAK diterapkan" — tetapi `core/src/body_limit.rs` (Fix Pass 4) **sudah menerapkannya** (10 MB, streaming, dipakai `api.rs` + `local.rs`). Laporan ini mencatat implementasi tersebut sebagai M-6. `SECURITY-FIXES.md` perlu diperbarui agar tidak menyesatkan pembaca berikutnya. (Di luar cakupan tugas ini — saya tidak mengubah file itu.)
2. **Klaim "batas body 10 MB" dalam tugas ini terverifikasi** di `body_limit.rs` (`MAX_RESPONSE_BODY_BYTES = 10 * 1024 * 1024`) dan pemakaiannya di `api.rs::get_json_deadline` dan `local.rs::post`. Yang **tidak** dibatasi adalah ukuran file unduhan (G-3) — jangan tertukar.
3. **Jumlah tes Rust saat ini 115 lolos / 0 gagal / 18 ignored** (HEAD `4126baf`), naik dari 109 pada Fix Pass 3 — konsisten dengan penambahan tes Fix Pass 4. Tes Kotlin 353 ditulis, 0 dieksekusi (blocker Gradle) — termasuk 3 tes `RustDownloadUrlProvider` untuk S-05 yang **belum terverifikasi**.
4. **Tidak ada perubahan pada penilaian S-02.** Audit menilai S-02 Important; Fix Pass 3/4 memperbaiki pertahanan berlapis (S-05) tetapi **tidak mengubah** inti S-02 (kepercayaan pada operator). Laporan ini sepakat: mitigasi yang ada mengurangi risiko **turunan** (cleartext, OOM, gantung), bukan risiko **inti** (operator).

---

## 8. Daftar yang diketahui vs tidak diketahui (ringkas)

### DIKETAHUI (dengan bukti)

- Proxy `ytapi.apime.cyou` adalah satu-satunya sumber primer seluruh fungsi; diberikan langsung oleh developer ke Malik; keputusan F2 (ytapi jalur utama) tercatat di LEDGER.
- Operator tidak dikenal; tanpa perjanjian, tanpa audit logging, tanpa kebijakan privasi yang dirujuk di dokumen mana pun.
- Tidak ada kredensial/login/token yang dikirim ke proxy (grep bersih, audit §5).
- Query pencarian, ID lagu, artis/judul (lirik), IP, dan pola waktu **pasti** terlihat operator (ia ujung TLS).
- Byte stream pemutaran langsung ke `googlevideo.com`; byte unduhan via `proxyUrl` **melewati** proxy.
- Mitigasi M-1 s.d. M-14 ada di kode (validasi https dua lapis, `.https_only`, body-limit 10 MB, `check_success`, timeout/deadline/retry, fallback, tanpa penyimpanan URL stream).
- Tidak ada pinning, tidak ada allowlist host, tidak ada verifikasi integritas konten unduhan, tidak ada batas ukuran file unduhan, tidak ada pemantauan perilaku proxy.
- Jalur fallback Innertube ada dan berfungsi sebagai jalan keluar ketersediaan, tetapi membawa risiko S-03 sendiri.

### TIDAK DIKETAHUI (tidak bisa dibuktikan dari posisi ini)

- Apakah proxy mencatat, menyimpan, atau membagikan log pengguna (dan berapa lama).
- Siapa operator `ytapi.apime.cyou` / SnapYT sebenarnya; di mana server berada; siapa lagi yang punya akses ke datanya.
- Apakah ada rate limit/kuota (tidak ada header `X-RateLimit` yang terlihat; kontrak mencatat belum diketahui).
- Apakah konten yang dikembalikan proxy selalu sama dengan yang dikembalikan YouTube (tidak ada pembanding independen).
- Apakah sertifikat proxy akan tetap di dalam bundle webpki-roots setelah rotasi berikutnya.
- Perilaku TLS Rust dan redirect di HP nyata (belum pernah diuji di perangkat — D-03, D-02 audit).
- Apakah host unduhan SnapYT stabil atau berubah-ubah (belum ada pemetaan dari sampel live yang cukup panjang).

### DUGAAN (masuk akal, belum terbukti — jangan dijadikan dasar keputusan tanpa uji)

- D-01 audit: OkHttp menegakkan `usesCleartextTraffic=false` untuk `DownloadWorker` (perilaku terdokumentasi OkHttp 4.x; belum diuji runtime di perangkat).
- Risiko eksploitasi decoder via file media berbahaya dinilai rendah/spekulatif (tidak ada CVE yang berlaku yang ditemukan; butuh bug decoder yang belum ditambal di perangkat target).

---

## 9. Rekomendasi (untuk Malik / koordinator — diprioritaskan)

| # | Rekomendasi | Butuh | Prioritas |
|---|---|---|---|
| R-1 | **Tetapkan keputusan sadar S-02 secara tertulis** (satu paragraf di LEDGER/keputusan): operator tak dikenal, tanpa kontrak, tanpa audit logging; Malik menerima risiko ini demi fungsi aplikasi; dicatat tanggal + alasan (F2 sudah ada — lengkapi dengan butir privasi §2.1 dan skenario §3) | Keputusan Malik | Tinggi |
| R-2 | **Petakan host live** (Q-3) dari sampel probe selama 1–2 minggu, lalu putuskan allowlist host (G-1) — izinkan `*.googlevideo.com` + `ytapi.apime.cyou` + host SnapYT yang terpetakan; host di luar daftar → tolak + log | 1 agent, tanpa Gradle | Tinggi |
| R-3 | **Verifikasi isi unduhan minimal**: cek magic bytes/header format (Opus/MP3) + bandingkan ukuran akhir dengan `size_bytes` bila tersedia; tolak file yang bukan audio sebelum ditandai COMPLETED (G-2) | Perbaikan kode (Rust/Kotlin) | Tinggi |
| R-4 | **Batas ukuran file unduhan** (G-3): tolak bila `Content-Length` (bila ada) melebihi ambang wajar untuk audio-only (mis. 50 MB) dan batalkan bila byte yang ditulis melewati ambang itu | Perbaikan kode (Kotlin) | Sedang |
| R-5 | **Jalankan probe berkala + arsip sampel** (Q-1/Q-2) sebagai pekerjaan terjadwal, bukan manual insidental | Penugasan cron/manual | Sedang |
| R-6 | **Tambahkan pencatatan host baru + error baru** (P-1/P-2) di log lokal aplikasi (bukan telemetri keluar — jangan mengirim data pengguna ke pihak ketiga lain untuk "memantau" pihak ketiga pertama) | Perbaikan kode | Sedang |
| R-7 | **Validasi https tepat sebelum `setMediaUrl`** di `PlayerRepository` (G-7, FIXES "Sisa" S-05 butir 3) — jaring pengaman kedua jalur pemutaran | Perbaikan kode (Kotlin) | Sedang |
| R-8 | **Putuskan pinning** (ya/tidak + rencana rotasi) dan **uji TLS di HP nyata sebelum rilis pertama** (S-01 butir 1–3; Q-4/Q-5) | Keputusan Malik + perangkat | Tinggi (sebelum rilis) |
| R-9 | **Perbarui `SECURITY-FIXES.md`** § S-02 butir 1 (body-limit sudah diterapkan Fix Pass 4) agar tidak menyesatkan | 1 edit dokumen | Rendah |
| R-10 | **Jaga kesehatan fallback Innertube** (uji berkala jalur Lokal; pantau versi client iOS beku S-03) — fallback yang mati diam-diam = tidak ada jalan keluar | Uji berkala | Sedang |

**Yang TIDAK direkomendasikan:** (a) mengklaim proxy "aman" karena belum ada insiden — ketiadaan bukti bukan bukti ketiadaan; (b) mengganti proxy secara diam-diam tanpa keputusan Malik (F2); (c) menambahkan telemetri keluar ke pihak ketiga untuk memantau proxy — itu menambah pihak yang melihat data pengguna, bukan mengurangi; (d) mengandalkan pinning sebagai "solusi S-02" — pinning tidak melindungi dari operator.

---

## Lampiran — file yang dibaca

`docs/analysis/SECURITY-AUDIT.md`, `docs/analysis/SECURITY-FIXES.md`, `docs/API-CONTRACT.md`, `core/src/api.rs`, `core/src/models.rs` (§ `require_https_url`, `check_success`, `parse_audio`, `parse_download`), `core/src/body_limit.rs`, `core/src/local.rs` (pemakaian `read_body_limited`), `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt`, `app/src/main/java/com/musictoday/player/DownloadWorker.kt`, `app/src/main/java/com/musictoday/player/PlayerRepository.kt` (§ pemutaran, baris ~300–325).

**Tidak dibaca/diubah:** `~/workspace/ai-animation-factory` (di luar cakupan), file lain di repo, dan tidak ada perintah Gradle yang dijalankan.
