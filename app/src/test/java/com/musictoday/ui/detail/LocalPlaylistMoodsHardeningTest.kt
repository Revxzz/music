package com.musictoday.ui.detail

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.SectionUi
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.data.local.Song
import com.musictoday.ui.navigation.Routes
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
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
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream

/**
 * Tes hardening playlist lokal + tap playlist + moods (wave G6).
 *
 * File BARU — tidak mengubah file tes yang sudah ada. Menutup kasus yang
 * belum tercakup LocalPlaylistViewModelTest / MoodsViewModelTest /
 * RoutesTest:
 * - playlist lokal: tambah lagu (lalu muat ulang), tambah duplikat,
 *   hapus lagu terakhir -> Empty, hapus lagu yang tidak ada, hapus /
 *   load saat DB gagal (error, bukan crash);
 * - tap playlist: rute lokal yang dipakai NavGraph.onPlaylistClick
 *   menuju detail lokal, bukan playlist remote;
 * - moods: gagal SETELAH sukses (daftar lama tetap), gagal lalu pulih,
 *   retry tanpa mood terpilih, sections kosong / gagal setelah sukses,
 *   moods kosong lalu pilih mood.
 *
 * Pola tunggu LocalPlaylist sama seperti LocalPlaylistViewModelTest:
 * polling StateFlow dengan deadline waktu dinding (bukan `first {}` /
 * `advanceUntilIdle`) karena query Room berjalan di executor thread
 * nyata — lihat docs/TEST-HANG-RISK-E3-2026-12-22.md (R1).
 */

/** Deadline tunggu state (waktu dinding) — pola R1 E3. */
private const val HARDENING_AWAIT_TIMEOUT_MS = 30_000L

/** Jeda antar poll (waktu dinding nyata) — pola R1 E3. */
private const val HARDENING_AWAIT_POLL_MS = 50L

@RunWith(RobolectricTestRunner::class)
class LocalPlaylistMoodsHardeningTest {

    // ---- Lokal playlist: Room in-memory + repository asli ----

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
        // Tes kegagalan DB menutup db di tengah jalan; tutup ulang harus
        // aman supaya tidak menutupi hasil tes.
        runCatching { db.close() }
    }

    /**
     * Pengganti [runTest] — harness runVmTest yang diperbaiki
     * (PlayerViewModelTest, perbaikan hang cd18f73). VM di file ini
     * (LocalPlaylist, Moods) tidak punya pengamat posisi while(true)
     * seperti PlayerViewModel, jadi tidak ada scope yang perlu
     * dibatalkan manual sebelum cleanup runTest; `finally` di sini
     * menguras satu putaran scheduler supaya coroutine VM yang masih
     * tertinggal tidak menggantung cleanup.
     */
    private fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            testScheduler.runCurrent()
        }
    }

    private fun TestScope.viewModel(playlistId: Long) = LocalPlaylistViewModel(
        repository,
        playlistId,
        StandardTestDispatcher(testScheduler),
    )

    private suspend fun TestScope.awaitState(
        vm: LocalPlaylistViewModel,
        predicate: (LocalPlaylistUiState) -> Boolean,
        apaYangDitunggu: String,
    ): LocalPlaylistUiState {
        val deadlineMs = System.currentTimeMillis() + HARDENING_AWAIT_TIMEOUT_MS
        while (true) {
            val state = vm.uiState.value
            if (predicate(state)) return state
            testScheduler.runCurrent()
            val afterRun = vm.uiState.value
            if (predicate(afterRun)) return afterRun
            if (System.currentTimeMillis() >= deadlineMs) {
                fail(
                    "LocalPlaylistViewModel $apaYangDitunggu dalam " +
                        "${HARDENING_AWAIT_TIMEOUT_MS}ms (state terakhir: $afterRun).",
                )
            }
            Thread.sleep(HARDENING_AWAIT_POLL_MS)
        }
    }

    private suspend fun TestScope.awaitSettled(vm: LocalPlaylistViewModel): LocalPlaylistUiState =
        awaitState(vm, { it !is LocalPlaylistUiState.Loading }, "tidak selesai loading")

    private suspend fun TestScope.awaitReload(vm: LocalPlaylistViewModel): LocalPlaylistUiState {
        awaitState(vm, { it is LocalPlaylistUiState.Loading }, "tidak mulai loading")
        return awaitState(vm, { it !is LocalPlaylistUiState.Loading }, "tidak selesai loading")
    }

    private fun songsOf(state: LocalPlaylistUiState): List<String> =
        (state as LocalPlaylistUiState.Success).playlist.songs.map { it.id }

    // ---- Tambah lagu playlist ----

    @Test
    fun tambahLagu_laluLoad_munculDiUrutanAkhir() = runVmTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(id)
        assertEquals(listOf("AAA111"), songsOf(awaitSettled(vm)))

        // Tambah lagu lewat repository (tidak ada tombol tambah di VM —
        // VM hanya memuat ulang), lalu muat ulang: lagu baru di akhir.
        repository.addToPlaylist(id, songB)
        vm.load()
        assertEquals(listOf("AAA111", "BBB222"), songsOf(awaitReload(vm)))
    }

    @Test
    fun tambahLaguDuplikat_tidakGanda_posisiDiperbarui() = runVmTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        repository.addToPlaylist(id, songB)
        // Insert PlaylistSongDao memakai REPLACE (PK playlistId+songId):
        // tambah A lagi tidak menggandakan baris, hanya memindah A ke
        // posisi terbaru (max+1).
        repository.addToPlaylist(id, songA)

        val state = awaitSettled(viewModel(id))
        assertEquals(listOf("BBB222", "AAA111"), songsOf(state))
    }

    // ---- Hapus lagu playlist ----

    @Test
    fun hapusLaguTerakhir_stateEmptyMembawaNama() = runVmTest {
        val id = repository.createPlaylist("Satu Lagu")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(id)
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        vm.removeSong("AAA111")
        val state = awaitReload(vm)
        assertTrue(state is LocalPlaylistUiState.Empty)
        assertEquals("Satu Lagu", (state as LocalPlaylistUiState.Empty).playlist.name)
    }

    @Test
    fun hapusLaguYangTidakAda_daftarTetapUtuh() = runVmTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        repository.addToPlaylist(id, songB)
        val vm = viewModel(id)
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        // Hapus id yang tidak ada di playlist: tidak crash, daftar utuh.
        vm.removeSong("TIDAKADA")
        assertEquals(listOf("AAA111", "BBB222"), songsOf(awaitReload(vm)))
    }

    @Test
    fun hapusLagu_dbTertutup_stateErrorBukanCrash() = runVmTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(id)
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        db.close()
        vm.removeSong("AAA111")
        val state = awaitState(
            vm,
            { it is LocalPlaylistUiState.Error },
            "tidak jadi Error setelah hapus gagal",
        )
        assertTrue((state as LocalPlaylistUiState.Error).message.contains("Gagal menghapus lagu"))
    }

    @Test
    fun hapusPlaylist_dbTertutup_stateErrorBukanCrash() = runVmTest {
        val id = repository.createPlaylist("Hapus Saya")
        repository.addToPlaylist(id, songA)
        val vm = viewModel(id)
        assertTrue(awaitSettled(vm) is LocalPlaylistUiState.Success)

        db.close()
        vm.deletePlaylist()
        val state = awaitState(
            vm,
            { it is LocalPlaylistUiState.Error },
            "tidak jadi Error setelah hapus playlist gagal",
        )
        assertTrue(
            (state as LocalPlaylistUiState.Error).message.contains("Gagal menghapus playlist"),
        )
    }

    @Test
    fun load_dbTertutup_stateError_danRetryTetapError() = runVmTest {
        val id = repository.createPlaylist("Campuran")
        repository.addToPlaylist(id, songA)
        db.close()

        // Muat awal gagal karena DB tertutup — error, bukan Loading abadi.
        val vm = viewModel(id)
        val first = awaitSettled(vm)
        assertTrue(first is LocalPlaylistUiState.Error)
        assertTrue((first as LocalPlaylistUiState.Error).message.contains("Gagal memuat playlist"))

        // Retry saat DB tetap tertutup: tetap Error, bukan sukses palsu.
        vm.retry()
        val second = awaitReload(vm)
        assertTrue(second is LocalPlaylistUiState.Error)
    }

    // ---- Tap playlist: rute lokal ----

    @Test
    fun tapPlaylist_ruteLokalMenujuDetailLokalBukanRemote() {
        // NavGraph.onPlaylistClick memanggil Routes.localPlaylist(id);
        // rute ini harus sama dengan template LOCAL_PLAYLIST dan berbeda
        // dari rute playlist remote — tap playlist lokal tidak boleh
        // membuka layar playlist remote ytapi.
        assertEquals("local-playlist/7", Routes.localPlaylist(7L))
        assertEquals(
            Routes.LOCAL_PLAYLIST.replace("{id}", "7"),
            Routes.localPlaylist(7L),
        )
        assertTrue(Routes.localPlaylist(7L) != Routes.playlist("7"))
        assertTrue(Routes.localPlaylist(7L).startsWith("local-playlist/"))
    }

    // ---- Moods: fake repository sendiri (pola MoodsViewModelTest) ----

    private class FakeMusicRepository(
        var moodsResult: List<MoodItem> = sampleMoods(),
        var moodsError: Throwable? = null,
        var moodSections: List<SectionUi> = sampleSections(),
        var moodError: Throwable? = null,
    ) : MusicRepository {
        val moodCalls = mutableListOf<String>()

        override suspend fun moods(): List<MoodItem> {
            moodsError?.let { throw it }
            return moodsResult
        }

        override suspend fun mood(id: String): List<SectionUi> {
            moodCalls.add(id)
            moodError?.let { throw it }
            return moodSections
        }

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun audio(id: String): SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun album(id: String): AlbumDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun artist(id: String): ArtistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun playlist(id: String): PlaylistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    companion object {
        fun sampleMoods() = listOf(
            MoodItem("ggMPOg1uX1JOQWZFeDByc2Jm", "Chill", emptyList()),
            MoodItem("ggMPOg1uX3NISTh4UmtWcFgz", "Sad", emptyList()),
        )

        fun sampleSections() = listOf(
            SectionUi("Playlist pilihan", emptyList()),
        )
    }

    private fun TestScope.moodsViewModel(fake: FakeMusicRepository) = MoodsViewModel(
        fake,
        StandardTestDispatcher(testScheduler),
    )

    @Test
    fun moods_gagalSetelahSukses_daftarMoodLamaTetapAda() = runVmTest {
        val fake = FakeMusicRepository()
        val vm = moodsViewModel(fake)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.moods.size)

        // Muat ulang gagal (jaringan putus) — error tampil TAPI daftar
        // mood yang sudah dimuat tidak dikosongkan.
        fake.moodsError = RuntimeException("jaringan putus")
        vm.loadMoods()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(false, state.isLoading)
        assertTrue(state.error?.contains("jaringan putus") == true)
        assertEquals(2, state.moods.size)
        assertEquals("Chill", state.moods[0].title)
    }

    @Test
    fun moods_selectGagalLaluSukses_errorTerhapus() = runVmTest {
        val fake = FakeMusicRepository(moodError = RuntimeException("mood tidak ditemukan"))
        val vm = moodsViewModel(fake)
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertTrue(vm.uiState.value.error?.contains("mood tidak ditemukan") == true)
        assertTrue(vm.uiState.value.sections.isEmpty())

        // Setelah pulih, pilih lagi: error hilang, sections muncul.
        fake.moodError = null
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNull(state.error)
        assertEquals(1, state.sections.size)
        assertEquals(2, fake.moodCalls.size)
    }

    @Test
    fun moods_retryTanpaMoodTerpilih_hanyaMemuatUlangDaftar() = runVmTest {
        val fake = FakeMusicRepository()
        val vm = moodsViewModel(fake)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.moods.size)

        fake.moodsResult = listOf(MoodItem("params-focus", "Focus", emptyList()))
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf("Focus"), state.moods.map { it.title })
        assertNull(state.selectedMood)
        // Tanpa mood terpilih, retry tidak boleh memanggil mood() sama sekali.
        assertTrue(fake.moodCalls.isEmpty())
        assertNull(state.error)
    }

    @Test
    fun moods_selectKeduaSectionsKosong_sectionsDikosongkanTanpaError() = runVmTest {
        val fake = FakeMusicRepository()
        val vm = moodsViewModel(fake)
        advanceUntilIdle()
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.sections.size)

        // Mood kedua tidak punya sections — sections lama harus hilang,
        // bukan menempel, dan bukan error.
        fake.moodSections = emptyList()
        vm.selectMood(sampleMoods()[1])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Sad", state.selectedMood?.title)
        assertEquals(false, state.isSectionsLoading)
        assertTrue(state.sections.isEmpty())
        assertNull(state.error)
    }

    @Test
    fun moods_selectGagal_sectionsSebelumnyaDikosongkan() = runVmTest {
        val fake = FakeMusicRepository()
        val vm = moodsViewModel(fake)
        advanceUntilIdle()
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.sections.size)

        // Pilih mood lain yang gagal dimuat — sections lama dikosongkan
        // di awal selectMood, jadi layar tidak menampilkan sections basi.
        fake.moodError = RuntimeException("mood tidak ditemukan")
        vm.selectMood(sampleMoods()[1])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Sad", state.selectedMood?.title)
        assertTrue(state.sections.isEmpty())
        assertTrue(state.error?.contains("mood tidak ditemukan") == true)
        assertEquals(2, state.moods.size)
    }

    @Test
    fun moods_loadGagal_tidakMenghapusMoodTerpilihDanSections() = runVmTest {
        val fake = FakeMusicRepository()
        val vm = moodsViewModel(fake)
        advanceUntilIdle()
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.sections.size)

        // loadMoods() gagal — pilihan dan sections yang sedang
        // ditampilkan tidak boleh ikut hilang.
        fake.moodsError = RuntimeException("jaringan putus")
        vm.loadMoods()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.error?.contains("jaringan putus") == true)
        assertEquals("Chill", state.selectedMood?.title)
        assertEquals(1, state.sections.size)
        assertEquals(2, state.moods.size)
    }

    @Test
    fun moods_kosong_selectMoodTetapMemuatSections() = runVmTest {
        val fake = FakeMusicRepository(moodsResult = emptyList())
        val vm = moodsViewModel(fake)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.moods.isEmpty())
        assertNull(vm.uiState.value.error)

        // Daftar mood kosong bukan berarti mood tidak bisa dipilih —
        // selectMood tetap memanggil repository dan menampilkan sections.
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Chill", state.selectedMood?.title)
        assertEquals(1, state.sections.size)
        assertNull(state.error)
    }
}
