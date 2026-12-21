# Kanal Update & Umpan Balik — Desain Rilis (Sideload, Bukan Play Store)

- **Proyek:** MusicToday Rebuild
- **Status:** Desain saja — **belum diimplementasikan**, tidak ada kode yang diubah
- **Tanggal:** 2026-12-21
- **Penulis:** Worker R3 (Rilis — desain kanal update/feedback)
- **Repo / branch / HEAD:** `~/workspace/musictoday-rebuild`, `plan/rebuild-2026-12-20`, `4126baf`
- **Konteks:** Rust core terverifikasi (`cargo test` 115 passed / 0 failed / 18 ignored). Kotlin 304+ `@Test` ditulis, 0 dieksekusi. Gradle **blokir total** — desain ini tidak bergantung pada Gradle dan tidak memerlukan Gradle untuk dipahami/disetujui.
- **Batasan yang mengikat desain ini:** biaya tambahan **Rp0**, tanpa layanan berbayar, tanpa tracking/pelacakan pengguna, tanpa secret/password/keystore di repo maupun di dokumen ini.

---

## 1. Masalah yang dipecahkan

Aplikasi ini **sideload** (APK diinstal langsung, bukan dari Play Store). Artinya tidak ada mekanisme bawaan yang:

1. memberi tahu pengguna bahwa ada versi baru;
2. mengunduh dan memasang update dengan aman;
3. menerima laporan bug dari pengguna;
4. memberi tahu pengguna bahwa laporannya sudah ditanggapi.

Tanpa kanal yang dirancang, yang terjadi di praktik adalah: pengguna memakai versi lama selamanya (termasuk versi yang punya bug keamanan), atau mengunduh APK dari situs acak — dan di situlah risiko terbesar berada (lihat §6).

Dua fakta dari `docs/RELEASE.md` yang memengaruhi desain ini:

- **K4 — kunci baru:** rilis memakai keystore baru, bukan kunci debug APK asli. Android hanya mengizinkan update menimpa APK lama bila **tanda tangan (signing key) sama**. Maka update dalam desain ini hanya berlaku antar-versi rebuild (v1.0.0 → v1.0.1 → …). Pengguna APK asli **tidak** bisa update menimpa — mereka harus uninstall dulu (K6).
- **K1–K5 — keystore di tangan Malik:** keamanan kanal update berdiri di atas kunci ini. Bila keystore hilang, tidak ada update yang bisa menimpa instalasi yang ada — selamanya. Karena itu kanal update harus membuat kehilangan kunci itu **terdeteksi sejak dini** (lihat §5.4) dan tidak pernah menjadi alasan untuk mengganti kunci diam-diam.

---

## 2. Prinsip desain

| # | Prinsip | Konsekuensi |
|---|---------|-------------|
| P1 | **Satu sumber kebenaran versi** | Hanya ada satu file versi resmi. Aplikasi, situs unduhan, dan kanal pengumuman semuanya merujuk ke file yang sama. Tidak ada "versi terbaru menurut grup chat". |
| P2 | **Tanpa tracking** | Cek update adalah satu GET anonim ke file statis. Tanpa ID perangkat, tanpa ID pengguna, tanpa analytics, tanpa header identifikasi, tanpa log server yang kita kelola. Pengguna tidak pernah "dilacak" karena ada update. |
| P3 | **Verifikasi sebelum instalasi** | APK tidak pernah dipasang tanpa verifikasi hash. Android sendiri menolak APK dengan signing key berbeda — itu lapisan kedua, bukan satu-satunya. |
| P4 | **Manual sebagai default** | Cek otomatis **mati** secara default. Pengguna yang mengaktifkannya tahu persis kapan aplikasi "menelepon pulang" (hanya ke file versi, hanya sekali sehari, hanya di Wi-Fi — lihat §4.3). |
| P5 | **Gratis selamanya (Rp0)** | Semua komponen memakai tier gratis yang tidak kedaluwarsa dan tidak butuh kartu kredit: hosting statis + Git hosting. Tidak ada layanan yang tagihannya bisa tiba-tiba muncul. |
| P6 | **Kanal resmi hanya satu** | Semua pengumuman update dan semua tautan unduhan berasal dari **satu** tempat resmi. Tempat lain yang mengklaim resmi adalah palsu sampai terbukti sebaliknya. |

---

## 3. Perbandingan opsi kanal distribusi (Rp0)

| Opsi | Kelebihan | Kekurangan | Risiko keamanan | Biaya | Rekomendasi |
|------|-----------|------------|-----------------|-------|-------------|
| **A. GitHub Releases + file versi di GitHub Pages (REKOMENDASI)** | Gratis; HTTPS bawaan; riwayat rilis lengkap & tidak bisa dihapus diam-diam; tautan unduhan stabil; file versi bisa di-host di repo yang sama; pengguna teknis sudah percaya GitHub | Butuh akun GitHub + repo publik (atau privat dengan Pages — rilis tetap butuh akses); pengguna awam tidak familier dengan GitHub; ukuran file rilis dibatasi 2 GB per file (APK ~5 MB, bukan masalah) | Rendah: TLS + hash APK + verifikasi signature Android. Risiko utama: akun GitHub maintainer diretas → penyerang bisa mengganti APK. Mitigasi: 2FA wajib di akun, dan hash APK juga diumumkan di kanal kedua (§5.4) | Rp0 | **Dipakai untuk v1.0.0** |
| **B. File versi + APK di hosting statis sendiri (Netlify / Cloudflare Pages / Vercel free tier)** | Kontrol penuh atas domain & tampilan halaman unduhan; bisa memakai domain sendiri; tidak bergantung pada GitHub | Satu akun lagi untuk dijaga; free tier bisa berubah syaratnya; tetap butuh tempat menyimpan APK (bisa digabung dengan opsi A: halaman di sini, APK di GitHub Releases) | Rendah–sedang: sama seperti A, plus risiko salah konfigurasi (HTTP bukan HTTPS, directory listing terbuka) | Rp0 (tier gratis) | **Cadangan / pelengkap A** — halaman unduhan yang ramah pengguna awam, APK tetap di GitHub Releases |
| **C. Kanal chat (grup/kanal Telegram atau WhatsApp) sebagai kanal pengumuman** | Pengguna Indonesia sudah ada di sana; pengumuman sampai cepat; diskusi & laporan bug bisa langsung terjadi di tempat yang sama | Bukan sumber kebenaran versi (pesan bisa diedit/dihapus, riwayat tenggelam); tautan di chat mudah dipalsukan; tidak ada verifikasi otomatis; moderasi butuh orang | **Tinggi bila dipakai sebagai kanal unduhan:** tautan APK di chat adalah vektor utama penyebaran APK palsu. Chat hanya boleh mengumumkan, tidak pernah menjadi tempat unduhan | Rp0 | **Dipakai, tapi hanya sebagai pengumuman + diskusi.** Tautan di chat selalu mengarah ke halaman resmi (A/B), tidak pernah ke file APK langsung |
| **D. F-Droid** | Paling tepercaya di dunia sideload; build dari source (reproducible); update otomatis lewat aplikasi F-Droid; pengguna tidak perlu percaya pada maintainer | Proses masuk lama (review antrean berminggu–berbulan); persyaratan ketat (semua dependensi harus open-source & bisa di-build dari source — perlu audit dependensi Rust/Kotlin); rilis lebih lambat karena harus menunggu build F-Droid; tidak cocok untuk hotfix darurat | Sangat rendah | Rp0 | **Ditargetkan untuk nanti (pasca-v1.0.0 stabil), bukan v1.** Dicatat sebagai rencana, bukan janji |
| **E. Mengirim APK lewat chat / Drive / situs file-sharing acak** | Paling mudah | Tidak ada versioning, tidak ada verifikasi, tautan mati, tidak ada riwayat | **Sangat tinggi — dilarang.** Ini persis cara APK trojan menyebar. Pengguna tidak bisa membedakan APK asli dari APK yang disisipi malware | Rp0 | **DILARANG sebagai kanal resmi.** Disebut di sini agar jelas: ini bukan opsi, ini yang harus dicegah |
| **F. Menumpang hosting ytapi (`ytapi.apime.cyou`)** | Tidak perlu hosting baru | Host dikendalikan operator pihak ketiga yang tidak kita kenal; operator bisa mati/berubah/turun tanpa pemberitahuan; mencampur kanal update dengan API musik adalah kesalahan arsitektur | **Tinggi:** pihak ketiga bisa mengganti file versi/APK kapan saja | Rp0 | **DITOLAK.** File versi dan APK tidak pernah di-host di infrastruktur pihak ketiga yang bukan milik tim |

**Keputusan:** **A sebagai kanal utama, B sebagai halaman unduhan ramah-pengguna, C sebagai pengumuman & diskusi, D sebagai rencana pasca-v1.0.0.** E dan F dilarang.

---

## 4. Desain kanal update

### 4.1 Arsitektur (tiga komponen, semuanya statis)

```
┌──────────────────────┐   GET version.json   ┌─────────────────────────┐
│  Aplikasi (di HP)    │ ───────────────────► │  GitHub Pages (statis)  │
│  - cek manual di     │   (HTTPS, anonim)    │  version.json           │
│    Pengaturan        │                      │  + halaman unduhan      │
│  - cek otomatis      │   unduh APK bila     │  (opsi B, boleh digabung│
│    (opsional, mati   │   pengguna setuju    │   ke Pages yang sama)   │
│    secara default)   │                      └────────────┬────────────┘
└──────────┬───────────┘                                   │ tautan rilis
           │ unduh APK (HTTPS)                             ▼
           │                                  ┌─────────────────────────┐
           └────────────────────────────────► │  GitHub Releases        │
              verifikasi SHA-256 dulu,         │  MusicToday-v1.x.x.apk  │
              lalu PackageInstaller            │  + checksum + changelog │
              (Android menolak bila            └─────────────────────────┘
               signing key berbeda)
```

Tidak ada server aplikasi, tidak ada database, tidak ada backend yang perlu dijaga. Seluruh kanal update adalah **file statis + rilis GitHub**. Ini disengaja: semakin sedikit bagian bergerak, semakin kecil kemungkinan kanal update mati atau diretas.

### 4.2 Format file versi (`version.json`)

Satu file, di-host di GitHub Pages (atau hosting statis opsi B), mis.:

```
https://<organisasi>.github.io/musictoday/version.json
```

Contoh isi (angka di bawah adalah contoh format, bukan rilis nyata):

```json
{
  "schema_version": 1,
  "app_id": "com.musictoday",
  "latest": {
    "version_name": "1.1.0",
    "version_code": 3,
    "min_supported_version_code": 1,
    "release_date": "2026-12-28",
    "apk_url": "https://github.com/<org>/musictoday-rebuild/releases/download/v1.1.0/MusicToday-v1.1.0.apk",
    "apk_size_bytes": 4200000,
    "apk_sha256": "9f2c…(64 karakter hex)…a1",
    "signing_cert_sha256": "7b4e…(fingerprint sertifikat rilis, dari keystore K1–K5)…c9",
    "changelog_id": "https://github.com/<org>/musictoday-rebuild/releases/tag/v1.1.0",
    "changelog_summary_id": "Perbaikan: pemutaran berhenti sendiri saat layar mati. Baru: lirik tersimpan offline.",
    "min_android_sdk": 26
  },
  "notice_id": "Versi 1.0.x tidak lagi menerima perbaikan mulai 2027-03-01. Silakan perbarui.",
  "download_page_id": "https://<organisasi>.github.io/musictoday/",
  "support_channel": "https://github.com/<org>/musictoday-rebuild/issues"
}
```

Aturan format:

- `version_code` adalah satu-satunya penentu "lebih baru". `version_name` hanya untuk ditampilkan. Aplikasi membandingkan integer, bukan string — `"1.10.0"` vs `"1.9.0"` tidak boleh salah urutan.
- `min_supported_version_code`: versi di bawah angka ini dianggap **kedaluwarsa** — aplikasi menampilkan peringatan keras (bukan sekadar "ada update"), karena versi lama mungkin memanggil API yang sudah tidak didukung atau punya bug yang sudah diperbaiki. Nilai ini hanya naik bila benar-benar perlu; menaikannya tanpa alasan memaksa pengguna update tanpa manfaat.
- `apk_sha256` **wajib** ada di setiap rilis. Rilis tanpa hash dianggap rilis rusak dan tidak boleh diumumkan.
- `signing_cert_sha256` adalah fingerprint sertifikat penandatangan (bukan password, bukan kunci — fingerprint aman dipublikasikan). Fungsinya: bila suatu hari ada APK yang hash-nya cocok tapi sertifikatnya berbeda, itu tanda ada yang sangat salah. Nilai ini diisi dari keystore resmi (K1–K5) dan **tidak pernah berubah** selama keystore yang sama dipakai. Bila nilainya berubah, berarti kunci diganti — dan itu hanya boleh terjadi lewat keputusan Malik yang diumumkan secara eksplisit (lihat §5.4).
- `notice_id` boleh kosong (`""`) bila tidak ada pengumuman. Dipakai untuk pesan darurat (mis. "jangan unduh versi X dari sumber lain") tanpa harus merilis versi baru.
- `schema_version` memungkinkan format berkembang (mis. menambah kolom `arm64_apk_url` bila suatu hari ada split per ABI — keputusan N6). Aplikasi yang tidak mengenal schema baru harus **mengabaikan kolom yang tidak dikenal**, bukan gagal.
- File disajikan dengan `Content-Type: application/json`, `Cache-Control: max-age=3600` (1 jam — cukup segar, tidak membebani), dan **hanya HTTPS**. Aplikasi menolak URL `http://` untuk file versi maupun APK.
- Ukuran file ditargetkan **< 2 KB** agar cek update ringan bahkan di koneksi lemah.

### 4.3 Alur cek update di aplikasi (tanpa tracking)

**Pemicu — tiga cara, semuanya eksplisit bagi pengguna:**

| Pemicu | Default | Keterangan |
|--------|---------|------------|
| Manual: Pengaturan → "Periksa Pembaruan" | Selalu tersedia | Satu ketukan, langsung cek. Ini jalur utama. |
| Otomatis saat aplikasi dibuka | **Mati** | Bila pengguna mengaktifkan: cek paling sering **sekali sehari**, hanya di **Wi-Fi**, hanya bila file versi di-cache sudah berumur > 24 jam. Tidak ada cek di data seluler tanpa izin. |
| Setelah update berhasil dipasang | Sekali | Aplikasi mencatat `version_code` terakhir yang dicek, supaya tidak memberi tahu hal yang sama berulang kali. |

**Langkah-langkah (urutan wajib):**

1. Aplikasi membaca `version_code` terpasang dan `version_code` terakhir yang sudah diberitahukan (disimpan lokal, di HP pengguna, tidak dikirim ke mana pun).
2. Aplikasi melakukan **satu GET** ke URL `version.json` resmi. Request ini:
   - tanpa header identifikasi (tanpa ID perangkat, tanpa ID instalasi, tanpa akun, tanpa `User-Agent` khusus yang berisi info perangkat — pakai UA generik yang sama untuk semua pengguna);
   - dengan timeout 10 detik; gagal → diam-diam tidak ada pemberitahuan (bukan error yang menakuti pengguna; hanya teks kecil "tidak dapat memeriksa pembaruan" bila cek manual);
   - tidak mengulang otomatis bila gagal (tidak ada retry loop yang membanjiri server).
3. Aplikasi mem-parsing JSON. Bila parsing gagal atau `app_id` tidak cocok → abaikan, anggap tidak ada update. Jangan pernah crash karena file versi rusak.
4. Bila `latest.version_code` **lebih besar** dari yang terpasang → tampilkan dialog update (lihat §4.4). Bila sama atau lebih kecil → tidak ada aksi.
5. Bila `version_code` terpasang **di bawah** `min_supported_version_code` → tampilkan peringatan kedaluwarsa yang lebih tegas (tetap bisa ditutup — aplikasi tidak pernah mengunci pengguna keluar dari musiknya — tapi peringatan muncul setiap kali aplikasi dibuka sampai update dilakukan).

**Yang TIDAK dilakukan alur ini (larangan eksplisit):**

- Tidak mengirim data apa pun tentang pengguna, perangkat, lagu yang diputar, atau riwayat pemakaian.
- Tidak mengunduh APK otomatis di latar belakang. Unduhan hanya terjadi setelah pengguna mengetuk "Unduh".
- Tidak memasang otomatis. Pemasangan selalu lewat dialog sistem Android (PackageInstaller), sehingga pengguna melihat izin "instal dari sumber ini" dan bisa membatalkan.
- Tidak mengecek update dari sumber lain (bukan dari URL resmi yang dikompilasi ke aplikasi). Tidak ada "cek dari situs X karena GitHub sedang lambat".

**Verifikasi sebelum pemasangan (wajib, berurutan):**

1. Setelah unduhan selesai, aplikasi menghitung SHA-256 file APK yang diunduh.
2. Dibandingkan dengan `apk_sha256` dari `version.json`. **Tidak cocok → file dihapus, pengguna diberi tahu "unduhan rusak atau tidak asli, unduhan dibatalkan", dan tidak ada pemasangan.** Tidak ada tombol "tetap pasang".
3. Cocok → aplikasi menyerahkan file ke PackageInstaller Android. Android sendiri memeriksa tanda tangan: bila APK ditandatangani kunci berbeda dari aplikasi terpasang, Android menolak pemasangan. Ini lapisan kedua yang tidak bisa dimatikan dari sisi aplikasi.
4. Bila pengguna mengunduh APK dari luar aplikasi (mis. dari browser): aplikasi tidak bisa memverifikasi. Karena itu halaman unduhan resmi (§4.5) harus menampilkan hash SHA-256 secara terlihat, dan dialog update di aplikasi harus mengingatkan: "Unduh hanya dari tautan ini. Jangan unduh APK MusicToday dari situs lain."

### 4.4 Tampilan dialog update (spesifikasi perilaku)

- Judul: "Pembaruan tersedia — MusicToday 1.1.0".
- Isi: ringkasan changelog (`changelog_summary_id`, maksimal 3 butir, bahasa Indonesia), ukuran APK ("±4,0 MB"), dan catatan "Unduhan dari GitHub resmi".
- Tombol: **[Unduh]** (primer), **[Nanti]** (menutup dialog; tidak menanyakan lagi hari itu), **[Lihat perubahan]** (membuka halaman rilis di browser).
- Bila update adalah perbaikan keamanan atau `min_supported_version_code` terlampaui: tombol **[Nanti]** tetap ada, tapi dialog menambahkan baris tegas: "Versi yang kamu pakai tidak lagi didukung mulai <tanggal>."
- Dialog tidak pernah muncul di tengah pemutaran lagu — ditunda sampai pengguna kembali ke layar utama atau membuka Pengaturan. Musik tidak boleh terganggu oleh urusan update.

### 4.5 Halaman unduhan resmi (satu halaman, statis)

Satu halaman HTML statis di hosting yang sama dengan `version.json`:

- Nama aplikasi, versi terbaru, tanggal rilis, ukuran APK.
- **Satu** tombol unduh besar yang mengarah ke GitHub Releases. Tidak ada tombol unduh kedua, tidak ada iklan, tidak ada penghitung unduhan.
- SHA-256 APK terbaru ditampilkan lengkap (teks yang bisa disalin) + perintah verifikasi untuk pengguna teknis (`sha256sum MusicToday-v1.1.0.apk` di Linux, `Get-FileHash` di Windows).
- Peringatan singkat yang mudah diingat: **"MusicToday hanya diunduh dari halaman ini. Bila ada situs lain yang menawarkan APK MusicToday, itu bukan dari kami."**
- Tautan ke: changelog lengkap, cara lapor bug (§5), dan kanal pengumuman (Telegram, §5.3).
- Halaman ini juga tempat pengguna mendarat bila mengetuk tautan update dari kanal chat — jadi tautan chat tidak pernah langsung ke file APK.

### 4.6 Penamaan rilis & versioning

- `version_name`: SemVer `MAJOR.MINOR.PATCH` (mis. `1.1.0`). Naik MAJOR hanya bila ada perubahan yang memutus kompatibilitas (mis. format cache berubah total); MINOR untuk fitur; PATCH untuk perbaikan bug.
- `version_code`: integer naik +1 setiap rilis, tanpa kecuali, tanpa lompatan. Mulai dari `1` (v1.0.0 — sudah ditetapkan di `app/build.gradle.kts`).
- Tag Git: `v<version_name>` (mis. `v1.1.0`). Nama file APK: `MusicToday-v<version_name>.apk` — satu APK per rilis sampai keputusan N6 (split per ABI) dibuat; bila split terjadi, nama file menjadi `MusicToday-v<version_name>-arm64-v8a.apk` dst., dan `version.json` mendapat kolom per ABI.
- Setiap rilis GitHub wajib berisi: APK, SHA-256 APK (di badan rilis, bukan hanya di `version.json`), changelog bahasa Indonesia, dan tanggal. Rilis tanpa salah satu dari empat ini dianggap belum selesai dan tidak diumumkan.

### 4.7 Apa yang terjadi bila kanal update mati

| Skenario | Dampak | Respons |
|----------|--------|---------|
| GitHub Pages mati sementara | Cek update gagal; aplikasi diam (tidak ada pemberitahuan palsu) | Tidak ada aksi darurat; pengguna tetap bisa memakai aplikasi dan mengunduh dari GitHub Releases langsung |
| GitHub Releases mati sementara | Pengguna tahu ada update tapi tidak bisa mengunduh | Dialog update menampilkan "unduhan belum tersedia, coba lagi nanti"; pengumuman di kanal chat memberi tahu statusnya |
| Akun GitHub maintainer diretas | Penyerang bisa mengganti APK & `version.json` | **Ini skenario terburuk.** Mitigasi berlapis: 2FA wajib di akun; hash APK juga diumumkan di kanal chat & halaman unduhan (tempat berbeda, sehingga satu peretasan tidak cukup); Android menolak APK dengan kunci berbeda; dan bila hash di dua tempat tidak cocok, pengguna yang memeriksa akan tahu. Bila terjadi: umumkan di semua kanal bahwa rilis X dicabut, naikkan `min_supported_version_code` bila perlu, dan rilis versi perbaikan dengan nomor baru |
| Keystore hilang (K5 gagal) | Tidak ada update yang bisa menimpa instalasi yang ada | Bukan kegagalan kanal update — ini kegagalan cadangan. Satu-satunya jalan adalah rilis dengan kunci baru sebagai "instalasi baru" + pengumuman besar-besaran. Inilah alasan K5 (cadangan sebelum rilis pertama) tidak bisa ditawar |
| Pengguna mematikan cek otomatis & tidak pernah cek manual | Tetap di versi lama | Diterima sebagai pilihan pengguna. Kanal chat & halaman unduhan tetap mengumumkan; `notice_id` di `version.json` tidak akan terlihat oleh mereka — itu konsekuensi yang disadari dari desain "manual sebagai default" |

---

## 5. Desain kanal umpan balik (bug & masalah)

### 5.1 Prinsip

- **Laporan bug harus semudah mungkin dibuat, tapi tidak pernah otomatis terkirim.** Aplikasi tidak pernah mengirim log, data perangkat, atau isi laporan tanpa pengguna menekan "Kirim". Ini bukan hanya soal privasi — ini soal kepercayaan: pengguna sideload sudah memberikan kepercayaan besar dengan menginstal dari luar Play Store.
- **Satu tempat penampung resmi** (GitHub Issues) agar laporan tidak tercecer di lima tempat. Kanal lain (chat, email) adalah **pintu masuk**, bukan tempat penyimpanan — laporan dari sana dipindahkan ke Issues oleh tim.
- **Setiap laporan mendapat tanggapan.** Laporan tanpa tanggapan adalah kanal yang mati. Target waktu tanggapan ada di §5.5.

### 5.2 Saluran & peran masing-masing

| Saluran | Peran | Cocok untuk | Bukan untuk |
|---------|-------|-------------|-------------|
| **GitHub Issues (utama)** | Penampung resmi semua laporan. Satu laporan = satu issue, bisa dilacak, diberi label, ditutup dengan referensi commit perbaikan | Bug, permintaan fitur, laporan "aplikasi force close saat X" | Pengguna yang tidak punya/tidak mau punya akun GitHub |
| **Kanal/grup Telegram (pengumuman + diskusi)** | Pengumuman rilis, tanya jawab cepat, laporan awal dari pengguna awam | "Apakah ada yang mengalami hal yang sama?", diskusi, pengumuman | Penyimpanan laporan resmi — laporan penting dari sini **wajib** dipindahkan ke Issues oleh anggota tim (dengan izin pelapor) |
| **Email (cadangan)** | Pintu masuk bagi pengguna tanpa GitHub dan tanpa Telegram | Laporan privat (mis. berisi data sensitif yang tidak boleh tampil publik) | Diskusi panjang; email mudah tenggelam |
| **Form di dalam aplikasi** | Memudahkan pembuatan laporan (bukan pengiriman otomatis) | Mengumpulkan info perangkat + log secara akurat, lalu pengguna memilih mau mengirim lewat GitHub (membuka issue dengan isi terisi) atau menyalin teks laporan | Mengirim laporan diam-diam ke server tim |

Catatan privasi: **tidak ada** pengiriman laporan otomatis, **tidak ada** crash reporter pihak ketiga (Firebase Crashlytics dsb. — selain berbayar/berisiko, itu juga tracking). Bila suatu hari tim ingin crash report otomatis, itu keputusan baru yang butuh persetujuan Malik dan desain terpisah — bukan bagian dari desain ini.

### 5.3 Alur laporan bug dari dalam aplikasi

1. Pengaturan → "Laporkan Masalah" (atau dari dialog error, bila ada: tombol "Laporkan masalah ini").
2. Aplikasi membuka layar laporan berisi:
   - kolom **judul** (wajib, satu baris);
   - kolom **"Apa yang terjadi?"** (wajib);
   - kolom **"Langkah untuk mengulang"** (opsional tapi dianjurkan — template di §5.6);
   - bagian **info perangkat yang akan disertakan** (ditampilkan dulu, dengan centang per baris — pengguna bisa mematikan baris apa pun):
     - versi aplikasi (`version_name` + `version_code`);
     - model perangkat & versi Android;
     - status koneksi saat kejadian (Wi-Fi/data seluler — tanpa SSID, tanpa alamat);
     - mode aplikasi saat kejadian (ytapi / mode cadangan Lokal — relevan karena F2);
   - bagian **log aplikasi** (opsional, mati secara default): pengguna bisa mencentang "sertakan log 5 menit terakhir" — log hanya berisi event aplikasi (bukan isi lagu, bukan data pribadi), dan isinya **ditampilkan** sebelum dikirim supaya pengguna tahu persis apa yang keluar dari HP-nya.
3. Pengguna mengetuk **[Siapkan Laporan]** — aplikasi **tidak** mengirim apa pun. Yang terjadi:
   - bila pengguna memilih GitHub: aplikasi membuka browser ke URL "new issue" GitHub dengan judul & isi sudah terisi (URL `https://github.com/<org>/musictoday-rebuild/issues/new?title=…&body=…`). Pengguna menekan "Submit" sendiri di GitHub, memakai akunnya sendiri;
   - bila pengguna memilih "Salin teks": teks laporan disalin ke clipboard untuk ditempel di Telegram/email;
   - bila pengguna memilih email: aplikasi membuka aplikasi email dengan alamat tujuan & isi sudah terisi.
4. Selesai. Aplikasi menampilkan: "Terima kasih. Laporanmu terkirim lewat <saluran>. Kamu bisa memantau di <tautan>."

Poin penting: karena pengiriman dilakukan oleh pengguna lewat akunnya sendiri, tim **tidak pernah menerima data dari orang yang tidak tahu datanya dikirim**. Tidak ada server penerima laporan yang perlu dijaga, dan tidak ada risiko kebocoran database laporan.

### 5.4 Template laporan bug

Template ini dipakai di tiga tempat: sebagai isi awal form di aplikasi (§5.3), sebagai template issue GitHub (`.github/ISSUE_TEMPLATE/bug_report.md` — dibuat saat implementasi), dan sebagai pesan yang disematkan (pinned) di grup Telegram.

```markdown
## Ringkasan
<!-- Satu kalimat: apa yang rusak? Contoh: "Lagu berhenti sendiri saat layar dimatikan." -->

## Versi aplikasi
<!-- Contoh: 1.0.0 (versionCode 1) — kalau melapor dari aplikasi, bagian ini terisi otomatis -->

## Perangkat
- Model HP:
- Versi Android:
- Koneksi saat kejadian: <!-- Wi-Fi / data seluler / offline -->

## Langkah untuk mengulang
1.
2.
3.

## Yang terjadi
<!-- Apa yang kamu lihat/terjadi? -->

## Yang seharusnya terjadi
<!-- Apa yang kamu harapkan? -->

## Seberapa sering?
<!-- Sekali / kadang-kadang / selalu -->

## Mode
<!-- ytapi (normal) / mode cadangan Lokal — kalau tidak tahu, kosongkan -->

## Log (opsional)
<!-- Tempel log dari aplikasi bila kamu mencentang "sertakan log". Hapus bagian ini bila tidak ada. -->
```

Template permintaan fitur (terpisah, lebih pendek):

```markdown
## Fitur yang diinginkan
<!-- Satu kalimat. -->

## Masalah yang diselesaikan
<!-- Saat ini saya harus ... supaya ... -->

## Apakah kamu bersedia mencoba versi percobaan fitur ini?
<!-- Ya / Tidak -->
```

### 5.5 Alur tanggapan tim (dari laporan masuk sampai ditutup)

| Tahap | Aksi | Target waktu | Penanggung jawab |
|-------|------|--------------|------------------|
| 1. Masuk | Issue dibuat (atau dipindahkan dari chat/email ke Issues oleh tim, dengan tautan ke pesan asal) | — | Pelapor / anggota tim yang memindahkan |
| 2. Dikonfirmasi diterima | Anggota tim membalas: "Terima kasih, sudah kami catat" + label `status: diterima` | ≤ 2×24 jam | Triage (bergiliran) |
| 3. Triage | Label ditambahkan: `jenis: bug/fitur`, `tingkat: kritis/sedang/rendah`, `area: pemutar/pencarian/lirik/perpustakaan/update`, `butuh info` bila laporan kurang lengkap. Duplikat ditutup dengan tautan ke issue asli — tidak dibiarkan menggantung | ≤ 3×24 jam sejak tahap 2 | Triage |
| 4. Perbaikan | Bug kritis (aplikasi tidak bisa dipakai / data hilang / keamanan) masuk antrean rilis perbaikan (PATCH) berikutnya; bug lain masuk milestone versi berikutnya | Kritis: perbaikan dirilis ≤ 7 hari; lainnya: di versi berikutnya | Tim dev |
| 5. Verifikasi | Perbaikan diuji dengan langkah mengulang dari laporan asli; bila tidak bisa diulang, pelapor diminta mencoba versi perbaikan | Sebelum rilis | QA |
| 6. Ditutup | Issue ditutup dengan komentar: "Diperbaiki di vX.Y.Z — silakan perbarui lewat Pengaturan → Periksa Pembaruan" + tautan rilis | Saat rilis perbaikan terbit | Tim dev |
| 7. Bila tidak bisa diperbaiki | Issue ditutup dengan alasan jujur (mis. "keterbatasan API ytapi, di luar kendali kami") — **tidak** dibiarkan terbuka selamanya tanpa kabar | ≤ 14 hari sejak triage | Triage + dev |

Aturan tambahan:

- **Jangan menutup issue tanpa komentar.** Issue yang ditutup diam-diam adalah cara tercepat membunuh kepercayaan pengguna sideload.
- **Satu bug = satu issue.** Laporan "ada tiga bug" dipecah menjadi tiga issue oleh tim triage, supaya masing-masing bisa ditutup terpisah.
- **Label `butuh info` kedaluwarsa:** bila pelapor tidak menjawab permintaan info tambahan dalam 14 hari, issue ditutup dengan komentar "ditutup sementara karena info kurang — silakan buka lagi bila terjadi kembali". Bukan dihapus; riwayatnya tetap ada.
- **Laporan keamanan (mis. dugaan APK palsu, celah keamanan) ditangani di luar antrean biasa:** langsung diteruskan ke Malik, tidak dibahas terbuka di grup chat sampai jelas duduk perkaranya, dan bila terbukti ada APK palsu yang beredar, pengumuman darurat memakai `notice_id` di `version.json` (§4.2) + semua kanal sekaligus.

### 5.6 Kanal pengumuman rilis (supaya pengguna tahu ada versi baru)

Satu rilis diumumkan di **semua** tempat ini, dalam urutan yang sama setiap kali (checklist rilis):

1. GitHub Release terbit (dengan APK + hash + changelog) — ini yang pertama, yang lain merujuk ke sini.
2. `version.json` diperbarui (aplikasi mulai memberi tahu pengguna).
3. Halaman unduhan diperbarui (versi + hash baru).
4. Pesan di kanal Telegram dengan format tetap:

   ```
   🎵 MusicToday v1.1.0 sudah tersedia

   Yang baru:
   • (maksimal 3 butir)
   • …

   Unduh hanya dari halaman resmi:
   https://<organisasi>.github.io/musictoday/
   Ukuran: ±4,0 MB • SHA-256: 9f2c…a1 (lengkap di halaman unduhan)

   Ada masalah? Laporkan di Pengaturan → Laporkan Masalah.
   ```

   Catatan: pesan pengumuman **tidak pernah** melampirkan file APK dan **tidak pernah** menaut langsung ke file APK. Selalu ke halaman unduhan. Ini kebiasaan yang melindungi pengguna: bila suatu hari ada pesan dengan APK terlampir, pengguna yang terbiasa akan curiga — dan benar.
5. Changelog di dalam aplikasi: layar "Tentang" menampilkan riwayat 3 versi terakhir (diambil dari `version.json` + data yang dikompilasi ke aplikasi, supaya tetap terlihat walau offline).

---

## 6. Risiko keamanan — dan mitigasinya

| # | Risiko | Seberapa mungkin | Dampak | Mitigasi dalam desain ini |
|---|--------|------------------|--------|---------------------------|
| R1 | **APK palsu / trojan** — pengguna mengunduh "MusicToday" dari situs acak, berisi malware | Tinggi — ini risiko #1 aplikasi sideload di Indonesia | Sangat tinggi (pencurian data, akun) | Satu kanal resmi (§3, P6); hash SHA-256 di tiga tempat (rilis, `version.json`, halaman unduhan); Android menolak signature berbeda; peringatan di halaman unduhan & dialog update; pengumuman tidak pernah melampirkan APK |
| R2 | **File versi dimanipulasi** (MITM / hosting diretas) → pengguna diarahkan ke APK jahat | Rendah (HTTPS + GitHub) | Tinggi | Hanya HTTPS; hash APK diverifikasi sebelum instalasi; hash yang sama diumumkan di kanal kedua; Android menolak signature berbeda — penyerang harus sekaligus menguasai GitHub, kanal chat, DAN keystore untuk lolos semua lapisan |
| R3 | **Akun GitHub maintainer diretas** | Sedang | Tinggi | 2FA wajib; hash diumumkan di kanal kedua; rencana respons di §4.7; pencabutan rilis + `notice_id` darurat |
| R4 | **Keystore hilang / bocor** | Rendah bila K5 dipatuhi | Katastropik (update menimpa mustahil selamanya / APK palsu yang lolos signature) | K1–K5 di `docs/RELEASE.md` (cadangan sebelum rilis pertama, hanya Malik yang pegang password); `signing_cert_sha256` di `version.json` membuat pergantian kunci terdeteksi |
| R5 | **Pengguna mengaktifkan "instal dari sumber tidak dikenal" secara permanen** lalu memasang APK lain | Sedang | Tinggi | Dialog update & halaman unduhan mengingatkan untuk mengaktifkan izin hanya untuk aplikasi ini (Android 8+ mengizinkan per-aplikasi); edukasi singkat di halaman unduhan, bukan ceramah panjang |
| R6 | **Cek update membocorkan data pengguna** | — (risiko desain, bukan serangan) | Sedang | Desain P2: satu GET anonim, tanpa ID, tanpa analytics, tanpa log server milik tim; cek otomatis mati secara default |
| R7 | **Laporan bug berisi data sensitif** (pengguna menempel log yang berisi token / info pribadi) | Sedang | Sedang | Log tidak otomatis; isinya ditampilkan sebelum dikirim; template mengingatkan untuk menghapus data pribadi; tim triage menyunting/menghapus data sensitif yang terlanjur terkirim di issue publik |
| R8 | **Kanal chat dipalsukan** (grup/kanal Telegram tiruan dengan nama sama) | Sedang–tinggi | Tinggi | Hanya ada satu kanal resmi; tautannya hanya disebarkan lewat halaman unduhan & README repo — tidak pernah lewat pesan berantai; pengumuman resmi selalu menaut ke halaman unduhan, bukan ke file |
| R9 | **Pengguna tidak pernah update** (versi lama dengan bug keamanan tetap dipakai) | Tinggi | Sedang | `min_supported_version_code` + peringatan kedaluwarsa; pengumuman di semua kanal; tapi tidak ada pemaksaan — aplikasi tidak pernah mengunci pengguna dari musiknya |

---

## 7. Keputusan yang masih butuh Malik (di luar desain ini)

Desain ini sengaja **tidak** memutuskan hal-hal berikut — semuanya sudah tercatat sebagai keputusan terbuka di repo, dan kanal update tidak boleh dibangun di atas asumsi tentangnya:

| Keputusan | Status di repo | Dampak bila belum diputuskan |
|-----------|---------------|------------------------------|
| Keystore K1–K6 (`docs/RELEASE.md`) | Menunggu Malik | Tanpa keystore: tidak ada APK rilis, tidak ada `signing_cert_sha256`, kanal update tidak bisa diuji ujung-ke-ujung. **Pemblokir terbesar desain ini.** |
| N6 — APK ≤5 MB: arm64-only vs split per ABI | Menunggu Malik | Menentukan apakah `version.json` butuh kolom APK per ABI, dan apakah halaman unduhan butuh dua tombol |
| Nama & alamat kanal resmi (organisasi GitHub, nama kanal Telegram, alamat email) | Belum ada | Placeholder `<org>` / `<organisasi>` di dokumen ini harus diganti nilai nyata sebelum implementasi |
| Akun GitHub mana yang menjadi pemilik repo rilis | Belum diputuskan | Menentukan siapa yang memegang 2FA & akses rilis; terkait langsung dengan R3 |
| Apakah F-Droid ditargetkan, dan kapan | Rencana pasca-v1.0.0 (§3, opsi D) | Tidak memblokir v1.0.0 |

---

## 8. Urutan implementasi yang disarankan (bukan implementasi — hanya urutan)

1. Malik memutuskan K1–K6 + nama kanal resmi (§7).
2. Buat repo rilis publik + aktifkan GitHub Pages + tulis `version.json` pertama (isinya menunjuk v1.0.0).
3. Buat halaman unduhan statis (§4.5) + template issue GitHub (§5.4).
4. Implementasikan cek update di aplikasi (§4.3) + layar "Laporkan Masalah" (§5.3) — keduanya memanggil kode Rust yang sudah ada untuk HTTP (tanpa dependensi baru) dan memakai URL resmi sebagai konstanta.
5. Uji ujung-ke-ujung: pasang v1.0.0 → terbitkan v1.0.1 dummy → pastikan dialog muncul, hash diverifikasi, pemasangan menimpa berhasil, dan laporan bug terkirim lewat GitHub.
6. Umumkan kanal resmi di README + halaman unduhan + kanal Telegram (sekali, dan jangan diubah-ubah).

---

## 9. Ringkasan

- **Distribusi:** GitHub Releases (APK + hash + changelog) + `version.json` di GitHub Pages sebagai satu sumber kebenaran versi. Halaman unduhan statis sebagai pintu ramah-pengguna. Telegram hanya untuk pengumuman & diskusi — tidak pernah untuk mengunduh APK.
- **Cek update:** satu GET anonim ke `version.json`, manual sebagai default, otomatis opsional (mati secara default, sekali sehari, Wi-Fi saja). Tanpa tracking dalam bentuk apa pun. APK diverifikasi SHA-256 sebelum pemasangan; Android memverifikasi signature sebagai lapisan kedua.
- **Umpan balik:** GitHub Issues sebagai penampung resmi; form di aplikasi hanya *menyiapkan* laporan (pengguna yang mengirim lewat akunnya sendiri); template bug & fitur baku; setiap laporan mendapat tanggapan ≤ 2×24 jam dan ditutup dengan komentar yang merujuk versi perbaikan.
- **Keamanan:** risiko terbesar adalah APK palsu — dilawan dengan satu kanal resmi, hash di tiga tempat, signature Android, dan kebiasaan pengumuman yang tidak pernah melampirkan APK.
- **Biaya:** Rp0. Tidak ada layanan berbayar, tidak ada server yang dijaga.
- **Pemblokir:** keputusan keystore K1–K6 dan nama kanal resmi dari Malik — tanpa itu kanal update tidak bisa diuji ujung-ke-ujung.
