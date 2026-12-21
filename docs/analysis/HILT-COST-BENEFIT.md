# Analisis Biaya/Manfaat Hilt (N7) — MusicToday Rebuild

- **Tanggal:** 2026-12-21 (01:47 WIB)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Status dokumen:** Analisis baca-saja. Tidak ada kode yang diubah. Tidak ada keputusan yang diambil — ruling N7 tetap wewenang Malik.
- **Sumber yang dibaca:** `docs/PLAN.md`, `docs/PERF-BUDGET.md`, `docs/analysis/FINAL-REVIEW.md` (§N7),
  `docs/analysis/FINAL-REVIEW-2.md`, `docs/analysis/WIRING-REVIEW.md`, `LEDGER.md` (baris N7),
  `app/build.gradle.kts`, `build.gradle.kts`, seluruh `app/src/main/java` (di luar binding UniFFI hasil generate),
  dan `app/src/test/java`.
- **Batasan pengukuran:** Gradle **diblokir total** di VM ini, jadi **tidak ada satu pun angka build/APK/dex di laporan ini
  yang diukur dari build Hilt** — karena build Hilt tidak pernah dijalankan. Semua angka ukuran Hilt ditandai
  eksplisit sebagai *perkiraan* dan wajib diverifikasi A/B setelah Gradle lolos. Angka yang dikutip dari repo
  (jumlah file, factory, tes) adalah hasil hitung langsung dari HEAD `4126baf`.

---

## 1. Ringkasan eksekutif

**Rekomendasi: Opsi 3 — tunda keputusan migrasi sampai setelah v1.0.0 (tepatnya: setelah build Gradle pertama
lolos hijau + APK pertama terukur). Sementara itu jalankan Opsi 2 — rapikan DI manual yang ada.**

Alasan intinya ada tiga, dan ketiganya spesifik untuk proyek ini — bukan argumen umum soal Hilt:

1. **Manfaat Hilt di proyek ini kecil karena sebagian besar ViewModel tidak bisa di-inject langsung.**
   Dari 9 ViewModel, 6 menerima argumen runtime dari navigasi (`songId`, `artistId`, `coverUrl`, antrean,
   `playbackEnded`) yang tidak bisa disediakan Hilt tanpa `@AssistedInject` + `@AssistedFactory`. Tiga factory
   manual bernama tidak akan hilang — mereka hanya berubah bentuk menjadi interface assisted factory beserta
   kode generate-nya. Penghapusan boilerplate yang dijanjikan Hilt sebagian besar tidak terjadi di sini.
2. **Migrasi sekarang tidak dapat diverifikasi.** 353 tes Kotlin belum pernah dieksekusi satu kali pun
   (Gradle diblokir). Migrasi yang menyentuh 8 titik wiring NavGraph, `MusicTodayApp`, `PlaybackService`,
   `DownloadWorker`, dan `MusicDatabase` — tanpa kemampuan compile dan tanpa satu tes hijau sebagai baseline —
   berarti kerusakan akibat migrasi tidak bisa dibedakan dari kerusakan yang sudah ada sebelumnya.
3. **Anggaran APK tidak memberi ruang untuk tambahan dex yang belum terukur.** Target APK ≤ 5 MB; menurut
   `docs/PERF-BUDGET.md` §3, `.so` arm64 setelah strip (3,77 MB) hanya menyisakan **1,40 MiB untuk
   dex + resource + manifest + overhead**. Dex saat ini **belum terverifikasi**, R8 **nonaktif**
   (`isMinifyEnabled = false`), dan tambahan dex dari Hilt belum pernah diukur di repo ini. Menambah
   dependensi sebelum dex pertama terukur adalah menambah variabel ke anggaran yang sudah hampir habis.

Yang **tidak** direkomendasikan laporan ini: migrasi penuh sekarang (Opsi 1), dan membiarkan DI manual apa adanya
tanpa dokumentasi (status quo tanpa Opsi 2). DI manual saat ini **berfungsi** — tetapi wiring-nya tersebar di
5 lokasi dan sudah pernah menimbulkan bug nyata (F4: `MusicToday()` dikonstruksi 4 kali), jadi kerapian minimum
wajib dikerjakan walau migrasi ditunda.

---

## 2. Fakta dasar: apa yang PLAN minta vs apa yang ada

| Item | PLAN.md | Kenyataan di HEAD `4126baf` |
|---|---|---|
| Hilt di Tech Stack | `docs/PLAN.md:9` — "Kotlin 2.x + Jetpack Compose + Media3 + Room + **Hilt (UI & playback)**" | **Tidak ada.** `grep -i hilt` di `app/` = 0 kecocokan kode; hanya 3 komentar "tanpa Hilt" di file factory. Tidak ada dependensi Hilt di `app/build.gradle.kts`. |
| Ruling N7 | — | **Belum ada.** `FINAL-REVIEW.md` §N7, `FINAL-REVIEW-2.md`, dan `LEDGER.md` (5 penyebutan) semuanya mencatat "butuh ruling Malik". Fix Pass 4 secara eksplisit melewati N7 ("DILEWATI (butuh ruling Malik)"). |
| Dampak fungsional hari ini | — | **Tidak ada kerusakan fungsional** akibat tidak memakai Hilt (kesimpulan FINAL-REVIEW N7 juga). Aplikasi berjalan dengan DI manual. |

Catatan: PLAN hanya menyebut Hilt satu baris di Tech Stack — tidak ada modul, scope, atau pola Hilt yang
dirinci di Task 1–8. Jadi "mematuhi PLAN" dalam hal ini berarti satu keputusan (pakai Hilt) tanpa spesifikasi
implementasi; detailnya tetap harus dirancang saat migrasi.

---

## 3. Inventaris DI manual yang ada (dihitung dari HEAD `4126baf`)

### 3.1 Komposisi keseluruhan: 5 lokasi wiring, bukan 1 composition root

| # | Lokasi | Peran wiring | Bentuk |
|---|---|---|---|
| 1 | `MusicTodayApp.kt` | Composition root de facto: `sharedCore` (`MusicToday.newWithCache`), `musicRepository`, `audioSource`, `downloadUrlProvider`; memasang `PlaybackService.audioSourceFactory`; `workManagerConfiguration` dengan `DownloadWorker.Factory` | `lateinit var` + `companion object var coreFactory` (seam tes) |
| 2 | `MainActivity.kt:116-125` | Mengambil `app.musicRepository`; `PlaybackService.getEngine(context).repository` sebagai `playerRepository`; membuat `playbackEnded` (`MutableSharedFlow`) dan `nowPlaying` | `remember { }` di Compose |
| 3 | `ui/navigation/NavGraph.kt` | **8 titik wiring ViewModel** (lihat §3.2) + `PendingQueueState` (titip antrean F3) | `viewModel(factory = …)` per destinasi |
| 4 | `player/PlaybackService.kt` | `companion object var audioSourceFactory: (() -> AudioSource)?`; singleton mesin `getEngine(context)` (`@Volatile var engine`, `synchronized`) | Static mutable + singleton manual |
| 5 | `data/local/MusicDatabase.kt:37-58` | Singleton Room `getInstance(context)` (`@Volatile INSTANCE`, `synchronized`, `fallbackToDestructiveMigration`) | Singleton manual |

Selain itu ada 1 seam tes lagi: `SharedCoreWiringTest` memakai `MusicTodayApp.coreFactory` (fake `MusicToday(NoPointer)`).

**Total: 3 factory ViewModel bernama + 5 inline factory + 1 WorkerFactory + 2 singleton manual + 2 static seam
(`coreFactory`, `audioSourceFactory`).** Seorang pengembang baru harus membaca 5 file untuk memahami graf dependensi.

### 3.2 Sembilan ViewModel dan nasibnya di bawah Hilt

| ViewModel | Konstruktor (dependensi) | Argumen runtime dari navigasi? | Yang terjadi bila migrasi ke Hilt |
|---|---|---|---|
| `HomeViewModel` | `MusicRepository` | Tidak | `@HiltViewModel` + `@Inject` — kasus ideal, factory inline hilang |
| `SearchViewModel` | `MusicRepository` (+ dispatcher) | Tidak | Sama seperti Home |
| `MoodsViewModel` | `MusicRepository` (+ dispatcher) | Tidak | Sama, **tapi** tidak ter-wiring ke NavGraph mana pun (hanya ada file Screen + tesnya) — Hilt tidak memperbaiki keterputusan ini |
| `LibraryViewModel` | `LibraryRepository` | Tidak | `@HiltViewModel`; `LibraryViewModelFactory` (1 param) hilang; tapi `LibraryRepository` di NavGraph saat ini dibuat inline dari `MusicDatabase.getInstance(context)` — harus pindah ke modul Hilt |
| `ArtistViewModel` | `MusicRepository`, `artistId` | **Ya — `artistId`** | Butuh `@AssistedInject` + `@AssistedFactory` (atau `SavedStateHandle`) |
| `AlbumViewModel` | `MusicRepository`, `albumId` | **Ya — `albumId`** | Sama |
| `PlaylistViewModel` | `MusicRepository`, `playlistId` | **Ya — `playlistId`** | Sama |
| `LyricsViewModel` | `songId`, `artist`, `title`, `MusicRepository` | **Ya — 3 argumen** | `LyricsViewModelFactory` (4 param) menjadi assisted factory; tidak hilang |
| `PlayerViewModel` | `songId`, `MusicRepository`, `PlayerRepository`, `coverUrl`, dispatcher, `autoplay`, `initialQueue`, `initialQueueIndex`, `playbackEnded: Flow<String>?` | **Ya — 6 dari 9 parameter** | `PlayerViewModelFactory` (8 param) menjadi assisted factory; paling kompleks; `playbackEnded` (Flow dari MainActivity) dan `initialQueue` (dari `PendingQueueState`) tidak bisa disediakan modul Hilt biasa |

**Kesimpulan §3.2 — ini temuan terpenting laporan ini:** hanya **4 dari 9** ViewModel (Home, Search, Moods,
Library) yang murni bisa di-inject. **5 dari 9** butuh assisted injection. Tiga factory bernama yang dikutip
FINAL-REVIEW sebagai "bukti tidak pakai Hilt" **tidak akan hilang** — mereka berubah wujud. Klaim "Hilt menghapus
factory manual" hanya benar untuk 1 dari 3 factory bernama (Library) dan 5 inline factory sederhana di NavGraph.

### 3.3 Yang TIDAK bisa Hilt selesaikan langsung

- **`PlaybackService` (MediaSessionService).** Hilt mendukung `@AndroidEntryPoint` pada Service, tetapi mesin
  playback tunggal saat ini adalah singleton static (`getEngine`) yang dipakai bersama oleh Service dan UI
  (MainActivity → PlayerViewModel) agar status putar/jeda tidak divergen (WIRING §4.1). Memindahkan ini ke
  `@Singleton` Hilt berarti mengubah titik temu Service↔UI yang sudah diperbaiki lewat Fix Pass 2/3 — risiko
  regresi pada invariansi "satu mesin" tanpa manfaat fungsional.
- **`DownloadWorker` (WorkManager).** Worker tidak bisa dibuat Hilt begitu saja: butuh `androidx.hilt:hilt-work`
  + `@HiltWorker` + `@AssistedInject` + `HiltWorkerFactory` yang dipasang lewat `Configuration.Provider`
  (yang saat ini sudah dipakai `MusicTodayApp` untuk `DownloadWorker.Factory`). Satu factory manual diganti
  satu factory Hilt — pertukaran setara, bukan penghapusan.
- **`MusicToday` (UniFFI, native).** Instance bersama dibangun dengan `newWithCache(cacheDir)` + fallback
  `MusicToday()` bila gagal (F1). Modul Hilt `@Provides` bisa membungkus ini, tetapi logika try/catch dan
  seam tes `coreFactory` tetap harus ditulis manual — Hilt tidak menyederhanakan bagian ini.
- **`MoodsViewModel` tidak ter-wiring.** Masalah ini (ViewModel + Screen ada, rute tidak ada) adalah kelalaian
  wiring, bukan kekurangan DI — Hilt tidak mendeteksinya.

### 3.4 Tes yang ada: 353 @Test, 0 dieksekusi, 153 konstruksi ViewModel langsung

- **353 `@Test` di 23 file** (`app/src/test`), **0 dieksekusi** — Gradle diblokir, jadi tidak ada baseline hijau.
- **153 pemanggilan konstruktor `*ViewModel(...)` langsung di tes** (mis. `PlayerViewModelTest.newViewModel`
  membangun `PlayerViewModel(...)` dengan fake repository + `UnconfinedTestDispatcher`). Ini kabar baik untuk
  migrasi: `@HiltViewModel` + `@Inject constructor` **tidak merusak** pemanggilan konstruktor langsung —
  tes unit ViewModel tidak butuh Hilt sama sekali dan tidak perlu diubah, selama tanda tangan konstruktor
  tidak berubah. (Perubahan tanda tangan — mis. menambah `SavedStateHandle` — baru akan memaksa edit tes.)
- **2 file tes yang PASTI terdampak migrasi:**
  - `SharedCoreWiringTest.kt` — menguji invariansi F1/F4/F5 lewat seam manual (`MusicTodayApp.coreFactory`,
    `PlaybackService.audioSourceFactory`) dan memakai `@Config(application = Application::class)` di Robolectric
    **khusus untuk menghindari** `MusicTodayApp.onCreate` (yang memanggil kode native). Di bawah
    `@HiltAndroidApp`, setup aplikasi tes berubah total (`HiltTestApplication` / `@HiltAndroidTest` /
    `@CustomTestApplication`) dan file ini harus ditulis ulang — padahal file inilah yang menjaga invariansi
    terpenting (satu instance `MusicToday` bersama).
  - `DownloadWorkerTest.kt:117-118` — memakai `DownloadWorker.Factory(db, provider, client)` secara langsung;
    harus pindah ke `HiltWorkerFactory` / `TestListenableWorkerBuilder` dengan konfigurasi Hilt.
- File tes lain (ViewModel, repository, Room, LRC, Routes) tidak menyentuh DI dan secara teori tidak terdampak
  — tetapi "secara teori" di sini belum pernah dibuktikan dengan satu eksekusi pun.

---

## 4. Manfaat nyata Hilt untuk proyek INI

Dinilai terhadap kode yang ada, bukan terhadap Hilt secara umum. Skala: ● nyata, ◐ sebagian/kecil, ○ tidak ada.

| Manfaat | Penilaian | Bukti / alasan di proyek ini |
|---|---|---|
| Menghapus factory ViewModel manual | ◐ Kecil | Hanya Library + 5 inline factory sederhana yang benar-benar hilang. 2 factory bernama tersisa sebagai assisted factory (lihat §3.2). Penghematan bersih ≈ 60–80 baris boilerplate dari total ~6.659 baris main (di luar binding UniFFI). |
| Validasi graf di compile-time (binding hilang = error compile, bukan NPE runtime) | ● Nyata | DI manual saat ini memakai `lateinit var` (`sharedCore`, `musicRepository`, `audioSource`) dan `var` nullable (`audioSourceFactory`, `coreFactory`) — gagalnya berupa crash runtime / perilaku diam-diam. Hilt mengubah kelas kegagalan ini menjadi error compile. |
| Scope `@Singleton` sebagai pengganti singleton tulisan tangan | ● Nyata, tapi berisiko | Menggantikan `MusicDatabase.getInstance`, `PlaybackService.engine`, dan `lateinit` di `MusicTodayApp` dengan satu mekanisme scope. Nilai nyatanya terbukti dari sejarah: bug F4 (4 instance `MusicToday`) adalah **kegagalan DI manual** — scope yang ditegakkan framework akan mencegah kelas bug ini terulang. Risikonya: memindahkan singleton mesin playback adalah perubahan perilaku runtime. |
| Standarisasi pola bagi pengembang/agen berikutnya | ● Nyata untuk tim 25–50 agen | Saat ini tiap agen menemukan pola wiring sendiri (buktinya: 3 gaya factory berbeda — named class, `viewModelFactory{}`, static companion). Hilt memberi satu pola baku; agen baru tidak perlu menebak. Nilai ini naik seiring jumlah kontributor — relevan karena tim ini 50 agen. |
| `@AndroidEntryPoint` untuk Activity/Service | ◐ Kecil | MainActivity saat ini hanya mengambil 2 dependensi dari Application; keuntungannya marginal. PlaybackService justru lebih rumit di bawah Hilt (lihat §3.3). |
| Kemudahan testing dengan `@HiltAndroidTest` / uninstall module | ○ Tidak ada (saat ini) | 153 konstruksi ViewModel di tes sudah memakai fake langsung tanpa DI. Hilt tidak mempermudah satu pun tes yang ada; justru `SharedCoreWiringTest` menjadi lebih sulit (lihat §3.4). Manfaat ini baru muncul bila tes instrumentasi / tes UI bertambah. |
| Menghilangkan risiko wiring salah di fix pass berikutnya | ◐ Sebagian | FINAL-REVIEW N7 mengutip ini sebagai dampak. Benar, tetapi sebagian: Hilt mencegah *missing binding*, bukan *wrong binding* (mis. repository yang salah tetap bisa ter-inject bila tipenya sama) dan bukan kesalahan argumen runtime (antrean F3, `playbackEnded`). |
| Performa runtime / cold start | ○ Tidak ada (kemungkinan negatif kecil) | Hilt adalah codegen compile-time (tanpa refleksi runtime), jadi overhead runtime-nya praktis nol; literatur komunitas melaporkan Hilt justru sedikit memperlambat cold start dibanding DI manual/Dagger murni (orde ~100 ms pada first frame di satu eksperimen Now in Android — bukan pengukuran proyek ini). Target cold start < 2 detik tidak terbantu Hilt. |

**Manfaat bersih yang jujur:** Hilt di proyek ini membeli (a) validasi compile-time, (b) satu pola baku untuk tim
besar, dan (c) pencegahan terulangnya bug kelas F4. Ia **tidak** membeli penghapusan factory secara massal,
kemudahan testing, atau performa.

---

## 5. Biaya nyata Hilt untuk proyek INI

### 5.1 Ukuran APK — biaya yang paling sensitif di proyek ini

Konteks anggaran (dari `docs/PERF-BUDGET.md`, semua terverifikasi di HEAD):

| Fakta anggaran | Nilai |
|---|---|
| Target APK | ≤ 5 MB (5.242.880 B); APK asli 4,0 MB |
| `.so` arm64 setelah strip | 3.772.112 B (3,60 MiB) |
| **Sisa untuk dex + res + manifest + overhead** | **1.470.768 B (1,40 MiB)** — hanya pada skenario arm64 saja + strip |
| Ukuran dex saat ini | **BELUM TERVERIFIKASI** (tidak ada APK; Gradle diblokir) |
| R8 / minify | **NONAKTIF** (`isMinifyEnabled = false`, `proguard-rules.pro` placeholder 1 baris) |
| ABI split | Tidak ada (APK universal 2 ABI = 9,72 MB `.so` mentah — sudah gagal sendiri) |

**Tambahan dex Hilt: TIDAK ADA ANGKA TERUKUR di repo ini.** Yang bisa dikatakan dengan jujur:

- Dependensi baru yang masuk: `com.google.dagger:hilt-android` + `hilt-android-compiler` (KSP) + plugin
  `com.google.dagger.hilt.android` + `androidx.hilt:hilt-work` + `androidx.hilt:hilt-navigation-compose`
  (bila `hiltViewModel()` dipakai di NavGraph). Semuanya menambah method/kelas ke dex, plus kode generate
  per binding dan per `@AndroidEntryPoint`.
- **Perkiraan kasar (BUKAN pengukuran, wajib verifikasi A/B):** literatur dan pengalaman komunitas menempatkan
  tambahan dex Dagger/Hilt pada aplikasi kecil di orde **ratusan KB pra-R8** (runtime + kode generate), yang
  menyusut jauh setelah R8 aktif karena sebagian besar kode generate yang tak terpakai ikut terbuang.
  Rentang ini sengaja ditulis kasar — laporan ini tidak menemukan sumber primer tepercaya dengan angka
  tunggal yang bisa dikutip, dan angka dari aplikasi lain tidak dapat dipindahkan ke proyek ini.
- **Yang membuat perkiraan ini berbahaya di proyek ini:** R8 sedang **nonaktif**, jadi tambahan apa pun masuk
  tanpa penyusutan. Sisa anggaran hanya 1,40 MiB dan dex yang *sudah ada* (Compose + Media3 + Room +
  WorkManager + OkHttp + JNA + Coil) belum terukur — tidak ada yang tahu apakah dex saat ini 0,9 MiB
  (Hilt muat) atau 1,5 MiB (APK sudah gagal sebelum Hilt). **Menambah dependensi sebelum dex pertama terukur
  berarti berjudi dengan anggaran yang sudah hampir habis.**
- Syarat ukur yang benar (setelah Gradle lolos): build APK A/B — `main` vs `main + Hilt` — dengan konfigurasi
  yang sama (strip `.so`, arm64 saja, R8 on/off dicatat terpisah), bandingkan `classes.dex` lewat APK Analyzer.
  Tanpa A/B ini, klaim ukuran apa pun adalah spekulasi.

### 5.2 Waktu build

- KSP **sudah ada** (Room compiler via KSP, plugin KSP 2.1.0-1.0.29) — Hilt tidak menambah infrastruktur plugin
  baru, hanya satu annotation processor tambahan di pipeline yang sama. Ini kabar baik: biaya setup ≈ 0.
- Biaya berjalan: prosesor Hilt menambah waktu kompilasi tiap clean build (codegen Dagger atas seluruh graf)
  dan dapat memperlambat incremental build bila modul Hilt berubah. Besarnya **tidak terukur** di sini
  (Gradle diblokir; tidak ada baseline waktu build sama sekali). Pada graf sekecil ini (9 ViewModel,
  ~10 binding) dampaknya diperkirakan kecil — tetapi "diperkirakan" adalah kata kuncinya.
- Biaya satu kali yang pasti: penyesuaian versi — Hilt harus cocok dengan Kotlin 2.1.0 + AGP 8.7.3 + KSP
  2.1.0-1.0.29 (Hilt ≥ 2.52 mendukung KSP/Kotlin 2.1; verifikasi di build pertama). Bila versi Hilt yang
  tersedia memaksa naik Kotlin/AGP, biaya migrasi membesar di luar DI.

### 5.3 Kompleksitas dan risiko migrasi di tengah jalan

| Risiko | Tingkat | Keterangan |
|---|---|---|
| Tidak ada baseline hijau | **Tinggi** | 353 tes belum pernah lolos 1 kali pun. Migrasi tanpa baseline = tidak bisa membedakan regresi migrasi vs bug lama. Ini risiko terbesar, dan berdiri sendiri sebagai alasan menunda. |
| Menyentuh invariansi F1/F4/F5 | Tinggi | Satu instance `MusicToday` bersama + banner fallback adalah perbaikan Fix Pass 2 yang paling halus. Memindahkan konstruksinya ke modul `@Provides` sambil mempertahankan seam tes `coreFactory` adalah titik rawan; `SharedCoreWiringTest` harus ditulis ulang bersamaan. |
| Assisted injection untuk 5 ViewModel | Sedang | Pola `@AssistedInject` + `@AssistedFactory` + `hiltViewModel()` dengan argumen nav adalah pola yang paling sering salah ditulis (lupa `@Assisted`, factory tidak terdaftar, `SavedStateHandle` vs argumen). 5 dari 9 ViewModel melewati jalur ini. |
| WorkManager + Service | Sedang | `HiltWorkerFactory` + `@AndroidEntryPoint` pada `MediaSessionService` + singleton mesin `getEngine` — tiga integrasi framework sekaligus; masing-masing punya syarat manifest/kode yang mudah terlewat. |
| KSP + Hilt + Room dalam satu build | Rendah–Sedang | KSP sudah dipakai Room; menambah Hilt berarti dua processor berbagi pipeline. Umumnya berjalan, tetapi konflik versi KSP/Hilt adalah sumber error build yang terkenal. |
| Scope creep | Sedang | Migrasi DI mudah merembet: "sekalian rapikan NavGraph", "sekalian perbaiki Moods yang tak ter-wiring", "sekalian aktifkan R8". Tiap rembetan menambah permukaan regresi tanpa baseline. |
| Usaha (estimasi) | — | **Perkiraan:** ~12–15 file disentuh (9 ViewModel, `MusicTodayApp`, `MainActivity`, `NavGraph`, `PlaybackService`, `DownloadWorker`, `MusicDatabase`, 2 build file, 2 file tes) + 2–4 file modul Hilt baru. Estimasi kasar **1–3 hari kerja satu engineer fokus** termasuk penulisan ulang 2 file tes — **belum termasuk** waktu debug yang tidak dapat diprediksi karena Gradle saat ini tidak bisa menjalankan apa pun. Angka ini estimasi, bukan komitmen. |

### 5.4 Dampak pada 353 tes

| Kelompok tes | Dampak migrasi |
|---|---|
| Tes unit ViewModel (~150 konstruksi langsung) | **Tidak terdampak** selama tanda tangan konstruktor tidak berubah. Bila migrasi menambah `SavedStateHandle` ke konstruktor, puluhan situs konstruksi harus diubah. |
| `SharedCoreWiringTest` (F1/F4/F5) | **Ditulis ulang** — seam manual hilang, setup Robolectric berubah. Risiko: invariansi satu-instance-core lolos tanpa pengujian selama jendela migrasi. |
| `DownloadWorkerTest` | **Diubah** — `DownloadWorker.Factory` diganti `HiltWorkerFactory`. |
| Tes Room / repository / LRC / Routes / PlayerRepository | **Tidak terdampak** (tidak menyentuh DI). |
| Tes yang belum dieksekusi | Semua dampak di atas **tidak dapat diverifikasi** sampai Gradle lolos — migrasi menambah kode yang belum teruji di atas 353 tes yang belum teruji. |

---

## 6. Skenario "tetap DI manual" — apa yang hilang, apa yang tetap jalan

**Yang tetap jalan (fakta, bukan janji):** seluruh aplikasi hari ini sudah berjalan dengan DI manual — Rust core
terverifikasi 115/0/18, 353 tes Kotlin ditulis di atas konstruktor langsung, dan tidak ada satu pun bug fungsional
yang dilacak ke "tidak ada Hilt". DI manual bukan penyebab bug yang sedang terbuka (N1/N3, F2, keystore, Gradle).

**Yang hilang / tetap menjadi utang:**

1. **Validasi compile-time graf.** Binding yang hilang atau salah tetap ditemukan saat runtime (atau lewat
   review). Mitigasi tanpa Hilt: `SharedCoreWiringTest` sudah mengunci invariansi terpenting (F1/F4/F5);
   tambah 1–2 tes wiring serupa untuk `DownloadWorker.Factory` + `PlaybackService.getEngine` bila belum ada.
2. **Satu pola baku.** Tiap agen baru masih harus membaca 5 lokasi wiring. Mitigasi tanpa Hilt: dokumentasikan
   composition root (lihat §8, Opsi 2) — biaya 1 file, manfaat sebagian besar dari standardisasi.
3. **Pencegahan kelas bug F4.** Singleton tulisan tangan (`getInstance`, `getEngine`, `lateinit`) tetap bisa
   diduplikasi oleh agen berikutnya. Mitigasi: tes wiring + komentar "SINGLETON — jangan konstruksi kedua"
   di tiap titik (sebagian sudah ada di `MusicTodayApp`).
4. **Kepatuhan harfiah pada PLAN.** Tanpa ruling, proyek menyimpang dari Tech Stack PLAN. Ini utang
   **dokumentasi/keputusan**, bukan utang teknis — dan penyelesaiannya adalah satu baris ruling di LEDGER,
   bukan migrasi kode.

**Yang TIDAK hilang dengan tetap manual:** tidak ada fitur, performa, atau tes yang hilang. Tidak ada batas
arsitektur yang membuat pengembangan lanjutan mustahil — graf dependensi proyek ini kecil (9 ViewModel,
~6 dependensi bersama) dan masih muat di kepala satu composition root.

---

## 7. Tabel perbandingan 3 opsi

| Dimensi | (1) Migrasi penuh ke Hilt | (2) Tetap DI manual + rapikan | (3) Tunda keputusan sampai setelah v1.0.0 |
|---|---|---|---|
| **Isi** | `@HiltAndroidApp`, modul `@Provides`/`@Binds`, `@HiltViewModel` ×9 (5 assisted), `@AndroidEntryPoint` (Activity+Service), `HiltWorkerFactory`, hapus 3 factory + 5 inline factory + 2 singleton manual | DI manual dipertahankan; dokumentasi composition root; samakan gaya factory; tambah tes wiring; ruling pengecualian N7 ditulis di LEDGER | Opsi 2 sekarang; keputusan migrasi diambil ulang setelah tonggak ukur (lihat §8) |
| **Manfaat didapat** | Validasi compile-time; 1 pola baku; pencegahan kelas bug F4; patuh PLAN | Wiring terdokumentasi; risiko regresi ~0; F4 tetap terkunci tes; keputusan tercatat | Semua manfaat Opsi 2 sekarang + keputusan migrasi diambil dengan data (dex, waktu build, baseline tes hijau) |
| **Biaya APK (dex)** | Tambahan belum terukur; berisiko terhadap sisa 1,40 MiB; R8 masih nonaktif | **Rp0 / 0 byte** | 0 byte sekarang; biaya Hilt (bila akhirnya dipilih) diukur dulu lewat A/B |
| **Biaya build** | +1 annotation processor; clean build lebih lama (tak terukur) | 0 | 0 sekarang |
| **File disentuh** | ~12–15 + 2–4 baru | 1–3 (dokumen + mungkin 1 tes wiring) | 1–3 sekarang; 12–15 nanti bila diputuskan |
| **Risiko regresi** | **Tinggi** — tanpa baseline hijau; menyentuh F1/F4/F5, mesin playback, WorkManager | **Rendah** — tanpa perubahan perilaku | **Rendah sekarang**; risiko migrasi nanti ditanggung setelah baseline ada |
| **Dampak 353 tes** | 2 file ditulis/diubah ulang; sisanya aman bila ctor tak berubah; semua tak terverifikasi | 0 (atau +1 tes wiring baru) | 0 sekarang |
| **Kepatuhan PLAN** | Patuh penuh | Menyimpang, tapi **dengan ruling tercatat** (sah secara proses bila Malik merestui) | Menyimpang sementara, dengan **tenggat keputusan** tercatat |
| **Kapan selesai** | Tidak dapat selesai terverifikasi sebelum Gradle lolos | Selesai dalam 1 sesi kerja | Keputusan ulang pada tonggak ukur |
| **Cocok bila…** | Malik memerintahkan Hilt tanpa syarat, atau tim membesar dan pola manual runtuh | Anggaran APK ketat + Gradle masih blokir + tim kecil (kondisi hari ini) | **Kondisi hari ini** — dan bila data nanti membenarkan migrasi |

---

## 8. Rekomendasi dan kondisi yang mengubahnya

### Rekomendasi: Opsi 3 (tunda) + Opsi 2 (rapikan sekarang)

1. **Tulis ruling sementara N7 di LEDGER** (butuh Malik): "DI manual dipertahankan sampai v1.0.0; keputusan
   migrasi Hilt ditinjau ulang setelah build Gradle pertama lolos hijau dan APK pertama terukur. Bukan
   penolakan Hilt — penundaan berdasar data."
2. **Kerjakan Opsi 2 sekarang (tanpa Gradle, tanpa risiko):**
   - Satu dokumen composition root (atau KDoc di `MusicTodayApp`): daftar 5 lokasi wiring + invariansi
     (satu `MusicToday`, satu mesin playback, satu `MusicDatabase`) + larangan konstruksi kedua.
   - Samakan gaya factory: 5 inline `viewModelFactory{}` di NavGraph sudah konsisten; pertahankan pola itu
     dan jangan tambah gaya ke-4.
   - Pastikan `MoodsViewModel`/`MoodsScreen` yang tak ter-wiring dicatat sebagai utang terpisah (bukan N7).
   - Jangan tambah singleton manual baru; tiap dependensi bersama baru lewat `MusicTodayApp`.
3. **Tentukan tonggak ukur untuk keputusan ulang** — migrasi dipertimbangkan kembali bila **salah satu**
   kondisi ini terpenuhi (bukan semuanya):
   - Build Gradle pertama **lolos hijau** (353 tes punya baseline) **dan** APK A/B menunjukkan dex Hilt
     muat dalam sisa anggaran setelah strip + arm64 saja (+ R8 bila diaktifkan);
   - **atau** bug wiring manual kelas F4 **terulang** (instance ganda / scope bocor) — bukti empiris bahwa
     DI manual gagal di tangan tim ini;
   - **atau** graf membesar nyata: ViewModel > ~15, atau modul fitur baru (mis. modul terpisah) ditambahkan —
     titik di mana satu composition root manual tidak lagi muat di kepala;
   - **atau** Malik memerintahkan Hilt secara eksplisit sebagai ruling N7 (perintah mengalahkan analisis ini).

### Kondisi yang akan mengubah rekomendasi ini

| Kondisi baru | Rekomendasi berubah menjadi |
|---|---|
| Malik meruling "Hilt wajib, tanpa syarat" | Opsi 1 — migrasi penuh, segera setelah Gradle lolos (bukan sebelum) |
| Dex terukur ternyata longgar (sisa > ~500 KB setelah dex saat ini + Hilt) dan 353 tes hijau | Opsi 1 menjadi aman dan layak dipertimbangkan serius |
| APK ternyata sudah gagal ≤ 5 MB **tanpa** Hilt (dex saja melebihi sisa) | Opsi 2 permanen + pengecualian anggaran dicatat (Hilt tidak relevan — masalahnya dex, bukan DI) |
| Bug wiring manual terulang (kelas F4) | Opsi 1 — bukti bahwa penegakan framework dibutuhkan |
| Tim/agen yang menyentuh wiring melewati ambang (pola manual tidak lagi ditaati) | Opsi 1 — standardisasi menjadi kebutuhan, bukan kemewahan |
| R8 diaktifkan dan A/B membuktikan Hilt ≈ 0 byte bersih | Opsi 1 menjadi murah; hambatan ukuran hilang |
| Sebaliknya: tidak satu pun kondisi di atas terjadi sampai v1.0.0 | Opsi 2 menjadi keputusan permanen de facto; N7 ditutup dengan ruling "DI manual adalah arsitektur yang dipilih" |

### Yang laporan ini TIDAK merekomendasikan

- **Migrasi sebelum Gradle lolos.** Ini bukan kehati-hatian berlebih: tanpa compile dan tanpa tes, migrasi
  adalah perubahan buta pada 12–15 file yang menjaga invariansi paling halus di aplikasi (satu core, satu
  mesin playback, fallback banner).
- **Membiarkan N7 tanpa ruling.** Status quo tanpa keputusan tercatat adalah hasil terburuk: menyimpang dari
  PLAN *dan* tanpa jejak keputusan. Satu baris LEDGER menutup lubang proses ini dengan biaya nol.

---

## 9. Jejak verifikasi (agar dapat diaudit)

Perintah dan hasil yang mendasari laporan ini, semua di HEAD `4126baf`:

- `grep -ri hilt app/` → 0 kecocokan kode (hanya 3 komentar "tanpa Hilt" di `PlayerViewModel.kt:749`,
  `LyricsViewModel.kt:189`, `LibraryViewModel.kt:129`); `grep -i hilt app/build.gradle.kts` → 0.
- `grep -rn "class .*ViewModel" app/src/main` → 9 kelas (Home, Search, Library, Artist, Album, Playlist,
  Moods, Player, Lyrics). `MoodsViewModel` tidak dirujuk NavGraph/MainActivity mana pun.
- `NavGraph.kt` → 8 destinasi; 3 factory bernama + 5 `viewModelFactory { initializer { … } }` inline.
- `grep -rho "@Test" app/src/test` → **353** dalam **23 file**; `grep -rho "ViewModel(" app/src/test` → **153**
  konstruksi langsung; 0 tes dieksekusi (Gradle diblokir — sesuai instruksi tugas, Gradle tidak dijalankan).
- `docs/PERF-BUDGET.md` §2–§3 → `.so` arm64 strip 3.772.112 B; sisa dex+lainnya 1.470.768 B; R8 nonaktif;
  dex belum terverifikasi.
- `app/build.gradle.kts` → KSP sudah dipakai (`room-compiler` via `ksp`, plugin KSP 2.1.0-1.0.29);
  Kotlin 2.1.0, AGP 8.7.3, minSdk 24, targetSdk 35.
- `SharedCoreWiringTest.kt` → seam `coreFactory` + `@Config(application = Application::class)` (menghindari
  `onCreate` native); `DownloadWorkerTest.kt:117-118` → `DownloadWorker.Factory(...)` langsung.
- `FINAL-REVIEW.md:280-290` (N7), `FINAL-REVIEW-2.md:117,195`, `LEDGER.md:218,252,333,466,501,507` → N7
  terbuka, "butuh ruling Malik", dilewati Fix Pass 4.

**Angka yang TIDAK ada di laporan ini karena tidak dapat diukur:** tambahan dex Hilt (butuh build A/B),
tambahan waktu build (butuh baseline Gradle), dan dampak cold start (butuh perangkat/emulator). Setiap klaim
soal ketiganya di atas ditandai sebagai perkiraan atau literatur, bukan pengukuran proyek ini.
