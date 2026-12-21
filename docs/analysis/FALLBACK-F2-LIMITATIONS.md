# Keterbatasan Fallback F2 — Jalur Lokal (Innertube) Bukan Jalur Utama

- **Dokumen:** FALLBACK-F2-LIMITATIONS.md (worker F1 — dokumentasi keterbatasan F2)
- **Tanggal:** 2026-12-21
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Status:** baca-saja — dokumen ini tidak mengubah kode apa pun.
- **Ruling yang didokumentasikan:** F2, keputusan Malik 2026-12-21 00:18 WIB
  (LEDGER.md): **ytapi TETAP jalur utama aplikasi. Jalur Lokal HANYA cadangan
  (home/search); audio Lokal yang gagal live (LOGIN_REQUIRED) dicatat sebagai
  keterbatasan yang DITERIMA dan TIDAK diperbaiki sekarang. Aplikasi TIDAK
  boleh menjadi local-only.**

Dokumen ini adalah catatan yang lengkap dan jujur tentang apa yang gagal,
apa yang masih jalan, apa dampaknya bagi pengguna, dan apa yang dilarang.
Semua klaim di bawah ini bersumber pada file yang dibaca untuk tugas ini:
LEDGER.md, `docs/analysis/TASK8-INTEGRATION.md`,
`docs/analysis/REGRESSION-REPORT.md`, `core/src/local.rs`,
`core/tests/local_fallback.rs`, dan `core/src/api.rs`.

---

## 1. Ringkasan satu paragraf

Aplikasi punya dua jalur ke data YouTube Music. Jalur utama adalah proxy
ytapi (`https://ytapi.apime.cyou`) dan jalur cadangan adalah panggilan
langsung ke Innertube YouTube (`core/src/local.rs`, `LocalClient`).
Cadangan ini **hanya menutupi home dan search secara andal**. Untuk audio,
cadangan ini **gagal secara intermiten di live** karena YouTube
mengembalikan `LOGIN_REQUIRED` ("Sign in to confirm you're not a bot")
pada endpoint player — bot-check YouTube terhadap IP/jaringan ini.
Kegagalan itu sudah diamati, direproduksi, dan **diterima sebagai
keterbatasan oleh Malik (ruling F2)**. Artinya: bila ytapi mati, pengguna
masih bisa melihat Beranda dan hasil pencarian, tetapi **mengetuk lagu
kemungkinan besar tidak memutar apa pun**.

---

## 2. Apa persisnya yang gagal

### 2.1 Audio Lokal live — `LOGIN_REQUIRED` pada endpoint player

- **Kode yang terlibat:** `LocalClient::audio()` (`core/src/local.rs`).
  Ia mencoba dua profil Innertube secara berurutan, mengikuti
  `LocalScraper` APK asli:
  1. `player` di `www.youtube.com` dengan konteks `IOS_PRODUCER`
     (`com.google.ios.youtubeproducer/0.147.945`);
  2. bila gagal, `player` di `music.youtube.com` dengan konteks `IOS`
     (`com.google.ios.youtube/21.03.38`).
  Bila keduanya gagal, error terakhir yang dikembalikan.
- **Titik gagal:** `parse_player_response()` menolak respons yang
  `playabilityStatus.status`-nya bukan `"OK"`. YouTube mengembalikan
  `status: "LOGIN_REQUIRED"` dengan `reason: "Sign in to confirm you're
  not a bot"`, sehingga parser mengembalikan error
  `player: LOGIN_REQUIRED: Sign in to confirm you're not a bot`.
- **Pesan error gabungan yang dilihat di log/tes** (saat ytapi mati dan
  Lokal juga gagal, `core/src/api.rs::fallback_err`):
  > `ytapi tidak tersedia (network: error sending request for url
  > (http://127.0.0.1:9/api/music/audio?id=BLQPNaBklGA)); jalur Lokal
  > juga gagal: API 0: player: LOGIN_REQUIRED: Sign in to confirm
  > you're not a bot`
  Pesan ini **menyebut kedua sumber** (bukan panic) — itu perilaku yang
  disengaja dan sudah dites (`live_both_dead_returns_clear_error_not_panic`).

### 2.2 Bukti live: gagal intermiten, bukan gagal permanen

Sumber: `docs/analysis/REGRESSION-REPORT.md` §4b (live run 2026-12-20
23:46–23:53 WIB, HEAD `ed5bd80`).

| Run | Waktu (UTC) | Hasil `local_fallback` live |
|---|---|---|
| Baseline `-- --ignored` | 16:01–16:07 | 4/4 lolos |
| Final `-- --ignored` (plain) | 16:47 | `live_fallback_search_and_audio_when_ytapi_dead` **GAGAL**; 3 lolos |
| Rerun tes tunggal | 16:47:27 | tes yang sama **GAGAL lagi** (reproduksibel saat itu) |
| Final `-- --ignored --no-fail-fast` | ±16:52 | tes tadi **lolos**, `live_local_home_search_audio` **GAGAL**; 3 lolos |
| Rerun tes tunggal | 16:52:54 | `live_local_home_search_audio` **lolos** (exit 0) |

Pola "gagal 2x lalu lolos; tes saudara gagal 1x lalu lolos" adalah ciri
bot-check YouTube yang **intermiten**, bukan bug kode: `core/src/local.rs`
(mtime 15:57 UTC) dan `core/tests/local_fallback.rs` (mtime 15:55 UTC)
keduanya terakhir diubah SEBELUM baseline (16:01 UTC); tidak ada edit
pada file-file itu selama watch. Laporan integrasi Task 8
(`TASK8-INTEGRATION.md` §1.2, ~23:05 WIB) mencatat live 4/4 lolos pada
jam itu — jadi audio Lokal **pernah berhasil live**, lalu mulai
ditolak secara berkala.

**Kesimpulan yang jujur:** audio Lokal TIDAK bisa diandalkan. Ia kadang
berhasil, kadang ditolak `LOGIN_REQUIRED`, tanpa pola yang bisa
diprediksi dari sisi aplikasi. Tidak ada retry, header, atau konteks
klien lain di dalam kode yang mengubah hasil ini (lihat §7 tentang apa
yang dilarang).

### 2.3 Mengapa player yang kena, bukan browse/search

- Home/search memakai endpoint `browse`/`search` dengan konteks
  `WEB_REMIX` (Chrome desktop). Di semua live run yang dicatat,
  browse/search Lokal **tidak pernah** terkena `LOGIN_REQUIRED`.
- Player memakai konteks iOS (`IOS` / `IOS_PRODUCER`) — dan justru
  endpoint player-lah yang YouTube jaga dengan bot-check pada
  IP/jaringan ini. Konteks iOS untuk browse ditolak YouTube dengan 400
  `INVALID_ARGUMENT`, jadi tidak ada alternatif konteks yang bisa
  dipakai untuk player tanpa mengubah desain (dan mengubahnya adalah
  "memperbaiki" audio Lokal — dilarang ruling F2, lihat §7).
- Catatan penting: bot-check ini diamati dari **IP egress VM/sandbox
  ini**. Perilaku di HP pengguna nyata (IP seluler/Wi-Fi berbeda) **BELUM
  PERNAH diuji** — bisa lebih longgar, bisa sama, bisa lebih ketat.
  Jangan klaim apa pun tentang perilaku di perangkat sebelum ada
  pengukuran di perangkat.

### 2.4 Apa yang TIDAK rusak (agar tidak salah diagnosis)

- **Parser audio Lokal benar.** Tes offline `parse_player_fixture_returns_stream`
  lolos terhadap fixture respons Innertube asli yang direkam 2026-12-20
  (`core/tests/fixtures/innertube-player.json`): lagu "Negoro Angin"
  (Denny Caknan), durasi 313 dtk, format terbaik Opus itag 251,
  `expiresInSeconds` 21540 (~6 jam) — sama seperti yang dikembalikan
  ytapi. Jadi bila YouTube mengembalikan `playabilityStatus: OK`,
  kode ini menghasilkan `SongStream` yang valid.
- **Tes offline fallback 5/5 hijau** (`cargo test`, suite
  `local_fallback`): parse browse/search/player + error yang jelas
  untuk `LOGIN_REQUIRED` dan untuk "tidak ada stream audio".
- **Jalur utama ytapi sehat pada pengukuran terakhir.** Probe
  `./scripts/probe-api.sh`: 15/15 endpoint utama OK di baseline dan
  final laporan regresi; live `live_api` dan `live_filters` 6/6 lolos.
  Kegagalan hanya ada di jalur fallback Lokal, bukan di ytapi.
- **Suite Rust penuh di HEAD kerja terakhir:** `cargo test` 115 passed,
  0 failed, 18 ignored (Fix Pass 4 + clippy/fmt, LEDGER.md).

---

## 3. Apa yang masih jalan

### 3.1 Home dan search dari jalur Lokal — berfungsi

Bila ytapi gagal dengan error yang layak difallback (lihat §3.3),
`YtapiClient::home()` dan `YtapiClient::search()` mencoba `LocalClient`
dan mengembalikan data dengan bentuk yang sama (`HomeResponse` /
`SearchResponse`):

- `home()`: POST `browse` (`browseId: FEmusic_home`, WEB_REMIX) →
  `parse_home_response`. Shelf yang tidak dikenal (mis. tastebuilder)
  dilewati. Fixture offline: 2 section ("The holiday season", 10 item;
  "Song mixes", 20 item).
- `search()`: POST `search` (WEB_REMIX) → `parse_search_response`,
  termasuk top result (`musicCardShelfRenderer`) dan hasil daftar.
  Filter songs/videos/albums/artists/playlists dipetakan ke `params`
  Innertube dari `LocalScraper.FILTERS`.
- Bukti live: `live_fallback_home_when_ytapi_dead` lolos di semua run
  final; pada `live_fallback_search_and_audio_when_ytapi_dead` yang
  gagal, kegagalan terjadi pada langkah **audio** (baris 155), setelah
  langkah **search** berhasil. Jadi home/search Lokal terbukti jalan
  live, berulang kali.

### 3.2 Flag fallback + banner "mode cadangan" — sudah ter-wiring

Celah integrasi yang dicatat `TASK8-INTEGRATION.md` §2 (bridge tidak
mengaktifkan fallback, flag tidak ter-expose, tidak ada penanda UI)
**sudah ditutup** oleh fix pass berikutnya (LEDGER.md):

- `MusicToday::new()` di `core/src/bridge.rs` memanggil
  `YtapiClient::new()?.with_fallback()` — satu instance bersama
  (`MusicTodayApp.sharedCore`, F4/F5) dipakai repository, audio source,
  dan download provider.
- `fallback_active()` diekspos via UniFFI (`fallbackActive()` di Kotlin,
  `MusicRepository.isFallbackActive()`), dibaca `HomeViewModel`
  (StateFlow, dibaca tiap load home termasuk di `catch`).
- Banner tampil di `HomeScreen.kt`:
  > **"Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas"**
- **Semantik flag (F5):** flag mencerminkan **request terakhir yang
  berhasil**, bukan "pernah fallback sekali". `clear_fallback()`
  dipanggil pada tiap request ytapi yang sukses, jadi banner muncul
  saat data terakhir datang dari Lokal dan hilang sendiri saat ytapi
  pulih. Tidak perlu restart aplikasi.
- **Batasan penanda UI yang masih ada:** banner hanya ada di layar
  **Home**. Layar Search dan Player tidak menampilkan penanda mode
  cadangan (grep `Mode cadangan` di `app/src/main/java` hanya mengenai
  `HomeScreen.kt` dan komentar di `MusicTodayApp.kt`). Pengguna yang
  sedang di layar Search saat fallback aktif tidak melihat banner.

### 3.3 Kapan fallback dipicu — dan kapan TIDAK

`fallback_eligible()` (`core/src/api.rs`):

| Error ytapi | Fallback ke Lokal? |
|---|---|
| Network error (tidak terjangkau, timeout koneksi) | ✅ Ya |
| HTTP 403 (mis. Cloudflare) | ✅ Ya |
| HTTP 5xx | ✅ Ya |
| HTTP 400 / 404 | ❌ Tidak — dikembalikan apa adanya |
| HTTP 429 (rate-limit) | ❌ Tidak — dikembalikan apa adanya |
| JSON rusak / parsing gagal | ❌ Tidak |
| Deadline operasi terlampaui (30 dtk home/search, 20 dtk audio — F7) | ❌ Tidak — sengaja bukan fallback-eligible (`Error::Api` status 0) |

Implikasi: **ytapi yang lambat tapi tidak mati** (melebihi deadline)
tidak memicu fallback; pengguna mendapat error deadline. **ytapi yang
me-rate-limit aplikasi** (429) juga tidak memicu fallback.

### 3.4 Yang TIDAK punya jalur fallback sama sekali

Sesuai spesifikasi Task 8 ("hanya untuk home/search/audio — bukan
seluruh API"), metode berikut **tidak pernah** mencoba jalur Lokal:

- `song()` (detail lagu), `lyrics()`, `album()`, `artist()`,
  `playlist()`, `moods()`, `mood()`, `download()`, `explore()`,
  `charts()`.
- Bila ytapi mati, layar-layar itu gagal apa adanya. Ini bukan bug;
  ini batasan desain yang diketahui — tetapi pengguna akan merasakannya
  (lihat §4).

### 3.5 Cache — interaksi yang perlu dipahami

- Home di-cache 1 jam, search di-cache TTL 300 detik per query+filter
  (ruling M7). Cache hit **tidak menyentuh jaringan**, jadi tidak
  memicu fallback dan tidak mengubah flag.
- Artinya: saat ytapi baru saja mati, home/search masih bisa tampil
  dari cache (tanpa banner) sampai TTL habis; setelah itu request
  jaringan gagal → fallback Lokal → banner muncul. Perilaku ini benar
  dan tidak perlu diubah.

---

## 4. Dampak bagi pengguna

### 4.1 Skenario normal (ytapi hidup)

Tidak ada dampak. Semua jalur lewat ytapi; banner tidak muncul; audio
dari `audio()` ytapi (Opus itag 251, ~152 kbps, kadaluarsa ~6 jam,
refresh bila `expiry < 60s`).

### 4.2 Skenario ytapi mati sementara (kasus yang dirancang untuk fallback)

Urutan yang dialami pengguna:

1. **Beranda tetap tampil.** Data datang dari Lokal; banner muncul di
   atas layar Home: *"Mode cadangan — memakai jalur lokal, sebagian
   fitur mungkin terbatas"*. Pengguna bisa menjelajah section dan
   mengetuk hasil.
2. **Pencarian tetap tampil.** Hasil cari datang dari Lokal. Tidak ada
   banner di layar Search, jadi pengguna di layar ini tidak diberi tahu
   bahwa ia sedang memakai jalur cadangan.
3. **Mengetuk lagu kemungkinan besar GAGAL diputar.** Inilah dampak
   inti keterbatasan F2. `audio()` ytapi gagal → fallback ke audio
   Lokal → YouTube menjawab `LOGIN_REQUIRED` (intermiten). Hasilnya:
   player gagal memutar; error disalurkan ke pengguna lewat
   `PlayerRepository.playbackError` (StateFlow, pesan Bahasa Indonesia,
   tanpa stack trace — I2) dan `PlaybackService` melakukan pause +
   `SessionResult.RESULT_ERROR` (bukan diam-diam sukses). Lagu tidak
   berbunyi; antrean tidak maju otomatis ke lagu berikut dari jalur
   yang sama (autoplay lewat `playbackEnded` tidak terpicu karena tidak
   ada playback yang berakhir).
4. **Detail artis/album/playlist, lirik, dan unduhan gagal total.**
   Tidak ada fallback untuk endpoint-endpoint itu; layar menampilkan
   error biasa. Lirik (synced maupun plain) tidak tampil karena
   `lyrics()` hanya ada di ytapi.
5. **Bila ytapi pulih**, request berikutnya sukses → flag di-reset →
   banner hilang sendiri. Tidak ada tindakan dari pengguna.

**Yang pengguna LIHAT, diringkas:**

| Layar / aksi | Saat ytapi mati |
|---|---|
| Home | Berisi konten (dari Lokal) + banner "Mode cadangan…" |
| Search | Berisi hasil (dari Lokal), tanpa banner |
| Tap lagu → putar | Gagal (kemungkinan besar): pesan error playback, lagu tidak berbunyi |
| Detail artis/album/playlist | Gagal (error) |
| Lirik | Gagal (error) |
| Unduh lagu | Gagal (error) |
| Banner | Hilang sendiri saat ytapi pulih |

### 4.3 Skenario ytapi mati DAN YouTube memblokir total jalur Lokal

Bila `browse`/`search` Lokal juga mulai ditolak (belum terjadi sampai
laporan ini ditulis, tetapi mungkin — bot-check bisa meluas):

- Home dan search gagal; error menyebut kedua sumber, mis.
  `ytapi tidak tersedia (…); jalur Lokal juga gagal: …` — bukan panic,
  bukan layar kosong tanpa penjelasan.
- Aplikasi praktis tidak berguna sampai ytapi pulih: tidak ada konten,
  tidak ada audio, tidak ada lirik/unduhan.
- Ini adalah mode gagal total yang diterima sebagai risiko (Malik
  menerima risiko kematian API sejak 2026-12-20 21:12 WIB; ruling F2
  hanya menambahkan bahwa audio Lokal tidak diperbaiki).

### 4.4 Skenario ytapi mati PERMANEN (bukan sementara)

Ruling F2 tidak mengubah fakta ini: **bila ytapi mati permanen,
aplikasi kehilangan kemampuan memutar audio secara permanen** sampai
keputusan berubah (lihat §8 tentang kondisi peninjauan ulang).
Home/search dari Lokal tetap jalan (selama YouTube tidak memblokir
browse/search), tetapi aplikasi menjadi "browser katalog yang tidak
bisa memutar" — jauh di bawah janji produk sebagai pemutar musik.
Ini adalah konsekuensi yang sudah dicatat di LEDGER.md pada ruling F2
("Cost if wrong: bila ytapi mati, audio tidak bisa diputar dari
cadangan sampai keputusan berubah") dan diterima Malik.

### 4.5 Perbedaan kualitas/konten jalur Lokal vs ytapi

- Konten home/search Lokal adalah respons Innertube mentah yang
  diparse toleran: field hilang dilewati, shelf tak dikenal dilewati.
  Urutan/kelengkapan section bisa berbeda dari yang dikembalikan ytapi.
- Thumbnail memakai URL Innertube langsung.
- Stream audio Lokal (bila berhasil) memilih format non-`audio/mp4`
  dulu lalu bitrate tertinggi — dalam praktik Opus itag 251 seperti
  ytapi — tetapi **format `signatureCipher` (URL terenkripsi) dilewati
  tanpa dipecahkan**, sehingga sebagian lagu bisa tidak punya stream
  yang bisa dipakai meski `playabilityStatus: OK`.
- Tidak ada perbedaan yang dijanjikan kepada pengguna selain banner;
  banner memang sengaja berbunyi "sebagian fitur mungkin terbatas".

---

## 5. Skenario lengkap: bila ytapi mati

Langkah demi langkah, dari sisi sistem dan sisi pengguna:

1. **Deteksi:** request `home()`/`search()`/`audio()` ke
   `https://ytapi.apime.cyou` gagal (network error / 403 / 5xx) atau
   request lain gagal tanpa fallback (429, 400/404, deadline).
2. **Home/search:** `YtapiClient` mencoba `LocalClient` (browse/search
   WEB_REMIX). Berhasil → konten tampil + flag `fallback_active = true`
   → banner di Home. Gagal → error gabungan "ytapi …; jalur Lokal juga
   gagal: …".
3. **Audio:** `audio()` ytapi gagal → `LocalClient::audio()` mencoba
   player IOS_PRODUCER lalu IOS. Seringkali YouTube menjawab
   `LOGIN_REQUIRED` → error gabungan → `PlayerRepository` mengisi
   `playbackError` → player pause + error. Kadang (intermiten) player
   Lokal berhasil → lagu diputar dari URL Innertube langsung, dengan
   `expiresInSeconds` ~21540 dan refresh yang sama seperti ytapi.
4. **Detail/lirik/unduh/explore/charts:** gagal langsung, tanpa
   percobaan Lokal. Tidak ada banner yang menjelaskan; hanya error
   layar masing-masing.
5. **Pemulihan:** request ytapi sukses → `clear_fallback()` → banner
   hilang. Tidak ada state yang menempel; tidak perlu restart.
   Cache home (1 jam) dan search (300 dtk) tetap berlaku seperti biasa.
6. **Kasus terburuk (keduanya mati):** semua layar gagal dengan error
   yang menyebut kedua sumber. Aplikasi menunggu ytapi pulih; tidak ada
   mekanisme pemulihan otomatis lain (tidak ada retry terjadwal ke
   ytapi, tidak ada antrian request).

---

## 6. Apa yang SUDAH diverifikasi vs BELUM

| Item | Status |
|---|---|
| Parser Lokal offline (browse/search/player, fixture asli 2026-12-20) | ✅ 5/5 tes offline hijau |
| Fallback home/search live saat ytapi mati | ✅ Berulang kali lolos live |
| Fallback audio live saat ytapi mati | ⚠️ **Flaky** — kadang lolos, kadang `LOGIN_REQUIRED` (REGRESSION-REPORT §4b) |
| Error gabungan dua sumber (bukan panic) | ✅ Dites live (`live_both_dead_returns_clear_error_not_panic`) |
| Flag fallback + banner Home | ✅ Ter-wiring (fix pass 1–2); tes Kotlin banner 4 tes ditulis, **0 dieksekusi** (Gradle terblokir — bukan bagian tugas ini) |
| Perilaku fallback di HP/perangkat nyata | ❌ **Belum pernah diuji** — semua bukti live dari VM/sandbox ini |
| Uji manual aplikasi: matikan ytapi → amati banner + putar | ❌ Belum — butuh APK + perangkat (Gradle terblokir) |
| Banner di layar Search / Player | ❌ Tidak ada (hanya Home) |

---

## 7. Apa yang TIDAK boleh dilakukan

Aturan-aturan ini mengikuti ruling F2 (Malik, 2026-12-21 00:18 WIB) dan
catatan Task 8. Melanggarnya berarti mengerjakan sesuatu yang sudah
diputuskan untuk TIDAK dikerjakan.

1. **JANGAN "memperbaiki" audio Lokal.** Dilarang mencoba membuat
   `LocalClient::audio()` andal: tidak menambah login/akun Google,
   tidak menyimpan/mengirim cookie atau token autentikasi, tidak
   memakai `visitorData`/poToken atau mekanisme anti-bot-check apa pun,
   tidak memecahkan `signatureCipher`, tidak mengganti konteks klien
   player demi lolos bot-check, dan tidak menambah retry khusus untuk
   `LOGIN_REQUIRED`. Kegagalan ini dicatat sebagai keterbatasan yang
   diterima — bukan bug yang menunggu perbaikan.
2. **JANGAN menjadikan Local jalur utama.** `LocalClient` tetap
   cadangan yang hanya dipakai bila ytapi gagal dengan error yang
   layak difallback (`fallback_eligible`). Jangan membalik urutan,
   jangan memanggil Lokal dulu, jangan memakai Lokal untuk audio
   sementara ytapi masih hidup, dan jangan menghapus ketergantungan
   pada ytapi dari arsitektur.
3. **JANGAN membuat aplikasi local-only.** Aplikasi tidak boleh
   diubah menjadi varian yang hanya memakai Innertube langsung.
   Ruling F2 eksplisit: "Aplikasi TIDAK boleh menjadi local-only."
4. **JANGAN memperluas cakupan fallback secara diam-diam.**
   Menambah fallback Lokal untuk `song`/`lyrics`/`album`/`artist`/
   `playlist`/`download` adalah perubahan cakupan Task 8 dan butuh
   keputusan baru — jangan dilakukan sebagai "perbaikan kecil".
5. **JANGAN menyembunyikan keterbatasan dari pengguna.** Banner
   "Mode cadangan" tidak boleh dihapus atau dibuat tidak tampil saat
   fallback aktif; error gabungan dua sumber tidak boleh diganti
   pesan generik yang menyembunyikan bahwa audio Lokal gagal karena
   bot-check YouTube.
6. **JANGAN mengklaim audio Lokal berfungsi.** Dalam dokumen, laporan,
   atau catatan rilis, jangan menulis bahwa fallback mencakup audio
   tanpa kualifikasi "intermiten / sering gagal live
   (LOGIN_REQUIRED)". Klaim lama "live 4/4 lolos" dari jam 23:05 WIB
   sudah kedaluwarsa oleh flakiness yang tercatat 23:46–23:53 WIB.
7. **JANGAN menjadikan tes live `local_fallback` sebagai gate yang
   memblokir.** (Rekomendasi REGRESSION-REPORT §5.) Tes-tes itu
   bergantung pada bot-check YouTube yang intermiten; kegagalannya
   bukan regresi kode. Opsi yang dicatat: karantina tes live tersebut
   atau mock respons YouTube — tetapi keputusan itu milik koordinator,
   bukan perbaikan audio Lokal.

---

## 8. Kondisi yang membuat ruling ini perlu ditinjau ulang

Ruling F2 berlaku sampai salah satu kondisi berikut terjadi. Bila
terjadi, ruling harus dibawa kembali ke Malik — agen/worker tidak boleh
mengubah arah sendiri.

1. **ytapi mati permanen atau berulang-ulang dalam waktu lama.**
   Bila proxy ytapi tidak kembali (bukan gangguan sementara), aplikasi
   kehilangan audio secara permanen dan ruling "audio Lokal tidak
   diperbaiki" perlu ditinjau: saat itu pilihannya hanya (a) menerima
   aplikasi tanpa audio, (b) memperbaiki audio Lokal, atau (c) mencari
   sumber audio lain.
2. **`LOGIN_REQUIRED` menjadi permanen untuk semua konteks/IP.**
   Bila player Lokal tidak pernah lagi berhasil dari mana pun (bukan
   intermiten), maka klaim "kadang berhasil" gugur dan fallback audio
   secara efektif mati — dokumentasi dan pesan error harus diperbarui,
   dan keputusan apakah tetap menyimpan kode audio Lokal perlu diambil.
3. **YouTube mulai memblokir browse/search Lokal juga.**
   Bila `LOGIN_REQUIRED` (atau blokir sejenis) meluas ke endpoint
   `browse`/`search`, seluruh nilai fallback hilang; Task 8 perlu
   dinilai ulang sebagai fitur.
4. **Muncul jalur audio tanpa login yang terbukti andal.**
   Mis. profil klien Innertube baru, endpoint lain, atau perubahan
   YouTube yang membuat player kembali bekerja tanpa auth — **terbukti
   lewat live test berulang dari lebih dari satu jaringan/IP**, bukan
   satu kali lolos. Saat itu "memperbaiki audio Lokal" bukan lagi
   melawan bot-check, melainkan memakai jalur yang memang terbuka.
5. **Malik mengubah keputusan.** Alasan apa pun — termasuk perubahan
   prioritas produk (mis. mode offline menjadi fitur utama) — ruling
   baru dari Malik menggantikan F2.
6. **Bukti perangkat nyata bertentangan dengan bukti sandbox.**
   Bila pengukuran di HP nyata menunjukkan audio Lokal selalu berhasil
   (atau selalu gagal) secara konsisten, asumsi "intermiten karena
   IP sandbox" harus direvisi dan dokumen ini diperbarui.

---

## 9. Referensi (sumber fakta dokumen ini)

- `LEDGER.md` — ruling F2 (2026-12-21 00:18 WIB); Task 8; fix pass 1–2
  (wiring fallback, flag reset F5, banner, `.so`/binding); status tes
  (Rust 115 passed / 0 failed / 18 ignored; Kotlin 353 @Test, 0
  dieksekusi — Gradle terblokir, di luar cakupan tugas ini).
- `docs/analysis/TASK8-INTEGRATION.md` — laporan integrasi Task 8
  (2026-12-20 ~23:05 WIB): kode lengkap, live 4/4 saat itu, 3 celah
  integrasi (sudah ditutup sesudahnya), cakupan home/search/audio.
- `docs/analysis/REGRESSION-REPORT.md` §4b — bukti flaky live
  `LOGIN_REQUIRED` (2026-12-20 23:46–23:53 WIB): tes gagal berganti
  antar run, reproduksibel saat itu, lalu lolos.
- `core/src/local.rs` — `LocalClient` (konteks WEB_REMIX/iOS/
  IOS_PRODUCER, urutan percobaan player, parser toleran, format
  `signatureCipher` dilewati).
- `core/tests/local_fallback.rs` — 5 tes offline + 4 tes live
  (`#[ignore]`); pesan error `LOGIN_REQUIRED` sudah dikenal tes
  (`parse_player_unplayable_is_clear_error`).
- `core/src/api.rs` — `fallback_eligible` (network/403/5xx saja),
  `fallback_err` (error menyebut kedua sumber), `clear_fallback`
  (reset flag saat ytapi sukses), deadline F7 (bukan fallback-eligible).
- `app/src/main/java/com/musictoday/ui/home/HomeScreen.kt` — teks
  banner: "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin
  terbatas" (hanya di Home).
