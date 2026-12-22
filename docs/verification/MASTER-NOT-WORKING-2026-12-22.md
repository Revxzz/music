# DAFTAR MASTER — "Dilaporkan Selesai tapi Ternyata Tidak Bekerja"

**Worker:** G4 (paket verifikasi klaim lama), gelombang 50 agent
**Tanggal:** 2026-12-22 ~13:00 WIB
**Sumber:** verifikasi mandiri G4 atas klaim build/CI/ukuran
(`docs/verification/claims-build-size-2026-12-22.md`) + temuan lama yang
tercatat di LEDGER/docs dan masih berlaku pada HEAD saat ini.
**Status bagian G1–G3: MENUNGGU.** Laporan worker G1–G3 belum masuk ke
koordinator saat dokumen ini ditulis — bagian itu draf kosong di bawah dan
harus digabungkan begitu laporan mereka tiba. Jangan anggap daftar ini
lengkap sebelum G1–G3 masuk.

## Cara membaca

- Setiap entri: apa yang dilaporkan selesai, apa bukti yang membantahnya,
  grade tangga bukti saat ini, dan apa yang harus terjadi supaya entri ini
  bisa dicoret.
- **Aturan daftar ini:** satu entri dicoret hanya bila bukti L3/L4 yang
  baru muncul (tes/CI/perangkat), bukan bila ada yang menulis dokumen baru
  tentangnya.

## Bagian G4 — build/CI/ukuran (terverifikasi G4, 2026-12-22)

### M1 — Perbaikan crash-on-launch APK v3 (JNA 5.17.0) — BELUM TERBUKTI SAMA SEKALI

- **Dilaporkan:** commit d55c116 — JNA 5.16.0 → 5.17.0@aar memperbaiki crash
  saat buka (SIGSEGV JNI_OnLoad, Android 15 page size 16 KB, upstream #1647).
- **Kenyataan:** hanya tertulis di `app/build.gradle.kts` (L1). AAR 5.17.0
  memang ada di Maven Central (HTTP 200, dicek G4). Tapi **belum ada APK
  yang memuat 5.17.0** — build ceb2e1a2 gagal di resolusi KSP sebelum
  kompilasi; run #15 belum selesai. Diagnosis SIGSEGV sendiri hanya dugaan:
  tidak ada logcat, tidak ada info HP Malik, semua cek statis lolos.
- **Untuk mencoret:** run #15 hijau + APK baru diverifikasi memuat dispatch
  lib 5.17.0 + **aplikasi dibuka di perangkat Malik tanpa crash**.

### M2 — Perbaikan "tidak ada gambar" (Coil network fetcher) — BELUM ADA DI APK

- **Dilaporkan:** commit e819a4b — tambah `coil-network-okhttp:3.0.4` +
  placeholder/error di 9 call site; diagnosis benar (dex v3: 0 refs
  `coil3/network`).
- **Kenyataan:** kode tertulis (L1), dependensi HTTP 200. **Belum ada APK
  yang memuatnya** (alasan sama seperti M1). Gambar tampil di perangkat
  belum pernah terlihat oleh siapa pun.
- **Untuk mencoret:** APK baru dari CI hijau + tangkapan layar/laporan Malik
  gambar tampil.

### M3 — Perbaikan resolusi plugin KSP 7e06948 — EFEKTIVITAS BELUM TERBUKTI

- **Dilaporkan:** settings.gradle.kts portal-first + mirror Google Central
  memperbaiki kegagalan resolve KSP 2.1.0-1.0.29 (run 50949295999 gagal 2x).
- **Kenyataan:** settings tertulis (L1); artefak KSP HTTP 200 di mirror
  (dicek G4, L2 untuk premis). Efektivitas **menunggu run #15** — dicek
  12:36 WIB masih `in_progress`, step 7 (tempat KSP dulu gagal) belum mulai.
- **Untuk mencoret:** run #15 mencapai step 7 tanpa error KSP (atau gagal
  dengan error lain yang membuktikan KSP sudah lolos).

### M4 — "Unit test lolos semua" (pesan ke Malik 09:36 WIB) — KLAIM PALSU

- **Dilaporkan:** unit test lolos semua.
- **Kenyataan:** step "Unit tests" memakai `continue-on-error: true` —
  status "success" tidak pernah membuktikan apa pun. Fakta: run 50931044121
  **0 tes dieksekusi** (kompilasi tes gagal); run 50933865595 **13 tes gagal**
  (EntityTest 2, HomeViewModelTest 5, LibraryViewModelTest 6); run #15 sudah
  mencatat **1 kegagalan** (`LibraryViewModelTest.init_gagalMemuat_errorBukanCrash`,
  12:33 WIB). Koreksi sudah dikirim ke Malik.
- **Untuk mencoret:** log lengkap step 6 run yang hijau dibaca via Chrome
  Malik dan menunjukkan 0 gagal — bukan status step.

### M5 — "Risiko crash UnsatisfiedLinkError tertutup" (fix JNA AAR) — PERILAKU GAGAL

- **Dilaporkan:** LEDGER e651220 — `libjnidispatch.so` ada di kedua APK v3,
  risiko crash di panggilan pertama ke Rust core tertutup.
- **Kenyataan:** file memang ada (L3 — 168.328/126.496 B, persis isi AAR
  5.16.0). Tapi APK v3 **crash langsung saat dibuka tanpa layar apa pun**
  (laporan Malik 08:03–08:11 WIB). File ada ≠ aplikasi jalan. Klaim perilaku
  ini **terbantah di perangkat**.
- **Untuk mencoret:** aplikasi versi baru dibuka di perangkat dan panggilan
  Rust pertama berhasil (bukan sekadar file ada di APK).

### M6 — R8 aman (tidak buang class aplikasi/UniFFI) — TIDAK PERNAH DIPERIKSA

- **Dilaporkan (implisit):** R8 aktif + keep rules divalidasi vs kode.
- **Kenyataan:** `mapping.txt`/`usage.txt` tidak pernah di-upload workflow;
  tidak ada yang memeriksa `usage.txt`. Smoke test perangkat
  (PERF-R8-CONFIG §8.2 A–F) 0 dijalankan. R8 terbukti mengecilkan dex,
  belum terbukti aman.
- **Untuk mencoret:** mapping/usage dari build CI dibaca dan menunjukkan
  tidak ada `com.musictoday.**` / `uniffi.musictoday_core.**` terbuang +
  smoke test perangkat lolos.

### M7 — "Unit tests success" di CI = tes lolos — MENYESATKAN (pola, bukan satu commit)

- **Dilaporkan (berulang):** step Unit tests "success" di run #4, #5, #6,
  50923301151, 50931044121, 50933865595, 50949295999.
- **Kenyataan:** `continue-on-error: true` di workflow membuat status step
  selalu "success". Dua kali terbukti menipu: run 50931044121 (0 tes
  dieksekusi) dan run 50933865595 (13 gagal + macet). Setiap laporan lama
  yang mengutip status step ini sebagai bukti tes lolos adalah tidak valid.
- **Untuk mencoret:** workflow diubah (hapus `continue-on-error` pada step
  tes, atau log dibaca per run) — keputusan koordinator; G4 tidak mengubah
  workflow.

### M8 — Penyebab gagal KSP = Maven Central 429 — DITUDUH TANPA BUKTI

- **Dilaporkan:** dugaan terkuat — Central membatasi (429) runner GitHub Actions.
- **Kenyataan:** log lengkap attempt #1 dan #2: 0 "Caused by", 0 "429"/
  timeout/TLS. Penyebab transport tidak bisa dibuktikan dari log (LEDGER
  sendiri mengakui). Bila run #15 gagal dengan error KSP yang sama, dugaan
  ini gugur dan penyebabnya bukan Central.
- **Untuk mencoret:** log `--info` yang menunjukkan 429 nyata, atau run #15
  hijau (yang membuktikan urutan repo baru menyelesaikan masalah — tetap
  tidak membuktikan 429 adalah penyebab lama).

### M9 — Perbaikan 13 tes + hang (65b5f11) — BELUM TERBUKTI

- **Dilaporkan:** 5 bug aplikasi HomeViewModel + 8 tes salah diperbaiki,
  hang tearDown diperbaiki; tidak ada assertion dilemahkan.
- **Kenyataan:** diff diverifikasi koordinator (L1). Eksekusi hanya bisa
  dibuktikan CI — run #15 belum selesai, dan run #15 sudah mencatat 1
  kegagalan LibraryViewModelTest (kelas yang sama dengan 6 tes yang
  "diperbaiki").
- **Untuk mencoret:** log lengkap run #15 (atau run berikutnya) menunjukkan
  ke-13 tes itu lolos.

### M10 — JNA trim hemat ~714 KB — ESTIMASI YANG KINI NO-OP

- **Dilaporkan:** d9cbe49 — buang 7 file platform tak terpakai, hemat ~714 KB/APK.
- **Kenyataan:** angka adalah estimasi byte dibuang, bukan build nyata.
  Pasca-AAR, `excludes` di build.gradle.kts diakui no-op (komentar di file).
  Efek bersih JNA di v3 vs v1 justru **+168/+126 KB** (dispatch lib masuk).
- **Untuk mencoret:** tidak perlu dicoret sebagai "perbaikan" — cukup dicatat
  bahwa klaim hematnya tidak berlaku lagi; entri ini dipertahankan sebagai
  pengingat jangan mengutip angka 714 KB.

### M11 — Target ≤ 5 MB "hampir tercapai" / "bisa dicapai dengan optimasi" — TIDAK

- **Dilaporkan (nada di beberapa doc awal):** target ≤ 5 MB masih mungkin
  dengan R8 + strip + JNA + split ABI.
- **Kenyataan:** v3 = 11.085.727 / 9.669.005 B (2,11×/1,84× target).
  Dex terkompresi saja 6.562.603 B = 1,25× target. Verdict jujur tim
  ("TIDAK tercapai bahkan bila semua optimasi berhasil") sudah benar.
  Perlu keputusan Malik — bukan putaran optimasi lagi.
- **Untuk mencoret:** keputusan Malik (revisi target / audit dependensi /
  arsitektur ulang) + APK yang memenuhi target baru itu.

### M12 — Cold start < 2 s / RAM < 100 MB — BELUM PERNAH DIUKUR

- **Dilaporkan:** pekerjaan cold start dikerjakan (`reportFullyDrawn()`,
  stempel Log.d).
- **Kenyataan:** LEDGER jujur — semua angka BELUM TERUKUR, tidak ada perangkat.
  Bukan klaim palsu, tapi sering dikutip seolah target sudah dekat.
  Masuk daftar ini supaya tidak ada yang mengutipnya sebagai selesai.
- **Untuk mencoret:** pengukuran nyata di perangkat (cold start + PSS RAM).

### M13 — Angka "Kelas total 14.393" di audit dex (B3/DEX-AUDIT) — SALAH HITUNG, KECIL

- **Dilaporkan:** APK v3 punya 14.393 kelas total.
- **Kenyataan (hitung ulang G4 dari `class_defs`):** class terdefinisi
  **12.426** (10.432 + 1.994). 14.393 adalah jumlah `type_ids` (tipe yang
  dirujuk, termasuk yang tidak didefinisikan di dex). Kesimpulan Guava
  (254 kelas) tidak berubah — hanya angka totalnya yang salah.
- **Untuk mencoret:** koreksi angka di GUAVA-AUDIT-V3.md (tugas dokumentasi
  kecil; bukan blokir).

### M14 — APK v3 "dikirim ke Malik" = selesai — TERKIRIM, TAPI RUSAK

- **Dilaporkan:** APK perbaikan (run 50931044121) dikirim ke Malik 07:10 WIB.
- **Kenyataan:** terkirim (L3 — file + SHA cocok), tapi crash saat dibuka
  dan tidak ada gambar (laporan Malik 08:03–08:11 WIB). Pengiriman ≠
  berfungsi. Perbaikan (M1, M2) belum ada di APK mana pun.
- **Untuk mencoret:** APK baru yang dibuka normal di perangkat Malik.

## Bagian G1 — [MENUNGGU LAPORAN]

*Belum ada laporan masuk saat G4 bekerja (2026-12-22 ~13:00 WIB).
Koordinator: tempel temuan G1 di sini begitu diterima, dengan grade L1–L4
dan bukti masing-masing. Jangan hapus penanda ini sebelum terisi.*

## Bagian G2 — [MENUNGGU LAPORAN]

*Belum ada laporan masuk saat G4 bekerja (2026-12-22 ~13:00 WIB).
Koordinator: tempel temuan G2 di sini begitu diterima, dengan grade L1–L4
dan bukti masing-masing. Jangan hapus penanda ini sebelum terisi.*

## Bagian G3 — [MENUNGGU LAPORAN]

*Belum ada laporan masuk saat G4 bekerja (2026-12-22 ~13:00 WIB).
Koordinator: tempel temuan G3 di sini begitu diterima, dengan grade L1–L4
dan bukti masing-masing. Jangan hapus penanda ini sebelum terisi.*

## Yang SUDAH terverifikasi dan TIDAK masuk daftar ini

(Biar daftar master tidak menelan yang benar — pemisah hijau/merah sesuai skill.)

- Workflow CI menghasilkan APK split per ABI (run #6, 50926788960, 50931044121) — L3.
- R8 mengecilkan dex 11 → 2 file, stored −55%, compressed −50% — L3.
- Strip `.so` (3.780.896 / 2.413.320 B, `stripped`) — L3.
- `libjnidispatch.so` (5.16.0) ada di kedua APK v3 — L3 (file).
- Ukuran v1, R8, v3 per ABI — L3, angka LEDGER cocok dengan pengukuran ulang G4.
- Target ≤ 5 MB GAGAL — verdict jujur, terverifikasi (bukan klaim palsu).
- Audit Guava 254 kelas pasca-R8 — L3 (hitung ulang G4 cocok persis).
- versionCode 1 kedua APK — L3.
