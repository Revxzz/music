# Audit Ukuran APK — Modul AndroidX di Luar Compose / Media3 / Room (Worker B9)

- **Tanggal:** 2026-12-22 ~12:40–13:00 WIB
- **Worker:** B9 (paket audit ukuran APK), gelombang 50 agent rebuild MusicToday
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`,
  HEAD saat ukur `9d2380b` (tugas menyebut `eb97e89`; HEAD bergerak karena
  50 agent komit bersamaan — angka dex tidak bergantung pada HEAD, hanya grep
  pemakaian kode yang dilakukan pada HEAD ini)
- **Sumber ukur:** `~/workspace/musictoday-apk/v3/` —
  `app-arm64-v8a-debug.apk` (11.085.727 B) dan `app-armeabi-v7a-debug.apk`
  (9.669.005 B), `output-metadata.json` version 3, variant debug, versionCode 1
- **Alat:** parser DEX tulisan sendiri (Python `struct`, tanpa dependensi luar),
  `zipfile` Python, `strings -e l`, `curl` ke Google Maven / Maven Central
  untuk POM dependensi. **Gradle TIDAK dijalankan** (rusak di VM ini);
  kompilasi Kotlin HANYA bisa dibuktikan CI. CI run #15 sedang jalan dan
  TIDAK disentuh.
- **Dokumen acuan (dibaca dulu):** `docs/analysis/DEX-AUDIT-GILA.md`
  (audit dex pre-R8, APK run #6) dan `docs/analysis/DEPS-AUDIT.md`.
  Laporan ini **melanjutkan** keduanya untuk APK v3, bukan mengulanginya.

## 0a. Koreksi pasca-komit (2026-12-22 ~13:05 WIB) — PENTING, baca dulu

Klaim §3/§4.1 bahwa `DownloadWorker.enqueue()` punya **0 pemanggil sudah
KADALUWARSA saat laporan ini ditulis**: komit C5 `6719c2c` ("tombol Unduh di
Player + retry terbatas saat jaringan putus") menambahkan tombol **Unduh**
di `PlayerScreen.kt:178` yang memanggil
`DownloadWorker.enqueue(context, song.id, song)` (dengan
`PlayerViewModel.currentSongForDownload()`). Pada HEAD waktu grep B9
(`9d2380b`) klaim itu benar, tapi C5 sudah ada di histori sebelum komit
B9 mendarat — histori bergerak di bawah B9 karena 50 agent bekerja
bersamaan. **Koreksi:**

- WorkManager kini **terjangkau dari UI** (fitur unduh hidup ujung-ke-ujung:
  tombol Unduh → `enqueue()` → `DownloadWorker` → Room). Usulan **P3
  (§6) DITARIK SEPENUHNYA** — tidak ada dasar lagi mengusulkan penghapusan
  WorkManager, dan verdict §4.1 berubah dari "fitur tidak terpicu" menjadi
  "fitur hidup; tidak ada trim sub-bagian yang aman".
- Angka ukuran di §2 **tidak berubah** (diukur dari APK v3, bukan dari HEAD).
- Catatan silang: komit B11 `0508974` menghapus blanket keep
  `kotlinx.serialization` (257 kelas mati menurut B11) — bila terbukti di
  CI, sebagian hemat P2 (§6, ~54 KB deflate) mungkin sudah terealisasi
  tanpa mengganti navigation-compose. Itu pekerjaan B11, bukan B9; tidak
  diverifikasi di sini.

## 0. Koreksi baseline (penting)

Angka baseline di tugas — dex **13.255.134 B terkompresi** — adalah angka
**pre-R8** dari DEX-AUDIT-GILA (APK run #6: 11 file dex, 33.867.300 B stored).
APK v3 yang diukur di sini **sudah R8** (minify + shrinkResources aktif di
debug) dan jauh lebih kecil:

| | Pre-R8 (run #6, DEX-AUDIT-GILA) | v3 (diukur di sini) | Perubahan |
|---|---:|---:|---:|
| File dex | 11 | **2** (`classes.dex` + `classes2.dex`) | −9 |
| Dex stored | 33.867.300 B | **15.255.144 B** | −55% |
| Dex deflate (di dalam APK) | 13.255.134 B | **6.562.603 B** (rasio 0,430) | −50% |
| Kelas | 20.746 | **12.426** | −40% |
| Method terdefinisi | 139.399 method_ids | **74.005** (79.888 method_ids) | −47% |
| Byte kode (insns) | 7.857.724 B | **4.009.140 B** | −49% |

Dex **identik byte-per-byte** di kedua APK (md5 `classes.dex`
`e1e8fe89aa85f39942b3c55a0f86ae3c`, `classes2.dex`
`52066e851a04190851ab529c5e49a029` cocok di arm64 dan armv7) — dex tidak
bergantung ABI. R8 sudah memangkas habis: `lifecycle-livedata` (ditarik
WorkManager) sudah **0 kelas** di dex, `androidx.startup` tinggal 1 kelas
8 B kode, `androidx.annotation` tinggal 1 kelas 0 B kode. Sisa trim yang
masih ada sebagian besar **bukan** kemenangan aman (lihat §4).

## 1. Cara ukur

1. Ekstrak kedua dex dari APK arm64-v8a (verifikasi md5 identik dengan armv7).
2. Parser DEX (`scripts/measure-apk-androidx-other-b9.py`, salinan alat ukur
   yang bisa dijalankan ulang): baca header → `string_ids` → `type_ids` →
   `method_ids` → `class_defs` → `class_data` → `code_item`; per kelas hitung
   jumlah method terdefinisi dan byte kode (`insns_size × 2`).
3. Agregasi per paket (`androidx/core/app`, dst.), lalu kelompokkan per
   **modul** (satu modul = satu artefak Maven, mis. semua `androidx/work/**`
   = WorkManager).
4. Angka utama = **byte kode (eksak)** + kelas + method. Kolom `~deflate`
   adalah **estimasi** = byte kode × 0,430 (rasio deflate keseluruhan dex
   v3) — string/debug_info/annotations dex (±74% isi dex stored) tidak bisa
   diatribusikan per modul secara eksak, jadi angka deflate per modul selalu
   estimasi dan diberi tanda `~`.
5. Pemakaian di kode aplikasi: `grep` import `androidx.*` di
   `app/src/main/java` pada HEAD `9d2380b` + grep pemanggil (`enqueue(`,
   `@Serializable`, `composable(`).
6. Asal transitif: baca POM artefak langsung dari Google Maven / Maven
   Central (`dl.google.com`, `repo1.maven.org`) — bukan tebakan.

## 2. Hasil: per modul AndroidX di luar Compose / Media3 / Room

Total kode dex 4.009.140 B. Subtotal semua modul di bawah:
**487.182 B kode = 12,15% kode dex**, ~209.581 B deflate (estimasi) =
**3,19% dex deflate (6.562.603 B) = 1,89% APK arm64 (11.085.727 B)**.
Sisanya: Compose, Media3, Kotlin stdlib/coroutines, Guava/ListenableFuture
di luar `androidx/concurrent`, OkHttp/Okio, JNA, Coil, kode aplikasi
(`com.musictoday` 38 kelas / 10.180 B kode = 0,25%), `kotlinx.serialization`
(dihitung terpisah di bawah karena ditarik navigation-compose).

| Modul | Kelas | Method | Kode (B) | % kode dex | ~Deflate (B) | Dipakai aplikasi? |
|---|---:|---:|---:|---:|---:|---|
| WorkManager (`androidx/work/**`) | 535 | 2.692 | **155.292** | 3,87% | ~66.805 | Ya — tombol Unduh → `enqueue()` (C5, lihat §0a) |
| navigation (`androidx/navigation/**`) | 196 | 1.156 | **72.098** | 1,80% | ~31.016 | Ya — 8 destinasi, rute string (§4.2) |
| `kotlinx.serialization` (transitif nav) | 256 | 1.638 | **53.640** | 1,34% | ~23.075 | **Tidak** — 0 `@Serializable` (§4.2) |
| core (`androidx/core/**`) | 276 | 1.154 | **50.240** | 1,25% | ~21.613 | Ya — 1 import langsung, tapi basis semua lib (§4.5) |
| lifecycle (`androidx/lifecycle/**`) | 128 | 467 | **22.878** | 0,57% | ~9.842 | Ya, berat (§4.5) |
| exifinterface (transitif media3) | 10 | 106 | **22.922** | 0,57% | ~9.861 | **Tidak** langsung — milik ExoPlayer (§4.3) |
| activity (`androidx/activity/**`) | 81 | 376 | **14.142** | 0,35% | ~6.084 | Ya — `ComponentActivity`/`setContent` |
| profileinstaller (transitif activity) | 23 | 133 | **10.634** | 0,27% | ~4.575 | **Tidak** — tanpa baseline profile (§4.4) |
| sqlite (`androidx/sqlite/**`, dep Room) | 38 | 188 | 6.010 | 0,15% | ~2.585 | Ya (Room) — di luar lingkup tugas |
| concurrent-futures | 22 | 101 | 4.334 | 0,11% | ~1.864 | Internal WorkManager/Room |
| savedstate | 15 | 49 | 2.240 | 0,06% | ~964 | Internal activity/lifecycle |
| arch.core | 16 | 77 | 2.206 | 0,06% | ~949 | Internal Room/WorkManager |
| versionedparcelable | 7 | 75 | 2.084 | 0,05% | ~897 | Dep core |
| media support (`androidx/media`) | 15 | 40 | 1.694 | 0,04% | ~729 | Transitif media3-session — luar lingkup |
| appcompat (sisa transitif) | 7 | 28 | 1.638 | 0,04% | ~705 | **Tidak** — remnant (§4.5) |
| vectordrawable+autofill+customview | 37 | 45 | 1.378 | 0,03% | ~593 | Remnant |
| interpolator | 2 | 5 | 1.004 | 0,03% | ~432 | Dep core |
| tracing | 3 | 15 | 662 | 0,02% | ~285 | Internal Compose/Media3 |
| emoji2 (sisa) | 4 | 9 | 88 | 0,00% | ~38 | Remnant (stub initializer) |
| graphics.path | 4 | 12 | 58 | 0,00% | ~25 | Kode saja; `.so`-nya 10.096 B, lihat §5 |
| startup | 1 | 1 | 8 | 0,00% | ~3 | Sudah habis dipangkas R8 |
| annotation | 1 | 0 | 0 | 0,00% | 0 | Hanya `Keep`, 0 kode |

Rincian sub-paket terbesar (untuk verifikasi ulang):
`androidx/collection` 68 kelas / 61.612 B (transitif, dipakai Compose dkk —
bukan modul yang bisa dihapus, dicatat di sini karena sering disangka
modul mandiri); `androidx/work/impl/model` 91 kelas / 48.906 B;
`androidx/navigation` (inti) 125 kelas / 51.580 B +
`navigation/compose` 63 kelas / 18.650 B + `navigation/serialization`
6 kelas / 1.660 B; `androidx/core/app` 67 kelas / 18.594 B +
`core/view` 115 kelas / 15.242 B; `androidx/lifecycle` (inti) 95 kelas /
18.192 B.

## 3. Pemakaian di kode aplikasi (grep, HEAD `9d2380b`)

| Modul | Bukti pemakaian |
|---|---|
| lifecycle | `ViewModel` 9, `collectAsStateWithLifecycle` 8, `viewModelScope` 4, `ViewModelProvider` 3, `viewModelFactory`/`initializer`/`viewModel()` 1 — **dipakai berat** |
| navigation-compose | `NavHost`, `composable`, `rememberNavController`, `NavType.StringType` — **8 destinasi** di `NavGraph.kt` (HOME, SEARCH, LIBRARY + 5 lain), semua rute string |
| activity-compose | `setContent` 1, `ComponentActivity` 1 — **esensial** |
| core-ktx | `ContextCompat` 1 import — pemakaian langsung kecil, tapi `androidx.core` adalah dependensi transitif activity/work/compose |
| workmanager | `CoroutineWorker`, `WorkManager`, `OneTimeWorkRequestBuilder`, `Constraints`, `NetworkType`, `Configuration`, `WorkerFactory` — **12 import di `DownloadWorker.kt` + `MusicTodayApp.kt`**; `DownloadWorker.enqueue()` **dipanggil dari tombol Unduh** `PlayerScreen.kt:178` (C5 `6719c2c`) — lihat koreksi §0a |
| startup | 0 import; `InitializationProvider` ada di `AndroidManifest.xml` (auto-init WorkManager dimatikan, lazy via `Configuration.Provider`) |
| appcompat / annotation / exifinterface / profileinstaller / savedstate | **0 import** di main |

## 4. Modul besar tapi pemakaian kecil — verdict trim

### 4.1 WorkManager: 155.292 B kode (~66,8 KB deflate) — TERBESAR di lingkup ini

- Dipakai secara arsitektur: `DownloadWorker` (CoroutineWorker) lengkap
  dengan `Factory`, `Configuration.Provider` di `MusicTodayApp`, dan
  `DownloadWorkerTest`. **Koreksi (§0a):** fitur unduh kini **hidup
  ujung-ke-ujung** — tombol Unduh di `PlayerScreen.kt:178` (C5 `6719c2c`)
  memanggil `DownloadWorker.enqueue(context, song.id, song)`. Observasi
  awal B9 ("`enqueue()` 0 pemanggil") hanya berlaku pada HEAD `9d2380b`
  dan sudah disusul C5.
- Sub-bagian WorkManager tidak bisa dipangkas satu-satu: `impl/model`
  (48.906 B), `systemalarm`/`systemjob`/`greedy`/`multiprocess`
  (2.186 B), `constraints/trackers` — semuanya reachable dari
  `WorkManagerImpl` internal; R8 sudah membuktikan tidak ada yang mati
  (yang mati, mis. `livedata`, sudah 0 kelas).
- **Verdict: TIDAK ADA trim aman.** WorkManager adalah fitur hidup yang
  dipakai; satu-satunya "penghematan" adalah menghapus fitur unduh —
  bukan opsi lagi setelah C5. Usulan P3 di §6 **ditarik**.

### 4.2 navigation-compose + kotlinx.serialization: 125.738 B kode (~54,1 KB deflate)

- Navigation sendiri 72.098 B; serialization 53.640 B (256 kelas, 1.638
  method) ditarik `navigation-compose:2.8.4` untuk rute type-safe.
  Aplikasi memakai **0 `@Serializable`** (grep main = 0) dan semua rute
  string + `NavType.StringType` — serialization murni beban mati dari sisi
  aplikasi, tapi **reachable dari kode navigation-compose** (lookup
  serializer di jalur `NavType`/type-safe API) sehingga R8 mempertahankannya.
- Mengganti NavHost dengan navigasi manual berbasis state (`var
  currentScreen` + `when`) akan menghemat ~54 KB deflate, tapi mengubah
  perilaku: back stack, saved-state per destinasi, argumen `navArgument`,
  dan transisi. Itu perubahan arsitektur + perilaku produksi.
- **Verdict: TIDAK ADA trim aman di level dependensi.** `exclude`
  serialization dari navigation-compose berisiko `NoClassDefFoundError` di
  jalur yang belum tentu ter-cover tes. Diusulkan sebagai opsi P2 di §6
  (butuh keputusan Malik/koordinator), **tidak diterapkan**.

### 4.3 ExifInterface: 22.922 B kode (~9,9 KB deflate) — pemakaian aplikasi 0

- Asal **terverifikasi dari POM**: `media3-exoplayer:1.5.0` mendeklarasikan
  `androidx.exifinterface:exifinterface:1.3.6` scope `runtime`.
  Bukan dari Coil (POM `coil-core:3.0.4` tidak mendeklarasikannya) dan
  bukan dari core (POM `core:1.13.1` tidak mendeklarasikannya).
- R8 mempertahankan `ExifInterface` utuh (45 method, 18.384 B kode) —
  artinya ada jalur ExoPlayer yang memanggilnya (pembacaan orientasi EXIF
  pada pemutaran gambar/metadata). Kelas-kelas lain hanya 10 total, jadi
  ini bukan kasus "library besar, dipakai sedikit" — ini satu kelas yang
  memang dipakai pemiliknya.
- **Verdict: TIDAK ADA trim aman.** Exclude dari media3-exoplayer berisiko
  crash runtime di perangkat saat ExoPlayer menyentuh jalur itu. Dicatat
  saja sebagai biaya transitif Media3 (di luar lingkup tugas ini).

### 4.4 ProfileInstaller: 10.634 B kode (~4,6 KB deflate) — SATU-SATUNYA trim aman

- Asal **terverifikasi dari POM**: `androidx.activity:activity:1.9.3`
  mendeklarasikan `androidx.profileinstaller:profileinstaller:1.3.1`
  scope `runtime`. (POM `compose ui:1.7.8`, `navigation-compose:2.8.4`,
  `media3-common/session:1.5.0`, `lifecycle-runtime:2.8.7`,
  `room-runtime:2.6.1`, `startup-runtime:1.2.0` diperiksa — tidak ada yang
  mendeklarasikannya.)
- Bukti di APK v3: `ProfileInstallReceiver` + `ProfileInstallerInitializer`
  (via `androidx.startup`) **ada** di manifest biner
  (`strings -e l AndroidManifest.xml`); 23 kelas dipertahankan R8, dengan
  `ProfileTranscoder` terbesar (44 method, 4.842 B).
- Fungsinya hanya satu: memasang **baseline profile** (`.prof`) bila ada.
  Repo ini **tidak punya baseline profile** (`find *baseline-prof*` = 0
  file) dan tidak ada proses yang menghasilkannya — receiver +
  initializer tidak pernah melakukan apa pun yang berguna.
- **Verdict: TRIM AMAN** lewat `exclude` di `activity-compose` (lihat
  diff persis §6 P1). Perkiraan hemat: ~4,6 KB deflate dex + receiver
  hilang dari manifest + sedikit `resources.arsc`. Kecil, tapi nol risiko
  perilaku karena tidak ada profil untuk dipasang. **Tidak dikomit** karena
  menyentuh `app/build.gradle.kts` (file bersama) — aturan worker: laporkan
  sebagai usulan. **Butuh CI** untuk membuktikan build tetap hijau.

### 4.5 Sisanya: tidak ada trim

- `androidx.collection` (61.612 B): utilitas bersama Compose/Room/Media3/
  lifecycle — menghapusnya mustahil tanpa menghapus pemiliknya.
- `androidx.core` (50.240 B): basis activity/work/compose; 1 import
  langsung (`ContextCompat`) tidak relevan — core tidak bisa dihapus.
- `androidx.lifecycle` (22.878 B): dipakai berat (§3).
- `androidx.activity` (14.142 B): esensial.
- `androidx.sqlite` / `arch.core` / `concurrent-futures` /
  `versionedparcelable` / `interpolator` / `savedstate` /
  `vectordrawable` / `tracing` / `emoji2` / `startup` / `annotation` /
  `appcompat` (sisa 7 kelas / 1.638 B: `ResourceManagerInternal`,
  `DrawableUtils`, `AppCompatResources`, `R$drawable`/`R$styleable`):
  semuanya internal/transitif/remnant di bawah ~6 KB kode; exclude
  apa pun di sini risikonya lebih besar daripada hematnya (maksimal
  ~1–3 KB deflate per item, kecuali sqlite yang milik Room).
- Yang sudah dipangkas R8 dan **tidak perlu diapa-apakan**:
  `lifecycle-livedata` 0 kelas, `startup` 1 kelas 8 B, `annotation`
  1 kelas 0 B.

## 5. Catatan non-dex (konteks APK, bukan temuan utama)

- `res/` total: 170 file, **89.162 B terkompresi** / 162.981 B stored
  (0,8% APK) — terbesar `media3_icon_circular_play.png` 2.683 B dan layout
  notifikasi media3/`notification_template_*` (~1 KB tiap file); tidak ada
  kontribusi material dari modul AndroidX lain.
- `resources.arsc` 335.804 B, disimpan tanpa kompresi (STORED).
- `META-INF/androidx/annotation/annotation/LICENSE.txt` 10.175 B stored /
  3.563 B terkompresi — sepele.
- `lib/arm64-v8a/libandroidx.graphics.path.so` **10.096 B** (STORED, tidak
  terkompresi) — dari Compose graphics, di luar lingkup tugas ini; dicatat
  karena sering terlewat: satu-satunya `.so` AndroidX di APK.
- `okhttp3/internal/publicsuffix/publicsuffixes.gz` 41.394 B — milik OkHttp,
  di luar lingkup.

## 6. Usulan (diff persis — TIDAK dikomit, file bersama)

### P1 — [AMAN, butuh CI] Exclude ProfileInstaller dari activity-compose

Hemat terukur: ~10.634 B kode → **~4,6 KB deflate** + receiver hilang dari
manifest. Risiko: nol perilaku (tidak ada baseline profile di repo).
Justifikasi: §4.4.

```diff
--- a/app/build.gradle.kts
+++ b/app/build.gradle.kts
@@ -59,7 +59,11 @@ dependencies {
     implementation("androidx.compose.ui:ui")
     // ui-tooling-preview: 0 pemakaian di main+test (tidak ada @Preview /
     // import androidx.compose.ui.tooling.preview — audit DEPS-AUDIT.md §2).
     // Hanya debugImplementation agar kelas Preview tidak ikut ke APK rilis.
     debugImplementation("androidx.compose.ui:ui-tooling-preview")
     implementation("androidx.compose.material3:material3")
-    implementation("androidx.activity:activity-compose:1.9.3")
+    // B9 (APK-SIZE-ANDROIDX-OTHER-B9 §4.4): ProfileInstaller 1.3.1
+    // (runtime dep activity 1.9.3, POM terverifikasi) hanya memasang
+    // baseline profile; repo tidak punya baseline-prof.txt, jadi
+    // ProfileInstallReceiver + ProfileInstallerInitializer di APK v3
+    // (23 kelas / 10.634 B kode) tidak pernah berguna. Exclude aman;
+    // butuh CI hijau sebagai bukti (Gradle rusak di VM ini).
+    implementation("androidx.activity:activity-compose:1.9.3") {
+        exclude(group = "androidx.profileinstaller")
+    }
```

### P2 — [BUTUH KEPUTUSAN MALIK/KOORDINATOR] Ganti navigation-compose dengan navigasi manual

Hemat terukur: ~125.738 B kode → **~54 KB deflate** (nav 72.098 B +
serialization 53.640 B). Biaya: kehilangan back stack, saved-state per
destinasi, `navArgument`, transisi NavHost; 8 destinasi di `NavGraph.kt`
harus ditulis ulang + tes navigasi diperbarui. Bukan perubahan aman —
jangan dilakukan tanpa keputusan eksplisit.

### P3 — [DITARIK, lihat §0a] ~~Hapus WorkManager bila fitur unduh memang tidak dipakai~~

**Ditarik 2026-12-22 ~13:05 WIB.** Dasar usulan ini (observasi
"`DownloadWorker.enqueue()` 0 pemanggil") sudah tidak berlaku: C5
(`6719c2c`) menambahkan tombol Unduh di Player yang memanggil
`enqueue()`. Fitur unduh hidup dan tidak ada penghapusan yang diusulkan.
Angka ukuran WorkManager di §2 tetap berlaku sebagai dokumentasi biaya
modul (~67 KB deflate), bukan sebagai kandidat hapus.

## 7. Yang masih butuh CI / masih terbuka

1. **P1 butuh CI hijau** (run baru, bukan run #15 yang sedang jalan):
   membuktikan `exclude profileinstaller` tidak merusak build maupun
   startup. Tidak bisa dibuktikan lokal (Gradle rusak di VM ini).
2. **P2 butuh keputusan Malik/koordinator** sebelum ada yang
   dikerjakan — perubahan perilaku/arsitektur, bukan trim. **P3 ditarik**
   (§0a, C5 sudah menghidupkan fitur unduh).
3. **Target ≤5 MB tetap tidak tercapai oleh lingkup ini:** seluruh modul
   AndroidX non-Compose/Media3/Room hanya ~209 KB deflate; bahkan bila
   P1+P2 keduanya diambil (~59 KB deflate), APK arm64 hanya turun
   11.085.727 B → ~11,03 MB. Keputusan soal target tetap di koordinator/
   Malik (sesuai verdict tim optimasi: dex saja sudah 2,53× target).
4. **Tidak ada perubahan perilaku produksi yang dikomit di sini.**
   Komit ini hanya berisi laporan ini + skrip ukur
   (`scripts/measure-apk-androidx-other-b9.py`); `cargo test` tidak
   relevan (tidak ada file Rust yang disentuh).
5. R8 di v3 sudah bekerja sangat baik (dex −50% vs pre-R8); audit
   lanjutan sebaiknya fokus ke Compose/Media3 (di luar lingkup B9) atau
   ke `.so` Rust, bukan ke AndroidX lain.

## Lampiran A — Reproduksibilitas

```sh
python3 scripts/measure-apk-androidx-other-b9.py \
  ~/workspace/musictoday-apk/v3/app-arm64-v8a-debug.apk
```

Skrip mengekstrak dex dari APK, mem-parse `class_defs`/`class_data`/
`code_item`, dan mencetak tabel per modul yang sama dengan §2. Parser
diverifikasi silang: total 12.426 kelas / 74.005 method terdefinisi /
4.009.140 B kode; dex kedua APK identik md5 (lihat §0). Angka pre-R8
pembanding dikutip dari `docs/analysis/DEX-AUDIT-GILA.md` §2 (11 dex,
20.746 kelas, 7.857.724 B kode).
