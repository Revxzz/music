package com.musictoday.ui.search

import com.musictoday.data.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.Thumbnail

/**
 * Tes unit SearchViewModel (Task 5A, TDD).
 *
 * Data contoh mengikuti docs/api-samples/search.json: query "payung teduh",
 * topResult artis "Parade Hujan", hasil pertama "Payung Teduh".
 * FakeMusicRepository didefinisikan di dalam file ini saja (pribadi).
 *
 * CATATAN: tes ini BELUM dieksekusi — Gradle di VM ini butuh approval
 * user yang belum ada, jadi `./gradlew test` belum bisa dijalankan.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private fun sampleItem(id: String, title: String, type: String = "song") = MusicItem(
        itemType = type,
        id = id,
        title = title,
        subtitle = if (type == "artist") "Artist • 3.53M monthly audience" else "Song • Payung Teduh",
        artists = listOf(ArtistRef("Payung Teduh", "UCHFN6KKjg7pNeNkGEoH_WNQ")),
        album = null,
        duration = null,
        durationSeconds = null,
        plays = null,
        year = null,
        index = null,
        thumbnails = listOf(
            Thumbnail("https://example.com/thumb-w60", 60u, 60u),
            Thumbnail("https://example.com/thumb-w120", 120u, 120u),
        ),
        url = null,
        explicit = false,
    )

    private fun sampleSearch(query: String, filter: String?) = SearchResponse(
        success = true,
        query = query,
        filter = filter,
        page = 1u,
        continuation = null,
        topResult = sampleItem("UC9bvRzBm9ihyiuUVkI_K3mw", "Parade Hujan", "artist"),
        results = listOf(
            sampleItem("UCHFN6KKjg7pNeNkGEoH_WNQ", "Payung Teduh", "artist"),
            sampleItem("jAYviJQYcAo", "Untuk Perempuan Yang Sedang Di Pelukan"),
        ),
    )

    // CATATAN PERBAIKAN (agen UI Home/Search): FakeMusicRepository semula
    // `private class` (nested, bukan inner) tapi memanggil `sampleSearch()`
    // milik outer class — itu tidak bisa dikompilasi Kotlin. Diubah jadi
    // `inner class` supaya akses ke fungsi contoh outer class legal.
    // BELUM TERVERIFIKASI (Gradle tidak bisa jalan di VM ini).
    private inner class FakeMusicRepository(
        var searchError: Throwable? = null,
        var emptyResult: Boolean = false,
        /** Filter yang mengembalikan hasil kosong (untuk uji Empty per filter). */
        var emptyFilters: Set<String?> = emptySet(),
        /** Bila true, topResult null tapi results tetap terisi. */
        var nullTopResult: Boolean = false,
    ) : MusicRepository by NoopRepository {
        /** Daftar (query, filter) yang diterima, sesuai urutan panggilan. */
        val searchCalls = mutableListOf<Pair<String, String?>>()

        override suspend fun search(query: String, filter: String?): SearchResponse {
            searchCalls.add(query to filter)
            searchError?.let { throw it }
            if (emptyResult || filter in emptyFilters) {
                return SearchResponse(true, query, filter, 1u, null, null, emptyList())
            }
            val full = sampleSearch(query, filter)
            return if (nullTopResult) full.copy(topResult = null) else full
        }
    }

    /**
     * Fake repository yang mengabaikan pembatalan untuk query yang gagal
     * (B2): `search()` yang gagal dibungkus `NonCancellable` sehingga
     * tetap melempar meski coroutine sudah dibatalkan — simulasi
     * panggilan blocking (seperti `bridge.search()` Rust lewat
     * `withContext(Dispatchers.IO)`). Query lain berhasil cepat dengan
     * judul per-query ("Hasil untuk X") supaya hasil basi bisa dibedakan
     * dari hasil baru.
     */
    private inner class NonCancellableFailingRepository(
        private val failingQueries: Set<String>,
        private val delayMillis: Long = 1_000,
    ) : MusicRepository by NoopRepository {
        override suspend fun search(query: String, filter: String?): SearchResponse {
            if (query in failingQueries) {
                withContext(NonCancellable) {
                    delay(delayMillis)
                    throw RuntimeException("timeout")
                }
            }
            delay(100)
            return SearchResponse(
                success = true,
                query = query,
                filter = filter,
                page = 1u,
                continuation = null,
                topResult = null,
                results = listOf(sampleItem("id-$query", "Hasil untuk $query")),
            )
        }
    }

    /** Fake yang menahan respons sampai [release]/[releaseAt]/[failAt] dipanggil — untuk menguji state Loading dan pembatalan hasil basi. */
    private class GatedFakeSearchRepository : MusicRepository by NoopRepository {
        var searchCalls = 0
        private val gates = mutableListOf<kotlinx.coroutines.CompletableDeferred<SearchResponse>>()

        override suspend fun search(query: String, filter: String?): SearchResponse {
            searchCalls++
            val gate = kotlinx.coroutines.CompletableDeferred<SearchResponse>()
            gates.add(gate)
            return gate.await()
        }

        fun release(response: SearchResponse) {
            gates.last().complete(response)
        }

        fun releaseAt(index: Int, response: SearchResponse) {
            gates[index].complete(response)
        }

        fun failAt(index: Int, error: Throwable) {
            gates[index].completeExceptionally(error)
        }
    }

    /** Implementasi kosong untuk method MusicRepository di luar search(). */
    private object NoopRepository : MusicRepository {
        override suspend fun home(): uniffi.musictoday_core.HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(query: String, filter: String?): SearchResponse =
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
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun setMain(testScheduler: kotlinx.coroutines.test.TestScope) {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler.testScheduler))
    }

    @Test
    fun `state awal Idle dan query kosong tidak memanggil repository`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake)
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertTrue(fake.searchCalls.isEmpty())
    }

    @Test
    fun `mengetik query memanggil search setelah debounce dan menampilkan topResult`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        // Belum lewat debounce: repository belum dipanggil.
        runCurrent()
        assertTrue(fake.searchCalls.isEmpty())

        advanceTimeBy(300)
        runCurrent()

        assertEquals(listOf("payung teduh" to null), fake.searchCalls)
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        val success = state as SearchUiState.Success
        assertEquals("Parade Hujan", success.topResult?.title)
        assertEquals(2, success.results.size)
        assertEquals("Payung Teduh", success.results[0].title)
    }

    @Test
    fun `mengetik cepat hanya memanggil sekali dengan query terakhir`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("pa")
        advanceTimeBy(100)
        viewModel.onQueryChange("payung")
        advanceTimeBy(100)
        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(1, fake.searchCalls.size)
        assertEquals("payung teduh", fake.searchCalls[0].first)
    }

    @Test
    fun `ganti filter saat query baru masih dalam debounce tidak memanggil dengan query lama`() = runTest {
        setMain(this)
        // BUG (audit C3 2026-12-22): filter yang diganti selagi query baru
        // masih dalam jendela debounce memicu pencarian dengan query
        // debounce yang sudah basi — panggilan API boros yang hasilnya
        // langsung dibuang. Tes ini gagal sebelum perbaikan (2 panggilan
        // setelah ganti filter, bukan 1).
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("payung teduh" to null), fake.searchCalls)

        // Ketik query baru (masih dalam jendela debounce), lalu ganti filter.
        viewModel.onQueryChange("payung teduh baru")
        advanceTimeBy(100)
        viewModel.onFilterSelected(SearchFilter.SONGS)
        runCurrent()
        assertEquals(1, fake.searchCalls.size)

        // Debounce selesai: hanya satu pencarian baru, dengan query
        // terbaru + filter terbaru.
        advanceTimeBy(300)
        runCurrent()
        assertEquals(
            listOf("payung teduh" to null, "payung teduh baru" to "songs"),
            fake.searchCalls,
        )
    }

    @Test
    fun `filter Lagu memanggil search dengan filter songs`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("payung teduh" to null), fake.searchCalls)

        viewModel.onFilterSelected(SearchFilter.SONGS)
        runCurrent()

        assertEquals(2, fake.searchCalls.size)
        assertEquals("payung teduh" to "songs", fake.searchCalls[1])
        assertEquals(SearchFilter.SONGS, viewModel.selectedFilter.value)
    }

    @Test
    fun `filter Album Artis Playlist memakai nilai api masing-masing`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 0)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(1)
        runCurrent()

        viewModel.onFilterSelected(SearchFilter.ALBUMS)
        runCurrent()
        viewModel.onFilterSelected(SearchFilter.ARTISTS)
        runCurrent()
        viewModel.onFilterSelected(SearchFilter.PLAYLISTS)
        runCurrent()

        assertEquals(
            listOf(
                "payung teduh" to null,
                "payung teduh" to "albums",
                "payung teduh" to "artists",
                "payung teduh" to "playlists",
            ),
            fake.searchCalls,
        )
    }

    @Test
    fun `repository melempar menjadi Error berbahasa Indonesia`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository(searchError = RuntimeException("timeout"))
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Error)
        assertTrue((state as SearchUiState.Error).message.contains("Pencarian gagal"))
    }

    @Test
    fun `hasil kosong menjadi Empty`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository(emptyResult = true)
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("zzz-tidak-ada")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(SearchUiState.Empty, viewModel.uiState.value)
    }

    @Test
    fun `retry setelah error memanggil search lagi`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository(searchError = RuntimeException("timeout"))
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Error)

        fake.searchError = null
        viewModel.retry()
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals(2, fake.searchCalls.size)
    }

    @Test
    fun `Loading tampil selama repository belum menjawab`() = runTest {
        setMain(this)
        val fake = GatedFakeSearchRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(1, fake.searchCalls)
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        fake.release(sampleSearch("payung teduh", null))
        advanceTimeBy(1)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals("Parade Hujan", (state as SearchUiState.Success).topResult?.title)
    }

    @Test
    fun `filter Album yang hasilnya kosong menjadi Empty`() = runTest {
        setMain(this)
        // Kasus LEDGER Task 5A: albums/artists/playlists belum ter-probe
        // live — bila API mengembalikan kosong untuk satu filter, state
        // harus Empty (bukan layar kosong tanpa penjelasan).
        val fake = FakeMusicRepository(emptyFilters = setOf("albums"))
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Success)

        viewModel.onFilterSelected(SearchFilter.ALBUMS)
        runCurrent()

        assertEquals(SearchUiState.Empty, viewModel.uiState.value)
        assertEquals(
            listOf("payung teduh" to null, "payung teduh" to "albums"),
            fake.searchCalls,
        )
    }

    @Test
    fun `ganti filter saat query kosong tidak memanggil repository dan tetap Idle`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onFilterSelected(SearchFilter.SONGS)
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertTrue(fake.searchCalls.isEmpty())
        assertEquals(SearchFilter.SONGS, viewModel.selectedFilter.value)
    }

    @Test
    fun `menghapus query kembali ke Idle tanpa panggilan baru`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Success)
        assertEquals(1, fake.searchCalls.size)

        viewModel.onQueryChange("")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertEquals(1, fake.searchCalls.size)
    }

    @Test
    fun `retry mempertahankan filter yang aktif`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository(searchError = RuntimeException("timeout"))
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        viewModel.onFilterSelected(SearchFilter.SONGS)
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Error)

        fake.searchError = null
        viewModel.retry()
        runCurrent()

        assertEquals(
            listOf(
                "payung teduh" to null,
                "payung teduh" to "songs",
                "payung teduh" to "songs",
            ),
            fake.searchCalls,
        )
        assertTrue(viewModel.uiState.value is SearchUiState.Success)
    }

    @Test
    fun `topResult null tapi hasil ada tetap Success`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository(nullTopResult = true)
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        val success = state as SearchUiState.Success
        assertEquals(null, success.topResult)
        assertEquals(2, success.results.size)
    }

    @Test
    fun `query hanya spasi tidak memanggil repository dan tetap Idle`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("   ")
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertTrue(fake.searchCalls.isEmpty())
    }

    @Test
    fun `retry saat query kosong tidak memanggil repository`() = runTest {
        setMain(this)
        val fake = FakeMusicRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.retry()
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertTrue(fake.searchCalls.isEmpty())
    }

    @Test
    fun `menghapus query saat pencarian berjalan membatalkan hasil basi`() = runTest {
        setMain(this)
        val fake = GatedFakeSearchRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        viewModel.onQueryChange("")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Idle, viewModel.uiState.value)

        // Respons pencarian lama dilepas belakangan: tidak boleh muncul.
        fake.release(sampleSearch("payung teduh", null))
        advanceTimeBy(1)
        runCurrent()
        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
    }

    @Test
    fun `retry yang basi tidak menimpa pencarian terbaru`() = runTest {
        setMain(this)
        // BUG (audit tes 2026-12-22): retry() dulu berjalan di coroutine
        // sendiri di luar collectLatest, jadi pencarian retry (query lama)
        // bisa selesai belakangan dan menimpa hasil pencarian terbaru.
        // Tes ini gagal sebelum perbaikan runSearch single-flight.
        val fake = GatedFakeSearchRepository()
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        fake.failAt(0, RuntimeException("timeout"))
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Error)

        // Retry query lama masih berjalan saat pengguna mengetik query baru.
        viewModel.retry()
        runCurrent()
        assertEquals(2, fake.searchCalls)
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        viewModel.onQueryChange("payung")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(3, fake.searchCalls)
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        // Respons retry (basi) dilepas belakangan: tidak boleh menimpa.
        fake.releaseAt(1, sampleSearch("payung teduh", null))
        advanceTimeBy(1)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        fake.releaseAt(2, sampleSearch("payung", null))
        advanceTimeBy(1)
        runCurrent()
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals("Parade Hujan", (state as SearchUiState.Success).topResult?.title)
    }

    @Test
    fun `repository melempar Error UnsatisfiedLinkError menjadi Error bukan crash`() = runTest {
        setMain(this)
        // B2: repository nyata turun ke UniFFI/JNI — kegagalan .so
        // adalah Error, bukan Exception. Tanpa catch Throwable, Error
        // ini lolos dari viewModelScope.launch -> uncaught -> runTest
        // GAGAL. Tes ini membuktikan wiring, bukan cuma kode tertulis.
        val fake = FakeMusicRepository(
            searchError = UnsatisfiedLinkError("libmusictoday_core.so tidak ditemukan"),
        )
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Error)
        assertTrue((state as SearchUiState.Error).message.contains("Pencarian gagal"))
    }

    @Test
    fun `error basi dari pencarian yang dibatalkan tidak menimpa hasil baru`() = runTest {
        setMain(this)
        // B2 (stale-error race): pencarian A gagal TAPI mengabaikan
        // pembatalan (panggilan blocking) — lemparannya datang setelah
        // pencarian B selesai. Tanpa guard ensureActive() di catch,
        // Error basi itu menimpa Success B.
        val fake = NonCancellableFailingRepository(failingQueries = setOf("payung"))
        val viewModel = SearchViewModel(fake, debounceMillis = 300)
        val seenStates = mutableListOf<SearchUiState>()
        val collectJob = launch { viewModel.uiState.collect { seenStates.add(it) } }
        runCurrent()

        viewModel.onQueryChange("payung")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        // B selesai (delay 100): Success B.
        advanceTimeBy(200)
        runCurrent()
        val midState = viewModel.uiState.value
        assertTrue(midState is SearchUiState.Success)
        assertEquals(
            "Hasil untuk payung teduh",
            (midState as SearchUiState.Success).results[0].title,
        )

        // A melempar belakangan (t=1300): tidak boleh menimpa Success B.
        advanceTimeBy(1_000)
        runCurrent()
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals(
            "Hasil untuk payung teduh",
            (state as SearchUiState.Success).results[0].title,
        )
        assertTrue(
            "Error basi sempat tampil: $seenStates",
            seenStates.none { it is SearchUiState.Error },
        )
        collectJob.cancel()
    }

    @Test
    fun `error basi tidak menimpa Idle saat query dihapus selagi pencarian berjalan`() = runTest {
        setMain(this)
        // B2: varian stale-error race yang sama — query dihapus saat
        // pencarian A (gagal, mengabaikan pembatalan) masih berjalan:
        // lemparan A yang datang belakangan tidak boleh mengubah Idle
        // menjadi Error.
        val fake = NonCancellableFailingRepository(failingQueries = setOf("payung"))
        val viewModel = SearchViewModel(fake, debounceMillis = 300)
        val seenStates = mutableListOf<SearchUiState>()
        val collectJob = launch { viewModel.uiState.collect { seenStates.add(it) } }
        runCurrent()

        viewModel.onQueryChange("payung")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        viewModel.onQueryChange("")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Idle, viewModel.uiState.value)

        // A melempar belakangan (t=1300): Idle harus bertahan.
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertTrue(
            "Error basi sempat tampil: $seenStates",
            seenStates.none { it is SearchUiState.Error },
        )
        collectJob.cancel()
    }

    @Test
    fun `retry setelah Error UnsatisfiedLinkError tetap Error bukan crash`() = runTest {
        setMain(this)
        // B2: retry() memakai jalur search() yang sama — Error dari
        // native tidak boleh lolos dan crash, baik dari ketikan maupun
        // dari tombol "Coba lagi".
        val fake = FakeMusicRepository(
            searchError = UnsatisfiedLinkError("libmusictoday_core.so tidak ditemukan"),
        )
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Error)

        viewModel.retry()
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Error)
        assertEquals(2, fake.searchCalls.size)
    }
}
