# Audit Kotlin — Navigation & Wiring (Worker A8)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
  ("Ledger: diagnosis daemon Gradle 01:09 WIB")
- **Tanggal audit:** 2026-12-21 (WIB)
- **Auditor:** worker A8 — Audit statis Kotlin, Navigation/wiring
- **Ruang lingkup:** `MainActivity.kt`, `ui/navigation/NavGraph.kt`,
  `MusicTodayApp.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`
  (hanya baca), plus file yang dirujuk langsung oleh keempatnya
  (layar, ViewModel/factory, `PlaybackService`, `MusicRepository`,
  binding UniFFI, resource manifest).
- **Metode:** baca-saja (`read` + `grep`). **Tidak menjalankan apa pun:**
  tidak ada Gradle/gradlew, tidak ada kotlinc, tidak ada perubahan kode,
  tidak ada commit. Gradle berstatus BLOKIR TOTAL, jadi tidak satu pun
  temuan di bawah ini terbukti lewat build — klasifikasi (a)/(b)/(c)
  mengikuti kekuatan bukti statis + dokumentasi resmi yang dikutip.
- **Konteks yang diterima:** Rust core terverifikasi
  (`cargo test` 115 lolos / 0 gagal / 18 ignored, clippy 0 warning).
  Kotlin: **353 `@Test` dihitung di `app/src/test/` (grep), 0 dieksekusi.**
  Laporan ini TIDAK mengklaim satu pun tes Kotlin lolos.

## Ringkasan eksekutif

| Klasifikasi | Jumlah | Isi |
|---|---|---|
| (a) Pasti error kompilasi | **1** | A1 — pemanggilan extension function dengan nama fully-qualified di `PlayerViewModel.kt:68` |
| (b) Kemungkinan error | **3** | B1 — versi Compose Compiler vs Kotlin 2.1.0; B2 — `androidx.core:core-ktx` tidak dideklarasi; B3 — rute lirik dengan `songId` kosong (runtime, bukan kompilasi) |
| (c) Hanya catatan | **11** | C1–C11 — layar yatim, callback mati, duplikasi helper, komentar usang, dep tak terpakai, dll. |

**Putusan: navigasi & wiring BELUM SIAP kompilasi.** Minimal satu error
kompilasi yang hampir pasti (A1) ditambah satu kemungkinan besar error
build (B1) harus dibereskan dulu sebelum gate Gradle bisa diharapkan lolos.
Di luar A1/B1/B2, seluruh wiring yang diperiksa — semua rute, semua
argumen navigasi, semua konstruktor ViewModel/factory, semua simbol
`MusicTodayApp`/`PlaybackService`, semua referensi manifest — **cocok**
(rincian di §5).

Perbaikan paling murah dan paling berdampak: A1 (satu baris: tambah import,
hapus qualifier) + B1 (terapkan plugin Compose Compiler Kotlin 2.1.0,
hapus blok `composeOptions`) + B2 (tambah `core-ktx`). Ketiganya tidak
menyentuh logika apa pun.

---

## 1. Peta rute — semua rute yang dirujuk ada, semua rute yang ada dirujuk

Didefinisikan di `app/src/main/java/com/musictoday/ui/navigation/NavGraph.kt:77-84`
(`object Routes`), didaftarkan sebagai destinasi di baris 208–353:

| Rute (konstanta) | Pola | Destinasi `composable` | Dirujuk dari |
|---|---|---|---|
| `HOME` | `home` | NavGraph.kt:208 | MainActivity.kt:260,262 (BottomNavBar); NavGraph.kt:201 (`startDestination`) |
| `SEARCH` | `search` | NavGraph.kt:219 | MainActivity.kt:273,275 |
| `LIBRARY` | `library` | NavGraph.kt:230 | MainActivity.kt:286,288 |
| `ARTIST` | `artist/{id}` | NavGraph.kt:243 | `Routes.artist()` NavGraph.kt:87; `routeForItem()` NavGraph.kt:101 |
| `ALBUM` | `album/{id}` | NavGraph.kt:256 | `Routes.album()` NavGraph.kt:88; `routeForItem()` NavGraph.kt:102 |
| `PLAYLIST` | `playlist/{id}` | NavGraph.kt:269 | `Routes.playlist()` NavGraph.kt:89; `routeForItem()` NavGraph.kt:103 |
| `PLAYER` | `player/{songId}?coverUrl={coverUrl}` | NavGraph.kt:282–283 | `Routes.player()` NavGraph.kt:91; MainActivity.kt:228 (MiniPlayer); NavGraph.kt:198 (`onPlaySong`) |
| `LYRICS` | `lyrics/{songId}?artist={artist}&title={title}` | NavGraph.kt:333–334 | `Routes.lyrics()` NavGraph.kt:95; NavGraph.kt:328 (`onShowLyrics`) |

**Tidak ada rute yang dirujuk tapi tidak didefinisikan, dan tidak ada
destinasi yang tidak pernah dirujuk** — kecuali temuan C1 (layar Moods
tidak punya rute sama sekali). `grep Routes\.` di luar NavGraph.kt hanya
menghasilkan MainActivity.kt (baris 37–38 import, 228, 237, 260–288) —
tidak ada pemanggil liar di layar lain. Tidak ada deep link di
`AndroidManifest.xml` (hanya intent-filter MAIN/LAUNCHER), jadi tidak ada
rute deep-link yang perlu dicocokkan.

### Kecocokan argumen navigasi (diperiksa satu per satu)

- `PLAYER` — pola `player/{songId}?coverUrl={coverUrl}` (NavGraph.kt:83);
  `navArgument("songId")` StringType + `navArgument("coverUrl")` nullable,
  `defaultValue = null` (NavGraph.kt:285–292). Builder `Routes.player()`
  (NavGraph.kt:91–93) meng-encode `coverUrl` dengan `Uri.encode` dan
  **menghilangkan** query bila null — cocok dengan argumen opsional.
  Pembacaan di destinasi: `getString("songId").orEmpty()`,
  `getString("coverUrl")` (NavGraph.kt:294–295) — cocok.
- `LYRICS` — pola `lyrics/{songId}?artist={artist}&title={title}`
  (NavGraph.kt:84); ketiga `navArgument` StringType, `artist`/`title`
  `defaultValue = ""` (NavGraph.kt:336–341). Builder `Routes.lyrics()`
  (NavGraph.kt:95–97) selalu mengisi keduanya ter-encode — cocok.
  Pembacaan: `getString(...).orEmpty()` (NavGraph.kt:344–348) — cocok.
- `ARTIST`/`ALBUM`/`PLAYLIST` — pola `{id}` tanpa `navArgument` eksplisit
  (NavGraph.kt:243, 256, 269); tipe default StringType berlaku, pembacaan
  `getString("id").orEmpty()` (NavGraph.kt:244, 257, 270) — cocok.
  Builder `artist()/album()/playlist()` (NavGraph.kt:87–89) —
  lihat catatan C6 soal encoding.
- `routeForItem()` (NavGraph.kt:100–105) dan `navigateToItem()`
  (NavGraph.kt:113–123): pemetaan `itemType` artist/album/playlist →
  rute detail, sisanya (termasuk tipe tak dikenal) → player — konsisten
  dengan `isSongItem()` di
  `app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:59-61`.
  `RoutesTest.kt` (8 tes rute) memakai konstruktor `MusicItem` yang
  cocok dengan data class hasil generate
  (`musictoday_core.kt:2521-2543`: `itemType, id, title, subtitle,
  artists, album, duration, durationSeconds, plays, year, index,
  thumbnails, url, explicit`) dan `Thumbnail(url, width: UInt?,
  height: UInt?)` (`musictoday_core.kt:2908-2915`) — cocok.

---

## 2. (a) Pasti error kompilasi

### A1 — Extension function dipanggil dengan nama fully-qualified

- **File:** `app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:68`
- **Bukti grep:**
  - Definisi: `app/src/main/java/com/musictoday/data/MusicRepository.kt:178`
    `fun MusicItem.smallThumbnail(): Thumbnail? = ...`
  - Pemakaian bermasalah (satu-satunya pola ini di seluruh `main`):
    `PlayerViewModel.kt:68`
    `coverUrl = com.musictoday.data.smallThumbnail()?.url,`
    di dalam `fun MusicItem.toQueueTrack(): QueueTrack = QueueTrack(`
    (`PlayerViewModel.kt:63-70`), yang receiver implisitnya adalah
    `MusicItem` (`this`).
  - File ini **tidak meng-import** `smallThumbnail` — import di
    `PlayerViewModel.kt:6` hanya `com.musictoday.data.MusicRepository`.
  - Bandingkan pemakaian yang benar di file lain, semuanya memakai
    short name + import: `NavGraph.kt:26` import +
    `NavGraph.kt:104,172` `item.smallThumbnail()`; `HomeScreen.kt:32` +
    `HomeScreen.kt:214`; `SearchScreen.kt:33` + `SearchScreen.kt:200`;
    `ArtistScreen.kt:32` + `ArtistScreen.kt:71`.
- **Alasan ini error:** extension function di Kotlin **wajib** dipanggil
  dengan short name (setelah di-import); sintaks tidak mengizinkan
  pemanggilan lewat fully-qualified name tanpa receiver eksplisit.
  *Kotlin in Action* §3.3.1: "For regular classes or functions, you
  have another choice in this situation: you can use a fully qualified
  name to refer to the class or function. **For extension functions,
  the syntax requires you to use the short name**, so the `as` keyword
  in an import statement is the only way to resolve the conflict."
  Dokumentasi resmi Kotlin juga menegaskan extension "are always called
  on a receiver… prefix it with the receiver followed by `.`" —
  `com.musictoday.data.smallThumbnail()` tidak punya receiver sebelum
  titik terakhir. Yang diharapkan kompiler adalah `Unresolved reference`
  pada pemanggilan ini.
- **Dampak:** blokir kompilasi `:app` (source set `main`), dan ikut
  memblokir semua tes yang menyentuh `toQueueTrack()` /
  `songQueueTracks()` (`PlayerViewModel.kt:76-77`), mis.
  `app/src/test/java/com/musictoday/ui/player/QueueTracksTest.kt`.
- **Perbaikan (satu baris + satu import, tanpa ubah logika):**
  tambah `import com.musictoday.data.smallThumbnail` di
  `PlayerViewModel.kt`, lalu ubah baris 68 menjadi
  `coverUrl = smallThumbnail()?.url,` (receiver implisit `this: MusicItem`
  sudah tersedia di `toQueueTrack()`).

---

## 3. (b) Kemungkinan error

### B1 — Compose Compiler 1.5.15 tidak cocok dengan Kotlin 2.1.0; plugin Compose Compiler tidak diterapkan

- **File:** `app/build.gradle.kts:47,51` dan `build.gradle.kts:3-5`
- **Bukti grep:**
  - `build.gradle.kts:4`:
    `id("org.jetbrains.kotlin.android") version "2.1.0" apply false`
  - `app/build.gradle.kts:47`: `buildFeatures { compose = true }`
  - `app/build.gradle.kts:51`:
    `kotlinCompilerExtensionVersion = "1.5.15"` (di dalam
    `composeOptions`)
  - Tidak ada `org.jetbrains.kotlin.plugin.compose` di plugin
    `app/build.gradle.kts:2-5` maupun `build.gradle.kts:3-5`.
  - (KSP konsisten dan bukan masalah: `build.gradle.kts:5`
    `id("com.google.devtools.ksp") version "2.1.0-1.0.29"` cocok
    dengan Kotlin 2.1.0.)
- **Alasan ini kemungkinan besar error build:** tabel kompatibilitas
  resmi Android ("Compose to Kotlin Compatibility Map") memasangkan
  **Compose Compiler 1.5.15 ↔ Kotlin 1.9.25**; sejak Kotlin 2.0,
  Compose Compiler adalah plugin Kotlin
  `org.jetbrains.kotlin.plugin.compose` yang **diversikan sama dengan
  Kotlin** (untuk Kotlin 2.1.0 → plugin 2.1.0), dan cara lama
  `composeOptions.kotlinCompilerExtensionVersion` tidak lagi menjadi
  jalur yang didukung. Ketidakcocokan seperti ini memunculkan error
  waktu kompilasi, mis. `This version of Compose Compiler requires
  Kotlin version X.Y.Z` atau (Kotlin 2.0+ tanpa plugin)
  `Starting in Kotlin 2.0, the Compose Compiler Gradle plugin is
  required when compose is enabled`.
- **Status bukti:** kemungkinan besar, **bukan** pasti — perilaku
  tepatnya bergantung pada bagaimana AGP 8.7.3 (`build.gradle.kts:3`)
  menangani blok legacy ini, dan itu hanya bisa dipastikan lewat
  jalannya Gradle (yang sedang diblokir). Jangan klaim lolos/gagal
  sebelum gate Gradle jalan.
- **Perbaikan yang direkomendasikan:** di `app/build.gradle.kts`,
  terapkan `id("org.jetbrains.kotlin.plugin.compose")` versi 2.1.0
  (sejajar Kotlin), dan **hapus** blok `composeOptions {
  kotlinCompilerExtensionVersion = "1.5.15" }`.

### B2 — `androidx.core:core-ktx` dipakai tapi tidak dideklarasi di `build.gradle.kts`

- **File:** `app/src/main/java/com/musictoday/MainActivity.kt:28,172`
  vs `app/build.gradle.kts` (blok `dependencies`)
- **Bukti grep:**
  - `MainActivity.kt:28`: `import androidx.core.content.ContextCompat`
  - `MainActivity.kt:172`: `ContextCompat.getMainExecutor(context),`
    (di `LaunchedEffect(controllerFuture)` untuk `MediaController`).
  - `grep -n "core-ktx\|androidx.core" app/build.gradle.kts` → **tidak
    ada hasil** (exit 1). Satu-satunya pemakaian `androidx.core.*`
    di seluruh `app/src/main/java` adalah import ini.
- **Alasan ini kemungkinan error:** `ContextCompat` saat ini hanya
  tersedia lewat classpath transitif (kemungkinan sebagai `api` dari
  `androidx.activity:activity-compose:1.9.3` yang dideklarasi di
  `app/build.gradle.kts`). Pemakaian langsung atas dependensi transitif
  rapuh: begitu versi/pengemasan `activity-compose` berubah, kompilasi
  `MainActivity.kt` gagal dengan `Unresolved reference: ContextCompat`,
  dan lint `UnusedDependency`/aturan dependensi ketat akan menandainya.
  Ini pola yang sama sekali tidak terjadi pada import lain — semua
  pustaka lain yang di-import (navigation-compose, lifecycle,
  media3, room, work, coil3, okhttp, JNA, coroutines) **semuanya
  dideklarasi** di `app/build.gradle.kts` (verifikasi di §5).
- **Perbaikan:** tambah satu baris di `app/build.gradle.kts`:
  `implementation("androidx.core:core-ktx:1.13.1")`
  (1.13.1 = pasangan `activity-compose` 1.9.3).

### B3 — Rute lirik bisa dibangun dengan `songId` kosong → crash runtime (bukan kompilasi)

- **File:** `app/src/main/java/com/musictoday/ui/navigation/NavGraph.kt:326-329`
- **Bukti:**
  ```kotlin
  onShowLyrics = {
      val s = viewModel.uiState.value
      navController.navigate(Routes.lyrics(s.songId, s.artist, s.title))
  }
  ```
  `PlayerUiState.songId` default `""`
  (`PlayerViewModel.kt:29-41`, `songId: String = ""`), dan
  `Routes.lyrics("", ...)` menghasilkan rute `"lyrics/?artist=…&title=…"`.
  Pola `lyrics/{songId}` (`NavGraph.kt:84`) tidak cocok dengan segmen
  kosong → `navigate()` melempar `IllegalArgumentException` di runtime.
- **Klasifikasi:** (b) kemungkinan error **runtime**, bukan error
  kompilasi. Terpicu bila pengguna mengetuk tombol lirik di
  `PlayerScreen` sebelum `PlayerViewModel` selesai memuat (state awal).
- **Perbaikan:** guard `if (s.songId.isNotBlank())` sebelum
  `navigate()`, atau nonaktifkan tombol lirik selama `isLoading`.

---

## 4. (c) Hanya catatan

### C1 — `MoodsScreen` + `MoodsViewModel` yatim: ada layar + tes, tidak ada rute

- **Bukti:**
  - Definisi: `app/src/main/java/com/musictoday/ui/detail/MoodsScreen.kt:36-40`
    (`fun MoodsScreen(viewModel: MoodsViewModel, onItemClick: (MusicItem) -> Unit, onBack: () -> Unit)`)
    dan `MoodsViewModel.kt:38-41`
    (`class MoodsViewModel(private val repository: MusicRepository, ...)`).
  - `grep -rn "MoodsScreen\|MoodsViewModel" app/src/main/java` di luar
    kedua file itu → **nol hasil**: tidak di-import NavGraph.kt,
    tidak ada konstanta rute `MOODS` di `Routes` (NavGraph.kt:77-84),
    tidak ada `composable(...)` untuknya, dan tidak ada pemicu dari
    `HomeScreen.kt` / `SearchScreen.kt` / `LibraryScreen.kt`
    (`grep -i mood` di ketiganya → nol).
  - Tesnya justru ada:
    `app/src/test/java/com/musictoday/ui/detail/MoodsViewModelTest.kt`
    (membuat `MoodsViewModel(...)` di baris 103, 114, 131) — jadi
    ViewModel teruji, layarnya tidak terjangkau pengguna.
- **Bukan error kompilasi** (kode mati tetap dikompilasi), tapi fitur
  Moods & Genre tidak bisa dibuka dari mana pun. Pilih salah satu:
  tambah rute `moods` + titik masuk (mis. dari Home), atau hapus
  layar + ViewModel + tesnya. Catatan wiring: bila dirutekan,
  `MoodsScreen.onItemClick: (MusicItem) -> Unit` **tidak cocok** dengan
  `onSongFromList: (MusicItem, List<QueueTrack>) -> Unit` yang dipakai
  NavGraph untuk layar lain — perlu adapter (atau ubah signature
  MoodsScreen) supaya tap lagu dari Moods mengisi antrean (F3).

### C2 — Tap playlist di Library tidak ke mana-mana (callback default no-op)

- **Bukti:**
  - `app/src/main/java/com/musictoday/ui/library/LibraryScreen.kt:63`:
    `onPlaylistClick: (Long) -> Unit = {},`
  - `LibraryScreen.kt:127`:
    `onClick = { onPlaylistClick(playlistWithSongs.playlist.id) },`
  - NavGraph.kt:238–241 (destinasi LIBRARY) memanggil
    `LibraryScreen(viewModel = viewModel, onSongClick = onPlaySong)` —
    **tidak meneruskan `onPlaylistClick`**, sehingga default `{}` yang
    dipakai: tap baris playlist tidak melakukan apa pun, padahal rute
    `Routes.playlist(id)` sudah ada (NavGraph.kt:89, 269).
- **Bukan error kompilasi.** Perbaikan: teruskan
  `onPlaylistClick = { id -> navController.navigate(Routes.playlist(id.toString())) }`
  dari NavGraph (perhatikan: id playlist lokal bertipe `Long`, sedangkan
  `Routes.playlist()` menerima `String` — konversi eksplisit diperlukan;
  pastikan id lokal memang bisa dipetakan ke id detail playlist).

### C3 — Dua `smallThumbnail()` berbeda — legal, tapi membingungkan

- **Bukti:**
  - `MusicRepository.kt:178`: `fun MusicItem.smallThumbnail(): Thumbnail?`
    (publik, dipakai NavGraph/Home/Search/ArtistScreen:71,
    PlayerViewModel:68).
  - `ArtistScreen.kt:42`:
    `internal fun List<Thumbnail>.smallThumbnail(): Thumbnail?`
    (satu paket `ui.detail`, dipakai `AlbumScreen.kt:62`,
    `PlaylistScreen.kt:62`, `ArtistScreen.kt:200` pada
    `*.thumbnails.smallThumbnail()`).
  - Keduanya mengimplementasi logika yang sama (pilih thumbnail
    lebar ≤ 120 terbesar, fallback terkecil) — duplikasi.
- **Bukan error:** receiver berbeda (`MusicItem` vs `List<Thumbnail>`)
  sehingga overload berdasarkan receiver ini sah, dan
  `ArtistScreen.kt:32` meng-import versi `MusicItem` sementara versi
  `List` berada di file yang sama — resolusi di tiap call site sudah
  diperiksa dan benar. Rekomendasi: satukan ke satu helper (mis. versi
  `List<Thumbnail>` di `data`, versi `MusicItem` mendelegasikan ke sana).

### C4 — Komentar header NavGraph sudah usang (2 klaim tidak lagi benar)

- **Bukti:**
  - `NavGraph.kt:64-66`: "Lirik menerima positionMs = 0: PlayerViewModel
    tidak mengekspos posisi playback" dan `NavGraph.kt:352` mengulang
    "positionMs = 0: tidak ada sumber posisi playback". Faktanya
    `LyricsScreen.kt:66-80` **sudah** mengambil posisi sendiri lewat
    `PlaybackService.getEngine(context).repository.positionMs`
    (polling + `viewModel.updatePosition(...)`), dan NavGraph.kt:353
    memanggil `LyricsScreen(viewModel = viewModel)` tanpa argumen
    posisi karena itu. Komentar menyesatkan reviewer berikutnya.
  - `NavGraph.kt:66-68` (lanjutan header): "Tap lagu di section artis
    (ArtistScreen) belum mengisi antrean". Faktanya
    `ArtistScreen.kt:179` menerima
    `onItemClick: (MusicItem, List<QueueTrack>) -> Unit` dan
    `ArtistScreen.kt:229` memanggil `onItemClick(item, queue)`, dan
    NavGraph sudah meneruskan `onSongFromList` (NavGraph.kt:251) —
    antrean artis **sudah** terisi (F3). Komentar ini kedaluwarsa
    sejak Fix Pass 3.
- **Bukan error.** Perbaiki komentarnya agar tidak memicu perbaikan
  ganda yang salah sasaran.

### C5 — Dependensi dideklarasi tapi tidak terpakai (bukan error)

- `app/build.gradle.kts`: `implementation("androidx.compose.ui:ui-tooling-preview")`
  — `grep -rn "@Preview\|ui.tooling.preview" app/src/main/java app/src/test/java`
  → **nol hasil**. Aman dihapus, atau dibiarkan.
- `app/build.gradle.kts`:
  `testImplementation("androidx.room:room-testing:$room")` —
  tidak ada `MigrationTestHelper` di tes; `Room.inMemoryDatabaseBuilder`
  yang dipakai tes (`LibraryTest.kt:43`, `EntityTest.kt:55`,
  `DownloadWorkerTest.kt:65`, `LibraryViewModelTest.kt:58`) berasal dari
  `room-runtime`, bukan `room-testing`. Aman dihapus.
- Sebaliknya, semua dependensi lain **terpakai** (lihat §5).

### C6 — ID rute tidak di-encode (`artist`/`album`/`playlist`/`player`)

- **Bukti:** `NavGraph.kt:87-92` — `artist(id) = "artist/$id"` dst.,
  `player()` hanya meng-encode `coverUrl`, bukan `songId`;
  `lyrics()` (`NavGraph.kt:95-97`) meng-encode `artist`/`title` tapi
  bukan `songId`. Aman hari ini karena id ytapi (videoId 11 karakter,
  browseId `UC…`/`MPRE…`/`PL…`) tidak mengandung `/`, `?`, `&`.
  Rapuh bila suatu hari id mengandung karakter tersebut (mis. id lokal
  atau `params` mood). Pertimbangkan `Uri.encode(id)` di keempat builder
  — perubahan perilaku nol untuk id yang berlaku sekarang.

### C7 — MiniPlayer menumpuk destinasi player tanpa `launchSingleTop`

- **Bukti:** `MainActivity.kt:226-230` — `onClick` MiniPlayer memanggil
  `navController.navigate(Routes.player(songId, nowPlaying.coverUrl))`
  tanpa `launchSingleTop`/`popUpTo` (berbeda dengan BottomNavBar di
  `MainActivity.kt:262-268, 275-281, 288-294` yang memakai keduanya).
  Ketuk MiniPlayer berulang menumpuk salinan layar player di back stack.
  Bukan error kompilasi; perilaku UX/back yang janggal.

### C8 — `downloadUrlProvider` lateinit tanpa `private set`

- **Bukti:** `MusicTodayApp.kt:66-68` —
  `lateinit var downloadUrlProvider: DownloadUrlProvider`
  (tanpa `private set`, berbeda dengan `sharedCore`, `musicRepository`,
  `audioSource` di baris 56–64 yang `private set`). Komentar di baris
  65 menyebut "bisa diganti di tes" — jadi ini seam tes yang disengaja,
  bukan kelalaian. Dicatat agar tidak "diperbaiki" menjadi
  `private set` tanpa memeriksa tes yang mengandalkannya.

### C9 — Tema activity memakai tema platform, bukan Material3

- **Bukti:** `app/src/main/res/values/themes.xml:3` —
  `<style name="Theme.MusicToday" parent="android:Theme.Material.Light.NoActionBar" />`,
  dipakai `AndroidManifest.xml:16,26`. Sah untuk `ComponentActivity` +
  Compose `MaterialTheme` (tema Compose tidak butuh tema AppCompat),
  tapi tidak ada varian gelap / `DayNight`. Kosmetik; bukan error.

### C10 — Repo tidak punya Gradle wrapper

- **Bukti:** `ls gradle/` → tidak ada direktori `gradle/`, tidak ada
  `gradlew` di root repo. `scripts/run-gradle-gate.sh` sudah
  mengantisipasi ("Repo ini TIDAK punya wrapper gradlew — pakai biner
  Gradle langsung", default `$HOME/gradle-8.9/bin/gradle`).
  Gradle 8.9 memenuhi syarat AGP 8.7.3 (butuh 8.9+), jadi ini bukan
  penghalang build — hanya catatan reproduktibilitas (build bergantung
  pada Gradle yang terpasang di mesin, bukan wrapper yang ter-versioning).

### C11 — Placeholder: tidak ada yang tersisa di jalur navigasi/wiring

- **Bukti:** `grep -rn "TODO\|FIXME\|Placeholder\|placeholder\|NotImplemented"`
  di `app/src/main/java` hanya menghasilkan:
  - `musictoday_core.kt:1599` — `TODO` di **kode hasil generate UniFFI**
    (komentar log warning, bukan placeholder fitur);
  - `PlayerScreen.kt:31` — kata "placeholder" di KDoc soal teks
    "Tidak ada sampul" saat cover null (perilaku fallback yang disengaja);
  - `SearchScreen.kt:62` — parameter `placeholder = { Text("Cari lagu…") }`
    milik `OutlinedTextField` (API Compose, bukan layar placeholder);
  - `NavGraph.kt:60` — komentar historis "tidak ada lagi PlaceholderScreen".
- Tidak ada `PlaceholderScreen`, `TODO`, atau `FIXME` di
  MainActivity/NavGraph/MusicTodayApp/manifest. Jalur ini bersih.

---

## 5. Yang terverifikasi cocok (checklist positif)

Semua poin ini diperiksa dengan grep + baca file dan **tidak ditemukan
masalah**:

1. **Import vs pemakaian (MainActivity / NavGraph / MusicTodayApp):**
   semua import dipakai; tidak ada import yang merujuk simbol tak ada.
   Satu-satunya hasil "unused" dari pengecekan mekanis adalah
   `getValue`/`setValue` (`MainActivity.kt:21,25`, `NavGraph.kt:11`) —
   itu positif-palsu: keduanya dipakai implisit oleh delegasi `by`
   (`by mutableStateOf`, `by viewModel.uiState…`, `by navController.…`).
2. **Signature layar vs pemanggilan di NavGraph** — semua cocok:
   `HomeScreen(viewModel, onItemClick)` (HomeScreen.kt:49-52);
   `SearchScreen` sama (SearchScreen.kt:49-52);
   `LibraryScreen(viewModel, onSongClick)` (LibraryScreen.kt:60-62,
   `onPlaylistClick` punya default — lihat C2);
   `ArtistScreen(viewModel, onItemClick, onBack)` (ArtistScreen.kt:177-181);
   `AlbumScreen/PlaylistScreen(viewModel, onPlaySong, onBack)`
   (AlbumScreen.kt:35-39, PlaylistScreen.kt:35-39);
   `PlayerScreen(viewModel, onShowLyrics)` (PlayerScreen.kt:42-47);
   `LyricsScreen(viewModel)` + default `positionMs = 0L`
   (LyricsScreen.kt:56-60); `MiniPlayer(title, artist, isPlaying,
   onTogglePlayPause, onClick)` (MiniPlayer.kt:30-37) vs
   MainActivity.kt:200-232.
3. **Konstruktor ViewModel vs factory di NavGraph:**
   `HomeViewModel(repository)` (HomeViewModel.kt:42);
   `SearchViewModel(repository)` (SearchViewModel.kt:58-61);
   `ArtistViewModel(repository, id)` (ArtistViewModel.kt:45-49);
   `AlbumViewModel(repository, id)` (AlbumViewModel.kt:32-36);
   `PlaylistViewModel(repository, id)` (PlaylistViewModel.kt:32-36);
   `LibraryViewModelFactory(libraryRepository)`
   (LibraryViewModel.kt:130-137);
   `PlayerViewModelFactory(songId, repository, playerRepository, coverUrl,
   autoplay = true, initialQueue, initialQueueIndex, playbackEnded)`
   (NavGraph.kt:300-311) cocok urutan + nama parameter factory
   (PlayerViewModel.kt:750-760) dan konstruktor ViewModel
   (PlayerViewModel.kt:173-180);
   `LyricsViewModelFactory(songId, artist, title, repository)`
   (LyricsViewModel.kt:190-195) cocok.
   `viewModel(factory = viewModelFactory { initializer { … } })`
   didukung `lifecycle-viewmodel-compose:2.8.7` yang dideklarasi.
4. **`MusicTodayApp` (MusicTodayApp.kt, 116 baris):**
   `sharedCore` dibangun `MusicToday.newWithCache(cacheDir.absolutePath)`
   (baris 82-84) — `newWithCache` memang `companion object` di
   `musictoday_core.kt:1890-1909`; fallback `MusicToday()` (baris 91)
   cocok konstruktor tanpa argumen (`musictoday_core.kt:1580-1589`).
   `RustMusicRepository(sharedCore)` (MusicRepository.kt:189),
   `RustAudioSource(sharedCore)` (RustAudioSource.kt:75-77),
   `RustDownloadUrlProvider(sharedCore)`
   (RustDownloadUrlProvider.kt:30-32) — ketiganya menerima
   `MusicToday` sebagai parameter pertama. `PlaybackService.audioSourceFactory
   = { audioSource }` (baris 87) cocok dengan
   `var audioSourceFactory: (() -> AudioSource)?` di
   `PlaybackService.kt:117`. `workManagerConfiguration` (baris 95-101)
   memakai `DownloadWorker.Factory(MusicDatabase.getInstance(this),
   downloadUrlProvider)` — cocok konstruktor factory
   (DownloadWorker.kt:295-300: `db, urlProvider, httpClient = DEFAULT_CLIENT`)
   dan `MusicDatabase.getInstance(context)` (MusicDatabase.kt:43).
   `Configuration.Provider` didukung `work-runtime-ktx:2.10.0`.
5. **`MainActivity` → mesin playback tunggal:**
   `PlaybackService.getEngine(context).repository` (MainActivity.kt:139-141)
   cocok `getEngine(context): PlaybackEngine`
   (PlaybackService.kt:136) + `class PlaybackEngine(...,
   val repository: PlayerRepository)` (PlaybackService.kt:183-187).
   `playerRepository.currentSongId` (MainActivity.kt:158;
   PlayerRepository.kt:224 `val currentSongId: String?`),
   `.play(songId)` (MainActivity.kt:180; PlayerRepository.kt:261),
   `.pause()` (MainActivity.kt:176; PlayerRepository.kt:347) — semua ada.
   `NowPlayingState.isPlaying` bisa ditulis dari listener
   (MainActivity.kt:150) karena propertinya tanpa `private set`
   (MainActivity.kt:60), berbeda dengan `songId/title/artist/coverUrl`
   yang `private set` (baris 53-59). `MediaController`/`SessionToken`/
   `Player.STATE_ENDED` didukung `media3-session` + `media3-common`.
   `playbackEnded: MutableSharedFlow<String>` (MainActivity.kt:145)
   diteruskan sebagai `Flow<String>?` ke NavGraph dan akhirnya ke
   `PlayerViewModelFactory.playbackEnded` — tipe cocok.
6. **Manifest vs kode & resource:**
   `android:name=".MusicTodayApp"` (Manifest:14) → kelas ada;
   `.MainActivity` (Manifest:24) → ada; `.player.PlaybackService`
   (Manifest:35) → ada (`PlaybackService.kt:48`,
   `MediaSessionService`). `android:foregroundServiceType="mediaPlayback"`
   cocok dengan permission `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
   (Manifest:7). Resource ada: `@string/app_name`
   (`res/values/strings.xml:3`), `@style/Theme.MusicToday`
   (`res/values/themes.xml:3`), `@mipmap/ic_launcher` di semua densitas
   (`res/mipmap-*/ic_launcher.png`). `.so` UniFFI ada di
   `core/jniLibs/arm64-v8a/libmusictoday_core.so` dan
   `core/jniLibs/armeabi-v7a/libmusictoday_core.so`, sesuai
   `jniLibs.srcDirs("../core/jniLibs")` di `app/build.gradle.kts`.
7. **Dependensi vs import (kecuali B2):** `navigation-compose:2.8.4`
   (NavHost/composable/navArgument/NavType), `activity-compose:1.9.3`
   (`setContent`), `lifecycle-viewmodel-compose:2.8.7` (`viewModel`,
   `viewModelFactory`), `lifecycle-runtime-compose:2.8.7`
   (`collectAsStateWithLifecycle`), `material3` + Compose BOM
   2024.12.00, `coil-compose:3.0.4` (`AsyncImage`),
   `media3-exoplayer/session/common:1.5.0`, `room-runtime/ktx:2.6.1`
   (+ `ksp` room-compiler; `withTransaction` dipakai
   LibraryRepository.kt:40,64), `work-runtime-ktx:2.10.0`,
   `okhttp:4.12.0` (DownloadWorker), `jna:5.16.0` (binding UniFFI
   `com.sun.jna.*`), `kotlinx-coroutines-core/android:1.9.0` —
   semuanya dideklarasi **dan** dipakai. Sisi tes:
   `junit:4.13.2`, `robolectric:4.13`, `kotlinx-coroutines-test:1.9.0`,
   `work-testing:2.10.0`, `androidx.test:core:1.6.1`
   (`ApplicationProvider` dipakai di LibraryTest/EntityTest/
   DownloadWorkerTest/LibraryViewModelTest) — cocok.
8. **Antrean (F3) terisi dari semua daftar:** `HomeScreen.kt:182,194`,
   `SearchScreen.kt:146,157,164`, `ArtistScreen.kt:229` memakai
   `songQueueTracks(...)` + `onItemClick(item, queue)`;
   `AlbumScreen.kt:106` / `PlaylistScreen.kt:106` memakai
   `onPlaySong(tracks, index)`; `LibraryScreen.kt:92,108,117` memakai
   `onSongClick(tracks, index)` — semuanya bermuara ke
   `PendingQueueState.set/take()` (NavGraph.kt:135-152, 296) lalu
   `PlayerViewModel(initialQueue, initialQueueIndex, autoplay = true)`.
   Pengecualian yang dicatat: tap dari Moods (C1, tidak ada rute) dan
   tap playlist di Library (C2).
9. **Tidak ada simbol hilang di jalur ini:** `Routes`, `routeForItem`,
   `navigateToItem`, `PendingQueueState`, `MusicTodayNavGraph`,
   `NowPlayingState`, `MiniPlayer`, `PlaybackService.getEngine`,
   `MusicToday.newWithCache`, `DownloadWorker.Factory`,
   `MusicDatabase.getInstance`, `QueueTrack`/`isSongItem`/`toQueueTrack`/
   `songQueueTracks`, `PlayerUiState.songId/title/artist/isPlaying`
   (PlayerViewModel.kt:29-41) — semua didefinisikan dan cocok
   pemakaiannya.

---

## 6. Rekomendasi perbaikan (urut prioritas)

1. **A1 — wajib sebelum build apa pun:** `PlayerViewModel.kt:68`
   → import `com.musictoday.data.smallThumbnail`, ubah menjadi
   `smallThumbnail()?.url`. (Satu baris + satu import.)
2. **B1 — wajib sebelum build apa pun:** terapkan plugin
   `org.jetbrains.kotlin.plugin.compose` versi 2.1.0 di
   `app/build.gradle.kts`, hapus `composeOptions {
   kotlinCompilerExtensionVersion = "1.5.15" }`.
3. **B2 — sebelum build:** tambah
   `implementation("androidx.core:core-ktx:1.13.1")` di
   `app/build.gradle.kts`.
4. **B3 — sebelum rilis:** guard `songId.isNotBlank()` di
   `NavGraph.kt:326-329` sebelum navigasi lirik.
5. **C1/C2 — keputusan produk:** rutekan Moods (atau hapus) dan
   teruskan `onPlaylistClick` dari NavGraph ke `Routes.playlist(id)`.
6. **C4 — kebersihan:** perbarui komentar usang NavGraph.kt:60-68,352.
7. **Verifikasi akhir (butuh approval Gradle, di luar wewenang audit
   ini):** jalankan gate Gradle (`scripts/run-gradle-gate.sh`) —
   `:app:testDebugUnitTest` lalu `:app:assembleDebug` — untuk
   membuktikan A1/B1/B2 benar-benar selesai. Audit ini tidak menggantikan
   build tersebut dan tidak mengklaim satu pun tes Kotlin lolos.
