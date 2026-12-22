package com.musictoday.ui.home

import androidx.lifecycle.viewModelScope
import com.musictoday.data.MusicRepository
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.AlbumRef
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Section
import uniffi.musictoday_core.Thumbnail

/**
 * Tes hardening HomeViewModel (wave G4).
 *
 * Menutup celah coverage HomeViewModelTest: gagal muat jaringan
 * (IOException), retry setelah success=false, explore+charts yang
 * sama-sama gagal, campuran kosong dari ketiga sumber, dan jalur
 * mode cadangan — flag fallback yang melempar serta pembacaan ulang
 * flag lewat [HomeViewModel.refreshFallbackFlag].
 *
 * Semua tes memakai [runVmTest] (pola PlayerViewModelTest): scope VM
 * dibatalkan di `finally` sebelum cleanup runTest, supaya tidak ada
 * coroutine VM yang tertinggal di scheduler. File ini TIDAK mengubah
 * file tes yang sudah ada dan tidak melemahkan satu pun tes lama.
 *
 * CATATAN: belum dieksekusi — Gradle di VM Muse rusak (socket
 * Java→Java di loopback), jadi kompilasi + eksekusi hanya bisa
 * dibuktikan CI GitHub Actions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelHardeningTest {

    private fun sampleItem(id: String, title: String) = MusicItem(
        itemType = "song",
        id = id,
        title = title,
        subtitle = "Denny Caknan • 179M plays",
        artists = listOf(ArtistRef("Denny Caknan", "UCrXRY_7SVVmc6TykwhRGUNQ")),
        album = AlbumRef("Negoro Angin", "MPREb_Td7gsVHlRUa"),
        duration = null,
        durationSeconds = null,
        plays = "179M plays",
        year = null,
        index = null,
        thumbnails = listOf(
            Thumbnail("https://example.com/thumb-w60", 60u, 60u),
            Thumbnail("https://example.com/thumb-w120", 120u, 120u),
        ),
        url = "https://music.youtube.com/watch?v=$id",
        explicit = false,
    )

    private fun sampleHome() = HomeResponse(
        success = true,
        sections = listOf(
            Section("Song mixes", "", (1..3).map { sampleItem("id$it", "Lagu $it") }),
            Section("Take it easy", "", listOf(sampleItem("BLQPNaBklGA", "Negoro Angin"))),
            Section("All hits", "", listOf(sampleItem("abc", "Lagu Hit"))),
        ),
    )

    private fun sampleExplore() = HomeResponse(
        success = true,
        sections = listOf(
            Section("Mood & genre", "", listOf(sampleItem("e1", "Lagu Jelajah"))),
        ),
    )

    private fun sampleCharts() = HomeResponse(
        success = true,
        sections = listOf(
            Section("Top 100 Indonesia", "", listOf(sampleItem("c1", "Lagu Tangga Lagu"))),
        ),
    )

    private class FakeMusicRepository(
        var homeResult: HomeResponse = HomeResponse(true, emptyList()),
        var homeError: Throwable? = null,
        /** Bila > 0, home() menunggu selama ini sebelum menjawab (uji Loading saat retry). */
        var homeDelayMillis: Long = 0,
        var exploreResult: HomeResponse = HomeResponse(true, emptyList()),
        var exploreError: Throwable? = null,
        var chartsResult: HomeResponse = HomeResponse(true, emptyList()),
        var chartsError: Throwable? = null,
        var fallbackActive: Boolean = false,
        /** Bila diisi, isFallbackActive() melempar ini (simulasi JNA/pointer native gagal). */
        var fallbackError: Throwable? = null,
    ) : MusicRepository by NoopRepository {
        var homeCalls = 0
        var exploreCalls = 0
        var chartsCalls = 0

        override suspend fun home(): HomeResponse {
            homeCalls++
            homeError?.let { throw it }
            if (homeDelayMillis > 0) delay(homeDelayMillis)
            return homeResult
        }

        override suspend fun explore(): HomeResponse {
            exploreCalls++
            exploreError?.let { throw it }
            return exploreResult
        }

        override suspend fun charts(): HomeResponse {
            chartsCalls++
            chartsError?.let { throw it }
            return chartsResult
        }

        override fun isFallbackActive(): Boolean {
            fallbackError?.let { throw it }
            return fallbackActive
        }
    }

    /** Implementasi kosong untuk method MusicRepository di luar home/explore/charts. */
    private object NoopRepository : MusicRepository {
        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(query: String, filter: String?): uniffi.musictoday_core.SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun audio(id: String): uniffi.musictoday_core.SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun album(id: String): com.musictoday.data.AlbumDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun artist(id: String): com.musictoday.data.ArtistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun playlist(id: String): com.musictoday.data.PlaylistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun moods(): List<com.musictoday.data.MoodItem> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun mood(id: String): List<com.musictoday.data.SectionUi> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun lyrics(id: String, artist: String, title: String): List<com.musictoday.data.LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override fun isFallbackActive(): Boolean = false
    }

    private var activeVm: HomeViewModel? = null

    /**
     * Pengganti [runTest] (pola PlayerViewModelTest): batalkan
     * viewModelScope VM di `finally`, sebelum cleanup runTest.
     */
    private fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            activeVm?.viewModelScope?.cancel()
            activeVm = null
        }
    }

    private fun TestScope.newHomeViewModel(fake: FakeMusicRepository): HomeViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        return HomeViewModel(fake).also { activeVm = it }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // --- Home gagal muat ---

    @Test
    fun `IOException jaringan menjadi Error berbahasa Indonesia`() = runVmTest {
        val fake = FakeMusicRepository(homeError = IOException("Unable to resolve host"))
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Error)
        assertTrue((state as HomeUiState.Error).message.contains("Gagal memuat"))
        assertEquals(1, fake.homeCalls)
    }

    @Test
    fun `success=false lalu retry berhasil menjadi Success`() = runVmTest {
        val fake = FakeMusicRepository(homeResult = HomeResponse(false, emptyList()))
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Error)

        fake.homeResult = sampleHome()
        viewModel.retry()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(3, (state as HomeUiState.Success).sections.size)
        assertEquals(2, fake.homeCalls)
    }

    @Test
    fun `success=false lalu retry masih success=false tetap Error`() = runVmTest {
        val fake = FakeMusicRepository(homeResult = HomeResponse(false, emptyList()))
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Error)

        viewModel.retry()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Error)
        assertEquals(2, fake.homeCalls)
    }

    @Test
    fun `retry setelah Error menampilkan Loading selama load berjalan`() = runVmTest {
        val fake = FakeMusicRepository(homeError = IOException("timeout"))
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Error)

        fake.homeError = null
        fake.homeResult = sampleHome()
        fake.homeDelayMillis = 500
        viewModel.retry()
        runCurrent()

        // Load kedua masih menunggu jaringan: tombol "Coba lagi" sudah
        // hilang, state Loading (bukan Error basi).
        assertEquals(HomeUiState.Loading, viewModel.uiState.value)

        advanceTimeBy(500)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(3, (state as HomeUiState.Success).sections.size)
        assertEquals(2, fake.homeCalls)
    }

    // --- Explore & charts gagal ---

    @Test
    fun `explore dan charts sama-sama melempar tetap Success dengan kedua grup kosong`() = runVmTest {
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreError = RuntimeException("timeout"),
            chartsError = RuntimeException("timeout"),
        )
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        state as HomeUiState.Success
        assertEquals(3, state.sections.size)
        assertTrue(state.exploreSections.isEmpty())
        assertTrue(state.chartSections.isEmpty())
        assertEquals(1, fake.exploreCalls)
        assertEquals(1, fake.chartsCalls)
    }

    @Test
    fun `home kosong explore success=false charts melempar menjadi Empty`() = runVmTest {
        val fake = FakeMusicRepository(
            homeResult = HomeResponse(true, emptyList()),
            exploreResult = HomeResponse(false, sampleExplore().sections),
            chartsError = RuntimeException("timeout"),
        )
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()

        assertEquals(HomeUiState.Empty, viewModel.uiState.value)
    }

    // --- Mode cadangan (fallback) ---

    @Test
    fun `home success=false dengan fallback aktif tetap Error dan flag terekspos`() = runVmTest {
        val fake = FakeMusicRepository(
            homeResult = HomeResponse(false, emptyList()),
            fallbackActive = true,
        )
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Error)
        assertTrue(viewModel.isFallbackActive.value)
    }

    @Test
    fun `pembacaan flag fallback yang melempar tidak menurunkan Success jadi Error`() = runVmTest {
        // refreshFallbackFlag() wajib best-effort: lemparan dari UniFFI
        // (pointer native di-dispose / JNA gagal) tidak boleh membuang
        // data home yang sudah berhasil dimuat.
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            fallbackError = RuntimeException("JNA gagal"),
        )
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(3, (state as HomeUiState.Success).sections.size)
        assertFalse(viewModel.isFallbackActive.value)
    }

    @Test
    fun `pembacaan flag fallback yang melempar saat home error tetap Error tanpa crash`() = runVmTest {
        val fake = FakeMusicRepository(
            homeError = IOException("timeout"),
            fallbackError = RuntimeException("JNA gagal"),
        )
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Error)
        assertFalse(viewModel.isFallbackActive.value)
    }

    @Test
    fun `refreshFallbackFlag langsung memperbarui banner tanpa reload`() = runVmTest {
        val fake = FakeMusicRepository(homeResult = sampleHome(), fallbackActive = false)
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()
        assertFalse(viewModel.isFallbackActive.value)
        assertEquals(1, fake.homeCalls)

        // Fallback aktif saat pengguna di layar lain, lalu kembali ke Home:
        // banner harus tampil tanpa menunggu retry.
        fake.fallbackActive = true
        viewModel.refreshFallbackFlag()

        assertTrue(viewModel.isFallbackActive.value)
        assertEquals(1, fake.homeCalls)
        assertTrue(viewModel.uiState.value is HomeUiState.Success)
    }

    @Test
    fun `refreshFallbackFlag yang melempar mempertahankan nilai terakhir`() = runVmTest {
        val fake = FakeMusicRepository(homeResult = sampleHome(), fallbackActive = true)
        val viewModel = newHomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.isFallbackActive.value)

        fake.fallbackError = RuntimeException("JNA gagal")
        viewModel.refreshFallbackFlag()

        // Flag gagal dibaca bukan error UI: nilai terakhir dipertahankan,
        // state Success tidak berubah, tidak ada crash.
        assertTrue(viewModel.isFallbackActive.value)
        assertTrue(viewModel.uiState.value is HomeUiState.Success)
    }
}
