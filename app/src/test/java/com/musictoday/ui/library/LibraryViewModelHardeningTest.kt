package com.musictoday.ui.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictoday.data.local.DownloadStatus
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
 * Sama seperti LibraryViewModelTest — query Room in-memory normalnya
 * milidetik; 30 detik hanya mengubah hang tak berbatas menjadi gagal
 * dengan pesan jelas.
 */
private const val AWAIT_TIMEOUT_MS = 30_000L

/** Jeda antar poll saat menunggu Room (waktu dinding). */
private const val AWAIT_POLL_MS = 50L

/**
 * Tes hardening LibraryViewModel (G5, 2026-12-22): perluasan coverage
 * modul Library untuk kasus yang BELUM tercakup di
 * [LibraryViewModelTest] — JANGAN edit file tes yang sudah ada; file
 * ini hanya menambah.
 *
 * Cakupan baru:
 * - refresh() gagal SETELAH muat sukses: error tampil, konten lama
 *   TETAP tampil (error tidak menelan konten) — gagal di getter
 *   pertama maupun gagal di tengah urutan (hanya getHistory).
 * - removeFavorite()/deletePlaylist() gagal: error tampil, data tetap.
 * - DB tertutup: stub yang melempar IllegalStateException pesan
 *   connection-pool Room yang tertutup (simulasi deterministik —
 *   Room in-memory yang di-close() justru MEMBUKA ULANG database
 *   kosong saat query berikutnya, jadi premis "DB ditutup lalu query
 *   melempar" tidak bisa diuji lewat close() sungguhan; lihat komentar
 *   init_gagalMemuat_errorBukanCrash di LibraryViewModelTest).
 * - library kosong sebagai TRANSISI (hapus favorit terakhir) dan
 *   library SEBAGIAN kosong (hanya favorit yang terisi).
 *
 * Pola tunggu sama seperti LibraryViewModelTest: polling waktu dinding
 * [awaitState] (bukan advanceUntilIdle — DAO Room melompat ke thread
 * executor nyata yang tidak terlihat TestScheduler).
 *
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak; diagnosis 2026-12-21).
 * Satu-satunya pembuktian adalah CI GitHub Actions (L1 — tertulis).
 */
@RunWith(RobolectricTestRunner::class)
class LibraryViewModelHardeningTest {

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
     * Stub [LibraryRepository] yang bisa dibuat gagal per-metode, untuk
     * memicu jalur error ViewModel secara deterministik. Metode yang
     * gagal melempar; sisanya mendelegasikan ke implementasi asli
     * (Room in-memory). Memerlukan `open` pada metode yang di-override
     * (G5: getHistory/removeFavorite/deletePlaylist dibuka seperti
     * getFavorites di 897ec6e — tanpa perubahan perilaku produksi).
     */
    private class FlakyLibraryRepository(db: MusicDatabase) : LibraryRepository(db) {
        var failFavorites: Boolean = false
        var failHistory: Boolean = false
        var failRemoveFavorite: Boolean = false
        var failDeletePlaylist: Boolean = false

        override suspend fun getFavorites(): List<Song> {
            if (failFavorites) throw RuntimeException("simulasi kegagalan getFavorites")
            return super.getFavorites()
        }

        override suspend fun getHistory(limit: Int): List<Song> {
            if (failHistory) throw RuntimeException("simulasi kegagalan getHistory")
            return super.getHistory(limit)
        }

        override suspend fun removeFavorite(songId: String) {
            if (failRemoveFavorite) throw RuntimeException("simulasi kegagalan removeFavorite")
            super.removeFavorite(songId)
        }

        override suspend fun deletePlaylist(playlistId: Long) {
            if (failDeletePlaylist) throw RuntimeException("simulasi kegagalan deletePlaylist")
            super.deletePlaylist(playlistId)
        }
    }

    /**
     * Stub yang mensimulasikan DB tertutup: setiap query pertama
     * melempar IllegalStateException dengan pesan yang sama seperti
     * Room saat connection pool sudah ditutup.
     */
    private class ClosedDbLibraryRepository(db: MusicDatabase) : LibraryRepository(db) {
        override suspend fun getFavorites(): List<Song> {
            throw IllegalStateException(
                "Cannot perform this operation because the connection pool has been closed.",
            )
        }
    }

    @Test
    fun refreshGagalSetelahMuatSukses_kontenLamaTetapTampilDanErrorTampil() = runTest {
        // "Error tidak menelan konten": refresh() ViewModel hanya
        // mengubah isLoading + error saat catch — assignment state baru
        // tidak pernah jalan, jadi favorit/riwayat/playlist/unduhan
        // dari muatan sebelumnya tetap tampil di samping error.
        val flaky = FlakyLibraryRepository(db)
        flaky.addFavorite(songA)
        flaky.addHistory(songB, playedAt = 1000L)
        val playlistId = flaky.createPlaylist("Campuran")
        flaky.addToPlaylist(playlistId, songA)
        flaky.markDownloaded(songA.id, "/data/data/com.musictoday/files/downloads/AAA111.opus")

        val vm = LibraryViewModel(flaky, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertEquals(listOf(songA), vm.uiState.value.favorites)
        assertEquals(listOf(songB), vm.uiState.value.history)
        assertEquals(1, vm.uiState.value.playlists.size)
        assertEquals(1, vm.uiState.value.downloads.size)

        flaky.failFavorites = true
        vm.refresh()
        awaitReload(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.error?.startsWith("Gagal memuat library:") == true)
        assertEquals(listOf(songA), state.favorites)
        assertEquals(listOf(songB), state.history)
        assertEquals(1, state.playlists.size)
        assertEquals("Campuran", state.playlists[0].playlist.name)
        assertEquals(1, state.downloads.size)
        assertEquals(DownloadStatus.COMPLETED, state.downloads[0].status)
    }

    @Test
    fun refreshGagalDiTengah_kontenLamaTetapTampil() = runTest {
        // Gagal di getter KEDUA (getHistory) setelah getFavorites sukses:
        // refresh() tetap abort sebelum assignment state baru, jadi
        // konten lama tetap — bukan hanya saat gagal di getter pertama.
        val flaky = FlakyLibraryRepository(db)
        flaky.addFavorite(songA)
        flaky.addFavorite(songB)

        val vm = LibraryViewModel(flaky, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertEquals(listOf(songB, songA), vm.uiState.value.favorites)

        flaky.failHistory = true
        vm.refresh()
        awaitReload(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.error?.startsWith("Gagal memuat library:") == true)
        assertEquals(listOf(songB, songA), state.favorites)
    }

    @Test
    fun removeFavoriteGagal_errorTampilDanFavoritTetap() = runTest {
        // removeFavorite() gagal: catch-nya menampilkan error dan
        // return TANPA refresh() — favorit tidak berubah, tidak ada
        // muat ulang yang menghapus state.
        val flaky = FlakyLibraryRepository(db)
        flaky.addFavorite(songA)
        flaky.addFavorite(songB)

        val vm = LibraryViewModel(flaky, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertEquals(listOf(songB, songA), vm.uiState.value.favorites)

        flaky.failRemoveFavorite = true
        vm.removeFavorite(songA.id)
        awaitError(vm)

        val state = vm.uiState.value
        assertTrue(state.error?.startsWith("Gagal menghapus favorit:") == true)
        assertEquals(listOf(songB, songA), state.favorites)
    }

    @Test
    fun deletePlaylistGagal_errorTampilDanPlaylistTetap() = runTest {
        // Pasangan removeFavorite gagal: deletePlaylist() gagal juga
        // menampilkan error tanpa refresh — playlist tetap ada.
        val flaky = FlakyLibraryRepository(db)
        val playlistId = flaky.createPlaylist("Campuran")
        flaky.addToPlaylist(playlistId, songA)

        val vm = LibraryViewModel(flaky, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertEquals(1, vm.uiState.value.playlists.size)

        flaky.failDeletePlaylist = true
        vm.deletePlaylist(playlistId)
        awaitError(vm)

        val state = vm.uiState.value
        assertTrue(state.error?.startsWith("Gagal menghapus playlist:") == true)
        assertEquals(1, state.playlists.size)
        assertEquals("Campuran", state.playlists[0].playlist.name)
    }

    @Test
    fun dbTertutup_errorBukanCrashDanSemuaBagianKosong() = runTest {
        // DB tertutup (simulasi deterministik — lihat KDoc kelas):
        // refresh() gagal, error Indonesia tampil, isLoading mati,
        // semua bagian kosong, dan ViewModel tidak crash.
        val closedDb = ClosedDbLibraryRepository(db)

        val vm = LibraryViewModel(closedDb, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.error?.startsWith("Gagal memuat library:") == true)
        assertTrue(state.favorites.isEmpty())
        assertTrue(state.history.isEmpty())
        assertTrue(state.playlists.isEmpty())
        assertTrue(state.downloads.isEmpty())
    }

    @Test
    fun hapusFavoritTerakhir_libraryJadiKosongTanpaError() = runTest {
        // Library kosong sebagai transisi (bukan hanya kondisi awal —
        // init kosong sudah ada di LibraryViewModelTest): hapus satu
        // -satunya favorit, library kembali kosong tanpa error.
        repository.addFavorite(songA)
        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)
        assertEquals(listOf(songA), vm.uiState.value.favorites)

        vm.removeFavorite(songA.id)
        awaitReload(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertTrue(state.favorites.isEmpty())
    }

    @Test
    fun librarySebagianKosong_hanyaFavoritYangTerisi() = runTest {
        // Sebagian kosong: hanya favorit yang terisi, riwayat/playlist/
        // unduhan kosong — bukan error, bukan semua-kosong.
        repository.addFavorite(songA)
        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(listOf(songA), state.favorites)
        assertTrue(state.history.isEmpty())
        assertTrue(state.playlists.isEmpty())
        assertTrue(state.downloads.isEmpty())
    }

    /**
     * Tunggu satu kondisi pada [LibraryViewModel.uiState] dengan deadline
     * waktu dinding (bukan virtual) — salinan pola LibraryViewModelTest:
     * polling + runCurrent() tiap iterasi + Thread.sleep nyata, karena
     * DAO Room berjalan di thread executor nyata di luar TestScheduler.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun TestScope.awaitState(
        vm: LibraryViewModel,
        predicate: (LibraryUiState) -> Boolean,
        apaYangDitunggu: String,
    ): LibraryUiState {
        val deadlineMs = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (true) {
            val state = vm.uiState.value
            if (predicate(state)) return state
            testScheduler.runCurrent()
            val afterRun = vm.uiState.value
            if (predicate(afterRun)) return afterRun
            if (System.currentTimeMillis() >= deadlineMs) {
                fail(
                    "LibraryViewModel $apaYangDitunggu dalam ${AWAIT_TIMEOUT_MS}ms " +
                        "(state terakhir: $afterRun).",
                )
            }
            Thread.sleep(AWAIT_POLL_MS)
        }
    }

    /** Tunggu muatan awal ViewModel selesai (isLoading=false). */
    private suspend fun TestScope.awaitLoaded(vm: LibraryViewModel): LibraryUiState =
        awaitState(vm, { !it.isLoading }, "tidak selesai loading")

    /**
     * Tunggu satu siklus muat ulang selesai: loading harus nyala dulu
     * lalu mati (menunggu `!isLoading` saja membaca state basi).
     */
    private suspend fun TestScope.awaitReload(vm: LibraryViewModel): LibraryUiState {
        awaitState(vm, { it.isLoading }, "tidak mulai loading")
        return awaitState(vm, { !it.isLoading }, "tidak selesai loading")
    }

    /**
     * Tunggu error tampil (untuk jalur removeFavorite/deletePlaylist
     * gagal — tidak ada siklus loading yang bisa ditunggu).
     */
    private suspend fun TestScope.awaitError(vm: LibraryViewModel): LibraryUiState =
        awaitState(vm, { it.error != null }, "tidak menampilkan error")
}
