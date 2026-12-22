# Audit OkHttp / Okio — APK v3 (worker B6, gelombang 50 agent)

Tanggal: 2026-12-22. Repo lokal `~/workspace/musictoday-rebuild`,
branch `plan/rebuild-2026-12-20`, HEAD lokal `eb97e89`.
APK yang diukur: `~/workspace/musictoday-apk/v3/` (bukan APK hasil CI run #15).

## Ringkasan eksekutif

- **OkHttp 4.12.1 + Okio 3.6.0 di APK v3 = ±391 KB terkompresi**
  (±3,5% APK arm64, ±4,0% APK armv7). Batas bawah yang pasti (kode saja):
  ±156 KB; batas atas dengan atribusi metadata dex proporsional: ±391 KB.
- Seluruh OkHttp/Okio tinggal di `classes2.dex` (472 class, 4.318 method,
  362.412 B kode). R8 **tidak mengecilkan mereka sama sekali** di v3 —
  penyebabnya teridentifikasi: `app/proguard-rules.pro` §5.5 memakai
  `-keep class okhttp3.** { *; }` + `-keep class okio.** { *; }` yang
  menonaktifkan shrinking R8 untuk kedua package. Consumer rules resmi
  OkHttp (`META-INF/proguard/okhttp3.pro` di jar 4.12.1) TIDAK memakai
  blanket keep — hanya `-keepnames PublicSuffixDatabase` + `-dontwarn`.
- **Tidak ada `logging-interceptor`** di APK maupun di `build.gradle.kts` —
  tidak ada yang perlu dihapus di sini.
- **TEMUAN KRITIS (di luar dugaan awal): APK v3 TIDAK mengandung
  `coil3/network` sama sekali (0 class, 0 string ref).** Jadi di APK v3,
  OkHttp HANYA dipakai `DownloadWorker`. Lebih penting lagi:
  `io.coil-kt.coil3:coil-network-okhttp:3.0.4` (dependensi penambah
  network fetcher, commit `e819a4b`) **TIDAK PUNYA varian Android di
  Maven Central** — modul itu hanya punya varian `metadata` + `jvm`, dan
  `coil-network-okhttp-android:3.0.4` tidak ada (404; varian `-android`
  baru ada sejak 3.4.0). Build Android yang lolos resolusi KSP hampir
  pasti akan gagal di dependency resolution. Perbaikan ini menyentuh
  `build.gradle.kts` (file bersama) → **tidak dikomit di sini**, dilaporkan
  sebagai usulan di §5.
- Kemenangan aman yang bisa dikomit worker ini: **tidak ada perubahan
  perilaku produksi**. Satu-satunya trim aman (hapus 2 baris `-keep` §5.5)
  menyentuh file bersama → dilaporkan sebagai usulan dengan diff persis
  (§4), bukan dikomit. Yang dikomit di sini: dokumen audit ini +
  `scripts/dexstats.py` (alat ukur yang bisa dipakai ulang).

## 1. Cara ukur (reproduksi)

APK v3 (SHA-256):

| File | Ukuran | SHA-256 |
|---|---|---|
| `app-arm64-v8a-debug.apk` | 11.085.727 B | `c99e4e1eb6b9ef391e5b6c4e3cd4f8c4aec0999067040827f7a06654bc320c3a` |
| `app-armeabi-v7a-debug.apk` | 9.669.005 B | `09cb3d2da1bbe992bfcd79b7ee1c081ce0e19c6f6835c626d118a1962742467c` |

Metode — parser DEX murni Python (`scripts/dexstats.py`, tanpa
`dexdump`/apktool; keduanya tidak ada di VM ini):

1. `unzip` kedua `classes*.dex` dari APK.
2. Parser membaca `string_ids` / `type_ids` / `class_defs` / `class_data`,
   lalu untuk tiap method menjumlahkan byte kode nyata
   (`16 + insns_size*2` per `code_item`; `tries`/debug info diabaikan —
   kecil, <1%).
3. Agregasi per package: jumlah class, jumlah method, jumlah byte kode.
4. Atribusi ukuran terkompresi: dex total v3 = 15.255.144 B tak terkompresi
   → 6.562.603 B terkompresi (rasio 0,4302). Byte non-kode dex
   (10.126.212 B: string/type/proto/field/method ids, anotasi, dll.)
   diatribusikan proporsional terhadap pangsa method (5,41%).
   Hasilnya dilaporkan sebagai rentang: batas bawah = kode saja × rasio
   kompresi; batas atas = kode + metadata proporsional, × rasio kompresi.

Catatan kejujuran: angka "terkompresi" adalah **estimasi atribusi**,
bukan pengukuran kompresi per package (ZIP tidak mengompresi per package).
Kode byte adalah angka pasti; metadata adalah atribusi proporsional yang
wajar. Perintah reproduksi:

```sh
cd /tmp && rm -rf dexcheck && mkdir dexcheck && cd dexcheck
unzip -o -q ~/workspace/musictoday-apk/v3/app-arm64-v8a-debug.apk classes.dex classes2.dex
python3 ~/workspace/musictoday-rebuild/scripts/dexstats.py classes.dex classes2.dex
```

## 2. Angka terukur — APK v3 (arm64; dex identik di armv7)

Dex total v3: 12.426 class, 79.888 method, 5.128.932 B kode;
`classes.dex` 12.210.064 B → 5.300.677 B terkompresi,
`classes2.dex` 3.045.080 B → 1.261.926 B terkompresi.

| Package | Class | Method | Byte kode |
|---|---|---|---|
| `okhttp3` (API publik) | 107 | 1.222 | 77.920 |
| `okhttp3.internal.http2` | 49 | 415 | 37.070 |
| `okhttp3.internal.connection` | 24 | 192 | 19.938 |
| `okhttp3.internal.cache` | 18 | 133 | 13.370 |
| `okhttp3.internal.ws` (WebSocket) | 19 | 115 | 11.322 |
| `okhttp3.internal.platform` + `.android` | 47 | 262 | 14.872 |
| `okhttp3.internal.http` + `.http1` | 25 | 156 | 14.438 |
| `okhttp3.internal` (lainnya: concurrent, tls, cache2, publicsuffix, io, authenticator, proxy) | 37 | 275 | 23.762 |
| **Subtotal `okhttp3`** | **326** | **2.770** | **212.692** |
| `okio` | 120 | 1.200 | 94.248 |
| `okio.internal` | 26 | 348 | 55.472 |
| **Subtotal `okio`** | **146** | **1.548** | **149.720** |
| **TOTAL OkHttp + Okio** | **472** | **4.318** | **362.412** |

Pangsa: 7,07% byte kode dex; 5,41% method dex; 3,80% class dex.
Seluruh 472 class ada di `classes2.dex` (0 di `classes.dex`).

**Atribusi ukuran APK:**

| | B |
|---|---|
| Kode saja, tak terkompresi | 362.412 |
| Kode saja, terkompresi (×0,4302) — batas bawah | ±155.906 |
| Kode + metadata proporsional, tak terkompresi | ±909.741 |
| Kode + metadata proporsional, terkompresi (×0,4302) — batas atas | ±391.361 |
| Pangsa APK arm64 (11.085.727 B) | ±3,5% |
| Pangsa APK armv7 (9.669.005 B) | ±4,0% |

Konteks target: target Malik ≤5 MB per ABI. OkHttp+Okio (±0,39 MB)
bukan komponen terbesar — `.so` Rust (arm64 3.780.896 B) dan dex
keseluruhan (±6,56 MB terkompresi) jauh lebih besar. Menghapus OkHttp
total pun tidak cukup sendirian untuk mencapai ≤5 MB; ia hanya satu
dari beberapa tuas.

**Koreksi terhadap baseline brief:** brief menyebut "dex 13.255.134 B
terkompresi" — angka itu TIDAK cocok dengan APK v3 ini (dex terkompresi
terukur 6.562.603 B; tak terkompresi 15.255.144 B). Kemungkinan baseline
berasal dari APK/build lain. Semua angka di dokumen ini diukur ulang
dari file APK v3 di atas; pakai angka di sini, bukan baseline brief.

**Cross-check audit lama:** `docs/analysis/DEX-AUDIT-GILA.md` (APK lain,
pre-R8, 11 dex) mengukur OkHttp 320 class / 176.116 B kode dan Okio
114 class / 128.090 B kode (total 304.206 B). Di v3 (R8 aktif) angkanya
JUSTRU lebih besar (326 / 212.692 B dan 146 / 149.720 B) — bukti R8
tidak mengecilkan OkHttp/Okio sama sekali di v3, konsisten dengan
blanket `-keep` §5.5 di bawah.

## 3. Pemakaian di kode aplikasi

Pencarian `okhttp|okio` di `app/src/main` + `build.gradle.kts`:

1. **`app/src/main/java/com/musictoday/player/DownloadWorker.kt`** —
   SATU-SATUNYA pemakaian langsung di main. `DEFAULT_CLIENT`
   (`OkHttpClient.Builder().connectTimeout(30s).readTimeout(60s)`),
   `Request` + header `Range: bytes=<sudah-unduh>-` (baris 150),
   `execute()` sinkron (baris 152), `response.header("Content-Range")`
   (baris 173), `body.byteStream()` (baris 219). Fitur yang dipakai:
   resume unduhan, timeout, validasi 200-vs-206 + `Content-Range`.
   Tidak ada `Cache`, `CookieJar`, interceptor, `WebSocket`,
   `Authenticator`, atau `HttpLoggingInterceptor` yang dikonfigurasi.
2. **`DownloadWorkerTest.kt`** — pemakaian tes saja (interceptor fake);
   tidak masuk APK.
3. **Coil network fetcher — TIDAK ADA di APK v3.** `coil3/network`
   = 0 class, 0 string ref di kedua dex. `AsyncImage` dipakai di 9 call
   site (Home/Search/Library/Player/Artist/Album/Playlist), tapi tanpa
   fetcher jaringan semuanya gagal diam-diam di APK v3 — sesuai laporan
   "apk blm ada gambar juga". (Perbaikan `coil-network-okhttp:3.0.4`
   ada di source pasca-v3, commit `e819a4b` — lihat §5, bermasalah.)
4. **Rust core tidak memakai OkHttp** — `reqwest` sendiri (native).

Modul OkHttp yang ikut vs yang dipakai:

| Modul | Ikut? | Dipakai aplikasi? |
|---|---|---|
| Core HTTP/1.1 + connection pool + TLS | Ya | Ya (DownloadWorker) |
| HTTP/2 (`internal.http2`, 37.070 B kode) | Ya | Ya, implisit — OkHttp menegosiasikan h2 via ALPN untuk semua HTTPS |
| Cache + Cache2 (16.296 B kode) | Ya | **Tidak** — `Cache` tidak pernah dikonfigurasi |
| WebSocket (`internal.ws`, 11.322 B kode) | Ya | **Tidak** — `newWebSocket` tidak pernah dipanggil |
| PublicSuffix (2.038 B kode) | Ya | **Tidak** — hanya untuk cookie/`topPrivateDomain`, tidak dipakai |
| `logging-interceptor` | **Tidak ada** | — |
| `okhttp-urlconnection`, `okhttp-tls`, `okhttp-sse`, `okhttp-brotli`, `dnsoverhttps` | **Tidak ada** | — |

## 4. Trim aman — usulan (file bersama, TIDAK dikomit)

### Usulan B6-1 (satu-satunya trim aman): hapus blanket `-keep` OkHttp/Okio

File: `app/proguard-rules.pro` §5.5. Diff persis yang diusulkan:

```diff
 # ---------------------------------------------------------------------
 # 5.5  OkHttp / Okio (R13) — unduhan DownloadWorker.
 # ---------------------------------------------------------------------
 # Sebagian besar ditutup consumer rules OkHttp 4.12.1; sisanya:
--keep class okhttp3.** { *; }
--keep class okio.** { *; }
 -dontwarn okhttp3.internal.**
 -dontwarn okio.**
+# NOTE (audit B6, 2026-12-22): dua -keep di atas DIHAPUS — keduanya
+# blanket keep yang menonaktifkan shrinking R8 untuk seluruh OkHttp/
+# Okio (bukti: dex APK v3 memuat 472 class okhttp3+okio utuh, padahal
+# R8 aktif). Consumer rules resmi OkHttp 4.12.1
+# (META-INF/proguard/okhttp3.pro, diverifikasi dari Maven Central)
+# hanya memakai "-keepnames class
+# okhttp3.internal.publicsuffix.PublicSuffixDatabase" + -dontwarn,
+# tanpa blanket keep. Okio 3.6.0 (okio-jvm) tidak membawa consumer
+# rules dan tidak memakai refleksi. -dontwarn di atas dipertahankan.
```

Justifikasi keamanan:

- Aturan ini BUKAN pengaman refleksi aplikasi: tidak ada kode aplikasi
  yang mengakses OkHttp/Okio lewat refleksi/`Class.forName`.
- OkHttp mendesain consumer rules-nya untuk R8 shrinking (upstream
  memang mengharapkan R8 membuang modul tak terpakai).
- Satu-satunya `-keepnames` upstream (`PublicSuffixDatabase`) tetap
  berlaku lewat consumer rules AAR/JAR — tidak perlu ditulis ulang.

Ekspektasi hemat (estimasi, BUKAN janji — hanya CI yang bisa membuktikan):

- Kandidat yang secara teori bisa dibuang R8 setelah keep dihapus:
  WebSocket (11.322 B) + Cache/Cache2 (16.296 B) + PublicSuffix
  (2.038 B) = 29.656 B kode → **±13 KB terkompresi (kode saja) s.d.
  ±38 KB (dengan atribusi metadata)**.
- HTTP/2 (37.070 B kode, ±16 KB terkompresi) **sengaja TIDAK dihitung**:
  menghapusnya mengubah perilaku (semua HTTPS turun ke HTTP/1.1).
- Total ekspektasi realistis: **±13–38 KB terkompresi** — kecil, tapi
  nol risiko perilaku bila CI hijau + smoke test unduhan lolos.
- Verifikasi wajib pasca-perubahan (CI): build hijau, `usage.txt`
  tidak membuang `com.musictoday.**`, smoke test unduhan (resume +
  200-vs-206) di perangkat.

### Yang sengaja TIDAK diusulkan sebagai trim aman

- **Hapus `logging-interceptor`**: tidak ada di dependensi — nothing to do.
- **Turun ke OkHttp 3.12.x (Java, lebih kecil)**: DITOLAK — versi 2020,
  tanpa patch keamanan (termasuk patch sertifikat eMudhra yang jadi
  alasan naik ke 4.12.1), dan API `ResponseBody`/`byteStream` berubah.
- **`-assumenosideeffects` / `-whyareyoukeeping` tambahan**: bukan trim,
  hanya diagnostik; tidak mengubah ukuran.

## 5. TEMUAN KRITIS — `coil-network-okhttp:3.0.4` tidak punya varian Android

Fakta (diverifikasi langsung ke Maven Central, 2026-12-22):

- `io.coil-kt.coil3:coil-network-okhttp:3.0.4` — file `.module`
  (Gradle metadata) hanya berisi varian `metadataApiElements`,
  `metadataSourcesElements`, `jvmApiElements-published`,
  `jvmRuntimeElements-published`, `jvmSourcesElements-published`.
  **Tidak ada varian Android** (`releaseApiElements` / `androidJvm`),
  tidak ada `available-at` ke modul `-android`.
- `io.coil-kt.coil3:coil-network-okhttp-android:3.0.4` → **HTTP 404**.
  Versi paling awal modul `-android` adalah **3.4.0** (daftar versi:
  3.4.0, 3.5.0, 3.5.0-beta01, 3.6.0–3.7.0).
- Pola yang sama di 3.1.0 / 3.2.0 / 3.3.0 — semuanya tanpa varian Android.
- Kontras: `coil-compose:3.0.4` dan `coil-core:3.0.4` PUNYA varian
  `releaseApiElements` yang `available-at`
  `coil-compose-android:3.0.4` / `coil-core-android:3.0.4` (AAR 200).
  Jadi ini spesifik ke modul `coil-network-okhttp` 3.0.x, bukan pola
  umum Coil 3.0.4.

Dampak: deklarasi `implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")`
di `app/build.gradle.kts:137` (commit `e819a4b`, perbaikan "tidak ada
gambar") **hampir pasti gagal di dependency resolution Gradle**
("No matching variant") begitu CI melewati tahap resolusi plugin KSP.
Perbaikan ini BELUM PERNAH terbukti bisa build — CI run 50949295999
gagal di resolusi plugin KSP sebelum mencapai dependency resolution,
dan APK v3 (yang tidak mengandung fetcher ini) mendahului commit itu.

Usulan perbaikan (pilih satu; keputusan di koordinator — menyentuh
`build.gradle.kts`, file bersama, jadi TIDAK dikomit di sini):

- **Opsi A (paling kecil):** naikkan Coil ke 3.4.0+ dan pakai
  `coil-network-okhttp-android:3.4.0` (AAR terverifikasi ada). Perlu
  cek kompatibilitas `coil-compose`/`coil-core` ikut naik (BOM tidak
  dipakai Coil di sini — versi ditulis per artefak).
- **Opsi B (tanpa dependensi baru):** tulis `Fetcher.Factory` kustom
  ±30 baris memakai `OkHttpClient` yang SUDAH ada untuk DownloadWorker
  (tanpa `coil-network-okhttp` sama sekali). Biaya dex marginal ±nol —
  OkHttp sudah termasuk. Perlu `ImageLoader` kustom atau registrasi
  `Fetcher.Factory` lewat `SingletonImageLoader.setSafe`.
- **Opsi C:** `coil-network-ktor` — belum diverifikasi varian Android-nya;
  jangan dipilih tanpa cek `.module` seperti di atas.

Catatan ukuran: fetcher Coil sendiri kecil (modul `coil-network-okhttp`
JVM jar hanya berisi ±6–10 class fetcher; AAR `-android` 3.4.0 belum
diukur). Begitu OkHttp sudah ada untuk DownloadWorker, biaya marginal
fetcher ≈ **±5–15 KB terkompresi** — bukan beban ukuran. Masalahnya
bukan ukuran, melainkan **resolusi dependensi yang gagal**.

## 6. Opsi besar (bukan kemenangan aman — butuh keputusan Malik/koordinator)

**Ganti OkHttp → `HttpURLConnection` di `DownloadWorker` (+ hapus
`coil-network-okhttp` bila Opsi B §5 dipakai).**

- Potensi hemat: seluruh ±391 KB terkompresi (§2) — tuas tunggal
  terbesar kedua setelah `.so` di paket ini.
- Mengapa BUKAN kemenangan aman: `DownloadWorker` memakai perilaku
  OkHttp yang harus ditulis ulang dan diuji ulang — resume `Range` +
  validasi `Content-Range` (baris 150–182), penanganan 200-vs-206,
  timeout connect/read, redirect + TLS (termasuk HTTP/2 → HTTP/1.1),
  dan streaming `byteStream` 1 MB-chunk. `DownloadWorkerTest` (13+ tes
  berbasis interceptor OkHttp fake) harus ditulis ulang seluruhnya.
  `DEPS-AUDIT.md` §4.1 sudah menolak opsi ini untuk pass saat itu
  dengan alasan yang sama; alasan itu masih berlaku.
- Keputusan: pasca-v1.0.0 saja, bila target ≤5 MB tetap menuntutnya,
  dengan uji ulang unduhan penuh di perangkat. Bukan tugas gelombang ini.

## 7. Yang masih butuh CI / masih terbuka

1. **CI run #15 (berjalan)** — jangan disentuh. Bila run itu memakai
   HEAD dengan `coil-network-okhttp:3.0.4`, prediksi audit ini: gagal
   di dependency resolution (lihat §5). Itu akan menjadi bukti CI-nya.
2. **Usulan B6-1 (§4)** — butuh build CI hijau + `usage.txt` + smoke
   test unduhan (resume, 200-vs-206) di perangkat sebelum dianggap
   selesai. Gradle rusak di VM ini, jadi tidak ada pembuktian lokal.
3. **Perbaikan §5 (Opsi A/B/C)** — butuh keputusan koordinator + build
   CI hijau + bukti gambar tampil di APK (APK v3 ini gambarnya masih
   gagal — 0 class `coil3/network`).
4. **Target ≤5 MB** — OkHttp+Okio (±0,39 MB) bukan penentu. Keputusan
   besar (§6) dan tuas lain (dex lain, `.so`, resource) tetap terbuka;
   verdict tim optimasi ("dex saja 13,25 MB terkompresi") tidak bisa
   dikonfirmasi dari APK v3 ini (dex terukur 6,56 MB terkompresi) —
   koordinator perlu meluruskan angka baseline antar-worker.
5. **Tidak ada perubahan perilaku produksi yang dikomit worker ini.**
   `cargo test` tidak relevan (tidak ada file Rust yang disentuh).

## Lampiran — artefak upstream yang diverifikasi

- `com.squareup.okhttp3:okhttp:4.12.1` jar = 791.976 B;
  `META-INF/proguard/okhttp3.pro` berisi hanya `-dontwarn
  javax.annotation.**`, `-keepnames ...PublicSuffixDatabase`,
  `-dontwarn animal_sniffer/conscrypt/bouncycastle/openjsse`.
- `com.squareup.okio:okio-jvm:3.6.0` jar = 359.580 B, 107 class, tanpa
  file proguard/consumer rules. (Catatan: artefak `okio:3.6.0` yang
  polos hanya stub metadata multiplatform 33 KB — bytecode JVM ada di
  `okio-jvm`. Angka 775.526 B di `DEPS-AUDIT.md` §3 cocok dengan isi
  tak terkompresi jar okio-jvm: terukur 776.778 B di sini — jadi angka
  itu ukuran uncompressed, bukan ukuran jar.)
- `coil-network-okhttp:3.0.4` jar = 796 B (stub metadata, 0 class);
  `.module` 4.492 B, 5 varian, 0 `android`.
