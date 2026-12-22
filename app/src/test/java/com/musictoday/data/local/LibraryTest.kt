package com.musictoday.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes Room in-memory untuk LibraryRepository (Task 4).
 * Ditulis DULU sebelum implementasi (TDD).
 */
@RunWith(RobolectricTestRunner::class)
class LibraryTest {

    private lateinit var db: MusicDatabase
    private lateinit var repository: LibraryRepository

    private val songA = Song(
        id = "AAA111",
        title = "Lagu A",
        artistName = "Artis A",
        albumName = "Album A",
        durationSeconds = 180,
        thumbnailUrl = "https://example.com/a.jpg",
    )
    private val songB = Song(
        id = "BBB222",
        title = "Lagu B",
        artistName = "Artis B",
        albumName = "Album B",
        durationSeconds = 240,
        thumbnailUrl = "https://example.com/b.jpg",
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LibraryRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun addFavorite_thenReadBack() = runTest {
        repository.addFavorite(songA)

        assertTrue(repository.isFavorite(songA.id))
        assertEquals(listOf(songA), repository.getFavorites())
    }

    @Test
    fun addFavoriteTwice_noDuplicate() = runTest {
        repository.addFavorite(songA)
        repository.addFavorite(songA)

        assertEquals(listOf(songA), repository.getFavorites())
    }

    @Test
    fun removeFavorite_thenNotFavorite() = runTest {
        repository.addFavorite(songA)
        repository.removeFavorite(songA.id)

        assertFalse(repository.isFavorite(songA.id))
        assertTrue(repository.getFavorites().isEmpty())
    }

    @Test
    fun addHistory_newestFirst() = runTest {
        // M15: playedAt eksplisit — urutan DESC deterministik tanpa
        // bergantung pada jeda jam sistem (dulu Thread.sleep(10), flaky).
        repository.addHistory(songA, playedAt = 1000L)
        repository.addHistory(songB, playedAt = 2000L)

        assertEquals(listOf(songB, songA), repository.getHistory())
    }

    @Test
    fun addHistoryTwice_sameSongOnceWithPlayCount() = runTest {
        repository.addHistory(songA, playedAt = 1000L)
        repository.addHistory(songA, playedAt = 2000L)

        assertEquals(listOf(songA), repository.getHistory())
        // Nama tes ini menjanjikan playCount — sebelumnya tidak pernah
        // di-assert, jadi increment atomik M4 tidak teruji sama sekali.
        assertEquals(2, db.historyDao().getById(songA.id)?.playCount)
        assertEquals(2000L, db.historyDao().getById(songA.id)?.playedAt)
    }

    @Test
    fun createPlaylist_addSongs_playlistContainsSongs() = runTest {
        val playlistId = repository.createPlaylist("Campuran")
        assertTrue(playlistId > 0)

        repository.addToPlaylist(playlistId, songA)
        repository.addToPlaylist(playlistId, songB)

        val playlists = repository.getPlaylists()
        assertEquals(1, playlists.size)
        assertEquals("Campuran", playlists[0].playlist.name)
        assertEquals(listOf(songA, songB), playlists[0].songs)
    }

    @Test
    fun deletePlaylist_menghapusLaguPlaylistJuga() = runTest {
        // M9: hapus playlist tidak boleh meninggalkan baris yatim di
        // playlist_songs.
        val playlistId = repository.createPlaylist("Campuran")
        repository.addToPlaylist(playlistId, songA)
        repository.addToPlaylist(playlistId, songB)

        repository.deletePlaylist(playlistId)

        assertTrue(repository.getPlaylists().isEmpty())
        assertTrue(db.playlistSongDao().getSongsForPlaylist(playlistId).isEmpty())
    }

    @Test
    fun getPlaylists_duaPlaylist_laguTidakTertukar() = runTest {
        // M10: satu query JOIN untuk semua playlist — lagu tiap playlist
        // harus terpetakan ke playlist yang benar.
        val id1 = repository.createPlaylist("Satu")
        val id2 = repository.createPlaylist("Dua")
        repository.addToPlaylist(id1, songA)
        repository.addToPlaylist(id2, songB)
        repository.addToPlaylist(id2, songA)

        val playlists = repository.getPlaylists()
        assertEquals(2, playlists.size)
        val byId = playlists.associateBy { it.playlist.id }
        assertEquals(listOf(songA), byId[id1]?.songs)
        assertEquals(listOf(songB, songA), byId[id2]?.songs)
    }

    @Test
    fun enqueue_thenGetQueueInOrder() = runTest {
        repository.enqueue(songA)
        repository.enqueue(songB)

        assertEquals(listOf(songA, songB), repository.getQueue())

        repository.clearQueue()
        assertTrue(repository.getQueue().isEmpty())
    }

    @Test
    fun markDownloaded_thenGetDownloads() = runTest {
        repository.markDownloaded(songA.id, "/data/data/com.musictoday/files/downloads/AAA111.opus")

        val downloads = repository.getDownloads()
        assertEquals(1, downloads.size)
        assertEquals(songA.id, downloads[0].songId)
        assertEquals("/data/data/com.musictoday/files/downloads/AAA111.opus", downloads[0].filePath)
        assertEquals(DownloadStatus.COMPLETED, downloads[0].status)
        assertEquals(100, downloads[0].progress)
    }

    // ---------- DB kosong / tidak ada ----------

    @Test
    fun emptyDb_semuaGetter_mengembalikanKosong() = runTest {
        assertTrue(repository.getFavorites().isEmpty())
        assertTrue(repository.getHistory().isEmpty())
        assertTrue(repository.getPlaylists().isEmpty())
        assertTrue(repository.getQueue().isEmpty())
        assertTrue(repository.getDownloads().isEmpty())
        assertFalse(repository.isFavorite(songA.id))
        assertNull(db.songDao().getById(songA.id))
        assertNull(db.historyDao().getById(songA.id))
        assertNull(db.playlistDao().getById(1L))
        assertNull(db.downloadDao().getBySongId(songA.id))
    }

    @Test
    fun removeFavorite_laguBukanFavorit_tidakError() = runTest {
        // DELETE tanpa baris yang cocok harus no-op, bukan exception.
        repository.removeFavorite(songA.id)
        assertFalse(repository.isFavorite(songA.id))
        assertTrue(repository.getFavorites().isEmpty())
    }

    @Test
    fun deletePlaylist_idTidakAda_tidakError() = runTest {
        repository.deletePlaylist(9999L)
        assertTrue(repository.getPlaylists().isEmpty())
    }

    // ---------- Riwayat: limit + tie-break ----------

    @Test
    fun getHistory_limit_mengembalikanTerbaruSaja() = runTest {
        val songC = Song(
            id = "CCC333",
            title = "Lagu C",
            artistName = "Artis C",
            albumName = "Album C",
            durationSeconds = 200,
            thumbnailUrl = null,
        )
        repository.addHistory(songA, playedAt = 1000L)
        repository.addHistory(songB, playedAt = 2000L)
        repository.addHistory(songC, playedAt = 3000L)

        // LIMIT 2 harus memotong dari ujung terlama, bukan terbaru.
        assertEquals(listOf(songC, songB), repository.getHistory(limit = 2))
        assertEquals(listOf(songC, songB, songA), repository.getHistory())
    }

    @Test
    fun getHistory_playedAtSama_rowidTieBreak_terakhirDulu() = runTest {
        // Dua lagu diputar dalam milidetik yang sama (playedAt identik):
        // urutan harus tetap deterministik — yang terakhir diputar dulu.
        // Dipecah rowid: upsert REPLACE memberi rowid baru tiap pemutaran.
        repository.addHistory(songA, playedAt = 1000L)
        repository.addHistory(songB, playedAt = 1000L)

        assertEquals(listOf(songB, songA), repository.getHistory())
    }

    // ---------- Unduhan: efek samping ke baris songs ----------

    @Test
    fun markDownloaded_memperbaruiBarisSongs() = runTest {
        // Tes lama hanya membaca tabel downloads — UPDATE ke tabel
        // songs (isDownloaded/downloadedPath/downloadedAt) tidak teruji,
        // dan tanpa baris songs UPDATE itu diam-diam no-op (perbaikan
        // I9 di DownloadWorker memastikan baris songs ada dulu).
        repository.addFavorite(songA)
        repository.markDownloaded(songA.id, "/tmp/AAA111.opus")

        val songRow = db.songDao().getById(songA.id)
        assertNotNull(songRow)
        assertTrue(songRow!!.isDownloaded)
        assertEquals("/tmp/AAA111.opus", songRow.downloadedPath)
        assertNotNull(songRow.downloadedAt)
        assertEquals(1, repository.getDownloads().size)
        assertEquals(DownloadStatus.COMPLETED, repository.getDownloads()[0].status)
    }

    // ---------- Playlist: urutan + tambah-duplikat ----------

    @Test
    fun getPlaylists_urutanTerbaruDulu_walauCreatedAtSama() = runTest {
        // Dua playlist dibuat berurutan — createdAt bisa jatuh di
        // milidetik yang sama; tie-break id DESC menjaga urutan.
        val id1 = repository.createPlaylist("Satu")
        val id2 = repository.createPlaylist("Dua")

        val playlists = repository.getPlaylists()
        assertEquals(listOf(id2, id1), playlists.map { it.playlist.id })
    }

    @Test
    fun addToPlaylist_laguSamaDuaKali_satuBarisPosisiTerbaru() = runTest {
        // PK (playlistId, songId) + REPLACE: tambah ulang lagu yang sama
        // tidak menduplikasi baris — posisi menjadi yang terbaru
        // (lagu pindah ke akhir playlist). Perilaku ini dipin di sini,
        // bukan diubah diam-diam.
        val playlistId = repository.createPlaylist("Campuran")
        repository.addToPlaylist(playlistId, songA)
        repository.addToPlaylist(playlistId, songB)
        repository.addToPlaylist(playlistId, songA)

        val playlists = repository.getPlaylists()
        assertEquals(1, playlists.size)
        assertEquals(listOf(songB, songA), playlists[0].songs)
        assertEquals(2, db.playlistSongDao().getSongsForPlaylist(playlistId).size)
    }
}
