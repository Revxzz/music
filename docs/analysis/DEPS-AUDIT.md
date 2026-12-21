# Audit Dependensi Android (Ukuran APK) — MusicToday Rebuild

- **Tanggal:** 2026-12-21 ~10:06–10:15 WIB
- **Agen:** worker audit dependensi, pass optimasi APK + sapu bug (satu gelombang datar, 8 worker)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `0d622ae`
- **File yang diubah:** `app/build.gradle.kts` (hanya versi/hapus dependensi), dokumen ini (baru)
- **Dokumen acuan:** `docs/analysis/PERF-APK-COMPONENTS.md` (P1, HEAD `4126baf`),
  `docs/analysis/PERF-ABI-SPLIT.md` (P3), `docs/PERF-BUDGET.md`
- **Status Gradle:** TIDAK DIJALANKAN (rusak di VM ini — socket Java–Java loopback mati).
  **Tidak ada kompilasi, tidak ada APK, tidak ada ukuran dex/APK yang diklaim hijau.**
  Semua angka ukuran di bawah adalah angka P1 yang sudah terukur (dikutip dengan sumber)
  atau dinyatakan eksplisit sebagai PERKIRAAN / TIDAK TERUKUR. Ukuran riil hanya
  terbukti dari build CI pertama.

## 0. Metode

1. Baca `app/build.gradle.kts` dari disk (HEAD `0d622ae`).
2. Untuk tiap dependensi `implementation`/`testImplementation`, grep pemakaian
   di `app/src/main` + `app/src/test` (`grep -rln` per paket/import).
   Kriteria hapus: **grep 0 pemakaian di main+test**.
3. Angka `.class` (byte uncompressed) diambil dari tabel P1
   (`PERF-APK-COMPONENTS.md` §5.2) — P1 mengunduh AAR/JAR versi persis dari
   Maven Central / Google Maven dan mengukur isi `classes.jar`-nya.
   Yang tidak berhasil diukur P1 (Compose, Coil) tetap TIDAK TERUKUR di sini;
   audit ini tidak mengarang angka pengganti.
4. OkHttp 4.12.1 dicek lewat changelog 4.x resmi + Maven Central (lihat §3).

## 1. Tabel dependensi

Kolom "Ukuran `.class`" = byte `.class` uncompressed menurut P1 §5.2 (bahan mentah
dex, **bukan** dex; dex ≈ 0,45–0,65× angka ini sebelum R8, lalu R8 memangkas lagi).
"Vonis" berlaku untuk konfigurasi saat ini, HEAD `0d622ae`.

### 1.1 `implementation` — masuk APK rilis

| Dependensi | Versi | Ukuran `.class` (P1) | Dipakai di mana (grep) | Vonis |
|---|---|---|---|---|
| kotlinx-coroutines-core | 1.9.0 | 3.204.018 B (+ coroutines-android 30.779 B) | 15 file main (`viewModelScope`, `flow`, `launch`, `withContext`…), 12 file test | **Pertahankan** |
| kotlinx-coroutines-android | 1.9.0 | 30.779 B | Tidak ada pemakaian langsung `Dispatchers.Main` di main, TAPI `viewModelScope` (4 pemakaian) resolve ke `Dispatchers.Main.immediate` lewat artefak ini; juga ditarik transitif oleh Room-ktx / WorkManager / lifecycle-viewmodel-ktx | **Pertahankan** (pin versi eksplisit; hapus deklarasi pun tidak menghemat karena transitif) |
| androidx.core:core-ktx | 1.13.1 | TIDAK TERUKUR (bukan di tabel P1) | 1 file: `MainActivity.kt` (`ContextCompat`) | **Pertahankan** — lihat §4.3 (ditarik transitif oleh activity-compose dkk; hapus deklarasi ≈ 0 byte) |
| Compose BOM | 2024.12.00 | — (BOM, bukan artefak) | — | **Pertahankan** |
| androidx.compose.ui:ui | BOM → 1.7.5 | TIDAK TERUKUR (artefak anchor di sandbox P1 §5.2.3) | 12 file main | **Pertahankan** |
| androidx.compose.ui:ui-tooling-preview | BOM → 1.7.5 | TIDAK TERUKUR | **0 pemakaian** di main+test — tidak ada `@Preview`, tidak ada import `androidx.compose.ui.tooling.preview` (satu-satunya "Preview" di repo adalah `kotlinx.coroutines.FlowPreview`, tidak terkait) | **Pindah ke `debugImplementation`** (§2.1) |
| androidx.compose.material3:material3 | BOM → 1.3.1 | TIDAK TERUKUR | 12 file main (`Text` 12×, `MaterialTheme` 11×, `TextButton` 9×, `Button`, `Surface`, `Scaffold`, `OutlinedTextField`, `FilterChip`, `CircularProgressIndicator`) | **Pertahankan** |
| androidx.activity:activity-compose | 1.9.3 | 149.793 B | `MainActivity.kt` (`setContent`) | **Pertahankan** |
| androidx.navigation:navigation-compose | 2.8.4 | 398.732 B | `MainActivity.kt`, `NavGraph.kt` | **Pertahankan** |
| androidx.lifecycle:lifecycle-viewmodel-compose | 2.8.7 | TIDAK TERUKUR (anchor) | `NavGraph.kt` (`viewModel()`, `viewModelFactory`); `ViewModel`/`ViewModelProvider` dipakai di 9+3 file | **Pertahankan** |
| androidx.lifecycle:lifecycle-runtime-compose | 2.8.7 | TIDAK TERUKUR (anchor) | 8 pemakaian `collectAsStateWithLifecycle` di 8 file layar | **Pertahankan** |
| io.coil-kt.coil3:coil-compose | 3.0.4 | TIDAK TERUKUR (artefak KMP metadata, P1 §5.2.3) | 7 file main (`AsyncImage` di Home/Search/Library/Player/Album/Playlist/Artist) | **Pertahankan** |
| androidx.media3:media3-exoplayer | 1.5.0 | 3.383.643 B | `PlaybackService.kt` | **Pertahankan** |
| androidx.media3:media3-session | 1.5.0 | 2.104.731 B (+ res 337.723 B) | `PlaybackService.kt` (`MediaSession`, `MediaSessionService`) | **Pertahankan** |
| androidx.media3:media3-common | 1.5.0 | 1.094.329 B | `PlaybackService.kt` (`MediaItem`, `ForwardingPlayer`), `MainActivity.kt` (`Player`) | **Pertahankan** |
| androidx.room:room-runtime | 2.6.1 | 530.395 B | 7 `@Entity`, `MusicDatabase`, `MusicDao`, `LibraryRepository` (10 file main) | **Pertahankan** |
| androidx.room:room-ktx | 2.6.1 | 87.943 B | Sama (suspend DAO / Flow) | **Pertahankan** |
| androidx.work:work-runtime-ktx | 2.10.0 | 1.681.394 B (runtime; -ktx sendiri ~0 B, wrapper tipis) | `DownloadWorker.kt` (`CoroutineWorker`, `OneTimeWorkRequest`, `WorkManager.enqueueUniqueWork`, `WorkerFactory`), `MusicTodayApp.kt` (`Configuration` provider) | **Pertahankan** — lihat §2.3 |
| com.squareup.okhttp3:okhttp | **4.12.0 → 4.12.1** | 1.515.664 B (+ okio-jvm 3.6.0: 775.526 B) | 1 file main: `DownloadWorker.kt` (`OkHttpClient`, `Request`, header `Range` resume, baris 24–25, 149, 158) + `DownloadWorkerTest.kt` | **Pertahankan + naikkan patch** (§3); penghapusan ditolak, lihat §4.1 |
| net.java.dev.jna:jna | 5.16.0 | 380.849 B (+ `libjnidispatch.so` 168.328 B arm64 / 126.496 B armv7, P1 §4) | Binding UniFFI hasil generate `musictoday_core.kt`: **26 referensi `com.sun.jna`** (`Native.load`, `Library`, `Pointer`, `Structure`, `Callback`, belasan `UniffiForeignFutureComplete*` callback) | **Pertahankan** — lihat §2.2 |

### 1.2 `testImplementation` — tidak masuk APK

| Dependensi | Versi | Dipakai di mana | Vonis |
|---|---|---|---|
| junit:junit | 4.13.2 | 353 `@Test` (hitung P1 §5.5) | Pertahankan |
| androidx.test:core | 1.6.1 | `ApplicationProvider` (4 pemakaian, mis. `LibraryTest.kt:45`) | Pertahankan |
| org.robolectric:robolectric | 4.13 | 6 kelas tes `@RunWith(RobolectricTestRunner)` | Pertahankan |
| kotlinx-coroutines-test | 1.9.0 | `runTest` di banyak file tes | Pertahankan |
| androidx.room:room-testing | 2.6.1 | **0 pemakaian** — tidak ada `MigrationTestHelper` / `androidx.room.testing`; `Room.inMemoryDatabaseBuilder` yang dipakai 4 file tes berasal dari `room-runtime`, bukan artefak ini | **Hapus** (§2.4) |
| androidx.work:work-testing | 2.10.0 | `DownloadWorkerTest.kt` (`TestListenableWorkerBuilder`) | Pertahankan |

### 1.3 Bukan dependensi langsung (tidak bisa dihapus dari sini)

| Komponen | Keterangan |
|---|---|
| Kotlin stdlib 2.1.0 | Berasal dari plugin Kotlin 2.1.0 (`build.gradle.kts` root). `.class` 4.148.903 B (terbesar ke-2 menurut P1). Tidak dideklarasi di `app/build.gradle.kts`; menurunkan/menghapus bukan opsi audit ini. |
| KSP room-compiler 2.6.1 | `ksp(...)`, compile-only — tidak masuk APK. |
| `.so` Rust `libmusictoday_core.so` | Bukan dependensi Gradle; 5.760.176 B mentah / 3.782.632 B strip (arm64). Di luar lingkup audit ini (lihat PERF-BUDGET §2.1). |

## 2. Temuan dan perubahan yang dilakukan

### 2.1 `ui-tooling-preview`: `implementation` → `debugImplementation` ✅ DIUBAH

- Bukti: grep `Preview|tooling` di `app/src/main` + `app/src/test` menghasilkan
  **nol** `@Preview` dan nol import `androidx.compose.ui.tooling.preview`.
  Satu-satunya "Preview" adalah `kotlinx.coroutines.FlowPreview` di
  `SearchViewModel.kt` — artefak coroutines, tidak terkait.
- Tindakan: `implementation("androidx.compose.ui:ui-tooling-preview")` menjadi
  `debugImplementation(...)` di `app/build.gradle.kts`, dengan komentar alasan.
- Alasan memilih pindah (bukan hapus total): `@Preview` adalah alat dev standar;
  mempertahankannya di debug menjaga kemampuan preview Android Studio tanpa
  membebani APK rilis. Bila koordinator mau, hapus total pun aman (grep 0) dan
  penghematan rilisnya identik.
- Penghematan: TIDAK TERUKUR di audit ini (P1 tidak berhasil mengukur artefak
  Compose dari sandbox — artefak anchor). Artefak ini hanya berisi anotasi
  `@Preview` + `PreviewParameter` dan kawan-kawan; penghematan dex rilis
  diperkirakan **puluhan KB, bukan ratusan KB** — hygiene, bukan penentu
  anggaran 5 MB. Angka pasti hanya dari APK CI (`measure-apk.sh` + `unzip -l`).

### 2.2 JNA 5.16.0: DIPERTAHANKAN — binding JNI langsung bukan pengganti drop-in ❌ TIDAK DIHAPUS

- Bukti pemakaian: binding UniFFI hasil generate
  `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`
  (3.451 baris) memakai `com.sun.jna` di 26 titik: `Native.load("musictoday_core", …)`,
  `Library`, `Pointer`, `Structure`, `Callback`, dan belasan interface callback
  `UniffiForeignFutureComplete*` / `UniffiRustFutureContinuationCallback`.
  `RustAudioSource.kt` (baris 60–74) mendokumentasikan eksplisit bahwa binding
  memuat `.so` lewat JNA dan modul app membutuhkan dependensi JNA.
- Mengganti JNA dengan binding JNI langsung **bukan** pergantian dependensi —
  itu penulisan ulang binding: UniFFI Kotlin men-generate binding berbasis JNA
  secara default; JNI langsung berarti mengganti/menulis ulang 3.451 baris
  binding hasil generate + lapisan JNI C/Rust + `System.loadLibrary`, lalu
  menguji ulang seluruh jembatan Rust↔Kotlin. Risiko regresi tinggi, di luar
  lingkup audit dependensi, dan tidak boleh dilakukan tanpa desain + pengujian
  perangkat. **Vonis: pertahankan JNA 5.16.0.**
- Biaya yang tetap dibayar (P1 §4): `.class` 380.849 B + `libjnidispatch.so`
  168.328 B (arm64) / 126.496 B (armv7) per APK. Bila suatu hari binding
  ditulis ulang ke JNI, penghematan kotor ≈ 380.849 B `.class` + ~158 KB
  `.so` strip per APK arm64 — dicatat sebagai opsi arsitektur masa depan,
  bukan klaim penghematan pass ini.

### 2.3 `work-runtime-ktx` 2.10.0: DIPERTAHANKAN — pemakai bukan hanya DownloadWorker

- Pemakaian terkonfirmasi di **2 file main**: `DownloadWorker.kt`
  (`CoroutineWorker`, `OneTimeWorkRequest(Builder)`, `ExistingWorkPolicy`,
  `WorkManager.enqueueUniqueWork`, `WorkerFactory`) dan `MusicTodayApp.kt`
  (provider `Configuration` WorkManager kustom, karena auto-init dimatikan
  di manifest). Jadi jawabannya: ya, fitur unduh adalah satu-satunya
  *fitur* pemakai — tapi itu fitur inti (unduhan resumable + antrean latar),
  bukan "satu tempat sepele".
- Alternatif (foreground service manual / `DownloadManager` sistem / unduh
  lewat Rust reqwest) adalah **desain ulang fitur unduh**, bukan penghapusan
  dependensi: `DownloadWorker` 16.629 B + `MusicTodayApp` provider +
  `DownloadWorkerTest` semuanya harus ditulis ulang dan diuji ulang.
  **Vonis: pertahankan.** Kandidat terbesar kedua yang "kelihatan bisa
  dihapus" (`.class` 1.681.394 B) ini justru dipakai penuh — penghapusan
  tanpa pengganti akan mematikan unduhan.
- Catatan: `work-runtime-ktx` sendiri hampir 0 B (wrapper tipis); bobotnya
  ada di `work-runtime` yang dibawanya transitif.

### 2.4 `room-testing`: DIHAPUS ✅

- Bukti: grep `MigrationTestHelper|TestHelper|room.testing` di `app/src/test`
  = **0 hasil**. `Room.inMemoryDatabaseBuilder` (dipakai `LibraryTest`,
  `EntityTest`, `DownloadWorkerTest`, `LibraryViewModelTest`) adalah API
  `room-runtime`, bukan `room-testing`.
- Tindakan: baris `testImplementation("androidx.room:room-testing:$room")`
  dihapus dari `app/build.gradle.kts`.
- Penghematan APK: **0 byte** (dependensi tes tidak masuk APK). Manfaatnya
  hygiene + waktu/resolusi build tes sedikit berkurang. Tidak ada risiko
  runtime; risiko kompilasi tes ≈ nol (tidak ada simbol yang dipakai).

## 3. OkHttp 4.12.0 → 4.12.1 ✅ DINAIKKAN (patch aman)

Temuan P1 tim 50 sudah benar: **4.12.1 ada dan aman dinaikkan**.

- Eksistensi: Maven Central `com.squareup.okhttp3:okhttp:4.12.1`, rilis
  **23 Okt 2026** (mvnrepository / central.sonatype.com).
- Changelog 4.x resmi — **satu-satunya perubahan di 4.12.1**: "Fix: Block 8
  compromised eMudhra intermediate certificates" (perlindungan untuk JVM/AOSP
  tanpa Google Play Services; di Android dengan Play Services, Google sudah
  mendorong update otomatis — jadi manfaatnya kecil tapi nyata untuk
  perangkat AOSP/HP kentang tanpa Play Services).
- Kompatibilitas: **tanpa perubahan API**. POM 4.12.1 di Central masih
  mendeklarasikan `okio 3.6.0` dan `kotlin-stdlib-jdk8 1.8.21` — dependensi
  transitif **tidak berubah** dari 4.12.0. (Angka okio 3.18.1 / stdlib 2.1.21
  yang muncul di mvnrepository adalah hasil banding 4.12.1 vs **5.5.1**,
  bukan vs 4.12.0 — jangan salah baca.)
- Pemakaian di repo (`DownloadWorker.kt`: `OkHttpClient.Builder`,
  `Request.Builder`, header `Range`) tidak menyentuh area yang diubah
  (validasi rantai sertifikat TLS).
- Tindakan: versi di `app/build.gradle.kts` dinaikkan ke `4.12.1` + komentar.
- Caveat jujur: **kompilasi belum terverifikasi** (Gradle rusak di VM ini).
  Ini bump patch satu baris tanpa API berubah; risiko kompilasi praktis nol,
  tetapi verifikasi formal tetap menunggu build CI pertama (lihat §6).
- Ukuran: jar 4.12.1 tercatat 773 KB di mvnrepository vs 789.531 B (P1) untuk
  4.12.0 — selisih ~16 KB terkompresi, **bukan** penghematan dex yang
  diklaim; dicatat hanya sebagai tidak-ada-regresi-ukuran.

## 4. Kandidat yang dipertimbangkan lalu DITOLAK (dengan alasan)

### 4.1 OkHttp — hapus, ganti `HttpURLConnection` (stdlib)? DITOLAK untuk pass ini

- Fakta: OkHttp hanya dipakai `DownloadWorker` (satu file main + tesnya).
- Penghematan kotor bila dihapus: `.class` OkHttp 1.515.664 B + okio 775.526 B
  = **2.291.190 B** sebelum R8 (~1,0–1,5 MB dex sebelum R8; setelah R8 jauh
  lebih kecil karena hanya `OkHttpClient`/`Request`/`Response` yang terpakai).
- Alasan ditolak: `DownloadWorker` memakai OkHttp untuk **resume (`Range`),
  penanganan 200-vs-206, redirect, dan pembatalan** — semuanya harus ditulis
  ulang ke `HttpURLConnection` + diuji ulang (termasuk `DownloadWorkerTest`).
  Itu pekerjaan fitur + risiko regresi unduhan, bukan audit dependensi.
  Dicatat sebagai **tindak lanjut opsional pasca-v1.0.0** bila dex terbukti
  meluber: ganti klien unduh ke stdlib, perkiraan hemat < 1 MB dex pasca-R8
  (bukan angka pasti).

### 4.2 WorkManager — hapus, ganti foreground service manual? DITOLAK

- Alasan sama seperti §2.3: fitur unduh latar + antrean + `Constraints`
  (jaringan) harus dibangun ulang; penghematan kotor 1.681.394 B `.class`
  tidak sebanding dengan risiko + penulisan ulang. Bukan tugas pass ini.

### 4.3 `core-ktx` — hanya 1 pemakaian (`ContextCompat` di `MainActivity`)? DITOLAK

- `core-ktx` ditarik **transitif** oleh `activity-compose`, `navigation-compose`,
  dan hampir semua artefak AndroidX — menghapus deklarasi eksplisit tidak
  menghapus artefaknya dari APK. Penghematan ≈ **0 byte**. Mengganti
  `ContextCompat` dengan API framework hanya menambah `if (SDK_INT)` tanpa
  manfaat ukuran. Pertahankan.

### 4.4 `kotlinx-coroutines-android` — tidak ada `Dispatchers.Main` langsung? DITOLAK

- `viewModelScope` (4 pemakaian) membutuhkan `Dispatchers.Main.immediate`
  dari artefak ini; Room-ktx / WorkManager / lifecycle juga menariknya
  transitif. Deklarasi eksplisit hanya mem-pin versi 1.9.0. Pertahankan.

### 4.5 Media3 — turunkan ke `media3-exoplayer` saja (hapus `session`)? DITOLAK

- `media3-session` dipakai nyata (`PlaybackService.kt`: `MediaSession` /
  `MediaSessionService` — notifikasi + kontrol media sistem). Menghapusnya
  mematikan integrasi notifikasi/kontrol media. `media3-common` dipakai
  `MediaItem`/`Player`/`ForwardingPlayer`. Ketiganya dipertahankan.

### 4.6 Coil 3.0.4 — ganti pemuat gambar manual? DITOLAK

- Dipakai 7 layar (`AsyncImage`). Pengganti manual (BitmapFactory +
  cache + coroutine) adalah penulisan ulang + risiko OOM di HP kentang.
  Ukuran Coil TIDAK TERUKUR (P1 §5.2.3), jadi tidak ada angka penghematan
  yang bisa diklaim. Pertahankan.

### 4.7 Compose BOM 2024.12.00 — naikkan BOM / turunkan Material3? TIDAK DIUBAH

- Tidak ada temuan keamanan/kompatibilitas yang mengharuskan bump BOM di
  pass ini; bump BOM tanpa build yang bisa diuji (Gradle rusak) adalah
  risiko tanpa manfaat terukur. Material3 dipakai luas (12 file). Tidak diubah.

## 5. Perkiraan penghematan ukuran (jujur: kecil)

| Perubahan | Penghematan APK rilis (perkiraan) |
|---|---|
| `ui-tooling-preview` → `debugImplementation` | **Puluhan KB dex** (TIDAK TERUKUR; artefak hanya anotasi Preview — verifikasi di APK CI) |
| OkHttp 4.12.0 → 4.12.1 | **~0** (patch sertifikat; jar ~16 KB lebih kecil terkompresi, bukan klaim dex) |
| Hapus `room-testing` | **0 byte** (dependensi tes) |
| **Total pass ini** | **Puluhan KB, bukan penentu anggaran** |

Konteks yang tidak boleh hilang: penentu anggaran 5 MB tetap `.so` Rust
(3.782.632 B strip arm64) + dex (Media3 6.582.703 B `.class`, stdlib+coroutines
7.383.700 B `.class`, WorkManager, OkHttp — semuanya **dipakai nyata** dan
dipertahankan di audit ini). Audit ini membuktikan tidak ada dependensi
besar yang menganggur: **satu-satunya dependensi implementation yang
tidak terpakai adalah `ui-tooling-preview`, dan satu-satunya dependensi
tes yang tidak terpakai adalah `room-testing`.** Sisa jalan ke ≤5 MB tetap
strip `.so` + split ABI (sudah diputuskan) + R8 (tugas agen build/QA) —
bukan penghapusan dependensi. Lihat PERF-APK-COMPONENTS.md §5.3–§5.4 dan
PERF-BUDGET.md §3–§4.

## 6. Yang masih butuh log CI / build pertama

1. **Kompilasi setelah perubahan ini** — `debugImplementation(ui-tooling-preview)`,
   OkHttp 4.12.1, hapus `room-testing`: butuh `./gradlew :app:assembleRelease`
   di CI/GitHub Actions (Gradle VM ini rusak). Risiko dinilai praktis nol
   (bump patch tanpa API berubah + 2 penghapusan grep-0), tapi "dinilai"
   bukan "terverifikasi".
2. **Ukuran dex nyata per varian ABI** — termasuk efek riil pemindahan
   `ui-tooling-preview` keluar dari dex rilis (bandingkan `classes.dex`
   sebelum/sesudah bila ada baseline; bila tidak ada, cukup catat ukuran
   dex final).
3. **Konfirmasi resolusi transitif OkHttp 4.12.1** — `okio 3.6.0` tetap
   ter-resolve (cek `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`
   di CI; bila okio ternyata naik, laporkan — changelog resmi bilang tidak).
4. **Ukuran `.class` Compose/Coil yang sebenarnya** — tetap TIDAK TERUKUR
   (P1 §5.2.3); hanya bisa dibaca dari cache Gradle CI / APK pertama.
5. **Tindak lanjut opsional (bukan tugas pass ini):** ganti OkHttp →
   `HttpURLConnection` di `DownloadWorker` bila dex meluber (§4.1); tulis
   ulang binding UniFFI ke JNI bila JNA terbukti memberatkan (§2.2).
   Keduanya butuh keputusan koordinator/Malik + pengujian perangkat.

## Lampiran — perintah grep (reprodusibilitas, HEAD `0d622ae`)

```bash
cd app/src
grep -rn "Preview\|tooling" main test --include='*.kt'   # 0 @Preview / 0 tooling import
grep -c "com.sun.jna" main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt  # 26
grep -rln "okhttp3" main test --include='*.kt'           # DownloadWorker.kt + DownloadWorkerTest.kt
grep -rln "androidx.work" main test --include='*.kt'     # DownloadWorker.kt, MusicTodayApp.kt, DownloadWorkerTest.kt
grep -rn "MigrationTestHelper\|TestHelper\|room.testing" test --include='*.kt'  # 0 hasil
grep -rln "coil3" main --include='*.kt'                  # 7 file (AsyncImage)
grep -rho "androidx.media3\.[a-z]*" main --include='*.kt' | sort | uniq -c  # common 3, exoplayer 1, session 5
grep -rho "androidx.compose.material3\.[A-Za-z]*" main --include='*.kt' | sort | uniq -c
```

Catatan: `core/Cargo.toml` dan `docs/GRADLE-GATE-LOG.md` tampak termodifikasi
di `git status` saat audit ini berjalan — itu pekerjaan worker lain dalam
gelombang yang sama; **tidak disentuh** oleh audit ini. Commit audit ini
hanya mencakup `app/build.gradle.kts` + dokumen ini.
