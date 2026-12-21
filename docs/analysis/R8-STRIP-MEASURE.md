# R8 + Strip `.so` + Ukur Ulang Anggaran — MusicToday Rebuild

- **Tanggal:** 2026-12-21 ~10:06–10:10 WIB
- **Worker:** R8 + strip `.so` + pengukuran APK (pass optimasi APK + sapu bug,
  satu gelombang datar)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`,
  HEAD `0d622ae`
- **Dokumen acuan:** `docs/analysis/PERF-R8-CONFIG.md` (draf R8 P2),
  `docs/analysis/PERF-ABI-SPLIT.md` (keputusan split ABI N6 + prasyarat),
  `docs/analysis/PERF-APK-COMPONENTS.md` (komponen + JNA + estimasi dex P1),
  `docs/PERF-BUDGET.md` (anggaran — TIDAK diubah, milik koordinator),
  `scripts/measure-apk.sh` (alat ukur, tidak diubah).
- **Status Gradle:** RUSAK di VM ini — Gradle/gradlew **tidak dijalankan**
  dalam pekerjaan ini. Tidak ada APK yang di-build, tidak ada kompilasi
  Kotlin yang diverifikasi. Semua klaim di bawah ini adalah hasil ukur
  komponen + konfigurasi, BUKAN hasil build.

## 0. Ringkasan eksekutif

1. **Keputusan split ABI sudah diterapkan dan terverifikasi di konfigurasi:**
   `app/build.gradle.kts` berisi blok `splits.abi` (`isEnable = true`,
   `include("arm64-v8a", "armeabi-v7a")`, `isUniversalApk = false`).
   Target ≤ 5 MB berlaku **per APK per ABI**. File ini TIDAK diubah
   (milik worker deps).
2. **Tindak lanjut split ABI yang belum diterapkan — SEKARANG DITERAPKAN:**
   `[profile.release] strip = true` ditambahkan ke `core/Cargo.toml`.
   Ini prasyarat P3 §8 butir 1 / PERF-ABI-SPLIT.md §11 yang tadinya terbuka.
3. **`app/proguard-rules.pro` ditulis dari placeholder 1 baris menjadi
   draf R8 lengkap (261 baris)** berdasarkan draf P2 (PERF-R8-CONFIG.md §5),
   dengan header peringatan bahwa aturan ini DRAF yang belum pernah diuji
   build dan HARUS divalidasi log CI. `isMinifyEnabled` **tetap `false`**
   di `app/build.gradle.kts` — aktivasi R8 adalah keputusan build/QA,
   bukan bagian pekerjaan ini.
4. **Ukur ulang komponen (mode komponen `measure-apk.sh`, tanpa APK):**
   `.so` arm64 mentah 5.759.288 B → strip 3.782.752 B; armv7 mentah
   3.981.108 B → strip 2.413.708 B. Sisa anggaran untuk
   dex+res+manifest+overhead: **arm64 1.460.128 B (1,39 MiB)**,
   **armv7 2.829.172 B (2,70 MiB)** — sebelum JNA. Setelah memasukkan
   `libjnidispatch.so` JNA hasil strip (terukur P1): **arm64 1.302.440 B
   (1,24 MiB)**, **armv7 2.713.008 B (2,59 MiB)**.
5. **Dex BELUM TERVERIFIKASI** — tidak ada APK. Estimasi dex P1
   (PERF-APK-COMPONENTS.md §5.3: ~2,2–5,7 MB dengan R8, belum termasuk
   Compose/Coil/app) masih membuat varian arm64 **hampir pasti meluber**
   dari sisa 1,24 MiB. Verdict 5 MB tetap ditentukan angka dex nyata
   dari APK pertama.

## 1. Verifikasi keputusan split ABI di `app/build.gradle.kts`

Dibaca dari disk 2026-12-21 ~10:06 WIB (HEAD `0d622ae`, tidak diubah):

```kotlin
buildTypes {
    release {
        isMinifyEnabled = false
        proguardFiles(
            getDefaultProguardFile("proguard-android-optimize.txt"),
            "proguard-rules.pro"
        )
    }
}

// Keputusan N6 (Malik, 2026-12-21 02:12 WIB): split per ABI ...
splits {
    abi {
        isEnable = true
        reset()
        include("arm64-v8a", "armeabi-v7a")
        isUniversalApk = false
    }
}
```

| Item | Status |
|---|---|
| `splits.abi` aktif, arm64-v8a + armeabi-v7a, universalApk false | ✅ Terverifikasi ada |
| `isMinifyEnabled` | `false` — **sengaja TIDAK diubah** (keputusan build/QA) |
| `isShrinkResources` | Tidak diset (default `false`) — ikut menunggu aktivasi R8 |
| `proguard-rules.pro` sudah dirujuk di blok release | ✅ Ya (sejak awal) |
| Catatan terbuka (bukan bagian tugas ini): `splits.abi` bawaan AGP memberi `versionCode` berbeda per ABI, sementara aturan sideload R6 menuntut `versionCode` SAMA untuk kedua APK (PERF-ABI-SPLIT.md §5.2). Perlu verifikasi + penanganan saat build pertama — tugas agen build, bukan file ini. |

## 2. Perubahan `core/Cargo.toml` — `[profile.release]`

Satu-satunya perubahan pada file ini: blok baru di akhir file.

```toml
[profile.release]
strip = true
```

### 2.1 Rasional

- Strip adalah **prasyarat semua opsi ukuran** (PERF-ABI-SPLIT.md §1.3):
  tanpa strip, `.so` arm64 mentah saja (5.759.288 B) sudah melebihi
  anggaran 5 MiB sebesar 516.408 B — sebelum dex dihitung.
- `strip = true` (setara `strip = "symbols"`) membuang `.symtab`/`.strtab`
  dari cdylib release. Penghematan terukur pada salinan `/tmp` dengan
  `llvm-strip` NDK 27.2.12479018: arm64 −1.976.536 B (34%), armv7
  −1.567.400 B (39%). Hampir seluruh hemat berasal dari tabel simbol,
  bukan kode — jadi risiko runtime praktis nol (verifikasi load UniFFI
  tetap wajib di build pertama, lihat §6).
- Strip kini menjadi **bagian build cargo-ndk**, bukan strip manual ad-hoc.
  `measure-apk.sh` mengonfirmasi konfigurasi: baris
  `PERINGATAN: core/Cargo.toml tanpa [profile.release]` sudah hilang,
  diganti `Cargo [profile.release]: ada`.

### 2.2 Yang SENGAJA TIDAK disetel — dan kenapa

| Kandidat | Alasan ditahan |
|---|---|
| `opt-level = "z"` | Menekan `.text` (arm64 ~2,40 MB, didorong stack reqwest/hyper/rustls/ring + serde_json per model) — tapi mengubah codegen dan perilaku panic di boundary JNI. Dampak ukuran BELUM TERUKUR. |
| `lto = true` | LTO atas cdylib+rlib; waktu build naik, interaksi dengan FFI UniFFI belum diuji. |
| `codegen-units = 1` | Melengkapi LTO; sama, belum diuji. |
| `panic = "abort"` | Membuang backtrace gimli + unwind (`.eh_frame` + `.gcc_except_table` arm64 ~604 KB) — TAPI mengubah perilaku panic Rust di JNI dari unwind menjadi abort proses. Ini keputusan perilaku/keamanan, bukan sekadar ukuran. Minta keputusan koordinator/Malik sebelum dipakai. |

Keempatnya dicatat sebagai komentar di `core/Cargo.toml` itu sendiri,
supaya tidak ada yang menambahkannya diam-diam tanpa ukur ulang.
Urutan yang benar: rebuild `.so` dengan strip dulu → ukur ulang →
baru evaluasi kandidat di atas satu per satu.

### 2.3 Batasan penting: `.so` di repo BELUM di-strip

File `core/jniLibs/*/libmusictoday_core.so` di repo masih salinan build
lama (mtime 20 Des 19:12, sebelum `[profile.release]` ditambahkan) dan
masih `not stripped` (`file` + `readelf` di `measure-apk.sh`).
Perubahan Cargo.toml **tidak** mengubah file `.so` yang sudah ada —
strip baru terjadi pada **rebuild cargo-ndk berikutnya**.
Tugas agen build saat rebuild pertama: verifikasi `.so` hasil rebuild
benar-benar ter-strip (`file` tidak lagi `not stripped`, `readelf -S`
tidak ada `.symtab`) dan ukur ulang dengan `measure-apk.sh`.

### 2.4 Verifikasi Rust — `cargo test`

Setelah mengubah Cargo.toml, dijalankan (cargo dari `~/.cargo/bin`,
bukan PATH default shell):

```
cargo test --manifest-path core/Cargo.toml
```

Hasil: **121 passed, 0 failed, 18 ignored** (sama dengan baseline HEAD
`0d622ae` yang tercatat di MEMORY.md: 121/0/18). Rincian per suite:
api_parsing 26, audio_snapyt 6, bridge 14 (+6 ignored), bridge_cache 2
(+1 ignored), cache 6, edge_cases 18, fallback_flag 2, live_api 0
(+2 ignored), live_filters 0 (+4 ignored), local_fallback 5 (+4 ignored),
operation_deadline 4, regression_r2 14, response_size_limit 6, retry 4,
search_cache 5 (+1 ignored), security_url_validation 5, success_flag 4,
doc-tests 0.

Catatan jujur: `cargo test` memakai profil **dev** secara default, jadi
ia memverifikasi Cargo.toml valid + kode Rust tidak rusak — ia TIDAK
membuktikan `[profile.release] strip = true` bekerja. Bukti strip yang
sesungguhnya hanya dari rebuild release + `measure-apk.sh` (lihat §2.3).

## 3. `app/proguard-rules.pro` — draf R8 (261 baris, dari placeholder)

File sebelumnya: 1 baris komentar placeholder (77 B).
File sekarang: **261 baris**, draf lengkap berdasarkan PERF-R8-CONFIG.md
§5 (draf P2, diperiksa baris per baris terhadap `app/build.gradle.kts`
dan struktur kode yang dicatat P2) + header peringatan + satu bagian
tambahan (§5.9, kotlinx.serialization — lihat di bawah).

### 3.1 Header peringatan (bagian dari file)

File dibuka dengan peringatan eksplisit:

- DRAF yang **belum pernah diuji** — tidak ada satu pun build release
  dengan R8 yang pernah dijalankan di repo ini (Gradle rusak di VM ini).
- Keep rule yang salah merusak runtime; risiko fatal: UniFFI/JNA (crash
  di start), Room (data library rusak), WorkManager (unduhan hilang
  diam-diam, termasuk setelah update/restart HP).
- Aktivasi BUKAN dengan mengganti file ini saja: urutan wajib —
  baseline tanpa R8 dulu → branch terpisah (`isMinifyEnabled = true` +
  `isShrinkResources = true`) → baca log CI + `mapping.txt` /
  `usage.txt` / `seeds.txt` / `configuration.txt` → seluruh smoke test
  PERF-R8-CONFIG.md §8.2 (A–F), termasuk uji restart HP + update dari
  baseline → simpan `mapping.txt` bersama APK.
- Rekomendasi P2: R8 **DITUNDA untuk v1.0.0**, aktif di rilis berikutnya
  setelah baseline terukur.
- R8 tidak bisa memenuhi target 5 MB sendirian (tidak menyentuh `.so`).

### 3.2 Isi aturan — ringkas per bagian

| Bagian | Isi | Risiko yang ditutup |
|---|---|---|
| 5.0 Atribut | `-keepattributes *Annotation*, Signature, Exceptions, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable, MethodParameters, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations`; `-keep class kotlin.Metadata` | Anotasi Room, nama parameter konstruktor, metadata Kotlin/suspend |
| 5.1 UniFFI/JNA | `-keep class/interface uniffi.musictoday_core.**`; `-keep com.sun.jna.**`; `* extends Structure`, `* implements Callback`; `-keepclassmembers * implements Library { <methods>; }` | R1–R5: crash di start, data FFI corrupt, callback menggantung, checksum kontrak gagal |
| 5.2 Room | `MusicDatabase`, `*Entity`, `*Dao`, `**_Impl`, `* extends RoomDatabase` | R6–R7: kolom salah, DB lama tidak terbaca |
| 5.3 WorkManager | `DownloadWorker`, `DownloadWorker$Factory`, `MusicTodayApp`, konstruktor + method worker, `* extends Worker/ListenableWorker/WorkerFactory`, `Configuration$Provider`, `androidx.work.**`, `androidx.startup.**` | R8–R10: worker tidak bisa dibuat, work antrean lama hilang setelah update (nama class tidak boleh berubah) |
| 5.4 Media3 | `PlaybackService` (+ inner class), `* implements MediaSession$Callback`, package `exoplayer/common/session/datasource/extractor` (sengaja lebar, persempit dari `usage.txt` nanti) | R11–R12: notifikasi/kontrol media mati, ExoPlayer gagal build |
| 5.5 OkHttp/Okio | `-keep okhttp3.**`, `okio.**`, `-dontwarn` keduanya | R13: request unduhan/TLS gagal |
| 5.6 Coil 3 | `-keep coil3.**`, `* implements Decoder/Fetcher` | R14: cover kosong diam-diam |
| 5.7 Compose/Navigation/ViewModel | `com.musictoday.ui.**.*ViewModel` (+ inner) | R15: factory ViewModel manual (`isAssignableFrom`) |
| 5.8 Kotlin/coroutines + umum | `kotlin.coroutines.**`, `kotlinx.coroutines.**`, pola `values()/valueOf()` enum, `MainActivity`, `MusicTodayApp` | R16: state machine `suspend` |
| 5.9 kotlinx.serialization | `-keep kotlinx.serialization.**`, `@Serializable` fields, `**$$serializer` + `INSTANCE` | Model serialisasi — **saat ini NO-OP** (lihat §3.3) |
| 5.10 Shrink resource | `-keep class **.R$*` | Ikon/tema dari manifest |
| 5.11 Yang sengaja TIDAK ada | Tanpa aturan Gson/Moshi, Parcelize, Hilt, `-dontwarn` global, `-ignorewarnings`, `-keep class ** { *; }` | Mencegah aturan yang menyembunyikan error / membatalkan R8 |

### 3.3 Catatan soal kotlinx.serialization (§5.9)

Saat ini **tidak ada** dependensi `kotlinx.serialization` di
`app/build.gradle.kts` (diverifikasi P2 dengan grep seluruh `app/src/main`:
nol kemunculan `@Serializable`/Gson/Moshi; JSON di-parse di sisi Rust).
Aturan §5.9 ditulis sebagai **pengaman no-op**: ia tidak cocok dengan
class apa pun hari ini, tetapi ada agar bila dependensi itu ditambah,
model `@Serializable` tidak langsung pecah saat R8 aktif. Bila dependensi
ditambah, daftar package model harus dilengkapi di §5.9 dan §8.2 A
(home/search/lirik) diuji ulang pada APK R8. Jangan hapus §5.9 saat
"membersihkan" file — dan jangan kira aturan itu sudah teruji.

### 3.4 Langkah aktivasi (DICATAT, TIDAK DILAKUKAN)

Aktivasi R8 adalah keputusan build/QA. Langkahnya, bila diputuskan:

```kotlin
// app/build.gradle.kts — blok buildTypes.release (JANGAN ubah sekarang)
release {
    isMinifyEnabled = true          // saat ini: false
    isShrinkResources = true        // baru; hanya berpengaruh bila minifyEnabled=true
    proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"        // file ini — sudah dirujuk, sudah berisi draf
    )
}
```

Tidak ada perubahan dependensi, manifest, atau kode aplikasi yang
menyertai aktivasi. `debug` tetap tanpa minify (stack trace tes tetap
terbaca).

## 4. Ukur ulang komponen — `scripts/measure-apk.sh` (mode komponen)

Dijalankan dua kali: sebelum perubahan (baseline) dan sesudah perubahan
(verifikasi konfigurasi). Skrip TIDAK diubah — logikanya sudah benar.
Satu-satunya perbedaan antar run: baris konfigurasi
`proguard-rules.pro: ada isi (261 baris)` dan
`Cargo [profile.release]: ada` (sebelumnya dua PERINGATAN).

### 4.1 Angka terukur (run sesudah perubahan, 2026-12-21 ~10:07 WIB)

| Komponen | Ukuran |
|---|---|
| `.so` arm64-v8a mentah (`core/jniLibs`) | **5.759.288 B (5,49 MiB / 5,76 MB)** — `not stripped`, masih ada `.symtab` |
| `.so` arm64-v8a setelah strip* | **3.782.752 B (3,61 MiB / 3,78 MB)** — hemat 1.976.536 B (34%) |
| `.so` armeabi-v7a mentah | **3.981.108 B (3,80 MiB / 3,98 MB)** — `not stripped` |
| `.so` armeabi-v7a setelah strip* | **2.413.708 B (2,30 MiB / 2,41 MB)** — hemat 1.567.400 B (39%) |
| Total `.so` kedua ABI mentah | 9.740.396 B (9,29 MiB) — GAGAL: lewat anggaran 4.497.516 B |
| Total `.so` kedua ABI setelah strip* | 6.196.460 B (5,91 MiB) — GAGAL: lewat anggaran 953.580 B |
| Binding UniFFI `musictoday_core.kt` | 122.883 B, 3.454 baris (sumber — BUKAN dex) |
| Sumber Kotlin `app/src/main/java` | 401.291 B, 40 file (sumber — BUKAN dex) |
| `app/src/main/res/` | 7.531 B (mipmap launcher + values) |

\* Strip diuji pada **salinan di /tmp** dengan `llvm-strip` NDK
27.2.12479018; file repo tidak disentuh. Angka strip ini adalah hasil
yang diharapkan dari rebuild dengan `[profile.release] strip = true`
— BUKAN hasil rebuild (rebuild belum terjadi, lihat §2.3).

Drift vs pengukuran P3 (01:47 WIB): arm64 mentah 5.760.176 → 5.759.288 B
(−888 B); armv7 mentah 3.995.888 → 3.981.108 B (−14.780 B). `.so` di
`jniLibs` bermtime 20 Des 19:12 — lebih baru dari yang diukur P3.
Selisih <0,4% dan tidak mengubah satu pun kesimpulan.

### 4.2 Sisa anggaran dex per ABI (angka utama tugas ini)

Anggaran: 5 MiB = **5.242.880 B** per APK per ABI (keputusan N6).
Model: APK ≈ `.so` (tanpa kompresi) + dex + res + manifest + overhead zip.

| Varian (setelah strip) | `.so` Rust strip | Sisa untuk dex+res+manifest+overhead (skrip) | Koreksi JNA* | **Sisa akhir untuk dex+lainnya** |
|---|---|---|---|---|
| **arm64-v8a** | 3.782.752 B | 1.460.128 B (1,39 MiB) | −157.688 B | **1.302.440 B (1,24 MiB)** |
| **armeabi-v7a** | 2.413.708 B | 2.829.172 B (2,70 MiB) | −116.164 B | **2.713.008 B (2,59 MiB)** |

\* `libjnidispatch.so` JNA (dari AAR `jna-5.16.0`, dipakai binding
UniFFI) ikut terpaket di APK dan belum dihitung `measure-apk.sh`.
Angka JNA setelah strip dikutip dari pengukuran P1
(PERF-APK-COMPONENTS.md §4, terukur dari AAR dengan llvm-strip yang
sama): arm64 157.688 B, armv7 116.164 B. `/tmp/p1-deps` sudah tidak ada
saat pekerjaan ini, jadi angka JNA tidak diukur ulang di sini —
dikutip dengan sumbernya, bukan ditebak. Sisa akhir = sisa skrip − JNA
strip. `res/` app (7.531 B) + manifest biner + overhead zip masih
harus muat di sisa akhir itu — kecil, tapi bukan nol.

Perbandingan dengan P1 (§8): sisa arm64 P1 = 1.302.560 B; sisa kini
1.302.440 B (selisih −120 B dari drift `.so`). Konsisten.

### 4.3 Skenario yang gagal (tetap gagal)

- Kedua ABI mentah: 9.740.396 B — GAGAL 4.497.516 B.
- Kedua ABI setelah strip: 6.196.460 B — GAGAL 953.580 B (APK universal
  mustahil bahkan setelah strip — inilah alasan split ABI diputuskan).
- arm64 mentah: 5.759.288 B — GAGAL 516.408 B (strip wajib, bukan pilihan).

### 4.4 Dex — yang menentukan, yang belum terukur

- **Ukuran dex BELUM TERVERIFIKASI** (tidak ada APK; Gradle diblokir).
  Tidak ada angka dex baru di dokumen ini.
- Acuan yang masih berlaku — estimasi P1 (PERF-APK-COMPONENTS.md §5.3):
  `.class` dependensi terukur 19.486.699 B → dex tanpa R8 ~8,8–12,7 MB;
  dengan R8 (asumsi menyimpan 25–45%) ~2,2–5,7 MB — **belum termasuk
  Compose/Coil/kode app**. Ujung bawah paling optimistis (2,2 MB) masih
  **1,7× sisa arm64 1,24 MiB**.
- Artinya: varian **armv7** punya ruang longgar (2,59 MiB — dex R8
  optimistis 2,2 MB masih muat, walau belum termasuk Compose/Coil/app);
  varian **arm64** hampir pasti meluber kecuali dex nyata jauh lebih
  kecil dari estimasi P1. Pembatalan verdict ini hanya oleh angka dex
  nyata dari APK pertama (`measure-apk.sh <apk>` + `unzip -l`).
- Bila dex arm64 meluber, berlaku klausul LEDGER baris 47
  (pengecualian bila Rust core + Media3 tidak muat ≤ 5 MB) — pengecualian
  itu **belum** dicatat sebagai keputusan; keputusan ada di
  koordinator/Malik setelah angka dex nyata tersedia. Dokumen ini bukan
  pencatatan pengecualian itu.

## 5. File yang diubah / tidak diubah

| File | Aksi |
|---|---|
| `core/Cargo.toml` | **Diubah** — tambah `[profile.release] strip = true` + komentar (kandidat yang ditahan + alasannya). Tidak ada dependensi yang diubah. |
| `app/proguard-rules.pro` | **Ditulis ulang** — placeholder 1 baris → draf R8 261 baris (header peringatan + §5.0–§5.11). |
| `docs/analysis/R8-STRIP-MEASURE.md` | **Baru** — file ini. |
| `scripts/measure-apk.sh` | **Tidak diubah** — skrip bekerja dengan benar di mode komponen; tidak ada alasan mengubah logikanya. |
| `app/build.gradle.kts` | **Tidak diubah** — `isMinifyEnabled` tetap `false`; split ABI sudah ada dan terverifikasi. |
| `core/src/`, `app/src/`, `LEDGER.md`, `docs/GRADLE-GATE-LOG.md`, `.github/`, `docs/PERF-BUDGET.md` | **Tidak disentuh.** (Catatan: `docs/GRADLE-GATE-LOG.md` sudah termodifikasi di working tree oleh worker lain saat pekerjaan ini berjalan — tidak disentuh dan tidak di-commit di sini.) |
| Keystore / secret | Tidak ada yang ditulis atau dibaca. |

## 6. Risiko yang belum teruji + yang butuh log CI

1. **Aturan R8 belum pernah diuji sama sekali.** Tidak ada build release
   R8, tidak ada `mapping.txt`/`usage.txt`/`seeds.txt`/`configuration.txt`,
   tidak ada smoke test §8.2. Satu-satunya validasi yang sah adalah log
   CI build release pertama + audit `usage.txt` (tidak boleh ada class
   proyek yang terbuang) + smoke test A–F.
2. **`.so` hasil strip belum pernah di-load.** Strip diuji ukurannya saja
   (salinan `/tmp`). `.so` hasil rebuild dengan `[profile.release]`
   harus diverifikasi: (a) benar-benar ter-strip, (b) UniFFI tetap
   me-load dan panggilan `home()`/`search()` berhasil di perangkat.
3. **Dex nyata tidak diketahui.** Sisa 1,24 MiB (arm64) vs estimasi dex
   P1 2,2–5,7 MB (R8) adalah kesenjangan yang belum terjawab. Bila dex
   meluber: opsi berikutnya adalah optimasi Rust lanjutan
   (`opt-level="z"`/LTO/`panic="abort"` — dampak belum terukur, `panic`
   butuh keputusan) atau pengecualian LEDGER — keduanya keputusan
   koordinator/Malik, bukan temuan dokumen ini.
4. **Blok Media3 §5.4 sengaja lebar** (package-level `-keep`). Penyempitan
   menunggu `usage.txt` dari build R8 pertama.
5. **`versionCode` sama untuk kedua APK (aturan sideload R6)** belum
   terverifikasi — `splits.abi` bawaan AGP memberi code berbeda per ABI.
   Penanganan + verifikasi saat build pertama (agen build).
6. **Bila binding UniFFI di-regenerate atau dependensi baru ditambah**
   (khususnya kotlinx.serialization, Gson/Moshi, Hilt, Parcelize, worker
   baru), `proguard-rules.pro` harus diperbarui SEBELUM R8 diaktifkan
   untuk versi itu.
7. **Cold start < 2 dtk dan RAM < 100 MB** tetap SKIP — butuh
   emulator/perangkat; tidak ada hubungannya dengan pekerjaan ini
   selain R8 umumnya memperbaiki cold start sedikit (tidak diukur).

## 7. Output `scripts/measure-apk.sh` (mode komponen, sesudah perubahan)

```
== Anggaran: APK <= 5 MiB (5242880 B) | cold start < 2 dtk | RAM < 100 MB ==
.so arm64-v8a: 5759288 B (5.49 MiB / 5.76 MB) — not stripped
.so armeabi-v7a: 3981108 B (3.80 MiB / 3.98 MB) — not stripped
Total .so kedua ABI (mentah): 9740396 B (9.29 MiB / 9.74 MB)
FAIL: .so kedua ABI saja sudah melebihi anggaran 5 MiB (kelebihan 4497516 B)
.so arm64-v8a setelah strip: 3782752 B (3.61 MiB / 3.78 MB) (hemat 1976536 B, 34%)
.so armeabi-v7a setelah strip: 2413708 B (2.30 MiB / 2.41 MB) (hemat 1567400 B, 39%)
Total .so kedua ABI (strip): 6196460 B (5.91 MiB / 6.20 MB)
Binding UniFFI musictoday_core.kt: 122883 B (0.12 MiB) (3454 baris, sumber — BUKAN dex)
Sumber Kotlin main: 401291 B (0.38 MiB) (40 file — sumber, BUKAN dex)
res/ total: 7531 B (0.01 MiB)
PERINGATAN: R8/minify NONAKTIF (isMinifyEnabled = false di app/build.gradle.kts) — dex akan besar
proguard-rules.pro: ada isi (261 baris)
ABI split/filter: terkonfigurasi (periksa app/build.gradle.kts)
Cargo [profile.release]: ada (periksa core/Cargo.toml)
Skenario: kedua ABI mentah GAGAL; kedua ABI strip GAGAL (kelebihan 953580 B);
  arm64 mentah GAGAL (kelebihan 516408 B);
  arm64 strip: sisa 1460128 B (1.39 MiB);
  armeabi-v7a strip: sisa 2829172 B (2.70 MiB)
SKIP: dex, cold start, RAM, APK final — HASIL: ada yang GAGAL / tidak terukur
```

(Catatan: sisa skrip di atas belum memasukkan JNA; sisa akhir dengan JNA
adalah arm64 1.302.440 B / armv7 2.713.008 B — lihat §4.2.)

## 8. Ringkasan untuk koordinator

- ✅ Split ABI terverifikasi di konfigurasi; prasyarat P3 yang tertunda
  (strip sebagai bagian build) **sudah diterapkan** (`[profile.release]
  strip = true`); draf R8 lengkap sudah ditulis ke `app/proguard-rules.pro`
  (261 baris, header peringatan, aktivasi TIDAK dilakukan).
- ✅ `cargo test`: **121 passed, 0 failed, 18 ignored** setelah perubahan
  Cargo.toml — tidak ada yang rusak di Rust.
- 📏 Sisa anggaran dex per ABI (setelah strip + JNA): **arm64 1.302.440 B
  (1,24 MiB)**, **armv7 2.713.008 B (2,59 MiB)**. Dex belum terverifikasi;
  estimasi P1 membuat arm64 hampir pasti meluber.
- ⏳ Yang butuh log CI / build pertama: validasi aturan R8
  (`mapping.txt`/`usage.txt`/`seeds.txt` + smoke test §8.2 A–F),
  verifikasi `.so` hasil rebuild benar-benar ter-strip + UniFFI tetap
  jalan, angka dex nyata per varian, dan `versionCode` sama untuk kedua APK.
- ❌ Yang TIDAK diklaim di sini: ukuran APK final, kompilasi Kotlin hijau,
  R8 aman, cold start, RAM. Semuanya menunggu Gradle pulih + build pertama.
