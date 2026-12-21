# Audit Statis Kotlin — Lapisan Data / Repository (Worker A1)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal audit:** 2026-12-21 01:35 WIB
- **Auditor:** worker A1 (tim 50 agent rebuild MusicToday)
- **Metode:** baca-saja, tanpa menjalankan apa pun (Gradle TIDAK dijalankan, sesuai instruksi).
  Setiap temuan dibuktikan dengan `grep` + nama file + nomor baris.
- **Ruang lingkup:** seluruh file di `app/src/main/java/com/musictoday/data/`
  (11 file, 841 baris) + verifikasi silang terhadap binding UniFFI
  (`app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`,
  3.451 baris), `core/src/bridge.rs`, `app/build.gradle.kts`, dan pemanggil
  lapisan data di `ui/` / `player/` / `MusicTodayApp.kt`.

## Koreksi ruang lingkup

Tugas menyebut `RustMusicRepository`, `model`, dan `parseLrc` seolah file
terpisah. Kenyataannya di HEAD ini:

- `RustMusicRepository` adalah class di `MusicRepository.kt:189` (bukan file sendiri).
- `parseLrc` adalah fungsi top-level di `MusicRepository.kt:69` (bukan file sendiri).
- Tidak ada direktori `data/model/` — semua model (`AlbumDetail`, `ArtistDetail`,
  `PlaylistDetail`, `MoodItem`, `SectionUi`, `LyricsLine`, `Song`, `Download`,
  `Playlist`, `PlaylistWithSongs`) tersebar di `MusicRepository.kt` dan
  `data/local/*.kt`.

Bukan error — hanya koreksi ekspektasi agar audit berikutnya tidak mencari
file yang tidak ada.

## Ringkasan

| Kategori | Jumlah |
|---|---|
| (a) Pasti error kompilasi | **0** |
| (b) Kemungkinan error (tidak bisa dibuktikan tanpa kompilasi) | **2** |
| (c) Hanya catatan (logika / konsistensi / dokumentasi) | **10** |

**Kesimpulan:** lapisan data/repository **siap kompilasi secara statis** —
tidak ditemukan satu pun import hilang, simbol tak terdefinisi, atau
ketidakcocokan nama/tipe antar file. Seluruh 12 pemanggilan bridge UniFFI
cocok dengan binding yang ada, dan seluruh pemanggilan DAO/Repository dari
lapisan UI/player cocok dengan signature yang didefinisikan. Dua butir (b)
hanya bisa dipastikan oleh kompilator/KSP itu sendiri, dan keduanya dinilai
berisiko rendah berdasarkan pemeriksaan statis. **Tidak ada klaim bahwa tes
Kotlin lolos** — audit ini murni statis; Gradle tetap terblokir dan 0 tes
Kotlin dieksekusi.

---

## (a) Pasti error kompilasi — TIDAK ADA

Pemeriksaan berikut semuanya **lolos** (bukti grep di bawah):

### A1. Semua import di lapisan data terpakai dan valid

`MusicRepository.kt:3-12` mengimpor `Dispatchers`, `withContext`,
`BridgeAlbumDetail`, `BridgeArtistDetail`, `HomeResponse`, `MusicItem`,
`MusicToday`, `BridgePlaylistDetail`, `SearchResponse`, `SongStream`,
`Thumbnail` — semuanya dipakai di file itu, dan semuanya ada di binding
(paket `uniffi.musictoday_core`, `musictoday_core.kt:6`).

File `data/local/*` — semua import Room (`Dao`, `Embedded`, `Insert`,
`OnConflictStrategy`, `Query`, `Database`, `Room`, `RoomDatabase`,
`withTransaction`) dan `java.io.File` dipakai di file masing-masing.

### A2. Semua 12 pemanggilan bridge UniFFI cocok dengan binding

| Pemanggilan (`MusicRepository.kt`) | Binding (`musictoday_core.kt`) | `bridge.rs` |
|---|---|---|
| `bridge.home()` `:190` | `fun home(): HomeResponse` `:1519` (impl `:1775`) | `:99` |
| `bridge.explore()` `:191` | `fun explore(): HomeResponse` (interface, sebelum `:1514`) | `:146` |
| `bridge.charts()` `:192` | `fun charts(): HomeResponse` `:1495` (impl `:1708`) | `:152` |
| `bridge.search(query, filter)` `:194` | `fun search(query: String, filter: String?): SearchResponse` `:1546` (impl `:1857`) | `:104` |
| `bridge.audio(id)` `:196` | `fun audio(id: String): SongStream` `:1489` (impl `:1691`) | `:94` |
| `bridge.album(id)` `:199` | `fun album(id: String): AlbumDetail` `:1478` (impl `:1658`) | `:125` |
| `bridge.artist(id)` `:201` | `fun artist(id: String): ArtistDetail` `:1483` (impl `:1674`) | `:130` |
| `bridge.playlist(id)` `:203` | `fun playlist(id: String): PlaylistDetail` (interface, sebelum `:1514`) | `:135` |
| `bridge.moods()` `:206` | `fun moods(): MoodsResponse` `:1536` (impl `:1825`) | `:140` |
| `bridge.mood(id, null)` `:213` | `fun mood(params: String, browseId: String?): HomeResponse` (interface, `:1525`-an) | `:158` |
| `bridge.lyrics(id, artist, title)` `:221` | `fun lyrics(id: String, artist: String, title: String): Lyrics` `:1525` (impl `:1792`) | `:114` |
| `bridge.fallbackActive()` `:230` | `fun fallbackActive(): Boolean` `:1514` (impl `:1759`) | `:83` |

Parameter `null` untuk `browseId` di `mood(id, null)` cocok: parameter
bertipo `String?` di binding dan `Option<String>` di `bridge.rs:158-163`
(default Rust `FEmusic_moods_and_genres_category`).

### A3. Semua pemetaan Record bridge → model UI cocok tipenya

- `AlbumDetail` binding (`musictoday_core.kt:1950`): `year: UInt?`,
  `trackCount: UInt?`, `artists: List<ArtistRef>`, `thumbnails`,
  `tracks: List<MusicItem>`. Pemetaan di `MusicRepository.kt:233-243`:
  `year?.toInt()` (UInt? → Int?), `trackCount?.toInt() ?: tracks.size`
  (Int), `artists.map { it.name }` — `ArtistRef` punya `name: String`
  (`musictoday_core.kt:2122-2124`). Cocok.
- `ArtistDetail` binding (`:2066`): `description: String?`,
  `subscribers: String?`, `sections: List<Section>`. Pemetaan `:245-253`:
  `sections.map { ArtistSection(it.title, it.items) }` — `Section` punya
  `title: String`, `items: List<MusicItem>` (`:2748-2752`). Cocok.
- `PlaylistDetail` binding (`:2608`): `author: String?`, `year: UInt?`,
  `trackCount: UInt?`. Pemetaan `:255-264` cocok seperti album.
- `Lyrics` binding (`:2435`-an): `plainLyrics: String` (non-null),
  `syncedLyrics: String?`. Pemakaian di `:222`:
  `resolveLyrics(response.syncedLyrics, response.plainLyrics)` cocok
  dengan signature `resolveLyrics(syncedLyrics: String?, plainLyrics: String)`
  (`:58`). Cocok.
- `MoodsResponse.moods: List<Mood>` (`:2480`); `Mood` punya `name` dan
  `params` (`:2441`). Pemakaian di `:206-209`:
  `MoodItem(id = it.params, title = it.name, thumbnails = emptyList())`. Cocok.
- `HomeResponse(success: Boolean, sections: List<Section>)` (`:2352`).
  Implementasi default interface `:176`:
  `HomeResponse(success = false, sections = emptyList())`. Cocok.
- `MusicItem.smallThumbnail()` (`:184-187`): `Thumbnail.width: UInt?`
  (`:2908`); `it.width?.toInt()` valid (UInt punya `toInt()`).
  `maxByOrNull` / `minByOrNull` mengembalikan `Thumbnail?`. Cocok.
- `MusicToday()` konstruktor default dan `MusicToday(NoPointer)` ada di
  binding (`:1560`-an dan konstruktor `NoPointer`); dipakai di
  `MusicRepository.kt:189` dan `MusicTodayApp.kt:94`. `MusicToday.newWithCache`
  ada (`musictoday_core.kt:1900`); dipakai `MusicTodayApp.kt:87`. Cocok.

### A4. Interface `MusicRepository` vs implementasi vs fake tes

- Interface `MusicRepository.kt:150-173` — semua method di-override oleh
  `RustMusicRepository` (`:189-230`) dengan signature yang sama;
  `search(query, filter)` override tanpa default value adalah sah
  (default `= null` hanya di interface, `:161`).
- `explore()` / `charts()` punya implementasi default di interface (`:176-177`)
  sehingga fake tes lama tetap kompilasi; `RustMusicRepository` meng-override
  keduanya (`:191-192`).
- `isFallbackActive()` punya default `false` (`:173`); di-override (`:230`).
- Fake bridge di tes (`PlainLyricsFallbackTest.kt:195`) —
  `FakeMusicToday : MusicToday(NoPointer)` meng-override `lyrics(...)` —
  `MusicToday` adalah `open class` (`musictoday_core.kt:1560`) dan method-nya
  `override fun` tanpa `final`, sehingga subclass bisa meng-override.
  (Tes tetap 0 dieksekusi — ini hanya bukti kompilasi statis.)

### A5. Lapisan lokal (Room) — semua rujukan antar file cocok

- `MusicDatabase.kt:14-22` mendaftarkan 7 entity yang semuanya ada dan
  beranotasi `@Entity`: `SongEntity`, `FavoriteEntity`, `HistoryEntity`,
  `PlaylistEntity`, `PlaylistSongEntity`, `QueueEntity`, `DownloadEntity`.
  Ketujuh DAO abstrak (`:28-34`) ada di `MusicDao.kt`.
- `LibraryRepository.kt` memanggil DAO yang semuanya ada:
  `songDao().insertIfAbsent` / `markDownloaded` (`:19`, `:106`),
  `favoriteDao().insert/delete/isFavorite/getFavoriteSongs`,
  `historyDao().getById/upsert/getHistorySongs`,
  `playlistDao().insert/getAll/delete`, `playlistSongDao().getMaxPosition/
  insert/deleteSongsForPlaylist/getAllSongsByPlaylist`,
  `queueDao().getMaxPosition/insert/getQueueSongs/clear`,
  `downloadDao().getBySongId/upsert/getAll`.
- `markDownloaded` (`LibraryRepository.kt:124-146`):
  `DownloadEntity(songId = ..., startedAt = now)` + `.copy(filePath,
  fileSize, downloadedSize, status = DownloadStatus.COMPLETED,
  progress = 100, completedAt = now)` — semua field ada di
  `DownloadEntity.kt:32-46`; `DownloadStatus.COMPLETED` ada (`:10`).
  `db.songDao().markDownloaded(songId, filePath, now)` cocok dengan
  signature `markDownloaded(songId: String, filePath: String,
  downloadedAt: Long)` (`MusicDao.kt:32-34`), dan query UPDATE-nya
  merujuk kolom yang ada di `SongEntity` (`downloadedPath`,
  `isDownloaded`, `downloadedAt` — `SongEntity.kt:40-43`).
- `getPlaylists` (`LibraryRepository.kt:87-99`):
  `getAllSongsByPlaylist()` mengembalikan `List<PlaylistSongPair>`
  (`MusicDao.kt:120-124`); `.groupBy({ it.playlistId }, { it.song.toSong() })`
  — `PlaylistSongPair.playlistId: Long`, `song: SongEntity` (`:128-131`);
  `PlaylistEntity.toPlaylist()` ada (`PlaylistEntity.kt:39`).
- `db.withTransaction { ... }` (`LibraryRepository.kt:37, 64, 83, 107`)
  — import `androidx.room.withTransaction` ada (`:3`); `db` bertipe
  `MusicDatabase : RoomDatabase`. Sah.
- Kolom hasil penghapusan M14: tidak ada rujukan `streamUrl` /
  `streamUrlExpiry` di kode (hanya disebut di komentar
  `SongEntity.kt:26` dan `MusicDatabase.kt:22`). Tidak ada query yang
  merujuk kolom yang sudah dihapus.
- `app/build.gradle.kts:3` menerapkan plugin `com.google.devtools.ksp`,
  `:88` `ksp("androidx.room:room-compiler:2.6.1")`, `:86-87`
  `room-runtime` + `room-ktx`, `:66-67` coroutines `1.9.0` —
  dependensi yang dibutuhkan lapisan data semuanya dideklarasikan.

### A6. Pemanggil lintas lapisan cocok dengan API data

- `HomeViewModel.kt:75-76, 81, 105` memanggil `repository.explore()`,
  `repository.charts()`, `repository.isFallbackActive()` — semuanya ada
  di interface.
- `LibraryViewModel.kt:61-64, 89, 108` memanggil `getFavorites()`,
  `getHistory()`, `getPlaylists()`, `getDownloads()`, `removeFavorite()`,
  `deletePlaylist()` — semuanya ada di `LibraryRepository`.
- `DownloadWorker.kt:215` memanggil
  `LibraryRepository(db).markDownloaded(songId, targetFile.absolutePath)`
  — cocok dengan signature `(songId: String, filePath: String)`.
- `NavGraph.kt:233` — `LibraryRepository(MusicDatabase.getInstance(context))`
  — konstruktor menerima `MusicDatabase`. Cocok.
- `LyricsViewModel.kt:64` — `fun parseLrc(raw: String) =
  com.musictoday.data.parseLrc(raw)` — delegasi yang diklaim KDoc
  `MusicRepository.kt:66` benar-benar ada.
- Tidak ada pemanggilan `repository.song(...)` atau method repository lain
  yang tidak ada (grep kosong).

---

## (b) Kemungkinan error — 2 butir

### B1. Validasi Room atas query JOIN hanya bisa dibuktikan KSP

- **Lokasi:** `MusicDao.kt:113-124` (`getAllSongsByPlaylist` → `PlaylistSongPair`
  dengan `@Embedded SongEntity`), serta `getFavoriteSongs` (`:36-40`),
  `getHistorySongs` (`:58-63`), `getQueueSongs` (`:113-117`).
- **Alasan:** Room memvalidasi kecocokan kolom hasil query dengan
  entity/POJO pada saat kompilasi (KSP). Secara statis semua kolom cocok:
  `SELECT ps.playlistId AS playlistId, s.*` mengembalikan semua kolom
  `songs` (termasuk kolom hasil `@ColumnInfo(name = "artist")` /
  `(name = "album")` di `SongEntity.kt:26, 29`) plus `playlistId`;
  `ORDER BY f.addedAt` / `h.playedAt` / `q.position` merujuk kolom yang
  ada di tabel join. Tidak ada indikasi ketidakcocokan, tetapi pembuktian
  final tetap memerlukan kompilasi — yang saat ini terblokir Gradle.
- **Risiko:** rendah. Bila ada satu nama kolom salah, error muncul di
  kompilasi pertama (bukan runtime).

### B2. Tipe unsigned UniFFI (`UInt?`, `ULong?`) di pemetaan

- **Lokasi:** `MusicRepository.kt:238, 241, 261, 264`
  (`year?.toInt()`, `trackCount?.toInt()`), dan `smallThumbnail()` `:185-186`.
- **Alasan:** `UInt?.toInt()` dan `ULong` adalah API Kotlin standar dan
  dipakai secara konsisten dengan tipe binding (`year: UInt?` dst.).
  Tidak ada konversi yang meragukan (mis. `ULong` → `Long` tidak terjadi
  di lapisan data). Satu-satunya yang tidak bisa diverifikasi tanpa
  kompilator adalah tidak adanya konflik overload `toInt()` — sangat
  tidak mungkin.
- **Risiko:** sangat rendah.

---

## (c) Hanya catatan — 10 butir

### C1. `smallThumbnail()` tidak pernah mengembalikan null bila ada thumbnail — dan fallback-nya bisa berupa thumbnail besar

- **Lokasi:** `MusicRepository.kt:184-187`.
- **Bukti:**
  ```kotlin
  fun MusicItem.smallThumbnail(): Thumbnail? =
      thumbnails.filter { (it.width?.toInt() ?: Int.MAX_VALUE) <= 120 }
          .maxByOrNull { it.width?.toInt() ?: 0 }
          ?: thumbnails.minByOrNull { it.width?.toInt() ?: Int.MAX_VALUE }
  ```
- **Masalah:** KDoc (`:183`) mengklaim "null bila tidak ada", tetapi
  `minByOrNull` hanya null bila list kosong — bila semua thumbnail
  berlebar > 120 (mis. hanya w540), fungsi mengembalikan thumbnail
  besar itu, bukan null. Ini bertentangan dengan maksud "UI WAJIB memakai
  smallThumbnail (w60/w120)" (`:28-30`). Bukan error kompilasi; perilaku
  runtime. Perlu diputuskan: fallback ke thumbnail terkecil memang
  disengaja, atau harus null agar UI tidak memuat gambar besar di HP
  kentang.

### C2. `parseLrc`: tag tak valid setelah tag valid menjadi teks literal

- **Lokasi:** `MusicRepository.kt:77-103` (khususnya `break` di `:84` dan
  `:88`).
- **Bukti:** `parseLrc("[00:01.00][00:61.00]lirik")` menghasilkan
  `LyricsLine(1_000, "[00:61.00]lirik")` — didokumentasikan sebagai
  perilaku yang diharapkan di `ParseLrcTest.kt:260-270`
  (`invalidTagAfterValidTagBecomesLiteralText`), dengan komentar bahwa ini
  "MENGEJUTKAN — menyimpang dari klaim dok KDoc LyricsViewModel
  ('detik >= 60 → baris dilewati')".
- **Masalah:** klaim KDoc di `MusicRepository.kt:66-68` ("tag metadata &
  detik ≥ 60 dilewati") hanya benar bila tag tak valid adalah tag
  **pertama** di baris. Bukan error kompilasi; inkonsistensi
  dokumentasi-vs-perilaku yang sudah diketahui tes.

### C3. `parseLrc`: menit tidak dibatasi 59

- **Lokasi:** `MusicRepository.kt:95` (`minutes.toLong() * 60_000` tanpa
  batas atas).
- **Bukti:** `parseLrc("[61:00.00]lirik")` → `LyricsLine(3_660_000, "lirik")`
  (`ParseLrcTest.kt:272-279`, `minutesAreNotCappedAt59`). Disengaja
  menurut tes; dicatat agar tidak dianggap bug saat review.

### C4. Komentar usang soal `fallbackActive()` — regenerasi binding sudah terjadi

- **Lokasi:** `MusicRepository.kt:225-229` ("`core/src/bridge.rs` sudah
  mengekspos `fallback_active()` ... — tinggal regenerasi binding
  Kotlin/`.so` oleh agen bridge").
- **Bukti:** binding **sudah** berisi `fallbackActive()` —
  `musictoday_core.kt:1514` (interface) dan `:1759` (implementasi);
  `bridge.rs:83` juga sudah mengeksposnya. Komentar ini kedaluwarsa
  (regenerasi sudah dilakukan) tetapi tidak memengaruhi kompilasi.
  Saran: hapus/ sesuaikan komentar saat sentuhan berikutnya.

### C5. `Song.toEntity()` membuang field entity saat round-trip

- **Lokasi:** `SongEntity.kt:52-57` vs `:31-46`.
- **Bukti:** `Song` (model antar lapisan, `:19-26`) hanya punya
  `id/title/artistName/albumName/durationSeconds/thumbnailUrl`, sedangkan
  `SongEntity` punya tambahan `artistId, albumId, explicit, plays,
  downloadedPath, isDownloaded, downloadedAt, localThumbnailPath,
  artistThumbnailUrl` — semuanya kembali ke default saat `toEntity()`.
  `toSong()` juga tidak membaca field-field itu.
- **Masalah:** bukan error; tetapi bila suatu saat `Song` dipakai sebagai
  pembawa metadata unduhan (mis. `DownloadWorker` membangun `SongEntity`
  dari `Song`), data `explicit`/`plays` akan hilang diam-diam.
  Saat ini `DownloadWorker` tidak membangun `SongEntity` dari `Song`
  (hanya memakai field `Song` untuk `Data.Builder`, `DownloadWorker.kt:340-348`),
  jadi tidak ada dampak aktif.

### C6. `addFavorite` tidak transaksional, berbeda dari method sejenis

- **Lokasi:** `LibraryRepository.kt:18-21` vs `:35-53`, `:62-73`, `:104-114`.
- **Bukti:** `addHistory`, `addToPlaylist`, `deletePlaylist`, `enqueue`
  membungkus baca-tulis ganda dalam `db.withTransaction { }` (dengan
  komentar M4/M9), tetapi `addFavorite` melakukan
  `insertIfAbsent(song.toEntity())` lalu `favoriteDao().insert(...)`
  tanpa transaksi.
- **Masalah:** bukan error; bila insert favorit gagal setelah lagu
  tersisip, tertinggal baris `songs` yatim (jinak — hanya katalog).
  Inkonsistensi pola, bukan bug aktif.

### C7. Dua ekstensi berbeda bernama `smallThumbnail`

- **Lokasi:** `MusicRepository.kt:184` (`MusicItem.smallThumbnail()`) dan
  `ui/detail/ArtistScreen.kt:42` (`internal fun List<Thumbnail>.smallThumbnail()`).
- **Bukti:** `AlbumScreen.kt:62` dan `PlaylistScreen.kt:62` memanggil
  `album.thumbnails.smallThumbnail()` / `playlist.thumbnails.smallThumbnail()`
  (receiver `List<Thumbnail>`), sementara `HomeScreen.kt:214`,
  `SearchScreen.kt:200`, `NavGraph.kt:104, 172` memanggil
  `item.smallThumbnail()` (receiver `MusicItem`).
- **Masalah:** bukan error (receiver berbeda → overload sah), tetapi
  dua fungsi se-nama dengan semantik seleksi berbeda di dua file
  rawan tertukar saat refactor. `PlayerViewModel.kt:68` memanggilnya
  dengan nama fully-qualified (`com.musictoday.data.smallThumbnail()`)
  di dalam scope ekstensi `MusicItem.toQueueTrack()` — sah di Kotlin
  (receiver implisit), tetapi gaya yang tidak biasa.

### C8. `BridgeException` dari bridge tidak ditangkap di repository

- **Lokasi:** `MusicRepository.kt:190-230` — semua pemanggilan bridge
  dibungkus `withContext(Dispatchers.IO)` tanpa `try/catch`.
- **Bukti:** method binding dideklarasikan `@Throws(BridgeException::class)`
  (mis. `musictoday_core.kt:1658`); Kotlin tidak mewajibkan penangkapan,
  sehingga exception jaringan/parse merambat mentah ke pemanggil
  (ViewModel).
- **Masalah:** bukan error kompilasi; keputusan desain. Perlu dipastikan
  ViewModel memang menangkapnya (di luar ruang lingkup audit ini) agar
  kegagalan jaringan tidak crash — `HomeViewModel` disebut memperlakukan
  `explore()`/`charts()` sebagai best-effort (`MusicRepository.kt:163-166`).

### C9. Tidak ada cache sisi Kotlin; cache & fallback sepenuhnya di Rust

- **Lokasi:** `MusicRepository.kt:189-230` (tidak ada struktur cache),
  `MusicTodayApp.kt:87` (`newWithCache`).
- **Bukti:** `home()`/`explore()`/`charts()` diteruskan langsung ke
  bridge; cache 1 jam dan flag fallback (`fallbackActive()`) hidup di
  Rust (`bridge.rs:65, 83`). `LibraryRepository` (Room) independen
  dari flag fallback — benar sesuai ruling F2 (ytapi primer, lokal
  hanya fallback home/search), tetapi perlu dicatat: tidak ada satu pun
  kode Kotlin yang memverifikasi isi cache atau membedakan respons
  cache vs segar.
- **Masalah:** bukan error; konsistensi arsitektur sudah sesuai kontrak
  Task 8. Catatan ini agar auditor cache tidak mencari cache Kotlin
  yang memang tidak ada.

### C10. `DownloadStatus` berupa String mentah, bukan enum/type-safe

- **Lokasi:** `DownloadEntity.kt:6-13` (`object DownloadStatus` berisi
  `const val` String) dan pemakaian di `LibraryRepository.kt:141`.
- **Bukti:** kolom `status: String` di `DownloadEntity.kt:37` menerima
  string apa pun; tidak ada validasi saat tulis.
- **Masalah:** bukan error; risiko salah ketik status hanya muncul
  bila ada penulis baru di luar `LibraryRepository`/`DownloadWorker`.
  Saat ini satu-satunya penulis adalah `markDownloaded` (status
  `COMPLETED`) — aman.

---

## File yang diperiksa

| File | Baris | Hasil |
|---|---|---|
| `app/src/main/java/com/musictoday/data/MusicRepository.kt` | 264 | Lolos; catatan C1–C4, C7–C9 |
| `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt` | 137 | Lolos; catatan C5–C6, C10 |
| `app/src/main/java/com/musictoday/data/local/MusicDao.kt` | 147 | Lolos; butir B1 |
| `app/src/main/java/com/musictoday/data/local/MusicDatabase.kt` | 53 | Lolos |
| `app/src/main/java/com/musictoday/data/local/SongEntity.kt` | 65 | Lolos; catatan C5 |
| `app/src/main/java/com/musictoday/data/local/DownloadEntity.kt` | 67 | Lolos; catatan C10 |
| `app/src/main/java/com/musictoday/data/local/PlaylistEntity.kt` | 46 | Lolos |
| `app/src/main/java/com/musictoday/data/local/FavoriteEntity.kt` | 14 | Lolos |
| `app/src/main/java/com/musictoday/data/local/HistoryEntity.kt` | 15 | Lolos |
| `app/src/main/java/com/musictoday/data/local/PlaylistSongEntity.kt` | 16 | Lolos |
| `app/src/main/java/com/musictoday/data/local/QueueEntity.kt` | 17 | Lolos |
| `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt` (rujukan silang) | 3.451 | Semua method/record yang dipakai ada |
| `core/src/bridge.rs` (rujukan silang) | — | Semua `pub fn` cocok dengan binding |
| `app/build.gradle.kts` (rujukan silang) | — | Plugin KSP + Room + coroutines dideklarasikan |

## Batasan audit

- **Statis saja.** Tidak ada kompilator/KSP/Gradle yang dijalankan
  (Gradle diblokir total sesuai instruksi). Butir B1/B2 hanya bisa
  dipastikan saat kompilasi pertama berhasil.
- **Tidak ada klaim tes lolos.** 304+ `@Test` Kotlin tetap 0 dieksekusi;
  audit ini tidak menggantikan eksekusi tes.
- **Di luar ruang lingkup:** lapisan UI, player, dan tes (hanya dipakai
  sebagai rujukan silang bila memanggil API data).
- Tidak ada file lain yang ditulis/diubah; tidak ada commit.
