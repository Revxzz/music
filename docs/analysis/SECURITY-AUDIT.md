# Audit Keamanan — Rebuild MusicToday

- **Tanggal audit:** 2026-12-20
- **Auditor:** agen SECURITY AUDITOR (#15, read-only terhadap kode; tidak ada file kode yang diubah, tidak ada commit, tidak ada Gradle yang dijalankan)
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **Acuan:** `docs/API-CONTRACT.md`, `docs/analysis/BUG-LIST.md` (§ Yang diperiksa dan TIDAK bermasalah — tidak dilaporkan ulang kecuali ada bukti baru), `core/Cargo.toml`, `core/Cargo.lock`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `core/src/*.rs`, `app/src/main/java/com/musictoday/player/DownloadWorker.kt`, `core/src/cache.rs`
- **Ringkasan:** **0 Critical, 5 Important, 7 Minor.** Tidak ditemukan secret/token/password/keystore di repo, tidak ada cleartext yang disengaja, dan sanitasi path traversal terbukti bekerja. Temuan terbesar ada di model kepercayaan TLS dan ketergantungan penuh pada proxy pihak ketiga.

> Catatan metode: setiap temuan di bawah ini dibuktikan dari kode atau dari sumber pustaka versi terkunci yang dibaca langsung (docs.rs). Dugaan yang belum bisa dibuktikan dipisahkan di §7 dan diberi label **DUGaan**.

---

## 1. Ringkasan temuan

| ID | Temuan | Severity |
|---|---|---|
| S-01 | Model kepercayaan TLS Rust salah kaprah: komentar mengklaim "Android's store", padahal trust efektif = Mozilla webpki-roots bundle; platform store + Network Security Config di-bypass; tanpa pinning | Important |
| S-02 | Kepercayaan penuh pada proxy pihak ketiga `ytapi.apime.cyou` (operator tak dikenal) + engine SnapYT; semua query/stream/unduhan lewat sana, tanpa pinning | Important |
| S-03 | Impersonasi klien Innertube (UA iOS palsu + konteks client palsu, versi client beku) — pelanggaran ToS YouTube, risiko pemblokiran | Important |
| S-04 | Build release tanpa `signingConfig` → APK release ditandatangani debug keystore; `minifyEnabled=false` | Important |
| S-05 | URL stream/unduhan dari server dipakai tanpa validasi skema/host; reqwest mengikuti redirect (default, maks 10 hop) tanpa `.https_only()` → downgrade https→http dimungkinkan | Important |
| S-06 | Tabrakan kunci cache: `"a/b"` dan `"a_b"` memetakan ke file yang sama; cache belum di-wire di produksi | Minor |
| S-07 | `safeId` kosong → semua ID non-alfanumerik menulis file yang sama `downloads/.opus` | Minor |
| S-08 | Permission `WAKE_LOCK` mati (dideklarasi, tidak dipakai di mana pun) | Minor |
| S-09 | Room DB + cache + file unduhan tidak terenkripsi at rest (internal storage; data non-sensitif) | Minor |
| S-10 | OkHttp 4.12.0 tertinggal dari 4.12.1 (blokir 8 intermediate eMudhra yang dikompromikan) | Minor |
| S-11 | MediaSession tanpa allowlist controller — aplikasi lain bisa mengirim perintah play dengan mediaId arbitrer | Minor |
| S-12 | Dependensi Gradle tanpa dependency locking (tidak ada `gradle.lockfile`); versi transitif mengambang | Minor |

---

## 2. Temuan Important

### S-01 — Model kepercayaan TLS Rust salah kaprah: bukan "Android's store"

- **Severity:** Important
- **Bukti:**
  - `core/Cargo.toml:20-21` mengaktifkan `reqwest` dengan fitur `rustls-tls` + `rustls-tls-native-roots`, dengan komentar: *"rustls-tls-native-roots: TLS stays pure Rust, but trust comes from the system CA store (on a real phone: Android's store)"*.
  - Rantai pemuatan root yang sebenarnya (semua diverifikasi dari sumber versi terkunci di `core/Cargo.lock`):
    1. `reqwest 0.12.28` (`src/async_impl/client.rs:1268-1334`): saat build, webpki-roots **selalu** ditambahkan dulu (`root_cert_store.extend(webpki_roots::TLS_SERVER_ROOTS...)`), lalu root native ditambahkan secara aditif. Error build (`"zero valid certificates found in native root store"`) hanya terjadi bila root native ditemukan tapi **semuanya** gagal diparse (`valid_count == 0 && invalid_count > 0`).
    2. `rustls-native-certs 0.8.5` (`src/unix.rs:18-32`): memanggil `openssl_probe::probe()`.
    3. `openssl-probe 0.2.2` (versi persis di lockfile): di Android hanya mem-probe file `/data/data/com.termux/files/usr/etc/tls/cert.pem` (Termux) dan direktori `/etc/ssl/certs`. Keduanya **tidak ada** di HP Android stok. Store Android yang sebenarnya (`/apex/com.android.conscrypt/cacerts` dan `/system/etc/security/cacerts`, format DER dengan nama hash) tidak pernah di-probe, dan `rustls-native-certs` hanya mem-parse PEM.
  - Akibatnya, di HP nyata `load_native_certs()` mengembalikan **nol sertifikat, nol error** → tidak ada error build (karena webpki-roots sudah mengisi store) → TLS tetap jalan, **tetapi trust anchor efektifnya adalah Mozilla webpki-roots bundle yang dibekukan saat compile, bukan Android system store**.
- **Dampak:**
  - Pernyataan di `Cargo.toml` salah dan menyesatkan pengambil keputusan: pembaruan/pencabutan root oleh Android (Conscrypt APEX, daftar distrust) **diabaikan**; root yang sudah dicabut Android tapi masih ada di bundle webpki-roots 1.0.12 akan tetap dipercaya.
  - CA yang dipasang pengguna (proxy korporat / MITM) **tidak** dipercaya client Rust — bagus untuk keamanan, tapi perilaku sandbox ≠ perilaku perangkat: di sandbox ini proxy egress lolos karena CA-nya ada di `/etc/ssl/certs` Linux; di HP, proxy yang sama akan gagal. Tes live yang lolos di sandbox (`cargo test --test live_api`) **tidak membuktikan** perilaku TLS di perangkat.
  - Client Rust sepenuhnya mem-bypass Android Network Security Config: tidak ada certificate pinning, tidak ada kebijakan user-CA/cleartext dari platform yang berlaku untuk jalur Rust (lihat juga S-05).
- **Perbaikan yang disarankan:**
  1. Perbaiki komentar `core/Cargo.toml` agar jujur: trust = webpki-roots bundle (+ native bila ditemukan).
  2. Uji TLS di HP nyata sebelum rilis pertama (bukan hanya di sandbox Linux).
  3. Pertimbangkan `rustls-platform-verifier` (verifier JNI yang memakai verifier sistem Android, termasuk user CA + daftar distrust) sebagai pengganti `rustls-native-certs`, atau tambahkan certificate pinning untuk `ytapi.apime.cyou` dan `*.googlevideo.com` (SPKI pin, dengan rencana rotasi).
  4. Bila pinning tidak dipakai, jadwalkan pembaruan `webpki-roots` secara berkala — root membeku di versi compile.

### S-02 — Kepercayaan penuh pada proxy pihak ketiga `ytapi.apime.cyou` + SnapYT

- **Severity:** Important
- **Bukti:**
  - `core/src/api.rs:15`: `BASE_URL = "https://ytapi.apime.cyou"` — satu-satunya sumber home/search/song/audio/lyrics/download.
  - `docs/API-CONTRACT.md` § Download: `download/v3` memakai engine **`v3` / `SnapYT`** (pihak ketiga di balik ytapi).
  - `core/src/api.rs:44-57` (`get_json`): tidak ada verifikasi apa pun atas isi respons selain status HTTP + envelope `success`; URL stream (`track.best.url`) dan URL unduhan (`proxyUrl`/`downloadUrl`) dipakai apa adanya (lihat S-05).
  - Analisis APK asli (MEMORY.md, 2026-12-20): operator proxy **tidak dikenal**; tidak ada perjanjian, tidak ada audit atas logging server.
- **Dampak:** operator proxy melihat seluruh query pencarian, ID lagu, dan IP pengguna; dapat menyajikan konten/URL arbitrer, menyuntikkan iklan/malware ke aliran unduhan, atau mencatat perilaku mendengarkan. Tanpa pinning (S-01), pihak yang memegang CA sistem mana pun juga dapat MITM jalur ini.
- **Perbaikan yang disarankan:**
  1. Terapkan pinning (SPKI) untuk `ytapi.apime.cyou` sebagai mitigasi MITM; catat bahwa pinning tidak melindungi dari operator proxy itu sendiri.
  2. Validasi skema/host URL yang dikembalikan server sebelum dipakai (S-05).
  3. Dokumentasikan risiko ini untuk Malik sebagai keputusan sadar (operator tak dikenal, tanpa kontrak) — bukan sekadar detail implementasi.
  4. Jaga jalur fallback Innertube (Task 8) tetap berfungsi sebagai jalan keluar bila proxy mati/berubah perilaku.

### S-03 — Impersonasi klien Innertube (UA iOS palsu + konteks client palsu)

- **Severity:** Important
- **Bukti:**
  - `core/src/local.rs:24-30`: `IOS_UA = "com.google.ios.youtube/21.03.38 (iPhone16,2; U; CPU iOS 18_1_0 ...)"`, `PRODUCER_UA = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; ... iOS 18_3_2 ...)"`.
  - `core/src/local.rs:63-91`: `ios_context()` / `producer_context()` mengirim `clientName: "IOS"` / `"IOS_PRODUCER"`, `deviceModel: "iPhone16,2"`, `osName: "iPhone"` — dari aplikasi Android.
  - `core/src/local.rs:123-136` (`post()`): header `X-YouTube-Client-Name`, `X-YouTube-Client-Version`, `User-Agent`, `Origin`, `Referer` meniru klien resmi.
  - `core/src/api.rs:16-17`: jalur utama memakai UA browser Android palsu (`Mozilla/5.0 (Linux; Android 13; Pixel 7) ... Chrome/120.0.0.0`) — diperlukan agar lolos Cloudflare (`docs/API-CONTRACT.md` Aturan 1: UA `Python-urllib/*` ditolak 403 error 1010).
- **Dampak:**
  - Pelanggaran Ketentuan Layanan YouTube (akses Innertube tanpa klien resmi / tanpa API key; pengiriman identitas perangkat palsu). Risiko hukum/ToS ditanggung Malik, bukan sekadar risiko teknis.
  - Risiko pemblokiran operasional: YouTube secara aktif memblokir client palsu; `clientVersion` beku (`21.03.38`, `0.147.945`) akan kedaluwarsa dan dapat ditolak sewaktu-waktu (400/403) tanpa peringatan — jalur fallback bisa mati mendadak. Tidak ada mekanisme rotasi/pembaruan versi client.
  - Sisi positif yang diverifikasi: tidak ada API key / secret yang dikirim — URL Innertube tidak mengandung parameter `key=` (`core/src/local.rs:123`), dan `visitorData` tidak dikirim. Jadi tidak ada kredensial yang bocor lewat jalur ini.
- **Perbaikan yang disarankan:**
  1. Dokumentasikan status hukum/ToS jalur Innertube untuk Malik dan jadikan jalur fallback benar-benar cadangan (dipakai hanya bila ytapi gagal — sudah begitu: `core/src/api.rs:55-57,220,251,281`).
  2. Tambahkan pemantauan: bila Innertube mulai mengembalikan 400/403 massal, beri sinyal ke UI/log agar versi client bisa diperbarui; jangan biarkan versi client beku tanpa pemilik.
  3. Jangan pernah menambahkan API key / OAuth / cookie akun ke jalur ini — itu akan mengubah risiko dari "client palsu" menjadi "kredensial bocor".

### S-04 — Build release tanpa `signingConfig` → APK release ditandatangani debug keystore

- **Severity:** Important (sebelum rilis pertama; saat ini belum ada rilis)
- **Bukti:**
  - `app/build.gradle.kts:21-33`: blok `release` hanya berisi `isMinifyEnabled = false` + `proguardFiles(...)` — **tidak ada `signingConfig`**.
  - Tanpa `signingConfig`, Gradle menandatangani build release dengan debug keystore default (`~/.android/debug.keystore`, password publik yang diketahui semua orang).
  - `isMinifyEnabled = false` (`app/build.gradle.kts:22`): tidak ada obfuscation/shrinking R8 — logika impersonasi Innertube, base URL, dan struktur kode mudah dibaca dari APK.
- **Dampak:** APK release yang ditandatangani debug key tidak bisa di-update dengan key rilis yang benar nanti (Play Store menolak pergantian key); siapa pun yang memegang debug keystore default dapat membuat APK "update" palsu yang diterima sebagai update aplikasi yang sama. Obfuscation yang mati mempermudah rekayasa balik.
- **Perbaikan yang disarankan:**
  1. Buat keystore rilis khusus (disimpan di luar repo, **jangan** commit keystore/password — sesuai aturan tim), daftarkan `signingConfig` untuk `release` (via `local.properties` / variabel lingkungan, bukan hardcoded).
  2. Aktifkan `isMinifyEnabled = true` + `isShrinkResources = true` untuk release, dengan aturan Proguard yang menjaga UniFFI/JNA (`-keep` untuk binding `uniffi.*`).
  3. Verifikasi sebelum rilis pertama: `apksigner verify --print-certs` menunjukkan sertifikat rilis, bukan debug.

### S-05 — URL dari server dipakai tanpa validasi skema/host; reqwest tanpa `.https_only()`

- **Severity:** Important
- **Bukti:**
  - `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt:22-28` (`getDownloadUrl`): mengembalikan `info.proxyUrl ?: info.downloadUrl` apa adanya — hanya `require(url.isNotBlank())`, tanpa cek skema/host.
  - `core/src/models.rs:537-560` (`parse_download`): `download_url` / `proxy_url` diambil mentah dari JSON proxy.
  - `app/src/main/java/com/musictoday/player/PlayerRepository.kt:90`: hanya `require(info.url.isNotBlank())` sebelum URL diteruskan ke ExoPlayer (`PlaybackService.kt`, `setMediaUrl`).
  - `core/src/api.rs:77-80`: `Client::builder().user_agent(...).timeout(15s)` — **tidak ada `.https_only()`** dan **tidak ada kebijakan redirect kustom**. Default reqwest: mengikuti redirect hingga 10 hop, termasuk downgrade https→http bila server mengarahkan (sumber: `reqwest 0.12.28` `src/redirect.rs` — policy default `limited(10)`, `attempt.follow()` tanpa cek skema; `ClientBuilder::https_only` default-nya `false`).
  - `core/src/local.rs:117-119` (`LocalClient::with_bases`): builder yang sama, tanpa `.https_only()`.
- **Dampak:** bila proxy (atau CDN di belakangnya) mengembalikan URL `http://` atau redirect ke `http://`, client Rust akan mengambil konten lewat cleartext — dapat diintip/dimodifikasi di jaringan (Wi-Fi publik). Jalur Kotlin (OkHttp di `DownloadWorker`) lebih aman karena OkHttp 4.x menegakkan Network Security Config aplikasi (`usesCleartextTraffic=false`, lihat §6), tetapi jalur Rust **tidak** dilindungi platform sama sekali (S-01). Catatan pembatas: skenario ini mensyaratkan proxy/CDN yang sudah jahat/terkompromi — yang bila terjadi sudah merupakan kompromi penuh (S-02); temuan ini adalah pertahanan berlapis, bukan kerentanan yang berdiri sendiri.
- **Perbaikan yang disarankan:**
  1. Tambahkan `.https_only(true)` pada kedua builder reqwest (`core/src/api.rs:77`, `core/src/local.rs:117`).
  2. Validasi URL hasil server sebelum dipakai: tolak skema selain `https`, dan batasi host ke daftar yang diharapkan (`ytapi.apime.cyou`, `*.googlevideo.com`, host unduhan SnapYT yang terdaftar) — di `RustDownloadUrlProvider` dan sebelum `PlayerRepository` meneruskan URL ke ExoPlayer.
  3. Tambahkan tes: respons `download/v3` dengan `proxy_url` ber-skema `http://` harus ditolak.

---

## 3. Temuan Minor

### S-06 — Tabrakan kunci cache: `"a/b"` dan `"a_b"` memetakan ke file yang sama

- **Severity:** Minor
- **Bukti:**
  - `core/src/cache.rs:41-47` (`path()`): setiap karakter non-alfanumerik (kecuali `-`/`_`) diganti `_`. Simulasi atas fungsi ini: `cache_path("a/b") == cache_path("a_b") == "<dir>/a_b.json"` — **terbukti tabrakan**.
  - Dampak praktis saat ini **nol**: `with_cache()` tidak pernah dipanggil di kode produksi — hanya di tes (`core/tests/search_cache.rs:89`). `MusicToday::new()` (`core/src/bridge.rs:45-49`) membangun `YtapiClient::new()` tanpa cache. Jadi cache file saat ini adalah kode mati di aplikasi (home/search selalu memanggil jaringan — soal performa, bukan keamanan).
- **Perbaikan:** bila cache di-wire nanti, gunakan hash kunci (mis. SHA-256 / xxhash hex) sebagai nama file, bukan sanitasi karakter; atau sertakan pemisah yang tidak bisa bertabrakan. Sampai saat itu, putuskan eksplisit: hapus `FileCache` atau pasang wiring-nya.

### S-07 — `safeId` kosong → semua ID non-alfanumerik menulis file yang sama

- **Severity:** Minor
- **Bukti:**
  - `app/src/main/java/com/musictoday/player/DownloadWorker.kt:88-89`: `safeId = songId.filter { isLetterOrDigit() || '-' || '_' }`; `targetFile = File(downloadsDir, "$safeId.opus")`.
  - Simulasi: `safeId("../../..") == ""` → file `downloads/.opus`. Semua ID yang seluruh karakternya tersaring akan **berbagi satu file** dan saling menimpa (termasuk status DB yang berbeda-beda untuk `songId` yang berbeda).
  - Bukan traversal (lihat §6 — traversal terbukti tidak mungkin), hanya tabrakan.
- **Perbaikan:** tolak `songId` dengan `safeId` kosong di awal `doWork()` (atau di `enqueue()`), dan idealnya validasi format ID YouTube (`^[A-Za-z0-9_-]{11}$` untuk video) sebelum mengunduh.

### S-08 — Permission `WAKE_LOCK` mati

- **Severity:** Minor
- **Bukti:** `app/src/main/AndroidManifest.xml:8` mendeklarasikan `WAKE_LOCK`. Pencarian di seluruh `app/src/main` tidak menemukan pemakaian `WAKE_LOCK`, `wakeLock`, `setWakeMode`, atau `PowerManager` — ExoPlayer hanya mengambil wake lock bila `setWakeMode()` dipanggil, dan kode tidak memanggilnya (`PlaybackService.kt` membangun `ExoPlayer.Builder(this).build()` tanpa wake mode).
- **Perbaikan:** hapus permission dari manifest, atau dokumentasikan bila sengaja disiapkan untuk pemutar latar di Task 5.

### S-09 — Room DB + cache + file unduhan tidak terenkripsi at rest

- **Severity:** Minor
- **Bukti:**
  - `app/src/main/java/com/musictoday/data/local/MusicDatabase.kt:26,49`: Room standar tanpa SQLCipher; `exportSchema = false`; `fallbackToDestructiveMigration()` (wajar pra-rilis).
  - File unduhan di `filesDir/downloads/` (`DownloadWorker.kt:86`), cache di direktori internal — semuanya MODE_PRIVATE aplikasi, tetapi plaintext di disk.
- **Dampak:** rendah — tidak ada data sensitif yang disimpan (tidak ada login/token — lihat §6; riwayat/favorit/playlist/lirik adalah data non-sensitif). Risiko nyata hanya bila perangkat di-root / diakses fisik dengan adb backup (sudah dimitigasi `allowBackup=false`, `AndroidManifest.xml:14`).
- **Perbaikan:** tidak wajib; bila ingin hardening, enkripsi hanya bila ada data sensitif di masa depan (mis. bila suatu saat ada login). Jangan menambah SQLCipher hanya demi checklist — biaya performa di HP kentang tidak sebanding.

### S-10 — OkHttp 4.12.0 tertinggal dari 4.12.1 (blokir intermediate eMudhra)

- **Severity:** Minor
- **Bukti:** `app/build.gradle.kts:94`: `okhttp:4.12.0` (Okt 2023). Changelog resmi OkHttp 4.x: **4.12.1 (2026-10-22) — "Fix: Block 8 compromised eMudhra intermediate certificates."** Versi 4.12.0 tidak memblokir intermediate tersebut. Sebaliknya, 4.12.0 sudah berisi perbaikan CVE-2023-3635 (Okio 3.6.0) dan CVE-2021-0341 (hostname verification) — keduanya sudah diperbaiki di versi ini.
- **Perbaikan:** naikkan ke `okhttp:4.12.1` (atau yang terbaru saat rilis). Catatan: sebuah artikel web beredar mengklaim "CVE-2024-XXXX kritis di OkHttp ≤4.12.0" — ID CVE-nya placeholder dan klaimnya tidak didukung changelog resmi, jadi **tidak** dijadikan temuan.

### S-11 — MediaSession tanpa allowlist controller

- **Severity:** Minor
- **Bukti:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:69-78`: `MediaSession` menerima controller apa pun; `onPlayFromMediaId` menjalankan `repository.play(mediaId)` untuk mediaId arbitrer dari aplikasi lain.
- **Dampak:** rendah dan merupakan perilaku standar Android (semua pemutar musik begitu). Aplikasi lain di perangkat bisa memicu pemutaran lagu apa pun (dengan ID YouTube arbitrer) dan memicu request jaringan — tidak ada eskalasi ke data sensitif.
- **Perbaikan:** opsional — batasi controller lewat `MediaSession.setControllerCallback` / cek paket controller bila diinginkan; bukan prioritas.

### S-12 — Dependensi Gradle tanpa dependency locking

- **Severity:** Minor
- **Bukti:** tidak ada `gradle.lockfile` di repo; `settings.gradle.kts` memakai `FAIL_ON_PROJECT_REPOS` (baik) dengan repository `google()` + `mavenCentral()`; versi dependensi dideklarasi eksplisit di `app/build.gradle.kts`, tetapi versi **transitif** mengambang dan tidak ada verifikasi checksum.
- **Perbaikan:** aktifkan dependency locking (`dependencyLocking { lockAllConfigurations() }`) dan jalankan pemindai kerentanan (OSV-Scanner / OWASP Dependency-Check) di CI sebelum rilis.

---

## 4. Jaringan

| Aspek | Status |
|---|---|
| `usesCleartextTraffic` | **false** — `AndroidManifest.xml:19`. Benar. |
| TLS jalur Kotlin/OkHttp | OkHttp default (tanpa `sslSocketFactory`/`HostnameVerifier` kustom — grep bersih); mengikuti Network Security Config platform. |
| TLS jalur Rust | rustls + native roots (klaim) / webpki-roots (realita) — lihat S-01. Tidak ada `dangerous_accept_invalid_certs` / `NoVerifier` di kode produksi (grep bersih; `NoVerifier` hanya ada di dalam crate reqwest, tidak dipakai). |
| Certificate pinning | **Tidak ada di mana pun.** Risiko dinilai di S-01/S-02. |
| User-Agent palsu | Jalur utama: UA browser Android (`core/src/api.rs:16-17`) — dibutuhkan agar lolos Cloudflare 403/1010 (kontrak). Jalur fallback: UA iOS/produser palsu — lihat S-03. |
| Header Innertube | `X-YouTube-Client-Name/Version`, `Origin`, `Referer` meniru klien resmi (`core/src/local.rs:123-136`). Tanpa API key. |
| Timeout | Sudah diperbaiki (I4): 15 detik di kedua client Rust (`core/src/api.rs:77-80`, `core/src/local.rs:117-119`); OkHttp DownloadWorker 30/60 detik (`DownloadWorker.kt:275-278`). |
| Retry/backoff | Sudah ada (I5): 429/5xx, maks 3x, backoff eksponensial cap 5 detik (`core/src/api.rs:131-172`). |
| Redirect | Default reqwest (maks 10 hop), tanpa `.https_only()` — lihat S-05. |

## 5. Penyimpanan

| Aspek | Status |
|---|---|
| Data sensitif (token/login) | **Tidak ada.** Verifikasi: grep `password\|api[_-]?key\|secret\|token\|bearer\|keystore\|credential` di `app/src`, `core/src`, `*.kts`, `gradle.properties`, `local.properties` menghasilkan nol. Tidak ada login di aplikasi; API tanpa auth (kontrak Aturan 2); Innertube tanpa `key=` (`core/src/local.rs:123`). |
| Room DB | 7 tabel (songs, favorites, history, playlists, playlist_songs, queue, downloads). Isi: metadata lagu, riwayat, favorit, playlist, path file unduhan, lirik (`DownloadEntity.kt:49-50`). **URL stream tidak disimpan** — kolom `streamUrl`/`streamUrlExpiry` sudah dihapus (M14; `MusicDatabase.kt:22`, `SongEntity.kt:26`). DB internal, `allowBackup=false`. |
| Cache file | `FileCache` (`core/src/cache.rs`): cap 10 MB + eviction (perbaikan M8). **Sanitasi terbukti** (lihat §6). Namun belum di-wire di produksi (S-06). |
| File unduhan | `filesDir/downloads/<safeId>.opus` (`DownloadWorker.kt:86-89`). **Sanitasi terbukti** (lihat §6). Tidak diekspos lewat FileProvider/MediaStore (grep bersih). |
| Path traversal | **Tidak mungkin** lewat kedua sanitasi — bukti di §6. |
| Enkripsi at rest | Tidak ada (S-09, Minor, data non-sensitif). |

## 6. Verifikasi sanitasi path (bukti eksekusi)

Simulasi persis atas logika kode (fungsi `path()` di `core/src/cache.rs:41-47` dan filter `safeId` di `DownloadWorker.kt:88`):

| Input jahat | Hasil cache | Hasil `safeId` |
|---|---|---|
| `../../etc/passwd` | `<dir>/______etc_passwd.json` | `etcpasswd` |
| `../../../data/data/com.musictoday/databases/music_today_database` | `<dir>/_________data_data_com_musictoday_databases_music_today_database.json` | `datadatacommusictodaydatabasesmusic_today_database` |
| `album:../../etc/passwd` | `<dir>/album_______etc_passwd.json` | `albumetcpasswd` |
| `....//....//etc/passwd` | `<dir>/____________etc_passwd.json` | `etcpasswd` |
| `x\x00y` (byte NUL) | `<dir>/x_y.json` | `xy` |
| `song\u202e../x` (override RTL) | `<dir>/song____x.json` | `songx` |
| `..` | `<dir>/__.json` | `` (kosong — lihat S-07) |
| `` (kosong) | `<dir>/.json` | `` (kosong — lihat S-07) |

- Tes unit yang ada juga menguatkan: `core/tests/cache.rs:32-38` (`unsafe_key_characters_are_sanitized`) menulis `../../etc/passwd` dan menegaskan tidak ada file yang keluar dari direktori cache.
- Catatan: `isLetterOrDigit()` Kotlin bersifat Unicode-aware (huruf non-ASCII lolos), tetapi pemisah path (`/`, `\`, `:`, NUL) selalu tersaring, jadi traversal tetap mustahil. Satu-satunya celah adalah tabrakan nama (S-06, S-07), bukan traversal.

## 7. Permission manifest & komponen exported

`app/src/main/AndroidManifest.xml` (dibaca utuh):

| Permission | Dipakai di mana | Status |
|---|---|---|
| `INTERNET` (:4) | Semua jaringan (Rust + OkHttp + ExoPlayer + Coil) | Dipakai |
| `FOREGROUND_SERVICE` (:5) | `PlaybackService` (MediaSessionService) | Dipakai |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (:6) | `PlaybackService`, `foregroundServiceType="mediaPlayback"` (:33) | Dipakai |
| `POST_NOTIFICATIONS` (:7) | Notifikasi media via MediaSession (API 33+) | Dipakai (implisit framework) |
| `WAKE_LOCK` (:8) | Tidak dipakai di mana pun (grep bersih) | **Mati — S-08** |
| `RECEIVE_BOOT_COMPLETED` | Sudah dihapus (komentar manifest :9-10); tidak ada BootReceiver di kode | Sudah benar |

Komponen exported:

| Komponen | Exported | Risiko |
|---|---|---|
| `MainActivity` (:21-29) | `true` + intent-filter `MAIN`/`LAUNCHER` | Normal — launcher. Tidak ada deep link / `ACTION_VIEW` / skema kustom. |
| `PlaybackService` (:31-33) | `false` | Benar. Media controller tetap bisa terhubung lewat token MediaSession (standar Android) — lihat S-11. |
| Receiver / Provider / Activity lain | Tidak ada | Tidak ada permukaan serangan tambahan. |

Lainnya: `allowBackup=false` (:14) benar; tidak ada `networkSecurityConfig` kustom (default platform berlaku); tidak ada WebView / `addJavascriptInterface` / FileProvider (grep bersih); logging hanya satu `Log.e` dengan mediaId (`PlaybackService.kt:135`) — tidak ada data sensitif di log.

## 8. Dependensi

### Rust (`core/Cargo.toml`, `core/Cargo.lock`, 184 paket)

| Paket (terkunci) | Hasil pemeriksaan |
|---|---|
| `reqwest 0.12.28` | Tidak ditemukan advisory yang berlaku untuk versi ini di sumber yang diperiksa. |
| `rustls 0.23.49` | **Aman dari RUSTSEC-2026-0346 s.d. -0349** (mempengaruhi 0.23.45, diperbaiki di 0.23.46). |
| `rustls-webpki 0.103.17` | **Aman dari RUSTSEC-2026-0382** (mempengaruhi 0.103.15, diperbaiki di 0.103.16; penerimaan intermediate emSign yang tidak dipercaya). |
| `webpki-roots 1.0.12` | **Aman dari RUSTSEC-2026-0381** (mempengaruhi 1.0.8, diperbaiki di 1.0.10; root emSign). |
| `serde_json 1.0.157` | **Aman dari RUSTSEC-2026-0649/-0650/-0659** (diperbaiki tepat di 1.0.157). |
| `url 2.5.9` | **Aman dari RUSTSEC-2026-0592** (diperbaiki tepat di 2.5.9). |
| `serde 1.0.230`, `thiserror 2.0.21`, `uniffi 0.29.5`, `hyper 1.13.1`, `tokio 1.54.2`, `ring 0.17.14`, `base64 0.22.1` | Tidak ditemukan advisory yang berlaku di sumber yang diperiksa. |

Batasan metode: kueri langsung ke OSV API dari sandbox ini gagal (respons kosong; percobaan ulang tidak dilakukan karena persetujuan tertunda), jadi pemeriksaan di atas adalah **pemeriksaan silang terhadap advisory RustSec yang dipublikasikan** (Des 2026), bukan hasil `cargo audit`. **Wajib** menjalankan `cargo audit` / `cargo deny` di CI sebelum rilis — itu satu-satunya pemeriksaan definitif.

### Gradle (`app/build.gradle.kts`)

| Dependensi | Hasil pemeriksaan |
|---|---|
| `okhttp 4.12.0` (:94) | Tertinggal dari 4.12.1 — lihat S-10. CVE lama (CVE-2021-0341, CVE-2023-3635 via Okio) sudah diperbaiki di versi ini. |
| `jna 5.16.0` (:97) | Tidak ditemukan CVE yang berlaku di sumber yang diperiksa. |
| `media3 1.5.0` (:81-83), `room 2.6.1` (:86-88), `work-runtime-ktx 2.10.0` (:91), `coil-compose 3.0.4` (:78), Compose BOM 2024.12.00 (:70), `kotlinx-coroutines 1.9.0` (:66-67) | Tidak ditemukan CVE yang berlaku di sumber yang diperiksa; versi-versi ini adalah rilis stabil yang umum dipakai. |
| Transitif | **Tidak dapat diverifikasi** — tidak ada Gradle/wrapper di lingkungan ini dan tidak ada `gradle.lockfile` (lihat I7 di BUG-LIST dan S-12). |

## 9. Dugaan yang belum terbukti (bukan temuan — perlu uji)

- **D-01 — OkHttp dan Network Security Config.** Diasumsikan OkHttp 4.x menegakkan `usesCleartextTraffic=false` untuk jalur `DownloadWorker` (perilaku OkHttp 4.x yang terdokumentasi). Belum diuji runtime dengan URL `http://` di perangkat.
- **D-02 — Redirect https→http di reqwest.** Dari sumber reqwest 0.12.28, policy default mengikuti hingga 10 hop tanpa cek skema; belum ada tes redirect di repo yang membuktikannya secara runtime.
- **D-03 — Perilaku TLS Rust di HP nyata.** Rantai bukti (openssl-probe 0.2.2 → nol root di Android; reqwest menggabungkan webpki-roots) kuat, tetapi belum pernah dijalankan di HP Android nyata — semua tes live berjalan di sandbox Linux. Uji di perangkat adalah langkah verifikasi wajib untuk S-01.
- **D-04 — CVE dependensi Gradle.** Klaim "tidak ada CVE" di §8 hanya dari pencarian manual; pemindaian definitif (OSV-Scanner / Dependency-Check) belum bisa dijalankan karena tidak ada Gradle di lingkungan ini.

## 10. Yang diperiksa dan TIDAK bermasalah (tidak dilaporkan ulang dari BUG-LIST)

- `usesCleartextTraffic=false`, `allowBackup=false`, `PlaybackService` terdaftar dengan `foregroundServiceType="mediaPlayback"` — sudah benar (BUG-LIST § "TIDAK bermasalah").
- Sanitasi path traversal (`safeId` + sanitasi key cache) — terbukti bekerja (§6); BUG-LIST sudah mencatatnya, audit ini menambahkan bukti eksekusi simulasi + kasus NUL/RTL.
- `RECEIVE_BOOT_COMPLETED` sudah dihapus; tidak ada BootReceiver.
- Tidak ada `unwrap()`/`expect()` di `core/src/` (hanya di tes); tidak ada `dangerous_accept_invalid_certs`, `HostnameVerifier`, atau `TrustManager` kustom.
- Tidak ada secret/token/password/keystore di repo (grep menyeluruh bersih).
- URL stream tidak pernah di-cache dan tidak disimpan di DB (M14 sudah diperbaiki).
- `FileCache` punya cap + eviction (perbaikan M8); `put()` mengembalikan `Result` (bukan lagi menelan error).
- Timeout 15 detik (I4) dan retry/backoff 429/5xx (I5) sudah ada di kedua client Rust.
- `PlayerRepository` menolak URL kosong (`PlayerRepository.kt:90`) dan memeriksa ulang expiry setelah refresh (M2).

---

## Lampiran — file yang dibaca

`docs/API-CONTRACT.md`, `app/src/main/AndroidManifest.xml`, `core/src/api.rs`, `core/src/bridge.rs`, `core/src/cache.rs`, `core/src/lib.rs`, `core/src/local.rs`, `core/src/models.rs` (§ download), `core/Cargo.toml`, `core/Cargo.lock`, `core/tests/cache.rs`, `app/build.gradle.kts`, `settings.gradle.kts`, `app/src/main/java/com/musictoday/MusicTodayApp.kt`, `MainActivity.kt`, `data/local/MusicDatabase.kt`, `SongEntity.kt`, `MusicDao.kt`, `DownloadEntity.kt`, `player/PlaybackService.kt`, `PlayerRepository.kt`, `DownloadWorker.kt`, `RustAudioSource.kt`, `RustDownloadUrlProvider.kt`, `docs/analysis/BUG-LIST.md`.
