# Tindak Lanjut S-01 — Verifikasi Perbaikan Model Kepercayaan TLS

- **Tanggal:** 2026-12-21
- **Penulis:** worker S1 (Keamanan — tindak lanjut S-01), read-only terhadap kode
- **Repo/branch/HEAD:** `~/workspace/musictoday-rebuild`, `plan/rebuild-2026-12-20`, `4126baf`
  (diverifikasi dengan `git rev-parse HEAD`; tidak ada commit yang dibuat)
- **Acuan:** `docs/analysis/SECURITY-AUDIT.md` (§2 S-01, §4, §7, §9 D-02/D-03),
  `docs/analysis/SECURITY-FIXES.md` (Fix Pass 3: S-01/S-02/S-05),
  `core/Cargo.toml`, `core/Cargo.lock`, `core/src/api.rs`, `core/src/local.rs`,
  `core/src/models.rs`, `core/src/body_limit.rs`, `core/tests/security_url_validation.rs`,
  `app/src/main/AndroidManifest.xml`,
  `app/src/main/java/com/musictoday/player/PlayerRepository.kt`,
  `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt`
- **Batasan tugas:** baca-saja, tanpa mengubah kode, tanpa menjalankan Gradle/gradlew
  (blokir total masih berlaku), tanpa diagnosis Gradle. Tes Rust TIDAK dijalankan
  ulang dalam follow-up ini — klaim hasil tes di bawah dikutip dari
  `SECURITY-FIXES.md` dan dari isi file tes, bukan dari eksekusi ulang.

---

## 0. Ringkasan eksekutif

**Perbaikan S-01 yang dijanjikan Fix Pass 3 sudah dikerjakan dengan benar sejauh
ruang lingkupnya — tetapi ruang lingkup itu sengaja sempit: hanya dokumentasi.
Perilaku TLS di perangkat nyata TIDAK BERUBAH SAMA SEKALI.** Trust anchor efektif
jalur Rust tetap Mozilla webpki-roots bundle beku saat compile
(`webpki-roots 1.0.12`, `core/Cargo.lock`), Android system store tetap tidak
dipakai, Network Security Config tetap di-bypass jalur Rust, dan pinning tetap
tidak ada. Itu bukan kegagalan Fix Pass 3 — dokumennya sendiri jujur soal itu —
tetapi artinya **risiko S-01 yang sesungguhnya masih terbuka penuh** dan hanya
bisa ditutup oleh keputusan Malik + pekerjaan lanjutan (pinning atau
`rustls-platform-verifier`) + uji di HP nyata.

Follow-up ini menemukan **satu celah baru turunan S-05** yang belum tercatat di
mana pun: URL stream audio jalur fallback Lokal (Innertube) **tidak** melewati
validasi `https` — tidak seperti jalur ytapi yang sudah divalidasi. Detail di §3
(F-01).

| # | Butir S-01 / S-05 | Status | Bukti |
|---|---|---|---|
| 1 | Komentar `Cargo.toml` diperbaiki agar jujur | **Sudah diperbaiki** | `core/Cargo.toml:20-37` |
| 2 | Tidak ada bypass verifikasi TLS di kode | **Sudah diperbaiki / terverifikasi** | grep `danger*`/`NoVerifier` di `core/src/`, `app/src/` = nol |
| 3 | `.https_only(...)` di kedua builder reqwest | **Sudah diperbaiki** (kondisional, benar) | `core/src/api.rs:108-116`, `core/src/local.rs:130-136` |
| 4 | Validasi `https` URL hasil server (ytapi) | **Sudah diperbaiki** | `core/src/models.rs:420-446, 505, 594-596`; `RustDownloadUrlProvider.kt` `requireHttps` |
| 5 | Tes URL 5 Rust + 3 Kotlin | **Sebagian** — Rust diklaim hijau (tidak dieksekusi ulang di sini); Kotlin BELUM TERVERIFIKASI (Gradle diblokir) | `core/tests/security_url_validation.rs` (5 tes); `RustDownloadUrlProviderTest.kt` |
| 6 | Certificate pinning (SPKI) | **Belum** — butuh keputusan Malik | Tidak ada pin di repo manapun |
| 7 | `rustls-platform-verifier` | **Belum** — butuh keputusan Malik | Tidak ada di `Cargo.toml`/`Cargo.lock` |
| 8 | Uji TLS di HP nyata sebelum rilis | **Belum** — belum pernah dilakukan | Tidak ada bukti uji perangkat |
| 9 | Jadwal pembaruan `webpki-roots` berkala | **Belum** — tidak ada jadwal/catatan | `webpki-roots 1.0.12` beku di lockfile |
| 10 | Allowlist host URL server | **Belum** — sengaja ditunda (alasan sah) | `core/src/models.rs:416-417` |
| 11 | Batas ukuran respons JSON (sisa S-02) | **Sudah diperbaiki** (Fix Pass 4, setelah SECURITY-FIXES.md) | `core/src/body_limit.rs`, `core/src/api.rs:225-244`, `core/src/local.rs:153-157` |
| 12 | Validasi `https` URL audio jalur Lokal | **Belum — celah baru (F-01)** | `core/src/local.rs` `parse_player_response`, `PlayerRepository.kt:314` |

**Penilaian risiko keseluruhan di perangkat nyata: tetap Important (S-01),
tidak naik ke Critical.** Verifikasi TLS penuh masih aktif (tidak ada
`danger_accept_invalid_certs`), jadi serangan MITM butuh CA yang dipercaya
bundle Mozilla atau kompromi proxy — bukan serangan pasif. Tetapi tiga fakta
tetap berlaku di HP: (a) root yang dicabut Android tetap dipercaya aplikasi;
(b) CA pengguna / proxy korporat tidak dipercaya jalur Rust, jadi perilaku
perangkat ≠ sandbox; (c) tanpa pinning, siapa pun yang memegang CA sistem
mana pun bisa MITM jalur ke proxy pihak ketiga yang operatornya tak dikenal.

---

## 1. Verifikasi butir per butir S-01

### 1.1 Komentar `core/Cargo.toml` — SUDAH DIPERBAIKI ✅

`core/Cargo.toml:20-37` sekarang menyatakan dengan jujur:

- trust anchor efektif = Mozilla webpki-roots bundle yang dibekukan saat compile;
- root native hanya ditambahkan bila ditemukan dan berhasil di-parse;
- di HP Android stok, `openssl-probe` tidak menemukan store Android
  (`/apex/com.android.conscrypt/cacerts` dan `/system/etc/security/cacerts`
  tidak di-probe, hanya PEM di `/etc/ssl/certs` + path Termux);
- akibatnya: pembaruan/pencabutan root oleh Android diabaikan, CA pengguna
  tidak dipercaya jalur Rust, Network Security Config tidak berlaku, dan
  tes live sandbox TIDAK membuktikan perilaku TLS di perangkat.

Komentar ini akurat dan konsisten dengan rantai bukti audit (reqwest 0.12.28
selalu menambahkan webpki-roots dulu; `rustls-native-certs 0.8.5` →
`openssl-probe 0.2.2`). **Versi terkunci di `core/Cargo.lock` tidak berubah
sejak audit** — `reqwest 0.12.28`, `rustls 0.23.49`, `rustls-webpki 0.103.17`,
`webpki-roots 1.0.12`, `rustls-native-certs 0.8.5`, `openssl-probe 0.2.2` —
jadi rantai bukti audit masih berlaku persis pada HEAD ini. Tidak ada
perubahan dependensi (hanya komentar), sesuai klaim SECURITY-FIXES.md.

### 1.2 Tidak ada bypass verifikasi — TERVERIFIKASI ✅

Grep `danger`, `NoVerifier`, `accept_invalid`, `tls_built`, `webpki`,
`native_roots`, `platform.verifier` di `core/src/` dan `app/src/` menghasilkan
**nol** kemunculan di kode produksi (satu-satunya kemunculan kata `webpki`
adalah di komentar `Cargo.toml`). Tidak ada `danger_accept_invalid_certs`,
tidak ada `ServerCertVerifier` kustom, tidak ada `HostnameVerifier` /
`TrustManager` kustom di sisi Kotlin. Verifikasi TLS tetap penuh (default
rustls). Yang diperbaiki memang hanya klaim yang salah, bukan perilaku —
sesuai dokumen fix pass.

### 1.3 Pinning — BELUM ❌ (butuh keputusan Malik)

Pencarian di seluruh `core/src/`, `app/src/`, `AndroidManifest.xml`, dan
`app/src/main/res/` (tidak ada direktori `res/xml` sama sekali — lihat §2.3):
**tidak ada certificate pinning di mana pun**, baik SPKI pin di Rust maupun
`<pin-set>` di Network Security Config. Ini sesuai dengan yang diakui
SECURITY-FIXES.md ("Sisa — butuh keputusan Malik", butir 1), jadi bukan
regresi — tetapi tetap merupakan pertahanan yang belum ada untuk jalur ke
proxy pihak ketiga (S-02). Catatan penting: pinning melindungi dari MITM oleh
pemegang CA sistem, **bukan** dari operator proxy itu sendiri (operator
memegang kunci privat `ytapi.apime.cyou` yang sah, jadi pin ke kunci itu
tetap lolos).

### 1.4 `rustls-platform-verifier` — BELUM ❌ (butuh keputusan Malik)

Tidak ada di `core/Cargo.toml` maupun `core/Cargo.lock` (grep
`rustls-platform` di lockfile = nol). Jalur Rust masih memakai
`rustls-tls-native-roots`. Kelayakan opsi ini **terkonfirmasi dari sumber
publik** (docs.rs `rustls-platform-verifier` 0.4.0, diakses 2026-12-21):

- Android didukung: memakai Android System Trust Store lewat Android
  TrustManager (JNI), termasuk user CA dan daftar distrust, dengan dukungan
  revocation sejak API 24.
- Biaya integrasi di Android tidak sepele dan **menyentuh Gradle (yang saat
  ini diblokir)**: butuh artefak Gradle `rustls:rustls-platform-verifier`,
  pemanggilan satu kali `rustls_platform_verifier::android::init_hosted()`
  sebelum networking apa pun (dari JNI/UniFFI scaffolding di `lib.rs`),
  dan aturan ProGuard `-keep class org.rustls.platformverifier.**`
  (relevan bila `minifyEnabled` diaktifkan nanti, S-04).
- Perilaku di Linux (sandbox) tetap fallback ke webpki — jadi tes sandbox
  TIDAK akan menguji verifier platform; verifikasi harus di perangkat.
- Alternatif yang lebih murah bila Malik menolak platform-verifier: tetap
  di webpki-roots + pinning SPKI (lihat rekomendasi R-02/R-03 di §5).

### 1.5 Uji TLS di HP nyata — BELUM ❌ (wajib sebelum rilis pertama)

Tidak ada bukti uji perangkat di repo (tidak ada dokumen hasil uji, tidak ada
tes instrumented TLS). Dugaan audit D-03 tetap berlaku penuh. Konsekuensi
konkret yang masih belum teruji di perangkat:

1. Apakah `https://ytapi.apime.cyou` berhasil di HP stok (harusnya ya, karena
   bundle Mozilla memuat root publik), atau gagal karena sesuatu yang tidak
   terlihat di sandbox.
2. Apakah proxy egress / MDM / Wi-Fi korporat dengan CA sendiri gagal di
   jalur Rust (seperti yang diprediksi komentar `Cargo.toml`) — dan apakah
   pesan error-nya sampai ke UI dengan jelas atau hanya "network error".
3. Apakah jalur fallback Innertube (`music.youtube.com`, `www.youtube.com`)
   lolos verifikasi bundle Mozilla di perangkat (harusnya ya).

### 1.6 Jadwal pembaruan `webpki-roots` — BELUM ❌

`webpki-roots` beku di **1.0.12** (`core/Cargo.lock`). Tidak ada jadwal,
catatan, atau automation (mis. Dependabot/Renovate/`cargo update` berkala)
di repo. Risiko ini nyata tapi lambat: root yang dicabut Mozilla setelah
1.0.12 tetap dipercaya sampai ada `cargo update -p webpki-roots` + rebuild +
rilis baru. Audit sudah mencatat 1.0.12 aman dari RUSTSEC-2026-0381 (root
emSign), jadi saat ini tidak ada advisory terbuka yang diketahui untuk versi
ini — tetapi itu pernyataan per Desember 2026, dan akan kedaluwarsa tanpa
jadwal.

---

## 2. Verifikasi butir S-05 (terkait erat dengan S-01)

### 2.1 `.https_only(...)` kondisional — SUDAH DIPERBAIKI, logika benar ✅

- `core/src/api.rs:108-116` (`YtapiClient::with_base`): `https_only = true`
  bila base diawali `https://` (setelah trim + lowercase). Produksi memakai
  `BASE_URL = "https://ytapi.apime.cyou"` (`api.rs:15`), jadi perilaku
  produksi identik dengan `.https_only(true)` tanpa syarat.
- `core/src/local.rs:130-136` (`LocalClient::with_bases`): `https_only = true`
  bila **kedua** base `https://` (produksi: `https://music.youtube.com/...`
  dan `https://www.youtube.com/...`, `local.rs:19-20`).
- **Penyimpangan dari rekomendasi audit (tanpa syarat) dinilai sah:**
  base URL dikontrol kode, bukan server — server tidak bisa mengubah base
  menjadi `http`. Satu-satunya pemakai base `http` adalah mock server
  loopback `http://127.0.0.1` di 9 file tes; cleartext ke loopback bukan
  ancaman S-05 (ancaman S-05 adalah intip/modifikasi di jaringan). Bukti
  yang dikutip fix pass (tes `home_second_call_served_from_cache` gagal
  dengan `BadScheme` sebelum kondisional) konsisten dengan semantik
  reqwest: `https_only(true)` menolak URL `http` sejak build.
- Satu-satunya builder reqwest di repo adalah kedua ini (grep
  `Client::builder` di `core/src/` hanya menemukan `api.rs:112` dan
  `local.rs:133`) — tidak ada client HTTP Rust ketiga yang luput.

### 2.2 Validasi `https` URL hasil server (jalur ytapi) — SUDAH DIPERBAIKI ✅

`core/src/models.rs:420-446` (`require_https_url`): cek leksikal — skema
harus persis `https` (case-insensitive), diikuti `://`, host tidak kosong
dan tidak diawali `/`, tanpa spasi/karakter kontrol; pesan error memotong
URL maks 80 karakter (tidak membawa URL raksasa ke log). Dipakai di:

- `parse_audio` (`models.rs:505`): `best.url` harus `https`.
- `parse_download` (`models.rs:594,596`): `download.url` DAN `proxyUrl`
  (bila ada) harus `https`; respons ditolak seluruhnya, tanpa fallback
  diam-diam ke URL lain.

Pertahanan berlapis di Kotlin juga terverifikasi:
`RustDownloadUrlProvider.kt` (`requireHttps`, memakai `java.net.URI`):
`proxyUrl` dan `downloadUrl` dicek `https` + host tidak kosong sebelum
diteruskan ke `DownloadWorker`/ExoPlayer; `http://` ditolak dengan
`IllegalArgumentException`, bukan fallback diam-diam.

**Catatan ketelitian (bukan cacat):** `require_https_url` adalah cek leksikal,
bukan parser URL — ia menerima `https://user:pass@host/...` (kredensial di
URL lolos) dan tidak memvalidasi bahwa host adalah hostname yang sah
(mis. `https://-` lolos). Risiko praktisnya kecil: URL semacam itu tetap
`https` dan tetap harus lolos verifikasi TLS + hostname rustls sebelum
byte dibaca. Bila suatu hari allowlist host diterapkan (butir 2.4), cek ini
sebaiknya diganti parser `url` yang sesungguhnya.

### 2.3 Network Security Config + manifest — TIDAK ADA FILE NSC ❌ (temuan pendukung)

- `app/src/main/AndroidManifest.xml:19`: `usesCleartextTraffic="false"` —
  benar dan masih berlaku.
- **Tidak ada file `network-security-config` di repo**: tidak ada direktori
  `app/src/main/res/xml/`, tidak ada atribut
  `android:networkSecurityConfig` di manifest, tidak ada referensi di
  `*.kts`. Jadi yang berlaku untuk jalur Kotlin/OkHttp/ExoPlayer hanyalah
  konfigurasi default platform + `usesCleartextTraffic=false`.
- Ini konsisten dengan audit §7 ("tidak ada `networkSecurityConfig` kustom
  (default platform berlaku)"). Implikasinya untuk S-01: (a) tidak ada
  tempat untuk mendeklarasikan pinning sisi platform selama jalur Rust
  mem-bypass NSC — pinning platform pun tidak akan mengikat Rust;
  (b) bila suatu hari pinning dideklarasikan di NSC, ia hanya mengikat
  OkHttp/ExoPlayer/Coil, bukan reqwest; (c) tidak ada `<domain-config
  cleartextTrafficPermitted>` yang bisa membuka cleartext secara tidak
  sengaja — bagus, tidak ada yang perlu diperbaiki di sini.

### 2.4 Allowlist host — BELUM, sengaja ditunda (alasan sah) ⚠️

SECURITY-FIXES.md mencatat allowlist host tidak diterapkan karena daftar
host SnapYT tidak stabil/terdokumentasi (sampel memakai `www.snapyt.app` +
`redirector.googlevideo.com`, tapi host resolve bisa berubah). Alasan ini
diterima: allowlist yang salah mematikan unduhan/streaming sah. Yang
ditegakkan sekarang — skema harus `https` — adalah pertahanan yang benar
untuk ancaman S-05. Sisa risikonya: URL `https://` ke host arbitrer yang
dikembalikan proxy tetap diikuti (oleh Rust saat fetch JSON? tidak — hanya
URL stream/unduhan yang dipakai; oleh ExoPlayer/OkHttp saat memutar/
mengunduh). Host arbitrer `https` masih harus lolos verifikasi TLS, jadi
ancaman tersisa adalah server `https` jahat yang menyajikan konten, bukan
intip cleartext. Keputusan allowlist tetap di Malik/tim bila daftar host
resmi sudah dipetakan dari sampel live.

### 2.5 Tes — SEBAGIAN ⚠️

- **Rust:** `core/tests/security_url_validation.rs` (96 baris, 5 tes:
  `download_rejects_http_proxy_url`, `download_rejects_http_download_url`,
  `download_accepts_https_urls`, `audio_rejects_http_best_url`,
  `audio_accepts_https_best_url`) — file ada dan isinya sesuai klaim fix
  pass. SECURITY-FIXES.md mengklaim 5/5 hijau dan total 109 lolos / 0 gagal /
  18 ignored; follow-up ini **tidak mengeksekusi ulang** `cargo test`
  (tugas baca-saja), jadi angka itu dikutip, bukan diverifikasi ulang.
  (Konteks repo: MEMORY/LEDGER mencatat Rust `cargo test` 115/0/18 pada
  HEAD yang lebih baru — selisih 6 tes berasal dari fix pass sesudahnya,
  termasuk `response_size_limit`; bukan inkonsistensi.)
- **Kotlin:** 3 tes baru di `RustDownloadUrlProviderTest.kt` (S-05)
  **BELUM TERVERIFIKASI** — Gradle tidak bisa dijalankan (blokir total).
  Perintah verifikasi tetap seperti di SECURITY-FIXES.md:
  `./gradlew :app:testDebugUnitTest --tests "com.musictoday.player.RustDownloadUrlProviderTest"`,
  dijalankan setelah blocker Gradle teratasi.
- **Tes redirect https→http (dugaan D-02 audit): TIDAK ADA.** Grep
  `redirect` di `core/tests/`, `core/src/`, `app/src/test/` hanya menemukan
  komentar di `api.rs`/`local.rs` dan nama host `redirector.googlevideo.com`
  di fixture `security_url_validation.rs:83,93` (itu nama host, bukan tes
  redirect). Jadi perlindungan `.https_only` masih mengandalkan semantik
  reqwest 0.12.28 yang terdokumentasi, belum pernah dibuktikan runtime —
  di sandbox maupun di perangkat.

---

## 3. Temuan baru dari follow-up ini

### F-01 — URL stream audio jalur fallback Lokal TIDAK divalidasi `https` (TERBUKA — turunan S-05)

**Bukti:**

- `core/src/local.rs` `parse_player_response` (akhir file): URL stream
  Innertube diambil dari `streamingData.formats/adaptiveFormats[].url`
  (`s(f, "url")`) dan dipilih sebagai `best` **tanpa pemanggilan
  `require_https_url`** — grep `require_https_url` di seluruh repo hanya
  menemukan pemakaian di `core/src/models.rs` (`parse_audio`,
  `parse_download`); `local.rs` mengimpor `crate::models::*` sehingga
  helper itu tersedia, tetapi tidak dipakai di jalur ini.
- `PlayerRepository.kt:314-316`: sebelum URL diteruskan ke ExoPlayer hanya
  ada `require(info.url.isNotBlank())` — tidak ada cek skema. Jadi URL
  `http://` dari respons Innertube akan sampai ke `player.setMediaUrl()`
  tanpa penolakan di lapisan mana pun.
- Jalur ini **bukan** jalur pinggiran: ia adalah fallback resmi (Task 8,
  ruling F2) yang aktif bila ytapi gagal (403/5xx/network) — tepat saat
  pengguna paling bergantung padanya.

**Mengapa ini belum separah S-05 asli:**

- Respons Innertube yang sah selalu membawa URL `https://*.googlevideo.com`.
  Agar celah ini tereksploitasi, respons Innertube harus sudah dikompromikan
  (atau Google mengubah format) — dan bila Innertube sudah dikompromikan,
  penyerang sudah memegang kontennya.
- Mitigasi sebagian yang **belum teruji runtime**: ExoPlayer default memakai
  `DefaultHttpDataSource` (HttpURLConnection), yang pada API 28+ tunduk pada
  Network Security Config — `usesCleartextTraffic=false` (manifest :19)
  seharusnya memblokir fetch `http://` di ExoPlayer. Tetapi ini adalah
  perilaku platform yang diasumsikan, bukan yang ditegakkan kode aplikasi,
  dan belum pernah diuji (seperti D-01 audit untuk OkHttp). Bila aplikasi
  suatu hari memakai `OkHttpDataSource` atau `CronetDataSource` tanpa
  konfigurasi yang sama, mitigasi ini bisa hilang diam-diam.

**Severity: Minor–Important (pertahanan berlapis, bukan kerentanan berdiri
sendiri — sama seperti penilaian S-05 di audit).** Rekomendasi perbaikan:
R-05 di §5.

### F-02 — Batas ukuran respons JSON (sisa S-02 butir 1) SUDAH ditutup Fix Pass 4 ✅

SECURITY-FIXES.md mencatat batas ukuran body "TIDAK diterapkan" sebagai sisa.
Sejak itu Fix Pass 4 sudah menutupnya — terverifikasi di HEAD ini:

- `core/src/body_limit.rs`: `MAX_RESPONSE_BODY_BYTES` = 10 MiB, baca streaming
  dengan hitungan byte sendiri, `Content-Length` diabaikan (alasan benar:
  header dikontrol penyerang / bisa absen saat chunked).
- Dipakai di `core/src/api.rs:225-244` (`get_json_deadline`, semua GET ytapi)
  dan `core/src/local.rs:153-157` (`post`, semua POST Innertube).
- Tes: `core/tests/response_size_limit.rs` ada di daftar tes.
- Sisa yang masih benar dari catatan itu: unduhan audio/stream itu sendiri
  (bukan JSON) memang tidak dibatasi di Rust — itu disengaja dan benar,
  karena diunduh/diputar Kotlin/OkHttp/ExoPlayer, bukan dibaca ke memori
  Rust. (Batas unduhan di sisi Kotlin/WorkManager adalah pekerjaan terpisah,
  di luar S-01.)

### F-03 — Perilaku sandbox ≠ perangkat, diperkuat oleh satu detail baru

Komentar `Cargo.toml` sudah mencatat egress proxy sandbox lolos karena
CA-nya ada di `/etc/ssl/certs` Linux. Follow-up ini menambahkan: **di
sandbox, `rustls-native-certs` benar-benar menemukan root** (dari
`/etc/ssl/certs`), sehingga `load_native_certs()` di sandbox mengembalikan
root dan tes live lolos. Di HP stok, fungsi yang sama mengembalikan **nol
root, nol error** — dan tidak ada tes di repo yang menegaskan perilaku
"nol root native" ini (mis. tes yang membangun client dengan store kosong
dan memastikan handshake ke host publik tetap berhasil via webpki-roots).
Artinya keyakinan tim atas "TLS tetap jalan di HP" sepenuhnya bertumpu pada
penalaran dari sumber crate, bukan pada satu pun eksekusi. Ini bukan bug —
ini kesenjangan bukti yang hanya bisa ditutup uji perangkat (R-01).

---

## 4. Risiko di perangkat nyata (bukan sandbox)

Skenario di bawah memakai model ancaman: pengguna di HP Android stok,
jaringan apa pun (Wi-Fi publik, seluler, korporat/MDM), aplikasi release
pertama.

| # | Skenario | Probabilitas | Dampak | Status mitigasi |
|---|---|---|---|---|
| R-A | Root CA dicabut Android (mis. distrust massal seperti emSign) tapi masih ada di webpki-roots 1.0.12 → aplikasi tetap percaya sertifikat dari CA tersebut | Rendah–sedang (pernah terjadi: emSign, 2026) | Sedang: MITM oleh pemegang CA yang sudah dicabut | **Tidak ada** — hanya jadwal update webpki-roots (R-04) atau platform-verifier (R-03) |
| R-B | Pengguna di jaringan korporat/MDM / Wi-Fi dengan portal yang me-re-sign TLS dengan CA sendiri → jalur Rust gagal total (error jaringan), padahal browser & aplikasi lain jalan | Sedang di lingkungan korporat; rendah untuk pengguna umum | Sedang: aplikasi "tidak bisa dipakai" di jaringan itu; pengguna menyalahkan aplikasi, bukan jaringan | **Tidak ada** — ini konsekuensi desain saat ini; platform-verifier (R-03) mengubahnya menjadi "percaya CA pengguna seperti aplikasi lain" |
| R-C | Pemegang CA sistem mana pun (CA publik yang dikompromikan, CA negara, MDM) MITM `ytapi.apime.cyou` → membaca query/ID lagu/IP, menyuntik URL/konten | Rendah | Tinggi: seluruh lalu lintas ke proxy pihak ketiga terekspos | **Tidak ada** — hanya pinning (R-02) |
| R-D | Proxy/CDN mengembalikan URL stream/unduhan `http://` atau redirect https→http | Rendah (butuh proxy jahat/terkompromi — yang bila terjadi sudah kompromi penuh, S-02) | Sedang: intip/modifikasi konten di jaringan | **Sudah ditutup jalur ytapi** (`.https_only` + `require_https_url` + `requireHttps` Kotlin). **Terbuka jalur Lokal** (F-01) — mitigasi sebagian hanya NSC di ExoPlayer, belum teruji |
| R-E | Respons JSON raksasa membanjiri memori HP kentang | Rendah | Sedang: OOM / ANR | **Sudah ditutup** (Fix Pass 4, 10 MB, F-02) |
| R-F | `webpki-roots` kedaluwarsa tanpa ada yang sadar (root baru tidak dikenal → host sah gagal; root dicabut tetap dipercaya) | Pasti terjadi seiring waktu bila tanpa jadwal | Sedang | **Tidak ada** — butuh jadwal (R-04) |
| R-G | Tes live sandbox memberi rasa aman palsu atas TLS perangkat | Sudah terjadi (dugaan D-03) | Sedang: rilis pertama membawa kejutan TLS yang baru ketahuan dari laporan pengguna | **Tidak ada** — butuh uji perangkat (R-01) |

**Yang TIDAK menjadi risiko (terverifikasi):** tidak ada bypass verifikasi
TLS; tidak ada secret/kredensial di jalur TLS; tidak ada cleartext yang
disengaja (`usesCleartextTraffic=false`); redirect downgrade jalur ytapi
diblokir di level client; body JSON dibatasi 10 MB.

---

## 5. Rekomendasi perbaikan lanjutan (konkret — JANGAN dieksekusi di sini, hanya rencana)

Diurutkan berdasarkan prioritas. Tidak ada kode yang diubah dalam follow-up
ini; setiap rekomendasi menyebut file yang disentuh dan langkahnya.

### R-01 — Uji TLS di HP nyata sebelum rilis pertama (WAJIB, pemilik: tim QA/release)

**Langkah:**

1. Siapkan HP Android stok (tanpa root, tanpa CA tambahan) + satu HP dengan
   CA pengguna terpasang (atau Wi-Fi korporat/MDM bila tersedia).
2. Jalankan APK (setelah blocker Gradle teratasi + APK pertama ter-build)
   dan catat, per host: `ytapi.apime.cyou`, `music.youtube.com`,
   `www.youtube.com`, `*.googlevideo.com`, `i.ytimg.com` — berhasil/gagal,
   dan pesan error persis yang muncul di UI/log.
3. Uji negatif: (a) HP dengan CA pengguna → jalur Rust **harus gagal**
   (perilaku saat ini) sementara jalur Kotlin/OkHttp **harus berhasil**
   (NSC default mempercayai user CA) — dokumentasikan perbedaan ini sebagai
   perilaku yang diketahui, bukan bug; (b) server lokal yang mengarahkan
   `https://… → http://…` → client Rust harus menolak (bukti runtime D-02).
4. Simpan hasilnya di `docs/analysis/TLS-DEVICE-TEST-<tanggal>.md`
   (file baru) dan rujuk dari `docs/analysis/SECURITY-FIXES.md`.

**Kriteria lolos:** semua host produksi berhasil di HP stok; perilaku CA
pengguna terdokumentasi; redirect downgrade terbukti ditolak.

### R-02 — Certificate pinning SPKI untuk `ytapi.apime.cyou` (butuh keputusan Malik)

**Keputusan yang harus diambil Malik dulu:** pinning mengunci aplikasi ke
kunci publik proxy saat ini; bila operator mengganti sertifikat/kunci tanpa
pemberitahuan, aplikasi **mati total** sampai rilis darurat. Dengan operator
tak dikenal dan tanpa kontrak, risiko rotasi tanpa pemberitahuan itu nyata.
Alternatif yang lebih lunak: pin **backup** (pin primer + pin cadangan dari
CA penerbit yang sama) dan/atau pin hanya untuk `ytapi.apime.cyou`, bukan
untuk `*.googlevideo.com` (host Google berotasi agresif; pin di sana rapuh).

**Langkah (bila disetujui):**

1. Ambil SPKI pin (SHA-256, base64) sertifikat leaf + intermediate
   `ytapi.apime.cyou` saat ini: `openssl s_client -connect
   ytapi.apime.cyou:443 -servername ytapi.apime.cyou -showcerts`,
   lalu `openssl x509 -pubkey -noout | openssl pkey -pubin -outform der |
   openssl dgst -sha256 -binary | openssl enc -base64`.
2. `core/src/api.rs`: pasang verifier kustom di `Client::builder()` —
   rustls `ServerCertVerifier` yang mendelegasikan verifikasi ke webpki
   lalu membandingkan SPKI dengan daftar pin; atau (lebih sederhana dan
   lebih aman) pindah ke `rustls-native-certs` + `webpki-roots` dengan
   `rustls::client::WebPkiServerVerifier` + pengecekan pin manual sesudah
   handshake. **Jangan** menulis verifier yang menggantikan verifikasi
   webpki — pin adalah lapisan tambahan, bukan pengganti.
3. `core/tests/security_url_validation.rs` (atau file tes baru
   `core/tests/security_pinning.rs`): tes pin cocok → lolos, pin salah →
   ditolak, plus tes rotasi (pin cadangan diterima).
4. `docs/analysis/SECURITY-FIXES.md` + `docs/API-CONTRACT.md`: catat pin,
   tanggal pengambilan, dan **rencana rotasi** (siapa memantau expiry,
   bagaimana rilis darurat bila pin pecah).

**File yang disentuh:** `core/src/api.rs`, `core/tests/security_pinning.rs`
(baru), `docs/analysis/SECURITY-FIXES.md`, `docs/API-CONTRACT.md`.
**Tidak disentuh:** `local.rs` (pinning Innertube/Google tidak disarankan —
host dan kunci Google berotasi; risikonya lebih besar dari manfaatnya).

### R-03 — `rustls-platform-verifier` sebagai pengganti `rustls-native-certs` (butuh keputusan Malik)

**Kapan memilih ini daripada R-02:** bila Malik menilai perilaku "ikut
Android system store" lebih penting daripada pinning — mis. agar aplikasi
jalan di jaringan korporat/MDM dan agar pencabutan root Android langsung
berlaku. R-02 dan R-03 bisa digabung (platform-verifier + pin), tetapi
jangan kerjakan keduanya sekaligus; putuskan satu dulu.

**Langkah (bila disetujui):**

1. `core/Cargo.toml`: tambah `rustls-platform-verifier = "0.4"` (versi
   dikonfirmasi ada di docs.rs, 2026-12-21); ubah fitur reqwest dari
   `rustls-tls-native-roots` menjadi `rustls-tls` saja + bangun
   `ClientConfig` manual dengan `rustls_platform_verifier::Verifier`
   (reqwest `Client::builder().use_preconfigured_tls(...)`).
   Perbarui komentar S-01 di `Cargo.toml` — model kepercayaan berubah
   total, komentar lama tidak lagi berlaku.
2. `app/build.gradle.kts`: tambah repositori + dependensi
   `implementation "rustls:rustls-platform-verifier:latest.release"`
   (sesuai petunjuk crate) — **langkah ini butuh Gradle, jadi tertunda
   sampai blocker Gradle teratasi**.
3. `core/src/lib.rs` (scaffolding UniFFI/JNI): panggil
   `rustls_platform_verifier::android::init_hosted(&env, context)`
   sekali sebelum networking apa pun.
4. `app/proguard-rules.pro` (atau file ProGuard yang dipakai build
   release): tambah `-keep class org.rustls.platformverifier.** { *; }`
   — tanpa ini, R8/ProGuard dapat membuang komponen JNI verifier
   (relevan bila S-04 `minifyEnabled=true` diterapkan).
5. Uji: tes Rust di sandbox tetap memakai fallback webpki (perilaku
   platform-verifier di Linux) — jadi **wajib** uji perangkat (R-01)
   untuk membuktikan verifier Android aktif; tambah penanda log saat
   init JNI berhasil/gagal agar kegagalan init terlihat, bukan diam-diam
   jatuh ke webpki.
6. Perbarui `docs/analysis/SECURITY-FIXES.md` § S-01: model kepercayaan
   baru, dan hapus/ubah peringatan "CA pengguna tidak dipercaya" (kini
   dipercaya, seperti aplikasi Android normal — dengan segala
   implikasinya untuk jaringan korporat).

**File yang disentuh:** `core/Cargo.toml`, `core/Cargo.lock`,
`core/src/api.rs`, `core/src/local.rs`, `core/src/lib.rs`,
`app/build.gradle.kts`, `app/proguard-rules.pro`,
`docs/analysis/SECURITY-FIXES.md`.

### R-04 — Jadwal pembaruan `webpki-roots` (murah, lakukan apa pun keputusan R-02/R-03)

**Langkah:**

1. Tetapkan jadwal di `docs/analysis/SECURITY-FIXES.md` (atau LEDGER.md):
   `cargo update -p webpki-roots` + `cargo update -p rustls -p
   rustls-webpki` setiap rilis, dan segera bila ada RUSTSEC baru pada
   tumpukan TLS (pantau via `cargo audit` di CI — sudah direkomendasikan
   audit §8, belum ada CI).
2. Tambahkan ke release checklist (`docs/analysis/RELEASE-CHECKLIST.md`):
   "versi `webpki-roots` di `Cargo.lock` dicatat dan dibandingkan dengan
   crates.io terbaru; bila tertinggal >1 rilis minor, update sebelum
   build release".
3. Bila R-03 diadopsi, jadwal ini tetap berlaku untuk fallback webpki di
   Linux/sandbox — tetapi urgensi di perangkat turun karena trust utama
   ikut OS.

**File yang disentuh:** `docs/analysis/SECURITY-FIXES.md`,
`docs/analysis/RELEASE-CHECKLIST.md` (catatan saja, tanpa kode).

### R-05 — Validasi `https` untuk URL stream jalur Lokal (F-01; perbaikan kecil, prioritas sedang)

**Langkah:**

1. `core/src/local.rs` `parse_player_response`: setelah `best` dipilih,
   panggil `require_https_url(&best.url, "player best.url")?` — helper
   sudah tersedia lewat `use crate::models::*`. (Alternatif: pindahkan
   `require_https_url` ke `pub(crate)` dan pakai dari `local.rs`;
   saat ini ia `fn` privat di `models.rs` — cek visibilitas sebelum
   memakai; bila privat, jadikan `pub(crate)`.)
2. `core/tests/security_url_validation.rs`: tambah 2 tes —
   `player_rejects_http_best_url` dan `player_accepts_https_best_url`
   (memakai `parse_player_response` dengan fixture `streamingData`
   minimal).
3. (Opsional, pertahanan berlapis) `PlayerRepository.kt:314`: tambah cek
   skema `https` sebelum `setMediaUrl` — menutup celah untuk SEMUA
   sumber URL (ytapi + Lokal + prefetch), bukan hanya per sumber.
   Bila ini ditambahkan, `RustDownloadUrlProvider.requireHttps` dan cek
   `PlayerRepository` menjadi dua lapisan Kotlin yang konsisten.
4. Verifikasi: `cargo test` (Rust) + `./gradlew
   :app:testDebugUnitTest --tests "com.musictoday.player.*"` (Kotlin,
   setelah blocker Gradle teratasi).

**File yang disentuh:** `core/src/local.rs`, `core/src/models.rs`
(visibilitas helper, bila perlu), `core/tests/security_url_validation.rs`,
`app/src/main/java/com/musictoday/player/PlayerRepository.kt`
(opsional).

### R-06 — Tes redirect https→http runtime (menutup dugaan D-02)

**Langkah:**

1. `core/tests/security_url_validation.rs` (atau file baru): tes dengan
   mock server TLS lokal yang mengembalikan `302 https://… → http://…`
   — client harus error, bukan mengikuti. Butuh server TLS di tes +
   cara menyuntik trust cert ke client produksi (alasan yang sama yang
   membuat `https_only` kondisional di Fix Pass 3) — jadi tes ini
   mungkin memakai `Client::builder()` terpisah dengan
   `.add_root_certificate(...)`, bukan `YtapiClient` langsung.
   Alternatif yang lebih murah: tes di perangkat (R-01 butir 3b) dan
   catat hasilnya — cukup untuk menutup D-02 tanpa harness TLS di tes
   unit.
2. Bila tes unit dipilih, jangan ubah `https_only` kondisional —
   kondisional itu sudah benar; tes hanya membuktikan semantiknya.

**File yang disentuh:** `core/tests/security_url_validation.rs` (atau
baru), `docs/analysis/TLS-DEVICE-TEST-<tanggal>.md` (bila lewat perangkat).

### R-07 — Dokumentasi keputusan sadar untuk Malik (ringkas, sebelum rilis pertama)

**Langkah:** tambah satu sub-bagian di `docs/analysis/SECURITY-FIXES.md`
atau LEDGER.md yang merangkum, dalam bahasa non-teknis, tiga keputusan
yang masih menggantung: (1) pinning ya/tidak (R-02); (2) platform-verifier
ya/tidak (R-03); (3) perilaku di jaringan korporat/MDM — aplikasi mungkin
tidak jalan di sana sampai R-03 diadopsi. Malik sudah memutuskan ytapi
tetap primer (ruling F2); keputusan TLS ini adalah pasangan yang belum
diambil dari ruling itu.

---

## 6. Yang TIDAK perlu dilakukan (dicatat agar tidak dikerjakan ulang)

- **Jangan** menambah `danger_accept_invalid_certs` / verifier yang
  melonggarkan verifikasi demi "memperbaiki" jaringan korporat — itu
  membalikkan keamanan menjadi lebih buruk daripada masalahnya.
- **Jangan** menulis `network-security-config` dengan
  `<trust-anchors><certificates src="user"/>` untuk jalur Rust — NSC
  tidak berlaku untuk Rust, jadi file itu tidak mengubah apa pun di
  jalur yang bermasalah; ia hanya relevan bila pinning platform diinginkan
  untuk OkHttp/ExoPlayer/Coil.
- **Jangan** menerapkan allowlist host sebelum daftar host SnapYT resmi
  dipetakan dari sampel live — allowlist yang salah mematikan fitur
  (alasan penundaan di SECURITY-FIXES.md diterima).
- **Jangan** memaksakan `.https_only(true)` tanpa syarat — kondisional
  pada skema base sudah benar dan menjaga harness tes loopback tetap hidup.
- **Jangan** mengulang diagnosis Gradle — blokir total masih berlaku untuk
  tugas ini; verifikasi Kotlin (tes S-05, R-05 butir 4) menunggu blocker
  teratasi.

---

## Lampiran — bukti file:baris (HEAD 4126baf)

| Klaim | Bukti |
|---|---|
| Komentar TLS jujur | `core/Cargo.toml:20-37` |
| Fitur reqwest | `core/Cargo.toml:37` — `rustls-tls`, `rustls-tls-native-roots` |
| Versi terkunci | `core/Cargo.lock` — reqwest 0.12.28, rustls 0.23.49, rustls-webpki 0.103.17, webpki-roots 1.0.12, rustls-native-certs 0.8.5, openssl-probe 0.2.2 |
| Tidak ada bypass TLS | grep `danger`/`NoVerifier`/`accept_invalid` di `core/src/`, `app/src/` = 0 |
| `https_only` ytapi | `core/src/api.rs:108-116` |
| `https_only` Lokal | `core/src/local.rs:130-136` |
| Hanya 2 builder reqwest | grep `Client::builder` → `core/src/api.rs:112`, `core/src/local.rs:133` |
| `require_https_url` | `core/src/models.rs:420-446`; dipakai `models.rs:505` (audio), `594,596` (download) |
| `requireHttps` Kotlin | `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt` |
| Batas body 10 MB | `core/src/body_limit.rs` (`MAX_RESPONSE_BODY_BYTES`); `core/src/api.rs:225-244`; `core/src/local.rs:153-157` |
| Tes URL Rust (5) | `core/tests/security_url_validation.rs:45-96` |
| Tes batas body | `core/tests/response_size_limit.rs` (ada) |
| Tidak ada tes redirect | grep `redirect` di `core/tests/`, `app/src/test/` — hanya komentar + nama host fixture |
| Tidak ada NSC | tidak ada `app/src/main/res/xml/`; tidak ada `android:networkSecurityConfig` di manifest |
| Manifest | `app/src/main/AndroidManifest.xml:19` `usesCleartextTraffic="false"`; `:14` `allowBackup="false"` |
| F-01: player URL tanpa validasi | `core/src/local.rs` `parse_player_response` (tidak memanggil `require_https_url`); `app/src/main/java/com/musictoday/player/PlayerRepository.kt:314-316` (hanya `isNotBlank`) |
| `rustls-platform-verifier` tidak ada | grep di `core/Cargo.toml`, `core/Cargo.lock` = 0; docs.rs 0.4.0, dukungan Android via JNI `init_hosted` + artefak Gradle + ProGuard `-keep class org.rustls.platformverifier.**` |

---

*Tidak ada file lain yang ditulis/diubah dalam follow-up ini. Tidak ada
commit. Tidak ada Gradle yang dijalankan. Tidak ada secret/password/keystore
yang ditulis atau dibaca.*
