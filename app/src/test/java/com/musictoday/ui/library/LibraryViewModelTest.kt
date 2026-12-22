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
 * Query Room in-memory normalnya milidetik; 30 detik jauh di atas
 * durasi sah, jadi tidak menambah flake pada tes yang sehat — ia
 * hanya mengubah hang tak berbatas menjadi gagal dengan pesan jelas.
 */
private const val AWAIT_TIMEOUT_MS = 30_000L

/** Jeda antar poll saat menunggu Room (waktu dinding). */
private const val AWAIT_POLL_MS = 50L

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
        // DULU tes ini memakai Room in-memory DB yang ditutup sebelum
        // ViewModel dibuat, dengan asumsi semua query akan melempar.
        // Premis itu SALAH: RoomDatabase.close() hanya menutup helper-nya
        // (RoomDatabase.close() -> SupportSQLiteOpenHelper.close()), dan
        // query berikutnya memanggil getWritableDatabase() yang MEMBUKA
        // ULANG database — untuk in-memory, SQLiteOpenHelper membuat
        // database kosong yang baru (SQLiteDatabase.create(null)) lalu
        // memanggil onCreate() sehingga Room membuat ulang seluruh
        // skema. Akibatnya getFavorites() BERHASIL mengembalikan list
        // kosong, refresh() selesai tanpa error, error == null, dan
        // assert error-lah yang gagal — sementara assert isLoading lolos. Itu bug tes, bukan bug
        // aplikasi: jalur error ViewModel sendiri sudah benar (catch
        // Exception -> error "Gagal memuat library: ...").
        // Perbaikan: stub deterministik yang melempar di getFavorites().
        // LibraryRepository dibuat open khusus untuk testability ini.
        val failingRepository = FailingLibraryRepository(db)

        val vm = LibraryViewModel(failingRepository, StandardTestDispatcher(testScheduler))
        awaitLoaded(vm)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.error?.startsWith("Gagal memuat library:") == true)
    }

    /**
     * Stub [LibraryRepository] yang selalu gagal di [LibraryRepository.getFavorites]
     * — memicu jalur error refresh() ViewModel secara deterministik.
     * Konstruktor tetap menerima [db] dari setUp karena tidak dipakai;
     * tidak ada query yang pernah menyentuh database.
     */
    private class FailingLibraryRepository(db: MusicDatabase) : LibraryRepository(db) {
        override suspend fun getFavorites(): List<Song> {
            throw RuntimeException("simulasi kegagalan memuat library")
        }
    }

    /**
     * Tunggu satu kondisi pada [LibraryViewModel.uiState] dengan deadline
     * waktu dinding (bukan virtual).
     *
     * Kenapa polling, bukan `first {}` / `withTimeout` / `advanceUntilIdle`:
     * - `first {}` (pola lama) menunggu tanpa batas: bila query Room di
     *   thread executor-nya macet, badan `runTest` tersuspensi selamanya —
     *   virtual time membeku, jadi timeout `runTest` tidak pernah menyala.
     *   Itulah kandidat hang step Unit tests CI (run 50938905488 macet
     *   34+ menit; run #15 step 6 ~8 menit di log baris 101).
     * - `withTimeout` di dalam `runTest` tidak menolong: ia juga memakai
     *   virtual time.
     * - `advanceUntilIdle()` sudah terbukti salah di file ini (6 gagal di
     *   CI run 50933865595): ia kembali selagi Room masih bekerja di
     *   thread nyata.
     * Poll ini membaca `uiState.value` (thread-safe), memajukan tugas
     * TestScheduler yang jatuh tempo lewat `runCurrent()` tiap iterasi
     * (agar resumption dari executor Room diproses), dan memberi thread
     * Room kesempatan jalan lewat `Thread.sleep` NYATA. Bila deadline
     * lewat, tes GAGAL dengan pesan yang menyebut kondisi yang ditunggu
     * dan state terakhir — kriteria lolos tidak berubah, tidak ada
     * assertion yang dilemahkan.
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
            // Proses tugas scheduler yang jatuh tempo (termasuk resumption
            // coroutine refresh() setelah query Room selesai di thread nyata).
            testScheduler.runCurrent()
            val afterRun = vm.uiState.value
            if (predicate(afterRun)) return afterRun
            if (System.currentTimeMillis() >= deadlineMs) {
                fail(
                    "LibraryViewModel $apaYangDitunggu dalam ${AWAIT_TIMEOUT_MS}ms " +
                        "(state terakhir: $afterRun). Kemungkinan executor Room " +
                        "macet — lihat docs/TEST-HANG-RISK-E3-2026-12-22.md (R1).",
                )
            }
            // Tidur NYATA (bukan delay virtual): beri thread Room waktu jalan.
            Thread.sleep(AWAIT_POLL_MS)
        }
    }

    /**
     * Tunggu muatan awal ViewModel selesai (isLoading=false).
     * State awal memang loading=true, jadi kondisi ini hanya terpenuhi
     * setelah refresh() selesai — sukses maupun error.
     */
    private suspend fun TestScope.awaitLoaded(vm: LibraryViewModel): LibraryUiState =
        awaitState(vm, { !it.isLoading }, "tidak selesai loading")

    /**
     * Tunggu satu siklus muat ulang selesai (dipicu refresh(),
     * removeFavorite(), atau deletePlaylist()): loading harus nyala dulu
     * lalu mati. Menunggu `!isLoading` saja tidak cukup — state lama dari
     * muatan sebelumnya sudah tidak-loading, jadi tes akan membaca state
     * basi sebelum muat ulang berjalan.
     */
    private suspend fun TestScope.awaitReload(vm: LibraryViewModel): LibraryUiState {
        awaitState(vm, { it.isLoading }, "tidak mulai loading")
        return awaitState(vm, { !it.isLoading }, "tidak selesai loading")
    }
}
