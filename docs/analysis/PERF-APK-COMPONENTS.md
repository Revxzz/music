# Analisis Komponen Ukuran APK — MusicToday Rebuild (P1 Performa)

- **Tanggal ukur:** 2026-12-21 ~01:50 WIB
- **Agen:** P1 (Performa — analisis komponen ukuran APK), tim 50 agent
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Anggaran:** APK ≤ 5 MiB = 5.242.880 B (LEDGER 2026-12-20; APK asli 4,0 MB), RAM < 100 MB
- **Status Gradle:** BLOKIR TOTAL — Gradle/gradlew **tidak dijalankan** dalam analisis ini
  (sesuai perintah tugas). **Tidak ada APK di repo** (`find *.apk` kosong), jadi semua
  angka di bawah adalah **analisis mode komponen**: yang terukur di disk diukur,
  yang tidak ada di disk diperkirakan dengan metode yang ditulis eksplisit, dan
  yang tidak bisa diperkirakan dicatat sebagai TIDAK TERUKUR.
- **Dokumen acuan:** `docs/PERF-BUDGET.md` (pengukuran 2026-12-21 ~00:30 WIB, HEAD
  `1f2c9c8`), `scripts/measure-apk.sh`, `app/build.gradle.kts`.
  Laporan ini **melengkapi** PERF-BUDGET — PERF-BUDGET tidak diubah langsung.

## 1. Ringkasan eksekutif

| Pertanyaan | Jawaban |
|---|---|
| Apakah target ≤ 5 MB mungkin dengan konfigurasi saat ini? | **TIDAK.** `.so` Rust dua ABI mentah saja 9.756.064 B (9,30 MiB) — 1,86× anggaran. |
| Apakah strip + single-ABI arm64 cukup? | **Hampir pasti TIDAK.** Setelah strip + arm64 saja + JNA, sisa anggaran untuk dex+res+manifest+overhead hanya **1.302.560 B (1,24 MiB)**. Dex yang dibutuhkan, diestimasi dari bytecode dependensi yang **terukur**, hampir pasti jauh di atas itu (lihat §5). |
| Komponen terbesar yang terukur? | `.so` Rust arm64 (mentah 5.760.176 B; strip 3.782.632 B), diikuti bytecode Media3 (6.582.703 B `.class` uncompressed) dan Kotlin stdlib+coroutines (7.383.700 B `.class`). |
| Temuan baru terpenting? | **JNA membawa `.so` sendiri** (`libjnidispatch.so`): +168.328 B (arm64) / +126.496 B (armv7) per APK, belum dihitung PERF-BUDGET. Juga belum di-strip. |
| Apa yang masih TIDAK TERUKUR? | Ukuran dex final, ukuran APK final, cold start, RAM. Semuanya butuh build Gradle pertama yang lolos + perangkat/emulator. |

**Verdict P1:** target ≤ 5 MB **hampir pasti GAGAL bahkan pada skenario terbaik
(arm64 saja + strip + R8)**. Satu-satunya hal yang bisa membalikkan verdict ini
adalah angka dex nyata dari APK pertama — dan bila dex nyata ternyata di atas
sisa 1,24 MiB, berlaku klausul LEDGER baris 47 (pengecualian bila Rust core +
Media3 tidak muat ≤ 5 MB), yang keputusannya ada di koordinator/Malik.
Laporan ini **bukan** pencatatan pengecualian itu; itu keputusan, bukan temuan ukur.

## 2. Apa yang terukur, apa yang perkiraan, apa yang tidak terukur

| Kategori | Komponen | Status |
|---|---|---|
| **TERUKUR** (angka pasti dari disk/jaringan) | `.so` Rust per ABI mentah + setelah strip (llvm-strip NDK, salinan /tmp) | §3 |
| **TERUKUR** | `libjnidispatch.so` JNA per ABI mentah + setelah strip | §4 |
| **TERUKUR** | Bytecode `.class` (uncompressed) tiap dependensi yang artefaknya bisa diunduh utuh (Media3, Room, WorkManager, OkHttp/Okio, JNA, stdlib, coroutines, activity-compose, navigation-compose) | §5.2 |
| **TERUKUR** | Sumber Kotlin main/test (file, baris, byte), binding UniFFI, `res/` app, manifest | §6 |
| **TERUKUR** | Konfigurasi build terkait ukuran (R8, ProGuard, ABI, Cargo profile) | §7 |
| **PERKIRAAN** (metode eksplisit, rentang) | Ukuran dex dari `.class` terukur (faktor konversi 0,45–0,65 + skenario R8) | §5.3–5.4 |
| **PERKIRAAN** | Bytecode kode app sendiri dari sumber Kotlin (faktor 2–5× byte sumber) | §5.5 |
| **TIDAK TERUKUR** | Bytecode Compose UI/Material3/Runtime/Foundation + lifecycle-compose + Coil (server mengembalikan artefak "anchor"/metadata saja — lihat §5.2.3) | §5.2.3 |
| **TIDAK TERUKUR** | Ukuran dex final, ukuran APK final, cold start < 2 dtk, RAM < 100 MB | §8 |

Metode pengukuran: `stat`/`readelf`/`llvm-nm` (NDK 27.2.12479018) pada file repo;
`llvm-strip` pada **salinan di /tmp** (file repo tidak disentuh); `scripts/measure-apk.sh`
(dijalankan ulang, tidak menjalankan Gradle); artefak dependensi diunduh dari
Maven Central / Google Maven ke `/tmp/p1-deps` lalu diukur isi `classes.jar`/
`.class`-nya dengan `zipfile` (byte uncompressed). Tidak ada file repo yang diubah
kecuali laporan ini.

## 3. Native library Rust — komponen dominan (TERUKUR)

### 3.1 Ukuran `.so` per ABI

| File | Mentah | Setelah strip* | Hemat |
|---|---|---|---|
| `core/jniLibs/arm64-v8a/libmusictoday_core.so` | **5.760.176 B (5,49 MiB / 5,76 MB)** | **3.782.632 B (3,61 MiB / 3,78 MB)** | 1.977.544 B (34,3%) |
| `core/jniLibs/armeabi-v7a/libmusictoday_core.so` | **3.995.888 B (3,81 MiB / 4,00 MB)** | **2.420.676 B (2,31 MiB / 2,42 MB)** | 1.575.212 B (39,4%) |
| **Total kedua ABI** | **9.756.064 B (9,30 MiB / 9,76 MB)** | **6.203.308 B (5,92 MiB / 6,20 MB)** | 3.552.756 B |

\* Strip diuji pada salinan di `/tmp` dengan `llvm-strip` NDK 27.2.12479018
(`$HOME/android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip`),
diverifikasi dua kali (skrip + manual): hasil identik. GNU `strip` sistem
(`/usr/bin/strip`) **tidak bisa** dipakai untuk `.so` ARM (`Unable to recognise
the format`) — llvm-strip NDK adalah alat yang benar. File repo tidak disentuh.

Verifikasi asal: md5 `core/jniLibs/*` identik dengan
`core/target/<triple>/release/libmusictoday_core.so` (arm64 `d93e946d…`,
armv7 `fdf9ad6c…`) — sama seperti yang dicatat PERF-BUDGET, jadi `.so` di
`jniLibs` memang salinan build release cargo-ndk.

**Drift vs PERF-BUDGET (00:30 WIB):** arm64 5.743.688 → 5.760.176 B (+16.488 B,
+0,3%); armv7 3.977.696 → 3.995.888 B (+18.192 B, +0,5%); total mentah
9.721.384 → 9.756.064 B. File `.so` bermtime 20 Des 17:20 — angka PERF-BUDGET
berasal dari build `.so` yang sedikit lebih lama. Repo bergerak karena edit
paralel; ukur ulang tiap kali sebelum mengambil keputusan.

### 3.2 Isi `.so` — ke mana perginya byte (TERUKUR, `readelf -S`)

**arm64-v8a (total file 5.760.176 B; total section 5.608.212 B):**

| Section | Ukuran | Keterangan |
|---|---|---|
| `.text` | 2.401.260 B | Kode mesin — isi terbesar setelah strip |
| `.strtab` | 1.239.256 B | String tabel simbol — **hilang saat strip** |
| `.symtab` | 737.808 B | Tabel simbol — **hilang saat strip** |
| `.rodata` | 508.336 B | Data read-only (string, tabel konstanta) |
| `.eh_frame` + `.eh_frame_hdr` | 428.844 B | Unwind info (375.992 + 52.852) |
| `.gcc_except_table` | 175.420 B | Tabel exception |
| `.data.rel.ro` | 102.816 B | Data relokasi read-only |
| Lainnya (`.plt`, `.data`, `.got`, `.dynamic`, `.comment`, `.bss`…) | ~14.472 B | — |

**armeabi-v7a (total file 3.995.888 B; total section 3.890.359 B):**

| Section | Ukuran | Keterangan |
|---|---|---|
| `.text` | 1.776.072 B | Kode mesin |
| `.strtab` | 1.208.476 B | String tabel simbol — hilang saat strip |
| `.symtab` | 366.144 B | Tabel simbol — hilang saat strip |
| `.rodata` | 314.252 B | Data read-only |
| `.ARM.extab` | 155.928 B | Unwind/exception ARM |
| `.data.rel.ro` | 59.712 B | — |

Pemeriksaan silang: `.symtab`+`.strtab` arm64 = 1.977.064 B ≈ penghematan strip
1.977.544 B (selisih 480 B dari penyesuaian header); armv7 = 1.574.620 B ≈
1.575.212 B (selisih 592 B). **Kesimpulan: hampir seluruh penghematan strip
berasal dari tabel simbol, bukan dari kode.** Setelah strip, yang tersisa
sebagian besar adalah `.text` + `.rodata` + unwind info — dan itu yang harus
ditekan bila mau mengecilkan `.so` lebih jauh (lihat §9.4).
Tidak ada section `.debug_*` — build sudah tanpa debuginfo; tidak ada lagi
yang bisa dipangkas dari sisi itu.

Dependensi dinamis (`.so` hanya butuh `libc.so` + `libdl.so` — tidak ada
dependensi native lain).

### 3.3 Apa yang membuat `.text` 2,40 MB (TERUKUR, `llvm-nm --size-sort`)

Simbol-simbol terbesar di arm64 (nama demangle sebagian, crate terlihat jelas):

| Simbol (crate) | Ukuran | Keterangan |
|---|---|---|
| `ring` — `k25519Precomp`, `ecp_nistz256_precomputed`, `x25519_ge_frombytes` | 24.576 + 151.552 + 10.596 B | Tabel precompute kriptografi (ring) |
| `rustls` — client TLS (`ExpectFinished`, `emit_client_hello_for_retry`, …) | puluhan KB per fungsi | Stack TLS Rust |
| `hyper`/`hyper_util` + `reqwest` — HTTP client (`Client::execute`, `ClientBuilder::build`, `Http1Transaction::parse`, …) | 7–12 KB per fungsi | Stack HTTP |
| `serde_json` — `deserialize_any` untuk `MusicItem`/`AlbumDetail`/`PlaylistDetail` | ~8,6–8,8 KB per model | Deserialisasi JSON per model (monomorphisasi per tipe) |
| `gimli`/`std::backtrace_rs` — `Context::new`, `Cache::with_global` | 8,7–13,3 KB | Backtrace std (tanda `panic = "unwind"` + backtrace ikut ter-link) |
| `idna` — `Uts46::process_innermost` | 9,6 KB | Normalisasi nama domain |
| `webpki-roots` — `STATIC_DATA` | 17.664 B | Bundle root CA Mozilla (beku saat compile) |

Pola yang terlihat: `.so` ini bukan "kode aplikasi tipis" — ia membawa **satu
stack HTTP+TLS lengkap** (reqwest → hyper → rustls → ring → webpki-roots)
ditambah serde_json yang dimonomorphisasi per model dan backtrace std.
Itulah sebab `.text` 2,40 MB. Kandidat pengecilan (dampak BELUM TERUKUR, lihat
§9.4): `panic = "abort"` (membuang backtrace/unwind), `opt-level = "z"`,
`lto = true`, `codegen-units = 1`, dan — bila memungkinkan — mengganti
reqwest-blocking dengan client yang lebih ramping. Jangan klaim angka sebelum
`.so` hasil rebuild diukur ulang.

## 4. Temuan baru: JNA membawa `.so` sendiri (TERUKUR)

`app/build.gradle.kts` mendeklarasikan `net.java.dev.jna:jna:5.16.0` (dipakai
binding UniFFI). AAR JNA (`jna-5.16.0.aar`, 522.366 B) berisi `jni/` dengan
`libjnidispatch.so` **per ABI** — dan AGP akan memaketkannya ke APK bersama
`.so` Rust. Ini **belum dihitung PERF-BUDGET**.

| ABI | `libjnidispatch.so` mentah (di AAR) | Setelah strip* | Hemat |
|---|---|---|---|
| arm64-v8a | **168.328 B** | **157.688 B** | 10.640 B (6,3%) |
| armeabi-v7a | **126.496 B** | **116.164 B** | 10.332 B (8,2%) |

\* Uji strip pada salinan di `/tmp` dengan llvm-strip NDK; JNA `.so` juga
**belum di-strip** (masih ada `.symtab`/`.strtab`). AAR JNA juga membawa
`jni/` untuk ABI lain (armeabi, mips, mips64, x86, x86_64) — yang ikut
terpaket hanya bila `abiFilters` tidak membatasi; dengan APK universal tanpa
filter, AGP memaketkan ABI yang ada di `jniLibs`+AAR (praktisnya arm64+armv7
di sini, karena hanya itu yang ada di `core/jniLibs`).

Dampak: total native per APK bertambah ~0,16 MB (arm64) — kecil dibanding
`.so` Rust, tapi **memakan 11% dari sisa anggaran 1,24 MiB** pada skenario
terbaik. Semua skenario di §8 sudah memasukkan JNA.

## 5. Dex — estimasi dari bytecode yang terukur (PERKIRAAN, bukan klaim pasti)

### 5.1 Cara hitung (baca dulu sebelum memakai angkanya)

1. Untuk tiap dependensi `implementation`, artefak AAR/JAR versi persis
   `app/build.gradle.kts` diunduh dari Maven Central / Google Maven ke `/tmp`.
2. Diukur **byte `.class` uncompressed** di dalamnya (isi `classes.jar` untuk
   AAR; `.class` langsung untuk JAR). Ini adalah bahan mentah dex — bukan dex.
3. Dex ≈ **0,45–0,65 × byte `.class`** (faktor konversi heuristik: file `.class`
   membawa constant pool per kelas, debug info, dan metadata yang di-dedup/
   dibuang saat menjadi dex; tidak ada pengukuran dex nyata di repo ini untuk
   mengkalibrasi faktor — karena itu rentang lebar dan semua kesimpulan
   dinyatakan sebagai rentang).
4. Skenario R8: R8 (`isMinifyEnabled`, saat ini **nonaktif**) membuang kode
   yang tidak terjangkau. Asumsi kerja yang dipakai di sini: R8 menyimpan
   **25–45%** dari dex tanpa-R8 untuk set dependensi ini (asumsi kasar —
   dependensi ini memang dipakai: ExoPlayer, WorkManager, Room, Compose —
   jadi tidak bisa berharap penghilangan 80–90%).
5. **Yang tidak masuk hitungan:** Compose (UI/Material3/Runtime/Foundation),
   Coil, lifecycle-compose, dan kode app sendiri — semuanya TIDAK TERUKUR
   (§5.2.3, §5.5). Jadi estimasi dex di bawah adalah **batas bawah parsial**.

### 5.2 Bytecode dependensi yang TERUKUR

| Dependensi (versi persis build.gradle.kts) | Artefak | Ukuran file | Byte `.class` uncompressed | Catatan |
|---|---|---|---|---|
| Kotlin stdlib 2.1.0 (plugin Kotlin 2.1.0) | jar | 1.690.048 B | **4.148.903 B** (935 class) | Terbesar ke-2; R8 biasa memangkas banyak |
| kotlinx-coroutines-core-jvm 1.9.0 | jar | 1.463.587 B | **3.204.018 B** (826 class) | Besar; termasuk `DebugProbes` dkk. |
| kotlinx-coroutines-android 1.9.0 | jar | 19.247 B | 30.779 B | Kecil |
| OkHttp 4.12.0 | jar | 789.531 B | **1.515.664 B** (317 class) | Dipakai `DownloadWorker` |
| Okio-jvm 3.6.0 (transitif OkHttp) | jar | 359.580 B | 775.526 B | — |
| JNA 5.16.0 | aar 522.366 B | — | 380.849 B (125 class) | + `.so` §4 |
| Media3 Common 1.5.0 | aar 502.104 B | — | 1.094.329 B | — |
| Media3 ExoPlayer 1.5.0 | aar 1.479.507 B | — | **3.383.643 B** | Terbesar ke-1 per artefak |
| Media3 Session 1.5.0 | aar 969.172 B | — | **2.104.731 B** | + res 337.723 B |
| Room Runtime 2.6.1 | aar 242.741 B | — | 530.395 B | — |
| Room KTX 2.6.1 | aar 39.256 B | — | 87.943 B | — |
| WorkManager Runtime 2.10.0 | aar 2.013.569 B | — | **1.681.394 B** (475 class) | AAR 2 MB; hanya `DownloadWorker` yang memakai |
| WorkManager Runtime-KTX 2.10.0 | aar 5.928 B | — | ~0 B | Wrapper tipis; kode asli di work-runtime |
| activity-compose 1.9.3 | aar 1.139.788 B | — | 149.793 B | — |
| navigation-compose 2.8.4 | aar 1.227.660 B | — | 398.732 B | — |
| **TOTAL TERUKUR** | | | **19.486.699 B (18,58 MiB)** | Tanpa Compose/Coil/app |

Kelompok terbesar: **Kotlin stdlib + coroutines 7.383.700 B (37,9%)**,
**Media3 total 6.582.703 B (33,8%)**, OkHttp+Okio 2.291.190 B (11,8%),
WorkManager 1.681.394 B (8,6%). Media3 + WorkManager + Room + OkHttp saja
sudah 10.992.679 B `.class` — semuanya dependensi yang memang dipakai
fitur inti (putar, unduh, simpan).

### 5.2.3 Yang TIDAK TERUKUR dari jaringan sandbox (dan kenapa)

- **Compose UI / Material3 / Runtime / Foundation (BOM 2024.12.00 → ui 1.7.5,
  material3 1.3.1):** Google Maven mengembalikan AAR **283–290 B berisi hanya
  `AndroidManifest.xml`** (`package="androidx.compose.ui.ui.anchor"` dst.) —
  artefak "anchor", bukan AAR asli. Dicoba dua host (`dl.google.com` dan
  `maven.google.com`, `-L`), hasil konsisten. Kode asli Compose hanya
  ter-resolve lewat Gradle Module Metadata (butuh Gradle). **Ukuran Compose
  TIDAK TERUKUR di sini.** Sebagai gambaran kualitatif saja (bukan angka):
  Compose UI+Material3+Runtime+Foundation adalah kontributor dex besar pada
  umumnya — ketiadaan angka ini membuat estimasi dex §5.3 menjadi
  **batas bawah** yang optimistis.
- **lifecycle-viewmodel-compose / lifecycle-runtime-compose 2.8.7:** stub
  anchor yang sama (296–298 B). Tidak terukur.
- **Coil 3.0.4 (`io.coil-kt.coil3:coil-compose`):** jar yang terunduh
  (4.918 B) hanya berisi metadata KMP (`commonMain/…knm`, tanpa `.class`);
  varian Android-nya ter-resolve lewat `.module`, bukan lewat file `.aar`
  langsung (tidak ada string `aar` di `.module`-nya). Tidak terukur — tapi
  pemakaian di kode hanya 7 import Coil (lihat §6), kemungkinan kontributor
  kecil (puluhan–ratusan KB dex), bukan penentu anggaran.
- **coroutines-core 1.9.0 (artefak KMP) dan okio 3.6.0 (artefak KMP):**
  jar "common"-nya juga hanya metadata (25.744 B / 4.210 B); yang diukur di
  atas adalah varian JVM-nya (`-jvm`), yang benar dipakai build Android.
- Cache Gradle lokal kosong (`~/.gradle/caches/modules-2/files-2.1/` kosong)
  — tidak ada artefak yang bisa diukur dari disk tanpa Gradle.

### 5.3 Rentang dex (PERKIRAAN)

Dari `.class` terukur 19.486.699 B (tanpa Compose/Coil/app):

| Skenario | Perhitungan | Hasil |
|---|---|---|
| Dex tanpa R8 (R8 saat ini nonaktif) | 0,45–0,65 × 19.486.699 B | **~8,8–12,7 MB** |
| Dex dengan R8 agresif (asumsi menyimpan 25–45% dari atas) | 25–45% × (8,8–12,7 MB) | **~2,2–5,7 MB** |
| **Sisa anggaran untuk dex** (skenario terbaik, §8) | 5.242.880 − native strip arm64+JNA | **1.302.560 B (1,24 MiB)** |

Bahkan ujung bawah skenario R8 yang paling optimistis (2,2 MB) masih **1,7×
sisa anggaran** — dan itu **belum termasuk Compose, Coil, dan kode app
sendiri**, yang semuanya menambah dex. Agar lolos, dex total harus
≤ 1.302.560 B, yang berarti menyimpan hanya **10–15%** dari `.class`
terukur (1.302.560 / 0,45–0,65 = 2,0–2,9 MB dari 19,5 MB) — sebelum
Compose/Coil/app dihitung. Itu bukan skenario R8 yang realistis untuk
dependensi yang memang dipakai (ExoPlayer, WorkManager, Room, stdlib).

### 5.4 Uji sensitivitas: seberapa salah faktor konversi harus agar verdict berubah?

Verdict "GAGAL" baru berubah bila dex nyata (termasuk Compose+Coil+app)
≤ 1.302.560 B. Dengan `.class` terukur saja 19.486.699 B, faktor konversi
dex/`.class` harus ≤ 0,067 (6,7%) **tanpa R8**, atau R8 harus membuang
> 85% kode library yang dipakai. Tidak ada kalibrasi yang masuk akal untuk
faktor 0,067 (pengalaman umum: 0,4–0,7). Karena itu verdict P1 dinyatakan
**hampir pasti GAGAL** — dengan catatan jujur: ini tetap inferensi dari
`.class` terukur + faktor heuristik, bukan pengukuran dex. Pengukuran dex
nyata dari APK pertama adalah satu-satunya yang bisa membatalkannya.

### 5.5 Kode app sendiri (PERKIRAAN)

| Ukuran | Nilai |
|---|---|
| Sumber Kotlin `app/src/main/java` | **392.862 B, 40 file, 10.110 baris** (naik dari 332.538 B di PERF-BUDGET — repo bergerak) |
| Deklarasi kelas/objek/interface (grep kasar, termasuk nested) | ~214 |
| Fungsi (`fun`) | ~572 |
| `@Composable` | 38 |
| Import Compose di main | 253 baris import |
| Import Media3 / Room / WorkManager / Coil di main | 8 / 23 / 12 / 7 baris import |
| Room: `@Entity` 7, total `@Entity`/`@Dao`/`@Database` 15 | — |
| Binding UniFFI `musictoday_core.kt` | **122.665 B, 3.451 baris** (naik dari 119.184 B / 3.356 baris di PERF-BUDGET) — file sumber terbesar |
| File main terbesar lain | `PlayerViewModel.kt` 33.869 B, `PlayerRepository.kt` 23.965 B, `DownloadWorker.kt` 16.629 B, `MainActivity.kt` 14.971 B, `NavGraph.kt` 14.481 B |
| Sumber test (tidak masuk APK) | 296.941 B, 23 file, 8.092 baris, **353 `@Test`** (konfirmasi hitung ulang tugas: 353, bukan 304; 0 dieksekusi) |

Perkiraan bytecode app: file `.class` Kotlin biasanya **2–5× byte sumber**
(metadata, data-class generated code, lambda, `@Composable` generated code).
392.862 B sumber → **~0,8–2,0 MB `.class`** → dex **~0,35–1,3 MB**
(faktor 0,45–0,65). Rentang lebar dan kasar — binding UniFFI saja
(122.665 B sumber, ribuan baris data class + callback JNA) kemungkinan
penyumbang terbesar di dalam app. Angka ini **tidak** dimasukkan ke total
§5.2; ia menambah beban di atas estimasi §5.3.

## 6. Resource / drawable (TERUKUR)

| Komponen | Ukuran | Keterangan |
|---|---|---|
| `app/src/main/res/` total | **7.531 B** | 12 file — **tidak ada `drawable/` sama sekali**, tidak ada `assets/` |
| `mipmap-*` launcher icon (mdpi–xxxhdpi, biasa + round) | 7.266 B | 355–1.230 B per file |
| `res/values/` (`themes.xml` 152 B + `strings.xml` 113 B) | 265 B | — |
| `AndroidManifest.xml` | 1.497 B | INTERNET, FOREGROUND_SERVICE(+MEDIA_PLAYBACK), POST_NOTIFICATIONS, WAKE_LOCK; `PlaybackService` + `MainActivity` |
| Resource dari dependensi (di dalam AAR, uncompressed) | Media3 Session **337.723 B** (drawable notifikasi + `values-<locale>` untuk banyak locale), ExoPlayer 69.218 B, activity-compose/navigation/room/work-runtime-ktx masing-masing 63 B (`values.xml` kosong) | Masuk APK sebagai `res/` terkompilasi; `shrinkResources` + `resConfigs` (mis. hanya `"en"`, `"in"`) bisa memangkas sebagian locale Media3 Session — dampaknya puluhan–ratusan KB, **bukan penentu anggaran** |
| Resource app sendiri | 7.531 B | **Tidak perlu aksi** — mengecilkan icon launcher tidak mengubah verdict |

## 7. Konfigurasi build terkait ukuran (TERUKUR — tidak berubah sejak PERF-BUDGET)

| Item | Kondisi saat ini | Dampak |
|---|---|---|
| R8 / minify (`app/build.gradle.kts`) | **NONAKTIF** — `isMinifyEnabled = false` | Dex dikirim tanpa shrink sama sekali |
| `app/proguard-rules.pro` | **Placeholder** — 77 B, 1 baris komentar | Tanpa aturan keep/shrink; R8 tidak bisa diaktifkan begitu saja tanpa aturan untuk UniFFI/JNA, Room, Media3, WorkManager |
| ABI split / `abiFilters` | **Tidak ada** — APK universal membawa semua ABI | `.so` dua ABI ikut semua (9,76 MB mentah) |
| `core/Cargo.toml` `[profile.release]` | **Tidak ada** — tanpa `strip`/`lto`/`panic`/`opt-level` eksplisit | `.so` tidak di-strip (default release: opt 3, debug off, tidak strip) |
| `ui-tooling-preview` | `implementation(...)` — bukan `debugImplementation` | Kelas tooling Preview ikut terkirim di release (kecil, tapi seharusnya tidak ada) |
| AGP / Kotlin / SDK | AGP 8.7.3, Kotlin 2.1.0, KSP 2.1.0-1.0.29, compileSdk 35, minSdk 24, targetSdk 35, versionCode 1 | — |
| `jniLibs.srcDirs` | `../core/jniLibs` | `.so` Rust + JNA `.so` dari AAR digabung AGP |

## 8. Tabel komponen vs anggaran 5 MiB (5.242.880 B) — skenario diperbarui

`.so` disimpan **tanpa kompresi** di APK (praktik standar AGP agar bisa
di-`mmap`), jadi ukuran APK ≈ jumlah `.so` + dex + resource + manifest +
overhead zip. **Semua skenario di bawah sudah termasuk `libjnidispatch.so`
JNA** (temuan §4) — bandingkan dengan PERF-BUDGET yang belum memasukkannya.

| Skenario | Native (Rust + JNA) | Sisa untuk dex+res+manifest+overhead | Verdict |
|---|---|---|---|
| Kedua ABI, mentah (**konfigurasi saat ini**) | 10.050.888 B (9,58 MiB) | −4.808.008 B | **GAGAL** — native saja 1,92× anggaran |
| Kedua ABI, setelah strip | 6.477.160 B (6,18 MiB) | −1.234.280 B | **GAGAL** — native saja masih lewat 1,18 MiB |
| arm64 saja, mentah | 5.928.504 B (5,65 MiB) | −685.624 B | **GAGAL** — native saja sudah lewat anggaran |
| **arm64 saja, setelah strip** | **3.940.320 B (3,76 MiB)** | **+1.302.560 B (1,24 MiB)** | **SATU-SATUNYA jalur yang mungkin** — lolos HANYA bila dex+res+manifest+overhead ≤ 1,24 MiB; estimasi dex §5.3 (≈2,2–5,7 MB dengan R8, belum termasuk Compose/Coil/app) **hampir pasti meluber** |
| armeabi-v7a saja, setelah strip | 2.536.840 B (2,42 MiB) | +2.706.040 B (2,58 MiB) | Mungkin dari sisi ukuran, tapi mengorbankan semua HP 64-bit modern — **bukan rekomendasi** |

Perbandingan dengan PERF-BUDGET: skenario terbaik di sana menyisakan 1.470.768 B;
setelah memasukkan JNA, sisanya **1.302.560 B** (berkurang 168.208 B).
Kesimpulan PERF-BUDGET tidak berubah — hanya sisa anggarannya makin kecil,
dan estimasi dex baru di laporan ini membuat "mungkin lolos" menjadi
"hampir pasti gagal".

## 9. Usulan pembaruan untuk PERF-BUDGET (tidak diubah langsung — untuk agen dokumen/koordinator)

1. **§2.1 — angka `.so` baru:** arm64 mentah 5.760.176 B / strip 3.782.632 B;
   armv7 mentah 3.995.888 B / strip 2.420.676 B; total mentah 9.756.064 B,
   total strip 6.203.308 B. (Naik ~0,3–0,5% dari pengukuran 00:30 WIB.)
2. **§2 baru — JNA `libjnidispatch.so`:** arm64 168.328 B mentah / 157.688 B
   strip; armv7 126.496 B / 116.164 B; belum di-strip; masuk semua skenario §3.
3. **§2.2 — sumber Kotlin baru:** main 392.862 B / 40 file / 10.110 baris
   (dari 332.538 B); binding 122.665 B / 3.451 baris (dari 119.184 B / 3.356).
4. **§2.3 baru — bytecode dependensi TERUKUR:** total `.class` 19.486.699 B
   (tabel §5.2 laporan ini); Compose/Coil tetap TIDAK TERUKUR (artefak
   anchor/metadata dari sandbox).
5. **§3 — skenario diperbarui:** sisa skenario terbaik 1.470.768 B →
   **1.302.560 B** (termasuk JNA).
6. **§4 — kesimpulan diperkuat:** dari "masih mungkin HANYA dengan syarat
   kumulatif" menjadi "**hampir pasti GAGAL bahkan dengan syarat kumulatif**,
   berdasarkan estimasi dex §5.3–5.4; pembatalan hanya oleh angka dex nyata".
   Klausul pengecualian LEDGER baris 47 tetap **belum** dicatat sebagai
   keputusan.
7. **§5 — rekomendasi tambahan:** (a) `ui-tooling-preview` → `debugImplementation`;
   (b) `resConfigs` untuk memangkas locale Media3 Session; (c) strip JNA ikut
   tertangani bila strip menjadi bagian build (AGP men-strip native lib
   release secara default saat `minifyEnabled`/packaging release — verifikasi
   di APK pertama).

## 10. Rekomendasi P1 (berangka, berurutan)

1. **Strip `.so` — wajib, dampak terbesar dan termurah.** Hemat 1.977.544 B
   (arm64) + 1.575.212 B (armv7) + ~21.000 B (JNA kedua ABI). Cara:
   `[profile.release] strip = true` di `core/Cargo.toml`; verifikasi dengan
   `./scripts/measure-apk.sh`. Jangan andalkan strip manual ad-hoc.
2. **Single-ABI arm64, atau APK split per ABI / AAB.** Tanpa ini target
   mustahil (bukti §8). Keputusan produk (HP 32-bit-only tidak bisa install)
   perlu persetujuan Malik/koordinator.
3. **Aktifkan R8 + isi `proguard-rules.pro`.** Tanpa R8, dex tanpa-shrink
   ~8,8–12,7 MB (estimasi §5.3, belum termasuk Compose/Coil/app). Aturan keep
   dibutuhkan untuk UniFFI/JNA, Room, Media3, WorkManager — aturan yang salah
   merusak runtime; tugas agen build/QA.
4. **Optimasi ukuran Rust (setelah 1–3, ukur ulang).** Kandidat
   `[profile.release]`: `opt-level = "z"`, `lto = true`,
   `codegen-units = 1`, `panic = "abort"` (membuang backtrace gimli +
   unwind — `.eh_frame`+`.gcc_except_table` arm64 saja 604.264 B).
   Dampak **BELUM TERUKUR** — jangan klaim angka sebelum `.so` hasil rebuild
   diukur. Ruang yang bisa ditekan: `.text` 2.401.260 B (didorong stack
   reqwest/hyper/rustls/ring + serde_json per model, §3.3).
5. **Kecil-kecil tapi gratis:** `ui-tooling-preview` → `debugImplementation`;
   `resConfigs` (locale) untuk Media3 Session; `shrinkResources = true`.
   Bukan penentu anggaran — jangan kerjakan sebelum 1–4.
6. **Jangan kejar pengecualian LEDGER sebelum angka dex ada.** Urutan kerja:
   Gradle lolos → build release (strip + arm64 + R8) → `measure-apk.sh
   app-release.apk` → bila total ≤ 5 MiB: LOLOS; bila dex meluber dari
   1,24 MiB: laporkan angka dex nyata, lalu koordinator memutuskan antara
   optimasi Rust lanjutan (§10.4), split/AAB (§10.2), atau pengecualian LEDGER.

## 11. Yang hanya bisa diketahui setelah APK pertama di-build

- **Ukuran dex nyata** (dan per-dex `classes.dex`/`classes2.dex`) — penentu
  akhir verdict 5 MB. Cara: `measure-apk.sh app-release.apk` + `unzip -l`.
- **Ukuran APK final** (termasuk overhead zip, manifest biner, `resources.arsc`).
- **Apakah strip JNA + strip Rust benar terjadi di build release AGP**
  (bukan hanya di uji `/tmp`).
- **Apakah R8 merusak runtime** (keep rules UniFFI/JNA/Room/Media3/WorkManager)
  — butuh uji jalan di perangkat, bukan sekadar ukuran.
- **Cold start < 2 dtk** (butuh emulator/perangkat:
  `adb shell am start -W -n com.musictoday/.MainActivity`, 3× setelah
  `pm clear`, ambil `TotalTime` terburuk) dan **RAM < 100 MB**
  (`adb shell dumpsys meminfo com.musictoday`, kolom PSS `TOTAL`).
- **Ukuran dex Compose + Coil yang sebenarnya** (dari cache Gradle / APK,
  karena jaringan sandbox hanya memberi artefak anchor/metadata).

## Lampiran A — Output `scripts/measure-apk.sh` (mode komponen, 2026-12-21 ~01:50 WIB, HEAD 4126baf)

```
== Anggaran: APK <= 5 MiB (5242880 B) | cold start < 2 dtk | RAM < 100 MB ==
.so arm64-v8a: 5760176 B (5.49 MiB / 5.76 MB) — not stripped
.so armeabi-v7a: 3995888 B (3.81 MiB / 4.00 MB) — not stripped
Total .so kedua ABI (mentah): 9756064 B (9.30 MiB / 9.76 MB)
FAIL: .so kedua ABI saja sudah melebihi anggaran 5 MiB (kelebihan 4513184 B)
.so arm64-v8a setelah strip: 3782632 B (3.61 MiB / 3.78 MB) (hemat 1977544 B, 34%)
.so armeabi-v7a setelah strip: 2420676 B (2.31 MiB / 2.42 MB) (hemat 1575212 B, 39%)
Total .so kedua ABI (strip): 6203308 B (5.92 MiB / 6.20 MB)
Binding UniFFI musictoday_core.kt: 122665 B (0.12 MiB) (3451 baris, sumber — BUKAN dex)
Sumber Kotlin main: 392862 B (0.37 MiB) (40 file — sumber, BUKAN dex)
res/ total: 7531 B (0.01 MiB)
PERINGATAN: R8/minify NONAKTIF | proguard-rules.pro placeholder |
  tidak ada abiFilters/splits | core/Cargo.toml tanpa [profile.release]
Skenario: kedua ABI mentah GAGAL; kedua ABI strip GAGAL (kelebihan 960428 B);
  arm64 mentah GAGAL (kelebihan 517296 B);
  arm64 strip: sisa 1460248 B (1.39 MiB);
  armeabi-v7a strip: sisa 2822204 B (2.69 MiB)
SKIP: dex, cold start, RAM, APK final — HASIL: ada yang GAGAL / tidak terukur
```

(Catatan: skenario skrip di atas **belum** memasukkan JNA +168.328 B (arm64);
angka sisa yang benar dengan JNA adalah 1.302.560 B — lihat §8.)

## Lampiran B — Perintah & sumber angka (reprodusibilitas)

- `./scripts/measure-apk.sh` (mode komponen; tidak menjalankan Gradle)
- `stat`/`md5sum` `core/jniLibs/*/libmusictoday_core.so` +
  `core/target/<triple>/release/libmusictoday_core.so`
- `readelf -S -W` (section), `readelf -d` (NEEDED: libc, libdl),
  `llvm-nm --size-sort --print-size` (simbol terbesar) — binutils NDK 27.2.12479018
- `llvm-strip` pada salinan `/tmp` (verifikasi ganda: skrip + manual; hasil identik);
  GNU `strip` sistem gagal mengenali ELF ARM
- Hitung Kotlin: `find app/src/main/java -name '*.kt'` (40 file / 10.110 baris /
  392.862 B), `grep -c @Test` di `app/src/test` (353), `grep` deklarasi
  class/fun/`@Composable`/import per library
- Dependensi: unduh AAR/JAR versi persis `app/build.gradle.kts` dari
  `repo.maven.apache.org` dan `dl.google.com/dl/android/maven2` ke `/tmp/p1-deps`,
  ukur byte `.class` uncompressed via `zipfile` (Python); isi `jni/` JNA
  diperiksa dari `jna-5.16.0.aar`
- Tidak ada Gradle/gradlew yang dijalankan; tidak ada file repo yang diubah
  kecuali laporan ini; tidak ada secret/password/keystore yang ditulis.
