# Perbaikan Keamanan — Fix Pass 3 (S-01 / S-02 / S-05)

- **Tanggal:** 2026-12-21
- **Acuan:** `docs/analysis/SECURITY-AUDIT.md` §2 (temuan S-01, S-02, S-05)
- **Cakupan:** hanya temuan S-01, S-02, S-05. S-03/S-04 dan S-06–S-12
  bukan bagian fix pass ini. Tidak ada commit, tidak ada Gradle yang
  dijalankan (blocker Gradle masih berlaku — lihat LEDGER.md).

---

## S-01 — Model kepercayaan TLS Rust (DIPERBAIKI sebagian, didokumentasikan)

### Yang diperbaiki

- **Komentar `core/Cargo.toml` diperbaiki agar jujur.** Komentar lama
  mengklaim trust berasal dari "system CA store (on a real phone:
  Android's store)". Yang benar (sesuai rantai bukti audit §2 S-01):
  trust anchor efektif = **Mozilla webpki-roots bundle yang dibekukan
  saat compile**; root native hanya ditambahkan bila ditemukan dan
  berhasil di-parse — dan di HP Android stok, `openssl-probe` tidak
  menemukan store Android (`/apex/com.android.conscrypt/cacerts` dan
  `/system/etc/security/cacerts` tidak di-probe, hanya PEM di
  `/etc/ssl/certs` + path Termux). Jadi yang dipercaya praktis HANYA
  bundle webpki-roots, **bukan** Android system store. Komentar baru
  juga mencatat konsekuensinya: pembaruan/pencabutan root oleh Android
  diabaikan, CA yang dipasang pengguna tidak dipercaya jalur Rust,
  Network Security Config platform tidak berlaku untuk client ini, dan
  tes live di sandbox TIDAK membuktikan perilaku TLS di perangkat
  (egress proxy sandbox lolos karena CA-nya ada di `/etc/ssl/certs`
  Linux; di HP, proxy yang sama akan gagal).
- **Tidak ada bypass verifikasi di kode.** Grep `danger_accept_invalid`,
  `NoVerifier`, `dangerous_` di `core/src/` dan `app/src/` menghasilkan
  **nol** — tidak ada `danger_accept_invalid_certs`, `NoVerifier`, atau
  `HostnameVerifier`/`TrustManager` kustom di kode produksi. Verifikasi
  TLS tetap penuh (rustls default); yang diperbaiki hanya klaim yang
  salah, bukan perilaku TLS.
- **Tidak ada perubahan fitur TLS, tidak ada pinning.** Sesuai
  instruksi fix pass: pinning butuh keputusan Malik (lihat "Sisa" di
  bawah).

### Sisa — butuh keputusan Malik

1. **Certificate pinning** (SPKI) untuk `ytapi.apime.cyou` dan
   `*.googlevideo.com`, dengan rencana rotasi — belum diputuskan.
   Tanpa pinning, pihak yang memegang CA sistem mana pun tetap bisa
   MITM jalur Rust (dan jalur ini mem-bypass Network Security Config).
2. **Alternatif: `rustls-platform-verifier`** (verifier JNI yang memakai
   verifier sistem Android, termasuk user CA + daftar distrust) sebagai
   pengganti `rustls-native-certs` — belum diputuskan.
3. **Uji TLS di HP nyata sebelum rilis pertama** (bukan hanya sandbox
   Linux) — wajib, belum dilakukan.
4. **Jadwal pembaruan `webpki-roots` berkala** — root membeku di versi
   compile; tanpa jadwal, root yang dicabut Mozilla tetap dipercaya
   sampai ada rilis baru.

---

## S-02 — Kepercayaan pada proxy ytapi + SnapYT (DIPERBAIKI sebagian, didokumentasikan)

### Yang diperbaiki

- **Validasi URL hasil server (lihat S-05 di bawah).** Respons proxy
  tidak lagi dipercaya buta untuk URL: `parse_download` dan
  `parse_audio` menolak URL non-https, dan `RustDownloadUrlProvider`
  menolak URL non-https sebelum dikembalikan ke `DownloadWorker`.
  Ini mitigasi S-02 butir 2 (validasi skema/host) untuk sisi skema;
  allowlist host TIDAK diterapkan (lihat "Sisa").
- **Risiko operator proxy didokumentasikan sebagai keputusan sadar**
  (bagian ini): proxy `ytapi.apime.cyou` dioperasikan pihak **tak
  dikenal**, tanpa perjanjian dan tanpa audit atas logging server.
  Operator melihat seluruh query pencarian, ID lagu, dan IP pengguna,
  dan dapat menyajikan konten/URL arbitrer atau mencatat perilaku
  mendengarkan. **Tidak ada perbaikan teknis di fix pass ini yang
  melindungi dari operator proxy itu sendiri** — pinning pun tidak
  (audit §2 S-02). Yang diperbaiki hanyalah pertahanan berlapis
  terhadap URL/redirect jahat (S-05). Penggunaan proxy ini adalah
  keputusan sadar Malik (ruling F2, LEDGER.md: ytapi tetap jalur
  primer; lokal hanya fallback). Bila proxy mati/berubah perilaku,
  jalan keluarnya adalah jalur fallback Innertube (Task 8) — yang
  harus dijaga tetap berfungsi.

### Sisa — butuh keputusan Malik / belum diterapkan

1. **Batas ukuran respons JSON: TIDAK diterapkan.** `reqwest 0.12.28`
   tidak menyediakan API batas ukuran body (diperiksa langsung dari
   sumber crate di registry lokal: hanya ada accessor
   `content_length()`; tidak ada `max_body_size` atau sejenisnya).
   Satu-satunya cara sederhana — menolak bila header `Content-Length`
   melebihi batas — tidak bisa diandalkan karena header itu dikontrol
   penyerang dan bisa absen (chunked). Menerapkan batas yang benar
   butuh membaca body secara streaming dengan hitungan byte sendiri
   di `get_json` — over-engineering untuk fix pass ini dan berisiko
   merusak panggilan live. Risiko praktis saat ini rendah: respons
   JSON ytapi/Innertube berukuran puluhan–ratusan KB, dan `serde_json`
   mem-parse dari `String` yang sudah dibaca penuh (`resp.text()`).
   Bila suatu hari respons membengkak, terapkan cap streaming di
   `get_json_deadline` (`core/src/api.rs`) dan `post()` (`core/src/local.rs`).
2. **Allowlist host URL belum diterapkan.** Audit menyarankan membatasi
   host ke `ytapi.apime.cyou`, `*.googlevideo.com`, dan host unduhan
   SnapYT yang terdaftar. Tidak diterapkan di fix pass ini karena
   daftar host SnapYT tidak stabil/terdokumentasi (sampel memakai
   `www.snapyt.app` + `redirector.googlevideo.com`, tapi host resolve
   bisa berubah tanpa pemberitahuan) — allowlist yang salah justru
   mematikan unduhan/streaming yang sah. Yang ditegakkan sekarang:
   skema harus `https` (S-05). Keputusan allowlist host ada di Malik /
   tim bila daftar host resmi sudah dipetakan dari sampel live.
3. **Pinning untuk `ytapi.apime.cyou`** — sama seperti S-01 butir 1:
   belum diputuskan; dicatat bahwa pinning tidak melindungi dari
   operator proxy itu sendiri.

---

## S-05 — URL tanpa validasi + redirect (DIPERBAIKI)

### Yang diperbaiki

1. **`.https_only(...)` pada kedua builder reqwest.**
   - `core/src/api.rs` (`YtapiClient::with_base`): `.https_only(true)`
     bila base-nya `https://` (produksi: `https://ytapi.apime.cyou`).
   - `core/src/local.rs` (`LocalClient::with_bases`): `.https_only(true)`
     bila KEDUA base `https://` (produksi: base Innertube).
   - **Penyimpangan sadar dari rekomendasi audit:** audit menyarankan
     `.https_only(true)` tanpa syarat. Penerapan tanpa syarat
     **memecahkan seluruh harness tes mock-server** — 9 file tes
     memakai `http://127.0.0.1` (bridge_cache, edge_cases,
     fallback_flag, local_fallback, operation_deadline, regression_r2,
     retry, search_cache, success_flag) dan gagal dengan
     `reqwest::Error { kind: Builder, source: BadScheme }` (terbukti
     saat fix pass ini dijalankan: `home_second_call_served_from_cache`
     gagal sebelum kondisional diterapkan). Mengubah harness ke TLS
     butuh server TLS di tes + cara menyuntik trust cert ke client
     produksi — bukan perbaikan minimal. Maka `https_only` dibuat
     kondisional pada skema base: base `https` → redirect downgrade
     https→http diblokir; base `http` → hanya dipakai tes loopback,
     yang cleartext-nya bukan ancaman S-05 (ancaman S-05 adalah
     intip/modifikasi di jaringan, bukan loopback). Base URL dikontrol
     kode, bukan server — server tidak bisa mengubah base menjadi
     `http`. Perilaku produksi identik dengan `.https_only(true)`
     tanpa syarat.
2. **Validasi skema URL hasil server di Rust** (`core/src/models.rs`,
   helper baru `require_https_url`):
   - `parse_audio`: `best.url` harus `https://` dengan host tidak
     kosong (sebelumnya hanya dicek tidak kosong).
   - `parse_download`: `download.url` DAN `proxyUrl` (bila ada) harus
     `https://`. Respons yang membawa URL `http://` ditolak seluruhnya
     (`Error::Api`, pesan menyebut skema https + field) — tidak ada
     fallback diam-diam ke URL lain.
   - Cek dilakukan leksikal (skema persis `https`, diikuti `://`,
     host tidak kosong, tanpa spasi/karakter kontrol) — tanpa crate
     `url` karena bukan dependensi langsung core (dan `Cargo.toml`
     hanya boleh diubah komentarnya di fix pass ini). Bukan allowlist
     host (alasan di S-02 butir 2).
3. **Validasi skema di Kotlin** (`RustDownloadUrlProvider.kt`,
   `requireHttps`): pertahanan berlapis di batas UniFFI — `proxyUrl`
   dan `downloadUrl` dicek `https://` + host tidak kosong sebelum
   dikembalikan ke `DownloadWorker`/ExoPlayer. URL `http://` ditolak
   dengan `IllegalArgumentException` (bukan fallback diam-diam).
   Dipakai `java.net.URI`, bukan `android.net.Uri`, supaya tetap bisa
   diuji sebagai unit test JVM murni.

### Bukti tes

**Rust — `core/tests/security_url_validation.rs` (baru, 5 tes). TDD:
ditulis dulu, 3 tes GAGAL sebelum perbaikan, 5/5 HIJAU sesudahnya.**

| Tes | Hasil sebelum | Hasil sesudah |
|---|---|---|
| `download_rejects_http_proxy_url` (proxy_url `http://…` ditolak) | GAGAL | lolos |
| `download_rejects_http_download_url` | GAGAL | lolos |
| `download_accepts_https_urls` | lolos | lolos |
| `audio_rejects_http_best_url` (best.url `http://…` ditolak) | GAGAL | lolos |
| `audio_accepts_https_best_url` | lolos | lolos |

Perintah (PATH mencakup `~/.cargo/bin`):

```sh
cd ~/workspace/musictoday-rebuild/core && cargo test
```

Hasil akhir **HIJAU penuh: 109 tes lolos, 0 gagal, 18 ignored**
(tes live, butuh jaringan — `live_api`, `live_filters`,
`local_fallback`, `bridge`, `bridge_cache`, `search_cache`).
Rincian per target: api_parsing 26, bridge 14, bridge_cache 2,
cache 6, edge_cases 18, fallback_flag 2, local_fallback 5,
operation_deadline 4, regression_r2 14, retry 4, search_cache 5,
security_url_validation 5, success_flag 4. Tidak ada regresi:
tes-tes mock-server HTTP loopback tetap hijau berkat `https_only`
kondisional (butir 1 di atas).

**Kotlin — 3 tes baru di
`app/src/test/java/com/musictoday/player/RustDownloadUrlProviderTest.kt`
(S-05): `proxyUrlHttp_ditolak_bukanFallbackDiamDiam`,
`downloadUrlHttp_ditolak`, `proxyUrlHttpsHurufBesar_diterima`.
BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini
(blocker yang sama seperti seluruh tes Kotlin). Jalankan setelah
blocker Gradle teratasi:**

```sh
./gradlew :app:testDebugUnitTest --tests "com.musictoday.player.RustDownloadUrlProviderTest"
```

### Sisa — butuh keputusan Malik / verifikasi lanjutan

1. **Verifikasi runtime redirect https→http di perangkat** (dugaan
   D-02 audit): `https_only` mengandalkan semantik reqwest 0.12.28
   yang terdokumentasi; belum ada tes redirect live di repo yang
   membuktikannya secara runtime. Uji dengan server yang mengarahkan
   `https://… → http://…` sebelum rilis pertama.
2. **Allowlist host** — lihat S-02 butir 2.
3. **`PlayerRepository` → ExoPlayer** (audit menyebut
   `PlayerRepository.kt:90` hanya mengecek blank): jalur audio Rust
   kini sudah tervalidasi di `parse_audio`, dan jalur unduhan di
   provider; validasi tambahan tepat sebelum `setMediaUrl` belum
   ditambahkan (di luar daftar file fix pass ini).

---

## File yang diubah (Fix Pass 3 item 5)

| File | Perubahan |
|---|---|
| `core/Cargo.toml` | Hanya komentar TLS (S-01) |
| `core/src/api.rs` | `.https_only(...)` kondisional di builder (S-05) |
| `core/src/local.rs` | `.https_only(...)` kondisional di builder (S-05) |
| `core/src/models.rs` | `require_https_url` + pemakaian di `parse_audio` / `parse_download` (S-05/S-02) |
| `core/tests/security_url_validation.rs` | Baru: 5 tes URL https (S-05) |
| `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt` | `requireHttps` sebelum URL dikembalikan (S-05) |
| `app/src/test/java/com/musictoday/player/RustDownloadUrlProviderTest.kt` | Baru: 3 tes S-05 (BELUM TERVERIFIKASI) |
| `docs/analysis/SECURITY-FIXES.md` | Baru: dokumen ini |

Tidak ada file lain yang disentuh. Tidak ada commit. Tidak ada
perubahan perilaku TLS (tanpa pinning, tanpa perubahan trust store),
tidak ada perubahan dependensi (`Cargo.toml`/`Cargo.lock` tidak
berubah kecuali komentar), tidak ada perubahan API/UniFFI.
