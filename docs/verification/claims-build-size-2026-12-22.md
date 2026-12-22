# Verifikasi Klaim Lama — Build/CI/Ukuran APK

**Worker:** G4 (paket verifikasi klaim lama), gelombang 50 agent
**Tanggal:** 2026-12-22 ~12:41–13:00 WIB
**Repo lokal:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
**HEAD saat verifikasi:** `ddfdd51` (di atas `eb97e89` — commit perbaikan KSP;
GitHub `7e06948f571ca74084c5f618929d0ba4a53aa2a8`, isi sama, hash berbeda karena push via connector)
**Metode:** skill `verify-delegated-claims` — tangga bukti L1 tertulis, L2 terkompilasi,
L3 tereksekusi, L4 terhubung/wired. Semua pengecekan dijalankan sendiri oleh G4 di sesi ini,
bukan meneruskan klaim worker lain.

## Batasan yang jujur (baca dulu)

- **Gradle rusak di VM ini** (socket Java→Java loopback, diagnosis 2026-12-21 03:15 WIB).
  Kompilasi Kotlin **tidak bisa** dibuktikan lokal; satu-satunya bukti kompilasi adalah CI.
- **CI run #15 (50981375045, commit 7e06948) sedang jalan** saat dokumen ini ditulis
  (dicek 12:36 WIB: `in_progress`, step 6 "Unit tests", step 7 belum mulai).
  Run ini **JANGAN disentuh**; semua klaim yang bergantung padanya berstatus
  MENUNGGU di bawah, bukan lolos.
- **Tidak ada perangkat Android** di tangan G4. Klaim perilaku runtime (crash,
  gambar tampil, cold start, RAM) tidak bisa naik di atas L1 tanpa perangkat/logcat.
- File APK yang diperiksa langsung: `~/workspace/musictoday-apk/v3/`
  (`app-arm64-v8a-debug.apk`, `app-armeabi-v7a-debug.apk`, `output-metadata.json`) —
  artifact run **50931044121** (commit 7739b27), SHA zip `a1e3ab0c…` cocok (LEDGER e651220).
  SHA-256 file (diukur G4): arm64 `c99e4e1eb6b9ef391e5b6c4e3cd4f8c4aec0999067040827f7a06654bc320c3a`,
  armv7 `09cb3d2da1bbe992bfcd79b7ee1c081ce0e19c6f6835c626d118a1962742467c`.

## Ringkasan

| # | Klaim | Grade | Satu baris bukti |
|---|---|---|---|
| B1 | Workflow CI build APK debug split per ABI | **L3** | Run #6, 50926788960, 50931044121 masing-masing hasilkan 2 APK |
| B2 | R8 minify+shrinkResources aktif di debug | **L3** | Dex v3: 11 file → 2 file; stored 33.867.300 → 15.255.144 B; compressed 13.255.134 → 6.562.603 B (diukur ulang G4) |
| B3 | Strip `.so` Rust (cbb74ad) | **L3** | `strip = true` di Cargo.toml; `file` → `stripped` kedua ABI; ukuran di APK = ukuran di `core/jniLibs` byte-per-byte |
| B4 | Split ABI (keputusan N6) | **L3** | `splits.abi` di build.gradle.kts + `output-metadata.json` ONE_OF_MANY per ABI + 2 APK v3 |
| B5 | JNA 5.16.0@aar → `libjnidispatch.so` ada di APK | **L3** (file) / **L1** (perilaku) | Ada di kedua APK v3, 168.328/126.496 B — persis isi AAR 5.16.0. Tapi APK v3 tetap **crash saat dibuka** (laporan Malik 08:03 WIB) → klaim "risiko crash tertutup" GAGAL di perangkat |
| B6 | JNA 5.17.0@aar perbaiki crash-on-launch (d55c116) | **L1** | Hanya tertulis di build.gradle.kts; AAR HTTP 200 di Central (dicek G4). Belum ada APK apa pun yang memuatnya |
| B7 | Perbaikan KSP 7e06948 (portal-first + mirror Google) | **L1** (fix) / **L2** (premis) / MENUNGGU (efek) | Settings tertulis; artefak KSP HTTP 200 di mirror (dicek G4) & portal (303 = redirect normal). Efektivitas belum terbukti — run #15 masih jalan, step 7 belum mulai |
| B8 | Penyebab gagal KSP = Maven Central 429 | **L1** (dugaan, tak terbukti) | Log lengkap 0 "Caused by", 0 "429"/timeout/TLS (LEDGER sendiri mengakui). Alternatif belum disingkirkan |
| B9 | Coil network fetcher perbaiki "tidak ada gambar" (e819a4b) | **L1** | Kode tertulis; `coil-network-okhttp:3.0.4` HTTP 200. Belum ada APK yang memuatnya |
| B10 | Ukuran APK v1: arm64 20.567.273 B, armv7 18.789.097 B | **L3** | Diukur Task 6, SHA tercatat di SIZE-BEFORE-AFTER.md (file v1 ada di `musictoday-apk/extracted/`) |
| B11 | Ukuran APK R8 (run 50926788960): 10.905.018 / 9.537.446 B | **L3** | Zip SHA `03755be7…` cocok (LEDGER ebfc85f); angka konsisten dengan v3 + selisih dispatch lib |
| B12 | Ukuran APK v3: 11.085.727 / 9.669.005 B | **L3** | Diukur langsung G4 dari file; cocok persis dengan LEDGER e651220 |
| B13 | Target ≤ 5 MB per ABI | **GAGAL, terverifikasi** | v1 ~3,9×/3,6× target; v3 ~2,11×/1,84× target. Dex terkompresi saja (6.562.603 B) sudah 1,25× target |
| B14 | "Unit test lolos semua" (pesan ke Malik 09:36 WIB) | **GAGAL — klaim palsu, sudah dikoreksi** | Step 6 `continue-on-error`; run 50931044121: 0 tes dieksekusi; run 50933865595: 13 gagal; run #15: 1 gagal tercatat 12:33 WIB |
| B15 | Perbaikan 13 tes + hang (65b5f11) | **L1** | Diff dibaca koordinator; kompilasi/eksekusi hanya bisa dibuktikan run #15 (belum selesai) |
| B16 | Audit Guava pasca-R8 (B3): 254 kelas / 77.352 B kode | **L3** (kelas) / **L1** (byte kode) | G4 hitung ulang dari `class_defs` dex: **254 kelas Guava — cocok persis**. Byte kode 77.352 B tidak dihitung ulang G4 |
| B17 | R8 tidak buang class `com.musictoday.**` / `uniffi.**` | **L1** (tak terbukti) | `mapping.txt`/`usage.txt` tidak pernah di-upload workflow; tidak ada yang memeriksa. Smoke test R8 (§8.2 PERF-R8-CONFIG) 0 dijalankan |
| B18 | JNA trim hemat ~714 KB (d9cbe49) | **L1** (estimasi, kini no-op) | `excludes` di build.gradle.kts kini diakui no-op pasca-AAR; angka adalah estimasi byte dibuang, bukan build nyata |
| B19 | versionCode 1 kedua APK (P3 §5.2) | **L3** | `output-metadata.json` v3: versionCode 1, versionName 1.0.0, kedua ABI |
| B20 | Cold start < 2 s / RAM < 100 MB | **L1** (belum terukur) | Tidak ada perangkat; tidak ada angka |

## Detail per klaim

### B1 — Workflow CI build APK debug split per ABI — L3

- `.github/workflows/android.yml`: `on push` branch `plan/rebuild-2026-12-20`,
  step "Unit tests" (`continue-on-error: true`), step "Build debug APK"
  (`:app:assembleDebug`), upload artifact `musictoday-debug-apks`.
- Bukti eksekusi: run #6 (50819900172) sukses; run 50926788960 sukses
  (artifact 16.831.391 B); run 50931044121 sukses (artifact 16.920.293 B).
  Ketiganya menghasilkan 2 APK per ABI.
- Catatan: file workflow **tidak diubah** gelombang ini (aturan keras G4);
  isinya dibaca, bukan disentuh.

### B2 — R8 minify+shrinkResources aktif di debug — L3

- `app/build.gradle.kts` blok `debug`: `isMinifyEnabled = true`,
  `isShrinkResources = true`; `release` tetap `false` (keystore K1–K6 terbuka).
- Bukti di APK v3 (diukur ulang G4 dengan `unzip -l` + Python `zipfile`):
  dex 11 file → 2 file; stored 33.867.300 → **15.255.144 B**;
  compressed 13.255.134 → **6.562.603 B**; `resources.arsc` 606.780 → 335.804 B.
  Semua angka cocok dengan LEDGER ebfc85f.
- Yang belum terbukti: apakah R8 membuang class yang dibutuhkan (B17);
  mapping tidak tersedia.

### B3 — Strip `.so` Rust — L3

- `core/Cargo.toml` `[profile.release] strip = true`.
- `file core/jniLibs/*/*.so` (dijalankan G4): keduanya `stripped`.
- Ukuran di repo = ukuran di APK v3 byte-per-byte: arm64 3.780.896 B,
  armv7 2.413.320 B. Klaim cbb74ad (5.759.288 → 3.780.896; 3.981.108 → 2.413.320)
  konsisten dengan file saat ini.
- Catatan: `.so` di repo adalah hasil rebuild commit cbb74ad (21 Des 23:12 WIB);
  sinkron dengan APK v3.

### B4 — Split ABI — L3

- `app/build.gradle.kts` `splits.abi`: `include("arm64-v8a", "armeabi-v7a")`,
  `isUniversalApk = false`; `versionCode` sama (aturan sideload R6).
- `output-metadata.json` v3: dua elemen `ONE_OF_MANY` per ABI, versionCode 1.
- Dua APK v3 masing-masing hanya memuat `.so` ABI-nya sendiri (dicek `unzip -l`).

### B5 — JNA 5.16.0@aar, `libjnidispatch.so` di APK — L3 file / L1 perilaku

- `libjnidispatch.so` ADA di kedua APK v3: arm64 168.328 B, armv7 126.496 B.
  Ukuran ini **persis** isi AAR resmi 5.16.0 menurut `docs/analysis/JNA-DISPATCH-FIX.md`
  (§ isi AAR, SHA-1 cocok) — jadi file dispatch di v3 adalah 5.16.0, bukan 5.17.0.
- Perilaku: klaim LEDGER e651220 "risiko crash UnsatisfiedLinkError di panggilan
  pertama ke Rust core tertutup" adalah klaim **perilaku**, dan APK v3 **crash
  langsung saat dibuka tanpa layar apa pun** (laporan Malik 08:03–08:11 WIB).
  File ada ≠ aplikasi jalan. Masuk daftar master (M5).

### B6 — JNA 5.17.0@aar perbaiki crash-on-launch — L1

- `app/build.gradle.kts:173`: `implementation("net.java.dev.jna:jna:5.17.0@aar")`
  (commit d55c116). G4 verifikasi: AAR 5.17.0 HTTP 200 di mirror Google Central.
- Diagnosis "SIGSEGV di JNI_OnLoad pada Android 15 page size 16 KB (upstream #1647)"
  adalah **dugaan paling mungkin**, bukan bukti: tidak ada logcat, tidak ada info
  HP Malik, semua cek statis lolos. Masuk daftar master (M1).
- Tidak ada APK yang memuat 5.17.0: build ceb2e1a2 gagal di resolusi KSP
  (sebelum kompilasi); run #15 belum selesai. Pembuktian butuh: run #15 hijau
  + APK baru diverifikasi isinya + **uji buka di perangkat Malik**.

### B7 — Perbaikan KSP 7e06948 — L1 (fix) / L2 (premis) / MENUNGGU (efek)

- `settings.gradle.kts` saat ini (dibaca G4): `pluginManagement` urutan
  `gradlePluginPortal()`, `google()`, mirror Google Central, `mavenCentral()`;
  `dependencyResolutionManagement`: `google()`, mirror, `mavenCentral()`.
  Cocok dengan klaim commit eb97e89/7e06948.
- Premis diverifikasi ulang G4 (curl, 2026-12-22 ~12:55 WIB):
  marker POM KSP 2.1.0-1.0.29 di mirror Google Central **HTTP 200**;
  di Gradle Plugin Portal **HTTP 303** (redirect normal portal, bukan hilang).
- Efektivitas: **belum terbukti**. Run #15 (50981375045) dicek 12:36 WIB masih
  `in_progress`, step 6 "Unit tests", step 7 "Build debug APK" (tempat KSP dulu
  gagal) belum mulai. Bila run #15 hijau sampai step 7, klaim naik ke L3.

### B8 — Penyebab gagal KSP = Maven Central 429 — L1 (dugaan, tak terbukti)

- Log lengkap attempt #1 dan #2 (dibaca via Chrome Malik): 0 "Caused by",
  0 "429"/timeout/TLS/PKIX. Gradle verbosity default tidak mencatat fetch
  repositori — penyebab transport **tidak bisa dibuktikan dari log**.
  LEDGER sendiri menulis "dugaan terkuat", bukan fakta.
- Yang terbukti hanya: artefak KSP ADA di Central dan Portal (HTTP 200),
  dan dua attempt gagal dengan error identik 85 menit berselang (teori
  "transient" melemah). Bila run #15 gagal dengan error yang sama, penyebabnya
  bukan Central — langkah berikut sudah dicatat di LEDGER (log `--info` /
  cache dependensi).

### B9 — Coil network fetcher perbaiki "tidak ada gambar" — L1

- Commit e819a4b: `coil-network-okhttp:3.0.4` + placeholder/error di 9 call site.
  Diagnosisnya kuat (dex v3: 0 refs `coil3/network`, hanya fetcher lokal —
  diverifikasi ulang Muse). Tapi perbaikan **belum ada di APK mana pun**:
  build ceb2e1a2 gagal sebelum kompilasi; run #15 pending.
- Ikon launcher bukan rusak (ada di 5 densitas) — klaim itu benar, L3 dari isi APK.

### B10–B12 — Ukuran APK — L3

| Build | arm64-v8a | armeabi-v7a | Sumber |
|---|---|---|---|
| v1 (run #6) | 20.567.273 B (19,61 MiB) | 18.789.097 B (17,92 MiB) | SIZE-BEFORE-AFTER.md, SHA tercatat |
| R8 (run 50926788960) | 10.905.018 B (~10,4 MiB) | 9.537.446 B (~9,1 MiB) | LEDGER ebfc85f, zip SHA `03755be7…` cocok |
| v3 (run 50931044121) | **11.085.727 B** (~10,6 MiB) | **9.669.005 B** (~9,2 MiB) | Diukur langsung G4; cocok persis LEDGER e651220 |

- Selisih R8 → v3 (+180.709 / +131.559 B) konsisten dengan tambahan
  `libjnidispatch.so` (168.328 / 126.496 B) + delta kecil lain. Tidak ada anomali.
- Penurunan R8: −47,0% arm64, −49,2% armv7 dari v1. Angka LEDGER cocok.

### B13 — Target ≤ 5 MB per ABI — GAGAL, terverifikasi

- v1: 3,92× / 3,58× target (5 MiB = 5.242.880 B). v3: 2,11× / 1,84× target.
- Dex terkompresi v3 saja 6.562.603 B = **1,25× target** — dex saja sudah
  melampaui target, sebelum `.so` (3,78 MB) dihitung. Verdict tim "optimasi gila"
  ("target TIDAK tercapai bahkan bila semua optimasi berhasil") **benar dan
  berdiri**: perlu keputusan Malik (audit dependensi / revisi target /
  arsitektur ulang). Bukan kegagalan pengukuran — kegagalan target yang jujur.

### B14 — "Unit test lolos semua" — GAGAL (klaim palsu, sudah dikoreksi)

- Fakta berurutan: run 50931044121 — `:app:compileDebugUnitTestKotlin` GAGAL,
  **0 tes dieksekusi** (status step "success" menipu karena `continue-on-error`).
- Run 50933865595 — kompilasi tes berhasil pertama kalinya, tapi **minimal 13
  tes GAGAL** (EntityTest 2, HomeViewModelTest 5, LibraryViewModelTest 6) dan
  langkah tes macet >3 menit setelah baris log 134.
- Run #15 — dicek 12:33 WIB: **1 tes SUDAH gagal** di step 6:
  `LibraryViewModelTest > init_gagalMemuat_errorBukanCrash` FAILED,
  AssertionError `LibraryViewModelTest.kt:172` (state file
  `hidden_files/run-7e06948-ksp-fix.json`).
- Pesan ke Malik 09:36 WIB yang bilang "unit test lolos semua" adalah klaim
  berlebihan; koreksi sudah dikirim. Status "success" step Unit tests di
  workflow **tidak pernah** membuktikan tes lolos selama `continue-on-error: true`.

### B15 — Perbaikan 13 tes + hang (65b5f11) — L1

- Klasifikasi koordinator (5 bug aplikasi HomeViewModel, 8 tes salah,
  patch hang tearDown) diverifikasi dari diff; tidak ada assertion
  dihapus/dilemahkan. Tapi pembuktian eksekusi hanya bisa lewat CI —
  run #15 belum selesai, dan run #15 sudah mencatat 1 kegagalan
  LibraryViewModelTest (B14). Status: **belum terbukti**, bukan selesai.

### B16 — Audit Guava pasca-R8 (B3) — L3 kelas / L1 byte kode

- G4 hitung ulang dari `class_defs` kedua dex APK v3 (parser Python,
  `string_ids`/`type_ids`/`class_defs`): **Guava terdefinisi = 254 kelas —
  cocok persis** dengan klaim B3. Angka 2.134 kelas pre-R8 (DEX-AUDIT-GILA)
  sudah kedaluwarsa; B3 benar mengoreksinya.
- Koreksi kecil dari G4: B3 menulis "Kelas total 14.393" — itu jumlah
  `type_ids` (tipe yang dirujuk), bukan class yang terdefinisi. Class
  terdefinisi sebenarnya **12.426** (10.432 + 1.994). Tidak mengubah
  kesimpulan Guava (254 kelas, ~0,6% dex).
- Byte kode Guava 77.352 B (−85% dari 503.044 B) **tidak dihitung ulang** G4 —
  tetap L1 sampai ada yang mengulang parser `insns_size` B3.

### B17 — R8 tidak buang class aplikasi/UniFFI — L1 (tak terbukti)

- `R8-VALIDATION.md` §3.1 sendiri mencantumkan checklist yang belum dicentang:
  baca `mapping.txt`/`usage.txt`/`seeds.txt`, audit `usage.txt` (tidak boleh ada
  `com.musictoday.**` / `uniffi.musictoday_core.**` terbuang).
- Workflow **tidak meng-upload mapping.txt** (temuan LEDGER, belum diperbaiki).
  Smoke test perangkat PERF-R8-CONFIG §8.2 A–F: 0 dijalankan.
- R8 terbukti mengecilkan dex (B2), tapi terbukti **aman** belum.

### B18 — JNA trim hemat ~714 KB — L1 (estimasi, kini no-op)

- Klaim d9cbe49 adalah **estimasi dari byte dibuang**, bukan build nyata
  (LEDGER sendiri menandainya ESTIMASI).
- Pasca-AAR, `packaging.resources.excludes` di build.gradle.kts diakui
  no-op (komentar di file: classes.jar AAR tidak mengandung resource native).
  Efek bersih JNA di v3 vs v1 justru **+168/+126 KB** (dispatch lib masuk).

### B19 — versionCode 1 kedua APK — L3

- `output-metadata.json` v3: versionCode 1, versionName 1.0.0, kedua ABI.
  Cocok dengan klaim P3 §5.2.

### B20 — Cold start < 2 s / RAM < 100 MB — L1 (belum terukur)

- `reportFullyDrawn()` + stempel Log.d dikerjakan; semua angka cold start/RAM
  BELUM TERUKUR (tidak ada perangkat). Bukan klaim selesai — LEDGER jujur
  mencatatnya sebagai belum terukur.

## Yang masih butuh CI / perangkat

1. **Run #15 (50981375045)** selesai → tentukan: B7 naik ke L3 atau gagal lagi
   (bila gagal dengan error KSP yang sama, B8 gugur dan penyebabnya bukan Central);
   B15/B14 ditentukan dari log lengkap step 6 (baca via Chrome Malik —
   `continue-on-error` membuat status step tidak bisa dipercaya).
2. **APK baru dari run #15** (bila hijau) → verifikasi isi: SHA, ukuran per ABI,
   `libjnidispatch.so` versi 5.17.0 (B6), dex, `.so` strip. Baru setelah itu
   boleh dikirim ke Malik.
3. **Perangkat Malik** → uji buka APK baru (B6 crash fix, B9 gambar tampil),
   logcat bila masih crash; smoke test R8 (B17); cold start/RAM (B20).
4. **Workflow**: tambah upload `mapping.txt`/`usage.txt` agar B17 bisa diperiksa;
   pertimbangkan hapus `continue-on-error` pada step Unit tests agar status
   step berarti (keputusan koordinator — G4 tidak mengubah workflow).
