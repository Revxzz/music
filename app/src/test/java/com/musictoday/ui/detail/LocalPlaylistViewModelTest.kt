package com.musictoday.ui.detail

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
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
    private fun TestScope.viewModel(playlistId: Long) = LocalPlaylistViewModel(
        repository,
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
}
