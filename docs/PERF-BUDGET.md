# Anggaran Performa — MusicToday Rebuild

- **Tanggal ukur:** 2026-12-21 ~01:55 WIB (sinkronisasi D2, HEAD `4126baf`;
  pengukuran sebelumnya 2026-12-21 ~00:30 WIB, HEAD `1f2c9c8`;
  pengukuran pertama 2026-12-20 ~23:01 WIB)
- **Agen:** #14 Performance Engineer (refresh: agen dokumen Fix Pass 2;
  sinkronisasi: agen D2)
- **Branch:** `plan/rebuild-2026-12-20`
- **Alat ukur:** `scripts/measure-apk.sh` (mode komponen, tanpa APK) — jalankan ulang dengan
  `./scripts/measure-apk.sh` untuk angka terbaru, atau `./scripts/measure-apk.sh path/ke.apk`
  bila APK sudah ada.
- **Catatan metodologi:** repo sedang diedit paralel oleh agen lain, jadi angka sumber Kotlin
  bisa bergeser antar run. Angka `.so` stabil: md5 `core/jniLibs/*` identik dengan
  `core/target/<triple>/release/libmusictoday_core.so` (salinan build release cargo-ndk).

## 1. Target (ruling LEDGER 2026-12-20)

| Metrik | Target | Status ukur |
|---|---|---|
| Ukuran APK | ≤ 5 MB per APK per ABI (split — diputuskan Malik 2026-12-21; APK asli 4,0 MB) | **GAGAL pada konfigurasi saat ini** (lihat §3) |
| Cold start di HP RAM 2–3 GB | < 2 detik | **SKIP** — butuh emulator/perangkat |
| RAM resident saat memutar | < 100 MB | **SKIP** — butuh emulator/perangkat |

Satuan anggaran yang dipakai skrip: **MiB** (1 MiB = 1.048.576 B), jadi
5 MiB = 5.242.880 B. Bila yang dimaksud LEDGER adalah 5.000.000 B desimal,
kesimpulan tidak berubah (selisih hanya 242.880 B; semua skenario gagal
tetap gagal, skenario lolos tetap lolos dengan sisa lebih kecil 242.880 B).

Asumsi ukuran APK: `.so` disimpan **tanpa kompresi** di dalam APK (praktik
standar AGP untuk native lib agar bisa di-`mmap`), jadi ukuran APK ≈
jumlah `.so` + dex + resource + manifest + overhead zip. Angka dex belum
ada sehingga total APK final **BELUM TERVERIFIKASI**.

## 2. Hasil ukur komponen (nyata, dari `measure-apk.sh`)

### 2.1 Native library Rust — komponen dominan

| File | Ukuran mentah | Setelah strip* |
|---|---|---|
| `core/jniLibs/arm64-v8a/libmusictoday_core.so` | **5.760.176 B (5,49 MiB / 5,76 MB)** | **3.782.632 B (3,61 MiB / 3,78 MB)** |
| `core/jniLibs/armeabi-v7a/libmusictoday_core.so` | **3.995.888 B (3,81 MiB / 4,00 MB)** | **2.420.676 B (2,31 MiB / 2,42 MB)** |
| **Total kedua ABI** | **9.756.064 B (9,30 MiB / 9,76 MB)** | **6.203.308 B (5,92 MiB / 6,20 MB)** |

\* Strip diuji pada **salinan di /tmp** dengan
`llvm-strip` NDK 27.2.12479018 (`$HOME/android-sdk/ndk/27.2.12479018/.../bin/llvm-strip`);
file repo tidak disentuh. Penghematan: arm64 **1.977.544 B (34,3%)**,
armeabi-v7a **1.575.212 B (39,4%)**; gabungan **3.552.756 B**.
Diukur ulang 2026-12-21 ~01:55 WIB, HEAD `4126baf` (via `scripts/measure-apk.sh`).

Fakta awal terverifikasi: klaim `.so` arm64 ~5,7 MB + armeabi-v7a ~4,0 MB
**BENAR** (5.760.176 B dan 3.995.888 B, diukur 2026-12-21).

Temuan penting: **kedua `.so` belum di-strip** — `file` melaporkan
`not stripped`, `readelf` menunjukkan `.symtab` masih ada
(arm64: `.symtab` 737.296 B + `.strtab` 1.235.672 B;
armeabi-v7a: `.symtab` 366.144 B + `.strtab` 1.202.588 B).
`.text` arm64 2.398.700 B (≈2,40 MB) — kode adalah isi terbesar setelah strip.

### 2.2 Binding Kotlin, sumber Kotlin, resource

| Komponen | Ukuran | Keterangan |
|---|---|---|
| Binding UniFFI `rust/uniffi/musictoday_core/musictoday_core.kt` | **122.665 B (0,12 MiB), 3.451 baris** | sumber, **bukan** dex |
| `RustAudioSource.kt` | 3.238 B | sumber |
| Seluruh sumber Kotlin `app/src/main/java` | **392.862 B (0,37 MiB), 40 file** | sumber, **bukan** dex (angka bergerak mengikuti edit paralel agen lain; ukur ulang via `measure-apk.sh`) |
| `app/src/main/res/` total | **7.531 B (0,01 MiB)** | hanya launcher icon mipmap (mdpi–xxxhdpi, 710–2.460 B/densitas) + `values/` 265 B |
| `app/src/main/` total | 401.890 B | manifest + java + res (angka `du`, saat ukur sinkronisasi D2; bergerak mengikuti edit paralel) |

### 2.3 Yang BELUM TERVERIFIKASI (bukan tebakan)

| Komponen | Status |
|---|---|
| Ukuran **dex** (Kotlin + Compose + Media3 + Room + WorkManager + OkHttp + JNA + Coil) | **BELUM TERVERIFIKASI** — tidak ada APK; Gradle diblokir (blocker approval, timeout 3x). Tidak ada estimasi angka di dokumen ini. |
| Ukuran APK final | **BELUM TERVERIFIKASI** — tidak ada APK di repo (`find *.apk` kosong). |
| Cold start < 2 dtk | **SKIP** — butuh emulator/perangkat. |
| RAM resident < 100 MB saat memutar | **SKIP** — butuh emulator/perangkat. |

### 2.4 Konfigurasi build terkait ukuran (diperiksa 2026-12-20)

| Item | Kondisi saat ini |
|---|---|
| R8 / minify (`app/build.gradle.kts`) | **NONAKTIF** — `isMinifyEnabled = false` |
| `app/proguard-rules.pro` | **Placeholder** — 1 baris komentar, tanpa aturan keep/shrink |
| ABI split / `abiFilters` | **`splits.abi` aktif** (arm64-v8a + armeabi-v7a, universalApk false) — diputuskan Malik 2026-12-21 02:12 WIB; konfigurasi diterapkan, ukuran per varian BELUM TERVERIFIKASI (butuh APK pertama) |
| `core/Cargo.toml` `[profile.release]` | **Tidak ada** — tanpa `strip`/`lto`/`panic`/`opt-level` eksplisit (default release: opt 3, debug off, tidak strip) |

## 3. Skenario vs anggaran 5 MiB (5.242.880 B)

Sisa = anggaran − ukuran `.so`; dex + res + manifest + overhead zip harus muat di sisa itu.

| Skenario | Ukuran `.so` | Sisa untuk dex+lainnya | Verdict |
|---|---|---|---|
| Kedua ABI, mentah (**konfigurasi saat ini**) | 9.756.064 B (9,30 MiB) | −4.513.184 B | **GAGAL** — `.so` saja sudah 1,86× anggaran |
| Kedua ABI, setelah strip | 6.203.308 B (5,92 MiB) | −960.428 B | **GAGAL** — `.so` saja masih lewat 0,92 MiB |
| arm64 saja, mentah | 5.760.176 B (5,49 MiB) | −517.296 B | **GAGAL** — `.so` saja sudah lewat anggaran |
| **arm64 saja, setelah strip** | **3.782.632 B (3,61 MiB)** | **+1.460.248 B (1,39 MiB)** | **SATU-SATUNYA jalur yang mungkin** — lolos HANYA bila dex+res+manifest+overhead ≤ 1,39 MiB (dex BELUM TERVERIFIKASI) |
| armeabi-v7a saja, setelah strip | 2.420.676 B (2,31 MiB) | +2.822.204 B (2,69 MiB) | Mungkin dari sisi ukuran, tapi mengorbankan semua HP 64-bit modern — **bukan rekomendasi** |

## 4. Kesimpulan soal target 5 MB

**Target ≤ 5 MB TIDAK MUNGKIN dengan APK universal dua ABI** — bahkan setelah
strip, kedua `.so` saja (5,92 MiB) sudah melebihi anggaran sebelum dex.
**Target masih mungkin HANYA dengan syarat kumulatif berikut:**

1. `.so` di-strip (wajib — menghemat 3,55 MB gabungan);
2. **Split per ABI — DIPUTUSKAN Malik 2026-12-21 02:12 WIB** (konfigurasi
   `splits.abi` diterapkan di `app/build.gradle.kts`; target ≤5 MB berlaku
   per APK per ABI). Arm64-only hanya fallback bila split terbukti tidak
   bisa dioperasikan; APK universal ditinggalkan.
3. Dex + resource + manifest + overhead muat dalam sisa **1,39 MiB** —
   ini **BELUM TERVERIFIKASI** dan menjadi penentu akhir; butuh R8 aktif
   (saat ini nonaktif) dan pengukuran dex dari build Gradle pertama yang lolos.

Bila dex ternyata tidak muat dalam 1,40 MiB, berlaku klausul LEDGER baris 47:
"Task 6 mencatat pengecualian bila Rust core + Media3 tidak muat ≤ 5 MB" —
pengecualian itu **belum** dicatat sebagai keputusan; keputusan ada di
koordinator/Malik setelah angka dex nyata tersedia.

## 5. Rekomendasi konkret (berangka)

1. **Strip `.so` — wajib, dampak terbesar dan termurah.** Hemat 1.977.544 B
   (arm64) + 1.575.212 B (armeabi-v7a). Cara: tambah `[profile.release]
   strip = true` di `core/Cargo.toml` (atau `strip = "symbols"`), lalu
   verifikasi dengan `./scripts/measure-apk.sh` — skrip sudah menguji strip
   dan akan melaporkan ukuran setelah strip tiap run. Jangan mengandalkan
   strip manual ad-hoc; strip harus menjadi bagian build cargo-ndk.
2. **Split per ABI — DIPUTUSKAN (Malik, 2026-12-21 02:12 WIB).** Tanpa ini
   target mustahil (bukti §3). `splits.abi` di `app/build.gradle.kts`
   (include arm64-v8a + armeabi-v7a, universalApk false) → tiap APK hanya
   membawa satu `.so` (arm64: 3,61 MiB strip; armv7: 2,31 MiB strip) +
   dex masing-masing; tetap butuh dex tiap varian ≤ sisa anggarannya.
   Fallback bila split tidak bisa dioperasikan: `abiFilters "arm64-v8a"`
   (satu APK arm64; HP 32-bit-only tidak bisa install). APK universal
   ditinggalkan.
3. **Aktifkan R8 + isi `proguard-rules.pro`.** `isMinifyEnabled = false`
   dan rules placeholder berarti dex akan dikirim tanpa shrink sama sekali.
   Set `isMinifyEnabled = true`, `isShrinkResources = true`, dan tulis
   aturan keep yang dibutuhkan UniFFI/JNA (binding + `RustAudioSource`),
   Room (entity/DAO), Media3, dan WorkManager — aturan yang salah akan
   merusak runtime, jadi aturan + pengujian menjadi tugas agen build/QA,
   bukan klaim di sini. Dampak ukuran dex: **BELUM TERVERIFIKASI** sampai
   build pertama lolos.
4. **Optimasi ukuran Rust (setelah 1–3, ukur ulang).** Kandidat di
   `[profile.release]`: `opt-level = "z"`, `lto = true`,
   `codegen-units = 1`, `panic = "abort"`. Dampaknya **BELUM TERVERIFIKASI**
   — jangan klaim angka sebelum `measure-apk.sh` mengukurnya pada `.so`
   hasil rebuild. (`.text` arm64 2.398.700 B ≈ 2,40 MB adalah ruang yang bisa ditekan.)
5. **Resource: tidak perlu aksi.** `res/` hanya 7.531 B; `shrinkResources`
   tetap direkomendasikan sebagai hygiene, tapi bukan penentu anggaran.
   Jangan buang waktu mengecilkan icon launcher.
6. **Jangan kejar pengecualian LEDGER sebelum angka dex ada.** Urutan kerja:
   Gradle lolos → build release (strip + split + R8) → `measure-apk.sh`
   tiap varian → bila tiap varian ≤ 5 MiB: LOLOS; bila dex meluber dari
   1,39 MiB: laporkan angka dex nyata, lalu koordinator memutuskan antara
   optimasi Rust lanjutan (item 4 di atas) atau pengecualian LEDGER.

## 6. Yang SKIP dan cara mengukurnya nanti

- **Cold start < 2 dtk (SKIP):** butuh emulator/perangkat. Cara ukur nanti:
  `adb shell am start -W -n com.musictoday/.MainActivity` (atau
  `adb shell cmd activity report ...`), ulangi 3× setelah `adb shell pm
  clear com.musictoday`, ambil `TotalTime` terburuk; target < 2.000 ms
  di HP RAM 2–3 GB.
- **RAM resident < 100 MB saat memutar (SKIP):** butuh emulator/perangkat.
  Cara ukur nanti: putar lagu, `adb shell dumpsys meminfo com.musictoday`,
  ambil kolom PSS `TOTAL`; target < 100 MB. Perhatikan: `.so` Rust +
  ExoPlayer + Coil cache adalah penyumbang yang harus dipantau, bukan
  ditebak.
- **Dex & APK final (BELUM TERVERIFIKASI):** butuh build Gradle lolos
  (blocker saat ini). Begitu APK pertama ada, `measure-apk.sh <apk>`
  melaporkan ukuran, `.so`, dan dex dari isi APK.

## 7. Output nyata `scripts/measure-apk.sh` (mode komponen, 2026-12-21 ~01:55 WIB, HEAD `4126baf`)

```
== Anggaran: APK <= 5 MiB (5242880 B) | cold start < 2 dtk | RAM < 100 MB ==
== Repo: /home/hatch/workspace/musictoday-rebuild

--- komponen sumber (yang akan masuk APK) ---
.so arm64-v8a: 5760176 B (5.49 MiB / 5.76 MB)
  ELF 64-bit LSB shared object, ARM aarch64, version 1 (SYSV), dynamically linked, not stripped
  PERINGATAN: .so belum di-strip (masih ada .symtab) — buang-buang ukuran
.so armeabi-v7a: 3995888 B (3.81 MiB / 4.00 MB)
  ELF 32-bit LSB shared object, ARM, EABI5 version 1 (SYSV), dynamically linked, not stripped
  PERINGATAN: .so belum di-strip (masih ada .symtab) — buang-buang ukuran
Total .so kedua ABI (mentah): 9756064 B (9.30 MiB / 9.76 MB)
FAIL: .so kedua ABI saja sudah melebihi anggaran 5 MiB (kelebihan 4513184 B)
--- uji strip (salinan di /tmp, llvm-strip: /home/hatch/android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip) ---
.so arm64-v8a setelah strip: 3782632 B (3.61 MiB / 3.78 MB) (hemat 1977544 B, 34%)
.so armeabi-v7a setelah strip: 2420676 B (2.31 MiB / 2.42 MB) (hemat 1575212 B, 39%)
Total .so kedua ABI (strip): 6203308 B (5.92 MiB / 6.20 MB)
--- binding & sumber Kotlin ---
Binding UniFFI musictoday_core.kt: 122665 B (0.12 MiB / 0.12 MB) (3451 baris, sumber — BUKAN ukuran dex)
Sumber Kotlin main: 392862 B (0.37 MiB / 0.39 MB) (40 file — sumber, BUKAN dex; dex BELUM TERVERIFIKASI)
--- resource ---
res/ total: 7531 B (0.01 MiB / 0.01 MB)
  mipmap-xxxhdpi: 2460 B (0.00 MiB / 0.00 MB)
  mipmap-xxhdpi: 1852 B (0.00 MiB / 0.00 MB)
  mipmap-xhdpi: 1260 B (0.00 MiB / 0.00 MB)
  mipmap-hdpi: 984 B (0.00 MiB / 0.00 MB)
  mipmap-mdpi: 710 B (0.00 MiB / 0.00 MB)
  values: 265 B (0.00 MiB / 0.00 MB)
--- 10 file sumber terbesar (app/src, bukan yang masuk APK mentah-mentah) ---
  122665 B  /home/hatch/workspace/musictoday-rebuild/app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt
  48950 B  /home/hatch/workspace/musictoday-rebuild/app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt
  34962 B  /home/hatch/workspace/musictoday-rebuild/app/src/test/java/com/musictoday/player/PlayerRepositoryTest.kt
  33869 B  /home/hatch/workspace/musictoday-rebuild/app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt
  23965 B  /home/hatch/workspace/musictoday-rebuild/app/src/test/java/com/musictoday/player/PlayerRepository.kt
  20382 B  /home/hatch/workspace/musictoday-rebuild/app/src/test/java/com/musictoday/ui/home/HomeViewModelTest.kt
  16629 B  /home/hatch/workspace/musictoday-rebuild/app/src/main/java/com/musictoday/player/DownloadWorker.kt
  16623 B  /home/hatch/workspace/musictoday-rebuild/app/src/test/java/com/musictoday/data/local/EntityTest.kt
  15280 B  /home/hatch/workspace/musictoday-rebuild/app/src/test/java/com/musictoday/ui/search/SearchViewModelTest.kt
  14971 B  /home/hatch/workspace/musictoday-rebuild/app/src/main/java/com/musictoday/MainActivity.kt
--- konfigurasi build terkait ukuran ---
PERINGATAN: R8/minify NONAKTIF (isMinifyEnabled = false di app/build.gradle.kts) — dex akan besar
PERINGATAN: proguard-rules.pro hanya placeholder (1 baris komentar) — belum ada aturan keep/shrink
PERINGATAN: tidak ada abiFilters/splits — APK universal membawa SEMUA ABI
PERINGATAN: core/Cargo.toml tanpa [profile.release] (tanpa strip/lto/panic=abort/opt-level eksplisit)
--- skenario vs anggaran 5 MiB (5242880 B) ---
(.so disimpan TANPA kompresi di APK, jadi ukuran APK ~= jumlah komponen + dex + manifest + overhead zip)
  Kedua ABI, mentah (konfigurasi saat ini): .so 9756064 B (9.30 MiB / 9.76 MB) — GAGAL: .so saja sudah melebihi anggaran sebesar 4513184 B (4.30 MiB / 4.51 MB)
  Kedua ABI, setelah strip: .so 6203308 B (5.92 MiB / 6.20 MB) — GAGAL: .so saja sudah melebihi anggaran sebesar 960428 B (0.92 MiB / 0.96 MB)
  arm64 saja, mentah: .so 5760176 B (5.49 MiB / 5.76 MB) — GAGAL: .so saja sudah melebihi anggaran sebesar 517296 B (0.49 MiB / 0.52 MB)
  arm64 saja, setelah strip: .so 3782632 B (3.61 MiB / 3.78 MB) — sisa anggaran untuk dex+res+manifest+overhead: 1460248 B (1.39 MiB / 1.46 MB)
  armeabi-v7a saja, setelah strip: .so 2420676 B (2.31 MiB / 2.42 MB) — sisa anggaran untuk dex+res+manifest+overhead: 2822204 B (2.69 MiB / 2.82 MB)
  Catatan: dex BELUM TERVERIFIKASI (butuh build Gradle yang lolos).
  Skenario 'sisa anggaran >= 0' baru LOLOS bila dex+res+manifest+overhead muat di sisa itu.

--- yang TIDAK terukur di VM ini ---
SKIP: ukuran dex (tidak ada APK; Gradle diblokir)
SKIP: cold start < 2 dtk (butuh emulator/perangkat)
SKIP: RAM < 100 MB saat memutar (butuh emulator/perangkat)
SKIP: ukuran APK final (tidak ada APK)
HASIL: ada yang GAGAL / tidak terukur (lihat FAIL/SKIP/PERINGATAN di atas)
```
