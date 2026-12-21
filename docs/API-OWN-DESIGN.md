# Desain API Sendiri (Cadangan) — MusicToday Rebuild

- **Status:** DESAIN SAJA — belum ada kode, belum ada deploy. Ditulis 2026-12-21.
- **Keputusan Malik (2026-12-21 02:13 WIB):** DUA-DUANYA — perbaiki parsing ytapi dulu (agen lain sedang mengerjakannya), DAN bangun API sendiri sebagai CADANGAN.
- **Prinsip yang tidak boleh dilanggar:**
  1. **ytapi tetap jalur utama.** API sendiri hanya dipakai bila ytapi mati/berubah lagi. Aplikasi tidak pernah menjadi "local-only" dan tidak pernah menjadikan API sendiri sebagai default pertama.
  2. **Kontrak respons IDENTIK dengan ytapi** (`{"success": true, ...}` + bentuk field yang sama seperti `docs/API-CONTRACT.md`), supaya client Rust di `core/src/api.rs` tidak perlu berubah kecuali alamat base URL.
  3. **Media tidak lewat VPS.** Server hanya mengembalikan JSON + URL stream (googlevideo). Byte audio/video mengalir langsung Google → HP. VPS hanya menanggung JSON (kilobyte per request).
  4. **Biaya tambahan Rp0.** Tanpa layanan berbayar, tanpa API key berbayar.
  5. **Jangan mendesain ulang Innertube dari nol.** `LocalClient` (`core/src/local.rs`) sudah terbukti bekerja — dipakai ulang.

## Latar belakang (kenapa cadangan ini ada)

- ytapi (`https://ytapi.apime.cyou`, diberikan developer ke Malik) berubah diam-diam 2026-12-21: endpoint audio pindah backend ke SnapYT — `best.itag` jadi `null`, format jadi MP3 320 kbps (~12,5 MB/lagu), `expiresInSeconds` 21540 → 3600, `formats` kosong. Parsing Rust `audio()` gagal meski HTTP 200. Detail lengkap di `docs/API-CONTRACT.md` § Audio.
- Perbaikan parsing sedang dikerjakan agen lain. Tapi pola masalahnya akan berulang: operator ytapi bisa mengubah backend kapan saja tanpa pemberitahuan, dan aplikasi tidak punya kendali apa pun atas server itu.
- Cadangan ini memindahkan kendali ke tangan Malik: server milik sendiri, kode milik sendiri, dan bila YouTube berubah, yang diperbaiki adalah parser milik sendiri (dengan pola TDD + fixture yang sudah dipakai tim selama ini).

## 1. Tabel paritas endpoint

Target: API sendiri melayani **semua endpoint yang dipakai aplikasi**, dengan request/response yang sama persis dengan ytapi. Satu-satunya endpoint baru adalah `/healthz` (milik sendiri, untuk monitoring).

| # | Endpoint ytapi | Dipakai aplikasi | Request | Respons (kunci utama) | Sumber data di API sendiri | Catatan / delta skema |
|---|---|---|---|---|---|---|
| 1 | `GET /api/music/home` | Home | — | `sections[]` (`title`, `items[]`: song/artist/album/playlist) | Innertube `browse` `FEmusic_home` via `LocalClient::home()` — **sudah ada, dipakai ulang** | Bentuk sama |
| 2 | `GET /api/music/explore` | Home ("Jelajahi") | — | `sections[]` | Innertube `browse` `FEmusic_explore` + parser `parse_home_response` (sudah ada) — **baru: satu pemanggilan browse** | Bentuk sama dengan home |
| 3 | `GET /api/music/charts` | Home ("Tangga Lagu") | — | `sections[]` | Innertube `browse` `FEmusic_charts` + `parse_home_response` — **baru: satu pemanggilan browse** | Bentuk sama dengan home |
| 4 | `GET /api/music/moods` | Layar Moods | — | `moods[]` (`params`, `title`), `total` | Innertube `browse` `FEmusic_moods_and_genres` — **baru: parser kecil** (renderer grid, bentuknya beda dari section list) | Bentuk sama |
| 5 | `GET /api/music/mood` | Playlist per mood | `params`, `browseId` (default `FEmusic_moods_and_genres_category`) | `sections[]` | Innertube `browse` dengan `browseId` + `params` dari request + `parse_home_response` — **baru: satu pemanggilan browse** | Bentuk sama |
| 6 | `GET /api/music/search` | Search | `q` (wajib), `filter` (opsional) | `topResult`, `results[]`, `continuation`, `page` | Innertube `search` via `LocalClient::search()` — **sudah ada, dipakai ulang** | `q` kosong → 400, sama seperti ytapi |
| 7 | `GET /api/music/song` | Detail lagu / Player | `id` | `song` (`id`, `title`, `artists[]`, `album`, `durationSeconds`, `thumbnails[]`) | Innertube `player` (videoDetails + microformat) — **baru: parser dari respons player yang sama dengan audio** | Bentuk sama |
| 8 | `GET /api/music/album` | Detail album | `id` (`MPRE...`) | `album` (detail + daftar lagu) | Innertube `browse` `browseId=MPRE...` — **baru: parser album** (header + daftar lagu dari `musicShelfRenderer`/`musicResponsiveListItemRenderer`, memakai helper yang sudah ada di `local.rs`: `runs`, `thumbs`, `nav_id_type`) | Bentuk sama |
| 9 | `GET /api/music/artist` | Detail artis | `id` (`UC...`) | `artist` (detail + lagu/album teratas) | Innertube `browse` `browseId=UC...` — **baru: parser artis** (header + section list, memakai helper yang sudah ada) | Bentuk sama |
| 10 | `GET /api/music/playlist` | Detail playlist | `id` (`PL...`/`OLAK...`) | `playlist` (detail + daftar lagu) | Innertube `browse` `browseId=PL...`/`VL...` — **baru: parser playlist** (header + daftar lagu) | Bentuk sama |
| 11 | `GET /api/music/audio` | Player — satu-satunya sumber URL stream | `id` | `track` (`best`, `expiresInSeconds`, `expiresAt`, ...) — lihat § Audio di bawah | Innertube `player` via `LocalClient::audio()` — **sudah ada, dipakai ulang** | **Skema BARU (lihat bawah): URL langsung googlevideo, bukan SnapYT** |
| 12 | `GET /api/music/lyrics` | Lirik | `id`, `artist` (wajib), `title` (wajib) | `lyrics` (`plainLyrics`, `syncedLyrics` bila ada, `duration`) | **lrclib** `GET https://lrclib.net/api/get?artist_name=...&track_name=...` (gratis, tanpa key — **terverifikasi live 2026-12-21**, lirik "Negoro Angin" kembali lengkap); fallback lyrics.ovh, lalu kosong | Kontrak sama (artist+title wajib). Bila tidak ada lirik → `plainLyrics` kosong, bukan error |
| 13 | `GET /api/download/v3` | DownloadWorker | `id`, `type` (default `audio`) | `download` + `availableFormats` (`total`, `items[]`: group/label/kind/extension/resolution/bitrateKbps/sizeDisplay/recommended) | Innertube `player` (adaptiveFormats) — **baru: pemetaan format** (lihat § Download) | Bentuk sama; format dihitung dari player, bukan dari SnapYT |
| 14 | `GET /api/download/stream` | DownloadWorker (resumable) | `id` (+ `itag`/`format` dari API sendiri) | Byte stream audio/video, Range → 206 | **302 redirect ke URL googlevideo** dari player response (lihat § Download) | Perilaku sama (Range → 206) karena googlevideo mendukung Range |
| 15 | `GET /healthz` | Monitoring (bukan aplikasi) | — | `{"status":"ok","version":"...","innertube":"ok\|down"}` | Cek mandiri server (sekali panggil Innertube ringan / status terakhir) | **Endpoint baru, milik sendiri** |

### § Audio (endpoint 11) — perbedaan yang disengaja vs ytapi baru

ytapi baru mengembalikan MP3 320 kbps dari SnapYT (`itag: null`, expiry 1 jam). API sendiri **tidak meniru itu** — ia mengembalikan bentuk LAMA yang sudah dipahami client (dan yang sudah ada di sampel `audio.json`):

- `track.best`: itag YouTube asli (251 Opus ~152 kbps untuk kualitas terbaik), `mimeType: "audio/webm; codecs=\"opus\""`, `contentLength` dari player response, URL langsung `googlevideo.com/videoplayback?...`.
- `expiresInSeconds`: ~21540 (6 jam, dari player response) — aturan refresh client (refresh bila sisa < 60 detik) tetap berlaku tanpa perubahan.
- `track.formats`: diisi dari `adaptiveFormats` player response (bukan kosong) — client tidak memakainya hari ini, tapi diisi demi paritas.
- Keuntungan sampingan: stream kembali hemat kuota (Opus ~5,5 MB/lagu, bukan MP3 12,5 MB). Ini bukan tujuan utama cadangan ini, tapi konsekuensi dari memakai Innertube langsung.

### § Download (endpoint 13–14) — pemetaan format dari player response

Respons `player` YouTube membawa `streamingData.adaptiveFormats` — daftar format audio asli beserta URL-nya. Pemetaan ke bentuk `DownloadFormat` ytapi:

| itag YouTube | Bentuk API sendiri | Catatan |
|---|---|---|
| 251 | Opus ~152 kbps, `.webm`/`.opus` | Kualitas tertinggi (audio-only) |
| 250 | Opus ~70 kbps, `.opus` | **Default unduhan (hemat)** — menggantikan "Opus 71 kbps" ytapi; `select_audio_format` di `core/src/models.rs` sudah memilih pola ini, tidak berubah |
| 249 | Opus ~50 kbps, `.opus` | Paling hemat bila 250 tidak ada |
| 140 | M4A ~128 kbps, `.m4a` | Kompatibilitas maksimal |
| 139 | M4A ~48 kbps, `.m4a` | Paling hemat bila Opus tidak didukung pemutar |
| 18, 22, dll (video+audio) | MP4 video+audio | **v1: TIDAK disediakan** — aplikasi hanya mengunduh audio; video menyusul bila dibutuhkan |

- `download.url` (file hasil resolve) = URL googlevideo format terpilih; `download.proxyUrl` = URL `/api/download/stream` milik sendiri; `download.tunnel` = URL googlevideo yang sama (paritas dengan sampel ytapi, yang `tunnel`-nya juga googlevideo).
- `GET /api/download/stream?id=...&itag=250` menjawab **HTTP 302 ke URL googlevideo** (bukan proxy byte). Alasan: nol bandwidth VPS, resume tetap bekerja karena googlevideo mendukung `Range` (dan client OkHttp mengikuti redirect dengan header `Range` tetap terjaga — **wajib dibuktikan di tes T7**; bila terbukti rusak, fallback ke mode proxy: server meneruskan byte + header Range ke googlevideo).
- URL googlevideo kedaluwarsa (~6 jam) — `DownloadWorker` sudah me-resolve ulang per unduhan, jadi tidak ada perubahan perilaku di aplikasi.

## 2. Keputusan stack

**Rekomendasi: Rust + axum + tokio, memakai ulang crate `musictoday-core` sebagai library.**

| Pilihan | Kelebihan | Kekurangan | Vonis |
|---|---|---|---|
| **Rust + axum (rekomendasi)** | Parser Innertube sudah ada dan teruji (115 tes Rust lolos); model serde yang sama → respons JSON identik dengan ytapi tanpa mapping ulang; satu binary statis ~5–10 MB; RAM puluhan MB saat idle; tanpa GC; pola yang sama dengan core yang sudah dipahami tim | Butuh `spawn_blocking` karena `LocalClient` memakai reqwest blocking (lihat §3); compile lebih lambat dari Go/Python | **Dipakai** |
| Go + net/http | Binary tunggal, compile cepat, stdlib HTTP memadai | Seluruh parser Innertube harus ditulis ulang dalam Go (duplikasi ~850 baris `local.rs` + tesnya) — risiko bug baru di tempat yang sudah teruji | Cadangan bila Rust ditolak |
| Node.js (Express/Fastify) | Ekosistem besar; kemungkinan ytapi sendiri Node (tidak terverifikasi) | Parser harus ditulis ulang di JS; runtime lebih berat di VPS; satu proses Node ~50–100 MB RAM idle | Tidak |
| Python + FastAPI | Paling cepat ditulis | Parser ditulis ulang; runtime + dependensi lebih berat; performa per request paling rendah; tidak ada keuntungan dibanding Rust yang kodenya sudah ada | Tidak |

Alasan penentu bukan "Rust lebih cepat" — melainkan **reuse**: satu-satunya pilihan yang tidak menduplikasi ~850 baris logika Innertube + parser + tes yang sudah terbukti bekerja adalah Rust. Setiap pilihan lain berarti menulis ulang bagian tersulit (parsing respons YouTube yang berubah-ubah) dari nol.

Versi: Rust stable yang sama dengan core (1.100.1 saat ini); axum 0.7/0.8 + tokio 1 + tower-http (timeout, limit body, trace). **Tidak ada dependensi berbayar, tidak ada API key.**

## 3. Layout repo

Workspace Cargo di root repo (saat ini `core/` adalah crate mandiri — diubah menjadi anggota workspace; `core/Cargo.toml` tidak berubah isinya):

```
musictoday-rebuild/
├── Cargo.toml                 # BARU: [workspace] members = ["core", "server"]
├── core/                      # TIDAK BERUBAH strukturnya (crate musictoday-core)
│   └── src/
│       ├── local.rs           # DITAMBAH: parser browse baru (album/artis/playlist/moods/
│       │                      #   explore/charts/mood) + pemanggilan browse-nya — lihat §8 T1.
│       │                      #   Fungsi yang sudah ada (home/search/audio + parse_*)
│       │                      #   TIDAK diubah perilakunya.
│       ├── api.rs             # DITAMBAH (T6): rantai fallback sekunder — lihat §4.
│       └── bridge.rs          # DITAMBAH (T6): konstruktor/setter base sekunder — lihat §4.
└── server/                    # BARU: crate musictoday-server (binary axum)
    ├── Cargo.toml             # deps: musictoday-core = { path = "../core" },
    │                          #   axum, tokio, serde, serde_json, tower-http, tracing
    └── src/
        ├── main.rs            # BARU: baca env, bangun router, bind 127.0.0.1:PORT, serve.
        ├── config.rs          # BARU: env vars (BIND_ADDR, PORT, timeouts, rate limit).
        ├── routes.rs          # BARU: 14 handler, satu per endpoint §1 (tipis: panggil
        │                      #   LocalClient/parser, bungkus envelope {"success": ...}).
        ├── innertube.rs       # BARU: pembungkus tipis — jalankan LocalClient (blocking)
        │                      #   di tokio::task::spawn_blocking; tanpa logika parsing baru.
        ├── lyrics.rs          # BARU: client lrclib (+ fallback lyrics.ovh) + cache file
        │                      #   sederhana untuk lirik (lirik jarang berubah).
        ├── download.rs        # BARU: pemetaan adaptiveFormats → DownloadFormat +
        │                      #   handler /api/download/stream (302 ke googlevideo).
        └── health.rs          # BARU: /healthz + probe Innertube berkala (status terakhir).
```

Prinsip pemisahan yang dijaga:

- **Semua logika Innertube tinggal di `core`** (dipakai aplikasi Android DAN server). Server hanyalah "kulit HTTP tipis" di atas core. Bila YouTube berubah, perbaikan parser dilakukan sekali di core, dan aplikasi + server sama-sama mendapat manfaatnya.
- **Parser adalah fungsi murni** atas `serde_json::Value` (`parse_home_response`, `parse_search_response`, `parse_player_response` sudah begitu). Server tidak menulis parser kedua — ia memakai fungsi yang sama.
- **Pola blocking:** `LocalClient` memakai reqwest blocking. Di server async, panggilannya dibungkus `tokio::task::spawn_blocking` (pool default tokio, cukup untuk API cadangan pribadi; bila suatu hari trafik besar, barulah ditulis client async yang memakai ulang fungsi `parse_*` — dicatat sebagai optimasi nanti, bukan sekarang).
- **Envelope respons:** semua handler mengembalikan `{"success": true, ...}` atau `{"success": false, "error": "...", "status": N}` — persis kontrak ytapi, supaya `check_success()` di client tidak perlu berubah.
- **Batas pertahanan (disalin dari pola core):** body respons upstream dibatasi 10 MB (`MAX_RESPONSE_BODY_BYTES`); timeout per percobaan 15 detik; deadline total per operasi 30 detik (audio 20 detik) — nilai yang sama dengan `core/src/api.rs` (F7).
- **Rate limit sederhana:** 60 request/menit per IP (in-memory, `tower_governor` atau penghitung sederhana) — API ini publik tanpa auth (sama seperti ytapi), jadi perlu rem darurat terhadap penyalahgunaan. Tanpa logging IP permanen; hitungan rate limit hanya hidup di memori.
- **Tidak ada state permanen yang wajib ada:** cache lirik + cache home/search boleh berupa file di disk (pola `FileCache` core) — bila hilang, server tetap jalan, hanya lebih lambat. Tidak ada database.

## 4. Desain switching di aplikasi

### Rantai fallback 3 tingkat (per request, di Rust — bukan di Kotlin)

Hari ini `YtapiClient` punya 2 tingkat: ytapi → Local (hanya home/search/audio), dengan syarat error yang boleh fallback: network error, HTTP 403, 5xx (`fallback_eligible` di `core/src/api.rs`). Desain baru menambah tingkat tengah dengan pola yang sama:

```
request (mis. audio(id))
  1. ytapi (primer, https://ytapi.apime.cyou) — bila sukses: selesai, flag mode = Primer.
  2. bila gagal + error fallback-eligible → API sendiri (sekunder, base URL cadangan)
     — bila sukses: selesai, flag mode = Cadangan API.
  3. bila gagal juga + error fallback-eligible → Local/Innertube di HP
     (hanya home/search/audio — sama seperti hari ini)
     — bila sukses: selesai, flag mode = Lokal.
  4. bila semua gagal → error gabungan yang menyebut ketiganya
     (pola pesan existing: "ytapi tidak tersedia (...); jalur Lokal juga gagal: ...").
```

Aturan yang dipertahankan dari implementasi hari ini (F5): **tiap request ytapi yang sukses mengembalikan flag ke Primer** — penanda mode mencerminkan request terakhir, bukan status permanen. Alasan: bila ytapi pulih, aplikasi diam-diam kembali ke jalur utama tanpa perlu restart.

### Perubahan kode (perkiraan)

| Lapisan | File | Perubahan | Perkiraan |
|---|---|---|---|
| Rust core | `core/src/api.rs` | `with_secondary_base(url)` + field `secondary_base: Option<String>`; `get_json`/`get_json_deadline` mencoba base sekunder pada error fallback-eligible sebelum Local; `secondary_active: AtomicBool` + `fallback_mode()` (enum: Primer / CadanganApi / Lokal) menggantikan/mendampingi `fallback_active()` yang sudah ada | ~150–250 baris + tes (tes offline dengan mock server loopback, pola yang sama dengan `core/tests/retry.rs`) |
| Rust bridge | `core/src/bridge.rs` | Konstruktor menerima base sekunder (atau setter `set_secondary_base`) + ekspos `fallback_mode()` via UniFFI; record tidak berubah | ~30–60 baris; **.so di-rebuild + binding diregenerasi** (prosedur yang sama seperti sebelumnya) |
| Kotlin | `app/src/main/java/com/musictoday/MusicTodayApp.kt` | Teruskan URL cadangan (konstanta `BuildConfig`, lihat bawah) ke konstruktor bridge saat membuat `sharedCore` | ~10 baris |
| Kotlin | `HomeViewModel.kt` + `HomeScreen.kt` (dan `PlayerViewModel` bila perlu) | Banner "Mode cadangan" yang sudah ada dibedakan: "Mode cadangan — memakai API sendiri" vs "Mode cadangan — memakai jalur lokal" (teks mengikuti `fallback_mode()` dari bridge) | ~30–50 baris + tes ViewModel |
| Kotlin | (nanti, bukan v1) | Pengaturan base URL oleh pengguna — **belum ada mekanisme settings di aplikasi** (tidak ada SharedPreferences/DataStore hari ini). v1: URL cadangan hardcoded sebagai konstanta + fallback otomatis, tanpa UI pengaturan. UI pengaturan ditambahkan belakangan bila Malik memintanya | — |

### Yang TIDAK berubah di aplikasi

- Seluruh parsing respons (`models.rs`, `parse_*`) — karena API sendiri mengembalikan kontrak yang identik dengan ytapi.
- `DownloadWorker`, `RustAudioSource`, `RustDownloadUrlProvider` — mereka menerima URL dari `DownloadInfo`/`SongStream` apa adanya; sumber URL-nya (ytapi vs API sendiri vs googlevideo) tidak mereka pedulikan.
- Aturan `https_only` di `with_base` (S-05): base sekunder wajib `https://` di produksi; `http://` hanya untuk mock server loopback di tes — sama seperti hari ini.

## 5. Hosting + deployment di VPS Boxd

VPS: `zigma.nyc.boxd.sh`, 8 vCPU, 31 Gi RAM, Ubuntu 24.04.5, Docker 29.1.3, systemd 255. Dipakai bersama proyek AI Animation Factory — **server API harus dibatasi sumber dayanya agar tidak mengganggu worker animasi.**

### Arsitektur runtime

```
HP (aplikasi)
  │  HTTPS (443)
  ▼
Caddy (reverse proxy, :443, TLS otomatis)
  │  HTTP loopback 127.0.0.1:8080
  ▼
musictoday-server (systemd service, binary Rust)
  │  HTTPS keluar
  ├─► music.youtube.com / www.youtube.com (Innertube)
  └─► lrclib.net (lirik)
Media (audio/video) TIDAK pernah lewat VPS — langsung Google → HP.
```

### Systemd (mirip pola worker animasi yang sudah ada)

- Unit `musictoday-api.service` (user service `boxd`, seperti `animation-factory-worker.service`): `ExecStart=/home/boxd/musictoday-api/server`, `Restart=on-failure`, `RestartSec=5`.
- Batas sumber daya di unit: `MemoryMax=512M`, `CPUQuota=50%` — server JSON tidak butuh lebih; ini melindungi worker animasi.
- Log ke journald (`journalctl -u musictoday-api`), format log JSON sederhana via `tracing`.
- Update: `git pull` + `cargo build --release` + `systemctl --user restart musictoday-api` (nanti dibuatkan skrip `scripts/deploy-api.sh` di gelombang build — bukan di dokumen ini).

### Reverse proxy: Caddy (rekomendasi)

- Satu binary, konfigurasi ~10 baris (`Caddyfile`): domain → `reverse_proxy 127.0.0.1:8080`; TLS otomatis via Let's Encrypt; perpanjangan sertifikat otomatis.
- Alternatif nginx + certbot: lebih banyak potongan yang bergerak (dua service + cron renew) — tidak dipilih tanpa alasan.

### TLS Rp0 — evaluasi jujur

| Opsi | Butuh domain milik Malik? | Cara kerja | Vonis |
|---|---|---|---|
| **DuckDNS + Caddy + Let's Encrypt (rekomendasi)** | Tidak — subdomain gratis `namapilihan.duckdns.org` | DuckDNS memberi subdomain gratis (tidak kedaluwarsa selama dipakai berkala); Caddy meminta sertifikat Let's Encrypt untuk subdomain itu | **Dipakai.** Rp0, hostname stabil, sertifikat valid, pola standar |
| **Tailscale Funnel** | Tidak | Tailscale gratis (personal) di VPS; Funnel mengekspos `https://<mesin>.<tailnet>.ts.net` ke internet publik dengan sertifikat valid; HP tidak perlu memasang Tailscale (Funnel itu publik) | **Cadangan bila DuckDNS bermasalah.** Rp0, tanpa domain, tanpa port terbuka. Kelemahan: bergantung pada infra Tailscale; nama host kurang "milik sendiri" |
| Domain sendiri + Let's Encrypt | Ya — domain termurah ~Rp15–150 ribu/tahun | Caddy + Let's Encrypt seperti di atas, dengan domain `.com/.id/.xyz` milik Malik | Paling rapi, tapi **bukan Rp0** — hanya bila Malik memang mau beli domain |
| Cloudflare Tunnel (quick tunnel `trycloudflare.com`) | Tidak | URL acak, berubah tiap restart | **Tidak layak** — URL tidak stabil, tidak bisa di-hardcode di aplikasi |
| Cloudflare Tunnel (named tunnel) | Ya — butuh zone/domain di Cloudflare | Stabil, tanpa port terbuka | Layak, tapi butuh domain — sama seperti opsi domain sendiri |
| Endpoint HTTPS dari Boxd | Tidak diketahui | Mungkin Boxd menyediakan URL publik untuk VPS — **belum terverifikasi** | **Pertanyaan terbuka (lihat §9)** — bila ada, ini opsi termudah |

**Tanpa domain sendiri, yang bisa jalan:** DuckDNS (rekomendasi) atau Tailscale Funnel. Keduanya Rp0 dan memberi URL HTTPS stabil yang bisa di-hardcode sebagai base URL cadangan di aplikasi.

### Port dan akses

- Caddy mendengarkan 443 (dan 80 hanya untuk tantangan ACME Let's Encrypt). Server Rust hanya mendengarkan loopback `127.0.0.1:8080` — tidak diekspos langsung ke internet.
- Firewall VPS: hanya 22 (SSH, sudah ada) + 80/443 yang perlu terbuka. Bila Boxd membatasi port (seperti SSH-nya yang memakai port 17238), aturan port untuk 80/443 harus diperiksa saat deployment — dicatat sebagai risiko deployment, bukan asumsi.

## 6. Risiko IP reputation + rencana tes (GATE 0 — jalankan DULU)

**Ini risiko terbesar seluruh proyek cadangan.** Server di VPS menelepon Innertube dari IP datacenter Boxd. YouTube secara rutin memblokir IP datacenter dengan `LOGIN_REQUIRED: Sign in to confirm you're not a bot` — VM ini sudah kena (audio jalur Lokal gagal live dengan pesan itu sejak 2026-12-20). IP VPS **belum pernah diuji** untuk Innertube.

### Gate 0 — tes IP VPS (10 menit, SEBELUM membangun apa pun)

> CATATAN: Desain ini tidak menjalankan tes ini (tidak ada akses SSH di sini). Langkahnya ditulis untuk dijalankan nanti bersama Malik dari VPS.

```bash
# 1. SSH ke VPS Boxd (kredensial milik Malik, seperti biasa).
# 2. Tes browse (home) Innertube — tiru LocalClient (WEB_REMIX, Chrome UA):
curl -s -m 20 -X POST "https://music.youtube.com/youtubei/v1/browse?key=AIzaSyC9XL3ZjWddXya6X74iP0QjVhG7Y5b9g" \
  -H "Content-Type: application/json" \
  -H "User-Agent: Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36" \
  -H "Origin: https://music.youtube.com" \
  -d '{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20261117.06.00"}},"browseId":"FEmusic_home"}' \
  | head -c 400
# 3. Tes player (audio) — POST ke /youtubei/v1/player dengan videoId lagu:
curl -s -m 20 -X POST "https://music.youtube.com/youtubei/v1/player?key=AIzaSyC9XL3ZjWddXya6X74iP0QjVhG7Y5b9g" \
  -H "Content-Type: application/json" \
  -H "User-Agent: Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1" \
  -d '{"context":{"client":{"clientName":"IOS","clientVersion":"21.03.38","deviceModel":"iPhone16,2"}},"videoId":"BLQPNaBklGA"}' \
  | python3 -c "import json,sys; d=json.load(sys.stdin); print('playability:', (d.get('playabilityStatus') or {}).get('status'), '| reason:', (d.get('playabilityStatus') or {}).get('reason'))"
# 4. Tes lrclib:
curl -s -m 20 "https://lrclib.net/api/get?artist_name=Denny%20Caknan&track_name=Negoro%20Angin" | head -c 200
# 5. Catat hasilnya (tanggal, IP VPS, status tiap tes) ke docs/API-OWN-IPTEST.md
```

### Pohon keputusan hasil Gate 0

| Hasil | Artinya | Keputusan |
|---|---|---|
| browse + player OK dari VPS | IP VPS diterima YouTube | **Lanjut bangun (T1–T8).** Ulangi tes berkala — reputasi IP bisa berubah sewaktu-waktu |
| browse OK, player `LOGIN_REQUIRED` | Home/search bisa, audio tidak | API sendiri hanya berguna sebagai cadangan metadata — **tanyakan Malik**: lanjut dengan cakupan terbatas, atau hentikan |
| browse + player keduanya `LOGIN_REQUIRED`/403 | IP VPS diblokir | **Hentikan proyek API sendiri** sebagai cadangan penuh. Opsi yang tersisa: tetap pakai ytapi (IP-nya evidently diterima) + jalur Lokal di HP; atau cari jalan keluar yang tidak Rp0 (tidak direkomendasikan tanpa keputusan Malik) |
| lrclib gagal dari VPS | Lirik cadangan mati | Bukan fatal — lirik tetap bisa dari ytapi; API sendiri mengembalikan lirik kosong bila lrclib mati |

Catatan jujur: **reputasi IP bukan sekali tes lalu aman selamanya.** IP yang hari ini diterima bisa diblokir bulan depan bila YouTube mengubah ambang batasnya. Karena itu monitoring (§7) wajib ada, dan rantai fallback 3 tingkat (§4) adalah pengaman terakhir — bila API sendiri mati, aplikasi jatuh ke jalur Lokal di HP, bukan mati total.

Risiko lain yang dicatat (bukan untuk v1): YouTube bisa mewajibkan `PO_TOKEN` / cookie untuk sebagian konten (saat ini `LocalClient` bekerja tanpa keduanya — terbukti live). Bila suatu hari diwajibkan, API sendiri perlu mekanisme token — itu pekerjaan desain lanjutan, bukan penghenti v1.

## 7. Rencana perawatan

### Apa yang rusak saat YouTube berubah

1. **Bentuk respons Innertube berubah** (field dipindah/diganti nama, renderer baru) → parser di `core/src/local.rs` gagal → endpoint terkait mengembalikan error. Ini yang paling sering terjadi.
2. **Endpoint Innertube berubah** (browseId baru, parameter wajib baru, konteks client ditolak) → perlu penyesuaian `post()` / `ClientProfile`.
3. **Audio/player berubah** (format baru, URL ditandatangani ulang) → `parse_player_response` perlu penyesuaian.
4. **lrclib berubah/mati** → lirik kosong (bukan fatal; ada fallback lyrics.ovh lalu kosong).
5. **Sertifikat TLS / DuckDNS kedaluwarsa** → Caddy memperpanjang otomatis; bila gagal, `/healthz` dari luar mati duluan — ketahuan dari monitoring.

### Bagaimana ketahuannya (monitoring sederhana, Rp0)

- **`/healthz` + probe berkala:** systemd timer (tiap jam) menjalankan skrip `curl` ke `/healthz` + satu `GET /api/music/audio?id=...` (lagu tetap, mis. `BLQPNaBklGA`) dan mencatat hasilnya ke log. Bila 2 probe berturut-turut gagal → baris log `API-OWN-DOWN` yang mudah dicari.
- **Penghitung error di log server:** setiap error dicatat dengan endpoint + jenis error (pola yang sama dengan `Error::Api` di core). Lonjakan error parsing pada satu endpoint = sinyal YouTube berubah.
- **Sinyal dari aplikasi:** flag `fallback_mode()` di aplikasi (Primer/CadanganApi/Lokal) adalah detektor lapangan — bila banyak pengguna tiba-tiba jatuh ke "Lokal", berarti ytapi DAN API sendiri bermasalah.
- **Tidak ada alerting otomatis di v1** (bot Telegram dsb. butuh token + setup — dicatat sebagai opsional, bukan wajib). Malik/operator memeriksa log secara berkala; skrip probe menulis ringkasan harian yang bisa dibaca dalam 1 menit.

### Siapa yang memperbaiki

- Perbaikan parser mengikuti pola yang sudah dipakai tim selama ini: **TDD dengan fixture** — simpan respons Innertube live sebagai fixture di `core/tests/fixtures/` (bernama + bertanggal, tidak pernah ditimpa diam-diam — pelajaran dari tim 50: sampel yang di-refresh live merusak tes), tulis tes gagal dulu, perbaiki parser, hijau, commit.
- Perbaikan dilakukan di `core` sekali — aplikasi Android dan server sama-sama mendapat manfaatnya (alasan utama pemisahan §3).
- Bila yang rusak adalah sisi server saja (Caddy, systemd, sertifikat), perbaikannya adalah operasional VPS — didokumentasikan di `docs/API-OWN-RUNBOOK.md` pada gelombang build (bukan di dokumen desain ini).

## 8. Breakdown tugas implementasi (gelombang build berikutnya)

Urutan ini penting — **Gate 0 dulu**, karena hasilnya menentukan apakah T1–T8 layak dikerjakan.

| Gelombang | Tugas | File utama | Ketergantungan |
|---|---|---|---|
| **Gate 0** | Tes IP VPS (langkah §6) + tulis `docs/API-OWN-IPTEST.md` | (tidak ada kode) | Akses SSH Malik ke VPS |
| T1 | Parser browse baru di core: album, artis, playlist, moods, explore, charts, mood + fixture Innertube live + tes (TDD) | `core/src/local.rs`, `core/tests/fixtures/innertube-{album,artist,playlist,moods,explore,charts,mood}.json`, `core/tests/local_browse.rs` (baru) | Gate 0 lolos |
| T2 | Kerangka server: workspace root `Cargo.toml`, crate `server/`, router axum, `/healthz`, config env, logging, rate limit, batas body 10 MB | `Cargo.toml`, `server/Cargo.toml`, `server/src/{main,config,health}.rs` | T1 (atau paralel — kerangka tidak butuh parser) |
| T3 | Rute home/search/audio/song memakai `LocalClient` via `spawn_blocking` + envelope sukses/error | `server/src/{routes,innertube}.rs` | T1, T2 |
| T4 | Rute album/artist/playlist/moods/mood/explore/charts | `server/src/routes.rs` (+ parser T1) | T1, T2 |
| T5 | Lirik (lrclib + fallback lyrics.ovh + cache) + download/v3 (pemetaan format) + download/stream (302 ke googlevideo) | `server/src/{lyrics,download}.rs` | T2 (lirik mandiri dari T1) |
| T6 | Switching client: rantai fallback sekunder di `api.rs` + bridge + wiring Kotlin + penanda mode UI + tes | `core/src/{api,bridge}.rs`, `core/tests/*`, `app/.../MusicTodayApp.kt`, `HomeViewModel.kt`, `HomeScreen.kt`, rebuild `.so` + binding | T3–T5 (kontrak harus stabil dulu) |
| T7 | Deploy VPS: systemd unit + Caddy + DuckDNS (atau Tailscale Funnel) + uji paritas live 14 endpoint (API sendiri vs ytapi, diff respons) + uji resume download (Range lewat redirect) | `server/Caddyfile`, `server/musictoday-api.service`, `scripts/deploy-api.sh`, `docs/API-OWN-PARITY.md` | T1–T6, akses SSH Malik |
| T8 | Monitoring: systemd timer probe per jam + runbook operasional + LEDGER + penutup | `server/scripts/health-probe.sh`, `docs/API-OWN-RUNBOOK.md`, `LEDGER.md` | T7 |

Perkiraan ukuran (bukan janji): T1 ~400–600 baris (parser + tes), T2 ~200 baris, T3–T5 ~400–600 baris, T6 ~250–350 baris (Rust + Kotlin + tes), T7–T8 dokumen + skrip. Total gelombang build ini sebanding dengan satu fix pass besar — bukan proyek berminggu-minggu — **dengan catatan Gate 0 lolos dan tidak ada kejutan YouTube di tengah jalan.**

## 9. Pertanyaan terbuka — butuh jawaban Malik sebelum implementasi

1. **Hostname cadangan:** DuckDNS gratis (`nama.duckdns.org`), Tailscale Funnel (`https://<mesin>.<tailnet>.ts.net`), atau Malik punya domain sendiri? (Rekomendasi desain: DuckDNS.)
2. **Apakah VPS Boxd boleh dipakai untuk service publik?** Apakah Boxd menyediakan URL HTTPS publik untuk VPS ini, dan apakah port 80/443 boleh dibuka? (Bila tidak, deployment harus lewat tunnel — lihat §5.)
3. **Apakah service 24/7 di VPS yang sama dengan proyek animasi disetujui?** Batas sumber daya yang diusulkan: `MemoryMax=512M`, `CPUQuota=50%` — apakah angka itu OK?

> **Catatan 2026-12-21 03:35 WIB (dari Malik): VPS Boxd akan dihibernasi nanti.**
> Artinya hosting API sendiri di Boxd **tidak bisa diandalkan sebagai service 24/7**
> — saat VPS hibernasi, API cadangan ikut tidur dan aplikasi jatuh kembali ke
> ytapi → Lokal. Sebelum implementasi, perlu dipastikan: kapan/jadwal hibernasinya,
> apakah service bangun otomatis saat ada request masuk, dan apakah hibernasi ini
> mengubah jawaban pertanyaan 2–3 di atas. Bila VPS memang tidak 24/7, alternatif
> hosting (bukan Boxd) harus diputuskan sebelum membangun — jangan bangun server
> yang setengah waktu mati.
4. **Nama subdomain yang diinginkan** (bila DuckDNS): mis. `musictoday-api.duckdns.org`?
5. **Bolehkah server mencatat log request?** Hanya endpoint + status + latensi (tanpa isi pribadi, tanpa IP permanen) — untuk monitoring §7.
6. **Bila Gate 0 gagal (IP VPS diblokir YouTube):** hentikan proyek API sendiri, atau lanjutkan sebagai cadangan metadata saja (tanpa audio)?
7. **Apakah base URL cadangan boleh di-hardcode di aplikasi (v1)?** Atau Malik mau ada pengaturan di aplikasi untuk mengganti/mematikan URL cadangan (butuh UI settings — belum ada mekanismenya hari ini)?
