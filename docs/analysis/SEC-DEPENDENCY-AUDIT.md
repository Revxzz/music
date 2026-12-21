# Audit Dependensi — Keamanan (S4)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal audit:** 2026-12-21 WIB
- **Ruang lingkup:** baca-saja. `core/Cargo.toml` + `core/Cargo.lock` (184 crate) dan `app/build.gradle.kts` + `build.gradle.kts` (root). Tidak ada kode yang diubah, tidak ada Gradle yang dijalankan (Gradle diblokir total), tidak ada `cargo audit` yang bisa dijalankan (cargo tidak terpasang di VM ini — verifikasi advisori Rust dilakukan manual terhadap RustSec/OSV lewat web).
- **Metode:** versi ter-resolve dicatat dari lockfile/gradle; tiap dependensi utama diperiksa terhadap advisory publik (RustSec, NVD, Red Hat, GitHub Security Advisories, changelog upstream, developer.android.com). Klaim CVE hanya ditulis bila ada sumber yang dikutip. Bila tidak ada data publik yang ditemukan, ditulis apa adanya.
- **Status Kotlin:** 353 `@Test`, 0 dieksekusi (Gradle diblokir) — jadi versi library Android di bawah ini **belum bisa diverifikasi lewat dependency resolution Gradle**; yang tercatat adalah versi yang dideklarasikan di `build.gradle.kts`.

---

## Ringkasan eksekutif

| Area | Putusan |
|---|---|
| Rust core (TLS stack) | **BAIK.** Lockfile sudah berisi versi yang memperbaiki semua advisory RustSec besar 2025–2026 (rustls, rustls-webpki, webpki-roots, ring, quinn-proto, serde_json, url). Tidak ada CVE aktif yang ditemukan pada versi ter-resolve. |
| Rust core (lainnya) | UniFFI 0.29.5 tertinggal 4 minor (terbaru 0.33.0) — risiko kompatibilitas, bukan CVE. |
| Android/Kotlin | **KEDALUWARSA SIGNIFIKAN.** Hampir semua library tertinggal 1–2 tahun: Media3 1.5.0 (terbaru 1.11.1), Room 2.6.1 (terbaru 2.8.5 / Room 3.0.3), OkHttp 4.12.0 (terbaru 4.12.1), Kotlin 2.1.0 (terbaru 2.5.0), AGP 8.7.3, Compose BOM 2024.12.00 (terbaru 2026.12.00), Coil 3.0.4 (terbaru 3.7.0), JNA 5.16.0 (terbaru 5.18.1). |
| Temuan keamanan tertinggi | **OkHttp 4.12.0** — melewatkan pemblokiran 8 intermediate eMudhra yang dikompromikan (ditambahkan di 4.12.1, Okt 2026). Ini relevan langsung karena jalur download memakai OkHttp ke host ytapi. |
| Temuan proses | **Tidak ada Gradle wrapper di repo** (`gradlew` dan `gradle/wrapper/gradle-wrapper.properties` tidak ditemukan), tidak ada dependency locking (`gradle.lockfile`), tidak ada version catalog. Versi Gradle yang dipakai proyek tidak dapat ditentukan dari repo. |

**Prioritas perbaikan:** P1 = OkHttp → 4.12.1 (keamanan, sekali ganti angka). P2 = JNA → ≥5.17.0 (dukungan 16 KB page size, syarat Play Store). P3 = Media3, Room, Coil, WorkManager, coroutines, lifecycle, navigation (kedaluwarsa, naik bertahap + uji). P4 = toolchain Kotlin/AGP/Compose BOM/KSP (naik bersama sebagai satu set yang kompatibel; jangan naik satu-satu). P5 = UniFFI 0.29.5 → 0.33.0 (breaking, regenerasi binding + rebuild `.so`).

---

## 1. Rust core — dependensi langsung

Sumber versi: `core/Cargo.lock` (bukan `Cargo.toml`, karena `Cargo.toml` memakai rentang semver longgar seperti `"1"` / `"0.12"`).

| Dependensi | Dipakai (Cargo.toml) | Ter-resolve (Cargo.lock) | Terbaru yang diketahui | CVE/advisory pada versi ter-resolve | Status |
|---|---|---|---|---|---|
| serde | `1` + derive | **1.0.230** | 1.0.230 (current) | Tidak ditemukan data publik | ✅ OK |
| serde_json | `1` | **1.0.157** | 1.0.157 (current) | Tidak ada — versi ini adalah versi **perbaikan** yang direkomendasikan OSV pada 2026-12-17 (lihat §1.1) | ✅ OK |
| thiserror | `2` | **2.0.21** | 2.0.21 (current) | Tidak ditemukan data publik | ✅ OK |
| uniffi | `0.29` | **0.29.5** | **0.33.0** (20 Nov 2026) | Tidak ditemukan data publik (tidak ada CVE/RUSTSEC untuk uniffi 0.29.x yang ditemukan) | ⚠️ Ketinggalan 4 minor; breaking di 0.30/0.31/0.32/0.33 — lihat §1.3 |
| reqwest | `0.12`, `default-features=false`, features `blocking, json, rustls-tls, rustls-tls-native-roots` | **0.12.28** | 0.12.28 (current di lini 0.12) | Tidak ditemukan data publik | ✅ OK |
| rustls (transitif via reqwest) | — | **0.23.49** | 0.23.49 | Tidak ada — sudah melewati versi perbaikan 0.23.46 (RUSTSEC-2026-0346..0349, 0285) — lihat §1.1 | ✅ OK |
| rustls-webpki (transitif) | — | **0.103.17** | 0.103.17 | Tidak ada — sudah melewati 0.103.16 (RUSTSEC-2026-0382 / CVE-2026-111943, distrust intermediate eMudhra) | ✅ OK |
| webpki-roots (transitif) | — | **1.0.12** | 1.0.12 | Tidak ada — sudah melewati 1.0.10 (RUSTSEC-2026-0381) | ✅ OK |
| rustls-native-certs (transitif) | — | **0.8.5** | 0.8.5 | Tidak ditemukan data publik | ✅ OK |
| ring (transitif via rustls) | — | **0.17.14** | 0.17.14 | Tidak ada — sudah melewati 0.17.12 yang memperbaiki **CVE-2025-4432 / RUSTSEC-2025-0009** (panic AES/QUIC, CVSS 3.1 5.3 Medium) | ✅ OK |
| tokio (transitif) | — | **1.54.2** | 1.54.2 | Tidak ditemukan data publik | ✅ OK |
| hyper (transitif) | — | **1.13.1** | 1.13.1 | Tidak ditemukan data publik | ✅ OK |
| url (transitif) | — | **2.5.9** | 2.5.9 | Tidak ada — 2.5.9 adalah versi perbaikan yang direkomendasikan OSV (2026-12-17) | ✅ OK |
| quinn-proto (transitif, lockfile-only) | — | **0.11.19** | 0.11.19 | Tidak ada — sudah melewati 0.11.18 (RUSTSEC-2026-0338..0342) | ✅ OK |
| idna (transitif) | — | **1.1.0** | 1.1.0 | Tidak ditemukan data publik | ✅ OK |
| base64 (transitif) | — | **0.22.1 dan 0.23.1** (dua versi sekaligus) | 0.23.x | Tidak ditemukan data publik | ℹ️ Duplikasi minor — lihat §1.4 |

### 1.1 TLS stack sudah bersih — bukti

Pemeriksaan silang terhadap advisory yang ramai dilaporkan pada proyek Rust lain (Desember 2026) menunjukkan lockfile ini **sudah berisi versi perbaikannya**:

- **rustls 0.23.49** ≥ 0.23.46, yang memperbaiki empat advisory 14 Okt 2026: RUSTSEC-2026-0346 (GHSA-c8m5-c952-6cm4, `Debug` session value membocorkan TLS master secret/resumption PSK, CVSS 4.0), RUSTSEC-2026-0347 (data aplikasi terkirim ke outer server setelah ECH rejection, CVSS 2.3), RUSTSEC-2026-0348 (dekompresi sertifikat Brotli bisa alokasi 1 GiB sebelum autentikasi, CVSS 3.7), RUSTSEC-2026-0349 (unauthenticated ServerHello bisa downgrade koneksi berikutnya ke X25519 klasik, CVSS 3.7); plus RUSTSEC-2026-0285 (handshake TLS 1.3 diterima di encryption level yang salah, CVSS 5.3, diperbaiki di 0.23.45). Sumber: [safeguard.sh — rustls 0.23.46: Four Advisories](https://safeguard.sh/resources/blog/rustls-0-23-46-october-2026-advisories), [OSV/RUSTSEC-2026-0285 dkk. via nantian-gw/dataplane#85](https://github.com/nantian-gw/dataplane/issues/85). Catatan: tidak satu pun dari lima advisory ini memiliki CVE ID — hanya RUSTSEC/GHSA.
- **rustls-webpki 0.103.17** ≥ 0.103.16 (RUSTSEC-2026-0382 / CVE-2026-111943: verifikasi sertifikat bisa menerima path melalui intermediate eMudhra yang sudah di-distrust) dan **webpki-roots 1.0.12** ≥ 1.0.10 (RUSTSEC-2026-0381). Sumber: [nantian-gw/dataplane#85](https://github.com/nantian-gw/dataplane/issues/85), [netdata PR #24688](https://www.cubic.dev/pr/netdata/netdata/pull/24688).
- **ring 0.17.14** ≥ 0.17.12 yang memperbaiki CVE-2025-4432 / RUSTSEC-2025-0009 (panic pada `ring::aead::quic::HeaderProtectionKey::new_mask()` saat overflow checking aktif; hanya relevan untuk QUIC dan debug build — core ini tidak memakai QUIC, dan release build Rust mematikan overflow checking secara default). Sumber: [NVD CVE-2025-4432](https://nvd.nist.gov/vuln/detail/cve-2025-4432).
- **quinn-proto 0.11.19** ≥ 0.11.18 (RUSTSEC-2026-0338..0342: panic/memory-exhaustion pada QUIC). Sumber: [SPARK-60371](https://issues.apache.org/jira/browse/SPARK-60371). Catatan: quinn hanya ditarik bila fitur `http3` reqwest aktif — di `Cargo.toml` fitur itu **tidak** diaktifkan, jadi quinn ada di lockfile tapi (hampir pasti) tidak masuk ke binary. Sama seperti di kasus Spark, ini temuan lockfile-only.
- **serde_json 1.0.157** dan **url 2.5.9** adalah persis versi yang dinyatakan bersih dari advisory oleh pengecekan OSV pada 2026-12-17. Sumber: [nantian-gw/dataplane#85](https://github.com/nantian-gw/dataplane/issues/85).

**Sisa risiko TLS yang bukan dari versi dependensi** (sudah didokumentasikan di komentar `Cargo.toml` dan `docs/analysis/SECURITY-FIXES.md`, diulang di sini karena relevan): trust anchor efektif adalah bundle `webpki-roots` yang dibekukan saat compile — root store Android dan Network Security Config platform **tidak berlaku** untuk client Rust; CA yang dipasang pengguna tidak dipercaya jalur Rust; certificate pinning belum dipakai (butuh keputusan Malik). Ini risiko desain, bukan CVE, dan tidak berubah oleh bump versi.

### 1.2 Catatan HTTP/2

`h2` **tidak ada** di `Cargo.lock` meskipun `hyper 1.13.1` ada. Itu konsisten dengan `default-features = false` pada reqwest tanpa fitur `http2`: client Rust hanya HTTP/1.1. Bukan kerentanan — tapi berarti tidak ada keuntungan multiplexing HTTP/2 ke ytapi, dan bila suatu hari fitur `http2` diaktifkan, `h2` akan masuk dan perlu diaudit ulang (versi `h2` 0.4.19 disebut sebagai versi perbaikan dalam PR netdata yang sama).

### 1.3 UniFFI 0.29.5 — ketinggalan, bukan CVE

Versi terbaru UniFFI adalah **0.33.0** (20 Nov 2026); 0.32.2 (23 Sep 2026), 0.32.0 (30 Jun 2026), 0.31.0 (14 Jan 2026), 0.30.0 (8 Okt 2025) sudah lewat. Sumber: [lib.rs uniffi_core / uniffi_macros](https://lib.rs/crates/uniffi_core), [uniffi-rs CHANGELOG](https://raw.githubusercontent.com/mozilla/uniffi-rs/main/CHANGELOG.md). Tidak ditemukan CVE/RUSTSEC untuk UniFFI 0.29.x. Risiko yang nyata adalah **kompatibilitas dan maintenance**:

- 0.31.0 adalah rilis **breaking** (checksum method berubah, argumen CLI `--lib-file` dihapus, nama properti record Kotlin berubah ke PascalCase).
- 0.31.2 memperbaiki bug JNA direct-mapped `u8`/`u16` return values di Android ARM32 — relevan karena binding Kotlin memakai JNA.
- 0.30/0.32/0.33 juga breaking di beberapa titik.
- Naik versi berarti: bump `uniffi` di `Cargo.toml`, regenerasi binding Kotlin dengan `uniffi-bindgen` yang sama versinya, rebuild `.so` untuk semua ABI, dan uji ulang bridge (Task 3). Jangan naik sebagai "sekadar bump" — perlakukan sebagai tugas migrasi (P5).

### 1.4 Temuan kecil Rust

- **Dua versi `base64` sekaligus (0.22.1 dan 0.23.1)** di lockfile — dua major line berbeda yang ditarik oleh dependensi transitif yang berbeda. Tidak ada CVE yang ditemukan untuk keduanya; dampaknya hanya ukuran binary dan duplikasi kode. Bisa dibersihkan saat `cargo update` berikutnya, prioritas rendah.
- **`toml 0.5.11`** (transitif, kemungkinan via uniffi/askama toolchain) adalah lini lama (0.5.x, pra-1.0). Tidak ditemukan data publik tentang CVE pada versi ini dalam pencarian audit ini — dicatat sebagai dependensi tua yang patut diperiksa ulang saat UniFFI di-upgrade, bukan sebagai temuan kerentanan.
- **`openssl-probe 0.2.2`** — hanya dipakai untuk menemukan system store; di Android stok tidak menemukan store Android (lihat komentar `Cargo.toml`). Bukan CVE.
- Total 184 crate di lockfile; crate lain (askama 0.13.1, syn 2.0.119/3.0.10, proc-macro2, quote, wasm-bindgen, dll.) adalah build-time/transitif dan tidak ditemukan data publik tentang advisory pada versi ter-resolve. **Rekomendasi proses:** pasang `cargo audit` (atau `cargo deny`) di CI begitu ada runner — audit ini bersifat manual dan bisa ketinggalan advisory baru.

---

## 2. Android / Kotlin — dependensi aplikasi

Sumber versi: `app/build.gradle.kts` (deklarasi) + `build.gradle.kts` root (plugin). **Versi ter-resolve tidak dapat diverifikasi** karena Gradle diblokir dan tidak ada wrapper/lockfile di repo (lihat §3). "Terbaru" di bawah adalah versi stabil terbaru yang ditemukan di sumber publik pada 2026-12-21.

| Dependensi | Dipakai | Terbaru stabil | Selisih | CVE/advisory pada versi dipakai | Status |
|---|---|---|---|---|---|
| Kotlin (plugin `org.jetbrains.kotlin.android`) | **2.1.0** | **2.5.0** (stable; 2.4.21 Okt 2026) | ~2 tahun, 4 minor | Tidak ditemukan data publik | ⚠️ Sangat kedaluwarsa |
| AGP (`com.android.application`) | **8.7.3** | **8.13.x** (lini 8.x); 9.5.3 (lini 9.x) | ~2 tahun | Tidak ditemukan data publik | ⚠️ Sangat kedaluwarsa |
| KSP (`com.google.devtools.ksp`) | **2.1.0-1.0.29** | 2.3.x–2.5.x (mengikuti Kotlin; mis. 2.3.15) | Mengikuti Kotlin | Tidak ditemukan data publik | ⚠️ Ikut Kotlin |
| Compose BOM (`androidx.compose:compose-bom`) | **2024.12.00** | **2026.12.00** | 2 tahun | Tidak ditemukan data publik | ⚠️ Sangat kedaluwarsa |
| Compose compiler extension (`kotlinCompilerExtensionVersion`) | **1.5.15** | (mengikuti Kotlin 2.3+/2.5; versi 1.5.x sudah lama ditinggalkan) | — | Tidak ditemukan data publik | ⚠️ Harus naik bersama Kotlin |
| Media3 (`media3-exoplayer/session/common`) | **1.5.0** | **1.11.1** (11 Nov 2026; stabil) | ~14 bulan, 6 minor | **Tidak ditemukan CVE publik untuk Media3 1.5.0.** Yang ada: banyak perbaikan bug playback/stabilitas di 1.6–1.11 (mis. playback stall, concurrency bug, NPE) | 🔶 Kedaluwarsa signifikan — risiko kualitas/stabilitas, bukan CVE terkonfirmasi |
| Room (`room-runtime/ktx`, `room-compiler` via KSP) | **2.6.1** | **2.8.5** (lini 2.x, 9 Sep 2026); **3.0.3** (Room3, `androidx.room3`, stabil sejak 1 Jul 2026) | 2 minor di lini 2.x; lini 2.x kini maintenance-only | Tidak ditemukan data publik | 🔶 Kedaluwarsa; 2.8 menaikkan `minSdk` library ke 23 (app sudah 24, aman) |
| WorkManager (`work-runtime-ktx`, `work-testing`) | **2.10.0** | **2.12.0** | 2 minor | Tidak ditemukan data publik | 🔶 Kedaluwarsa ringan |
| OkHttp (`com.squareup.okhttp3:okhttp`) | **4.12.0** (Okt 2023) | **4.12.1** (22 Okt 2026); 5.5.1 (lini 5.x) | 3 tahun tanpa patch | **Ya — lihat §2.1** | 🔴 **P1 — satu-satunya temuan keamanan aktif di sisi Android** |
| JNA (`net.java.dev.jna:jna`) | **5.16.0** | **5.18.1** (5.17.0 sudah cukup) | 2 minor | Tidak ditemukan data publik | 🔶 P2 — 5.17.0 menambah dukungan 16 KB page size (syarat Play Store) |
| Coil (`io.coil-kt.coil3:coil-compose`) | **3.0.4** | **3.7.0** (8 Des 2026) | 7 minor | Tidak ditemukan data publik | 🔶 Kedaluwarsa; 3.7.0 menaikkan minSdk ke 24 (app sudah 24) dan meng-update OkHttp internal ke 4.12.1 |
| kotlinx-coroutines (`core` + `android` + `test`) | **1.9.0** | **1.11.0** | 2 minor | Tidak ditemukan data publik | 🔶 Kedaluwarsa ringan |
| Lifecycle (`lifecycle-viewmodel-compose`, `lifecycle-runtime-compose`) | **2.8.7** | **2.11.1** | 3 minor | Tidak ditemukan data publik | 🔶 Kedaluwarsa |
| Navigation Compose | **2.8.4** | **2.10.2** | 2 minor | Tidak ditemukan data publik | 🔶 Kedaluwarsa ringan |
| Activity Compose | **1.9.3** | **1.13.0** | 4 minor | Tidak ditemukan data publik | 🔶 Kedaluwarsa |
| Material3 | via BOM 2024.12.00 | via BOM 2026.12.00 | — | Tidak ditemukan data publik | ⚠️ Ikut BOM |
| JUnit (test) | **4.13.2** | 4.13.2 (terakhir di lini 4.x) | — | Tidak ditemukan data publik | ✅ OK |
| Robolectric (test) | **4.13** | **tidak terverifikasi** dalam audit ini (tidak sempat dikonfirmasi ke sumber primer) | — | Tidak ditemukan data publik | ℹ️ Test-only; verifikasi versi terbaru saat Gradle hidup |
| androidx.test:core (test) | **1.6.1** | **tidak terverifikasi** dalam audit ini | — | Tidak ditemukan data publik | ℹ️ Test-only |
| `compileSdk` / `targetSdk` | **35** | 36/37 (Coil 3.7.0 memakai compileSdk 37.1) | 1–2 level | — | 🔶 Target SDK tertinggal; cek kebijakan target API Play Store sebelum rilis |
| `minSdk` | **24** | — | — | — | ✅ Konsisten dengan syarat Coil 3.7.0 / JNA 5.17.0 |

### 2.1 OkHttp 4.12.0 — temuan P1

**Fakta yang terverifikasi:**

1. **OkHttp 4.12.1 (22 Okt 2026) memblokir 8 intermediate certificate eMudhra yang dikompromikan.** 4.12.0 (Okt 2023) tidak memiliki pemblokiran itu. Sumber: [OkHttp 4.x Change Log](https://lysine.dev/okhttp/changelogs/changelog_4x/) ("Version 4.12.1 — Fix: Block 8 compromised eMudhra intermediate certificates"). Konteks yang sama juga muncul di advisory Rust: intermediate eMudhra yang dikompromikan adalah insiden Oktober 2026 yang membuat `rustls-webpki` 0.103.16 dan `webpki-roots` 1.0.10 dirilis. Sisi Rust proyek ini sudah diperbaiki; **sisi OkHttp (DownloadWorker) belum**. Dampak di proyek ini: `DownloadWorker` memakai OkHttp untuk mengunduh dari host ytapi — bila rantai sertifikat melibatkan intermediate eMudhra yang dikompromikan, 4.12.0 akan tetap mempercayainya.
2. **CVE-2026-129482** (Red Hat, CVSS 4.8 Moderate): certificate pinning bypass via trailing-dot hostname — `CertificatePinner` tidak menormalisasi hostname dengan trailing dot. Mempengaruhi OkHttp sampai 5.5.1. Sumber: [Red Hat CVE-2026-129482](https://access.redhat.com/security/cve/cve-2026-129482), [OpenCVE — Squareup](https://app.opencve.io/cve/?vendor=squareup&product=). **Namun: tidak berlaku untuk proyek ini** — grep atas `app/src` tidak menemukan pemakaian `CertificatePinner` (pinning memang belum dipakai; lihat `docs/analysis/SECURITY-FIXES.md`). Dicatat agar tidak salah diklaim sebagai kerentanan aktif.
3. CVE lama sudah diperbaiki di 4.12.0 dan **bukan** temuan: CVE-2021-0341 (hostname verification bypass, diperbaiki ≤4.9.2) dan CVE-2023-0833 (cookie injection) sudah tertutup di versi ini. Sumber: [OkHttp changelog](https://lysine.dev/okhttp/changelogs/changelog_4x/), [SUSATest](https://www.susatest.com/blog/cve-monitoring-for-mobile-dependencies).
4. **Artikel blog "CVE-2024-XXXX" tentang OkHttp (progerlib, 19 Des 2026) TIDAK dipakai sebagai sumber.** ID CVE-nya berupa placeholder ("XXXX"), klaim MITM-nya tidak cocok dengan advisory resmi mana pun, dan tidak ada entri NVD yang sesuai. Ini contoh sumber yang tidak kredibel — jangan dikutip sebagai bukti.

**Perbaikan:** `implementation("com.squareup.okhttp3:okhttp:4.12.0")` → `4.12.1`. Satu baris, tanpa perubahan API, tanpa risiko regresi fungsional yang diketahui. **Jangan** lompat ke 5.x tanpa evaluasi (5.x adalah lini terpisah; 5.5.1 masih terdampak CVE-2026-129482 bila pinning dipakai nanti).

### 2.2 Media3 1.5.0 — kedaluwarsa signifikan, tanpa CVE

Tidak ditemukan CVE publik untuk Media3/ExoPlayer 1.5.0 dalam pencarian audit ini. Yang terverifikasi adalah **jarak versi**: stabil terbaru 1.11.1 (11 Nov 2026), dengan 1.12.0-beta01 sudah ada. Sumber: [Android Developers — Media3 releases](https://developer.android.google.cn/jetpack/androidx/releases/media3?hl=en), [Media3 RELEASENOTES](https://raw.githubusercontent.com/androidx/media/master/RELEASENOTES.md). Release notes 1.6–1.11 mencatat perbaikan bug yang relevan untuk pemutar audio: playback stall, concurrency bug yang bisa melempar `IllegalStateException`/`IndexOutOfBoundsException`, NPE saat release `MediaController`, dan `ArrayIndexOutOfBoundsException` pada timeline live. Risiko di proyek ini adalah **stabilitas playback dan bug yang sudah diperbaiki upstream**, bukan kerentanan keamanan terkonfirmasi. Naik ke 1.11.1 berarti melewati 6 minor — uji playback ulang penuh (Task 3/5) setelah bump; jangan digabung dengan bump Kotlin/AGP dalam satu langkah.

### 2.3 Room 2.6.1 — kedaluwarsa, lini 2.x maintenance-only

Terbaru lini 2.x adalah **2.8.5** (9 Sep 2026); Google kini mengembangkan **Room 3.0.3** di koordinat baru `androidx.room3` (stabil 1 Jul 2026, Kotlin-only, KSP-only, coroutines-first). Sumber: [Android Developers — Stable Releases](https://developer.android.com/jetpack/androidx/versions/stable-channel), [CodePath Room Guide](https://guides.codepath.org/android/Room-Guide). Tidak ditemukan CVE untuk Room 2.6.1. Catatan migrasi: Room 2.8 menaikkan `minSdk` library ke 23 — app sudah `minSdk 24`, jadi aman. Room 3.0 adalah migrasi paket (`androidx.room` → `androidx.room3`) dan **bukan** bump biasa; rekomendasi: naik ke 2.8.5 dulu (P3), evaluasi Room 3.0 secara terpisah setelah rilis pertama (P5).

### 2.4 JNA 5.16.0 — P2 (Play Store, bukan CVE)

Tidak ditemukan CVE untuk JNA 5.16.0. Yang terverifikasi: **JNA 5.17.0 menambahkan dukungan 16 KB page size** yang dibutuhkan untuk memenuhi tenggat pengiriman Play Store (kasus Mozilla/Fenix, Bug 1981506), dan versi terbaru adalah 5.18.1. Sumber: [Mozilla Bug 1981506](https://bugzilla.mozilla.org/1981506), [BSD ports — jna 5.18.1 newest](https://daemonports.org/compare/jna/). Android 15+ mendorong 16 KB page size; JNA 5.16.0 membawa native `.so` lama yang berisiko ditolak/dibatasi di perangkat 16 KB. Karena binding UniFFI memakai JNA, bump ini sebaiknya dilakukan **bersama** pengujian bridge di perangkat/ARM64. Prioritas P2 — bukan darurat keamanan, tapi penghambat rilis.

### 2.5 Coil 3.0.4, WorkManager, coroutines, lifecycle, navigation

Tidak ditemukan CVE publik untuk versi-versi yang dipakai. Semuanya tertinggal 2–7 minor dari versi stabil terbaru (Coil 3.7.0, WorkManager 2.12.0, coroutines 1.11.0, lifecycle 2.11.1, navigation 2.10.2 — sumber: [Coil changelog](https://coil-kt.github.io/coil/changelog/), [AndroidX stable releases](https://developer.android.com/jetpack/androidx/versions/stable-channel), version catalog proyek-proyek publik Desember 2026). Catatan: Coil 3.7.0 menaikkan minSdk ke 24 (app sudah 24, aman) dan meng-update OkHttp internalnya ke 4.12.1 — bump Coil ikut membantu menutup celah §2.1 di jalur gambar. Bump-bump ini aman dilakukan bertahap, P3.

### 2.6 Toolchain Kotlin/AGP/Compose — P4 (naik sebagai satu set)

Kotlin 2.1.0 (Des 2024) → stabil terbaru **2.5.0**; AGP 8.7.3 → **8.13.x** (atau 9.5.3 di lini 9.x); KSP 2.1.0-1.0.29 mengikuti Kotlin; Compose BOM 2024.12.00 → **2026.12.00**; Compose compiler 1.5.15 sudah jauh tertinggal. Sumber kompatibilitas: [Kotlin Multiplatform compatibility guide](https://kotlinlang.org/docs/multiplatform-compatibility-guide.html) (Kotlin 2.5.0 current stable), [developer.android.com — AGP/Kotlin support](https://developer.android.com/build/kotlin-support). Tidak ditemukan CVE untuk toolchain ini. Risiko nyata: **kombinasi versi yang tidak kompatibel** (Kotlin ↔ AGP ↔ Gradle ↔ KSP ↔ Compose compiler harus naik bersama sesuai matriks resmi) dan fakta bahwa Kotlin 2.1.x sudah tidak menerima patch (lini 2.1 berakhir di 2.1.21). Rekomendasi: satu tugas migrasi toolchain tersendiri setelah Gradle hidup kembali, memakai pasangan yang sudah terbukti (mis. Kotlin 2.3.20 + AGP 8.13.2 + Gradle 8.13 + KSP 2.3.11, atau setara yang lebih baru bila matriks resmi mengizinkan). **Jangan naik satu komponen saja.**

---

## 3. Temuan proses / supply chain (di luar versi)

1. **Tidak ada Gradle wrapper di repo.** `gradlew`, `gradle/wrapper/gradle-wrapper.properties`, dan `gradle/wrapper/gradle-wrapper.jar` tidak ditemukan (hanya `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `local.properties`). Akibatnya: versi Gradle yang dipakai proyek **tidak dapat ditentukan dari repo**, build tidak reproducible dari checkout bersih, dan agen manapun tidak bisa menjalankan build tanpa menginstal Gradle sendiri. Ini harus diperbaiki (commit wrapper + distribusi Gradle yang dipin) begitu gate Gradle dibuka — bukan oleh audit ini.
2. **Tidak ada dependency locking.** Tidak ada `gradle.lockfile` dan tidak ada version catalog (`gradle/libs.versions.toml`). Resolusi transitif Android sepenuhnya mengambang; dua build di waktu berbeda bisa memakai versi transitif berbeda. Rekomendasi: aktifkan dependency locking Gradle + version catalog saat toolchain di-upgrade (P4).
3. **Tidak ada SBOM / audit otomatis.** Rust: tidak ada `cargo audit`/`cargo deny` di CI (dan cargo tidak tersedia di VM ini). Android: tidak ada pemindaian dependensi yang diketahui. Rekomendasi: tambahkan `cargo audit` (atau `cargo deny check advisories`) dan pemindaian Gradle (mis. OWASP Dependency-Check atau GitHub Dependabot) sebagai gate CI — audit manual seperti dokumen ini tidak scalable dan cepat basi.
4. **Konfigurasi rilis terkait (bukan dependensi, dicatat karena ditemukan saat audit):** `isMinifyEnabled = false` di buildType release (`app/build.gradle.kts`) — tidak ada shrinking/obfuscasi R8 di APK rilis. `android:usesCleartextTraffic="false"` di manifest sudah benar, dan `RustDownloadUrlProvider` menolak URL `http://`. Keduanya bukan temuan dependensi; R8 sebaiknya diaktifkan sebelum rilis pertama (tugas terpisah, perlu uji karena UniFFI/JNA memakai refleksi/JNI).

---

## 4. Prioritas perbaikan

| Prioritas | Tindakan | File | Usaha | Alasan |
|---|---|---|---|---|
| **P1** | OkHttp 4.12.0 → **4.12.1** | `app/build.gradle.kts` | 1 baris | Satu-satunya celah keamanan aktif yang terkonfirmasi (intermediate eMudhra yang dikompromikan tidak diblokir di 4.12.0). |
| **P2** | JNA 5.16.0 → **≥5.17.0** (5.18.1 terbaru) | `app/build.gradle.kts` | 1 baris + uji bridge | Dukungan 16 KB page size; syarat Play Store. Uji binding UniFFI di ARM64 setelah bump. |
| **P3** | Media3 1.5.0 → **1.11.1**; Room 2.6.1 → **2.8.5**; Coil 3.0.4 → **3.7.0**; WorkManager 2.10.0 → **2.12.0**; coroutines 1.9.0 → **1.11.0**; lifecycle 2.8.7 → **2.11.1**; navigation 2.8.4 → **2.10.2**; activity-compose 1.9.3 → **1.13.0** | `app/build.gradle.kts` | Bertahap, satu library per langkah + uji modul terkait | Kedaluwarsa 1–2 tahun; tanpa CVE terkonfirmasi, tapi menutup banyak bug playback/stabilitas dan mengikuti upstream. Jangan gabung semua dalam satu commit. |
| **P4** | Toolchain sebagai satu set: Kotlin 2.1.0 → 2.3.x/2.5.0, AGP 8.7.3 → 8.13.x/9.x, KSP mengikuti Kotlin, Compose BOM 2024.12.00 → 2026.12.00, Compose compiler mengikuti Kotlin; commit Gradle wrapper; aktifkan dependency locking + version catalog | `build.gradle.kts`, `app/build.gradle.kts`, wrapper baru | Tugas migrasi tersendiri | Kombinasi versi harus sesuai matriks kompatibilitas resmi; butuh Gradle hidup + seluruh 353 test Kotlin dieksekusi sebagai regresi. |
| **P5** | UniFFI 0.29.5 → **0.33.0** (breaking); evaluasi Room 3.0.3 (`androidx.room3`) | `core/Cargo.toml`, binding Kotlin, `.so` | Tugas migrasi tersendiri | Bukan CVE; butuh regenerasi binding + rebuild `.so` semua ABI + uji bridge penuh. |
| — | `cargo audit`/`cargo deny` + pemindaian dependensi Gradle di CI | CI | Sekali pasang | Mencegah audit manual basi; advisory baru (mis. gelombang RustSec Okt–Des 2026) harus tertangkap otomatis. |

**Urutan yang disarankan:** P1 sekarang (begitu Gradle bisa jalan — bump ini tidak butuh diagnosis Gradle, hanya edit versi + build+test). P2 bersamaan dengan P1 bila memungkinkan. P3 setelah P1/P2 hijau. P4 dan P5 sebagai tugas migrasi terpisah, **setelah** rilis pertama atau di jendela khusus — jangan dicampur dengan perbaikan bug fungsional.

**Yang TIDAK perlu dilakukan:** bump `serde`/`serde_json`/`thiserror`/`reqwest`/`rustls`/`ring`/`tokio`/`hyper`/`url`/`idna` — semuanya sudah di versi terbaru atau versi perbaikan advisory. Bump buta `cargo update` tanpa `cargo audit` justru berisiko memasukkan advisory baru yang belum diketahui.

---

## 5. Batasan audit ini

- **Gradle tidak dijalankan** (sesuai perintah blokir total) — jadi tidak ada `dependencies` resolution, tidak ada verifikasi versi transitif Android (mis. Okio yang dibawa OkHttp, SQLite yang dibawa Room, Guava transitif), dan tidak ada eksekusi 353 test Kotlin. Versi transitif Android adalah titik buta audit ini; begitu Gradle hidup, jalankan `./gradlew dependencies` + pemindai CVE dan bandingkan dengan dokumen ini.
- **Cargo tidak tersedia di VM ini** — `cargo audit` tidak bisa dijalankan; pemeriksaan Rust dilakukan manual terhadap RustSec/OSV/NVD lewat web. Ada kemungkinan advisory kecil pada crate transitif yang tidak tercakup; pasang `cargo audit` di CI untuk menutup celah ini.
- **Versi "terbaru" dicatat per 2026-12-21** dari sumber publik yang dikutip; akan basi dalam hitungan minggu. Selalu cek ulang ke sumber primer (crates.io, Maven Central/Google Maven, developer.android.com) sebelum bump.
- **Sumber yang sengaja tidak dipakai:** artikel blog dengan ID CVE placeholder ("CVE-2024-XXXX") — lihat §2.1 butir 4.
- Audit ini baca-saja: tidak ada file yang diubah kecuali dokumen ini sendiri; tidak ada commit.

---

## Sumber

- RustSec/OSV via [nantian-gw/dataplane#85](https://github.com/nantian-gw/dataplane/issues/85) (rustls 0.23.46, rustls-webpki 0.103.16, webpki-roots 1.0.10, serde_json 1.0.157, url 2.5.9 bersih di OSV 2026-12-17)
- [safeguard.sh — rustls 0.23.46: Four Advisories](https://safeguard.sh/resources/blog/rustls-0-23-46-october-2026-advisories) (RUSTSEC-2026-0285, 0346–0349)
- [NVD CVE-2025-4432](https://nvd.nist.gov/vuln/detail/cve-2025-4432) (ring, RUSTSEC-2025-0009)
- [SPARK-60371](https://issues.apache.org/jira/browse/SPARK-60371) (quinn-proto 0.11.18, rustls 0.23.46)
- [netdata PR #24688](https://www.cubic.dev/pr/netdata/netdata/pull/24688) (rustls-webpki 0.103.16, webpki-roots 1.0.10, quinn-proto 0.11.18)
- [OkHttp 4.x Change Log](https://lysine.dev/okhttp/changelogs/changelog_4x/) (4.12.1 memblokir 8 intermediate eMudhra)
- [Red Hat CVE-2026-129482](https://access.redhat.com/security/cve/cve-2026-129482) (OkHttp trailing-dot pinning bypass; tidak berlaku — pinning tidak dipakai)
- [Android Developers — Media3 releases](https://developer.android.google.cn/jetpack/androidx/releases/media3?hl=en) (stabil terbaru 1.11.1)
- [Media3 RELEASENOTES](https://raw.githubusercontent.com/androidx/media/master/RELEASENOTES.md)
- [Android Developers — Stable Releases](https://developer.android.com/jetpack/androidx/versions/stable-channel) (Room 2.8.5, Room3 3.0.3)
- [CodePath Room Guide](https://guides.codepath.org/android/Room-Guide) (Room 2.x maintenance-only, Room 3.0)
- [Coil changelog](https://coil-kt.github.io/coil/changelog/) (3.7.0, 8 Des 2026; OkHttp internal 4.12.1; minSdk 24)
- [Mozilla Bug 1981506](https://bugzilla.mozilla.org/1981506) (JNA 5.17.0, 16 KB page size)
- [BSD ports — jna](https://daemonports.org/compare/jna/) (JNA terbaru 5.18.1)
- [Kotlin Multiplatform compatibility guide](https://kotlinlang.org/docs/multiplatform-compatibility-guide.html) (Kotlin 2.5.0 current stable)
- [developer.android.com — AGP/Kotlin support](https://developer.android.com/build/kotlin-support)
- [uniffi-rs CHANGELOG](https://raw.githubusercontent.com/mozilla/uniffi-rs/main/CHANGELOG.md), [lib.rs uniffi_core](https://lib.rs/crates/uniffi_core) (UniFFI terbaru 0.33.0)
- File repo: `core/Cargo.toml`, `core/Cargo.lock`, `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/musictoday/player/DownloadWorker.kt`, `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt`
