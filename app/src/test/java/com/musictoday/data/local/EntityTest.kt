package com.musictoday.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes entity / skema Room in-memory (agen ROOM/LIBRARY #5).
 *
 * Cakupan: nilai default tiap entity, constraint unik (PK + composite PK),
 * mapping entity <-> model, dan pembuktian runtime penghapusan kolom mati
 * M14 (`SongEntity.streamUrl` / `streamUrlExpiry` tidak ada lagi di skema).
 *
 * BELUM TERVERIFIKASI: tidak bisa dieksekusi di VM ini — Gradle memicu
 * approval yang timeout (blocker I7, sama seperti LibraryTest /
 * PlayerRepositoryTest). Ditulis memakai pola Room in-memory +
 * Robolectric + `runTest` dan memakai timestamp eksplisit
 * di semua tempat (tanpa `Thread.sleep`, lihat M15).
 * Jalankan dengan: `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.data.local.EntityTest"` setelah blocker Gradle teratasi.
 *
 * Catatan: file ini TIDAK menguji `LibraryRepository` (itu ranah
 * LibraryTest) dan TIDAK menguji DAO panas yang sedang diubah agen
 * revisi putaran 2 — hanya perilaku entity + skema yang stabil.
 *
 * Tambahan audit 2026-12-22 (agen A3): tes DAO-level untuk metode yang
 * dipakai produksi tapi belum teruji di sini — `SongDao.markDownloaded`
 * (nilai eksak), `FavoriteDao.delete`, `PlaylistSongDao.getMaxPosition` /
 * `delete` / `deleteSongsForPlaylist` / `getAllSongsByPlaylist`, dan
 * `QueueDao.getMaxPosition` (nilai non-kosong + clear). `DownloadDao`
 * (delete + tie-break getAll), tie-break `HistoryDao`/`PlaylistDao`,
 * dan transaksi atomik `LibraryRepository` sudah dikerjakan agen A6
 * (komit bfff37c, gelombang yang sama) — tidak diduplikasi di sini.
 */
@RunWith(RobolectricTestRunner::class)
class EntityTest {

    private lateinit var db: MusicDatabase

    private val songA = Song(
        id = "AAA111",
        title = "Lagu A",
        artistName = "Artis A",
        albumName = "Album A",
        durationSeconds = 180,
        thumbnailUrl = "https://example.com/a.jpg",
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ---------- Helper ----------

    /** Satu kolom string dari query mentah, atau null bila tidak ada baris. */
    private fun querySingleString(sql: String, vararg args: Any): String? {
        val cursor = db.openHelper.readableDatabase
            .query(SimpleSQLiteQuery(sql, args))
        cursor.use {
            return if (it.moveToFirst()) it.getString(0) else null
        }
    }

    private fun querySingleInt(sql: String, vararg args: Any): Int? {
        val cursor = db.openHelper.readableDatabase
            .query(SimpleSQLiteQuery(sql, args))
        cursor.use {
            return if (it.moveToFirst()) it.getInt(0) else null
        }
    }

    private fun queryCount(table: String, where: String = "", vararg args: Any): Int {
        val sql = "SELECT COUNT(*) FROM $table" + if (where.isBlank()) "" else " WHERE $where"
        return querySingleInt(sql, *args) ?: -1
    }

    // ---------- SongEntity: default + mapping ----------

    @Test
    fun songEntity_nilaiDefault() {
        val entity = SongEntity(
            id = "AAA111",
            title = "Lagu A",
            artistName = "Artis A",
            albumName = "Album A",
            durationSeconds = 180,
        )

        assertNull(entity.artistId)
        assertNull(entity.albumId)
        assertNull(entity.thumbnailUrl)
        assertFalse(entity.explicit)
        assertEquals(0, entity.plays)
        assertNull(entity.downloadedPath)
        assertFalse(entity.isDownloaded)
        assertNull(entity.downloadedAt)
        assertNull(entity.localThumbnailPath)
        assertNull(entity.artistThumbnailUrl)
    }

    @Test
    fun song_toEntity_toSong_roundTrip() {
        val entity = songA.toEntity()
        assertEquals(songA, entity.toSong())
        // toEntity() membuat baris katalog baru: field unduhan/play
        // tidak dibawa dari model Song (bukan bagian dari Song).
        assertFalse(entity.isDownloaded)
        assertEquals(0, entity.plays)
    }

    // ---------- SongEntity: constraint unik ----------

    @Test
    fun songEntity_insertIfAbsent_duplikatDiabaikan() = runTest {
        db.songDao().insertIfAbsent(songA.toEntity())
        // Upsert kedua dengan judul berbeda harus DIABAIKAN (IGNORE).
        db.songDao().insertIfAbsent(songA.toEntity().copy(title = "Judul Lain"))

        assertEquals(1, queryCount("songs"))
        assertEquals("Lagu A", db.songDao().getById(songA.id)?.title)
    }

    @Test
    fun songEntity_upsert_duplikatMenimpa() = runTest {
        db.songDao().upsert(songA.toEntity())
        db.songDao().upsert(songA.toEntity().copy(title = "Judul Baru"))

        assertEquals(1, queryCount("songs"))
        assertEquals("Judul Baru", db.songDao().getById(songA.id)?.title)
    }

    // ---------- M14: kolom streamUrl mati sudah tidak ada di skema ----------

    @Test
    fun songsTable_tidakPunyaKolomStreamUrl_M14() {
        // Bukti runtime penghapusan M14: definisi tabel `songs` di
        // sqlite_master tidak boleh menyebut streamUrl / streamUrlExpiry.
        // (Dulu: streamUrlExpiry = epoch millis, sementara
        // SongStream.expires_in_seconds = durasi relatif — satuannya
        // tidak cocok, dan tidak ada pembaca/penulis kolom itu.)
        val createSql = querySingleString(
            "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'songs'",
        )
        assertTrue("tabel songs harus ada di skema", createSql != null)
        val sql = createSql!!
        assertFalse(sql.contains("streamUrl"))
        assertFalse(sql.contains("streamUrlExpiry"))
        // Kolom yang harus tetap ada (sanity check: tes ini membaca
        // tabel yang benar, bukan string kosong).
        assertTrue(sql.contains("downloadedPath"))
        assertTrue(sql.contains("isDownloaded"))
        assertTrue(sql.contains("downloadedAt"))
    }

    @Test
    fun database_version_dua_M14() {
        // Skema saat ini v2 (naik dari v1 saat M14 menghapus kolom).
        // Bila proposal FK cascade (docs/analysis/fixes/
        // room-foreign-keys-indices.md) diterapkan, versi naik ke v3
        // dan angka di sini harus ikut diubah.
        //
        // Versi dibaca dari PRAGMA user_version di DB yang sudah
        // dibuka, BUKAN dari refleksi anotasi @Database: anotasi itu
        // ber-retensi BINARY (lihat referensi API Android), jadi
        // getAnnotation() selalu mengembalikan null saat runtime dan
        // assertEquals(2, null) selalu gagal — padahal versi produksi
        // memang 2. Room/SQLiteOpenHelper menulis versi @Database ke
        // user_version saat DB dibuat, jadi ini tetap membuktikan
        // versi skema runtime yang sebenarnya.
        assertEquals(2, querySingleInt("PRAGMA user_version"))
    }

    // ---------- FavoriteEntity ----------

    @Test
    fun favoriteEntity_insertDuaKali_tetapSatuBaris() = runTest {
        db.songDao().insertIfAbsent(songA.toEntity())
        db.favoriteDao().insert(FavoriteEntity(songId = songA.id, addedAt = 1000L))
        // REPLACE pada PK yang sama: tetap satu baris, addedAt terbaru.
        db.favoriteDao().insert(FavoriteEntity(songId = songA.id, addedAt = 2000L))

        assertEquals(1, queryCount("favorites"))
        assertTrue(db.favoriteDao().isFavorite(songA.id))
        // DAO mengembalikan SongEntity — petakan ke model Song dulu:
        // Song != SongEntity, assertEquals langsung selalu gagal.
        assertEquals(listOf(songA), db.favoriteDao().getFavoriteSongs().map { it.toSong() })
    }

    @Test
    fun favoriteDao_getFavoriteSongs_addedAtSama_rowidTieBreak() = runTest {
        // Tes untuk tie-break ORDER BY f.addedAt DESC, f.rowid DESC
        // (perbaikan 07:48 WIB): dua favorit dalam milidetik yang sama
        // (addedAt identik) harus tetap terurut deterministik — yang
        // terakhir ditambah dulu. Sebelum ada tes ini, tie-break itu
        // tidak terbukti oleh tes apa pun.
        val songB = Song(
            id = "BBB222",
            title = "Lagu B",
            artistName = "Artis B",
            albumName = "Album B",
            durationSeconds = 240,
            thumbnailUrl = null,
        )
        db.songDao().insertIfAbsent(songA.toEntity())
        db.songDao().insertIfAbsent(songB.toEntity())
        db.favoriteDao().insert(FavoriteEntity(songId = songA.id, addedAt = 1000L))
        db.favoriteDao().insert(FavoriteEntity(songId = songB.id, addedAt = 1000L))

        assertEquals(
            listOf(songB, songA),
            db.favoriteDao().getFavoriteSongs().map { it.toSong() },
        )
    }

    // ---------- HistoryEntity ----------

    @Test
    fun historyEntity_defaultPlayCountSatu() {
        val entry = HistoryEntity(songId = songA.id, playedAt = 1000L)
        assertEquals(1, entry.playCount)
        assertEquals(1000L, entry.playedAt)
    }

    @Test
    fun historyEntity_upsert_menimpaPlayCount() = runTest {
        db.songDao().insertIfAbsent(songA.toEntity())
        db.historyDao().upsert(HistoryEntity(songId = songA.id, playedAt = 1000L, playCount = 1))
        db.historyDao().upsert(HistoryEntity(songId = songA.id, playedAt = 2000L, playCount = 2))

        assertEquals(1, queryCount("history"))
        assertEquals(2, db.historyDao().getById(songA.id)?.playCount)
        assertEquals(2000L, db.historyDao().getById(songA.id)?.playedAt)
    }

    // ---------- PlaylistEntity ----------

    @Test
    fun playlistEntity_idAutoGenerate_danDefault() = runTest {
        val id = db.playlistDao().insert(PlaylistEntity(name = "Campuran"))
        assertTrue(id > 0)

        val readBack = db.playlistDao().getById(id)
        assertEquals("Campuran", readBack?.name)
        assertNull(readBack?.description)
        assertNull(readBack?.coverImageUrl)
        assertTrue((readBack?.createdAt ?: 0L) > 0L)
        assertTrue((readBack?.updatedAt ?: 0L) > 0L)
    }

    @Test
    fun playlistEntity_toPlaylist_mapping() {
        val entity = PlaylistEntity(
            id = 7L,
            name = "Campuran",
            description = "Desc",
            createdAt = 1000L,
            updatedAt = 2000L,
            coverImageUrl = "https://example.com/c.jpg",
        )
        val playlist = entity.toPlaylist()
        assertEquals(7L, playlist.id)
        assertEquals("Campuran", playlist.name)
        assertEquals("Desc", playlist.description)
        assertEquals(1000L, playlist.createdAt)
        assertEquals(2000L, playlist.updatedAt)
        assertEquals("https://example.com/c.jpg", playlist.coverImageUrl)
    }

    // ---------- PlaylistSongEntity: composite PK ----------

    @Test
    fun playlistSongEntity_compositePk_duplikatMenimpaPosisi() = runTest {
        db.songDao().insertIfAbsent(songA.toEntity())
        val playlistId = db.playlistDao().insert(PlaylistEntity(name = "P"))

        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = playlistId, songId = songA.id, position = 0),
        )
        // PK (playlistId, songId) sama + REPLACE: tetap satu baris,
        // posisi menjadi yang terbaru.
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = playlistId, songId = songA.id, position = 5),
        )

        assertEquals(1, queryCount("playlist_songs"))
        assertEquals(
            5,
            querySingleInt(
                "SELECT position FROM playlist_songs WHERE playlistId = ? AND songId = ?",
                playlistId, songA.id,
            ),
        )
    }

    @Test
    fun playlistSongEntity_laguSama_diDuaPlaylist() = runTest {
        db.songDao().insertIfAbsent(songA.toEntity())
        val id1 = db.playlistDao().insert(PlaylistEntity(name = "Satu"))
        val id2 = db.playlistDao().insert(PlaylistEntity(name = "Dua"))
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = id1, songId = songA.id, position = 0),
        )
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = id2, songId = songA.id, position = 0),
        )

        assertEquals(2, queryCount("playlist_songs"))
        // DAO mengembalikan SongEntity — petakan ke model Song dulu.
        assertEquals(listOf(songA), db.playlistSongDao().getSongsForPlaylist(id1).map { it.toSong() })
        assertEquals(listOf(songA), db.playlistSongDao().getSongsForPlaylist(id2).map { it.toSong() })
    }

    @Test
    fun playlistSongDao_delete_menghapusSatuLaguSaja() = runTest {
        val songB = Song(
            id = "BBB222",
            title = "Lagu B",
            artistName = "Artis B",
            albumName = "Album B",
            durationSeconds = 240,
            thumbnailUrl = null,
        )
        db.songDao().insertIfAbsent(songA.toEntity())
        db.songDao().insertIfAbsent(songB.toEntity())
        val playlistId = db.playlistDao().insert(PlaylistEntity(name = "P"))
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = playlistId, songId = songA.id, position = 0),
        )
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = playlistId, songId = songB.id, position = 1),
        )

        db.playlistSongDao().delete(playlistId, songA.id)

        assertEquals(1, queryCount("playlist_songs"))
        assertEquals(
            listOf(songB),
            db.playlistSongDao().getSongsForPlaylist(playlistId).map { it.toSong() },
        )
    }

    @Test
    fun playlistSongEntity_hapusPlaylistLangsung_meninggalkanYatim_dokumentasiM9() = runTest {
        // PINNING TEST — mendokumentasikan celah yang masih ada:
        // entity `playlist_songs` TIDAK punya FOREIGN KEY ... ON DELETE
        // CASCADE, jadi `PlaylistDao.delete()` langsung (tanpa
        // `deleteSongsForPlaylist` seperti di
        // `LibraryRepository.deletePlaylist`) meninggalkan baris yatim.
        // Tes ini harus DIBALIK (assert baris ikut terhapus) begitu
        // proposal di docs/analysis/fixes/room-foreign-keys-indices.md
        // diterapkan.
        db.songDao().insertIfAbsent(songA.toEntity())
        val playlistId = db.playlistDao().insert(PlaylistEntity(name = "P"))
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = playlistId, songId = songA.id, position = 0),
        )

        db.playlistDao().delete(playlistId)

        assertNull(db.playlistDao().getById(playlistId))
        assertEquals(
            "baris playlist_songs yatim — belum ada FK cascade di entity",
            1,
            queryCount("playlist_songs", "playlistId = ?", playlistId),
        )
    }

    @Test
    fun queueDao_getMaxPosition_dbKosong_minusSatu() = runTest {
        // COALESCE(MAX(position), -1): antrean kosong → posisi pertama
        // yang dihitung repository adalah 0. Tanpa COALESCE, MAX di
        // tabel kosong mengembalikan NULL dan Room melempar.
        assertEquals(-1, db.queueDao().getMaxPosition())
        assertEquals(-1, db.playlistSongDao().getMaxPosition(1L))
    }

    // ---------- QueueEntity ----------

    @Test
    fun queueEntity_idAutoGenerate_danUrutanPosisi() = runTest {
        val songB = Song(
            id = "BBB222",
            title = "Lagu B",
            artistName = "Artis B",
            albumName = "Album B",
            durationSeconds = 240,
            thumbnailUrl = null,
        )
        db.songDao().insertIfAbsent(songA.toEntity())
        db.songDao().insertIfAbsent(songB.toEntity())

        // QueueDao.insert tidak mengembalikan rowId (Unit) — id
        // AUTOINCREMENT hanya diverifikasi lewat perilaku: dua baris
        // berbeda tersimpan dan terbaca terurut posisi.
        db.queueDao().insert(QueueEntity(songId = songB.id, position = 1))
        db.queueDao().insert(QueueEntity(songId = songA.id, position = 0))

        assertEquals(2, queryCount("queue"))
        // DAO mengembalikan SongEntity — petakan ke model Song dulu.
        assertEquals(listOf(songA, songB), db.queueDao().getQueueSongs().map { it.toSong() })
        db.queueDao().clear()
        assertTrue(db.queueDao().getQueueSongs().isEmpty())
    }

    // ---------- DownloadEntity ----------

    @Test
    fun downloadEntity_defaultStatusPending() {
        val entity = DownloadEntity(songId = songA.id, startedAt = 1000L)
        assertEquals(DownloadStatus.PENDING, entity.status)
        assertEquals(0, entity.progress)
        assertEquals(0L, entity.fileSize)
        assertEquals(0L, entity.downloadedSize)
        assertNull(entity.filePath)
        assertNull(entity.completedAt)
        assertNull(entity.quality)
        assertNull(entity.lyricsPlain)
        assertNull(entity.lyricsSynced)
        assertNull(entity.thumbnailUrl)
    }

    @Test
    fun downloadEntity_upsert_menimpaStatus() = runTest {
        db.downloadDao().upsert(DownloadEntity(songId = songA.id, startedAt = 1000L))
        db.downloadDao().upsert(
            DownloadEntity(
                songId = songA.id,
                startedAt = 1000L,
                status = DownloadStatus.COMPLETED,
                filePath = "/tmp/AAA111.opus",
                fileSize = 1234L,
                downloadedSize = 1234L,
                progress = 100,
                completedAt = 2000L,
            ),
        )

        assertEquals(1, queryCount("downloads"))
        val readBack = db.downloadDao().getBySongId(songA.id)
        assertEquals(DownloadStatus.COMPLETED, readBack?.status)
        assertEquals(100, readBack?.progress)
        assertEquals(2000L, readBack?.completedAt)
    }

    @Test
    fun downloadEntity_toDownload_mapping() {
        val entity = DownloadEntity(
            songId = songA.id,
            filePath = "/tmp/AAA111.opus",
            fileSize = 1234L,
            downloadedSize = 1234L,
            status = DownloadStatus.COMPLETED,
            progress = 100,
            startedAt = 1000L,
            completedAt = 2000L,
            quality = "opus",
            lyricsPlain = "la la",
            lyricsSynced = "[00:01.00] la",
            thumbnailUrl = "https://example.com/a.jpg",
        )
        val download = entity.toDownload()
        assertEquals(songA.id, download.songId)
        assertEquals("/tmp/AAA111.opus", download.filePath)
        assertEquals(1234L, download.fileSize)
        assertEquals(DownloadStatus.COMPLETED, download.status)
        assertEquals("opus", download.quality)
        assertEquals("la la", download.lyricsPlain)
        assertEquals("[00:01.00] la", download.lyricsSynced)
    }

    @Test
    fun downloadDao_delete_menghapusBaris() = runTest {
        db.downloadDao().upsert(DownloadEntity(songId = songA.id, startedAt = 1000L))
        assertEquals(1, queryCount("downloads"))

        db.downloadDao().delete(songA.id)

        assertEquals(0, queryCount("downloads"))
        assertNull(db.downloadDao().getBySongId(songA.id))
        // Hapus id yang tidak ada harus no-op, bukan exception.
        db.downloadDao().delete(songA.id)
    }

    @Test
    fun downloadDao_getAll_startedAtSama_rowidTieBreak() = runTest {
        // Tie-break ORDER BY startedAt DESC, rowid DESC: dua unduhan
        // dalam milidetik yang sama tetap terurut — upsert terakhir dulu.
        val songB = Song(
            id = "BBB222",
            title = "Lagu B",
            artistName = "Artis B",
            albumName = "Album B",
            durationSeconds = 240,
            thumbnailUrl = null,
        )
        db.downloadDao().upsert(DownloadEntity(songId = songA.id, startedAt = 1000L))
        db.downloadDao().upsert(DownloadEntity(songId = songB.id, startedAt = 1000L))

        assertEquals(
            listOf(songB.id, songA.id),
            db.downloadDao().getAll().map { it.songId },
        )
    }

    // ---------- getById: id tidak ada → null ----------

    @Test
    fun dao_getById_idTidakAda_null() = runTest {
        assertNull(db.songDao().getById("TIDAK-ADA"))
        assertNull(db.historyDao().getById("TIDAK-ADA"))
        assertNull(db.playlistDao().getById(9999L))
        assertNull(db.downloadDao().getBySongId("TIDAK-ADA"))
        assertFalse(db.favoriteDao().isFavorite("TIDAK-ADA"))
    }

    // ---------- SongDao.markDownloaded ----------

    @Test
    fun songDao_markDownloaded_mengisiKolomUnduhan() = runTest {
        db.songDao().insertIfAbsent(songA.toEntity())
        db.songDao().markDownloaded(songA.id, "/tmp/AAA111.opus", 5000L)

        val readBack = db.songDao().getById(songA.id)
        assertNotNull(readBack)
        assertEquals("/tmp/AAA111.opus", readBack!!.downloadedPath)
        assertTrue(readBack.isDownloaded)
        assertEquals(5000L, readBack.downloadedAt)
        // UPDATE hanya menyentuh kolom unduhan — metadata katalog utuh.
        assertEquals("Lagu A", readBack.title)
        assertEquals(0, readBack.plays)
    }

    // ---------- FavoriteDao.delete ----------

    @Test
    fun favoriteDao_delete_menghapusFavorit() = runTest {
        db.songDao().insertIfAbsent(songA.toEntity())
        db.favoriteDao().insert(FavoriteEntity(songId = songA.id, addedAt = 1000L))
        assertTrue(db.favoriteDao().isFavorite(songA.id))

        db.favoriteDao().delete(songA.id)

        assertFalse(db.favoriteDao().isFavorite(songA.id))
        assertEquals(0, queryCount("favorites"))
        // DELETE tanpa baris cocok harus no-op, bukan exception.
        db.favoriteDao().delete(songA.id)
    }

    // ---------- PlaylistSongDao: getMaxPosition / delete ----------

    @Test
    fun playlistSongDao_getMaxPosition_danDelete() = runTest {
        val songB = Song(
            id = "BBB222",
            title = "Lagu B",
            artistName = "Artis B",
            albumName = "Album B",
            durationSeconds = 240,
            thumbnailUrl = null,
        )
        db.songDao().insertIfAbsent(songA.toEntity())
        db.songDao().insertIfAbsent(songB.toEntity())
        val playlistId = db.playlistDao().insert(PlaylistEntity(name = "P"))

        assertEquals(-1, db.playlistSongDao().getMaxPosition(playlistId))
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = playlistId, songId = songA.id, position = 0),
        )
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = playlistId, songId = songB.id, position = 1),
        )
        assertEquals(1, db.playlistSongDao().getMaxPosition(playlistId))

        db.playlistSongDao().delete(playlistId, songB.id)
        assertEquals(0, db.playlistSongDao().getMaxPosition(playlistId))
        assertEquals(1, queryCount("playlist_songs"))

        db.playlistSongDao().deleteSongsForPlaylist(playlistId)
        assertEquals(0, queryCount("playlist_songs"))
        assertEquals(-1, db.playlistSongDao().getMaxPosition(playlistId))
    }

    // ---------- PlaylistSongDao.getAllSongsByPlaylist ----------

    @Test
    fun playlistSongDao_getAllSongsByPlaylist_mengelompokkanSemuaPlaylist() = runTest {
        val songB = Song(
            id = "BBB222",
            title = "Lagu B",
            artistName = "Artis B",
            albumName = "Album B",
            durationSeconds = 240,
            thumbnailUrl = null,
        )
        db.songDao().insertIfAbsent(songA.toEntity())
        db.songDao().insertIfAbsent(songB.toEntity())
        val id1 = db.playlistDao().insert(PlaylistEntity(name = "Satu"))
        val id2 = db.playlistDao().insert(PlaylistEntity(name = "Dua"))
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = id1, songId = songA.id, position = 0),
        )
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = id1, songId = songB.id, position = 1),
        )
        db.playlistSongDao().insert(
            PlaylistSongEntity(playlistId = id2, songId = songA.id, position = 0),
        )

        val pairs = db.playlistSongDao().getAllSongsByPlaylist()
        assertEquals(3, pairs.size)
        // ORDER BY playlistId, position ASC (kontrak M10).
        assertEquals(listOf(id1, id1, id2), pairs.map { it.playlistId })
        assertEquals(listOf(songA.id, songB.id, songA.id), pairs.map { it.song.id })
        assertEquals(listOf("Lagu A", "Lagu B", "Lagu A"), pairs.map { it.song.title })
    }

    // ---------- QueueDao.getMaxPosition ----------

    @Test
    fun queueDao_getMaxPosition_kosongMinusSatu() = runTest {
        assertEquals(-1, db.queueDao().getMaxPosition())
        db.queueDao().insert(QueueEntity(songId = songA.id, position = 0))
        assertEquals(0, db.queueDao().getMaxPosition())
        db.queueDao().insert(QueueEntity(songId = songA.id, position = 2))
        assertEquals(2, db.queueDao().getMaxPosition())
        db.queueDao().clear()
        assertEquals(-1, db.queueDao().getMaxPosition())
    }

    // ---------- Sanity: semua 7 tabel ada ----------

    @Test
    fun semuaTujuhTabel_adaDiSkema() {
        val expected = listOf(
            "songs", "favorites", "history", "playlists",
            "playlist_songs", "queue", "downloads",
        )
        for (table in expected) {
            val sql = querySingleString(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
                table,
            )
            assertEquals("tabel $table harus ada", table, sql)
        }
        // Tidak ada tabel kejutan di luar ketujuh itu (selain tabel
        // internal Room: room_master_table + indeks sqlite_sequence —
        // dan tabel platform android_metadata, yang dibuat lapisan
        // SQLite Android sendiri saat koneksi dibuka
        // (SQLiteConnection.setLocaleFromConfiguration), bukan oleh
        // aplikasi/Room).
        val count = querySingleInt(
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' " +
                "AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' " +
                "AND name != 'android_metadata'",
        )
        assertEquals(7, count)
    }

    // ---------- Sanity: id playlist berbeda = playlist berbeda ----------

    @Test
    fun playlistEntity_duaInsert_idBerbeda() = runTest {
        val id1 = db.playlistDao().insert(PlaylistEntity(name = "Satu"))
        val id2 = db.playlistDao().insert(PlaylistEntity(name = "Dua"))
        assertNotEquals(id1, id2)
        assertEquals(2, queryCount("playlists"))
    }
}
