package com.musictoday.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
