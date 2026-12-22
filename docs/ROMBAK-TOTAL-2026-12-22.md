# Rombak total — gelombang 2026-12-22

Dokumen gelombang. Faktual dan jujur; tidak ada klaim hasil yang belum ada.
Base: `48da0bd` (= GitHub `76d46257`), branch `plan/rebuild-2026-12-20`.
Penulis: worker H4 (dokumentasi/LEDGER), worktree `wave/h4`.

## 1. Latar: v4 tetap crash

- Run #22 (CI `50996028467`, commit `76d46257`) **SUCCESS**. Tes Kotlin
  0 FAILED — terverifikasi koordinator dari raw job log (420 baris):
  `BUILD SUCCESSFUL`, R8 jalan tanpa error `coil3.PlatformContext`.
- Artefak `musictoday-debug-apks` 16.986.189 B, sha256
  `ab84059aefd32d0b4b3284b1fc77589cce3e4d3ef66bdac3d76793a8b726d23c`
  (cocok, tidak kedaluwarsa). APK v4 dikirim ke Malik 20:20 WIB:
  arm64 ~10,6 MB, armv7 ~9,3 MB; `libjnidispatch.so` ada di keduanya
  (arm64 176.520 B, konsisten dengan JNA 5.17.0); `libmusictoday_core.so`
  cocok persis dengan .so hasil rebuild (arm64 3.793.576 B,
  armv7 2.424.744 B, 91 simbol ffi).
- Malik lapor **20:37 WIB: v4 TETAP crash saat dibuka** — tanpa layar,
  seperti v3. Ini kabar terpenting gelombang ini: CI hijau + tes 0 gagal
  **tidak** berarti aplikasi bisa dibuka. Crash-nya bukan (hanya) jalur
  native-load, karena semua perbaikan jalur itu sudah ada di v4 (lihat §2).
- Yang masih hilang dan sudah diminta 20:37 WIB: **logcat, model HP,
  versi Android, dan ukuran page size perangkat Malik**. Tanpa itu akar
  crash v4 **belum terbukti**; diagnosis apa pun sebelum logcat ada
  adalah hipotesis. Jangan ada worker yang mencatat "akar crash terbukti"
  tanpa logcat atau reproduksi di perangkat.

## 2. Yang sudah diperbaiki sebelumnya (jangan diulang tanpa alasan baru)

Sumber: LEDGER.md bagian "Crash saat buka + tidak ada gambar (APK v3)"
dan bagian run #21. Ringkasnya:

1. **JNA 5.16.0 → 5.17.0@aar** (commit `d55c116`). Hipotesis awal:
   SIGSEGV di `JNI_OnLoad` pada Android 15 page size 16 KB (upstream
   issue #1647). Hipotesis ini **tidak terbukti** — HP Malik belum
   dikonfirmasi Android 15 + 16 KB — dan v4 yang sudah memakai 5.17.0
   tetap crash, jadi JNA saja bukan (satu-satunya) penyebab.
2. **`createSharedCore()` catch `Throwable` + degraded mode**
   (commit `d55c116`). Sebelumnya hanya `catch (Exception)` dan fallback
   `MusicToday()` berada di luar try, sehingga `UnsatisfiedLinkError`
   dkk. (subclass `Error`) lolos dan membunuh launch. Sekarang core
   nullable (`sharedCore`, `isCoreAvailable`) dengan
   `UnavailableMusicRepository` / `AudioSource` / `DownloadUrlProvider`
   yang melempar `IllegalStateException` berbahasa Indonesia; `onCreate()`
   membungkus akuisisi core dalam try/catch `Throwable`.
3. **`MediaSession.Builder.build()` dibungkus try/catch**
   (commit `d55c116`). `ExoPlayer.Builder.build()` di `getEngine`
   sengaja TIDAK diubah (membuatnya nullable merembet ke NavGraph +
   semua ViewModel; tidak bisa dibuktikan aman) — kandidat yang masih
   terbuka untuk gelombang ini.
4. **Gambar: `coil-network-okhttp:3.0.4` + placeholder di 9 call site**
   (commit `e819a4b`). Sebelumnya proyek hanya depend
   `coil-compose:3.0.4` tanpa network fetcher (0 refs `coil3/network`
   di dex), sehingga semua cover art remote gagal diam-diam. Ikon
   launcher bukan rusak (ada di 5 densitas; desainnya saja generik).
5. **R8: `-dontwarn java.awt.**` + `-dontwarn coil3.PlatformContext`**
   (commit `a4e7596`). `PlatformContext` adalah typealias untuk
   `android.content.Context` — tidak ada file `.class`-nya di AAR
   `coil-core-android`; hanya `PlatformContextKt.class`.
6. **5 tes `PlayerViewModelTest` run #21** (commit `545b045` +
   `48da0bd`): 4 bug tes (repo instance salah, `stopCalls` 1→2) dan
   1 bug aplikasi (kolektor I2 menimpa error muat lagu).
7. **Hang `runTest`** (commit `cd18f73` / `f031329` / `897ec6e` /
   `ea81abb`): position watcher `while(true)+delay(500)` di
   `PlayerViewModel` menjebak `advanceUntilIdleOr`; terbukti hilang
   di run #21 (tes jalan penuh 2m35s tanpa hang).

## 3. Pembagian tugas 50 worker (kelompok A–H)

Satu gelombang datar, 50 worker, masing-masing worktree sendiri
(`wave/<id>`), commit lokal, **jangan push**. Rincian tugas per worker
ditetapkan koordinator dan **tidak ada di base ini** — dokumen ini
tidak mengarangnya. Yang diketahui H4:

- Kelompok H mencakup worker h2, h3, h4, h5 (branch `wave/h2`,
  `wave/h3`, `wave/h4`, `wave/h5` sudah ada saat dokumen ini ditulis).
- H4 = dokumentasi gelombang ini (LEDGER.md + dokumen ini +
  `docs/ledger-wave/h4.md`).
- Tugas dan status worker lain (termasuk H2/H3/H5 dan kelompok A–G)
  **di luar kewenangan H4**; koordinator melengkapi LEDGER.md bagian
  "Gelombang rombak total 2026-12-22" setelah tiap worker lapor
  (commit hash + level bukti L1–L4).

Aturan gelombang (dari instruksi koordinator, berlaku untuk semua worker):

- JANGAN sentuh `.github/workflows/*`.
- JANGAN commit file `.so` (disertakan terpisah lewat browser Malik).
- JANGAN ubah base URL `https://yt.apime.cyou` (ytapi tetap jalur utama;
  lokal hanya fallback home/search — ruling F2).
- JANGAN lemahkan tes.
- Diff kecil; jangan reformat baris tak terkait.
- Perubahan perilaku produksi: justifikasi di commit message + fragment
  `docs/ledger-wave/<id>.md`.

## 4. Yang masih butuh CI / perangkat (belum terbukti)

Tidak ada satu pun butir di bawah ini boleh dicatat sebagai selesai
tanpa buktinya:

1. **Kompilasi Kotlin + tes tiap commit worker** — hanya bisa dibuktikan
   CI. Gradle tidak bisa jalan di VM ini (blocker socket Java→Java,
   temuan 2026-12-21); tidak ada `kotlinc` lokal. Laporan worker yang
   berbunyi "kompilasi lolos" tanpa run CI adalah klaim, bukan bukti.
2. **APK hasil CI dibuka di perangkat Malik tanpa crash** — satu-satunya
   bukti akhir gelombang ini. Bila masih crash: logcat + model HP +
   versi Android wajib dilampirkan, bukan ditebak.
3. **Rust: `cargo test` tetap 142 passed / 0 failed / 20 ignored**
   bila ada worker menyentuh Rust (dijalankan lokal, bukan CI).
4. **Ukuran APK** — target ≤5 MB per ABI sudah diputuskan tidak
   tercapai (verdict "optimasi gila" 06:25 WIB; v4 arm64 ~10,6 MB,
   armv7 ~9,3 MB). Gelombang ini tidak mengubah target itu; keputusan
   target tetap menunggu Malik.
5. **Keputusan terbuka yang tetap menunggu Malik** (tidak berubah oleh
   gelombang ini): S-01 TLS pinning, keystore K1–K6, ruling Hilt (N7),
   7 pertanyaan di `docs/API-OWN-DESIGN.md` §9, jadwal hibernasi VPS
   Boxd, hasil Gate 0 di VPS.

## 5. Cara membaca status gelombang

- LEDGER.md bagian "Gelombang rombak total 2026-12-22" adalah sumber
  status resmi; koordinator yang melengkapinya.
- Level bukti: L1 = klaim tanpa bukti; L2 = dibaca/ditelusur di kode;
  L3 = terbukti lewat CI (log mentah); L4 = terbukti di perangkat Malik.
  Crash-saat-buka hanya bisa L4.
- Bila dokumen ini dan LEDGER berbeda, LEDGER yang berlaku; H4 yang
  memperbarui keduanya bila ada koreksi.
