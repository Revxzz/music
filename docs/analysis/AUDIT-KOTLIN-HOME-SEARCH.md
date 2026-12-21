# Audit Statis Kotlin — UI Home/Search

- **Worker:** A4 (Audit statis Kotlin — UI Home/Search)
- **Tanggal:** 2026-12-21
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Metode:** baca-saja, tanpa menjalankan apa pun (Gradle **tidak** dijalankan, sesuai instruksi). Setiap temuan dibuktikan dengan `grep` + nama file + nomor baris.
- **Ruang lingkup:** `ui/home/HomeViewModel.kt`, `ui/home/HomeScreen.kt`, `ui/search/SearchViewModel.kt`, `ui/search/SearchScreen.kt`, plus simbol yang dirujuknya (`data/MusicRepository.kt`, `ui/player/PlayerViewModel.kt` untuk `QueueTrack`/`songQueueTracks`, binding UniFFI `rust/uniffi/musictoday_core/musictoday_core.kt`, `ui/navigation/NavGraph.kt`, `MainActivity.kt`, `app/build.gradle.kts`, `build.gradle.kts` root).

## Ringkasan eksekutif

| Kategori | Jumlah |
|---|---|
| (a) Pasti error kompilasi | **0** |
| (b) Kemungkinan error kompilasi | **0** |
| (c) Hanya catatan (bukan error kompilasi) | **5** |

**Kesimpulan:** Keempat file target **siap kompilasi** sejauh yang bisa diverifikasi secara statis — semua import resolve, semua simbol yang dirujuk ada dengan nama/tipe yang cocok, semua state yang dibaca UI diekspos ViewModel, dan pemakaian API Compose/Material3 sudah benar. Satu-satunya celah fungsional adalah **Moods tidak terjangkau dari mana pun** (tidak ada rute di `NavGraph`, tidak ada entri bottom-nav, tidak ada tautan dari Home) — itu masalah wiring, bukan kompilasi. Audit statis **tidak** menggantikan kompilasi Gradle; kepastian akhir tetap menunggu Gradle bisa berjalan.

---

## (a) Pasti error kompilasi — TIDAK ADA

Tidak ditemukan satu pun: import hilang/salah, simbol tak dikenal, ketidakcocokan nama/tipe, atau state UI yang tidak diekspos. Bukti positif per kelompok pemeriksaan ada di bawah.

### A1. Import — semua resolve

| Simbol yang diimpor | Bukti ada |
|---|---|
| `coil3.compose.AsyncImage` | `app/build.gradle.kts:102` mendeklarasikan `io.coil-kt.coil3:coil-compose:3.0.4`; import di `HomeScreen.kt:31` dan `SearchScreen.kt:32`. Konsisten coil3 (bukan coil v2). `grep "import coil"` di seluruh `app/src/main/java` hanya mengembalikan `coil3.compose.AsyncImage` (7 file, tanpa satu pun `coil.compose` / `coil2`). |
| `com.musictoday.data.smallThumbnail` | Didefinisikan `MusicRepository.kt:178` (`fun MusicItem.smallThumbnail(): Thumbnail?`); diimpor `HomeScreen.kt:32`, `SearchScreen.kt:33`. |
| `com.musictoday.ui.player.QueueTrack`, `songQueueTracks` | Didefinisikan `PlayerViewModel.kt:50` (`data class QueueTrack`) dan `PlayerViewModel.kt:76` (`fun songQueueTracks(items: List<MusicItem>): List<QueueTrack>`); diimpor `HomeScreen.kt:33-34`, `SearchScreen.kt:34-35`. |
| `androidx.compose.runtime.collectAsState` | Diimpor `HomeScreen.kt:23`, `SearchScreen.kt:24`; dipakai `HomeScreen.kt:54-55`, `SearchScreen.kt:54-56`. `collectAsState()` tanpa argumen untuk `StateFlow` tersedia di compose-runtime yang dibawa Compose BOM `2024.12.00` (`app/build.gradle.kts:72`). |
| `androidx.lifecycle.viewmodel.compose.viewModel`, `viewModelFactory`, `initializer` | Dipakai di `NavGraph.kt:17-19` untuk membangun `HomeViewModel`/`SearchViewModel`; disediakan `lifecycle-viewmodel-compose:2.8.7` (`app/build.gradle.kts:80`). |
| `kotlinx.coroutines.*` di ViewModel | `HomeViewModel.kt` mengimpor `CancellationException`, `async`, `launch`, flow — semua dipakai. `SearchViewModel.kt:9,13,15` mengimpor `ensureActive`, `collectLatest`, `debounce` — semua dipakai (`SearchViewModel.kt:78,81,113,117`). |
| `uniffi.musictoday_core.*` | `HomeResponse`, `Section`, `MusicItem` ada di binding hasil generate (lihat A3). |

### A2. State yang dibaca UI — semuanya diekspos ViewModel

| Yang dibaca UI | Diekspos ViewModel |
|---|---|
| `HomeScreen.kt:54` `viewModel.uiState` | `HomeViewModel.kt:44-45` `val uiState: StateFlow<HomeUiState>` |
| `HomeScreen.kt:55` `viewModel.isFallbackActive` | `HomeViewModel.kt:51-52` `val isFallbackActive: StateFlow<Boolean>` |
| `HomeScreen.kt:61-63` banner dipakai bila `isFallbackActive` true; `HomeScreen.kt:60` `viewModel.retry()` | `HomeViewModel.kt:58-60` `fun retry()` — ada |
| `SearchScreen.kt:54` `viewModel.uiState` | `SearchViewModel.kt:66-67` `val uiState: StateFlow<SearchUiState>` |
| `SearchScreen.kt:55` `viewModel.query` | `SearchViewModel.kt:63-64` `val query: StateFlow<String>` |
| `SearchScreen.kt:56` `viewModel.selectedFilter` | `SearchViewModel.kt:69-70` `val selectedFilter: StateFlow<SearchFilter>` |
| `SearchScreen.kt:60` `viewModel.onQueryChange(it)` | `SearchViewModel.kt:84-87` `fun onQueryChange(newQuery: String)` — ada |
| `SearchScreen.kt:74,104` `viewModel.onFilterSelected(...)` | `SearchViewModel.kt:89-92` `fun onFilterSelected(filter: SearchFilter)` — ada |
| `SearchScreen.kt:101` `viewModel.retry()` | `SearchViewModel.kt:95-101` `fun retry()` — ada |
| `SearchScreen.kt:72` `SearchFilter.entries` | `SearchFilter` enum di `SearchViewModel.kt:40-46`; `.entries` tersedia sejak Kotlin 1.9, proyek memakai Kotlin `2.1.0` (`build.gradle.kts` root, baris 4) — cocok. |

### A3. Pemakaian repository di ViewModel — semua method ada dengan tanda tangan cocok

Kontrak `MusicRepository` (`MusicRepository.kt`):

| Pemakaian di ViewModel | Deklarasi kontrak | Implementasi nyata |
|---|---|---|
| `HomeViewModel.kt:74` `repository.home()` | `MusicRepository.kt:142` `suspend fun home(): HomeResponse` | `MusicRepository.kt:190` `bridge.home()` |
| `HomeViewModel.kt:75` `repository.explore()` | `MusicRepository.kt:153` `suspend fun explore(): HomeResponse` (default: `HomeResponse(success = false, sections = emptyList())`) | `MusicRepository.kt:191` `bridge.explore()` |
| `HomeViewModel.kt:76` `repository.charts()` | `MusicRepository.kt:154` `suspend fun charts(): HomeResponse` (default sama) | `MusicRepository.kt:192` `bridge.charts()` |
| `HomeViewModel.kt:81,105` `repository.isFallbackActive()` | `MusicRepository.kt:171` `fun isFallbackActive(): Boolean = false` (default, sinkron) | `MusicRepository.kt:230` `bridge.fallbackActive()` |
| `SearchViewModel.kt:113` `repository.search(query, filter.apiValue)` | `MusicRepository.kt:156` `suspend fun search(query: String, filter: String? = null): SearchResponse` — argumen `filter.apiValue` bertipe `String?` (`SearchViewModel.kt:39`), cocok | `MusicRepository.kt:193-194` `bridge.search(query, filter)` |

Jembatan UniFFI (`musictoday_core.kt`, interface `MusicTodayInterface` + `open class MusicToday`) mengekspos semua method yang dipakai `RustMusicRepository`:

- `fun \`home\`(): HomeResponse` — antarmuka baris 1519
- `fun \`explore\`(): HomeResponse` — baris 1507
- `fun \`charts\`(): HomeResponse` — baris 1495
- `fun \`search\`(\`query\`: String, \`filter\`: String?): SearchResponse` — baris 1546
- `fun \`fallbackActive\`(): Boolean` — baris 1514
- `fun \`moods\`(): MoodsResponse` — baris 1536; `fun \`mood\`(\`params\`: String, \`browseId\`: String?): HomeResponse` — baris 1531 (dipakai `MusicRepository.kt:210` sebagai `bridge.mood(id, null)` — argumen kedua `null` cocok dengan `String?`)

### A4. Field record UniFFI yang dibaca UI/ViewModel — semua ada

| Field yang dibaca | Definisi di binding |
|---|---|
| `HomeResponse.success: Boolean`, `.sections: List<Section>` | `musictoday_core.kt:2352-2354` |
| `Section.title: String`, `.items: List<MusicItem>` | `musictoday_core.kt:2748-2752` |
| `MusicItem.title: String`, `.subtitle: String?`, `.thumbnails: List<Thumbnail>`, `.artists: List<ArtistRef>`, `.durationSeconds: ULong?`, `.itemType: String`, `.id: String` | `musictoday_core.kt:2521-2537` |
| `Thumbnail.url: String`, `.width: UInt?` | `musictoday_core.kt:2908-2912` |
| `SearchResponse.topResult: MusicItem?`, `.results: List<MusicItem>` | `musictoday_core.kt:2696-2703` |
| `ArtistRef.name: String` (dipakai `PlayerViewModel.kt:67` `artists.joinToString { it.name }`) | `musictoday_core.kt:2122-2124` |
| `Mood.name`, `.params` (dipakai `MusicRepository.kt:206` `MoodItem(id = it.params, title = it.name, ...)`) | `musictoday_core.kt:2441-2444` (`data class Mood`); `MoodsResponse.moods: List<Mood>` baris 2480-2483 |
| `Lyrics.syncedLyrics: String?`, `.plainLyrics: String` (dipakai `MusicRepository.kt:219`) | `musictoday_core.kt:2384-2390` |

Turunan tipe yang dipakai di layar juga cocok:

- `MusicRepository.kt:178-182` `smallThumbnail()`: `thumbnails.filter { (it.width?.toInt() ?: Int.MAX_VALUE) <= 120 }` — `width` bertipe `UInt?`, `.toInt()` valid untuk `UInt`; `maxByOrNull`/`minByOrNull` valid. Hasil `Thumbnail?`, dan pemakaian `item.smallThumbnail()?.url` di `HomeScreen.kt:214` dan `SearchScreen.kt:200` cocok dengan `AsyncImage(model = String?)` (model nullable diterima Coil).
- `PlayerViewModel.kt:63-70` `MusicItem.toQueueTrack()`: `durationSeconds?.toLong()` valid untuk `ULong?`; `coverUrl = smallThumbnail()?.url` bertipe `String?`, cocok dengan `QueueTrack.coverUrl: String?` (`PlayerViewModel.kt:50-56`).
- `PlayerViewModel.kt:59-60` `isSongItem` membandingkan `item.itemType` dengan `"artist"`/`"album"`/`"playlist"` — `itemType: String`, cocok.

### A5. Pemakaian API Compose / Material3 — benar

- `HomeScreen.kt:147,152,158` `items(state.sections)` / `items(state.exploreSections)` / `items(state.chartSections)` di dalam `LazyColumn`, diselingi `item { SectionGroupTitle(...) }` — pola DSL `LazyListScope` yang sah.
- `SearchScreen.kt:72` `items(SearchFilter.entries)` di `LazyRow` — sah; `entries` mengembalikan `List<SearchFilter>`.
- `SearchScreen.kt:73-78` `FilterChip(selected = ..., onClick = ..., label = { Text(...) })` — cocok dengan tanda tangan Material3 (`selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit`).
- `SearchScreen.kt:59-66` `OutlinedTextField(value, onValueChange, placeholder, singleLine, modifier)` — sah.
- `HomeScreen.kt:72-85` `FallbackBanner`: `MaterialTheme.colorScheme.tertiaryContainer` / `onTertiaryContainer` — keduanya ada di `ColorScheme` Material3.
- `when (val state = uiState)` di `HomeScreen.kt` (4 subtype `HomeUiState`: `Loading`, `Error`, `Empty`, `Success`) dan `SearchScreen.kt` (5 subtype `SearchUiState`: `Idle`, `Loading`, `Error`, `Empty`, `Success`) — exhaustive untuk `sealed interface`, tidak butuh cabang `else`.
- `HomeScreen.kt:54-55`, `SearchScreen.kt:54-56` memakai `by` + `collectAsState()` — memerlukan import `androidx.compose.runtime.getValue` (ada: `HomeScreen.kt:24`, `SearchScreen.kt:25`).
- `HomeScreen.kt:57-68`: `Box(Modifier.weight(1f))` di dalam `Column` — `weight` sah untuk anak langsung `Column`.
- `SearchViewModel.kt:57` `@OptIn(FlowPreview::class)` menaungi pemakaian `debounce` (`SearchViewModel.kt:78`) — anotasi opt-in sudah benar; tanpa ini akan error kompilasi, dan ini sudah dipenuhi.
- `SearchViewModel.kt:81` `.collectLatest { (query, filter) -> ... }` — destrukturisasi `Pair<String, SearchFilter>` hasil `combine` (`SearchViewModel.kt:76-80`) — sah.
- `SearchViewModel.kt:117` `currentCoroutineContext().ensureActive()` — import `ensureActive` ada (`SearchViewModel.kt:9`); `currentCoroutineContext` ada (`SearchViewModel.kt:8`).
- `HomeViewModel.kt:74-76` `async { ... }` di dalam `viewModelScope.launch` — `async` diimpor (`HomeViewModel.kt:9`); `CancellationException` dilempar ulang di kedua ViewModel (`HomeViewModel.kt:112-114`, `SearchViewModel.kt:121-124`) — pola benar.

### A6. Wiring NavGraph → Home/Search — tanda tangan cocok

- `NavGraph.kt:214-218`: `HomeScreen(viewModel = viewModel, onItemClick = onSongFromList)` — `HomeScreen(viewModel: HomeViewModel, onItemClick: (MusicItem, List<QueueTrack>) -> Unit, modifier: Modifier = Modifier)` cocok; `onSongFromList: (MusicItem, List<QueueTrack>) -> Unit` didefinisikan `NavGraph.kt:196`.
- `NavGraph.kt:225-229`: `SearchScreen(...)` — sama, cocok.
- `NavGraph.kt:210-212`: `HomeViewModel(repository)` — konstruktor `HomeViewModel(private val repository: MusicRepository)` cocok. `NavGraph.kt:221-223`: `SearchViewModel(repository)` — konstruktor `SearchViewModel(repository, debounceMillis: Long = 300)`; argumen kedua punya default, cocok.
- `MainActivity.kt:237-244`: `MusicTodayNavGraph(..., repository = repository, ...)` — `repository` diteruskan, cocok dengan parameter `repository: MusicRepository` (`NavGraph.kt:172`).
- Test: `HomeViewModelTest.kt` dan `SearchViewModelTest.kt` memakai `HomeViewModel(fake)` / `SearchViewModel(fake)` (mis. `HomeViewModelTest.kt:159` dst.) — konstruktor cocok; fake mengimplementasikan `MusicRepository` dan method default (`explore`/`charts`/`isFallbackActive`) membuat fake lama tetap kompilasi. Tidak ditemukan pemakaian konstruktor/state lama yang sudah berubah di test Home/Search.

---

## (b) Kemungkinan error kompilasi — TIDAK ADA

Tidak ada temuan kategori (b). Yang sempat dicurigai dan **terbukti bukan masalah**:

1. **Coil v2 vs v3** — sempat dicurigai karena `AsyncImage` juga ada di Coil 2 (`coil.compose`). Terbukti aman: dependensi hanya `io.coil-kt.coil3:coil-compose:3.0.4` (`app/build.gradle.kts:102`) dan semua import memakai `coil3.compose.AsyncImage`.
2. **`SearchFilter.entries`** — sempat dicurigai bila Kotlin < 1.9. Terbukti aman: Kotlin `2.1.0` (root `build.gradle.kts` baris 4).
3. **`collectAsState()` vs `collectAsStateWithLifecycle()`** — `NavGraph.kt:16` memakai `collectAsStateWithLifecycle`, sedangkan Home/Search memakai `collectAsState()` biasa. Keduanya tersedia dan kompilasi; perbedaannya hanya perilaku lifecycle (lihat catatan C2).
4. **Compose compiler 1.5.15 vs Kotlin 2.1.0** — `app/build.gradle.kts:60` `kotlinCompilerExtensionVersion = "1.5.15"` kompatibel dengan Kotlin 2.1 (bukan error).
5. **Binding UniFFI memakai backtick** (mis. `` fun `home`() ``) — pemanggilan dari Kotlin sebagai `bridge.home()` tetap sah; nama dengan backtick tetap bisa dipanggil tanpa backtick bila namanya identifier valid.

---

## (c) Hanya catatan — 5 temuan

### C1. Moods tidak terjangkau dari mana pun (wiring, bukan kompilasi) — temuan utama

- `MoodsViewModel` (`ui/detail/MoodsViewModel.kt:38`) dan `MoodsScreen` (`ui/detail/MoodsScreen.kt:36`) **ada dan kompilasi**, tetapi:
  - `grep "Moods"` pada `NavGraph.kt` dan `MainActivity.kt` menghasilkan **nol** hasil — tidak ada `Routes.MOODS`, tidak ada `composable(...)` untuk Moods, tidak ada entri bottom-nav (bottom-nav di `MainActivity.kt:253-300` hanya Home/Search/Library).
  - `HomeScreen.kt` tidak menautkan ke Moods; `HomeViewModel` tidak memuat `repository.moods()` sama sekali.
  - Satu-satunya referensi ke `MoodsScreen`/`MoodsViewModel` di luar file-nya sendiri adalah test (`MoodsViewModelTest.kt`).
- **Dampak:** fitur Moods (Task 5B) adalah dead code di build produksi — pengguna tidak bisa membukanya dari Home maupun dari mana pun. Bila rencana memang menaruh Moods di Home, ini wiring yang hilang, bukan error kompilasi. Perlu keputusan koordinator: tambah rute + tautan dari Home, atau nyatakan Moods sengaja belum di-wire.
- Kontrak datanya sendiri lengkap dan cocok: `MusicRepository.moods(): List<MoodItem>` (`MusicRepository.kt:161`), `mood(id): List<SectionUi>` (`MusicRepository.kt:162`), implementasi bridge `MusicRepository.kt:204-215` memakai `bridge.moods().moods` / `bridge.mood(id, null)` — field dan tanda tangan sudah terverifikasi (A3/A4).

### C2. Inkonsistensi lifecycle collection: `collectAsState()` vs `collectAsStateWithLifecycle()`

- `HomeScreen.kt:54-55` dan `SearchScreen.kt:54-56` memakai `androidx.compose.runtime.collectAsState()`, sedangkan `NavGraph.kt:16` sudah memakai `collectAsStateWithLifecycle`. Keduanya kompilasi. `collectAsState()` biasa tetap mengumpulkan saat layar di background (boros kecil + `HomeViewModel` sudah memuat di `init`, jadi bukan bug fungsional), tetapi untuk konsistensi dan hemat sumber daya di HP kentang, disarankan menyamakan ke `collectAsStateWithLifecycle()` — dependensinya sudah ada (`lifecycle-runtime-compose:2.8.7`, `app/build.gradle.kts:81`).

### C3. `SearchViewModel.retry()` melewati guard `collectLatest`

- `SearchViewModel.kt:95-101`: `retry()` meluncurkan coroutine sendiri yang memanggil `search()` langsung, di luar aliran `combine(...).collectLatest` (`SearchViewModel.kt:76-86`). Bila pengguna menekan "Coba lagi" saat pencarian dari ketikan masih berjalan, dua `search()` bisa berjalan bersamaan dan keduanya menulis `_uiState` — hasil balapan (race) siapa yang terakhir menulis yang menang; guard `ensureActive()` di `SearchViewModel.kt:117` tidak melindungi `retry()` karena coroutine-nya bukan anak `collectLatest`. Bukan error kompilasi; risiko rendah karena tombol retry hanya ada di state Error (saat tidak ada pencarian berjalan), tapi patut dicatat bila nanti ada retry dari state lain.

### C4. Banner fallback dibaca ulang setiap `load()` — perilaku sudah benar, verifikasi logika

- `HomeViewModel.kt:81` membaca `repository.isFallbackActive()` setelah `home()` berhasil maupun saat `success=false`, dan `HomeViewModel.kt:105` membacanya lagi di `catch`. Ini sesuai komentar bahwa flag Rust bersifat sticky. `HomeScreen.kt:61-63` menampilkan `FallbackBanner()` di atas konten pada **semua** state (Loading/Error/Empty/Success). Tidak ada masalah kompilasi; dicatat karena banner adalah satu-satunya state lintas-layar yang bergantung pada flag native — bila regenerasi binding mengubah nama `fallbackActive()`, yang pecah pertama adalah `MusicRepository.kt:230`, bukan file Home.

### C5. `MusicItemCard` dan `MusicItemRow` berstatus public padahal hanya dipakai lokal

- `HomeScreen.kt` (`fun MusicItemCard`, dipakai hanya di `HomeScreen.kt` dalam `HomeSection`) dan `SearchScreen.kt` (`fun MusicItemRow`, dipakai hanya di `SearchScreen.kt`) dideklarasikan public tanpa `private`. Bukan error; hanya kebersihan API — keduanya bisa dijadikan `private` tanpa mengubah perilaku. Tidak ada konflik nama karena keduanya berada di package berbeda (`ui.home` vs `ui.search`).

---

## Yang TIDAK diperiksa (di luar mandat / tidak bisa tanpa Gradle)

- Kompilasi nyata (kotlinc/AGP), linking `.so` UniFFI, dan eksekusi 304+ test Kotlin — semuanya terblokir Gradle (sesuai instruksi, tidak dijalankan dan tidak didiagnosis).
- File di luar Home/Search (Player, Library, detail) hanya dibaca sejauh menjadi dependensi simbol Home/Search.
- Kebenaran runtime (mis. apakah `explore()`/`charts()` benar-benar mengembalikan section dari ytapi) — di luar audit statis.

## File yang diubah

Hanya file laporan ini: `docs/analysis/AUDIT-KOTLIN-HOME-SEARCH.md`. Tidak ada kode diubah, tidak ada commit.
