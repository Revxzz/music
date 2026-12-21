# Review Tes Kotlin — LibraryTest (+ EntityTest)

- **Tanggal:** 2026-12-21
- **Agen:** worker T2 (Review tes Kotlin — LibraryTest), tim 50 agent rebuild MusicToday
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Ruang lingkup:** `app/src/test/java/com/musictoday/data/local/LibraryTest.kt` (164 baris, 10 tes),
  `app/src/test/java/com/musictoday/data/local/EntityTest.kt` (441 baris, 21 tes),
  dan kode produksi yang diujinya: `LibraryRepository.kt`, `MusicDao.kt`,
  `MusicDatabase.kt`, serta 7 entity (`SongEntity`, `FavoriteEntity`, `HistoryEntity`,
  `PlaylistEntity`, `PlaylistSongEntity`, `QueueEntity`, `DownloadEntity`).
- **Metode:** baca-saja, penalaran terhadap kode produksi. **Tidak ada tes yang dieksekusi**
  (Gradle diblokir total; tidak dijalankan, tidak didiagnosis). Tidak ada klaim "tes lolos".
  Semua klasifikasi di bawah ini adalah prediksi yang harus dibuktikan dengan satu kali
  eksekusi `./gradlew :app:testDebugUnitTest` setelah blocker Gradle teratasi.

## Ringkasan eksekutif

| Kategori | Jumlah |
|---|---|
| (a) Hampir pasti gagal bila dijalankan | 2 temuan (1 berdampak ke 10 tes LibraryTest sekaligus) |
| (b) Meragukan — butuh eksekusi untuk memastikan | 5 temuan |
| (c) Hanya catatan / celah cakupan | 14 temuan |

**Temuan utama (A1): `LibraryTest` tidak punya `@RunWith(RobolectricTestRunner::class)`.**
File ini memakai `ApplicationProvider.getApplicationContext()` dan
`Room.inMemoryDatabaseBuilder()` — keduanya butuh runtime Android — tetapi berjalan
dengan runner JUnit4 polos di JVM. Akibatnya ke-10 tes hampir pasti gagal di `@Before`
sebelum satu pun assertion dievaluasi. Perbaikannya sebaris, dan polanya sudah benar
di file tetangga (`EntityTest.kt:38`, `DownloadWorkerTest.kt:51`, `RoutesTest.kt:28`).
Ironisnya, header `EntityTest.kt:29` mengklaim file itu "mengikuti pola LibraryTest
(Room in-memory + Robolectric + `runTest`)" — klaim yang tidak akurat untuk
LibraryTest, karena justru anotasi Robolectric-nya tidak ada di sana.

Di luar A1, **assertion-assertion yang ada sebagian besar benar** bila dibandingkan
dengan kode produksi: urutan history DESC, deduplikasi favorit, posisi playlist,
JOIN M10, dan penghapusan playlist (M9) semuanya konsisten dengan DAO/repository
saat ini. Masalah terbesar kedua adalah **nama tes yang menjanjikan lebih dari
yang di-assert** (`addHistoryTwice_sameSongOnceWithPlayCount` tidak pernah
meng-assert `playCount`), sehingga logika increment M4 di repository tidak
teruji lewat jalur mana pun.

---

## A. (a) Hampir pasti gagal bila dijalankan

### A1. LibraryTest tanpa runner Robolectric — semua 10 tes gagal di setUp

- **Tes:** `LibraryTest.kt:18` (deklarasi class), `LibraryTest.kt:40-46` (`setUp()`).
  Seluruh file: tidak ada satu pun import `org.junit.runner.RunWith` /
  `org.robolectric.RobolectricTestRunner` (grep atas file mengembalikan kosong).
- **Kode produksi terkait:** tidak ada — ini kegagalan harness, bukan logika.
- **Bukti:**
  - `LibraryTest.kt:39` memanggil
    `ApplicationProvider.getApplicationContext<Context>()`. `ApplicationProvider`
    hanya bekerja bila ada test runner Android (Robolectric atau instrumentasi);
    di bawah runner JUnit4 polos pada JVM unit test (`src/test`, bukan
    `src/androidTest` — dan repo ini bahkan tidak punya direktori `androidTest`),
    pemanggilan ini melempar `IllegalStateException`. Belum lagi
    `Room.inMemoryDatabaseBuilder()` di `LibraryTest.kt:42-44` yang menyentuh
    class Android (`android.content.Context` adalah stub di unit test JVM).
  - Dependensi yang dibutuhkan **sudah ada** di `app/build.gradle.kts:101-104`
    (`androidx.test:core:1.6.1`, `robolectric:4.13`, `kotlinx-coroutines-test:1.9.0`,
    `room-testing:2.6.1`), jadi ini bukan kekurangan dependensi — murni
    anotasi yang hilang.
  - Pembanding di repo yang sama, dengan pola setUp identik (Room in-memory +
    `ApplicationProvider` + `runTest`): `EntityTest.kt:38`
    `@RunWith(RobolectricTestRunner::class)`, `DownloadWorkerTest.kt:51`,
    `RoutesTest.kt:28`. Ketiganya punya anotasi; LibraryTest tidak.
  - Riwayat git memperkuat dugaan ini bukan regresi penghapusan: `git show
    b65f2ec:.../LibraryTest.kt` (commit pertama file ini) juga tidak mengandung
    `RunWith`/`Robolectric`. Anotasi ini tidak pernah ada sejak file dibuat.
- **Dampak:** 10/10 tes LibraryTest (`LibraryTest.kt:55, 63, 71, 80, 90, 98, 112,
  126, 143, 154`) gagal di `@Before`, sebelum assertion mana pun berjalan.
  (Perhatikan: `tearDown()` di `LibraryTest.kt:49-52` memanggil `db.close()` pada
  `lateinit var` yang tidak pernah ter-assign — bila `setUp()` gagal sebelum
  `db = ...`, JUnit tetap menjalankan `@After` dan `db.close()` akan melempar
  `UninitializedPropertyAccessException`, menutupi error asli setUp di laporan.)
- **Perbaikan yang diusulkan (bukan perintah eksekusi):** tambahkan persis pola
  `EntityTest.kt:16-17,38`:
  ```kotlin
  import org.junit.runner.RunWith
  import org.robolectric.RobolectricTestRunner
  @RunWith(RobolectricTestRunner::class)
  class LibraryTest { ... }
  ```
  Tidak ada perubahan lain yang dibutuhkan untuk A1.

### A2. (Terkait A1) Header EntityTest mengklaim pola yang tidak ada di LibraryTest

- **Tes:** `EntityTest.kt:28-30` (komentar: "Ditulis mengikuti pola LibraryTest
  (Room in-memory + Robolectric + `runTest`)").
- **Fakta:** LibraryTest tidak memakai Robolectric (lihat A1). Komentar ini
  menyesatkan pembaca berikutnya — seolah LibraryTest sudah terbukti berpola
  Robolectric. Perbaiki komentar setelah A1 diperbaiki, atau ubah rujukannya
  ke `DownloadWorkerTest` yang memang berpola lengkap.

---

## B. (b) Meragukan — perlu eksekusi untuk memastikan

### B1. `addHistoryTwice_sameSongOnceWithPlayCount` tidak meng-assert playCount

- **Tes:** `LibraryTest.kt:89-95` — nama tes menjanjikan `playCount`, tetapi
  badan tes hanya meng-assert `assertEquals(listOf(songA), repository.getHistory())`.
- **Kode produksi:** `LibraryRepository.kt:35-51` (`addHistory`). Increment ada di
  `LibraryRepository.kt:44-47`: baca `historyDao().getById(song.id)`, lalu upsert
  dengan `playCount = (existing?.playCount ?: 0) + 1`, di dalam `withTransaction`
  (`LibraryRepository.kt:40`).
- **Analisis:**
  - Yang diuji tes ini hanyalah "satu baris history" (dijamin oleh PK `songId`
    di `HistoryEntity.kt:12` + `REPLACE` di `MusicDao.kt:48-49`), bukan increment.
  - `getHistory()` (`LibraryRepository.kt:53-55`) memetakan ke `Song` — dan
    `Song` (`SongEntity.kt:12-19`) **tidak punya field `playCount`**. Jadi
    `playCount` tidak mungkin diobservasi lewat API repository; satu-satunya
    cara meng-assert adalah lewat DAO: `db.historyDao().getById(songA.id)?.playCount`.
  - Bila implementasi increment rusak (mis. selalu upsert `playCount = 1`),
    tes ini **tetap hijau**. Klaim M4 di komentar `LibraryRepository.kt:36-38`
    ("baca playCount + upsert harus atomik — dua pemanggilan bersamaan tidak
    boleh kehilangan satu increment") dengan demikian tidak punya satu pun tes
    yang membuktikannya.
  - `EntityTest.kt:202-212` (`historyEntity_upsert_menimpaPlayCount`) hanya
    membuktikan DAO `REPLACE` menimpa `playCount` yang diberikan pemanggil —
    bukan logika baca-lalu-tambah di repository.
- **Perbaikan yang diusulkan:** tambahkan di `LibraryTest.kt:90-95`, setelah
  pemanggilan kedua:
  ```kotlin
  assertEquals(2, db.historyDao().getById(songA.id)?.playCount)
  assertEquals(2000L, db.historyDao().getById(songA.id)?.playedAt)
  ```
  (Mengakses `db` langsung dari tes repository sudah punya preseden di file ini:
  `LibraryTest.kt:123` memakai `db.playlistSongDao()`.)

### B2. `markDownloaded_thenGetDownloads` — separuh fungsi tidak pernah teruji karena lagu tidak dimasukkan ke `songs`

- **Tes:** `LibraryTest.kt:153-163`.
- **Kode produksi:** `LibraryRepository.kt:116-132` (`markDownloaded`).
  Perhatikan dua langkah terakhir: `db.downloadDao().upsert(...)`
  (`LibraryRepository.kt:122-130`) **dan** `db.songDao().markDownloaded(songId,
  filePath, now)` (`LibraryRepository.kt:131`), yaitu `UPDATE songs SET
  downloadedPath = ..., isDownloaded = 1, downloadedAt = ...`
  (`MusicDao.kt:22-27`).
- **Analisis:**
  - Berbeda dengan `addFavorite` (`LibraryRepository.kt:18-21`), `addHistory`
    (`:35-51`), `addToPlaylist` (`:61-71`), dan `enqueue` (`:102-110`) yang
    semuanya memanggil `insertIfAbsent(song.toEntity())` dulu, `markDownloaded`
    **tidak** memasukkan lagu ke tabel `songs`. Tes ini pun tidak pernah
    memanggil `addFavorite`/`addHistory`/sejenisnya sebelumnya — `songA`
    tidak ada di tabel `songs` saat `markDownloaded` dipanggil.
  - `UPDATE ... WHERE id = :songId` atas baris yang tidak ada adalah no-op
    diam-diam di SQLite (0 baris terpengaruh, tanpa error). Jadi tes ini
    **lolos sambil membuktikan nol hal** tentang efek ke tabel `songs`:
    `downloadedPath` / `isDownloaded` / `downloadedAt` di `SongEntity`
    tidak pernah di-assert, dan bahkan tidak pernah ditulis.
  - Ini bukan bug tes semata: ini prasyarat implisit produksi yang tidak
    terdokumentasi di signature. Satu-satunya pelindung saat ini adalah
    konvensi pemanggil — `DownloadWorker.kt:91,115,335` (perbaikan I9)
    memastikan baris `songs` ada *sebelum* `markDownloaded`. Bila ada pemanggil
    baru yang melewatkan langkah itu, flag `isDownloaded` hilang diam-diam.
  - Assertion yang ada (`status == COMPLETED`, `progress == 100`,
    `filePath`, `songId`) semuanya konsisten dengan
    `LibraryRepository.kt:122-130` dan akan lolos — dengan catatan `File.exists()`
    di `LibraryRepository.kt:118-119` bernilai false untuk path
    `/data/data/com.musictoday/files/downloads/AAA111.opus` (tidak ada di VM),
    sehingga `fileSize`/`downloadedSize` menjadi 0. Tes tidak meng-assert
    keduanya, jadi tidak ada risiko gagal di situ — tapi juga tidak ada
    cakupan atasnya.
- **Perbaikan yang diusulkan:** (1) di tes, sisipkan lagu dulu
  (`repository.addFavorite(songA)` atau `db.songDao().insertIfAbsent(songA.toEntity())`)
  sebelum `markDownloaded`, lalu assert
  `db.songDao().getById(songA.id)?.isDownloaded == true` dan
  `downloadedPath` sama dengan path; (2) pertimbangkan agar
  `markDownloaded` sendiri memanggil `insertIfAbsent` bila `song` tersedia,
  atau dokumentasikan prasyaratnya di KDoc — keputusan untuk pemilik Task 4.

### B3. `semuaTujuhTabel_adaDiSkema` — hitungan 7 bisa gagal karena tabel `android_metadata`

- **Tes:** `EntityTest.kt:411-432`, khususnya `EntityTest.kt:425-430`:
  menghitung tabel di `sqlite_master` yang namanya bukan `sqlite_%` dan bukan
  `room_%`, lalu `assertEquals(7, count)`.
- **Kode produksi:** `MusicDatabase.kt:13-26` (7 entity, `version = 2`).
- **Analisis:**
  - Komentar tes (`EntityTest.kt:414-415`) hanya memperhitungkan dua tabel
    internal: `room_master_table` dan `sqlite_sequence` (dari `AUTOINCREMENT`
    di `PlaylistEntity.kt:25` dan `QueueEntity.kt:14`). Komentar itu melewatkan
    satu tabel standar Android: **`android_metadata`** (berisi locale),
    yang dibuat `SQLiteOpenHelper` saat database dibuka — dan Room memakai
    `FrameworkSQLiteOpenHelper` yang merupakan `SQLiteOpenHelper`.
  - Bila tabel itu ada di runtime Robolectric, hitungan menjadi 8 dan assertion
    `assertEquals(7, count)` gagal — padahal ketujuh tabel aplikasi sudah benar.
    Apakah Robolectric 4.13 (native SQLite) membuat `android_metadata` atau
    tidak, **tidak dapat dipastikan dari penalaran saja**; ini harus dibuktikan
    oleh satu eksekusi.
  - Bagian pertama tes (loop `assertEquals(table, sql)` di
    `EntityTest.kt:412-422`) tidak bermasalah dan cukup sebagai bukti
    keberadaan ketujuh tabel.
- **Perbaikan yang diusulkan:** longgarkan hitungan menjadi
  `assertTrue(count >= 7)` dengan pesan, atau kecualikan `android_metadata`
  secara eksplisit (`AND name != 'android_metadata'`), atau hapus assertion
  hitungan dan pertahankan loop per-tabel saja.

### B4. Robolectric 4.13 vs `targetSdk`/`compileSdk` 35 — SDK fallback belum pasti

- **Tes:** semua tes ber-Robolectric — `EntityTest.kt:38`,
  dan `LibraryTest.kt` setelah A1 diperbaiki.
- **Konfigurasi:** `app/build.gradle.kts:9` (`compileSdk = 35`),
  `:15` (`targetSdk = 35`), `:102` (`robolectric:4.13`).
- **Analisis:** Robolectric 4.13 dirilis sebelum API 35 (Android 15) didukung
  penuh (dukungan API 35 umumnya dikaitkan dengan Robolectric 4.14).
  Yang tidak pasti dari penalaran saja: apakah 4.13 menolak SDK 35 dengan
  error, atau diam-diam memakai SDK tertinggi yang didukung (34) dengan
  peringatan. Bila yang terjadi adalah penolakan, semua tes ber-Robolectric
  gagal sebelum `setUp` — termasuk `EntityTest` yang anotasi-nya sudah benar.
- **Perbaikan yang diusulkan (bila eksekusi membuktikan):** tambahkan
  `@Config(sdk = [34])` pada class tes, atau naikkan Robolectric ke versi
  yang mendukung API 35. Jangan ubah sebelum ada bukti eksekusi.

### B5. Urutan playlist di `getPlaylists()` tidak deterministik bila `createdAt` seri

- **Tes:** `LibraryTest.kt:126-140` (`getPlaylists_duaPlaylist_laguTidakTertukar`)
  — ditulis benar dengan `associateBy`, sehingga imun terhadap urutan playlist.
- **Kode produksi:** `MusicDao.kt:65-67`
  (`SELECT * FROM playlists ORDER BY createdAt DESC`) dan
  `PlaylistEntity.kt:29-30` (`createdAt`/`updatedAt` default
  `System.currentTimeMillis()`).
- **Analisis:** dua playlist yang dibuat dalam milidetik yang sama memiliki
  `createdAt` identik, sehingga urutan `ORDER BY createdAt DESC` tidak
  terdefinisi (SQLite bebas mengembalikan urutan apa pun untuk nilai seri).
  Tes ini tidak akan gagal karenanya, tetapi **urutan playlist di UI
  (`LibraryViewModel.kt:63` memanggil `repository.getPlaylists()`) tidak
  deterministik** pada pembuatan berurutan yang cepat — persis pola yang
  dipakai tes ini dan pemakaian nyata (pengguna membuat dua playlist
  berurutan). Ini meragukan, bukan hampir-pasti-gagal, karena dalam praktik
  SQLite cenderung mengembalikan urutan rowid.
- **Perbaikan yang diusulkan:** tambahkan tiebreaker di DAO
  (`ORDER BY createdAt DESC, id DESC`) dan satu tes yang membuat dua playlist
  lalu meng-assert urutan daftarnya.

---

## C. (c) Hanya catatan / celah cakupan

### C1. `LibraryTest` — urutan favorit (`addedAt DESC`) tidak pernah diuji dengan dua lagu

- **Tes:** `LibraryTest.kt:55-59` hanya memakai satu lagu.
- **Produksi:** `MusicDao.kt:39-43` (`getFavoriteSongs` — `ORDER BY f.addedAt DESC`).
- **Catatan:** `FavoriteEntity.kt:13` memberi `addedAt` default
  `System.currentTimeMillis()`. Dua favorit yang ditambahkan dalam milidetik
  yang sama bisa seri — sama seperti B5, urutan menjadi tidak terdefinisi.
  Tes dua-favorit (dengan `addedAt` eksplisit bila DAO/repository mendukungnya —
  saat ini `addFavorite` di `LibraryRepository.kt:18-21` tidak menerima
  `addedAt`, tidak seperti `addHistory` yang menerima `playedAt`) akan
  menutup celah ini. Perhatikan juga: `addFavorite` dua kali
  (`LibraryTest.kt:63-68`) me-REPLACE `addedAt` dengan waktu baru
  (`MusicDao.kt:30-31`, `REPLACE`) — perilaku itu tidak di-assert, tidak
  masalah untuk kebenaran tes saat ini.

### C2. `LibraryTest` — parameter `limit` di `getHistory()` tidak pernah diuji

- **Tes:** tidak ada.
- **Produksi:** `LibraryRepository.kt:53-55` (`getHistory(limit: Int = 50`),
  `MusicDao.kt:54-58` (`... LIMIT :limit`).
- **Catatan:** tidak ada tes yang memasukkan >50 lagu lalu memeriksa
  `getHistory(limit = N)` mengembalikan tepat N lagu terbaru. Default 50
  juga tidak pernah dibuktikan.

### C3. `LibraryTest` — `addToPlaylist` lagu yang sama dua kali; `enqueue` lagu yang sama dua kali (asimetri skema)

- **Tes:** tidak ada.
- **Produksi:** `PlaylistSongEntity.kt:13-16` (composite PK
  `(playlistId, songId)`, `REPLACE` di `MusicDao.kt:78-79`) vs
  `QueueEntity.kt:13-16` (PK `id` AUTOINCREMENT saja, tanpa unique atas
  `songId`; `REPLACE` di `MusicDao.kt:118-119` tidak pernah konflik).
- **Catatan:** menambahkan lagu yang sama dua kali ke satu playlist
  menghasilkan **satu** baris (posisi ditimpa menjadi `max+1` —
  `LibraryRepository.kt:66-69` menghitung posisi sebelum REPLACE, jadi
  posisi naik walau barisnya tetap satu). Sebaliknya, `enqueue` lagu yang
  sama dua kali menghasilkan **dua** baris antrean dan `getQueue()` akan
  mengembalikan lagu yang sama dua kali. Keduanya adalah perilaku yang
  belum ditentukan (by design atau bug?) dan belum diuji. Disarankan satu
  tes pinning per perilaku, plus keputusan produk: apakah antrean boleh
  berisi duplikat?

### C4. `LibraryTest` — `deletePlaylist` tidak meng-assert lagu di tabel `songs` tetap ada

- **Tes:** `LibraryTest.kt:112-124` meng-assert `getPlaylists()` kosong dan
  `playlist_songs` kosong — keduanya benar dan konsisten dengan
  `LibraryRepository.kt:73-80` (transaksi `deleteSongsForPlaylist` +
  `delete`) dan `MusicDao.kt:93-95`.
- **Catatan:** tidak ada assertion bahwa `songA`/`songB` masih ada di tabel
  `songs` (`db.songDao().getById(...)` non-null) sesudah playlist dihapus.
  `deletePlaylist` tidak boleh menghapus katalog lagu — saat ini memang
  tidak (`MusicDao.kt:72-73` hanya menghapus dari `playlists`) — tetapi
  tidak ada tes yang akan menangkap bila seseorang keliru menambahkan
  penghapusan lagu ke sana.

### C5. `LibraryTest` — `removeFavorite` / `deletePlaylist` atas id yang tidak ada tidak diuji

- **Tes:** tidak ada.
- **Produksi:** `MusicDao.kt:33-34` (`DELETE FROM favorites WHERE songId = ...`),
  `MusicDao.kt:72-73` (`DELETE FROM playlists WHERE id = ...`).
- **Catatan:** kedua DELETE adalah no-op yang aman atas id tak dikenal, dan
  `deletePlaylist` (`LibraryRepository.kt:73-80`) juga aman. Tes negatif
  sebaris per kasus akan mengunci perilaku ini.

### C6. `LibraryTest` — `getDownloads()` kosong dan urutan `startedAt DESC` tidak diuji

- **Tes:** `LibraryTest.kt:154-163` hanya satu unduhan.
- **Produksi:** `MusicDao.kt:141-143` (`ORDER BY startedAt DESC`).
- **Catatan:** urutan dua unduhan dan kasus kosong belum tercakup. Terkait
  B2: tes ini juga tidak meng-assert `fileSize`, `downloadedSize`,
  `startedAt`, `completedAt` dari `Download` yang dikembalikan.

### C7. `LibraryTest` — kontrak `insertIfAbsent` (metadata unduhan tidak tertimpa REPLACE) tidak diuji

- **Tes:** tidak ada.
- **Produksi:** komentar header `LibraryRepository.kt:9-13` menyatakan lagu
  "selalu disimpan dulu ke tabel `songs` (insert-if-absent) agar ... cache
  stream/download di baris itu tidak tertimpa oleh REPLACE", dan
  `MusicDao.kt:11-13` (`IGNORE`) vs `:15-16` (`REPLACE`).
- **Catatan:** tidak ada tes yang membuktikan kontrak ini: tandai lagu
  sebagai terunduh (`markDownloaded`), lalu panggil `addFavorite`/`addHistory`
  atas lagu yang sama, lalu assert `downloadedPath`/`isDownloaded` di
  `songs` tetap utuh. Bila seseorang mengganti `insertIfAbsent` menjadi
  `upsert` di repository, tidak ada tes yang menjadi merah. Ini celah
  cakupan atas komentar kontrak yang eksplisit.

### C8. `LibraryTest` — atomisitas transaksi M4 tidak (dan tidak bisa) diuji oleh tes sekuensial

- **Tes:** `LibraryTest.kt:80-95, 98-110, 143-151`.
- **Produksi:** `withTransaction` di `LibraryRepository.kt:40` (history),
  `:64` (addToPlaylist), `:76` (deletePlaylist), `:105` (enqueue).
- **Catatan:** komentar M4 (`LibraryRepository.kt:36-38, 62-63, 103-104`)
  mengklaim perlindungan terhadap dua pemanggilan bersamaan. Semua tes di
  sini sekuensial dalam satu `runTest`, sehingga klaim konkurensi itu tidak
  pernah diuji — dan memang sulit diuji dengan `runTest` + Room in-memory.
  Dicatat sebagai batasan cakupan, bukan cacat tes: setidaknya satu tes
  dua-pemanggilan-berurutan yang memeriksa hasil akhir (posisi berbeda,
  playCount = 2 — lihat B1) sudah menutup sebagian.

### C9. `EntityTest` — `favoriteEntity_insertDuaKali_tetapSatuBaris` mengklaim `addedAt` terbaru tanpa meng-assert

- **Tes:** `EntityTest.kt:181-192`, komentar baris 184: "REPLACE pada PK yang
  sama: tetap satu baris, addedAt terbaru."
- **Produksi:** `MusicDao.kt:30-31` (`REPLACE`), `FavoriteEntity.kt:11-14`.
- **Catatan:** assertion yang ada (`queryCount == 1`, `isFavorite`,
  `getFavoriteSongs() == [songA]`) semuanya benar dan akan lolos. Tetapi
  klaim "addedAt terbaru" tidak punya assertion — butuh query mentah
  `SELECT addedAt FROM favorites WHERE songId = ?` dan perbandingan
  `== 2000L`. Kecil, tapi komentar tanpa assertion adalah janji yang tidak
  ditepati tes.

### C10. `EntityTest` — `downloadEntity_toDownload_mapping` hanya meng-assert 7 dari 12 field

- **Tes:** `EntityTest.kt:383-408`.
- **Produksi:** `DownloadEntity.kt:53-66` (`toDownload()` memetakan semua 12 field).
- **Catatan:** yang tidak di-assert: `downloadedSize`, `progress`,
  `startedAt`, `completedAt`, `thumbnailUrl`. Pemetaan produksi saat ini
  benar, jadi tes akan lolos — tetapi bila satu field keliru dipetakan
  (mis. `downloadedSize` tertukar dengan `fileSize`), tes tetap hijau.
  Lengkapi kelima assertion tersebut. Hal yang sama, lebih ringan, pada
  `EntityTest.kt:360-380` (`downloadEntity_upsert_menimpaStatus` tidak
  meng-assert `fileSize`/`downloadedSize`/`filePath` hasil baca-balik).

### C11. `EntityTest` — nama kolom `artist`/`album` (`@ColumnInfo`) tidak pernah diuji di skema

- **Tes:** tidak ada.
- **Produksi:** `SongEntity.kt:34` (`@ColumnInfo(name = "artist")`),
  `:36` (`@ColumnInfo(name = "album")`); komentar `SongEntity.kt:9-10`
  menyatakan nama kolom mengikuti skema APK asli.
- **Catatan:** `songsTable_tidakPunyaKolomStreamUrl_M14` (`EntityTest.kt:147-165`)
  memeriksa keberadaan kolom `downloadedPath`/`isDownloaded`/`downloadedAt`
  di `sqlite_master`, tetapi tidak memeriksa `artist`/`album`. Bila rename
  kolom ini hilang (field menjadi kolom `artistName`/`albumName`), tidak
  ada tes yang menangkapnya — padahal kompatibilitas skema dengan APK asli
  adalah alasan rename itu ada.

### C12. `EntityTest` — tes pinning M9 dan tes versi skema akan gagal bila proposal FK diterapkan (by design, tapi harus dicatat)

- **Tes:** `EntityTest.kt:290-315`
  (`playlistSongEntity_hapusPlaylistLangsung_meninggalkanYatim_dokumentasiM9`,
  meng-assert baris yatim **tetap ada** = 1) dan `EntityTest.kt:168-178`
  (`database_version_dua_M14`, meng-assert `version == 2`).
- **Produksi:** `PlaylistSongEntity.kt:13-16` (tanpa `foreignKeys`),
  `MusicDatabase.kt:25` (`version = 2`); proposal di
  `docs/analysis/fixes/room-foreign-keys-indices.md` (status PROPOSAL,
  belum diterapkan; mengusulkan FK cascade + naik ke v3).
- **Catatan:** kedua tes ini **benar sebagai pinning test** atas kondisi
  saat ini — verifikasi penalaran: `PlaylistDao.delete`
  (`MusicDao.kt:72-73`) adalah DELETE telanjang dan tidak ada FK, jadi
  baris yatim memang tersisa; `version` memang 2. Tetapi keduanya adalah
  tes yang **sengaja harus dibalik/diubah** pada saat proposal diterapkan:
  tes M9 harus meng-assert yatim = 0, tes versi harus meng-assert 3.
  Komentar di dalam kedua tes sudah mendokumentasikan hal ini
  (`EntityTest.kt:291-299, 169-173`) — bagus. Dicatat di sini agar koordinator
  tidak mengira keduanya "rusak" ketika proposal dieksekusi; mereka adalah
  alarm yang memang dirancang berbunyi saat itu. Sisi lain yang belum
  tercakup: tidak ada tes pinning untuk anak yatim di tabel lain
  (`favorites`/`history`/`queue`/`downloads` menunjuk `songId` yang tidak
  ada di `songs`) — semuanya juga tanpa FK, dan tidak ada tes yang
  membuktikan maupun melarangnya.

### C13. `EntityTest` — tidak ada tes untuk indeks (karena memang tidak ada indeks)

- **Tes:** tidak ada.
- **Produksi:** grep `foreignKeys|Index|indices` atas seluruh
  `app/src/main/java/com/musictoday/data/local/*.kt` mengembalikan kosong.
- **Catatan:** semua JOIN DAO (`MusicDao.kt:39-43, 54-58, 84-88, 101-107,
  124-128`) memakai `ON s.id = <tabel>.songId` tanpa indeks pada kolom
  `songId` anak. Ini konsisten dengan temuan proposal FK
  (`docs/analysis/fixes/room-foreign-keys-indices.md` §1.3). Bukan cacat
  tes — tetapi tidak ada tes kinerja/skema yang akan menangkap bila indeks
  ditambahkan lalu hilang kembali. Catatan saja; prioritas rendah untuk
  library kecil.

### C14. Kualitas penulisan tes yang sudah benar (dicatat agar tidak "diperbaiki" keliru)

- `LibraryTest.kt:80-87` (`addHistory_newestFirst`) memakai `playedAt`
  eksplisit (M15) — benar, menghindari `Thread.sleep` yang flaky.
- `LibraryTest.kt:126-140` memakai `associateBy` sehingga imun terhadap
  urutan playlist (lihat B5) — benar.
- `EntityTest.kt:126-144` menguji `insertIfAbsent` (IGNORE) dan `upsert`
  (REPLACE) sebagai pasangan kontras — benar dan konsisten dengan
  `MusicDao.kt:11-16`.
- `EntityTest.kt:249-270` (composite PK menimpa posisi) dan `:273-287`
  (lagu sama di dua playlist) — benar dan konsisten dengan
  `PlaylistSongEntity.kt:13` dan `MusicDao.kt:78-79`.
- `EntityTest.kt:147-165` (M14) memeriksa `sqlite_master` secara langsung,
  termasuk sanity check kolom yang harus tetap ada — benar; satu-satunya
  risiko adalah B3.
- `setUp`/`tearDown` di kedua file (`LibraryTest.kt:40-52`,
  `EntityTest.kt:52-64`) membuat DB in-memory baru per tes — isolasi antar
  tes sudah benar. `allowMainThreadQueries()` tepat untuk tes.
- Tidak ada tes di kedua file yang menguji kode yang sudah tidak ada/diubah:
  semua fungsi repository/DAO/entity yang dirujuk masih ada di HEAD `4126baf`
  dengan signature yang sama. Satu-satunya anakronisme adalah komentar
  `LibraryTest.kt:14-17` ("Ditulis DULU sebelum implementasi (TDD)") yang
  kini hanya historis — bukan cacat.

---

## Verifikasi yang sudah dilakukan (baca-saja)

- `LibraryTest.kt` (164 baris) dibaca penuh; `EntityTest.kt` (441 baris) dibaca penuh.
- `LibraryRepository.kt` (137 baris), `MusicDao.kt` (147 baris),
  `MusicDatabase.kt` (53 baris), dan ketujuh entity dibaca penuh.
- `grep -n RunWith|Robolectric` atas `LibraryTest.kt`: kosong; atas
  `EntityTest.kt`: baris 16-17, 38. `git show b65f2ec:.../LibraryTest.kt`:
  anotasi tidak pernah ada sejak commit pertama file.
- `grep foreignKeys|Index|indices` atas `data/local/*.kt` (produksi): kosong —
  mengonfirmasi tidak ada FK/indeks di skema saat ini.
- `app/build.gradle.kts:101-104`: dependensi tes (test core, Robolectric 4.13,
  coroutines-test, room-testing) sudah dideklarasikan; `compileSdk`/`targetSdk` 35.
- `docs/analysis/fixes/room-foreign-keys-indices.md` dibaca: proposal FK
  cascade + indeks masih PROPOSAL, belum diterapkan.
- Tidak ada file yang diubah kecuali laporan ini. Tidak ada Gradle yang
  dijalankan. Tidak ada commit.

## Yang harus dilakukan setelah blocker Gradle teratasi (urutan saran)

1. Perbaiki A1 (tambah `@RunWith(RobolectricTestRunner::class)` ke LibraryTest)
   — satu-satunya perbaikan yang memblokir seluruh file.
2. Jalankan `./gradlew :app:testDebugUnitTest --tests
   "com.musictoday.data.local.*"` dan konfirmasi B1–B4 dengan hasil nyata
   (khususnya B3 `android_metadata` dan B4 fallback SDK 35).
3. Tambahkan assertion B1 (playCount = 2) dan B2 (baris `songs` sesudah
   `markDownloaded`).
4. Terapkan catatan C1–C13 sesuai prioritas pemilik Task 4; C12 hanya
   relevan bila proposal FK dieksekusi.
