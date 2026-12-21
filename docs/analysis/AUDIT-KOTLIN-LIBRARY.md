# AUDIT KOTLIN — LAPISAN LIBRARY (Worker A7)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
  (`Ledger: diagnosis daemon Gradle 01:09 WIB (0 output, exit 124, approval timeout)`)
- **Tanggal audit:** 2026-12-21 WIB
- **Auditor:** worker A7 (Audit statis Kotlin — Library), tim 50 agent rebuild MusicToday
- **Sifat audit:** baca-saja, statis, **tanpa menjalankan apa pun**. Gradle/gradlew **tidak**
  dijalankan dalam bentuk apa pun, sesuai perintah tugas. Tidak ada kode diubah, tidak ada
  commit. Tidak ada klaim bahwa tes Kotlin lolos — 0 tes Kotlin dieksekusi dalam audit ini.
- **Ruang lingkup:** Room entities/DAO/database (7 tabel + migrasi v1→v2), `LibraryRepository`,
  `LibraryViewModel`/`LibraryScreen`, dan pemakaian playlist/favorit/riwayat/download
  (termasuk `DownloadWorker`, rute `NavGraph`, dan `PlaylistViewModel`/`PlaylistScreen` remote
  sebagai pembanding). File di luar lingkup hanya dibaca sejauh menjadi pemanggil atau
  rujukan simbol.

## Ringkasan eksekutif

| Kategori | Jumlah | Arti |
|---|---|---|
| (a) Pasti error kompilasi | **0** | Tidak ditemukan satu pun import hilang, simbol tak ada, atau ketidakcocokan nama/tipe yang pasti menggagalkan `kotlinc`/KSP. |
| (b) Kemungkinan error | **2** | Satu risiko besar di luar file Library (versi Compose Compiler vs Kotlin — memblokir kompilasi `LibraryScreen.kt`) dan satu titik yang hanya bisa diputuskan oleh KSP Room (`PlaylistSongPair` + `@Embedded`). Keduanya **tidak dapat dibuktikan tanpa build**; Gradle tetap gate penentu. |
| (c) Hanya catatan | **12** | Bukan error kompilasi: migrasi destruktif, transaksi tidak atomik di 2+1 tempat, tanpa foreign key/indeks, wiring playlist lokal mati, perilaku runtime, dan dead code. |

**Vonis:** lapisan Library **siap kompilasi dari sisi kode Kotlin/Room yang tertulis** — semua
simbol, import, nama, dan tipe yang dirujuk antar-file cocok — **dengan satu pengecualian
di tingkat build** (B1) yang, bila benar, menggagalkan kompilasi **semua** file Compose
termasuk `LibraryScreen.kt`, dan satu validasi KSP Room (B2) yang belum bisa dikonfirmasi
statis. Tanpa Gradle, tidak ada vonis "lolos kompilasi" yang bisa diberikan; laporan ini
adalah audit statis, bukan pengganti build.

## File yang diaudit (main)

| File | Baris | Isi |
|---|---|---|
| `app/src/main/java/com/musictoday/data/local/SongEntity.kt` | 65 | `Song`, `SongEntity` (tabel `songs`), `toEntity()`/`toSong()` |
| `app/src/main/java/com/musictoday/data/local/PlaylistEntity.kt` | 46 | `Playlist`, `PlaylistWithSongs`, `PlaylistEntity`, `toPlaylist()` |
| `app/src/main/java/com/musictoday/data/local/PlaylistSongEntity.kt` | 16 | `PlaylistSongEntity` (tabel `playlist_songs`, PK komposit) |
| `app/src/main/java/com/musictoday/data/local/FavoriteEntity.kt` | 14 | `FavoriteEntity` (tabel `favorites`) |
| `app/src/main/java/com/musictoday/data/local/HistoryEntity.kt` | 15 | `HistoryEntity` (tabel `history`) |
| `app/src/main/java/com/musictoday/data/local/DownloadEntity.kt` | 67 | `DownloadStatus`, `Download`, `DownloadEntity`, `toDownload()` |
| `app/src/main/java/com/musictoday/data/local/QueueEntity.kt` | 17 | `QueueEntity` (tabel `queue`) |
| `app/src/main/java/com/musictoday/data/local/MusicDao.kt` | 147 | 7 DAO + `PlaylistSongPair` |
| `app/src/main/java/com/musictoday/data/local/MusicDatabase.kt` | 53 | `@Database` v2, 7 DAO, `getInstance()` |
| `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt` | 137 | 14 fungsi publik, satu-satunya pintu Task 5 ke library lokal |
| `app/src/main/java/com/musictoday/ui/library/LibraryViewModel.kt` | 140 | `LibraryUiState`, `LibraryViewModel`, `LibraryViewModelFactory` |
| `app/src/main/java/com/musictoday/ui/library/LibraryScreen.kt` | 332 | `LibraryScreen` + 6 composable privat + 2 helper privat |

File pembanding/pemanggil yang ikut dibaca: `ui/navigation/NavGraph.kt` (rute `LIBRARY`
baris 230–242, rute `PLAYLIST` 269–280, `Routes` 76–99), `ui/player/PlayerViewModel.kt`
(`QueueTrack` baris 50–56), `ui/detail/PlaylistViewModel.kt` + `PlaylistScreen.kt`
(playlist **remote**), `player/DownloadWorker.kt` (pemakaian `markDownloaded`),
`build.gradle.kts` (root) dan `app/build.gradle.kts` (versi plugin/dependensi).

## Tes yang ikut diperiksa (tidak dieksekusi)

| File tes | `@Test` | Keterangan |
|---|---|---|
| `app/src/test/java/com/musictoday/data/local/EntityTest.kt` | 20 | Tes DAO/entity langsung + pinning test yatim (M9) + M14 |
| `app/src/test/java/com/musictoday/data/local/LibraryTest.kt` | 10 | Tes `LibraryRepository` di DB in-memory |
| `app/src/test/java/com/musictoday/ui/library/LibraryViewModelTest.kt` | 7 | Tes `LibraryViewModel` + DB in-memory |
| **Total lapisan Library** | **37** | Semua konstruktor/panggilan di tes cocok dengan signature main (diperiksa satu per satu, §5). |

---

## (a) Pasti error kompilasi — NIHIL (0 temuan)

Tidak ditemukan error kategori (a). Berikut pemeriksaan yang dilakukan dan hasilnya —
tiap baris di bawah adalah klaim yang **sudah** dibuktikan dengan `grep` + baca file,
bukan asumsi.

### A.1 Import — semua simbol impor dipakai dan tersedia

- Semua file entity hanya mengimpor yang dipakai: `SongEntity.kt:3–5`
  (`ColumnInfo`, `Entity`, `PrimaryKey` — ketiganya dipakai di baris 30–36);
  `PlaylistEntity.kt:3–4`, `FavoriteEntity.kt:3–4`, `HistoryEntity.kt:3–4`,
  `DownloadEntity.kt:3–4`, `QueueEntity.kt:3–4`, `PlaylistSongEntity.kt:3`
  (`Entity` dipakai di baris 10).
- `MusicDao.kt:3–7`: `Dao`, `Embedded`, `Insert`, `OnConflictStrategy`, `Query` —
  kelimanya dipakai (`@Embedded` di baris 113, sisanya di seluruh DAO).
- `MusicDatabase.kt:3–6`: `Context`, `Database`, `Room`, `RoomDatabase` — dipakai
  baris 4, 12, 45, 28.
- `LibraryRepository.kt:3–4`: `androidx.room.withTransaction` (dipakai baris 40, 64,
  76, 105) dan `java.io.File` (dipakai baris 118). `withTransaction` adalah ekstensi
  dari `room-ktx`, dan dependensinya dideklarasikan di `app/build.gradle.kts`
  (`implementation("androidx.room:room-ktx:$room")`, `room = "2.6.1"`).
- `LibraryViewModel.kt:3–19`: semua impor dipakai — `ViewModel`/`ViewModelProvider`
  (baris 45, 132), `Download`/`LibraryRepository`/`PlaylistWithSongs`/`Song`
  (baris 27–30), `CancellationException` (72, 90, 109), `CoroutineDispatcher`
  (44), `CoroutineScope` (47), `Dispatchers` (44), `SupervisorJob` (47), `cancel`
  (124), `MutableStateFlow`/`StateFlow`/`asStateFlow`/`update` (49–50, 59, 75, 93),
  `launch` (58, 87, 106).
- `LibraryScreen.kt:3–35`: semua impor dipakai — `clickable` (201, 267, 311),
  `Box`/`Column`/`Row`/`Spacer`/`fillMaxSize`/`fillMaxWidth`/`height`/`padding`/
  `size`/`width`, `LazyColumn`/`items`/`itemsIndexed`, `Button`
  (172, error state), `CircularProgressIndicator` (155), `MaterialTheme`, `Text`,
  `TextButton` (94, 328), `Composable`, `getValue` (66), `Alignment`, `Modifier`,
  `ContentScale`, `TextOverflow`, `dp`, `collectAsStateWithLifecycle` (66),
  `coil3.compose.AsyncImage` (207, 274), `Download`/`DownloadStatus`/
  `PlaylistWithSongs`/`Song`, `QueueTrack` (38–45, 83). Dependensi
  `lifecycle-runtime-compose:2.8.7` (penyedia `collectAsStateWithLifecycle`) dan
  `coil-compose:3.0.4` (penyedia `coil3.compose.AsyncImage`) ada di
  `app/build.gradle.kts:76–77, 79`.
- Tidak ada impor ke paket yang tidak ada, tidak ada impor ganda, tidak ada simbol
  yang diimpor tapi tidak didefinisikan di mana pun.

### A.2 Simbol yang dirujuk tapi tidak ada — tidak ada

- `LibraryRepository` merujuk `Song`, `SongEntity`, `FavoriteEntity`,
  `HistoryEntity`, `PlaylistEntity`, `PlaylistSongEntity`, `PlaylistWithSongs`,
  `QueueEntity`, `DownloadEntity`, `DownloadStatus`, `MusicDatabase` — semuanya ada
  di paket yang sama (`com.musictoday.data.local`), tanpa impor tambahan karena
  satu paket.
- `LibraryViewModel` merujuk `LibraryRepository`, `Download`, `PlaylistWithSongs`,
  `Song` — semuanya diimpor (baris 5–8) dan ada.
- `LibraryScreen` merujuk `QueueTrack` dari `com.musictoday.ui.player` — ada di
  `ui/player/PlayerViewModel.kt:50–56` (lihat §A.4).
- Komentar `LibraryViewModel.kt:37` merujuk pola `[com.musictoday.ui.detail.ArtistViewModel]`
  — kelas itu ada (`ui/detail/ArtistViewModel.kt:45`).
- `NavGraph.kt:28–29, 40–42` mengimpor `LibraryRepository`, `MusicDatabase`,
  `LibraryScreen`, `LibraryViewModel`, `LibraryViewModelFactory` — semuanya ada.
- `DownloadWorker.kt:15–20` mengimpor `DownloadEntity`, `DownloadStatus`,
  `LibraryRepository`, `MusicDatabase`, `Song`, `SongEntity` — semuanya ada dan
  dipakai.

### A.3 Ketidakcocokan nama/tipe antar file — tidak ada

- **Konstruktor `Song`**: didefinisikan `SongEntity.kt:12–19`
  (`id: String, title: String, artistName: String, albumName: String,
  durationSeconds: Int, thumbnailUrl: String?`). Semua pemakaian memakai named
  argument yang cocok: `LibraryTest.kt:23–30, 32–38`,
  `LibraryViewModelTest.kt:38–45, 47–53`, `DownloadWorker.kt:339–350`
  (`Song?` di `createRequest`, field dibaca baris 343–347).
- **`Song.toEntity()` / `SongEntity.toSong()`** (`SongEntity.kt:49–65`): memetakan
  keenam field dengan nama dan tipe yang sama; field tambahan entity
  (`artistId`, `albumId`, `explicit`, `plays`, dst.) punya nilai default sehingga
  `toEntity()` kompil. Round-trip dibuktikan di tes
  `EntityTest.kt` (`song_toEntity_toSong_roundTrip`).
- **`Playlist` / `PlaylistEntity.toPlaylist()`** (`PlaylistEntity.kt:9–16, 39–46`):
  keenam field cocok nama dan tipe (`id: Long`, `name: String`,
  `description: String?`, `createdAt: Long`, `updatedAt: Long`,
  `coverImageUrl: String?`).
- **`Download` / `DownloadEntity.toDownload()`** (`DownloadEntity.kt:16–29, 54–67`):
  kedua belas field cocok.
- **`QueueTrack`** (`PlayerViewModel.kt:50–56`): `id: String` wajib, sisanya
  punya default (`title = ""`, `artist = ""`, `durationSeconds: Long? = null`,
  `coverUrl: String? = null`). Maka `QueueTrack(it.songId)` di
  `LibraryScreen.kt:83` kompil (satu argumen posisi = `id`), dan
  `Song.toQueueTrack()` di `LibraryScreen.kt:38–45` kompil
  (`durationSeconds.toLong()` mengubah `Int` → `Long`, `artist = artistName`).
- **Signature repository vs pemanggil**:
  `addFavorite(song: Song)`, `removeFavorite(songId: String)`,
  `isFavorite(songId: String): Boolean`, `getFavorites(): List<Song>`,
  `addHistory(song: Song, playedAt: Long = …)`, `getHistory(limit: Int = 50)`,
  `createPlaylist(name: String): Long`, `addToPlaylist(playlistId: Long, song: Song)`,
  `deletePlaylist(playlistId: Long)`, `getPlaylists(): List<PlaylistWithSongs>`,
  `getQueue(): List<Song>`, `enqueue(song: Song)`, `clearQueue()`,
  `markDownloaded(songId: String, filePath: String)`, `getDownloads(): List<Download>`
  — semua pemakaian di `LibraryViewModel.kt:61–64, 89, 108`, `DownloadWorker.kt:215`,
  dan ketiga file tes memakai argumen/tipe yang cocok, termasuk argumen default
  (`addHistory(songB, playedAt = 1000L)` di `LibraryTest.kt:83–84`,
  `getHistory()` tanpa argumen di `LibraryViewModel.kt:62`).
- **`LibraryViewModel(repository, dispatcher)`**: konstruktor
  (`LibraryViewModel.kt:42–45`) menerima `dispatcher: CoroutineDispatcher =
  Dispatchers.IO`; tes memanggil `LibraryViewModel(repository,
  StandardTestDispatcher(testScheduler))` (`LibraryViewModelTest.kt:71, 79, …`) —
  cocok. `LibraryViewModelFactory` (`LibraryViewModel.kt:130–140`) memanggil
  `LibraryViewModel(repository)` (default dispatcher) dan melempar
  `IllegalArgumentException` untuk kelas lain — kompil, dengan
  `@Suppress("UNCHECKED_CAST")` di baris 133 untuk `as T` (baris 136).
- **`LibraryScreen(viewModel, onSongClick, onPlaylistClick = {}, modifier = …)`**
  (`LibraryScreen.kt:60–65`): `NavGraph.kt:238–241` memanggil dengan
  `viewModel = viewModel, onSongClick = onPlaySong` — `onPlaylistClick` dan
  `modifier` memakai default; `onPlaySong` bertipe
  `(List<QueueTrack>, Int) -> Unit` (`NavGraph.kt:179`), cocok dengan
  `onSongClick: (List<QueueTrack>, Int) -> Unit`.
- **`MusicDatabase`**: 7 entity di `@Database` (baris 13–21) semuanya ada;
  7 fungsi DAO abstrak (baris 29–35) mengembalikan tipe DAO yang ada di
  `MusicDao.kt`; `getInstance(context: Context)` (baris 43–51) memakai
  `Room.databaseBuilder(…, MusicDatabase::class.java, DATABASE_NAME)` dengan
  benar. `MusicDatabase.getInstance(context)` dipanggil di `NavGraph.kt:233`
  dan `MusicTodayApp.kt:101` dengan `Context` — cocok.

### A.4 Anotasi Room dan query SQL — kolom/tabel yang dirujuk semuanya ada

Diperiksa tiap `@Query` terhadap kolom entity (nama kolom SQL memperhatikan
`@ColumnInfo(name = "artist")`/`(name = "album")` di `SongEntity.kt:34, 36`):

| DAO / fungsi | Query | Kolom/tabel dirujuk | Status |
|---|---|---|---|
| `SongDao.getById` (`MusicDao.kt:18`) | `SELECT * FROM songs WHERE id = :songId` | `songs.id` | ✓ ada (`SongEntity.kt:32`) |
| `SongDao.markDownloaded` (21–25) | `UPDATE songs SET downloadedPath, isDownloaded, downloadedAt WHERE id` | `downloadedPath` (42), `isDownloaded` (43), `downloadedAt` (44) | ✓ semua ada |
| `FavoriteDao.delete` (33) | `DELETE FROM favorites WHERE songId` | `favorites.songId` | ✓ (`FavoriteEntity.kt:12`) |
| `FavoriteDao.isFavorite` (36) | `SELECT EXISTS(SELECT 1 FROM favorites WHERE songId)` | `favorites.songId` | ✓ |
| `FavoriteDao.getFavoriteSongs` (39–43) | `JOIN favorites … ORDER BY f.addedAt DESC` | `addedAt` | ✓ (`FavoriteEntity.kt:13`) |
| `HistoryDao.getById` (51) | `SELECT * FROM history WHERE songId` | `history.songId` | ✓ (`HistoryEntity.kt:12`) |
| `HistoryDao.getHistorySongs` (54–58) | `JOIN history … ORDER BY h.playedAt DESC LIMIT :limit` | `playedAt` | ✓ (`HistoryEntity.kt:13`) |
| `PlaylistDao.getAll` (66) | `ORDER BY createdAt DESC` | `playlists.createdAt` | ✓ (`PlaylistEntity.kt:34`) |
| `PlaylistDao.getById`/`delete` (69–73) | `WHERE id = :playlistId` | `playlists.id` | ✓ (31) |
| `PlaylistSongDao.getMaxPosition` (81) | `COALESCE(MAX(position), -1) FROM playlist_songs` | `position` | ✓ (`PlaylistSongEntity.kt:14`) |
| `PlaylistSongDao.getSongsForPlaylist` (84–88) | `JOIN playlist_songs … ORDER BY ps.position ASC` | `position`, `playlistId` | ✓ (12–14) |
| `PlaylistSongDao.delete`/`deleteSongsForPlaylist` (90–95) | `DELETE FROM playlist_songs WHERE playlistId [AND songId]` | `playlistId`, `songId` | ✓ |
| `PlaylistSongDao.getAllSongsByPlaylist` (102–107) | `SELECT ps.playlistId AS playlistId, s.* … ORDER BY ps.playlistId, ps.position` | `playlist_songs.playlistId/position`, `songs.*` | ✓ (lihat B2 untuk catatan `@Embedded`) |
| `QueueDao.getMaxPosition` (121) | `COALESCE(MAX(position), -1) FROM queue` | `queue.position` | ✓ (`QueueEntity.kt:15`) |
| `QueueDao.getQueueSongs` (124–128) | `JOIN queue … ORDER BY q.position ASC` | `position` | ✓ |
| `QueueDao.clear` (130) | `DELETE FROM queue` | — | ✓ |
| `DownloadDao.getBySongId`/`getAll`/`delete` (139–146) | `FROM downloads … ORDER BY startedAt DESC` | `songId`, `startedAt` | ✓ (`DownloadEntity.kt:39, 45`) |

- `@Entity(tableName = …)` ketujuh tabel: `songs`, `playlists`, `playlist_songs`,
  `favorites`, `history`, `downloads`, `queue` — cocok dengan nama yang dipakai
  semua `@Query` dan dengan tes skema `EntityTest.kt:411–431`
  (`semuaTujuhTabel_adaDiSkema`, mengharapkan tepat 7 tabel non-internal).
- `@PrimaryKey`: `SongEntity.id` (32), `FavoriteEntity.songId` (12),
  `HistoryEntity.songId` (12), `DownloadEntity.songId` (39),
  `PlaylistEntity.id` autoGenerate (31), `QueueEntity.id` autoGenerate (13),
  `PlaylistSongEntity` PK komposit `primaryKeys = ["playlistId", "songId"]`
  (baris 10) — semuanya valid Room.
- `@Insert` dengan `OnConflictStrategy.IGNORE` (`insertIfAbsent`, baris 12) dan
  `REPLACE` (baris 15, 30, 48, 63, 78, 118, 136) dipakai pada tipe entity yang
  benar; `@Insert` tanpa strategi (`PlaylistDao.insert`, baris 63) mengembalikan
  `Long` (rowId) — valid, dan dipakai `LibraryRepository.kt:58`.
- `SELECT EXISTS(…)` → `Boolean` (baris 36–37) dan
  `COALESCE(MAX(position), -1)` → `Int` non-null (baris 81–82, 121–122) memakai
  pemetaan Room yang standar; `COALESCE` menjamin tidak null sehingga tipe
  kembali `Int` (bukan `Int?`) konsisten.
- Tidak ada `@Query` yang merujuk kolom `streamUrl`/`streamUrlExpiry` — kolom itu
  sudah dihapus (M14); `grep -rn "streamUrl" app/src/main/java/` hanya menemukan
  komentar di `SongEntity.kt:26–28` dan `MusicDatabase.kt:22–24`.

### A.5 Tes — tidak ada ketidakcocokan signature dengan main

- `LibraryTest.kt:23–38` memakai named argument `Song(...)` yang cocok (§A.3);
  `repository.addHistory(songA, playedAt = 1000L)` (83–84) cocok dengan parameter
  default; `repository.markDownloaded(songA.id, "…/AAA111.opus")` (155) cocok.
- `EntityTest.kt`: `FavoriteEntity(songId = …, addedAt = …)` (183, 185),
  `HistoryEntity(songId = …, playedAt = …)` (196),
  `PlaylistEntity(name = "…")` (300, dan tes `playlistEntity_duaInsert_idBerbeda`),
  `PlaylistSongEntity(playlistId = …, songId = …, position = …)` (280–282, 301–303),
  `QueueEntity(songId = …, position = …)` (333–334),
  `DownloadEntity(songId = …, startedAt = …, status = …, …)` (361–373, 387–399)
  — semuanya memakai nama parameter yang ada.
- `EntityTest.kt:173–175` (`getAnnotation(Database::class.java)?.version`,
  `assertEquals(2, …)`) kompil: `version` bertipe `Int`, hasil nullable
  diselesaikan ke overload `assertEquals(Object, Object)` JUnit.
- `LibraryViewModelTest.kt:160–176` (`init_gagalMemuat_errorBukanCrash`):
  membangun DB in-memory lalu `closedDb.close()` sebelum membuat ViewModel —
  kompil; perilaku runtime-nya ditangkap `catch (e: Exception)` di
  `LibraryViewModel.kt:74–81` (bukan crash).

---

## (b) Kemungkinan error — 2 temuan

### B1 — Compose Compiler 1.5.15 dipasangkan dengan Kotlin 2.1.0; plugin Compose Kotlin 2.x tidak diterapkan

**Bukti grep:**

```text
build.gradle.kts:4:    id("org.jetbrains.kotlin.android") version "2.1.0" apply false
app/build.gradle.kts:47:        compose = true
app/build.gradle.kts:51:        kotlinCompilerExtensionVersion = "1.5.15"
```

```text
$ grep -rn "org.jetbrains.kotlin.plugin.compose\|plugin.compose" \
    build.gradle.kts app/build.gradle.kts settings.gradle.kts
(tidak ada hasil — plugin Compose tidak diterapkan di mana pun)
```

**Mengapa ini kemungkinan error kompilasi (bukan pasti):** menurut tabel
kompatibilitas resmi Android Developers ("Compose to Kotlin Compatibility Map",
https://developer.android.com/jetpack/androidx/releases/compose-kotlin),
Compose Compiler **1.5.15 menargetkan Kotlin 1.9.25**, dan untuk Kotlin **2.0.0+**
cara yang didukung adalah plugin Compose Compiler Gradle
(`org.jetbrains.kotlin.plugin.compose`), bukan `kotlinCompilerExtensionVersion`
manual. Repo memakai Kotlin **2.1.0** dengan `kotlinCompilerExtensionVersion =
"1.5.15"` gaya Kotlin 1.x. Ketidakcocokan ini adalah pola yang lazimnya
menghasilkan error build `This version (1.5.15) of the Compose Compiler requires
Kotlin version 1.9.25` — tetapi audit ini **tidak menjalankan build**, jadi
status pastinya belum terbukti di repo ini.

**Dampak pada lingkup audit:** bila B1 benar, **semua** file `@Composable`
gagal kompilasi, termasuk `LibraryScreen.kt` (dan `PlaylistScreen.kt`,
`PlayerScreen.kt`, dst. — masalah tingkat proyek, bukan spesifik Library).
File non-Compose lapisan Library (`data/local/*`, `LibraryViewModel.kt`)
tidak terkena B1. Perbaikan berada di luar kewenangan audit baca-saja ini
(mengubah `app/build.gradle.kts` / menerapkan plugin Compose) dan diserahkan
ke koordinator; **jangan** jadikan B1 alasan untuk mengklaim file Library
"pasti gagal" sebelum gate Gradle membuktikannya.

### B2 — `PlaylistSongPair`: satu-satunya pemetaan `@Embedded` + `SELECT` campuran; hanya KSP Room yang bisa memutuskannya

**Bukti grep:**

```text
app/src/main/java/com/musictoday/data/local/MusicDao.kt:102-107:
    @Query(
        "SELECT ps.playlistId AS playlistId, s.* FROM playlist_songs ps " +
            "INNER JOIN songs s ON s.id = ps.songId " +
            "ORDER BY ps.playlistId, ps.position ASC",
    )
    suspend fun getAllSongsByPlaylist(): List<PlaylistSongPair>

app/src/main/java/com/musictoday/data/local/MusicDao.kt:110-114:
    /** Satu baris hasil JOIN playlist_songs × songs (untuk M10). */
    data class PlaylistSongPair(
        val playlistId: Long,
        @Embedded val song: SongEntity,
    )
```

**Mengapa ini kemungkinan error (bukan pasti):** secara statis, pemetaan ini
*terlihat* benar — `s.*` memasok semua kolom `SongEntity` (termasuk kolom
`artist`/`album` hasil `@ColumnInfo` di `SongEntity.kt:34, 36`), `playlistId`
bukan kolom `songs` sehingga tidak ada tabrakan nama, dan `PlaylistSongPair`
hanya dipakai di `MusicDao.kt:107` + `LibraryRepository.kt:88–89`
(`.groupBy({ it.playlistId }, { it.song.toSong() })`). Namun validasi
pemetaan hasil query ke POJO + `@Embedded` dilakukan oleh **KSP Room pada
saat kompilasi** (aturan kolom tak terpakai / kolom hilang / ambiguitas),
dan aturan itu tidak dapat dibuktikan hanya dengan `grep`. Risiko dinilai
**rendah** (tidak ada kolom ganda, `s.*` lengkap), tetapi B2 adalah
satu-satunya konstruksi Room di lapisan ini yang sensitif terhadap KSP —
bersama pemetaan `SELECT EXISTS(…) → Boolean` (`MusicDao.kt:36–37`) dan
`COALESCE(MAX(…), -1) → Int` (`MusicDao.kt:81–82, 121–122`), yang juga
standar namun sama-sama baru terverifikasi saat KSP berjalan. Bila KSP
menolak B2, `getPlaylists()` (`LibraryRepository.kt:82–96`) ikut gagal
kompilasi; bila KSP menerima, tidak ada yang perlu diubah.

---

## (c) Hanya catatan — 12 temuan (bukan error kompilasi)

### C1 — "Migrasi v1→v2" tidak ada: tidak ada objek `Migration(1, 2)`, upgrade mengandalkan `fallbackToDestructiveMigration()`

```text
app/src/main/java/com/musictoday/data/local/MusicDatabase.kt:22-25:
    // v2 (putaran revisi 2, M14): kolom streamUrl/streamUrlExpiry dihapus
    // dari SongEntity. Belum ada rilis ke pengguna, jadi migrasi destruktif
    // di getInstance() cukup — tidak ada DB produksi yang perlu diselamatkan.
    version = 2,
app/src/main/java/com/musictoday/data/local/MusicDatabase.kt:49:
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
$ grep -rn "Migration" app/src/main/java/   → tidak ada hasil di main
```

Versi naik 1→2 (M14) tetapi tidak ada `Migration(1, 2)` di mana pun; DB v1 yang
sudah ada di perangkat akan **dihapus total dan dibuat ulang v2** saat
`getInstance()` dipanggil. Itu konsisten dengan komentar ("belum ada rilis"),
dan tes in-memory tidak menguji migrasi (DB in-memory selalu dibuat segar di
v2; `EntityTest.kt:168–176` hanya meng-assert angka `version == 2`). Catatan:
bila nanti ada rilis, pola ini harus diganti migrasi nyata; proposal
`Migration(2, 3)` di `docs/analysis/fixes/room-foreign-keys-indices.md:135`
menunjukkan arah yang sama. Bukan error kompilasi.

### C2 — Transaksi tidak atomik di 3 tempat (di luar 4 yang sudah dibungkus `withTransaction`)

Yang **sudah** atomik (benar): `addHistory` (`LibraryRepository.kt:40–50`,
baca `playCount` + upsert), `addToPlaylist` (64–70, `getMaxPosition()+1` +
insert), `deletePlaylist` (76–79), `enqueue` (105–109). Yang **belum**:

| Fungsi | Bukti | Risiko runtime |
|---|---|---|
| `addFavorite` (`LibraryRepository.kt:18–21`) | `insertIfAbsent` (19) lalu `favoriteDao().insert` (20) **tanpa** `withTransaction` | Gagal/crash di antara keduanya → baris `songs` tanpa baris `favorites` (atau sebaliknya bila dibalik). Dua panggilan bersamaan aman dari duplikat (PK `songId`, `REPLACE`), tetapi bukan satu transaksi. |
| `markDownloaded` (`LibraryRepository.kt:116–132`) | `getBySongId` (120) → `upsert` download (121–130) → `songDao().markDownloaded` (131) **tanpa** `withTransaction` | Dua `markDownloaded` bersamaan bisa membaca `existing` yang sama lalu saling menimpa; gagal di tengah → status `downloads` COMPLETED sementara `songs.isDownloaded` masih false (atau sebaliknya). |
| `getPlaylists` (`LibraryRepository.kt:87–89`) | `getAll()` (87) lalu `getAllSongsByPlaylist()` (88) **tanpa** transaksi/snapshot | Playlist yang dibuat/dihapus di antara kedua query menghasilkan tampilan sesaat yang tidak konsisten (playlist tanpa lagu / lagu yatim yang terabaikan). |
| `LibraryViewModel.refresh()` (`LibraryViewModel.kt:61–64`) | 4 `get…()` berurutan tanpa transaksi | Snapshot UI bisa mencampur keadaan sebelum/sesudah satu perubahan; hanya soal konsistensi tampilan, bukan korupsi data. |

Tidak satu pun di atas menggagalkan kompilasi; semuanya soal atomisitas runtime.

### C3 — Tanpa foreign key dan tanpa indeks di semua kolom referensi

```text
$ grep -rn "ForeignKey\|indices\|Index(" app/src/main/java/com/musictoday/data/local/
(tidak ada hasil)
```

`PlaylistSongEntity` (`PlaylistSongEntity.kt:10–16`), `FavoriteEntity`,
`HistoryEntity`, `DownloadEntity`, `QueueEntity` merujuk `songId`/`playlistId`
tanpa `@ForeignKey` dan tanpa `indices`. Konsekuensi yang sudah didokumentasikan
sendiri oleh repo: pinning test
`EntityTest.kt:290–313`
(`playlistSongEntity_hapusPlaylistLangsung_meninggalkanYatim_dokumentasiM9`)
membuktikan `PlaylistDao.delete()` langsung meninggalkan baris yatim di
`playlist_songs` — yang menutupinya hanya `LibraryRepository.deletePlaylist`
(`LibraryRepository.kt:73–80`) yang menghapus anak dulu secara manual. Proposal
perbaikan sudah ada di `docs/analysis/fixes/room-foreign-keys-indices.md`
(FK + cascade + indeks → versi naik ke v3). Bukan error kompilasi; Room tidak
mewajibkan FK/indeks.

### C4 — Wiring playlist lokal mati: tap playlist di Library tidak ke mana-mana; tidak ada UI buat playlist

```text
app/src/main/java/com/musictoday/ui/library/LibraryScreen.kt:63:
    onPlaylistClick: (Long) -> Unit = {},
app/src/main/java/com/musictoday/ui/navigation/NavGraph.kt:238-241:
            LibraryScreen(
                viewModel = viewModel,
                onSongClick = onPlaySong,
            )
$ grep -rn "onPlaylistClick" app/src/main/java/ app/src/test/java/
→ hanya LibraryScreen.kt:63 (parameter) dan :127 (pemakaian)
$ grep -rn "createPlaylist\|addToPlaylist" app/src/main/java/com/musictoday/ui/
→ tidak ada hasil (hanya tes yang memanggil)
```

`NavGraph` tidak meneruskan `onPlaylistClick`, jadi default `{}` dipakai dan
tap baris playlist (`LibraryScreen.kt:127`) tidak melakukan apa pun. Selain
itu tidak ada rute untuk **detail playlist lokal**: satu-satunya rute
`PLAYLIST` (`NavGraph.kt:82, 88, 269–280`) memakai `PlaylistViewModel`
**remote** (`ui/detail/PlaylistViewModel.kt:32–36` — `MusicRepository` +
`playlistId: String`), sementara playlist lokal ber-id `Long` dan datanya
dari Room. Akibatnya `createPlaylist`/`addToPlaylist`
(`LibraryRepository.kt:57–59, 61–71`) tidak dapat dipanggil dari UI mana pun —
fitur "buat playlist" hanya hidup di tes. Ini celah fungsional/wiring, bukan
error kompilasi (default `{}` membuat kode kompil).

### C5 — `markDownloaded` tidak memastikan baris `songs` ada (inkonsisten dengan fungsi lain)

`addFavorite`/`addHistory`/`addToPlaylist`/`enqueue` selalu
`insertIfAbsent(song.toEntity())` dulu (`LibraryRepository.kt:19, 41, 65, 106`)
— komentar di baris 11–14 menyatakan itu kontrak agar join DAO tidak
kehilangan baris. `markDownloaded` (`LibraryRepository.kt:116–132`) adalah
satu-satunya penulis yang **tidak** melakukannya: `songDao().markDownloaded`
adalah `UPDATE … WHERE id = :songId` (`MusicDao.kt:21–25`) yang diam-diam
mengenai **0 baris** bila lagu belum ada di `songs`. Mitigasi ada di luar
repository — `DownloadWorker.kt:91–108` (perbaikan I9) `insertIfAbsent`
sebelum memanggil `markDownloaded` (baris 215), tetapi hanya bila metadata
lagu tersedia (`songTitle != null`); bila `song == null` di
`DownloadWorker.createRequest` (baris 339, `song: Song? = null`), worker
tetap jalan dan badge "terunduh" di `songs` tidak muncul. Tes
`LibraryTest.kt:154–163` (`markDownloaded_thenGetDownloads`) justru
membuktikan separuhnya: baris `downloads` tetap terbentuk tanpa baris
`songs`. Bukan error kompilasi; rekomendasi: `insertIfAbsent` minimal
(atau `UPDATE` yang mengembalikan jumlah baris) di `markDownloaded`.

### C6 — Dead code: DAO yang tidak pernah dipanggil dari main

- `DownloadDao.delete` (`MusicDao.kt:145–146`): `grep` tidak menemukan pemanggil
  di `app/src/main/java/` maupun tes.
- `SongDao.upsert` (`MusicDao.kt:15–16`), `PlaylistDao.getById` (69–70),
  `PlaylistSongDao.getSongsForPlaylist` (84–88): hanya dipakai tes
  (`EntityTest.kt`, `LibraryTest.kt:122`).
- `PlaylistDao.delete` (72–73) hanya dipakai lewat `LibraryRepository`
  dan tes pinning yatim (C3).
Semua kompil; hanya beban pemeliharaan dan permukaan API yang lebih besar
dari yang dipakai.

### C7 — `LibraryViewModel` memakai `CoroutineScope` sendiri, bukan `viewModelScope`

`LibraryViewModel.kt:47` (`CoroutineScope(SupervisorJob() + dispatcher)`) +
`onCleared()` membatalkan scope (123–126). Pola ini disengaja (komentar
baris 37–39: mengikuti `ArtistViewModel`, dispatcher bisa di-inject untuk tes
tanpa `Dispatchers.setMain`) dan kompil. Catatan: `LibraryViewModelFactory`
(130–140) **tidak** meneruskan dispatcher — produksi selalu memakai
`Dispatchers.IO` (baris 44); tes mengonstruksi ViewModel langsung, jadi tidak
ada yang rusak. Bukan error.

### C8 — Posisi playlist/antrean tidak dinormalisasi; tambah-ulang lagu yang sama memindahkannya ke akhir

- `addToPlaylist` memakai `REPLACE` pada PK komposit (`MusicDao.kt:78–79` +
  `LibraryRepository.kt:66–69`): menambah lagu yang sudah ada menimpa barisnya
  dengan `position = max+1` (pindah ke akhir) — perilaku yang masuk akal, tapi
  tidak dinyatakan di kontrak.
- `PlaylistSongDao.delete` (`MusicDao.kt:90–91`) menghapus satu lagu tanpa
  menormalisasi `position` lagu lain — celah angka posisi bisa muncul
  (tidak berpengaruh ke urutan tampil karena `ORDER BY position ASC`, tapi
  `getMaxPosition` terus membesar).
- `QueueDao.insert` mengembalikan `Unit` (`MusicDao.kt:118–119`), bukan rowId —
  sudah dicatat di komentar tes `EntityTest.kt:330–332`. Bukan error.

### C9 — `PlaylistEntity.updatedAt` tidak pernah diperbarui

`PlaylistEntity.kt:35` (`updatedAt: Long = System.currentTimeMillis()`) hanya
diisi saat konstruksi; tidak ada `@Query UPDATE playlists SET updatedAt …`
di `MusicDao.kt`, dan tidak ada pemanggil yang mengubahnya. Kolom ada,
nilainya selalu sama dengan `createdAt` untuk playlist yang dibuat lewat
`createPlaylist` (`LibraryRepository.kt:57–59`). Bukan error kompilasi.

### C10 — Baris unduhan menampilkan `songId` mentah (model `Download` tanpa judul/artis)

`Download` (`DownloadEntity.kt:16–29`) tidak menyimpan judul/artis; komentar
`LibraryScreen.kt:53–54, 255–259` sudah mendokumentasikan ini, dan
`LibraryDownloadRow` menampilkan `download.songId` sebagai teks utama
(baris 285). Antrean unduhan dibangun sebagai `QueueTrack(it.songId)` saja
(baris 83) — metadata dimuat pemutar lewat `audio()` (jalur 2 panggilan,
N9). Bukan error; catatan UX yang sudah dikenal repo.

### C11 — `exportSchema = false` — tidak ada jejak skema untuk verifikasi migrasi

`MusicDatabase.kt:26` (`exportSchema = false`). Konsekuensi: tidak ada file
JSON skema Room yang bisa dibandingkan antar versi — sejalan dengan C1
(migrasi destruktif, bukan migrasi nyata). Bukan error kompilasi.

### C12 — Dua definisi `toQueueTrack` berbeda receiver (bukan konflik, tapi rawan salah baca)

- `LibraryScreen.kt:38–45`: `private fun Song.toQueueTrack()` (receiver
  `com.musictoday.data.local.Song`).
- `PlayerViewModel.kt:63`: `fun MusicItem.toQueueTrack()` (receiver UniFFI
  `MusicItem`, diimpor `PlaylistScreen.kt` dari `ui.player`).
Keduanya kompil tanpa konflik karena receiver berbeda dan yang pertama
`private` di file-nya. Dicatat karena reviewer/agen lain mudah salah sangka
ada duplikasi.

---

## Pemeriksaan silang yang dilakukan (metode)

1. **Baca penuh** 12 file main lingkup + 3 file tes + 4 file pembanding/pemanggil
   (daftar di atas); hitung `@Test` dengan `grep -c "@Test"`.
2. **Cocokkan tiap import** terhadap pemakaian di file yang sama
   (`grep -n "import "` per file, disilangkan dengan isi file).
3. **Cocokkan tiap simbol lintas file** (`grep -rn` untuk `LibraryRepository`,
   `LibraryViewModel`, `LibraryScreen`, `MusicDatabase`, `PlaylistSongPair`,
   `QueueTrack`, `onPlaylistClick`, `createPlaylist`, `addToPlaylist`,
   `ForeignKey`, `Migration`, `streamUrl`, `plugin.compose`).
4. **Validasi tiap `@Query`** terhadap kolom entity (tabel §A.4), termasuk
   `@ColumnInfo(name = "artist"/"album")`.
5. **Periksa pemakaian repository** dari `LibraryViewModel`, `DownloadWorker`,
   `NavGraph`, dan ketiga file tes terhadap signature
   `LibraryRepository.kt`.
6. **Periksa versi build** di `build.gradle.kts` (root: AGP 8.7.3, Kotlin 2.1.0,
   KSP 2.1.0-1.0.29) dan `app/build.gradle.kts` (Room 2.6.1, Compose BOM
   2024.12.00, `kotlinCompilerExtensionVersion = "1.5.15"` baris 51) lalu
   cocokkan dengan tabel kompatibilitas resmi Android Developers
   (Compose Compiler 1.5.15 ↔ Kotlin 1.9.25; Kotlin 2.0+ memakai plugin
   Compose Compiler Gradle).
7. **Tidak menjalankan** Gradle/gradlew, `kotlinc`, atau tes; tidak mengubah
   file apa pun kecuali laporan ini; tidak menyentuh
   `~/workspace/ai-animation-factory`.

## Yang masih harus dibuktikan oleh gate Gradle (di luar audit ini)

1. Kompilasi Kotlin + KSP Room atas seluruh `main` dan `test` — penentu akhir
   untuk B1 (apakah Compose 1.5.15 benar ditolak pada Kotlin 2.1.0) dan B2
   (apakah KSP menerima `PlaylistSongPair`/`EXISTS`/`COALESCE`).
2. Eksekusi 37 tes lapisan Library (20 + 10 + 7) — khususnya
   `LibraryTest.getPlaylists_duaPlaylist_laguTidakTertukar` (M10),
   `EntityTest.playlistSongEntity_hapusPlaylistLangsung_meninggalkanYatim_dokumentasiM9`
   (pinning C3), dan `LibraryViewModelTest.init_gagalMemuat_errorBukanCrash`.
3. Keputusan tindak lanjut C1–C5 (migrasi nyata vs destruktif, `withTransaction`
   untuk `addFavorite`/`markDownloaded`/`getPlaylists`, FK cascade, wiring
   `onPlaylistClick` + layar detail playlist lokal, `insertIfAbsent` di
   `markDownloaded`) — semuanya di luar kewenangan audit baca-saja ini.

## Kesimpulan

Lapisan Library **tidak mengandung error kompilasi yang dapat dipastikan secara
statis**; seluruh import, simbol, nama, tipe, anotasi Room, dan query SQL yang
diperiksa cocok antar-file. Dua hal menghalangi vonis "siap kompilasi": (B1)
kemungkinan ketidakcocokan Compose Compiler 1.5.15 dengan Kotlin 2.1.0 — risiko
terbesar, berada di tingkat build proyek — dan (B2) validasi KSP Room atas
`PlaylistSongPair` yang hanya bisa diputuskan saat build. Di luar itu, temuan
terberat adalah non-kompilasi: migrasi destruktif v1→v2 (C1), tiga celah
atomisitas (C2), tanpa foreign key (C3), dan wiring playlist lokal yang mati
(C4). **Tidak ada klaim tes lolos dalam laporan ini.**
