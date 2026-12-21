# Audit Statis Kotlin — UI Detail (Worker A5)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
  (`4126baf Ledger: diagnosis daemon Gradle 01:09 WIB`)
- **Tanggal audit:** 2026-12-21 01:35 WIB
- **Ruang lingkup:** `app/src/main/java/com/musictoday/ui/detail/` (8 file, 978 baris) +
  pemakaian `MusicRepository` detail, `NavGraph`, `PlayerViewModel`/`PlayerRepository`
  (queue), dan `MainActivity` (titik masuk navigasi).
- **Metode:** baca-saja, tanpa menjalankan apa pun. **Gradle TIDAK dijalankan**
  (blokir total, sesuai tugas). Tidak ada klaim "tes lolos": 353 `@Test` di repo
  (42 di antaranya di `ui/detail/*Test.kt`) **belum pernah dieksekusi**.
- **Hasil ringkas:** **0 temuan kategori (a)** — tidak ditemukan satu pun error
  kompilasi pasti. **6 temuan kategori (b)** (kemungkinan error / gagal fungsi
  saat runtime, bukan kompilasi) — yang terberat: **Moods tidak terjangkau sama
  sekali (fitur mati)**. **10 catatan kategori (c)**.

> Klasifikasi: **(a)** pasti error kompilasi · **(b)** kemungkinan error / gagal
> fungsi saat runtime (bukan error kompilasi) · **(c)** hanya catatan.
> Setiap temuan dibuktikan dengan `grep` + nama file + nomor baris.

---

## 1. Ringkasan temuan

| # | Klasifikasi | Temuan | File |
|---|-------------|--------|------|
| B1 | (b) — fitur mati | `MoodsScreen`/`MoodsViewModel` tidak punya rute & tidak dipanggil dari mana pun | `ui/navigation/NavGraph.kt`, `MainActivity.kt` |
| B2 | (b) — runtime | `Routes.artist/album/playlist` tidak `Uri.encode(id)`; destinasi detail tanpa `navArgument` | `ui/navigation/NavGraph.kt:89-91, 243-280` |
| B3 | (b) — race | `MoodsViewModel.retry()` meluncurkan `loadMoods()` + `selectMood()` bersamaan | `ui/detail/MoodsViewModel.kt:95-101` |
| B4 | (b) — error hilang | Error `loadMoods()` tidak terlihat bila daftar mood sudah terisi & belum ada mood terpilih | `ui/detail/MoodsScreen.kt:44-53` |
| B5 | (b) — inkonsisten | Antrean Album/Playlist tanpa filter `isSongItem`, tidak seperti `artistSongQueue` | `ui/detail/AlbumScreen.kt:53`, `PlaylistScreen.kt:53` |
| B6 | (b) — antrean hilang | `PendingQueueState.take()` sekali-pakai: player dibuka via MiniPlayer/back-stack tanpa antrean | `ui/navigation/NavGraph.kt:135-160`, `MainActivity.kt:228` |
| C1–C10 | (c) | Catatan (lihat §4) | — |

**Tidak ada temuan kategori (a).** Semua import, simbol, dan tanda tangan yang
dipakai UI Detail terverifikasi ada dan cocok (bukti di §2).

---

## 2. Bukti kesiapan kompilasi (yang DIPERIKSA dan LULUS secara statis)

### 2.1 Import — semua ter-resolve

Semua import di 8 file detail diperiksa satu per satu (`grep -h "^import "`).
Tidak ada import yang hilang atau salah paket. Contoh yang paling rawan:

- `ArtistViewModel.kt:7` — `import com.musictoday.ui.player.songQueueTracks` →
  ada di `ui/player/PlayerViewModel.kt:76-77`.
- `ArtistViewModel.kt:6` — `import com.musictoday.ui.player.QueueTrack` →
  ada di `ui/player/PlayerViewModel.kt:50-57`.
- `AlbumScreen.kt:26` / `PlaylistScreen.kt:26` — `import com.musictoday.ui.player.toQueueTrack` →
  ada di `ui/player/PlayerViewModel.kt:63-69`.
- `ArtistScreen.kt:32` — `import com.musictoday.data.smallThumbnail` →
  ada di `data/MusicRepository.kt:178-181`.
- `ArtistScreen.kt:33` — `import uniffi.musictoday_core.Thumbnail` →
  ada di `rust/uniffi/musictoday_core/musictoday_core.kt:2908`.
- `MoodsViewModel.kt:5-6` — `MoodItem`, `SectionUi` → ada di
  `data/MusicRepository.kt:156` (`MoodItem`) dan `:176` (`SectionUi`).
- `MoodsScreen.kt:24-25` — `MoodItem`, `MusicItem` → keduanya ada.
- Dependensi pihak ketiga di `app/build.gradle.kts` cocok dengan pemakaian:
  `coil3.compose.AsyncImage` → `coil-compose:3.0.4` (baris 78);
  `collectAsStateWithLifecycle` → `lifecycle-runtime-compose:2.8.7` (baris 77);
  `viewModel`/`viewModelFactory`/`initializer` → `lifecycle-viewmodel-compose:2.8.7`
  (baris 76); `NavHost`/`composable`/`navArgument` → `navigation-compose:2.8.4`.

### 2.2 `repository.detail` — semua method & pemetaan field ada

| Panggilan UI Detail | Deklarasi interface | Implementasi `RustMusicRepository` | Method bridge UniFFI |
|---|---|---|---|
| `repository.artist(id)` — `ArtistViewModel.kt:64` | `MusicRepository.kt:160` | `MusicRepository.kt:201-202` | `musictoday_core.kt:1483` (+ impl `:1674`) |
| `repository.album(id)` — `AlbumViewModel.kt:51` | `MusicRepository.kt:159` | `MusicRepository.kt:199-200` | `musictoday_core.kt:1478` (+ impl `:1658`) |
| `repository.playlist(id)` — `PlaylistViewModel.kt:51` | `MusicRepository.kt:161` | `MusicRepository.kt:203-204` | `musictoday_core.kt:1541` (+ impl `:1841`) |
| `repository.moods()` — `MoodsViewModel.kt:56` | `MusicRepository.kt:162` | `MusicRepository.kt:205-210` | `musictoday_core.kt:1536` (+ impl `:1825`) |
| `repository.mood(id)` — `MoodsViewModel.kt:77` | `MusicRepository.kt:163` | `MusicRepository.kt:211-215` | `musictoday_core.kt:1531` `mood(params, browseId?)` (+ impl `:1809`) |

Pemetaan record bridge → model UI terverifikasi field per field
(`MusicRepository.kt:232-264`):

- `BridgeAlbumDetail.toUi()` (`:232`): `year: UInt? → Int?` (`year?.toInt()`),
  `trackCount: UInt? → Int` (`?: tracks.size`), `artists: List<ArtistRef> → List<String>`
  (`.map { it.name }`) — `ArtistRef.name: String` ada (`musictoday_core.kt:2122`).
- `BridgeArtistDetail.toUi()` (`:245`): `sections: List<Section> → List<ArtistSection>`
  (`ArtistSection(it.title, it.items)`) — `Section.title: String`,
  `Section.items: List<MusicItem>` ada (`musictoday_core.kt`, `data class Section`).
- `BridgePlaylistDetail.toUi()` (`:253`): sama seperti album; `author: String?`,
  `year`, `trackCount`, `duration`, `description`, `thumbnails`, `tracks` semua ada
  di record bridge (`musictoday_core.kt:2608`).
- `moods()` (`:206-209`): `MoodsResponse.moods: List<Mood>` → `MoodItem(id = it.params,
  title = it.name, thumbnails = emptyList())` — `Mood.params` dan `Mood.name` ada
  (`musictoday_core.kt:2441`).
- `mood(id)` (`:213`): `bridge.mood(id, null)` — argumen kedua `browseId: String?`
  cocok dengan tanda tangan bridge; `.sections.map { SectionUi(it.title, it.items) }`
  cocok dengan `SectionUi(title, items)` (`MusicRepository.kt:176`).

Pemakaian field model UI di Screen terverifikasi:

- `ArtistScreen.kt:71` `item.title`, `:88` `item.subtitle` (`String?`),
  `item.artists.joinToString(", ") { it.name }` (`List<ArtistRef>`, `name: String`),
  `item.durationSeconds` (`ULong?`) → `formatDurationSeconds(ULong?)` (`:48-53`,
  `seconds.toLong()` valid untuk durasi lagu).
- `AlbumScreen.kt:62` `album.thumbnails`, `:67` `album.artists.joinToString(", ")`
  (`List<String>` — tanpa lambda, benar), `:75` `album.year?.let { it.toString() }`
  (`Int?`), `:76` `album.trackCount` (`Int`), `:103`
  `track.index?.toInt()?.plus(1)` (`MusicItem.index: UInt?`, `musictoday_core.kt:2521`).
- `PlaylistScreen.kt` — pola identik album; `playlist.author: String?` (`:71`),
  `playlist.year`/`trackCount`/`duration`/`description` semua cocok.
- `ArtistDetail` (`MusicRepository.kt:118-125`): `name`, `description: String?`,
  `subscribers: String?`, `thumbnails`, `sections` — semua dipakai di
  `ArtistScreen.kt:200-221` sesuai tipenya.

### 2.3 Queue — `artistSongQueue`, `setQueue`, `toQueueTrack`

- `artistSongQueue(artist)` didefinisikan `ArtistViewModel.kt:36-37`:
  `songQueueTracks(artist.sections.flatMap { it.items })` — `sections: List<ArtistSection>`,
  `flatMap` menghasilkan `List<MusicItem>`, cocok dengan parameter
  `songQueueTracks(items: List<MusicItem>)` (`PlayerViewModel.kt:76-77`).
- `songQueueTracks` memfilter `isSongItem` (`PlayerViewModel.kt:60-61`) lalu
  `.map { it.toQueueTrack() }`; `toQueueTrack()` (`:63-69`) memakai
  `id`, `title`, `artists.joinToString(", ") { it.name }`,
  `durationSeconds?.toLong()` (`ULong? → Long?`), dan
  `com.musictoday.data.smallThumbnail()?.url` — semua field ada.
- `QueueTrack(id, title, artist, durationSeconds: Long?, coverUrl: String?)`
  (`PlayerViewModel.kt:50-57`) cocok dengan pemakaian di `ArtistScreen.kt:196`
  (`val queue = artistSongQueue(artist)`) dan `Album/PlaylistScreen.kt:53`
  (`album.tracks.map { it.toQueueTrack() }`).
- `setQueue` TIDAK pernah dipanggil langsung dari UI Detail — dan itu sesuai desain:
  `grep -rn "setQueue" app/src/main/java/com/musictoday/ui/detail/` menghasilkan
  0 baris di luar komentar. Jalurnya tidak langsung:
  `PlayerRepository.setQueue(ids: List<String>, startIndex: Int = 0)`
  (`player/PlayerRepository.kt:417`) ← `PlayerViewModel.setQueue` (`:633-634`) dan
  `playQueue` (`:650`) ← `PlayerViewModel` init memakai `initialQueue`
  (`PlayerViewModel.kt:243`) ← `PendingQueueState.take()` di `NavGraph.kt:270-271`
  ← `pendingQueue.set(tracks, index)` di `onPlaySong` (`NavGraph.kt:181-193`).
  `onSongFromList` (`NavGraph.kt:195-201`) dipakai sebagai `onItemClick` oleh
  `ArtistScreen` (`NavGraph.kt:251`) dan sebagai `onPlaySong` oleh
  `AlbumScreen` (`:264`) / `PlaylistScreen` (`:277`). Tanda tangan callback cocok:
  `ArtistScreen.onItemClick: (MusicItem, List<QueueTrack>) -> Unit` vs
  `onSongFromList: (MusicItem, List<QueueTrack>) -> Unit`;
  `Album/PlaylistScreen.onPlaySong: (List<QueueTrack>, Int) -> Unit` vs
  `onPlaySong: (List<QueueTrack>, Int) -> Unit`.
- Fallback bila lagu tidak ada di antrean sudah ada: `NavGraph.kt:197`
  `else onPlaySong(listOf(item.toQueueTrack()), 0)` (bila
  `queue.indexOfFirst { it.id == item.id }` mengembalikan `-1`).

### 2.4 Navigasi — rute detail cocok dengan `NavGraph`

- `Routes.ARTIST = "artist/{id}"`, `ALBUM = "album/{id}"`, `PLAYLIST = "playlist/{id}"`
  (`NavGraph.kt:87-89`); builder `artist(id) = "artist/$id"` dst. (`:94-96`).
- Destinasi terdaftar: `composable(Routes.ARTIST)` (`:243`),
  `composable(Routes.ALBUM)` (`:256`), `composable(Routes.PLAYLIST)` (`:269`).
- Pengambilan argumen cocok: `backStackEntry.arguments?.getString("id").orEmpty()`
  (`:244`, `:257`, `:270`) → diteruskan posisi ke-2 ke konstruktor
  `ArtistViewModel(repository, id)` (`:247`), `AlbumViewModel(repository, id)` (`:260`),
  `PlaylistViewModel(repository, id)` (`:273`) — cocok dengan konstruktor
  `(repository: MusicRepository, artistId/albumId/playlistId: String,
  dispatcher: CoroutineDispatcher = Dispatchers.IO)`.
- `routeForItem` (`NavGraph.kt:101-106`) memetakan `"artist"/"album"/"playlist"` ke
  rute detail, sisanya ke player — konsisten dengan `isSongItem`
  (`PlayerViewModel.kt:60-61`) yang memakai daftar pengecualian yang sama.
- `RoutesTest.kt:56-58, 86-89` mengunci string rute detail (`"artist/UC123"`,
  `"album/MPRE456"`, `"playlist/PL789"`) — konsisten dengan builder.
- `when (val s = state)` di `ArtistScreen.kt:191-194`, `AlbumScreen.kt:44-47`,
  `PlaylistScreen.kt:44-47` mencakup keempat cabang sealed interface
  (`Loading`/`Success`/`Error`/`Empty`) — exhaustive, tidak ada cabang hilang.

### 2.5 Tes unit detail — konstruktor & fake cocok (belum dieksekusi)

- `AlbumViewModelTest.kt:98-99, 131, 158`, `ArtistViewModelTest.kt:117-118, 177`,
  `PlaylistViewModelTest.kt`, `MoodsViewModelTest.kt:103-165` memanggil konstruktor
  dengan urutan argumen yang sama dengan definisi main.
- Fake `MusicRepository` di tiap file tes meng-override semua method abstrak
  (`home`, `search`, `audio`, `album`, `artist`, `playlist`, `moods`, `mood`,
  `lyrics` — mis. `AlbumViewModelTest.kt:37-57`); `explore()`/`charts()`/
  `isFallbackActive()` tidak wajib di-override karena punya implementasi default
  (`MusicRepository.kt:153-154, 172`).
- **Tetap belum terbukti:** 0 dari 353 `@Test` pernah dieksekusi (Gradle diblokir).
  Audit ini tidak menggantikan eksekusi tes.

---

## 3. Temuan kategori (b) — kemungkinan error / gagal fungsi

### B1. Moods tidak terjangkau sama sekali — fitur mati (bukan error kompilasi)

**Bukti:**

- `grep -rn "MoodsScreen\|MoodsViewModel" app/src --include="*.kt"` di luar
  `ui/detail/Moods*.kt` sendiri menghasilkan **0 baris** — tidak ada satu pun
  pemanggil.
- `grep -rn "Moods\|MOODS" app/src/main/java/com/musictoday/ui/navigation/NavGraph.kt
  app/src/main/java/com/musictoday/MainActivity.kt` menghasilkan **0 baris**.
- `Routes` (`NavGraph.kt:83-99`) hanya berisi `HOME`, `SEARCH`, `LIBRARY`,
  `ARTIST`, `ALBUM`, `PLAYLIST`, `PLAYER`, `LYRICS` — tidak ada `MOODS`.
- `MainActivity.kt:251-296` — navigasi bawah hanya Beranda / Cari / Library.
- `grep -rn "Moods\|moods" ui/home/ ui/search/ ui/library/ MainActivity.kt`
  menghasilkan **0 baris** — tidak ada tautan dari layar mana pun.

**Dampak:** `MoodsScreen.kt` (161 baris) + `MoodsViewModel.kt` (106 baris) +
12 `@Test` di `MoodsViewModelTest.kt` adalah kode mati: kode kompilasi, tetapi
pengguna tidak pernah bisa membuka layar Mood & Genre. `repository.moods()` /
`repository.mood()` hanya dipakai ViewModel yang tidak pernah dibuat.
**Perbaikan:** tambahkan rute `MOODS = "moods"` + destinasi `composable` di
`NavGraph.kt` dan titik masuk (navigasi bawah / Home), atau hapus fitur ini
secara sadar bila memang ditunda.

### B2. ID detail tidak di-encode; destinasi detail tanpa `navArgument`

**Bukti:**

- `NavGraph.kt:94-96` — `fun artist(id: String) = "artist/$id"` (mentah, tanpa
  `Uri.encode`); sama untuk `album` (`:95`) dan `playlist` (`:96`). Bandingkan
  `player()` (`:100-102`) dan `lyrics()` (`:106-108`) yang **meng-encode**
  argumennya, dengan komentar eksplisit "bisa mengandung '/', '&', spasi".
- `NavGraph.kt:243, 256, 269` — `composable(Routes.ARTIST/ALBUM/PLAYLIST)` tanpa
  parameter `arguments = listOf(navArgument("id") { ... })`, berbeda dengan
  destinasi `PLAYER` (`:283-293`) dan `LYRICS` (`:331-340`) yang mendeklarasikan
  argumennya.

**Dampak (runtime, probabilitas rendah):** ID berisi `/` (atau `?`/`&`) akan
memecah parsing rute — navigasi gagal / `id` terpotong / `orEmpty()` lalu
`repository.artist("")` gagal → layar Error. ID YouTube Music pada umumnya
alfanumerik (`UC…`, `MPRE…`, `PL…`), jadi risiko ini kecil, tetapi
inkonsistensi dengan `player()`/`lyrics()` adalah celah nyata.
**Perbaikan:** `Uri.encode(id)` di ketiga builder + `navArgument("id")
{ type = NavType.StringType }` di ketiga destinasi (pola yang sama dengan
`PLAYER`).

### B3. `MoodsViewModel.retry()` berpacu (race) antara dua coroutine

**Bukti** — `MoodsViewModel.kt:95-101`:

```kotlin
fun retry() {
    val selected = _uiState.value.selectedMood
    loadMoods()          // scope.launch { ... _uiState.update { ... } }
    if (selected != null) {
        selectMood(selected)  // scope.launch { ... _uiState.update { ... } }
    }
}
```

`loadMoods()` (`:44-65`) dan `selectMood()` (`:67-90`) masing-masing
`scope.launch` tanpa menunggu satu sama lain. Keduanya menulis `_uiState`
lewat `update {}` (atomik per penulisan, tetapi urutan antar-penulisan tidak
dijamin): `selectMood` mengosongkan `sections` + `error = null` di awal,
sementara `loadMoods` yang gagal belakangan dapat menimpa `error` dengan
pesan daftar-mood padahal `sections` sedang dimuat — atau sebaliknya,
`selectMood` yang gagal belakangan menimpa `error` setelah `loadMoods`
sukses. Hasil akhir tergantung penjadwalan.
**Perbaikan:** gabungkan dalam satu `scope.launch` (muat mood, lalu bila ada
yang terpilih muat sections-nya secara sekuensial).

### B4. Error daftar mood hilang bila daftar sudah terisi dan belum ada mood terpilih

**Bukti** — `MoodsScreen.kt:44-53`:

```kotlin
when {
    state.isLoading -> LoadingState("Memuat mood…")
    state.error != null && state.moods.isEmpty() ->
        ErrorState(state.error!!, onRetry = { viewModel.retry() })
    !state.isLoading && state.error == null && state.moods.isEmpty() ->
        EmptyState("Belum ada mood untuk ditampilkan.")
    else -> MoodsContent(state, viewModel, onItemClick)
}
```

Bila `loadMoods()` gagal **setelah** daftar berhasil dimuat (mis. `retry()`),
`state.error != null` tetapi `state.moods.isNotEmpty()` → jatuh ke
`MoodsContent`, yang hanya menampilkan `error` di dalam blok
`state.selectedMood?.let { ... }` (`MoodsScreen.kt:116-123`). Bila belum ada
mood terpilih, tidak ada banner error sama sekali: kegagalan tidak terlihat
dan tidak ada tombol "Coba lagi" (kecuali pengguna mengetuk sebuah mood dulu).
**Perbaikan:** tampilkan banner error + tombol retry di `MoodsContent` juga
bila `state.error != null` dan `selectedMood == null`.

### B5. Antrean Album/Playlist tidak memfilter item non-lagu

**Bukti:**

- `AlbumScreen.kt:53` — `val tracks = album.tracks.map { it.toQueueTrack() }`;
  `PlaylistScreen.kt:53` — pola identik. Tidak ada filter `isSongItem`.
- Bandingkan `artistSongQueue` (`ArtistViewModel.kt:36-37`) yang memakai
  `songQueueTracks` → `filter(::isSongItem)` (`PlayerViewModel.kt:76-77`),
  dan `HomeScreen.kt:182` / `SearchScreen.kt:146` yang juga memakai
  `songQueueTracks`.

**Dampak (runtime, probabilitas rendah):** bila API mengembalikan item
non-lagu (mis. video) di `tracks` album/playlist, item itu masuk antrean dan
`onPlaySong(tracks, index)` akan mencoba memutarnya (`PlayerViewModel`
memanggil `audio(id)` → gagal → state error player). `AlbumDetail.tracks`
secara kontrak berisi track lagu, jadi kemungkinan kecil — tetapi
inkonsistensi ini mudah diseragamkan: `songQueueTracks(album.tracks)`.
**Catatan:** `AlbumScreen.kt:103` memakai `track.index` untuk nomor urut —
bila suatu saat difilter, indeks tampilan harus tetap memakai `index` dari
`itemsIndexed`, bukan indeks antrean (saat ini sudah benar karena nomor
diambil dari `itemsIndexed(album.tracks)`).

### B6. Antrean sekali-pakai: player yang dibuka bukan dari daftar tidak punya antrean

**Bukti:**

- `PendingQueueState.take()` (`NavGraph.kt:143-149`) mengosongkan antrean
  setelah satu kali ambil; `PlayerViewModel` init hanya mengisi antrean bila
  `initialQueue.isNotEmpty()` (`PlayerViewModel.kt:241-248`).
- `MainActivity.kt:228` — ketuk MiniPlayer bernavigasi langsung
  `Routes.player(songId, nowPlaying.coverUrl)` **tanpa** menyentuh
  `pendingQueue`; begitu pula pemulihan back-stack. Dalam kedua jalur itu
  `take()` mengembalikan daftar kosong → `player.setQueue` tidak dipanggil →
  tombol Berikutnya/Sebelumnya tidak berfungsi sampai pengguna memutar lagu
  dari sebuah daftar.

**Dampak:** bukan crash — `PlayerViewModel` menangani antrean kosong dengan
memuat `songId` saja — tetapi fungsi antrean hilang di jalur tersebut.
**Perbaikan (di luar lingkup Detail, dicatat untuk agen playback):**
simpan antrean terakhir di `PlayerRepository` (bukan hanya titipan sekali
pakai), atau isi ulang antrean dari `trackMeta`/riwayat saat player dibuka
tanpa `initialQueue`.

---

## 4. Catatan kategori (c)

### C1. Tidak ada temuan (a) — ringkasan verifikasi negatif

`grep` untuk pola yang biasanya menandakan error kompilasi di lingkup ini
menghasilkan nihil: tidak ada simbol tak dikenal, tidak ada import tak
ter-resolve, tidak ada ketidakcocokan nama/tipe antar file Detail ↔
`MusicRepository` ↔ `NavGraph` ↔ `PlayerViewModel`. Satu-satunya hal yang
**tidak bisa** diverifikasi tanpa Gradle adalah kompilasi yang sebenarnya
(termasuk KSP Room, Compose compiler, dan eksekusi 353 `@Test`).

### C2. Dua extension `smallThumbnail()` dengan nama sama — resolusi benar, tetapi rapuh

- `MusicItem.smallThumbnail()` di `data/MusicRepository.kt:178` dan
  `List<Thumbnail>.smallThumbnail()` internal di `ui/detail/ArtistScreen.kt:42-45`.
  Keduanya dipakai di file yang sama (`ArtistScreen.kt:71` untuk `MusicItem`,
  `:200` untuk `List<Thumbnail>`) — resolusi overload berdasarkan receiver
  berbeda, jadi kompilasi benar.
- Namun `AlbumScreen.kt:62` dan `PlaylistScreen.kt:62` memakai versi
  `List<Thumbnail>` **tanpa import** — mereka bergantung pada definisi
  `internal` di `ArtistScreen.kt` (satu paket `ui.detail`, satu modul).
  Bila `ArtistScreen.kt` dipindah/diganti nama, kedua layar itu rusak.
  Pertimbangkan memindahkan extension ini ke `data/MusicRepository.kt`
  (di samping versi `MusicItem`) atau ke file util paket `ui.detail` sendiri.

### C3. `repository.song()` tidak ada — bridge punya, repository tidak mengekspos

Bridge UniFFI mengekspos `song(id): SongDetail` (`musictoday_core.kt:1551`,
impl `:1873`; record `SongDetail` ada di file yang sama). Tetapi
`MusicRepository` (`MusicRepository.kt:141-174`) tidak memiliki `song()`, dan
tidak ada kode Detail yang memanggilnya (`grep "SongDetail|\.song("` di luar
binding = 0 baris). Bukan error — Player memakai `audio(id)` — tetapi bila
rencana ada layar detail lagu, perlu model UI `SongDetail` + method repository
baru. Dicatat, bukan diminta diperbaiki di sini.

### C4. ViewModel Detail memakai `CoroutineScope` sendiri, bukan `viewModelScope`

`ArtistViewModel.kt:48`, `AlbumViewModel.kt:44`, `PlaylistViewModel.kt:44`,
`MoodsViewModel.kt:36` — `private val scope = CoroutineScope(SupervisorJob() +
dispatcher)` + `scope.cancel()` di `onCleared()`. Kompilasi benar dan
pembatalan ditangani, tetapi menyimpang dari pola `PlayerViewModel` yang
memakai `viewModelScope`. Risiko: bila ada jalur yang lupa `onCleared`
(mis. ViewModel dipakai di luar `viewModel()`), coroutine bocor. Bukan
temuan kompilasi.

### C5. Komentar/kode kedaluwarsa di `NavGraph.kt`

Header `NavGraph.kt:60-70` masih menyatakan "Tap lagu di section artis …
belum mengisi antrean: ArtistScreen memakai `navigateToItem` lama" — sudah
tidak benar: `ArtistScreen` kini memakai `onSongFromList` (`NavGraph.kt:251`)
yang mengisi antrean F3. Komentar kedaluwarsa dapat menyesatkan agen
berikutnya. Perbaiki komentar, bukan kode.

### C6. Tautan KDoc ke `onSongFromList` tidak ter-resolve penuh

`ArtistScreen.kt:175` dan `ArtistViewModel.kt:33` merujuk
`[onSongFromList] di NavGraph` — itu `val` lokal di dalam fungsi composable
`MusicTodayNavGraph`, bukan simbol top-level, sehingga tautan KDoc tidak
ter-resolve (peringatan Dokka/KDoc, bukan error kompilasi).

### C7. Duplikasi `MusicItemRow` antar paket

`ui/detail/ArtistScreen.kt:56` (`internal`) dan
`ui/search/SearchScreen.kt:186` (publik, paket berbeda) adalah dua definisi
`MusicItemRow` yang berbeda — tidak bentrok karena paket berbeda, tetapi
duplikasi tampilan baris item. Dicatat untuk konsolidasi di masa depan.

### C8. State kosong/error — matriks penanganan (semua ditangani kecuali B4)

| Layar | Loading | Error | Empty | Catatan |
|---|---|---|---|---|
| Artist | `ArtistScreen.kt:192` | `:193` + retry | `:194` — "Belum ada lagu atau album untuk artis ini." | `Empty` bila semua section kosong (`ArtistViewModel.kt:66-71`); section kosong difilter dulu (`:65`) |
| Album | `:45` | `:46` + retry | `:47` — "Album ini belum berisi lagu." | `Empty` bila `tracks.isEmpty()` (`AlbumViewModel.kt:52-53`) |
| Playlist | `:45` | `:46` + retry | `:47` — "Playlist ini belum berisi lagu." | sama (`PlaylistViewModel.kt:52-53`) |
| Moods | `:45` | `:46-47` hanya bila `moods.isEmpty()` | `:48-49` | **celah B4**; error sections ditampilkan inline (`:116-123`); sections kosong → "Tidak ada playlist untuk mood ini." (`:142-150`) |

Catatan perilaku: `ArtistUiState.Success` tetap bisa membawa `queue` kosong
bila semua section berisi item non-lagu — ketuk item non-lagu tetap
bernavigasi ke detailnya (`onSongFromList` → `navigateToItem`), jadi tidak
ada jalan buntu.

### C9. `CancellationException` diteruskan dengan benar

Keempat ViewModel menangkap `CancellationException` lalu `throw e` kembali
(`ArtistViewModel.kt:70-71`, `AlbumViewModel.kt:60-61`,
`PlaylistViewModel.kt:60-61`, `MoodsViewModel.kt:60-61, 81-82`) — pola yang
benar; pembatalan coroutine tidak disalahartikan sebagai error UI.

### C10. Lingkup yang TIDAK diaudit (di luar tugas)

- Isi `PlayerViewModel`/`PlayerRepository` di luar pemakaian queue oleh Detail
  (hanya dibaca seperlunya untuk memverifikasi tanda tangan).
- `Home/Search/LibraryScreen`, `LyricsScreen`, Room, `DownloadWorker`, dan
  binding UniFFI hasil generate (hanya dibaca sebagai referensi tanda tangan).
- Kualitas visual / UX (tombol kembali, ukuran thumbnail, dsb.) — di luar
  tugas audit kompilasi ini.

---

## 5. Daftar periksa akhir (checklist)

- [x] Import hilang/salah: **tidak ada** (§2.1)
- [x] Simbol dirujuk tapi tidak ada: **tidak ada** (§2.2–2.3)
- [x] Ketidakcocokan nama/tipe antar file: **tidak ada** (§2.2–2.4)
- [x] Parameter navigasi vs rute `NavGraph`: **cocok** untuk Artist/Album/
  Playlist (§2.4); Moods **tidak punya rute** (B1); encoding ID inkonsisten (B2)
- [x] State kosong/error: **ditangani** di semua layar Detail (§4-C8),
  kecuali celah B4 pada Moods
- [x] Queue: `artistSongQueue`/`setQueue`/`toQueueTrack` **tanda tangan cocok**,
  jalur tidak langsung via `PendingQueueState` terverifikasi (§2.3);
  inkonsistensi filter (B5) dan antrean sekali-pakai (B6) dicatat
- [ ] Kompilasi Gradle & eksekusi tes: **TIDAK DAPAT diverifikasi** — Gradle
  diblokir total; audit ini statis (baca-saja) dan tidak menggantikannya

## 6. Rekomendasi prioritas untuk koordinator

1. **B1 (tertinggi):** putuskan nasib Moods — beri rute + titik masuk, atau
   hapus sadar. Saat ini 267 baris main + 12 tes adalah kode mati.
2. **B2:** encode ID di `Routes.artist/album/playlist` + `navArgument("id")`
   (perubahan 6 baris di `NavGraph.kt`).
3. **B3 + B4:** perbaiki `MoodsViewModel.retry()` (sekuensial) dan banner error
   di `MoodsScreen` saat `moods` sudah terisi.
4. **B5:** samakan filter antrean Album/Playlist dengan `songQueueTracks`.
5. **C2/C5:** pindahkan helper `List<Thumbnail>.smallThumbnail()` keluar dari
   `ArtistScreen.kt`; perbarui komentar kedaluwarsa `NavGraph.kt:60-70`.
6. **Gate akhir tetap:** `./gradlew test` + build APK — audit statis ini
   menemukan 0 error kompilasi pasti, tetapi **bukan** bukti kompilasi lolos.
