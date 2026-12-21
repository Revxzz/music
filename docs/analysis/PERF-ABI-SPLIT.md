# Analisis Split ABI vs arm64-only — MusicToday Rebuild

- **Tanggal ukur:** 2026-12-21 01:47 WIB
- **Agen:** Worker P3 (Performa — analisis split ABI vs arm64-only)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Status tugas:** baca-saja. Tidak ada kode yang diubah, tidak ada Gradle yang dijalankan,
  tidak ada commit. Satu-satunya file yang ditulis adalah dokumen ini.
- **Keputusan:** **DIPUTUSKAN Malik 2026-12-21 02:12 WIB: split per ABI** —
  lihat §11. Diterapkan di `app/build.gradle.kts` (`splits.abi`).
- **Dokumen terkait:** `docs/PERF-BUDGET.md` (§2–§3, angka acuan),
  `docs/analysis/RELEASE-DISTRIBUTION.md` §4 (implikasi distribusi sideload,
  TIDAK DIPUTUSKAN), `docs/RELEASE.md` §2 item 4 (gate rilis ≤5 MB).

## 0. Ringkasan eksekutif

| Fakta | Nilai |
|---|---|
| Anggaran APK | ≤ 5 MiB = **5.242.880 B** (bila yang dimaksud 5.000.000 B desimal, semua kesimpulan tetap sama — lihat §1.3) |
| `.so` arm64-v8a mentah / setelah strip | 5.760.176 B / **3.782.632 B** (3,61 MiB) |
| `.so` armeabi-v7a mentah / setelah strip | 3.995.888 B / **2.420.676 B** (2,31 MiB) |
| `.so` universal (kedua ABI) setelah strip | **6.203.308 B (5,92 MiB)** — sudah lewat anggaran sebelum dex |
| Ukuran dex + res + manifest + overhead zip | **BELUM TERVERIFIKASI — tidak ada APK** (Gradle diblokir) |
| Opsi universal | **GAGAL secara matematis**, bahkan setelah strip |
| Opsi arm64-only | Satu-satunya opsi satu-APK yang mungkin — **hanya bila** dex+lainnya ≤ **1.460.248 B (1,39 MiB)** |
| Opsi split per ABI | Tiap APK memenuhi syarat ukuran yang sama dengan arm64-only untuk varian arm64, **plus** varian armv7 dengan sisa longgar 2.822.204 B (2,69 MiB); jangkauan perangkat dipertahankan penuh |
| **Rekomendasi P3** | **Split per ABI (dua APK sideload) + strip wajib + R8 aktif** — lihat §7 untuk alasan lengkap. Arm64-only hanya sebagai fallback bila split terbukti tidak bisa dioperasikan. Universal + pengecualian ukuran adalah jalan terakhir, bukan rencana. |

Satu kalimat: **target ≤5 MB tidak mungkin dengan APK universal; split per ABI
adalah satu-satunya opsi yang mempertahankan target ukuran SEKALIGUS
menjangkau HP 32-bit — segmen yang justru menjadi target "HP kentang" proyek ini.**

## 1. Angka terukur (sumber: repo, bukan tebakan)

### 1.1 Ukuran `.so` saat ini — diukur ulang 2026-12-21 01:47 WIB

| File | Mentah (B) | Setelah strip* (B) | Hemat strip |
|---|---|---|---|
| `core/jniLibs/arm64-v8a/libmusictoday_core.so` | 5.760.176 (5,49 MiB / 5,76 MB) | 3.782.632 (3,61 MiB / 3,78 MB) | 1.977.544 B (34,3%) |
| `core/jniLibs/armeabi-v7a/libmusictoday_core.so` | 3.995.888 (3,81 MiB / 4,00 MB) | 2.420.676 (2,31 MiB / 2,42 MB) | 1.575.212 B (39,4%) |
| **Total kedua ABI** | **9.756.064 (9,30 MiB / 9,76 MB)** | **6.203.308 (5,92 MiB / 6,20 MB)** | 3.552.756 B (36,4%) |

\* Strip diuji pada **salinan di `/tmp`** dengan `llvm-strip` NDK 27.2.12479018
(`$HOME/android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip`);
file repo tidak disentuh. Kedua `.so` masih `not stripped` (`file`).

Verifikasi salinan: SHA-256 `core/jniLibs/arm64-v8a/libmusictoday_core.so` =
`010e230b…4892f` identik dengan
`core/target/aarch64-linux-android/release/libmusictoday_core.so`;
SHA-256 varian armv7 = `a7394037…e01f93` identik dengan
`core/target/armv7-linux-androideabi/release/libmusictoday_core.so`.
Jadi `jniLibs` adalah salinan build release cargo-ndk — bukan build lama.

**Selisih vs `docs/PERF-BUDGET.md` §2.1:** angka di sana (diukur 2026-12-21 ~00:30 WIB,
HEAD `1f2c9c8`) adalah arm64 5.743.688 B / armv7 3.977.696 B mentah dan
3.772.112 B / 2.408.916 B setelah strip. Angka kini lebih besar
**+16.488 B (arm64) dan +18.192 B (armv7) mentah**; setelah strip
+10.520 B dan +11.760 B. Penyebab: `.so` di-`jniLibs` di-rebuild 2026-12-20 17:20 WIB
(setelah PERF-BUDGET ditulis). Selisih <0,5% dan **tidak mengubah satu pun
kesimpulan** — semua skenario yang gagal di PERF-BUDGET tetap gagal,
skenario yang mungkin tetap mungkin dengan sisa hanya ~11 KB lebih kecil.
Angka di dokumen ini adalah angka terbaru dan yang dipakai di semua tabel
berikut. `docs/analysis/PERF-APK-COMPONENTS.md` **tidak ada** di repo
(diperiksa 2026-12-21 01:47 WIB); tidak ada dokumen komponen lain yang
bisa dirujuk selain PERF-BUDGET.

### 1.2 Konfigurasi build saat ini (`app/build.gradle.kts`, dibaca 2026-12-21 01:47 WIB)

| Item | Kondisi | Dampak ke analisis ini |
|---|---|---|
| `minSdk` / `targetSdk` / `compileSdk` | 24 / 35 / 35 | minSdk 24 (Android 7.0) tidak memfilter ABI: HP 32-bit API 24+ tetap tercakup; menaikkan minSdk bukan pengganti keputusan ABI |
| `versionCode` / `versionName` | 1 / `1.0.0` | Basis skema versionCode §5 |
| `isMinifyEnabled` (R8) | `false` | Dex dikirim tanpa shrink — penentu akhir yang belum terukur (§6) |
| `proguard-rules.pro` | Placeholder, 1 baris komentar | Belum ada aturan keep/shrink (UniFFI/JNA, Room, Media3, WorkManager) |
| `abiFilters` / `splits.abi` | **Tidak ada** | APK universal membawa semua ABI — konfigurasi yang gagal target (§3) |
| `core/Cargo.toml` `[profile.release]` | **Tidak ada** | Tanpa `strip`/`lto`/`panic`/`opt-level` eksplisit; strip saat ini bukan bagian build |
| ABI yang dibangun | Hanya `arm64-v8a` + `armeabi-v7a` | **Tidak ada `.so` x86/x86_64** — emulator x86 dan Chromebook Intel sudah terkecuali di SEMUA opsi, termasuk universal. Bukan kehilangan baru dari opsi mana pun |

Komponen non-`.so` (dari PERF-BUDGET §2.2, tidak berubah secara material):
sumber Kotlin `app/src/main/java` 332.538 B (40 file — **sumber, bukan dex**),
binding UniFFI 119.184 B (3.356 baris — sumber, bukan dex),
`app/src/main/res/` 7.531 B (hanya launcher icon + `values/`).
Resource praktis tidak berpengaruh ke anggaran (0,01 MiB).

### 1.3 Model perhitungan ukuran APK

`.so` disimpan **tanpa kompresi** di dalam APK (praktik standar AGP agar bisa
di-`mmap`), sehingga:

> **Ukuran APK ≈ ukuran `.so` (yang dibawa varian itu) + D**

dengan **D = dex + resource + manifest + overhead zip**, dan D **BELUM
TERVERIFIKASI** (tidak ada APK; Gradle diblokir). Semua perkiraan ukuran APK
di dokumen ini dinyatakan sebagai **`.so` + D** dan sebagai **sisa anggaran
untuk D**. Ini bukan kelemahan analisis — ini justru hasil utamanya:
tiap opsi bisa dinyatakan lolos/gagal sebagai ambang batas D yang terukur.

Ambang batas D per opsi (anggaran 5 MiB = 5.242.880 B, `.so` setelah strip):

| Opsi | `.so` setelah strip | Sisa anggaran untuk D (B) | Syarat lolos |
|---|---|---|---|
| Universal (2 ABI) | 6.203.308 | **−960.428 (−0,92 MiB)** | Mustahil: D tidak bisa negatif |
| arm64-only | 3.782.632 | **+1.460.248 (+1,39 MiB)** | D ≤ 1,39 MiB |
| armv7-only (pembanding, bukan rekomendasi) | 2.420.676 | **+2.822.204 (+2,69 MiB)** | D ≤ 2,69 MiB |
| Split — varian arm64 | 3.782.632 | +1.460.248 (+1,39 MiB) | D ≤ 1,39 MiB |
| Split — varian armv7 | 2.420.676 | +2.822.204 (+2,69 MiB) | D ≤ 2,69 MiB |

Tanpa strip, semua opsi gagal: arm64 mentah saja sudah −517.296 B,
universal mentah −4.513.184 B. **Strip adalah prasyarat semua opsi,
bukan pilihan.**

Catatan satuan: bila anggaran LEDGER yang dimaksud adalah 5.000.000 B
desimal (bukan 5 MiB), sisa untuk D menjadi: universal strip −1.203.308 B
(tetap gagal), arm64 strip +1.217.368 B (1,22 MB), armv7 strip +2.579.324 B.
Kesimpulan tidak berubah; hanya ambang arm64 yang menyempit 242.880 B.

## 2. Cakupan perangkat: arm64 vs armv7 — apa kata data publik

### 2.1 Peringatan metodologi: tidak ada angka resmi Google

Google **tidak mempublikasikan** pangsa ABI di antara perangkat aktif.
Dashboard distribusi resmi Google hanya memuat API level, ukuran layar,
dan sejenisnya — bukan ABI (dikonfirmasi oleh riset TwoHops 2026-09-01,
yang memeriksa sumber primer dan menyimpulkan tidak ada angka first-party).
Artinya **setiap persentase ABI adalah estimasi pihak ketiga atau ukuran
populasi yang berbeda**, dan dokumen ini tidak menyamakan populasi yang
berbeda. Secara khusus:

- **Tidak ada data ABI khusus Indonesia** yang ditemukan. Tidak ada angka
  "pangsa arm64 di Indonesia" yang dikutip di sini — klaim semacam itu
  akan menjadi fabrikasi. Yang ada adalah data global + fakta bahwa
  segmen HP murah di pasar berkembang masih memasok perangkat 32-bit
  (lihat §2.3).
- **Tidak ada data ABI instalasi MusicToday** — aplikasi belum pernah
  dirilis. Satu-satunya cara mendapat angka yang benar untuk pengguna
  kita adalah data instalasi sendiri setelah rilis (Play Console "Reach
  and devices" bila ke Play; atau survei pengguna bila sideload).

### 2.2 Dua lensa yang bertentangan — dan mengapa keduanya benar

| Lensa | arm64-v8a | armeabi-v7a | Sumber | Yang diukur |
|---|---|---|---|---|
| **A. Katalog perangkat Google Play** (semua perangkat yang pernah lolos sertifikasi Play dan masih eligible) | **44,6%** (12.515 dari 28.077 perangkat) | **54,3%** (15.247) | soft9.us, "Android is still 54% 32-bit", 2026-04-24, data katalog Play (n=28.077) — https://www.soft9.us/blog/android-is-still-54-percent-32-bit | Model perangkat yang *pernah ada*, bukan perangkat yang *aktif dipakai*. Bobotnya berat ke perangkat lama yang masih tersertifikasi |
| **B. Perangkat aktif / pengiriman baru** | **~80–95%** (rentang estimasi pihak ketiga) | **~5–20%** | Google analytics dashboard ~80% 64-bit pada install base aktif di pasar maju (dikutip soft9.us yang sama); ~85% arm64 / ~15% arm32 (blamechris.com, apk-size-optimization, 2025-12-21); ~95% HP modern (2020+) adalah arm64 (gptoapk.com); 87% smartphone yang dikirim global Q2 2024 memakai Arm64 (GSMA Intelligence, dikutip electronnexus.com) | Perangkat yang aktif dipakai / baru terjual — populasi yang relevan untuk pengguna baru |

Kedua lensa tidak bertentangan: katalog menghitung **model yang pernah
disertifikasi** (termasuk HP 2015–2020 yang masih beredar sebagai
perangkat kedua/ketiga), sedangkan estimasi aktif menghitung **perangkat
yang dipakai hari ini**. Untuk keputusan produk, lensa B lebih relevan —
tetapi lensa A adalah peringatan bahwa ekor 32-bit itu **besar dalam
jumlah model dan tidak hilang pada 2027** (soft9.us: "This means the 54%
number isn't going away by 2027").

Fakta penyeimbang dari sumber primer (bukan estimasi):

- **Google Play mewajibkan 64-bit sejak 1 Agustus 2019** untuk aplikasi
  baru dan update yang mengandung native code, dan sejak 1 Agustus 2021
  Play berhenti menyajikan aplikasi tanpa versi 64-bit ke perangkat
  64-bit (Android Developers Blog, 2019-01 — https://android-developers.googleblog.com/2019/01/get-your-apps-ready-for-64-bit.html;
  dok. Android Developers "Support 64-bit architectures" —
  https://developer.android.com/games/optimize/64-bit).
  Ini kebijakan **Play Store**; distribusi kita adalah **sideload via
  GitHub Releases** (`docs/analysis/RELEASE-DISTRIBUTION.md`), jadi
  aturan itu tidak mengikat kita secara hukum — tetapi ia adalah sinyal
  arah ekosistem: perangkat 64-bit-only sudah ada (Pixel 7 ke atas
  hanya 64-bit, dikutip TwoHops —
  https://github.com/minlaxz/twohops/blob/HEAD/docs/research/android-abi-popularity.md).
- **Perangkat 64-bit bisa menjalankan APK 32-bit, tidak sebaliknya.**
  HP arm64 menjalankan APK armeabi-v7a (mode 32-bit); HP armeabi-v7a
  *tidak bisa* menjalankan APK arm64 sama sekali (instalasi gagal).
  Konsekuensinya: APK armv7-only mencakup ~100% perangkat ARM
  (dengan mengorbankan mode 64-bit di HP modern), sedangkan APK
  arm64-only mencakup hanya perangkat 64-bit.

### 2.3 Mengapa ekor 32-bit relevan khusus untuk target proyek ini

Target pengguna proyek ini adalah **HP kentang Indonesia (RAM 2–3 GB)** —
tepat segmen tempat ekor 32-bit hidup paling lama:

- Chipset 32-bit-only masih diproduksi/dijual di HP <$100 pasar berkembang
  pada 2024–2025: Helio A22 (2018), Helio A20 (2020), dan berbagai
  chipset 4-core Cortex-A53 tanpa merek (soft9.us, 2026-04-24).
- HP kentang di Indonesia umumnya adalah HP lama yang dibeli bekas atau
  HP baru termurah — bukan HP yang tercermin dalam statistik "pengiriman
  global Q2 2024" yang didominasi segmen menengah-atas.
- Oleh karena itu **risiko eksklusi arm64-only terhadap audiens kita
  lebih besar daripada yang disarankan angka global ~85–95%** — tetapi
  berapa persen tepatnya **tidak dapat dihitung** tanpa data instalasi
  sendiri. Dokumen ini tidak mengarang angka Indonesia; ia menyatakan
  arah risikonya (ke atas) dan ketidakpastiannya.

## 3. Opsi 1 — APK universal (kedua ABI, konfigurasi saat ini)

| Dimensi | Nilai |
|---|---|
| Perkiraan ukuran APK | `.so` mentah 9.756.064 B + D → **≥ 9,76 MB**; setelah strip 6.203.308 B + D → **≥ 6,20 MB**. Keduanya di atas anggaran sebelum D dihitung |
| Vs anggaran 5 MiB | GAGAL: mentah lewat 4.513.184 B (4,30 MiB); setelah strip pun lewat **960.428 B (0,92 MiB)** |
| Perangkat tercakup | Semua perangkat ARM (arm64 + armv7). Satu-satunya opsi dengan cakupan 100% dalam satu file |
| Perangkat terkecuali | Tidak ada (ARM). x86/x86_64 sudah terkecuali karena tidak ada `.so`-nya — sama di semua opsi |
| Dampak distribusi | Paling sederhana: 1 file, 1 checksum, 1 tautan, tidak ada risiko salah unduh, update menimpa aman |
| Dampak maintenance | Paling sederhana: 1 build, 1 pengujian instalasi. Tidak ada kode `splits`/`abiFilters` |
| Risiko | **Risiko ukuran fatal dan tidak bisa diperbaiki dari sisi distribusi.** Satu-satunya jalan agar universal lolos adalah mengecilkan `.so` gabungan ≥ 960.428 B *di luar* strip — misalnya `opt-level="z"` + LTO + `panic="abort"` di `[profile.release]` — yang dampaknya BELUM TERVERIFIKASI dan `.text` arm64 saja 2.392.632 B (PERF-BUDGET §2.1) sehingga penghematan sebesar itu tidak dijamin. Mengandalkan ini berarti menunda keputusan dengan harapan optimasi yang belum terukur |
| Verdict | **GAGAL. Bukan opsi.** Satu-satunya jalan adalah pengecualian ukuran tercatat yang disetujui Malik (klausul LEDGER, `docs/RELEASE.md` §2 item 4: "gagal target = tidak rilis, kecuali pengecualian dicatat dan disetujui Malik") — dan pengecualian itu berarti target "BEAT APK asli (4,0 MB)" gugur: APK universal strip ~6,2 MB + D akan ~55%+ lebih besar dari APK asli |

## 4. Opsi 2 — arm64-only (satu APK, `abiFilters "arm64-v8a"`)

| Dimensi | Nilai |
|---|---|
| Perkiraan ukuran APK | Setelah strip: **3.782.632 B + D**. Lolos (≤ 5.242.880 B) bila dan hanya bila **D ≤ 1.460.248 B (1,39 MiB)**; bila D = 1,0 MB (ilustrasi, §6) → APK ≈ 4,78 MB; bila D = 1,5 MB → APK ≈ 5,28 MB, GAGAL |
| Vs anggaran 5 MiB | **Satu-satunya opsi satu-APK yang mungkin.** Tanpa strip gagal (−517.296 B) |
| Perangkat tercakup | Hanya perangkat 64-bit (arm64-v8a). Menurut lensa B (§2.2): ~80–95% perangkat aktif global; menurut lensa A (katalog): hanya 44,6% model tersertifikasi. Angka Indonesia: **tidak diketahui** |
| Perangkat terkecuali | **Semua HP 32-bit-only (armeabi-v7a)** — HP lama dan HP baru termurah <$100 (Helio A22/A20 dkk). Pengguna ini tidak bisa memasang sama sekali (bukan "jalan lambat", melainkan instalasi gagal). Inilah segmen HP kentang yang menjadi target proyek |
| Dampak distribusi | Paling sederhana: 1 file (`musictoday-1.0.0-1-arm64-v8a.apk` sesuai skema R6), 1 checksum, tidak ada risiko salah unduh, update menimpa aman. Halaman rilis wajib menyatakan eksplisit di bagian atas: "Hanya untuk HP 64-bit; HP 32-bit lama tidak didukung" (RELEASE-DISTRIBUTION §4.4) |
| Dampak maintenance | Paling sederhana: 1 build Rust (target `aarch64-linux-android` saja), 1 pengujian instalasi. Target `armv7-linux-androideabi` bisa dihapus dari pipeline — tetapi menghapusnya berarti kehilangan kemampuan membangun varian armv7 selamanya sampai dipulihkan |
| Risiko | 1. **Risiko eksklusi produk**: memotong tepat segmen termurah — kontradiksi dengan positioning "HP kentang". 2. **Risiko D**: bila dex ternyata > 1,39 MiB, opsi ini gagal juga dan tidak ada jalan keluar dalam opsi ini kecuali optimasi Rust lanjutan atau pengecualian. 3. **Risiko Play di masa depan**: bila suatu hari masuk Play Store, APK arm64-only saja memenuhi syarat 64-bit (Play mewajibkan 64-bit, bukan 32-bit) — jadi dari sisi Play opsi ini aman; risikonya murni jangkauan pengguna, bukan kepatuhan |
| Verdict | **Mungkin dari sisi ukuran, mahal dari sisi jangkauan.** Layak hanya bila Malik memutuskan segmen 32-bit boleh ditinggalkan — atau bila split terbukti tidak bisa dioperasikan |

## 5. Opsi 3 — Split per ABI (dua APK: arm64-v8a + armeabi-v7a)

| Dimensi | Nilai |
|---|---|
| Perkiraan ukuran APK | Varian arm64: **3.782.632 B + D** (sama persis dengan opsi 2; lolos bila D ≤ 1,39 MiB). Varian armv7: **2.420.676 B + D** (lolos bila D ≤ 2,69 MiB — longgar). Total unduhan per pengguna tetap satu file; tidak ada pengguna yang mengunduh keduanya |
| Vs anggaran 5 MiB | **Per APK** memenuhi syarat dengan ambang yang sama (arm64) atau lebih longgar (armv7) daripada opsi 2. Klaim "≤5 MB" dapat dipertahankan per APK |
| Perangkat tercakup | **Semua perangkat ARM** — sama dengan universal. HP 64-bit mendapat `.so` 64-bit native; HP 32-bit mendapat `.so` 32-bit native. Tidak ada perangkat yang dikorbankan |
| Perangkat terkecuali | Tidak ada (ARM). x86/x86_64 sama terkecualinya seperti semua opsi |
| Dampak distribusi | **Ini satu-satunya biaya nyata opsi ini.** Dua file per rilis + dua checksum + panduan "APK mana untuk HP saya?" (RELEASE-DISTRIBUTION §4.3): file arm64 paling atas, lalu armv7, lalu `SHA256SUMS.txt`; nama file `musictoday-<versionName>-<versionCode>-<abi>.apk`. Distribusi kita sideload (GitHub Releases), jadi **tidak ada Play Store yang memilihkan APK yang benar** — pengguna memilih sendiri. Risiko salah unduh = "aplikasi tidak terpasang" tanpa penjelasan; mitigasinya adalah pelabelan + panduan 3 baris, bukan teknologi. Update lintas ABI gagal (APK arm64 tidak bisa meng-update instalasi armv7 dan sebaliknya) — pengguna yang salah pilih di rilis berikutnya harus uninstall dulu (RELEASE-DISTRIBUTION §4.2) |
| Dampak maintenance | Dua build Rust per rilis (kedua target sudah ada dan sudah terbangun — `core/target/aarch64-linux-android/release` dan `core/target/armv7-linux-androideabi/release`), dua pengujian instalasi, dua checksum, halaman rilis lebih panjang. Kode Kotlin **sama** di kedua varian (dex D identik) — tidak ada cabang kode per ABI. Perubahan build: satu blok `splits.abi` (atau dua build `abiFilters`) di `app/build.gradle.kts`; lihat §5.1. Tidak ada perubahan kode aplikasi |
| Risiko | 1. **Risiko D pada varian arm64** — sama seperti opsi 2: bila D > 1,39 MiB, varian arm64 gagal target walau varian armv7 lolos. Split **tidak** menyelamatkan arm64 dari dex yang meluber; ia hanya menyelamatkan jangkauan. 2. **Risiko salah unduh pengguna awam** (di atas) — terukur setelah rilis lewat laporan "tidak terpasang". 3. **Risiko operasional rilis ganda** — dua artefak berarti dua peluang salah unggah/salah checksum; mitigasi: checklist rilis + `SHA256SUMS.txt`. 4. **Risiko versionCode** — lihat §5.2: skema Play (code berbeda per ABI) bertentangan dengan aturan sideload R6 (code sama); harus diputuskan implementasinya sebelum build rilis pertama |
| Verdict | **Opsi terbaik secara keseluruhan.** Satu-satunya opsi yang mempertahankan target ukuran DAN jangkauan penuh. Biayanya adalah kompleksitas distribusi — biaya yang sudah diantisipasi R6 (§4.3) dan dibayar sekali per rilis, bukan per pengguna |

### 5.1 Mekanisme build (usulan, belum diterapkan — bukan keputusan)

Dua mekanisme AGP yang setara untuk sideload; keduanya menghasilkan dua APK
dari satu codebase, dex identik:

```kotlin
// Opsi A — splits.abi (AGP menghasilkan 2 APK sekaligus)
android {
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }
}
```

```kotlin
// Opsi B — abiFilters per build (dua build terpisah, satu ABI tiap build)
// build 1: ndk { abiFilters += "arm64-v8a" }
// build 2: ndk { abiFilters += "armeabi-v7a" }
```

Catatan: **AAB (Android App Bundle) bukan rekomendasi untuk kanal ini.**
AAB unggul bila distribusi lewat Play Store (Play yang memilihkan APK);
kanal kita GitHub Releases sideload — AAB tidak bisa dipasang langsung
dan butuh `bundletool` untuk mengekstrak APK, menambah langkah tanpa
manfaat. Bila suatu hari pindah ke Play, AAB menjadi opsi utama dan
analisis ini harus direvisi.

### 5.2 versionCode: konflik skema Play vs aturan sideload R6 — perlu diperhatikan

- **Skema Play (multi-APK):** tiap APK varian mendapat `versionCode`
  berbeda (konvensi AGP: `versionCode` dasar × 1000 + kode ABI) agar Play
  bisa membedakan dan menyajikan varian yang benar, dan agar update
  lintas varian terurut.
- **Aturan sideload R6** (`docs/analysis/RELEASE-DISTRIBUTION.md` §4.3
  poin 4, §5): **kedua APK memakai `versionCode` yang SAMA** dalam satu
  rilis (satu pasangan versionName/versionCode per rilis), karena Android
  tidak punya mekanisme "pilih APK berdasarkan ABI" di sideload — code
  berbeda hanya menimbulkan kebingungan update.
- **Implikasi:** bila memakai `splits.abi` bawaan AGP, `versionCode`
  override per ABI aktif secara default — agen build harus menonaktifkannya
  (atau memakai Opsi B dengan `versionCode` yang sama di kedua build)
  agar sesuai aturan R6. Ini detail implementasi untuk agen build, bukan
  keputusan N6 — tetapi bila tidak ditangani, rilis split akan melanggar
  aturan versioning yang sudah ditetapkan R6. Skema saat ini:
  `versionCode = 1`, `versionName = "1.0.0"` (`app/build.gradle.kts:15-16`).

### 5.3 Opsi pembanding yang ditolak: armv7-only

Demi kelengkapan: APK armeabi-v7a saja (strip 2.420.676 B + D, sisa
2.822.204 B) adalah yang **paling longgar dari sisi ukuran** dan mencakup
~100% perangkat ARM — karena HP 64-bit bisa menjalankan kode 32-bit.
Namun ia mengorbankan semua HP 64-bit modern ke mode 32-bit, melanggar
arah ekosistem (Play mewajibkan 64-bit; perangkat 64-bit-only seperti
Pixel 7+ **tidak bisa** memasang APK 32-bit-only), dan bukan rekomendasi
siapa pun (PERF-BUDGET §3, RELEASE-DISTRIBUTION §4.1). Dicatat hanya
agar tidak ada yang mengusulkannya belakangan tanpa melihat penolakan ini.

## 6. Sensitivitas terhadap D (dex + lainnya) — satu-satunya yang belum diketahui

D tidak dapat diestimasi dari sumber Kotlin: 332.538 B sumber (termasuk
binding UniFFI 119.184 B) **bukan** dex. Dex berasal dari kompilasi
Kotlin + library: Compose BOM 2024.12.00 + Material3, Navigation Compose,
Media3 1.5.0 (ExoPlayer + session + common), Room 2.6.1, WorkManager
2.10.0, OkHttp 4.12.0, JNA 5.16.0, Coil3 3.0.4, coroutines, lifecycle —
semuanya tanpa R8 saat ini (`isMinifyEnabled = false`). Tidak ada angka
dex kredibel yang bisa ditulis sebelum build pertama; dokumen ini tidak
mengarangnya.

Tabel berikut adalah **ILUSTRASI sensitivitas, bukan estimasi** — tiap baris
menjawab "bila D sebesar X, berapa ukuran APK-nya":

| Bila D = | APK arm64 (strip) | APK armv7 (strip) | APK universal (strip) |
|---|---|---|---|
| 0,50 MiB (524.288 B) | 4.306.920 B (4,11 MiB) — LOLOS | 2.944.964 B (2,81 MiB) — LOLOS | 6.727.596 B (6,42 MiB) — GAGAL |
| 1,00 MiB (1.048.576 B) | 4.831.208 B (4,61 MiB) — LOLOS | 3.469.252 B (3,31 MiB) — LOLOS | 7.251.884 B (6,92 MiB) — GAGAL |
| 1,39 MiB (1.460.248 B) | 5.242.880 B (5,00 MiB) — LOLOS (batas) | 3.880.924 B (3,70 MiB) — LOLOS | 7.663.556 B (7,31 MiB) — GAGAL |
| 1,50 MiB (1.572.864 B) | 5.355.496 B (5,11 MiB) — **GAGAL** | 3.993.540 B (3,81 MiB) — LOLOS | 7.776.172 B (7,42 MiB) — GAGAL |
| 2,00 MiB (2.097.152 B) | 5.879.784 B (5,61 MiB) — **GAGAL** | 4.517.828 B (4,31 MiB) — LOLOS | 8.300.460 B (7,92 MiB) — GAGAL |
| 2,69 MiB (2.822.204 B) | 6.604.836 B (6,30 MiB) — **GAGAL** | 5.242.880 B (5,00 MiB) — LOLOS (batas) | 9.025.512 B (8,61 MiB) — **GAGAL** |

Bacaan tabel: **universal gagal pada semua nilai D** (bahkan D = 0);
arm64 (baik opsi 2 maupun varian arm64 opsi 3) gagal bila D melewati
1,39 MiB; armv7 bertahan sampai D 2,69 MiB. Karena D yang sama dipakai
ketiga opsi, **nasib varian arm64 ditentukan sepenuhnya oleh D** —
dan D baru diketahui dari APK pertama.

## 7. Perbandingan ringkas ketiga opsi

| Kriteria | (1) Universal | (2) arm64-only | (3) Split per ABI |
|---|---|---|---|
| Ukuran APK (strip, + D) | 6.203.308 + D — **GAGAL pasti** | 3.782.632 + D — lolos bila D ≤ 1,39 MiB | arm64: 3.782.632 + D; armv7: 2.420.676 + D — lolos per APK dengan ambang sama (arm64) / longgar (armv7) |
| Cakupan perangkat ARM | 100% | Hanya 64-bit (~80–95% aktif global; % Indonesia tidak diketahui; katalog Play 44,6%) | 100% |
| Yang terkecuali | — | Semua HP 32-bit-only (Helio A22/A20, HP <$100) — segmen target | — |
| Distribusi (sideload GitHub) | 1 file, 1 checksum | 1 file, 1 checksum | 2 file, 2 checksum, panduan pilih ABI, risiko salah unduh |
| versionCode | 1 code | 1 code | 1 code untuk kedua APK (aturan R6) — perlu nonaktifkan override AGP |
| Maintenance build | 1 build | 1 build Rust | 2 build Rust (kedua target sudah ada), 2 uji instalasi |
| Maintenance kode | — | — | Nol cabang kode per ABI (dex identik) |
| Risiko utama | Target ukuran gugur → butuh pengecualian Malik | Eksklusi segmen HP kentang 32-bit | Salah unduh pengguna; D > 1,39 MiB tetap menggagalkan varian arm64 |
| Klaim "BEAT APK asli 4,0 MB" | Gugur (≥ 6,2 MB) | Bisa dipertahankan (bila D muat) | Bisa dipertahankan per APK |
| Kepatuhan Play 64-bit (bila ke Play kelak) | Memenuhi | Memenuhi | Memenuhi (varian arm64 ada) |

## 8. Rekomendasi P3 (untuk keputusan N6 Malik)

**Rekomendasi: Opsi 3 — split per ABI — dengan prasyarat kumulatif berikut:**

1. **Strip `.so` menjadi bagian build** (wajib untuk semua opsi):
   tambah `[profile.release] strip = true` (atau `"symbols"`) di
   `core/Cargo.toml`, verifikasi dengan `./scripts/measure-apk.sh`.
   Hemat terukur: 1.977.544 B (arm64) + 1.575.212 B (armv7).
2. **Split per ABI** (`splits.abi` atau dua build `abiFilters`), dua APK
   sideload dengan `versionCode` SAMA (aturan R6 §4.3), nama file
   `musictoday-<versionName>-<versionCode>-<abi>.apk`, file arm64
   paling atas di halaman rilis + panduan "APK mana untuk HP saya?"
   3 baris.
3. **Aktifkan R8 + isi `proguard-rules.pro`** (`isMinifyEnabled = true`,
   `isShrinkResources = true`, aturan keep UniFFI/JNA, Room, Media3,
   WorkManager) — karena D adalah penentu akhir dan saat ini dex
   dikirim tanpa shrink sama sekali. Aturan yang salah merusak runtime,
   jadi ini tugas agen build/QA dengan pengujian, bukan klaim di sini.
4. **Jangan putuskan N6 sebelum APK pertama diukur.** Urutan:
   Gradle lolos → build release (strip + split + R8) →
   `./scripts/measure-apk.sh app-release.apk` per varian → bila D ≤
   1,39 MiB: split LOLOS, N6 diputuskan dengan angka nyata; bila
   D > 1,39 MiB: laporkan angka dex nyata, lalu koordinator memutuskan
   antara optimasi Rust lanjutan (`opt-level = "z"`, `lto = true`,
   `codegen-units = 1`, `panic = "abort"` — dampak BELUM TERVERIFIKASI),
   atau pengecualian LEDGER.

**Mengapa bukan arm64-only:** split memberikan ukuran per APK yang
**identik** dengan arm64-only bagi pengguna arm64 (file yang sama, D yang
sama) — pengguna arm64 tidak membayar apa pun atas keberadaan varian
armv7. Satu-satunya yang dibayar adalah kompleksitas distribusi (dua file,
panduan pilih ABI), yang sudah diantisipasi R6. Menukar jangkauan penuh
ke segmen HP kentang 32-bit dengan penghematan nol byte bagi pengguna
arm64 adalah pertukaran yang buruk. Arm64-only hanya layak sebagai
fallback bila operasional dua APK terbukti tidak bisa dijalankan
(misalnya tingkat salah unduh yang tinggi setelah rilis) — dan itu pun
keputusan produk Malik, bukan keputusan teknis.

**Mengapa bukan universal + pengecualian:** pengecualian berarti target
≤5 MB dan klaim "BEAT APK asli" gugur sebelum rilis pertama, padahal
ada opsi (split) yang mempertahankan keduanya tanpa mengorbankan
perangkat apa pun.

## 9. Yang masih belum bisa dihitung tanpa APK pertama

Daftar ini adalah batas analisis — bukan kekurangan yang bisa ditutup
dengan estimasi:

1. **Ukuran dex (D) per varian** — penentu akhir lolos/gagal varian arm64
   (ambang 1.460.248 B). Butuh: build Gradle lolos → APK release →
   `measure-apk.sh <apk>` (mode APK sudah ada di skrip). Termasuk efek
   R8 (berapa yang dihemat) dan apakah aturan keep merusak runtime
   (UniFFI/JNA, Room, Media3).
2. **Ukuran APK final per varian** — `.so` + D + overhead zip/manifest
   nyata. Overhead zip diperkirakan kecil, tetapi "diperkirakan" bukan
   "terukur".
3. **Apakah strip + optimasi Cargo lebih lanjut aman** — strip teruji
   pada salinan (ukuran), belum teruji bahwa `.so` hasil strip tetap
   me-load dan UniFFI tetap berfungsi di perangkat; `opt-level="z"`/LTO/
   `panic="abort"` belum teruji sama sekali (dampak ukuran dan perilaku
   panic di JNI).
4. **Cold start < 2 detik dan RAM < 100 MB** — butuh emulator/perangkat
   (PERF-BUDGET §6). Split vs arm64-only tidak mengubah keduanya secara
   material untuk pengguna arm64 (file identik); varian armv7 di HP
   32-bit adalah konfigurasi yang belum pernah diuji performanya.
5. **Pangsa arm64 vs armv7 di kalangan pengguna kita (Indonesia, HP
   kentang)** — tidak ada data publik Indonesia; hanya bisa diketahui
   dari data instalasi sendiri setelah rilis. Angka global §2.2 adalah
   konteks, bukan pengganti.
6. **Tingkat salah unduh pada split sideload** — hanya terukur setelah
   rilis (laporan "aplikasi tidak terpasang" / unduhan ulang varian lain).
   Mitigasi sudah ada di R6 §4.3; efektivitasnya belum teruji.
7. **Biaya build/CI dua target Rust** — kedua target sudah terbangun di
   repo ini, tetapi waktu build rilis ganda dan kebutuhan NDK per target
   belum diukur dalam pipeline Gradle (Gradle diblokir).

## 10. Sumber

Angka repo (terukur 2026-12-21 01:47 WIB, HEAD `4126baf`):
`core/jniLibs/*/libmusictoday_core.so` (stat + sha256sum),
`core/target/<triple>/release/libmusictoday_core.so`,
uji strip salinan `/tmp` dengan `llvm-strip` NDK 27.2.12479018,
`app/build.gradle.kts` (minSdk 24, targetSdk 35, versionCode 1,
versionName 1.0.0, minify false, tanpa abiFilters/splits),
`core/Cargo.toml` (tanpa `[profile.release]`),
`docs/PERF-BUDGET.md` §2–§3, `docs/analysis/RELEASE-DISTRIBUTION.md` §4–§5,
`docs/RELEASE.md` §2 item 4.

Data pasar publik (diakses 2026-12-21):

- soft9.us, "Android is still 54% 32-bit. That changes how you ship apps.",
  2026-04-24 — katalog perangkat Google Play n=28.077: armeabi-v7a 54,3% /
  arm64-v8a 44,6%; install base aktif ~80% 64-bit (pasar maju); chipset
  32-bit-only Helio A22/A20 masih dijual di HP <$100 pasar berkembang.
  https://www.soft9.us/blog/android-is-still-54-percent-32-bit
- minlaxz/TwoHops, "Which Android ABI do real devices need?" (research,
  2026-09-01) — tidak ada angka first-party Google/Arm untuk pangsa ABI
  perangkat aktif; Play mewajibkan 64-bit sejak 2019; Pixel 7+ 64-bit-only.
  https://github.com/minlaxz/twohops/blob/HEAD/docs/research/android-abi-popularity.md
- Android Developers Blog, "Get your apps ready for the 64-bit requirement",
  2019-01 — kewajiban 64-bit Play: 1 Agu 2019 (aplikasi/update baru),
  1 Agu 2021 (Play berhenti menyajikan aplikasi tanpa 64-bit ke perangkat
  64-bit). https://android-developers.googleblog.com/2019/01/get-your-apps-ready-for-64-bit.html
- Android Developers, "Support 64-bit architectures".
  https://developer.android.com/games/optimize/64-bit
- blamechris.com, "apk-size-optimization" (2025-12-21) — estimasi ~85%
  arm64 / ~15% arm32. https://www.blamechris.com/archery-apprentice-docs/developer-guide/architecture/apk-size-optimization
- ElectronNexus, "Arm64 Explained" — 87% smartphone yang dikirim global
  Q2 2024 memakai Arm64 (GSMA Intelligence).
  https://electronnexus.com/smartphones/arm64-explained-what-it-is-how-to-identify-it
- gptoapk.com, "Android APK Architecture Guide" — ~95% HP modern (2020+)
  adalah arm64. https://www.gptoapk.com/en/blog/android-apk-architecture-arm64-arm-x86-guide

---

*Dokumen ini analisis baca-saja (worker P3). Tidak memutuskan N6.
Tidak ada file lain yang ditulis/diubah; tidak ada Gradle dijalankan;
tidak ada commit.*

## 11. Keputusan N6 — DIPUTUSKAN

- **Diputuskan Malik 2026-12-21 02:12 WIB: split per ABI** (Opsi 3, §5).
- Diterapkan: konfigurasi `splits.abi` di `app/build.gradle.kts`
  (`isEnable = true`, `reset()`, `include("arm64-v8a", "armeabi-v7a")`,
  `isUniversalApk = false`). Target ≤5 MB berlaku **per APK per ABI**;
  APK universal ditinggalkan; arm64-only hanya fallback bila split
  terbukti tidak bisa dioperasikan.
- `docs/PLAN.md` (Global Constraints + Task 6) dan `docs/PERF-BUDGET.md`
  (§1, §2.4, §4, §5) diperbarui mengikuti keputusan ini.
- Prasyarat P3 §8 yang **BELUM** diterapkan (tindak lanjut, bukan bagian
  dari keputusan ini):
  1. Strip `.so` sebagai bagian build (`[profile.release] strip = true`
     di `core/Cargo.toml`) — tidak ada pengaturan strip di
     `app/build.gradle.kts`, jadi tidak ditambahkan di sini (tidak mengarang).
  2. R8 aktif + isi `proguard-rules.pro` (`isMinifyEnabled = true`,
     `isShrinkResources = true`, aturan keep UniFFI/JNA, Room, Media3,
     WorkManager) — tugas agen build/QA dengan pengujian, bukan klaim.
  3. `versionCode` SAMA untuk kedua APK (aturan sideload R6) — perlu
     verifikasi saat build pertama; tidak ada override yang dikonfigurasi
     di sini.
- Verifikasi ukuran per varian tetap menunggu APK pertama (Gradle diblokir
  saat keputusan ini diterapkan; konfigurasi belum pernah di-build).
