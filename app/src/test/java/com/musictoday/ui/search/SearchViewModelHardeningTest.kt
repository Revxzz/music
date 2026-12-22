package com.musictoday.ui.search

import androidx.lifecycle.viewModelScope
import com.musictoday.data.MusicRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.Thumbnail

/**
 * Tes hardening SearchViewModel (wave G4).
 *
 * Menutup celah coverage SearchViewModelTest + SearchCancelTest:
 * search kosong (pemulihan Empty, hapus query setelah Empty), search
 * gagal jaringan (IOException), CancellationException, debounce
 * (batas 300 ms, hapus query dalam jendela debounce, trim spasi),
 * hasil basi (kegagalan basi tidak menimpa Success, ganti filter saat
 * pencarian berjalan), dan bentuk respons `success=false` dari API.
 *
 * Semua tes memakai [runVmTest] (pola PlayerViewModelTest): scope VM
 * dibatalkan di `finally` sebelum cleanup runTest, supaya loop
 * collectLatest di viewModelScope tidak tertinggal di scheduler.
 * File ini TIDAK mengubah file tes yang sudah ada dan tidak melemahkan
 * satu pun tes lama.
 *
 * CATATAN: belum dieksekusi — Gradle di VM Muse rusak (socket
 * Java→Java di loopback), jadi kompilasi + eksekusi hanya bisa
 * dibuktikan CI GitHub Actions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelHardeningTest {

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

    /** Respons dengan judul berbeda per sumber, supaya hasil basi bisa dibedakan dari hasil baru. */
    private fun taggedResponse(query: String, filter: String?, tag: String) = SearchResponse(
        success = true,
        query = query,
        filter = filter,
        page = 1u,
        continuation = null,
        topResult = sampleItem("top-$tag", "Top $tag", "artist"),
        results = listOf(sampleItem("id-$tag", "Hasil $tag")),
    )

    private inner class FakeSearchRepository(
        var searchError: Throwable? = null,
        var emptyResult: Boolean = false,
        /** Nilai `success` pada respons yang dikembalikan (uji bentuk error API). */
        var responseSuccess: Boolean = true,
    ) : MusicRepository by NoopRepository {
        /** Daftar (query, filter) yang diterima, sesuai urutan panggilan. */
        val searchCalls = mutableListOf<Pair<String, String?>>()

        override suspend fun search(query: String, filter: String?): SearchResponse {
            searchCalls.add(query to filter)
            searchError?.let { throw it }
            if (emptyResult) {
                return SearchResponse(responseSuccess, query, filter, 1u, null, null, emptyList())
            }
            return sampleSearch(query, filter).copy(success = responseSuccess)
        }
    }

    /** Fake yang menahan respons sampai [releaseAt]/[failAt] dipanggil — untuk menguji hasil basi. */
    private inner class GatedFakeSearchRepository : MusicRepository by NoopRepository {
        val searchCalls = mutableListOf<Pair<String, String?>>()
        private val gates = mutableListOf<CompletableDeferred<SearchResponse>>()

        override suspend fun search(query: String, filter: String?): SearchResponse {
            searchCalls.add(query to filter)
            val gate = CompletableDeferred<SearchResponse>()
            gates.add(gate)
            return gate.await()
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

        override fun isFallbackActive(): Boolean = false
    }

    private var activeVm: SearchViewModel? = null

    /**
     * Pengganti [runTest] (pola PlayerViewModelTest): batalkan
     * viewModelScope VM di `finally`, sebelum cleanup runTest — loop
     * collectLatest SearchViewModel tidak boleh tertinggal di scheduler.
     */
    private fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            activeVm?.viewModelScope?.cancel()
            activeVm = null
        }
    }

    private fun TestScope.newSearchViewModel(
        fake: MusicRepository,
        debounceMillis: Long = 300,
    ): SearchViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        return SearchViewModel(fake, debounceMillis).also { activeVm = it }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // --- Debounce ---

    @Test
    fun `mengetik lalu menghapus dalam jendela debounce tidak memanggil repository`() = runVmTest {
        val fake = FakeSearchRepository()
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung")
        advanceTimeBy(100)
        viewModel.onQueryChange("")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertTrue(fake.searchCalls.isEmpty())
    }

    @Test
    fun `debounce tepat 300 ms belum memanggil di 299 ms sudah memanggil di 300 ms`() = runVmTest {
        val fake = FakeSearchRepository()
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(299)
        runCurrent()
        assertTrue(fake.searchCalls.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("payung teduh" to null), fake.searchCalls)
    }

    @Test
    fun `query dengan spasi di ujung di-trim sebelum dipanggil`() = runVmTest {
        val fake = FakeSearchRepository()
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("  payung teduh  ")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(listOf("payung teduh" to null), fake.searchCalls)
        assertTrue(viewModel.uiState.value is SearchUiState.Success)
    }

    // --- Search gagal ---

    @Test
    fun `IOException jaringan menjadi Error berbahasa Indonesia`() = runVmTest {
        val fake = FakeSearchRepository(searchError = IOException("Unable to resolve host"))
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Error)
        assertTrue((state as SearchUiState.Error).message.contains("Pencarian gagal"))
        assertEquals(1, fake.searchCalls.size)
    }

    @Test
    fun `CancellationException dari repository bukan Error tetap Loading`() = runVmTest {
        // Pembatalan coroutine bukan kegagalan jaringan: jangan diubah
        // jadi Error (pola yang sama dengan HomeViewModelTest).
        val fake = FakeSearchRepository(searchError = CancellationException("dibatalkan"))
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(SearchUiState.Loading, viewModel.uiState.value)
    }

    // --- Search kosong & pemulihan ---

    @Test
    fun `Empty lalu query baru berhasil menjadi Success`() = runVmTest {
        val fake = FakeSearchRepository(emptyResult = true)
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("zzz-tidak-ada")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Empty, viewModel.uiState.value)

        fake.emptyResult = false
        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals("Parade Hujan", (state as SearchUiState.Success).topResult?.title)
        assertEquals(2, fake.searchCalls.size)
    }

    @Test
    fun `menghapus query setelah Empty kembali ke Idle tanpa panggilan baru`() = runVmTest {
        val fake = FakeSearchRepository(emptyResult = true)
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("zzz-tidak-ada")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Empty, viewModel.uiState.value)
        assertEquals(1, fake.searchCalls.size)

        viewModel.onQueryChange("")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value)
        assertEquals(1, fake.searchCalls.size)
    }

    @Test
    fun `retry setelah Empty memanggil lagi dan berhasil`() = runVmTest {
        val fake = FakeSearchRepository(emptyResult = true)
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("zzz-tidak-ada")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Empty, viewModel.uiState.value)

        fake.emptyResult = false
        viewModel.retry()
        runCurrent()

        assertTrue(viewModel.uiState.value is SearchUiState.Success)
        assertEquals(2, fake.searchCalls.size)
    }

    @Test
    fun `Error lalu query baru berhasil menjadi Success tanpa retry`() = runVmTest {
        val fake = FakeSearchRepository(searchError = IOException("timeout"))
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(viewModel.uiState.value is SearchUiState.Error)

        fake.searchError = null
        viewModel.onQueryChange("payung teduh baru")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals(
            listOf("payung teduh" to null, "payung teduh baru" to null),
            fake.searchCalls,
        )
    }

    // --- Hasil basi / stale-result ---

    @Test
    fun `kegagalan pencarian basi tidak menimpa Success pencarian baru`() = runVmTest {
        val fake = GatedFakeSearchRepository()
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        // Query baru membatalkan pencarian A (single-flight).
        viewModel.onQueryChange("payung")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(2, fake.searchCalls.size)

        // B selesai dulu -> Success.
        fake.releaseAt(1, taggedResponse("payung", null, "B"))
        advanceTimeBy(1)
        runCurrent()
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals("Hasil B", (state as SearchUiState.Success).results[0].title)

        // A gagal belakangan: tidak boleh mengubah Success B jadi Error.
        fake.failAt(0, IOException("timeout"))
        advanceTimeBy(1)
        runCurrent()
        val stateAfter = viewModel.uiState.value
        assertTrue(stateAfter is SearchUiState.Success)
        assertEquals("Hasil B", (stateAfter as SearchUiState.Success).results[0].title)
    }

    @Test
    fun `ganti filter saat pencarian berjalan membuang hasil filter lama`() = runVmTest {
        val fake = GatedFakeSearchRepository()
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        viewModel.onFilterSelected(SearchFilter.SONGS)
        runCurrent()
        assertEquals(
            listOf("payung teduh" to null, "payung teduh" to "songs"),
            fake.searchCalls,
        )
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        // Hasil filter lama (ALL) dilepas belakangan: tidak boleh tampil.
        fake.releaseAt(0, taggedResponse("payung teduh", null, "ALL"))
        advanceTimeBy(1)
        runCurrent()
        assertEquals(SearchUiState.Loading, viewModel.uiState.value)

        // Hasil filter baru tampil.
        fake.releaseAt(1, taggedResponse("payung teduh", "songs", "SONGS"))
        advanceTimeBy(1)
        runCurrent()
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals("Hasil SONGS", (state as SearchUiState.Success).results[0].title)
    }

    // --- Bentuk respons success=false ---
    //
    // CATATAN DIVERGENSI (temuan G4, BUKAN diubah di wave ini):
    // SearchViewModel.search() tidak memeriksa `response.success`
    // (berbeda dengan HomeViewModel yang memetakan success=false ke
    // Error). Akibatnya bentuk error API (docs/API-CONTRACT.md §2)
    // tampil sebagai Empty/Success tanpa tombol "Coba lagi". Dua tes di
    // bawah mengunci perilaku SAAT INI supaya divergensi ini tidak
    // berubah diam-diam; bila diputuskan menyamakan dengan Home,
    // perbaiki produksinya dan ubah kedua tes ini jadi Error.

    @Test
    fun `success=false dengan hasil kosong menjadi Empty perilaku saat ini`() = runVmTest {
        val fake = FakeSearchRepository(emptyResult = true, responseSuccess = false)
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("zzz-tidak-ada")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(SearchUiState.Empty, viewModel.uiState.value)
    }

    @Test
    fun `success=false dengan hasil terisi menjadi Success perilaku saat ini`() = runVmTest {
        val fake = FakeSearchRepository(responseSuccess = false)
        val viewModel = newSearchViewModel(fake, debounceMillis = 300)

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals(2, (state as SearchUiState.Success).results.size)
    }
}
