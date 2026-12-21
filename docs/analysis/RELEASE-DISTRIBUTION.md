# Rencana Distribusi Sideload — MusicToday Rebuild

- **Tanggal dokumen:** 21 Desember 2026
- **Penulis:** Worker R6 (Rilis — rencana distribusi sideload)
- **Repo / branch / HEAD:** `~/workspace/musictoday-rebuild`, `plan/rebuild-2026-12-20`, `4126baf`
- **Status dokumen:** RENCANA — **BELUM BISA DIEKSEKUSI.** Belum ada APK yang pernah
  di-build di repo ini (Gradle BLOKIR TOTAL; jangan jalankan Gradle/gradlew dalam
  bentuk apa pun). Semua langkah di bawah ini berlaku **setelah** build rilis
  pertama yang bertanda tangan berhasil dibuat.
- **Dokumen pendamping (baca bersama, jangan duplikasi):**
  - `docs/RELEASE.md` (Task 7) — versioning, checklist rilis v1.0.0, keystore
    K1–K6, release notes draf, rencana fallback bila API berubah.
  - `docs/PERF-BUDGET.md` — angka ukuran komponen terukur (`.so`, strip).
  - `docs/analysis/SECURITY-AUDIT.md` — temuan S-04 (build release tanpa
    `signingConfig`).
  - `docs/analysis/RATING-ANALYSIS.md` — kanal update & feedback sebagai
    pembeda vs APK asli.
- **Aturan yang berlaku untuk dokumen ini:** baca-saja — tidak mengubah kode,
  tidak membuat keystore, tidak menulis secret/password/keystore, tidak commit.

## 0. Fakta dasar yang mengikat rencana ini

Semua angka di bawah dibaca dari repo pada HEAD `4126baf` (2026-12-21), bukan
perkiraan.

| Fakta | Nilai | Sumber |
|---|---|---|
| `applicationId` | `com.musictoday` (sama dengan APK asli) | `app/build.gradle.kts:12` |
| `versionName` / `versionCode` saat ini | `1.0.0` / `1` | `app/build.gradle.kts:15-16` |
| `minSdk` / `targetSdk` / `compileSdk` | 24 / 35 / 35 | `app/build.gradle.kts:13-14` |
| `minSdk` 24 = Android 7.0 (Nougat) ke atas | — | `docs/PLAN.md` |
| `.so` arm64-v8a (mentah) | 5.760.176 B | `core/jniLibs/arm64-v8a/libmusictoday_core.so` |
| `.so` armeabi-v7a (mentah) | 3.995.888 B | `core/jniLibs/armeabi-v7a/libmusictoday_core.so` |
| `.so` kedua ABI setelah strip | 6.181.028 B (5,89 MiB) | `docs/PERF-BUDGET.md` §2–3 |
| `.so` arm64-only setelah strip | 3.772.112 B (3,60 MiB) | `docs/PERF-BUDGET.md` §3 |
| `.so` armeabi-v7a-only setelah strip | 2.408.916 B (2,30 MiB) | `docs/PERF-BUDGET.md` §3 |
| Target ukuran APK | ≤ 5 MB (APK asli 4,0 MB) | `docs/PERF-BUDGET.md` |
| Signing rilis | **TIDAK ADA** — blok `release` tanpa `signingConfig` | `app/build.gradle.kts:21-33`, S-04 |
| Keystore rilis | **BELUM ADA** — keputusan K1–K6 menunggu Malik | `docs/RELEASE.md` §3 |
| APK yang pernah di-build | **TIDAK ADA** (`find *.apk` kosong) | `docs/PERF-BUDGET.md` §2.4 |
| Tes Kotlin | 304+ `@Test` ditulis, 0 dieksekusi | konteks tim |
| Biaya target | Rp0 — tanpa layanan berbayar; sideload, **bukan Play Store** | konteks tim |

**Konsekuensi langsung dari fakta di atas:**

1. **APK universal dua ABI tidak mungkin ≤ 5 MB.** `.so` saja setelah strip
   sudah 5,89 MiB, sebelum dex/res/manifest. Ini fakta ukur, bukan opini —
   lihat §5 untuk implikasi distribusinya.
2. **Rilis pertama adalah instalasi baru, bukan update.** `applicationId`
   sama dengan APK asli tidak cukup: Android mensyaratkan kunci penanda
   tangan yang sama, dan kunci self-signed developer asli tidak kita
   miliki (`docs/RELEASE.md` §3.4). Pengguna APK asli harus uninstall dulu;
   favorit, riwayat, dan unduhan lokal ikut terhapus.
3. **Tanpa keystore rilis, tidak ada distribusi.** APK yang ditandatangani
   debug keystore (S-04) tidak boleh disebar: siapa pun yang memegang debug
   keystore default bisa membuat "update" palsu, dan APK itu tidak bisa
   di-update dengan kunci rilis yang benar nanti.

---

## 1. Di mana APK di-host — opsi gratis Rp0 beserta risikonya

Prinsip: **satu kanal utama yang resmi + satu cermin (mirror).** Pengguna
hanya boleh mengunduh dari kanal resmi; APK yang beredar di situs APK pihak
ketiga adalah di luar kendali dan harus diperingatkan di release notes.

### 1.1 Perbandingan opsi

| # | Opsi | Biaya | Kelebihan | Risiko / kekurangan | Peran |
|---|---|---|---|---|---|
| A | **GitHub Releases** (repo publik/privat) | Rp0 | Gratis; satu rilis = satu halaman berisi APK + checksum + release notes; tautan unduhan langsung stabil (`github.com/.../releases/download/...`); riwayat rilis lama tetap tersedia untuk rollback; bisa diakses tanpa akun; API publik untuk pengecekan update (lihat §7) | Perlu akun GitHub + repo (repo rebuild sudah ada — pastikan repo rilisnya yang mana, dan siapa pemilik akunnya); GitHub bisa memblokir repo bila ada laporan pelanggaran (klien YouTube tidak resmi — lihat §8); batas ukuran file per rilis 2 GB tidak jadi masalah untuk APK ≤5 MB; pengguna awam tidak terbiasa dengan tampilan GitHub (perlu halaman petunjuk) | **REKOMENDASI UTAMA** |
| B | **GitLab Releases** | Rp0 | Sama seperti GitHub; alternatif bila GitHub bermasalah | Basis pengguna lebih kecil; pengguna lebih asing lagi; risiko takedown yang sama | Cadangan bila A tidak bisa dipakai |
| C | **Halaman statis + file APK** (GitHub Pages / Cloudflare Pages / Netlify, paket gratis) | Rp0 | Tampilan bisa dibuat ramah pengguna awam (tombol unduh besar, panduan instalasi, checksum); domain sendiri opsional (domain berbayar — di luar Rp0, jangan pakai kecuali Malik menyetujui biaya) | Tetap butuh tempat menyimpan file APK (biasanya tetap GitHub Releases di belakangnya); perlu perawatan halaman; risiko takedown di host statis bila ada laporan | **Pelengkap A**: landing page unduhan yang menaut ke GitHub Releases, bukan host file terpisah |
| D | **Google Drive** (akun gratis 15 GB) | Rp0 | Familiar bagi pengguna Indonesia; mudah dibagikan lewat tautan | Tautan Drive sering memunculkan halaman pratinjau/virus-scan yang membingungkan pengguna HP kentang; kuota unduhan harian bisa dibatasi Google bila file ramai diunduh ("quota exceeded"); tautan bisa berubah bila file dipindah; tidak ada versioning rilis yang rapi; akun pribadi Malik tidak boleh dipakai untuk distribusi publik | **TIDAK DIREKOMENDASIKAN** sebagai kanal utama; hanya darurat bila A dan B mati |
| E | **Telegram channel / grup** | Rp0 | Distribusi sangat cepat ke pengguna Indonesia; mudah mengumumkan update; file ≤2 GB | Bukan arsip rilis yang rapi (file lama tenggelam); pengguna baru sulit menemukan versi terbaru yang benar; risiko file diteruskan ulang tanpa checksum; butuh admin yang aktif memoderasi | **Kanal pengumuman + cermin darurat**, bukan kanal utama |
| F | **VPS sendiri / hosting file langsung** | Rp0 (memakai VPS yang sudah ada) | Kendali penuh atas tautan dan file | VPS adalah mesin build, bukan CDN: bandwidth dan uptime tidak dijamin; IP bisa berubah; risiko keamanan bila server file dibuka ke publik; perawatan tambahan; bila VPS mati, distribusi ikut mati | **TIDAK DIREKOMENDASIKAN** |
| G | **F-Droid** | Rp0 | Repositori FOSS tepercaya; update otomatis via klien F-Droid; verifikasi build dari source | Proses inklusi lama dan ketat (metadata, build reproducible, review); klien YouTube Music tidak resmi kemungkinan besar ditolak / memakan waktu berbulan-bulan; tetap butuh keystore sendiri (F-Droid bisa build dengan kuncinya sendiri — itu justru memecah identitas signing, lihat §2.4) | **Bukan untuk v1.0.0.** Ditinjau ulang hanya bila Malik memintanya |
| H | **Situs agregator APK** (APKPure, APKMirror, dsb.) | Rp0 | Jangkauan besar | **DILARANG sebagai kanal resmi.** Kita tidak mengunggah ke sana; bila APK muncul di sana, itu unggahan pihak ketiga yang tidak bisa diverifikasi. Pengguna harus diperingatkan untuk tidak mengunduh dari sana | Bukan kanal — hanya risiko yang harus diumumkan |

### 1.2 Keputusan hosting (usulan, butuh persetujuan Malik)

1. **Kanal utama: GitHub Releases** pada repo yang ditunjuk Malik
   (nama repo + pemilik akun dicatat di `docs/RELEASE.md` §3.5 saat
   diputuskan — jangan asal memakai repo kerja `musictoday-rebuild` bila
   repo itu privat/internal).
2. **Cermin pengumuman: Telegram channel** (nama channel dicatat di tempat
   yang sama) — hanya mengumumkan + menaut ke GitHub Releases, bukan
   meng-host file utama.
3. **Landing page (opsional, setelah v1.0.0 stabil):** satu halaman statis
   (GitHub Pages) berisi tombol unduh, panduan instalasi (§3), checksum,
   dan riwayat versi — menaut ke file di GitHub Releases, tidak menyimpan
   APK sendiri.
4. **Yang TIDAK dilakukan:** mengunggah APK ke situs agregator (H),
   memakai Google Drive pribadi (D) sebagai kanal utama, atau memakai
   VPS build sebagai host file (F).

### 1.3 Aturan hosting yang tidak bisa dinegosiasikan

1. **Satu rilis = satu GitHub Release** dengan tag yang sama dengan
   `versionName` (lihat §6). Jangan menimpa (overwrite) file APK pada
   rilis yang sudah dipublikasikan — bila file salah, buat rilis baru
   (lihat §7 rollback).
2. **Setiap rilis melampirkan file checksum** (lihat §2.2) — tanpa
   checksum, rilis dianggap tidak lengkap.
3. **Tautan unduhan resmi hanya ada di dua tempat:** halaman GitHub
   Release dan landing page resmi. Tautan di tempat lain (grup chat,
   komentar, situs agregator) bukan tautan resmi.
4. **Jangan pernah membagikan APK lewat chat pribadi / file mentah tanpa
   checksum.** APK uji internal (debug) tidak boleh disebar ke pengguna
   — APK uji memakai `versionCode` sendiri dan kunci debug (lihat §6.3).

---

## 2. Bagaimana pengguna memverifikasi keaslian APK

Sideload berarti **tidak ada Play Store yang menjamin keaslian**. Maka
verifikasi harus dibuat eksplisit, berlapis, dan jujur soal keterbatasannya.

### 2.1 Lapisan verifikasi (tiga lapis, semuanya wajib di rilis pertama)

| Lapis | Apa yang diverifikasi | Alat | Siapa yang bisa melakukannya |
|---|---|---|---|
| 1 — **Checksum SHA-256** | File APK yang diunduh sama persis (bit demi bit) dengan file yang dirilis | File `SHA256SUMS.txt` di halaman rilis + aplikasi pemeriksa hash di HP, atau `sha256sum` di PC | Semua pengguna (dengan panduan, lihat §2.2) |
| 2 — **Tanda tangan APK (v2/v3 scheme)** | APK ditandatangani dengan kunci rilis yang benar, bukan kunci debug dan bukan kunci orang lain | `apksigner verify --print-certs` (koordinator, sebelum publikasi); Android sendiri menolak update bila kunci berbeda | Koordinator (pra-publikasi) + Android otomatis saat update |
| 3 — **Fingerprint sertifikat rilis** | Sertifikat penanda tangan cocok dengan fingerprint yang dipublikasikan resmi | `apksigner verify --print-certs` → bandingkan SHA-256 dengan yang tercantum di halaman rilis dan di `docs/RELEASE.md` §3.3 | Koordinator + pengguna mahir; pengguna awam mengandalkan lapis 1 + kanal resmi |

### 2.2 Checksum SHA-256 — prosedur rilis

1. Setelah APK rilis ditandatangani, koordinator menghitung checksum di
   mesin build:
   ```sh
   sha256sum musictoday-1.0.0-1-arm64-v8a.apk > SHA256SUMS.txt
   sha256sum musictoday-1.0.0-1-armeabi-v7a.apk >> SHA256SUMS.txt
   ```
   (Nama file menyesuaikan skema §6; satu baris per file APK.)
2. File `SHA256SUMS.txt` **diunggah sebagai aset rilis yang sama**
   (bukan ditempel di badan release notes saja — badan bisa disunting,
   aset lebih sulit tertukar), dan isinya juga ditempel di badan release
   notes agar terlihat tanpa mengunduh.
3. Halaman rilis menampilkan instruksi singkat verifikasi untuk pengguna
   (lihat §2.3). Checksum yang tidak cocok = **jangan pasang, hapus
   file, unduh ulang dari kanal resmi, laporkan**.
4. Koordinator menyimpan salinan `SHA256SUMS.txt` + APK rilis di arsip
   internal (bukan di repo publik bila mengandung hal sensitif — APK
   rilis itu sendiri boleh diarsip; keystore TIDAK PERNAH masuk arsip
   mana pun kecuali milik Malik, lihat `docs/RELEASE.md` §3.2).

### 2.3 Cara pengguna memverifikasi (panduan yang ditulis di halaman rilis)

Jujur soal keterbatasan: **Android tidak menyediakan pemeriksa checksum
bawaan.** Panduan untuk pengguna harus menawarkan dua jalur:

- **Jalur HP (untuk semua pengguna):** pasang aplikasi pemeriksa hash
  gratis dari Play Store (mis. aplikasi "Hash Checker" — sebutkan satu
  nama konkret di halaman rilis saat diputuskan, jangan menulis "aplikasi
  apa saja" tanpa nama), pilih file APK yang diunduh, bandingkan hash
  SHA-256 yang tampil dengan yang tercantum di halaman rilis. Harus sama
  persis, huruf demi huruf.
- **Jalur PC (untuk pengguna mahir):** `sha256sum <file.apk>` (Linux/macOS)
  atau `Get-FileHash <file.apk> -Algorithm SHA256` (Windows PowerShell),
  bandingkan dengan `SHA256SUMS.txt`.
- **Jalur minimal (bila pengguna tidak mau memeriksa hash):** pastikan
  (a) unduhan berasal dari halaman GitHub Releases resmi (periksa nama
  pemilik repo dan nama rilis), (b) ukuran file sama dengan yang tercantum
  di halaman rilis, (c) Android tidak menampilkan peringatan "aplikasi
  tidak dikenal / rusak" yang aneh. Ini **bukan verifikasi** — tulis
  jujur di halaman rilis bahwa jalur ini tidak menjamin keaslian.

### 2.4 Penandatanganan — aturan keras (ringkasan `docs/RELEASE.md` §3 + S-04)

1. **Satu keystore rilis, satu kunci, selamanya.** Semua rilis
   (v1.0.0, v1.0.1, …) memakai keystore yang sama. Kehilangan keystore =
   semua pengguna harus uninstall + instal ulang di update berikutnya.
   Keputusan K1–K6 (di mana disimpan, siapa memegang password, cadangan)
   **wajib diputuskan Malik sebelum build rilis pertama** — distribusi
   tidak bisa dimulai tanpanya.
2. **APK rilis TIDAK BOLEH ditandatangani debug keystore.** Saat ini blok
   `release` di `app/build.gradle.kts` tidak punya `signingConfig`
   (S-04), sehingga build release default memakai debug keystore yang
   passwordnya diketahui publik. Sebelum rilis pertama, koordinator
   memastikan `signingConfig` rilis terpasang lewat properti lokal /
   variabel lingkungan di mesin build — **bukan** lewat file yang
   di-commit, dan **bukan** lewat dokumen ini.
3. **Verifikasi pra-publikasi (wajib, di checklist §9):**
   ```sh
   apksigner verify --print-certs --verbose musictoday-1.0.0-1-arm64-v8a.apk
   ```
   Harus menunjukkan: `Verified using v2 scheme: true` (dan v3 bila
   dipakai), signer adalah sertifikat rilis (bukan `CN=Android Debug`),
   dan fingerprint SHA-256 cocok dengan yang dicatat di
   `docs/RELEASE.md` §3.3.
4. **Fingerprint SHA-256 sertifikat rilis dipublikasikan** di halaman
   GitHub Release pertama dan di `docs/RELEASE.md` §3.3, dan **tidak
   pernah berubah**. Bila fingerprint berubah, itu berarti kunci berganti
   — pengguna harus diberi tahu secara eksplisit bahwa itu instalasi baru
   (uninstall dulu), bukan update.
5. **Keystore, password, dan alias TIDAK PERNAH ditulis** di repo, chat,
   log, screenshot, halaman rilis, atau dokumen ini. Bila pernah
   tertulis, password dianggap bocor dan keystore harus diganti sebelum
   rilis.
6. **Jangan memakai kunci F-Droid atau kunci pihak ketiga lain** bila
   suatu hari masuk F-Droid (opsi G): APK dari kunci berbeda tidak bisa
   saling meng-update. Satu identitas signing untuk seluruh distribusi
   sideload.

---

## 3. Alur instalasi di HP kentang

Target pengguna: HP RAM 2–3 GB, Android 7.0+ (`minSdk` 24), kuota dan
storage terbatas. Panduan instalasi harus ditulis dengan bahasa yang
dipahami pengguna awam, dan diuji di perangkat nyata sebelum rilis
(checklist §9).

### 3.1 Persyaratan perangkat (tulis di halaman rilis)

- Android 7.0 (Nougat) atau lebih baru. HP Android 6 ke bawah **tidak
  bisa memasang** — tulis ini eksplisit, jangan biarkan pengguna
  mengunduh sia-sia.
- Ruang kosong minimal **50 MB** (APK ≤5 MB + ruang instalasi + cache
  awal; angka pasti diisi setelah APK pertama diukur).
- Koneksi internet untuk mengunduh APK (±5 MB — sekitar 1–2 menit di 4G
  lambat; sebutkan ukuran file persis di halaman rilis agar pengguna
  bisa memperkirakan kuota).

### 3.2 Langkah instalasi (Android 8.0+ — mayoritas HP kentang saat ini)

Android 8.0 ke atas tidak lagi memakai satu saklar global "Sumber tidak
dikenal". Izin diberikan **per aplikasi** (per browser/file manager yang
mengunduh APK):

1. Unduh APK dari halaman GitHub Releases resmi (pilih file yang sesuai
   HP — lihat §5).
2. Ketuk file APK yang selesai diunduh (dari notifikasi unduhan atau
   aplikasi File Manager).
3. Bila muncul "Untuk keamanan, ponsel Anda tidak diizinkan memasang
   aplikasi tidak dikenal dari sumber ini", ketuk **Setelan** → aktifkan
   **"Izinkan dari sumber ini"** untuk aplikasi tersebut (Chrome /
   browser yang dipakai mengunduh) → kembali → ketuk **Pasang**.
4. Bila muncul peringatan **Play Protect** ("Aplikasi ini belum diverifikasi
   / mungkin berbahaya"), itu **wajar untuk semua APK sideload** — bukan
   bukti APK berbahaya. Jelaskan di halaman rilis: Play Protect
   menampilkan peringatan ini untuk setiap APK di luar Play Store.
   Pengguna tetap harus memeriksa checksum (§2.3) sebelum memutuskan
   memasang; jangan menulis "abaikan saja peringatan" tanpa konteks
   verifikasi.
5. Setelah terpasang, buka aplikasi. **Jangan aktifkan izin "instal
   aplikasi tidak dikenal" untuk aplikasi lain** — cukup untuk browser
   yang dipakai mengunduh, dan matikan lagi bila tidak diperlukan.
6. **Pengguna APK asli wajib uninstall dulu** (lihat §0 poin 2) —
   instalasi menimpa akan gagal dengan pesan "aplikasi tidak terpasang /
   konflik tanda tangan". Tulis ini di bagian atas panduan, bukan di
   catatan kaki, beserta peringatan bahwa favorit/riwayat/unduhan lama
   ikut terhapus.

### 3.3 Android 7.0–7.1 (minSdk 24 — masih didukung, alur berbeda)

- Di Android 7.x, izinnya adalah saklar global: **Setelan → Keamanan →
  "Sumber tidak dikenal"** → aktifkan → pasang APK → **matikan lagi
  saklarnya** setelah selesai. Tulis langkah ini terpisah di panduan
  (jangan campur dengan langkah Android 8+ agar pengguna tidak bingung).
- Catatan: HP Android 7 dengan RAM 2 GB adalah perangkat paling lemah
  yang didukung — uji instalasi + cold start di perangkat semacam ini
  adalah bagian checklist §9, bukan opsional.

### 3.4 Yang harus diuji sebelum rilis (di perangkat nyata)

- Instalasi bersih di HP Android 7.x (saklar global) dan HP Android 8+
  (izin per-aplikasi), masing-masing dari Chrome dan dari File Manager.
- Instalasi menimpa (update) dari v1.0.0 rebuild ke v1.0.1 rebuild
  (kunci sama → harus berhasil tanpa uninstall).
- Instalasi menimpa APK asli → **harus gagal** dengan pesan yang jelas
  (bukti bahwa kunci berbeda; bila tiba-tiba berhasil, itu temuan
  keamanan — hentikan rilis).
- Aplikasi terbuka dan alur utama jalan setelah instalasi (cari → putar
  → lirik → favorit → unduh), sesuai `docs/RELEASE.md` §2 item 7.

---

## 4. Strategi bila ada dua ABI — arm64-only vs split (TIDAK DIPUTUSKAN)

**Keputusan ini TIDAK diambil di dokumen ini.** Yang diputuskan adalah
Malik (keputusan terbuka N6 di LEDGER.md). Bagian ini menyajikan implikasi
distribusi dari tiap opsi agar keputusan itu bisa diambil dengan data.

### 4.1 Fakta ukuran (terukur, `docs/PERF-BUDGET.md` §3)

| Skenario | `.so` setelah strip | Sisa untuk dex+res+manifest+overhead (dari anggaran 5 MB) | Verdict ukuran |
|---|---|---|---|
| Universal (kedua ABI) | 6.181.028 B (5,89 MiB) | −938.148 B (minus) | **GAGAL** — `.so` saja sudah lewat anggaran |
| arm64-v8a saja | 3.772.112 B (3,60 MiB) | +1.470.768 B (1,40 MiB) | **SATU-SATUNYA jalur yang mungkin** — lolos hanya bila dex+lainnya ≤ 1,40 MiB (dex BELUM TERVERIFIKASI, tidak ada APK) |
| armeabi-v7a saja | 2.408.916 B (2,30 MiB) | +2.833.964 B (2,70 MiB) | Mungkin dari sisi ukuran, tapi mengorbankan semua HP 64-bit modern — **bukan rekomendasi** |

Catatan: `.so` saat ini belum di-strip (`file` melaporkan `not stripped`,
`docs/PERF-BUDGET.md` §2). Angka strip di atas adalah hasil uji strip pada
salinan di `/tmp` dengan `llvm-strip` NDK 27.2 — strip harus menjadi bagian
dari pipeline build rilis, bukan langkah manual sekali jalan.

### 4.2 Implikasi distribusi per opsi

| Aspek | Opsi 1: arm64-only (satu APK) | Opsi 2: split per ABI (dua APK) | Opsi 3: universal + pengecualian ukuran |
|---|---|---|---|
| **Jumlah file per rilis** | 1 APK | 2 APK (+ 2 baris checksum) | 1 APK |
| **Ukuran unduhan** | Paling kecil untuk pengguna arm64; sesuai target ≤5 MB bila dex muat | Tiap APK kecil (arm64 ~sama dengan opsi 1; armv7 lebih kecil lagi) | Paling besar (>5 MB); melanggar target |
| **Perangkat yang didukung** | Hanya HP 64-bit (arm64-v8a). HP 32-bit lama (armeabi-v7a — umumnya HP Android lama RAM 2 GB, justru sebagian target "HP kentang") **tidak bisa memasang sama sekali** | Semua perangkat: arm64 + armv7 | Semua perangkat |
| **Risiko pengguna salah unduh** | Tidak ada — satu file | **Risiko utama opsi ini.** Pengguna awam tidak tahu ABI HP-nya. Salah unduh = "aplikasi tidak terpasang" tanpa penjelasan. Butuh panduan "cara cek ABI HP" + pelabelan file yang sangat jelas (lihat §4.3) | Tidak ada |
| **Update menimpa** | Aman (satu APK, satu kunci) | **Berisiko bila pengguna berpindah file.** APK arm64 tidak bisa meng-update instalasi armv7 dan sebaliknya (ABI berbeda → instalasi gagal). Pengguna yang salah pilih di rilis berikutnya harus uninstall dulu | Aman |
| **Kerumitan rilis** | Paling sederhana: satu checksum, satu tautan, satu pengujian instalasi | Ganda: dua build, dua checksum, dua pengujian instalasi, halaman rilis harus menjelaskan pilihan | Sederhana, tapi target ukuran resmi dilanggar |
| **Klaim "≤5 MB"** | Bisa dipertahankan (bila dex muat) | Bisa dipertahankan per APK | **Gugur** — butuh pengecualian tercatat yang disetujui Malik (`docs/RELEASE.md` §2 item 4) |
| **Dampak ke target "BEAT APK asli"** | APK asli 4,0 MB universal; arm64-only lebih kecil dari itu tetapi mengorbankan perangkat 32-bit | Ukuran per APK mengalahkan APK asli di kedua ABI; jangkauan perangkat dipertahankan | Kalah dari APK asli di ukuran |

### 4.3 Bila opsi split yang dipilih — aturan distribusi

1. **Penamaan file harus menjelaskan sendiri** (lihat §6.2): 
   `musictoday-1.0.0-1-arm64-v8a.apk` dan
   `musictoday-1.0.0-1-armeabi-v7a.apk` — jangan memakai nama seperti
   `app-release.apk` / `musictoday-v1.apk` yang tidak menyebut ABI.
2. **Halaman rilis memuat panduan "APK mana untuk HP saya?"** dalam 3
   baris: (a) HP keluaran ~2019 ke atas, RAM 3 GB+ → hampir pasti arm64,
   unduh file `arm64-v8a`; (b) HP lama 32-bit → `armeabi-v7a`; (c) bila
   ragu, unduh arm64 dulu — bila gagal terpasang, coba armeabi-v7a
   (jangan memasang keduanya; hanya satu yang akan terpasang).
3. **Urutan aset di halaman rilis:** file arm64 **paling atas** (mayoritas
   pengguna), lalu armeabi-v7a, lalu `SHA256SUMS.txt`.
4. **Kedua APK memakai `versionCode` yang SAMA** dalam satu rilis
   (satu pasangan versionName/versionCode per rilis, `docs/RELEASE.md`
   §1.2 aturan 3). Jangan memberi code berbeda per ABI — Android tidak
   punya mekanisme "pilih APK berdasarkan ABI" di sideload; code berbeda
   hanya menimbulkan kebingungan update.
5. **Pengujian instalasi ganda:** kedua APK diuji pasang di perangkat
   yang sesuai (§3.4) sebelum publikasi.

### 4.4 Bila opsi arm64-only yang dipilih — aturan distribusi

1. Halaman rilis dan panduan instalasi menyatakan eksplisit di bagian
   atas: **"Hanya untuk HP 64-bit (Android 64-bit). HP 32-bit lama tidak
   didukung."** Jangan menyembunyikan batasan ini di catatan kaki.
2. Sediakan jawaban untuk pengguna 32-bit: tetap memakai APK asli v1.0.0
   (bila masih berfungsi) atau menunggu bila dukungan 32-bit ditambahkan
   nanti — jangan janjikan tanggal.
3. Satu file APK, satu checksum — distribusi paling sederhana; seluruh
   prosedur §1–§3 berlaku tanpa tambahan.

### 4.5 Yang masih harus diukur sebelum keputusan N6 bisa diambil

- Ukuran dex + res + manifest + overhead APK nyata (BELUM TERVERIFIKASI
  — butuh APK pertama; `scripts/measure-apk.sh` sudah ada, belum pernah
  dijalankan terhadap APK nyata).
- Bila dex+lainnya ternyata > 1,40 MiB, opsi arm64-only pun gagal target
  ≤5 MB — maka pilihannya tinggal split (tetap gagal untuk arm64 bila
  dex > 1,40 MiB juga) atau pengecualian ukuran. **Jangan memutuskan
  N6 sebelum angka dex diketahui.**

---

## 5. Versioning + penamaan file rilis

Skema versi mengikuti `docs/RELEASE.md` §1.2 (SemVer untuk `versionName`,
integer menaik untuk `versionCode`, tidak pernah turun, tidak pernah dipakai
ulang). Bagian ini menambahkan **penamaan file dan penamaan rilis** yang
belum diatur di sana.

### 5.1 Skema penamaan file APK

```
musictoday-<versionName>-<versionCode>-<abi>.apk
```

| Komponen | Aturan | Contoh |
|---|---|---|
| `musictoday` | Nama produk, huruf kecil, tanpa spasi | — |
| `<versionName>` | SemVer `MAJOR.MINOR.PATCH` persis seperti di `build.gradle.kts` | `1.0.0` |
| `<versionCode>` | Integer, sama dengan `versionCode` di `build.gradle.kts` | `1` |
| `<abi>` | `arm64-v8a` atau `armeabi-v7a`; pada opsi arm64-only tetap dicantumkan (menghindari ambiguitas bila nanti ada split); pada opsi universal (bila ada pengecualian) pakai `universal` | `arm64-v8a` |

Contoh lengkap:

| Rilis | File |
|---|---|
| v1.0.0, code 1, arm64-only | `musictoday-1.0.0-1-arm64-v8a.apk` |
| v1.0.0, code 1, split | `musictoday-1.0.0-1-arm64-v8a.apk` + `musictoday-1.0.0-1-armeabi-v7a.apk` |
| v1.0.1 (patch), code 2, arm64-only | `musictoday-1.0.1-2-arm64-v8a.apk` |
| v1.1.0 (minor), code 3, split | `musictoday-1.1.0-3-arm64-v8a.apk` + `musictoday-1.1.0-3-armeabi-v7a.apk` |

**Larangan penamaan:** jangan memakai `app-release.apk`,
`musictoday-latest.apk`, `musictoday-v1.apk`, atau nama tanpa versionCode —
nama-nama itu membuat pengguna tidak bisa membedakan versi, membuat
checksum tidak bisa dikaitkan ke file, dan membuat rollback (§7) mustahil
dilacak. Tautan "latest" boleh ada sebagai **tautan** (GitHub
`releases/latest`), bukan sebagai **nama file**.

### 5.2 Penamaan rilis (GitHub Release)

- **Tag:** `v<versionName>`, contoh `v1.0.0`. Tag dibuat dari commit yang
  di-build (bukan dari commit sembarang) — catat SHA commit di badan
  rilis.
- **Judul rilis:** `MusicToday Rebuild v1.0.0 (code 1)` — memuat versionName
  dan versionCode agar terlihat tanpa membuka file.
- **Badan rilis** memuat, dalam urutan ini: (1) ringkasan perubahan
  (release notes dari `docs/RELEASE.md` §4, sudah difinalisasi);
  (2) peringatan instalasi baru vs update (§0 poin 2, §3.2 poin 6);
  (3) ukuran file tiap APK; (4) checksum SHA-256 tiap APK (salinan dari
  `SHA256SUMS.txt`); (5) fingerprint SHA-256 sertifikat rilis (mulai
  rilis pertama, sama dengan `docs/RELEASE.md` §3.3);
  (6) keterbatasan yang diketahui; (7) kanal laporan masalah.
- **Pre-release:** rilis uji internal (beta) ditandai `pre-release` di
  GitHub dan memakai `versionName` dengan sufiks, contoh `1.1.0-beta.1`
  dengan `versionCode` yang tetap naik dan tidak dipakai ulang.
  Jangan pernah menandai rilis uji sebagai rilis stabil.

### 5.3 Aturan versionCode untuk APK uji internal

Setiap APK yang dibagikan ke siapa pun di luar mesin build — termasuk ke
tester — mendapat `versionCode` baru yang tidak dipakai ulang
(`docs/RELEASE.md` §1.2 aturan 1). APK debug tidak dibagikan ke pengguna;
bila tester membutuhkan build uji, build itu memakai `versionCode`
sementara dan **tidak pernah** memakai code yang direncanakan untuk rilis
stabil berikutnya.

---

## 6. Rencana rollback bila rilis bermasalah

### 6.1 Prinsip: Android tidak mengenal "downgrade"

- Android **menolak** memasang APK dengan `versionCode` lebih rendah dari
  yang terpasang. Maka tidak ada tombol "kembalikan ke versi lama":
  rollback selalu berarti **rilis baru** (patch/hotfix) dengan
  `versionCode` lebih tinggi, atau instruksi **uninstall + instal ulang
  versi lama** (dengan kehilangan data lokal).
- Karena itu, **arsip rilis lama tidak pernah dihapus.** Setiap GitHub
  Release tetap tersedia beserta APK dan checksum-nya — menghapus rilis
  lama menghilangkan satu-satunya jalan rollback bagi pengguna.

### 6.2 Kriteria rollback (kapan rilis dinyatakan bermasalah)

Rilis di-rollback bila salah satu terpenuhi (dinilai koordinator + Malik):

| Tingkat | Kriteria | Respons |
|---|---|---|
| **Kritis — rollback segera** | Crash saat startup di sebagian besar perangkat; aplikasi tidak bisa dibuka sama sekali; pemutaran tidak berfungsi total; APK salah tanda tangan / checksum tidak cocok dengan yang diumumkan | §6.3 jalur A (hotfix) atau §6.3 jalur B (yank + instruksi manual) dalam ≤24 jam |
| **Serius — rollback terjadwal** | Fitur utama rusak (pencarian / lirik / unduhan gagal total); bug yang membuat aplikasi tidak bisa dipakai di satu ABI / satu rentang Android | Hotfix patch (naik PATCH +1 code) dalam ≤7 hari, sesuai janji pemeliharaan (`docs/RELEASE.md` §5.4) |
| **Minor — tidak rollback** | Bug tampilan, teks salah, masalah kecil yang tidak menghalangi alur utama | Masuk daftar perbaikan rilis minor berikutnya; umumkan sebagai "diketahui" |

### 6.3 Jalur rollback

**Jalur A — Hotfix (diutamakan).** Rilis patch baru berisi kode yang
memperbaiki masalah (atau, bila perbaikan belum siap, berisi kode versi
lama yang stabil — "revert release"):

1. Naikkan PATCH dan `versionCode` +1 (contoh: v1.0.0 code 1 bermasalah →
   v1.0.1 code 2 berisi kode stabil).
2. Jalankan **seluruh** checklist pra-publikasi §9 untuk hotfix — tidak
   ada jalan pintas "ini cuma revert".
3. Publikasikan sebagai rilis baru; badan rilis menyatakan eksplisit
   bahwa ini perbaikan darurat atas v1.0.0 dan apa yang diperbaiki.
4. Umumkan di kanal pengumuman (§1.2 poin 2) dengan instruksi: pengguna
   cukup memasang update seperti biasa (kunci sama → update menimpa
   berhasil, data lokal aman).

**Jalur B — Yank (menarik rilis bermasalah) + instruksi manual.** Dipakai
bila hotfix belum bisa dibuat dan rilis bermasalah tidak boleh terus
diunduh:

1. Tandai GitHub Release bermasalah sebagai **pre-release** (atau hapus
   tautan unduhan dari badan rilis) dan sunting judulnya dengan awalan
   `[DITARIK — JANGAN UNDUH]`. **Jangan hapus rilisnya** — pengguna yang
   sudah memasang masih butuh file + checksum versi itu untuk
   membandingkan, dan penghapusan menghilangkan jejak audit.
2. Umumkan di kanal pengumuman + landing page: versi bermasalah, gejala,
   dan apa yang harus dilakukan pengguna:
   - Pengguna yang **belum memasang**: jangan unduh; tunggu hotfix.
   - Pengguna yang **sudah memasang dan aplikasinya jalan**: boleh tetap
     memakai sambil menunggu hotfix (bila bug tidak kritis), atau
     uninstall + pasang versi lama (bila kritis) — dengan peringatan
     kehilangan data lokal.
   - Pengguna yang **sudah memasang dan aplikasi tidak jalan**: uninstall
     → pasang APK versi lama dari arsip rilis (tautan langsung ke rilis
     lama dicantumkan) → pulihkan dari awal (favorit/riwayat/unduhan
     lama hilang; sampaikan jujur).
3. Setelah hotfix terbit (Jalur A), kembalikan penanda rilis bermasalah
   menjadi arsip biasa dengan catatan "digantikan v1.0.1".

**Jalur C — Masalah signing/checksum (kasus khusus).** Bila APK yang
terlanjur disebar ternyata ditandatangani kunci yang salah (mis. debug
keystore, S-04) atau checksum yang diumumkan tidak cocok:

1. Itu bukan bug biasa — hentikan distribusi segera (Jalur B), umumkan
   bahwa APK tersebut **tidak boleh dipasang**.
2. Build ulang dengan signing yang benar, `versionCode` +1, publikasikan
   sebagai rilis baru.
3. Pengguna yang sudah memasang APK berkunci salah **tidak bisa di-update
   menimpa** — mereka harus uninstall dulu. Tulis ini eksplisit di
   pengumuman; jangan janjikan update menimpa yang tidak mungkin.

### 6.4 Arsip rilis (retensi)

- Semua rilis (APK + `SHA256SUMS.txt` + release notes) dipertahankan di
  GitHub Releases tanpa batas waktu — biaya Rp0, ukuran per rilis ≤5 MB.
- Salinan cadangan arsip rilis (APK + checksum) disimpan di satu lokasi
  kedua milik tim (bukan di repo kerja, bukan bersama keystore) agar
  distribusi bisa dipulihkan bila akun GitHub bermasalah. Lokasi cadangan
  dicatat di `docs/RELEASE.md` saat diputuskan.
- Daftar rilis yang ditarik (yank) dicatat di `docs/RELEASE.md` (riwayat)
  dengan tanggal, alasan, dan versi penggantinya.

---

## 7. Kanal update & pemberitahuan ke pengguna

Masalah yang belum selesai di `docs/RELEASE.md` §2 item 9 dan §3.5:
**belum ada kanal update dan belum ada mekanisme pemberitahuan.** Tanpa
ini, pengguna v1.0.0 tidak akan tahu ada v1.0.1 — dan janji "perbaikan bug
kritis ≤7 hari" tidak sampai ke mereka.

### 7.1 Opsi pemberitahuan (Rp0, tanpa Play Store)

| Opsi | Cara kerja | Kelebihan | Kekurangan |
|---|---|---|---|
| **A. Pengecekan manual di dalam aplikasi** (TIDAK ADA saat ini — butuh pengembangan) | Aplikasi (atau tautan di layar Tentang) membuka halaman GitHub Releases / memeriksa API GitHub `releases/latest` dan membandingkan `versionCode` | Pengguna tahu ada update tanpa keluar aplikasi; memakai API publik GitHub (tanpa auth untuk baca publik) | Butuh kode baru (belum ada di Task 5); perlu izin internet (sudah ada); harus hati-hati: pengecekan ini JANGAN mengunduh APK otomatis — hanya memberi tahu + menaut ke halaman rilis |
| **B. Telegram channel** | Pengumuman tiap rilis + tautan ke GitHub Releases | Paling cepat menjangkau pengguna Indonesia; Rp0; sudah umum dipakai aplikasi sideload | Pengguna harus bergabung dulu; bukan kanal yang menjangkau semua pengguna |
| **C. Landing page + changelog di dalam aplikasi** | Nomor versi + changelog di dalam aplikasi (`docs/RELEASE.md` §2 item 12 — BELUM dikerjakan) + tautan "Periksa update" | Pengguna selalu bisa melihat versi yang terpasang saat melapor bug | Tetap manual — pengguna harus membuka dan memeriksa sendiri |

### 7.2 Keputusan minimum untuk v1.0.0

1. **Wajib ada sebelum rilis pertama:** nomor versi + changelog di dalam
   aplikasi dan tombol "Laporkan masalah" (`docs/RELEASE.md` §2 item
   12–13; RATING-ANALYSIS.md §5 #10). Tanpa ini pengguna tidak bisa
   melapor dengan info versi.
2. **Wajib ada sebelum rilis pertama:** kanal pengumuman (Telegram
   channel, opsi B) — nama channel + admin dicatat di `docs/RELEASE.md`
   §3.5 saat diputuskan Malik.
3. **Ditargetkan untuk rilis minor berikutnya (v1.1.0):** pengecekan
   update di dalam aplikasi (opsi A) — hanya pemberitahuan + tautan,
   **bukan** unduhan/instalasi otomatis di dalam aplikasi (instalasi
   otomatis dari dalam aplikasi menambah permukaan risiko keamanan dan
   kerumitan izin; jangan dibangun tanpa keputusan terpisah).
4. Sampai opsi A ada, setiap rilis diumumkan di kanal B **dan** badan
   rilis GitHub selalu memuat tautan ke rilis sebelumnya (agar pengguna
   yang tertinggal bisa mengejar versi).

---

## 8. Risiko distribusi sideload (di luar kendali tim)

| Risiko | Dampak | Mitigasi dalam rencana ini |
|---|---|---|
| **Play Protect / antivirus menandai APK** | Pengguna takut memasang; sebagian HP memblokir instalasi | Jelaskan di halaman rilis bahwa peringatan itu wajar untuk sideload (§3.2 poin 4); checksum + kanal resmi sebagai bukti keaslian (§2) |
| **APK palsu / APK dimodifikasi beredar di situs agregator** | Pengguna memasang malware atas nama MusicToday | Peringatan eksplisit di halaman rilis + release notes: hanya unduh dari kanal resmi; fingerprint sertifikat dipublikasikan (§2.4 poin 4) |
| **GitHub menindak repo (klien YouTube tidak resmi)** | Kanal utama mati mendadak | Cermin pengumuman Telegram (§1.2 poin 2) + arsip cadangan (§6.4); jangan menaruh semua tautan hanya di GitHub — landing page menyimpan salinan panduan |
| **Proxy ytapi mati / berubah** | Aplikasi kehilangan sumber musik (risiko produk, bukan distribusi) | Bukan bagian dokumen ini — lihat `docs/RELEASE.md` §5 (fallback Lokal) |
| **Keystore hilang / bocor** | Semua pengguna harus instal ulang (hilang) / APK palsu bisa ditandatangani (bocor) | K1–K6 di `docs/RELEASE.md` §3; aturan §2.4 |
| **Pengguna salah pilih ABI (opsi split)** | "Aplikasi tidak terpasang", pengguna mengira APK rusak | Panduan §4.3; pelabelan file §6.2; urutan aset §4.3 poin 3 |
| **Tidak ada telemetri / crash report** | Bug di lapangan tidak diketahui tim | Kanal laporan masalah di dalam aplikasi (§7.2 poin 1); pengguna melapor dengan nomor versi + model HP |

**Catatan kejujuran produk (tulis di setiap rilis):** ini klien YouTube
Music tidak resmi; API proxy milik developer bisa berubah atau mati tanpa
pemberitahuan (`docs/RELEASE.md` §4 poin 7). Distribusi yang rapi tidak
mengubah fakta itu — dan tidak boleh dipakai untuk menyembunyikannya.

---

## 9. Checklist pra-publikasi tiap rilis

Disalin dari `docs/RELEASE.md` §2 dan **diperluas khusus distribusi**.
Checklist ini berlaku untuk **setiap** rilis (stabil, patch, hotfix,
pre-release) — tidak ada item yang boleh dilewati dengan alasan "cuma
revert" atau "cuma ganti angka versi". Status: **SIAP** = terbukti dengan
artefak; **BLOKIR** = belum bisa dilakukan (Gradle / belum ada APK);
**BELUM** = menunggu keputusan atau artefak.

### 9.1 Gate produk (dari `docs/RELEASE.md` §2 — ringkas, detail di sana)

| # | Item | Status saat dokumen ini ditulis |
|---|---|---|
| P1 | Tes Rust hijau (`cargo test`) | SIAP — 115 passed, 0 failed, 18 ignored (HEAD `4126baf`) |
| P2 | Tes Kotlin dieksekusi dan hijau | **BLOKIR** — 304+ `@Test` ditulis, 0 dieksekusi (Gradle) |
| P3 | APK rilis berhasil di-build | **BLOKIR** — belum ada APK (Gradle) |
| P4 | Ukuran APK ≤5 MB (atau pengecualian tercatat + disetujui Malik) | BELUM — butuh APK (P3); lihat §4.5 |
| P5 | Cold start <2 detik di HP RAM 2–3 GB | BELUM — butuh APK + perangkat |
| P6 | RAM resident <100 MB saat memutar | BELUM — butuh APK + perangkat |
| P7 | Uji alur utama di HP kentang (cari → putar → lirik → favorit → unduh) | BELUM — butuh APK + perangkat |
| P8 | Release notes final (angka ukur nyata terisi) | BELUM — draf di `docs/RELEASE.md` §4 |

### 9.2 Gate distribusi (baru — milik dokumen ini)

| # | Item | Cara membuktikan |
|---|---|---|
| D1 | Keystore rilis sudah ada; keputusan K1–K6 diputuskan Malik | `docs/RELEASE.md` §3.3 terisi (fingerprint, alias, masa berlaku) |
| D2 | APK ditandatangani kunci rilis, bukan debug | `apksigner verify --print-certs --verbose` menunjukkan sertifikat rilis, `Verified using v2 scheme: true`, bukan `CN=Android Debug` |
| D3 | Fingerprint SHA-256 sertifikat cocok dengan yang dipublikasikan | Bandingkan output D2 dengan `docs/RELEASE.md` §3.3 dan draf badan rilis |
| D4 | `versionCode` naik +1 dari rilis sebelumnya, tidak dipakai ulang | Bandingkan dengan GitHub Release sebelumnya + `app/build.gradle.kts` |
| D5 | `versionName` mengikuti SemVer dan cocok dengan tag rilis | Tag `v<versionName>`; judul rilis memuat versionName + versionCode (§5.2) |
| D6 | Nama file APK mengikuti skema §5.1 | Periksa nama tiap file sebelum diunggah |
| D7 | Checksum SHA-256 dihitung dari file final (setelah signing) dan diunggah sebagai `SHA256SUMS.txt` | `sha256sum -c SHA256SUMS.txt` lolos di mesin build; isi ditempel di badan rilis |
| D8 | Ukuran tiap APK dicantumkan di badan rilis dan ≤ target (atau pengecualian dicatat) | `ls -l` tiap APK; bandingkan dengan §4.1 |
| D9 | Instalasi bersih berhasil di HP Android 7.x dan Android 8+ | Uji di perangkat nyata (§3.4); catat model HP + versi Android yang diuji |
| D10 | Update menimpa dari rilis sebelumnya berhasil (kunci sama) | Pasang rilis lama → pasang rilis baru tanpa uninstall; data lokal tetap ada |
| D11 | Instalasi menimpa APK asli gagal seperti yang diharapkan (v1.0.0 saja) | Uji pasang rebuild di atas APK asli → gagal (bukti kunci berbeda) |
| D12 | Panduan instalasi (§3) + panduan verifikasi checksum (§2.3) sudah ditulis di halaman rilis | Baca ulang badan rilis sebelum menekan Publish |
| D13 | Peringatan "instalasi baru, uninstall APK asli dulu + data lama hilang" tercantum di bagian atas badan rilis (v1.0.0) | Baca ulang badan rilis |
| D14 | Kanal pengumuman (Telegram) siap; pengumuman rilis sudah disiapkan drafnya | Draf pengumuman berisi tautan rilis + versi + ringkasan perubahan |
| D15 | Nomor versi + changelog di dalam aplikasi sudah menampilkan versi rilis ini | Buka layar Tentang di APK rilis; cocokkan dengan versionName/versionCode |
| D16 | Rilis lama tetap tersedia (tidak dihapus / tidak ditimpa) | Periksa halaman Releases — rilis sebelumnya masih ada beserta asetnya |
| D17 | Tidak ada secret/keystore/password di dalam APK, release notes, atau file yang diunggah | `grep` artefak rilis; keystore tidak pernah diunggah ke mana pun |

### 9.3 Aturan gate

1. **Rilis TIDAK BOLEH dipublikasikan** selama P2 atau P3 masih BLOKIR,
   atau D1–D3 belum SIAP. (Sejalan dengan keputusan gate di
   `docs/RELEASE.md` §2.)
2. **Rilis TIDAK BOLEH dipublikasikan** bila P4–P7 masih BELUM tanpa
   pengecualian tercatat yang disetujui Malik.
3. **Hotfix mengikuti checklist yang sama** — hanya isi P8 (release
   notes) yang boleh lebih singkat, bukan item pemeriksaannya.
4. **Pre-release (beta)** wajib melewati D1–D8 dan D12; D9–D11 boleh
   diganti dengan pengujian di perangkat tester yang tercatat namanya.
5. Setiap rilis dicatat di `docs/RELEASE.md` (riwayat): tanggal, versi,
   SHA commit yang di-build, ukuran APK, dan tautan rilis.

---

## 10. Keputusan yang masih butuh Malik (ringkasan)

| # | Keputusan | Tempat keputusan dicatat | Status |
|---|---|---|---|
| N6 | arm64-only vs split per ABI vs pengecualian ukuran ≤5 MB | LEDGER.md; `docs/RELEASE.md` §2 item 4 | **TERBUKA** — butuh angka dex dulu (§4.5) |
| K1–K6 | Keystore rilis (lokasi, password, alias, kunci baru, cadangan, update menimpa APK asli) | `docs/RELEASE.md` §3 | **TERBUKA** — memblokir seluruh distribusi |
| H1 | Repo + pemilik akun GitHub untuk kanal rilis resmi | `docs/RELEASE.md` §3.5 | TERBUKA |
| H2 | Nama Telegram channel pengumuman + admin | `docs/RELEASE.md` §3.5 | TERBUKA |
| H3 | Apakah landing page unduhan (GitHub Pages) dibuat, dan kapan | Dokumen ini §1.2 poin 3 | TERBUKA — opsional, setelah v1.0.0 stabil |
| H4 | Pengecekan update di dalam aplikasi (opsi A, §7.1) — dibangun untuk v1.1.0 atau tidak | Dokumen ini §7.2 poin 3 | TERBUKA |

---

## Riwayat dokumen

| Tanggal | Perubahan |
|---|---|
| 2026-12-21 | Dibuat (worker R6). Status: RENCANA — belum bisa dieksekusi (belum ada APK; Gradle blokir; keystore K1–K6 dan keputusan N6 masih terbuka). Fakta dasar dibaca dari HEAD `4126baf`: `versionName` 1.0.0 / `versionCode` 1, `minSdk` 24, `.so` arm64 5.760.176 B / armv7 3.995.888 B, target APK ≤5 MB, tanpa `signingConfig` (S-04). |
