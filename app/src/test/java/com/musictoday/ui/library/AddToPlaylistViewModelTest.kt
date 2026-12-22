package com.musictoday.ui.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.data.local.Song
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Batas waktu DINDING (bukan virtual) untuk menunggu Room, milidetik.
 * Sama pola dengan [LibraryViewModelTest]: query Room in-memory normalnya
 * milidetik; 30 detik jauh di atas durasi sah.
 */
private const val AWAIT_TIMEOUT_MS = 30_000L

/** Jeda antar poll saat menunggu Room (waktu dinding). */
private const val AWAIT_POLL_MS = 50L

/**
 * Tes AddToPlaylistViewModel (D1, gelombang wave/d1).
 *
 * Memakai [androidx.room.Room] in-memory + [LibraryRepository] asli seperti
 * [LibraryViewModelTest]: repository adalah class konkret (bukan interface),
 * jadi repository asli di atas DB in-memory adalah pola yang sesuai repo.
 *
 * Jangan pakai `advanceUntilIdle()` di tes ini: DAO suspend Room melompat
 * ke query executor Room (thread latar sungguhan) yang tidak terlihat oleh
 * TestScheduler — lihat penjelasan lengkap di [LibraryViewModelTest].
 * Tes menunggu StateFlow ([awaitLoaded]/[awaitResult]) dengan polling
 * waktu dinding.
 */
@RunWith(RobolectricTestRunner::class)
class AddToPlaylistViewModelTest {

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
    fun init_memuatPlaylistYangAda() = runTest {
        val playlistId = repository.createPlaylist("Campuran")
        repository.addToPlaylist(playlistId, songA)

        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(1, state.playlists.size)
        assertEquals("Campuran", state.playlists[0].playlist.name)
        assertEquals(listOf(songA), state.playlists[0].songs)
    }

    @Test
    fun addToPlaylist_menambahLaguDanPesanSukses() = runTest {
        val playlistId = repository.createPlaylist("Campuran")
        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        vm.addToPlaylist(playlistId, songA)
        val state = awaitResult(vm)

        assertEquals("Ditambahkan ke \"Campuran\"", state.addedMessage)
        assertNull(state.error)
        assertFalse(state.isSaving)
        // Lagu benar-benar tersimpan (bukan hanya pesan sukses).
        assertEquals(listOf(songA), repository.getPlaylist(playlistId)?.songs)
    }

    @Test
    fun addToPlaylist_playlistTidakAda_errorBukanCrash() = runTest {
        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        // Id 9999 tidak pernah dibuat: tanpa guard, insert ke
        // playlist_songs akan membuat baris yatim (tanpa foreign key).
        vm.addToPlaylist(9999L, songA)
        val state = awaitResult(vm)

        assertEquals("Playlist tidak ditemukan.", state.error)
        assertNull(state.addedMessage)
        assertFalse(state.isSaving)
        assertTrue(repository.getPlaylists().isEmpty())
    }

    @Test
    fun addToPlaylist_gagalSimpan_errorBukanCrash() = runTest {
        val failingRepository = FailingLibraryRepository(db)
        // Playlist harus benar-benar ada: kalau tidak, guard
        // getPlaylist() di ViewModel menolak lebih dulu dengan
        // "Playlist tidak ditemukan." dan stub yang melempar tidak
        // pernah terpanggil.
        val playlistId = failingRepository.createPlaylist("Campuran")
        val vm = AddToPlaylistViewModel(failingRepository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        vm.addToPlaylist(playlistId, songA)
        val state = awaitResult(vm)

        assertTrue(state.error?.startsWith("Gagal menambahkan lagu:") == true)
        assertNull(state.addedMessage)
        assertFalse(state.isSaving)
    }

    @Test
    fun addToPlaylist_laguSamaDuaKali_tetapSatuBaris() = runTest {
        val playlistId = repository.createPlaylist("Campuran")
        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        vm.addToPlaylist(playlistId, songA)
        awaitResult(vm)
        // Pesan sukses pertama harus dibersihkan dulu — kalau tidak,
        // awaitResult kedua langsung lolos membaca pesan lama tanpa
        // menunggu mutasi kedua selesai.
        vm.clearMessage()
        vm.addToPlaylist(playlistId, songA)
        awaitResult(vm)

        // Insert DAO memakai REPLACE pada PK (playlistId, songId): lagu
        // yang sama hanya pindah ke posisi akhir, tidak mengganda.
        assertEquals(listOf(songA), repository.getPlaylist(playlistId)?.songs)
    }

    @Test
    fun createPlaylistAndAdd_membuatBaruDanMenambahLagu() = runTest {
        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertTrue(vm.uiState.value.playlists.isEmpty())

        vm.createPlaylistAndAdd("Baru", songB)
        val state = awaitResult(vm)

        assertEquals("Playlist \"Baru\" dibuat dan lagu ditambahkan", state.addedMessage)
        assertNull(state.error)
        assertEquals(1, state.playlists.size)
        assertEquals("Baru", state.playlists[0].playlist.name)
        assertEquals(listOf(songB), state.playlists[0].songs)
        // Playlist baru langsung terlihat lewat getPlaylists() (dipakai
        // Library untuk menampilkan playlist baru tanpa restart).
        assertEquals(1, repository.getPlaylists().size)
    }

    @Test
    fun createPlaylistAndAdd_tanpaLagu_hanyaBuatPlaylist() = runTest {
        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        vm.createPlaylistAndAdd("Kosong", null)
        val state = awaitResult(vm)

        assertEquals("Playlist \"Kosong\" dibuat", state.addedMessage)
        assertNull(state.error)
        assertEquals(1, state.playlists.size)
        assertTrue(state.playlists[0].songs.isEmpty())
    }

    @Test
    fun createPlaylistAndAdd_namaKosong_errorDanTidakMembuat() = runTest {
        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        // Nama kosong ditolak sinkron — tanpa menunggu coroutine.
        vm.createPlaylistAndAdd("   ", songA)

        val state = vm.uiState.value
        assertEquals("Nama playlist tidak boleh kosong.", state.error)
        assertNull(state.addedMessage)
        assertFalse(state.isSaving)
        assertTrue(repository.getPlaylists().isEmpty())
    }

    @Test
    fun createPlaylistAndAdd_namaDipangkas() = runTest {
        val vm = AddToPlaylistViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        vm.createPlaylistAndAdd("  Santai  ", null)
        val state = awaitResult(vm)

        assertEquals("Playlist \"Santai\" dibuat", state.addedMessage)
        assertEquals("Santai", state.playlists[0].playlist.name)
    }

    /**
     * Stub [LibraryRepository] yang selalu gagal di
     * [LibraryRepository.addToPlaylist] — memicu jalur error ViewModel
     * secara deterministik (pola yang sama dengan stub
     * FailingLibraryRepository di [LibraryViewModelTest]).
     */
    private class FailingLibraryRepository(db: MusicDatabase) : LibraryRepository(db) {
        override suspend fun addToPlaylist(playlistId: Long, song: Song) {
            throw RuntimeException("simulasi kegagalan simpan playlist")
        }
    }

    /**
     * Tunggu satu kondisi pada [AddToPlaylistViewModel.uiState] dengan
     * deadline waktu dinding (bukan virtual) — pola yang sama dengan
     * [LibraryViewModelTest.awaitState]: `advanceUntilIdle()` tidak bisa
     * dipakai karena executor Room berjalan di thread nyata.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun TestScope.awaitState(
        vm: AddToPlaylistViewModel,
        predicate: (AddToPlaylistUiState) -> Boolean,
        apaYangDitunggu: String,
    ): AddToPlaylistUiState {
        val deadlineMs = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (true) {
            val state = vm.uiState.value
            if (predicate(state)) return state
            testScheduler.runCurrent()
            val afterRun = vm.uiState.value
            if (predicate(afterRun)) return afterRun
            if (System.currentTimeMillis() >= deadlineMs) {
                fail(
                    "AddToPlaylistViewModel $apaYangDitunggu dalam ${AWAIT_TIMEOUT_MS}ms " +
                        "(state terakhir: $afterRun). Kemungkinan executor Room " +
                        "macet — lihat docs/TEST-HANG-RISK-E3-2026-12-22.md (R1).",
                )
            }
            Thread.sleep(AWAIT_POLL_MS)
        }
    }

    /** Tunggu muatan awal ViewModel selesai (isLoading=false). */
    private suspend fun TestScope.awaitLoaded(vm: AddToPlaylistViewModel): AddToPlaylistUiState =
        awaitState(vm, { !it.isLoading }, "tidak selesai loading")

    /**
     * Tunggu satu mutasi selesai: pesan sukses ATAU error sudah terisi.
     * State awal keduanya null, jadi kondisi ini hanya terpenuhi setelah
     * coroutine mutasi selesai.
     */
    private suspend fun TestScope.awaitResult(vm: AddToPlaylistViewModel): AddToPlaylistUiState =
        awaitState(vm, { it.addedMessage != null || it.error != null }, "tidak selesai menyimpan")
}
