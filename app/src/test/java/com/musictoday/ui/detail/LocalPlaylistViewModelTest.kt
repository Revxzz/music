package com.musictoday.ui.detail

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.data.local.PlaylistWithSongs
import com.musictoday.data.local.Song
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes LocalPlaylistViewModel (C8, sapu bug runtime 2026-12-22).
 *
 * Memakai Room in-memory + [LibraryRepository] asli (pola
 * LibraryViewModelTest): repository adalah class konkret, bukan interface.
 * Jangan pakai `advanceUntilIdle()` — DAO suspend Room melompat ke query
 * executor Room (thread latar sungguhan) yang tidak terlihat TestScheduler;
 * sebagai gantinya tunggu StateFlow (awaitSettled/awaitReload).
 *
 * Jangan pakai `first {}` tanpa batas untuk menunggu StateFlow itu (pola
 * lama file ini): bila executor Room macet, badan `runTest` menggantung.
 * `awaitState` di bawah memakai deadline waktu dinding 30 detik (pola R1
 * E3, LibraryViewModelTest).
 */

/** Deadline tunggu state (waktu dinding) — pola R1 E3. */
private const val AWAIT_TIMEOUT_MS = 30_000L

/** Jeda antar poll (waktu dinding nyata) — pola R1 E3. */
private const val AWAIT_POLL_MS = 50L

@RunWith(RobolectricTestRunner::class)
class LocalPlaylistViewModelTest {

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

    /**
     * Dispatcher VM terikat ke testScheduler runTest (pola
     * PlaylistViewModelTest / LibraryViewModelTest).
     *
     * `StandardTestDispatcher()` TANPA argumen adalah BUG: ia membuat
     * scheduler privat yang tidak pernah dimajukan siapa pun — coroutine
     * `load()` VM tidak pernah jalan, state mentok Loading selamanya,
     * dan semua `first {}` di bawah menggantung sampai timeout runTest
     * (60 dtk per tes) lalu gagal. Ditemukan worker E6 (gelombang 50
     * agent, 2026-12-22) — file ini belum pernah dieksekusi di CI.
     */
    private fun TestScope.viewModel(
        playlistId: Long,
        repo: LibraryRepository = repository,
    ) = LocalPlaylistViewModel(
        repo,
        playlistId,
        StandardTestDispatcher(testScheduler),
    )

    /**
     * Tunggu satu kondisi pada [LocalPlaylistViewModel.uiState] dengan
     * deadline waktu dinding (bukan virtual) — pola R1 E3
     * (LibraryViewModelTest, docs/TEST-HANG-RISK-E3-2026-12-22.md).
     *
     * Kenapa polling, bukan `first {}` / `advanceUntilIdle`:
     * - `first {}` (pola lama file ini) menunggu tanpa batas: bila query
     *   Room di thread executor-nya macet, badan `runTest` tersuspensi
     *   selamanya.
     * - `advanceUntilIdle()` kembali selagi Room masih bekerja di thread
     *   nyata (terbukti di LibraryViewModelTest).
     * Poll ini membaca `uiState.value`, memajukan tugas TestScheduler
     * lewat `runCurrent()` tiap iterasi (agar resumption dari executor
     * Room diproses), dan memberi thread Room kesempatan jalan lewat
     * `Thread.sleep` NYATA. Bila deadline lewat, tes GAGAL dengan pesan
     * yang menyebut kondisi yang ditunggu dan state terakhir — kriteria
     * lolos tidak berubah, tidak ada assertion yang dilemahkan.
     */
    private suspend fun TestScope.awaitState(
        vm: LocalPlaylistViewModel,
        predicate: (LocalPlaylistUiState) -> Boolean,
        apaYangDitunggu: String,
    ): LocalPlaylistUiState {
        val deadlineMs = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (true) {
            val state = vm.uiState.value
            if (predicate(state)) return state
            testScheduler.runCurrent()
            val afterRun = vm.uiState.value
            if (predicate(afterRun)) return afterRun
            if (System.currentTimeMillis() >= deadlineMs) {
                fail(
                    "LocalPlaylistViewModel $apaYangDitunggu dalam ${AWAIT_TIMEOUT_MS}ms " +
                        "(state terakhir: $afterRun). Kemungkinan executor Room " +
                        "macet — lihat docs/TEST-HANG-RISK-E3-2026-12-22.md (R1).",
                )
            }
            Thread.sleep(AWAIT_POLL_MS)
        }
    }

    /** Tunggu muatan awal selesai (state bukan Loading lagi). */
    private suspend fun TestScope.awaitSettled(vm: LocalPlaylistViewModel): LocalPlaylistUiState =
        awaitState(vm, { it !is LocalPlaylistUiState.Loading }, "tidak selesai loading")

    /**
     * Tunggu satu siklus muat ulang selesai (dipicu removeSong):
     * loading harus nyala dulu lalu mati — state lama sudah bukan
     * Loading, jadi menunggu `!is Loading` saja membaca state basi.
     */
    private suspend fun TestScope.awaitReload(vm: LocalPlaylistViewModel): LocalPlaylistUiState {
        awaitState(vm, { it is LocalPlaylistUiState.Loading }, "tidak mulai loading")
        return awaitState(vm, { it !is LocalPlaylistUiState.Loading }, "tidak selesai loading")
    }

    @Test
    fun load_sukses_urutanPosisiTerjaga() = runTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        repository.addToPlaylist(id, songB)

        val state = awaitSettled(viewModel(id))
        assertTrue(state is LocalPlaylistUiState.Success)
        val playlist = (state as LocalPlaylistUiState.Success).playlist
        assertEquals("Campuran", playlist.playlist.name)
        assertEquals(listOf("AAA111", "BBB222"), playlist.songs.map { it.id })
    }

    @Test
    fun load_playlistKosong_stateEmptyMembawaNama() = runTest {
        val id = repository.createPlaylist("Kosong")

        val state = awaitSettled(viewModel(id))
        assertTrue(state is LocalPlaylistUiState.Empty)
        assertEquals("Kosong", (state as LocalPlaylistUiState.Empty).playlist.name)
    }

    @Test
    fun load_idTidakAda_stateError() = runTest {
        val state = awaitSettled(viewModel(999L))
        assertTrue(state is LocalPlaylistUiState.Error)
        assertTrue((state as LocalPlaylistUiState.Error).message.contains("tidak ditemukan"))
    }

    @Test
    fun removeSong_menghapusDanMemuatUlang() = runTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        repository.addToPlaylist(id, songB)
        val vm = viewModel(id)
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        vm.removeSong("AAA111")
        val state = awaitReload(vm)
        assertTrue(state is LocalPlaylistUiState.Success)
        assertEquals(
            listOf("BBB222"),
            (state as LocalPlaylistUiState.Success).playlist.songs.map { it.id },
        )
    }

    @Test
    fun deletePlaylist_stateDeleted_danHilangDariRepo() = runTest {
        val id = repository.createPlaylist("Hapus Saya")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(id)
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        vm.deletePlaylist()
        val state = awaitState(vm, { it is LocalPlaylistUiState.Deleted }, "tidak jadi Deleted")
        assertTrue(state is LocalPlaylistUiState.Deleted)
        assertNull(repository.getPlaylist(id))
    }

    /**
     * B5 — tiap kegagalan DB harus berujung state Error yang ramah, bukan
     * crash. Sebelumnya tiga jalur error (load / removeSong /
     * deletePlaylist) hanya "dilindungi" try/catch tanpa satu pun tes
     * yang membuktikan jalur itu terpanggil saat runtime; jalur tambah
     * lagu bahkan tidak punya pembungkus ViewModel. Stub
     * [ThrowingLibraryRepository] melempar di satu metode dan
     * mendelegasikan sisanya ke DB asli (L4).
     */
    @Test
    fun load_gagalDb_stateError() = runTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(
            id,
            ThrowingLibraryRepository(db, ThrowingLibraryRepository.FailMethod.GET_PLAYLIST),
        )

        val state = awaitSettled(vm)
        assertTrue(state is LocalPlaylistUiState.Error)
        assertTrue(
            (state as LocalPlaylistUiState.Error).message.startsWith("Gagal memuat playlist:"),
        )
    }

    /** B5 — gagal hapus lagu: state Error, lagu TIDAK hilang dari DB. */
    @Test
    fun removeSong_gagalDb_stateError() = runTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        repository.addToPlaylist(id, songB)
        val vm = viewModel(
            id,
            ThrowingLibraryRepository(db, ThrowingLibraryRepository.FailMethod.REMOVE_FROM_PLAYLIST),
        )
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        vm.removeSong("AAA111")
        val state = awaitState(
            vm,
            { it is LocalPlaylistUiState.Error },
            "tidak jadi Error setelah removeSong gagal",
        )
        assertTrue(
            (state as LocalPlaylistUiState.Error).message.startsWith("Gagal menghapus lagu:"),
        )
        assertEquals(listOf("AAA111", "BBB222"), repository.getPlaylist(id)?.songs?.map { it.id })
    }

    /** B5 — gagal hapus playlist: state Error, playlist TIDAK hilang dari DB. */
    @Test
    fun deletePlaylist_gagalDb_stateError() = runTest {
        val id = repository.createPlaylist("Hapus Saya")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(
            id,
            ThrowingLibraryRepository(db, ThrowingLibraryRepository.FailMethod.DELETE_PLAYLIST),
        )
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        vm.deletePlaylist()
        val state = awaitState(
            vm,
            { it is LocalPlaylistUiState.Error },
            "tidak jadi Error setelah deletePlaylist gagal",
        )
        assertTrue(
            (state as LocalPlaylistUiState.Error).message.startsWith("Gagal menghapus playlist:"),
        )
        assertTrue(repository.getPlaylist(id) != null)
    }

    /** B5 — gagal tambah lagu: state Error, lagu TIDAK masuk ke DB. */
    @Test
    fun addSong_gagalDb_stateError() = runTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(
            id,
            ThrowingLibraryRepository(db, ThrowingLibraryRepository.FailMethod.ADD_TO_PLAYLIST),
        )
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        vm.addSong(songB)
        val state = awaitState(
            vm,
            { it is LocalPlaylistUiState.Error },
            "tidak jadi Error setelah addSong gagal",
        )
        assertTrue(
            (state as LocalPlaylistUiState.Error).message.startsWith("Gagal menambah lagu:"),
        )
        assertEquals(listOf("AAA111"), repository.getPlaylist(id)?.songs?.map { it.id })
    }

    /** B5 — perilaku sukses addSong tidak berubah: lagu masuk, urutan posisi terjaga. */
    @Test
    fun addSong_sukses_menambahDanMemuatUlang() = runTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(id)
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        vm.addSong(songB)
        val state = awaitReload(vm)
        assertTrue(state is LocalPlaylistUiState.Success)
        assertEquals(
            listOf("AAA111", "BBB222"),
            (state as LocalPlaylistUiState.Success).playlist.songs.map { it.id },
        )
    }

    /**
     * B5 — stub yang melempar di SATU metode yang dipilih ([failOn]) dan
     * mendelegasikan semua metode lain ke implementasi asli di atas DB
     * in-memory setUp.
     */
    private class ThrowingLibraryRepository(
        db: MusicDatabase,
        private val failOn: FailMethod,
    ) : LibraryRepository(db) {
        enum class FailMethod {
            GET_PLAYLIST, REMOVE_FROM_PLAYLIST, DELETE_PLAYLIST, ADD_TO_PLAYLIST,
        }

        override suspend fun getPlaylist(playlistId: Long): PlaylistWithSongs? {
            if (failOn == FailMethod.GET_PLAYLIST) {
                throw RuntimeException("simulasi gagal getPlaylist")
            }
            return super.getPlaylist(playlistId)
        }

        override suspend fun removeFromPlaylist(playlistId: Long, songId: String) {
            if (failOn == FailMethod.REMOVE_FROM_PLAYLIST) {
                throw RuntimeException("simulasi gagal removeFromPlaylist")
            }
            super.removeFromPlaylist(playlistId, songId)
        }

        override suspend fun deletePlaylist(playlistId: Long) {
            if (failOn == FailMethod.DELETE_PLAYLIST) {
                throw RuntimeException("simulasi gagal deletePlaylist")
            }
            super.deletePlaylist(playlistId)
        }

        override suspend fun addToPlaylist(playlistId: Long, song: Song) {
            if (failOn == FailMethod.ADD_TO_PLAYLIST) {
                throw RuntimeException("simulasi gagal addToPlaylist")
            }
            super.addToPlaylist(playlistId, song)
        }
    }
}
