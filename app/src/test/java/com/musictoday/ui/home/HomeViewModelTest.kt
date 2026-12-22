package com.musictoday.ui.home

import com.musictoday.data.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.AlbumRef
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Section
import uniffi.musictoday_core.Thumbnail

/**
 * Tes unit HomeViewModel (Task 5A, TDD).
 *
 * Data contoh mengikuti docs/api-samples/home.json: section pertama
 * "Song mixes" berisi lagu "Negoro Angin" (Denny Caknan).
 * FakeMusicRepository didefinisikan di dalam file ini saja (pribadi).
 *
 * CATATAN: tes ini dieksekusi di CI GitHub Actions (Gradle rusak di VM
 * Muse, jadi kompilasi/eksekusi lokal tidak bisa membuktikan apa-apa).
 * CI run 50933865595 mengeksekusi file ini: 5 tes error-path gagal
 * karena exception dari blok `async` membatalkan Job induk — diperbaiki
 * 07:48 WIB dengan Result + getOrThrow (lihat HomeViewModel.kt).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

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
            Section(
                "Take it easy",
                "",
                listOf(sampleItem("BLQPNaBklGA", "Negoro Angin")),
            ),
            Section("All hits", "", listOf(sampleItem("abc", "Lagu Hit"))),
        ),
    )

    /** Fake yang menahan respons sampai [release] dipanggil — untuk menguji state Loading. */
    private class GatedFakeMusicRepository(
        private val response: HomeResponse,
    ) : MusicRepository by NoopRepository {
        var homeCalls = 0
        private var gate: kotlinx.coroutines.CompletableDeferred<HomeResponse>? = null
        private val gates = mutableListOf<kotlinx.coroutines.CompletableDeferred<HomeResponse>>()

        override suspend fun home(): HomeResponse {
            homeCalls++
            gate = kotlinx.coroutines.CompletableDeferred()
            gates += gate!!
            return gate!!.await()
        }

        fun release() {
            gate?.complete(response)
        }

        /** Lepas gate dari panggilan home() pertama — untuk menguji load basi. */
        fun releaseFirst() {
            gates.firstOrNull()?.complete(response)
        }
    }

    private class FakeMusicRepository(
        var homeResult: HomeResponse = HomeResponse(true, emptyList()),
        var homeError: Throwable? = null,
        var exploreResult: HomeResponse = HomeResponse(true, emptyList()),
        var exploreError: Throwable? = null,
        var chartsResult: HomeResponse = HomeResponse(true, emptyList()),
        var chartsError: Throwable? = null,
        var fallbackActive: Boolean = false,
        var fallbackError: Throwable? = null,
    ) : MusicRepository by NoopRepository {
        var homeCalls = 0
        var exploreCalls = 0
        var chartsCalls = 0

        override suspend fun home(): HomeResponse {
            homeCalls++
            homeError?.let { throw it }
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

    /** Implementasi kosong untuk method MusicRepository di luar home(). */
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

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `state awal Loading lalu Success dengan sections dari repository`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = GatedFakeMusicRepository(sampleHome())
        val viewModel = HomeViewModel(fake)

        // Masih Loading selama repository belum menjawab.
        assertEquals(HomeUiState.Loading, viewModel.uiState.value)

        fake.release()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        val sections = (state as HomeUiState.Success).sections
        assertEquals(3, sections.size)
        assertEquals("Song mixes", sections[0].title)
        assertEquals("Negoro Angin", sections[1].items[0].title)
        assertEquals(1, fake.homeCalls)
    }

    @Test
    fun `retry saat load pertama masih berjalan membatalkan load lama`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = GatedFakeMusicRepository(sampleHome())
        val viewModel = HomeViewModel(fake)

        // Load pertama masih menunggu jaringan.
        assertEquals(HomeUiState.Loading, viewModel.uiState.value)
        assertEquals(1, fake.homeCalls)

        // Retry memulai load kedua; load pertama harus dibatalkan.
        viewModel.retry()
        advanceUntilIdle()
        assertEquals(HomeUiState.Loading, viewModel.uiState.value)
        assertEquals(2, fake.homeCalls)

        // Gate pertama dilepas belakangan: hasil load lama yang sudah
        // dibatalkan tidak boleh menimpa state (tanpa pembatalan, state
        // di sini sudah menjadi Success basi).
        fake.releaseFirst()
        advanceUntilIdle()
        assertEquals(HomeUiState.Loading, viewModel.uiState.value)

        // Hanya load kedua yang menentukan state akhir.
        fake.release()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(3, (state as HomeUiState.Success).sections.size)
    }

    @Test
    fun `repository melempar menjadi Error berbahasa Indonesia`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeError = RuntimeException("timeout"))
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Error)
        // Pesan error harus Bahasa Indonesia dan menjelaskan aksi user.
        assertTrue((state as HomeUiState.Error).message.contains("Gagal memuat"))
    }

    @Test
    fun `repository melempar Error JNA menjadi Error bukan crash`() = runTest {
        // A2 (audit launch 2026-12-22): panggilan UniFFI bisa melempar
        // Error — UnsatisfiedLinkError dari binding native yang baru
        // dimuat saat pertama dipanggil — bukan hanya Exception. Sebelum
        // perbaikan ini Error itu lolos dari viewModelScope.launch →
        // crash saat Beranda pertama dimuat; sekarang jadi state Error
        // + tombol coba lagi, seperti kegagalan jaringan.
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeError = UnsatisfiedLinkError("dlopen gagal: libmusictoday_core.so"),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Error)
        assertTrue((state as HomeUiState.Error).message.contains("Gagal memuat"))
    }

    @Test
    fun `sections kosong menjadi Empty`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeResult = HomeResponse(true, emptyList()))
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        assertEquals(HomeUiState.Empty, viewModel.uiState.value)
    }

    @Test
    fun `section tanpa item disaring, semua kosong menjadi Empty`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = HomeResponse(
                success = true,
                sections = listOf(
                    Section("Kosong", "", emptyList()),
                    Section("Berisi", "", listOf(sampleItem("x", "Satu Lagu"))),
                ),
            ),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(1, (state as HomeUiState.Success).sections.size)
        assertEquals("Berisi", state.sections[0].title)
    }

    @Test
    fun `retry memuat ulang setelah error dan berhasil`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeError = RuntimeException("timeout"))
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Error)

        fake.homeError = null
        fake.homeResult = sampleHome()
        viewModel.retry()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(3, (state as HomeUiState.Success).sections.size)
        assertEquals(2, fake.homeCalls)
    }

    @Test
    fun `success=false menjadi Error bukan Empty`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        // Bentuk error API (docs/API-CONTRACT.md §2): success=false.
        val fake = FakeMusicRepository(homeResult = HomeResponse(false, emptyList()))
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Error)
        assertTrue((state as HomeUiState.Error).message.contains("Gagal memuat"))
    }

    @Test
    fun `success=false dengan sections tetap menjadi Error bukan Success`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeResult = HomeResponse(false, sampleHome().sections))
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Error)
    }

    @Test
    fun `CancellationException tidak diubah menjadi Error`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeError = kotlinx.coroutines.CancellationException("dibatalkan"),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        // Pembatalan bukan kegagalan API: state tetap Loading, bukan Error.
        assertEquals(HomeUiState.Loading, viewModel.uiState.value)
    }

    @Test
    fun `retry setelah Empty berhasil memuat`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeResult = HomeResponse(true, emptyList()))
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()
        assertEquals(HomeUiState.Empty, viewModel.uiState.value)

        fake.homeResult = sampleHome()
        viewModel.retry()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(3, (state as HomeUiState.Success).sections.size)
        assertEquals(2, fake.homeCalls)
    }

    @Test
    fun `retry yang gagal lagi tetap Error dan tidak crash`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeError = RuntimeException("timeout"))
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Error)

        viewModel.retry()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Error)
        assertEquals(2, fake.homeCalls)
    }

    // --- Mode cadangan (Task 8) ---

    @Test
    fun `fallback aktif terekspos di state saat home berhasil`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeResult = sampleHome(), fallbackActive = true)
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Success)
        assertTrue(viewModel.isFallbackActive.value)
    }

    @Test
    fun `fallback tidak aktif bernilai false saat home berhasil`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeResult = sampleHome(), fallbackActive = false)
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Success)
        assertEquals(false, viewModel.isFallbackActive.value)
    }

    @Test
    fun `fallback aktif tetap terekspos walau home error`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        // Fallback bisa sudah aktif dari request sebelumnya (flag sticky).
        val fake = FakeMusicRepository(
            homeError = RuntimeException("timeout"),
            fallbackActive = true,
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Error)
        assertTrue(viewModel.isFallbackActive.value)
    }

    @Test
    fun `retry membaca ulang flag fallback`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(homeResult = sampleHome(), fallbackActive = false)
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()
        assertEquals(false, viewModel.isFallbackActive.value)

        fake.fallbackActive = true
        viewModel.retry()
        advanceUntilIdle()

        assertTrue(viewModel.isFallbackActive.value)
    }

    // --- Explore & Charts (Fix Pass 3 item 6, N8 lanjutan) ---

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

    @Test
    fun `explore dan charts dimuat paralel dan masuk Success`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreResult = sampleExplore(),
            chartsResult = sampleCharts(),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        state as HomeUiState.Success
        assertEquals(3, state.sections.size)
        assertEquals(1, state.exploreSections.size)
        assertEquals("Mood & genre", state.exploreSections[0].title)
        assertEquals("Lagu Jelajah", state.exploreSections[0].items[0].title)
        assertEquals(1, state.chartSections.size)
        assertEquals("Top 100 Indonesia", state.chartSections[0].title)
        assertEquals("Lagu Tangga Lagu", state.chartSections[0].items[0].title)
        assertEquals(1, fake.homeCalls)
        assertEquals(1, fake.exploreCalls)
        assertEquals(1, fake.chartsCalls)
    }

    @Test
    fun `explore melempar tetap Success, grup Jelajahi kosong`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreError = RuntimeException("timeout"),
            chartsResult = sampleCharts(),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        state as HomeUiState.Success
        assertEquals(3, state.sections.size)
        assertTrue(state.exploreSections.isEmpty())
        assertEquals(1, state.chartSections.size)
    }

    @Test
    fun `charts success=false tetap Success, grup Tangga Lagu kosong`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreResult = sampleExplore(),
            chartsResult = HomeResponse(false, sampleCharts().sections),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        state as HomeUiState.Success
        assertEquals(1, state.exploreSections.size)
        assertTrue(state.chartSections.isEmpty())
    }

    @Test
    fun `home kosong tapi explore berisi menjadi Success bukan Empty`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = HomeResponse(true, emptyList()),
            exploreResult = sampleExplore(),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(1, (state as HomeUiState.Success).exploreSections.size)
    }

    @Test
    fun `ketiganya kosong menjadi Empty`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = HomeResponse(true, emptyList()),
            exploreResult = HomeResponse(true, emptyList()),
            chartsResult = HomeResponse(true, emptyList()),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        assertEquals(HomeUiState.Empty, viewModel.uiState.value)
    }

    @Test
    fun `section tanpa item di explore dan charts disaring`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreResult = HomeResponse(
                success = true,
                sections = listOf(
                    Section("Kosong", "", emptyList()),
                    Section("Berisi", "", listOf(sampleItem("e9", "Satu Lagu"))),
                ),
            ),
            chartsResult = HomeResponse(
                success = true,
                sections = listOf(Section("Kosong", "", emptyList())),
            ),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        state as HomeUiState.Success
        assertEquals(1, state.exploreSections.size)
        assertEquals("Berisi", state.exploreSections[0].title)
        assertTrue(state.chartSections.isEmpty())
    }

    @Test
    fun `retry memuat ulang explore dan charts juga`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreResult = sampleExplore(),
            chartsResult = sampleCharts(),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Success)

        viewModel.retry()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(2, fake.homeCalls)
        assertEquals(2, fake.exploreCalls)
        assertEquals(2, fake.chartsCalls)
    }

    @Test
    fun `home error tetap Error walau explore dan charts berhasil`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeError = RuntimeException("timeout"),
            exploreResult = sampleExplore(),
            chartsResult = sampleCharts(),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is HomeUiState.Error)
    }

    // --- B1 (gelombang hardening 2026-12-22): kegagalan native JNA/UniFFI
    // adalah java.lang.Error, bukan Exception. Keempat tes di bawah adalah
    // bukti wiring L4: bila ViewModel tidak menangkap Error itu, exception
    // lolos dari viewModelScope.launch → uncaught → runTest GAGAL, bukan
    // sekadar assert gagal. ---

    @Test
    fun `home melempar UnsatisfiedLinkError menjadi Error bukan crash`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeError = UnsatisfiedLinkError("libmusictoday_core.so tidak ditemukan"),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Error)
        assertTrue((state as HomeUiState.Error).message.contains("Gagal memuat"))
    }

    @Test
    fun `retry setelah home melempar LinkageError berhasil memuat`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeError = UnsatisfiedLinkError("libmusictoday_core.so tidak ditemukan"),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Error)

        fake.homeError = null
        fake.homeResult = sampleHome()
        viewModel.retry()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        assertEquals(3, (state as HomeUiState.Success).sections.size)
        assertEquals(2, fake.homeCalls)
    }

    @Test
    fun `explore melempar NoClassDefFoundError tetap Success, grup Jelajahi kosong`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        // Kelas nyata dari kegagalan R8 run #21 (coil3.PlatformContext).
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreError = NoClassDefFoundError("coil3/PlatformContext"),
            chartsResult = sampleCharts(),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        state as HomeUiState.Success
        assertEquals(3, state.sections.size)
        assertTrue(state.exploreSections.isEmpty())
        assertEquals(1, state.chartSections.size)
    }

    @Test
    fun `charts melempar UnsatisfiedLinkError tetap Success, grup Tangga Lagu kosong`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            exploreResult = sampleExplore(),
            chartsError = UnsatisfiedLinkError("libmusictoday_core.so tidak ditemukan"),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is HomeUiState.Success)
        state as HomeUiState.Success
        assertEquals(1, state.exploreSections.size)
        assertTrue(state.chartSections.isEmpty())
    }

    @Test
    fun `isFallbackActive melempar UnsatisfiedLinkError tidak merusak Success`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeResult = sampleHome(),
            fallbackError = UnsatisfiedLinkError("fallbackActive() gagal"),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        // Load sukses tetap sukses; flag gagal dibaca bukan error UI.
        assertTrue(viewModel.uiState.value is HomeUiState.Success)
        assertEquals(false, viewModel.isFallbackActive.value)

        // refreshFallbackFlag() yang dipanggil layar saat masuk komposisi
        // juga tidak boleh melempar.
        viewModel.refreshFallbackFlag()
        assertTrue(viewModel.uiState.value is HomeUiState.Success)
    }

    @Test
    fun `home error dan isFallbackActive melempar Error tetap Error bukan crash`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fake = FakeMusicRepository(
            homeError = RuntimeException("timeout"),
            fallbackError = UnsatisfiedLinkError("fallbackActive() gagal"),
        )
        val viewModel = HomeViewModel(fake)
        advanceUntilIdle()

        // Jalur catch load() memanggil refreshFallbackFlag() lagi; lemparan
        // Error dari sana tidak boleh lolos dari launch → crash.
        assertTrue(viewModel.uiState.value is HomeUiState.Error)
    }
}
