package com.musictoday.ui.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictoday.data.local.DownloadStatus
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.data.local.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes LibraryViewModel (Task 5 — fix pass N2).
 *
 * Tes memakai [androidx.room.Room] in-memory + [LibraryRepository] asli seperti
 * [com.musictoday.data.local.LibraryTest]: LibraryRepository adalah class
 * konkret (bukan interface), jadi tidak bisa di-fake lewat subclass —
 * repository asli di atas DB in-memory adalah pola yang paling sesuai repo.
 *
 * PENTING — jangan pakai `advanceUntilIdle()` di tes ini: DAO suspend Room
 * melompat ke query executor Room (thread latar sungguhan) yang tidak
 * terlihat oleh TestScheduler, jadi advanceUntilIdle kembali sementara
 * refresh() ViewModel masih menggantung di thread itu, lalu assertion
 * membaca state yang masih loading/kosong. Itulah penyebab 6 kegagalan di
 * CI run 50933865595 (semua assertion pertama setelah advanceUntilIdle).
 * Sebagai gantinya tes menunggu StateFlow ([awaitLoaded]/[awaitReload]):
 * body tes ikut tersuspensi sampai Room menyelesaikan query dan coroutine
 * ViewModel melanjutkan — pola yang sama dengan pemanggilan suspend
 * langsung di [com.musictoday.data.local.LibraryTest] yang lolos.
 */
@RunWith(RobolectricTestRunner::class)
class LibraryViewModelTest {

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
    fun init_awal_stateLoading() = runTest {
        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))

        // Belum dimajukan: masih loading.
        assertTrue(vm.uiState.value.isLoading)
    }

    @Test
    fun init_libraryKosong_semuaBagianKosong() = runTest {
        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertTrue(state.favorites.isEmpty())
        assertTrue(state.history.isEmpty())
        assertTrue(state.playlists.isEmpty())
        assertTrue(state.downloads.isEmpty())
    }

    @Test
    fun init_memuatSemuaBagian() = runTest {
        repository.addFavorite(songA)
        repository.addHistory(songB, playedAt = 1000L)
        val playlistId = repository.createPlaylist("Campuran")
        repository.addToPlaylist(playlistId, songA)
        repository.addToPlaylist(playlistId, songB)
        repository.markDownloaded(songA.id, "/data/data/com.musictoday/files/downloads/AAA111.opus")

        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(listOf(songA), state.favorites)
        assertEquals(listOf(songB), state.history)
        assertEquals(1, state.playlists.size)
        assertEquals("Campuran", state.playlists[0].playlist.name)
        assertEquals(listOf(songA, songB), state.playlists[0].songs)
        assertEquals(1, state.downloads.size)
        assertEquals(songA.id, state.downloads[0].songId)
        assertEquals(DownloadStatus.COMPLETED, state.downloads[0].status)
    }

    @Test
    fun refresh_memuatUlangSetelahDataDitambah() = runTest {
        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertTrue(vm.uiState.value.favorites.isEmpty())

        repository.addFavorite(songA)
        vm.refresh()
        awaitReload(vm)

        assertEquals(listOf(songA), vm.uiState.value.favorites)
    }

    @Test
    fun removeFavorite_menghapusDariState() = runTest {
        repository.addFavorite(songA)
        repository.addFavorite(songB)
        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        // DAO getFavoriteSongs() ORDER BY addedAt DESC: songB (ditambah
        // belakangan) lebih dulu dari songA.
        assertEquals(listOf(songB, songA), vm.uiState.value.favorites)

        vm.removeFavorite(songA.id)
        awaitReload(vm)

        assertEquals(listOf(songB), vm.uiState.value.favorites)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun deletePlaylist_menghapusDariState() = runTest {
        val playlistId = repository.createPlaylist("Campuran")
        repository.addToPlaylist(playlistId, songA)
        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertEquals(1, vm.uiState.value.playlists.size)

        vm.deletePlaylist(playlistId)
        awaitReload(vm)

        assertTrue(vm.uiState.value.playlists.isEmpty())
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun init_gagalMemuat_errorBukanCrash() = runTest {
        // DB terpisah yang ditutup sebelum ViewModel dibuat: semua query
        // repository melempar, ViewModel harus mengekspos error, bukan crash.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val closedDb = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        closedDb.close()
        val failingRepository = LibraryRepository(closedDb)

        val vm = LibraryViewModel(failingRepository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.error?.startsWith("Gagal memuat library:") == true)
    }

    /**
     * Tunggu muatan awal ViewModel selesai (isLoading=false).
     * State awal memang loading=true, jadi first() ini hanya kembali
     * setelah refresh() selesai — sukses maupun error.
     */
    private suspend fun awaitLoaded(vm: LibraryViewModel): LibraryUiState {
        return vm.uiState.first { !it.isLoading }
    }

    /**
     * Tunggu satu siklus muat ulang selesai (dipicu refresh(),
     * removeFavorite(), atau deletePlaylist()): loading harus nyala dulu
     * lalu mati. Menunggu `!isLoading` saja tidak cukup — state lama dari
     * muatan sebelumnya sudah tidak-loading, jadi tes akan membaca state
     * basi sebelum muat ulang berjalan.
     */
    private suspend fun awaitReload(vm: LibraryViewModel): LibraryUiState {
        vm.uiState.first { it.isLoading }
        return vm.uiState.first { !it.isLoading }
    }
}
