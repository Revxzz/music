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
 * Tes pembatalan pencarian mid-flight (BUG FIXER C, agen #18).
 *
 * Bug: `SearchViewModel` memakai `collect` (bukan `collectLatest`) sehingga
 * pencarian yang sedang berjalan TIDAK dibatalkan saat query baru diketik —
 * hasil basi bisa menimpa hasil terbaru.
 *
 * Fake di sini memakai `delay()` agar pembatalan bisa disimulasikan secara
 * deterministik di `runTest`: pencarian A butuh 1000 ms, query B diketik
 * sebelum A selesai.
 *
 * CATATAN: tes ini BELUM dieksekusi — Gradle di VM ini butuh approval
 * user yang belum ada (blocker, lihat LEDGER.md), jadi `./gradlew test`
 * belum bisa dijalankan. Status: BELUM TERVERIFIKASI.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchCancelTest {

    private fun sampleItem(id: String, title: String) = MusicItem(
        itemType = "song",
        id = id,
        title = title,
        subtitle = "Song • Payung Teduh",
        artists = listOf(ArtistRef("Payung Teduh", "UCHFN6KKjg7pNeNkGEoH_WNQ")),
        album = null,
        duration = null,
        durationSeconds = null,
        plays = null,
        year = null,
        index = null,
        thumbnails = listOf(
            Thumbnail("https://example.com/thumb-w60", 60u, 60u),
        ),
        url = null,
        explicit = false,
    )

    /**
     * Fake repository dengan pencarian lambat ([delayMillis]).
     * [nonCancellableQueries] mensimulasikan panggilan repository yang
     * mengabaikan pembatalan (mis. panggilan blocking): `delay` dibungkus
     * `NonCancellable` sehingga `search()` tetap selesai meski coroutine
     * sudah dibatalkan — hasil basi semacam ini wajib dibuang oleh guard
     * `ensureActive()` di `SearchViewModel.search()`.
     */
    // `inner class` (bukan nested biasa): fake memanggil `sampleItem()`
    // milik outer class — nested class tanpa `inner` tidak bisa mengakses
    // member outer dan tidak bisa dikompilasi Kotlin.
    private inner class DelayedFakeRepository(
        private val delayMillis: Long = 1_000,
        private val nonCancellableQueries: Set<String> = emptySet(),
    ) : MusicRepository by NoopRepository {
        /** Query yang search-nya mulai dijalankan, sesuai urutan. */
        val startedQueries = mutableListOf<String>()

        /** Query yang search-nya selesai (return response), sesuai urutan. */
        val finishedQueries = mutableListOf<String>()

        override suspend fun search(query: String, filter: String?): SearchResponse {
            startedQueries.add(query)
            if (query in nonCancellableQueries) {
                withContext(NonCancellable) { delay(delayMillis) }
            } else {
                delay(delayMillis)
            }
            finishedQueries.add(query)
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

    /** Judul hasil untuk query A — dipakai untuk mendeteksi hasil basi. */
    private fun staleTitle(queryA: String) = "Hasil untuk $queryA"

    @Test
    fun `query baru membatalkan pencarian lama, hanya hasil B yang tampil`() = runTest {
        setMain(this)
        val fake = DelayedFakeRepository(delayMillis = 1_000)
        val viewModel = SearchViewModel(fake, debounceMillis = 300)
        val seenStates = mutableListOf<SearchUiState>()
        val collectJob = launch { viewModel.uiState.collect { seenStates.add(it) } }
        runCurrent()

        // Ketik A, tunggu debounce: pencarian A mulai berjalan.
        viewModel.onQueryChange("payung")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("payung"), fake.startedQueries)

        // Ketik B sebelum A selesai (A butuh 1000 ms): A harus dibatalkan.
        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("payung", "payung teduh"), fake.startedQueries)

        // Beri waktu B selesai (1000 ms sejak B mulai).
        advanceTimeBy(1_000)
        runCurrent()

        // A tidak pernah selesai — hanya B yang menghasilkan state Success.
        assertEquals(listOf("payung teduh"), fake.finishedQueries)
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals(
            "Hasil untuk payung teduh",
            (state as SearchUiState.Success).results[0].title,
        )
        // Hasil A tidak pernah tampil, bahkan sesaat.
        assertTrue(
            "hasil basi A sempat tampil: $seenStates",
            seenStates.none {
                it is SearchUiState.Success &&
                    it.results.any { item -> item.title == staleTitle("payung") }
            },
        )
        collectJob.cancel()
    }

    @Test
    fun `state Loading muncul saat pencarian baru dimulai`() = runTest {
        setMain(this)
        val fake = DelayedFakeRepository(delayMillis = 1_000)
        val viewModel = SearchViewModel(fake, debounceMillis = 300)

        // Pencarian A dimulai -> Loading.
        viewModel.onQueryChange("payung")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(
            "diharapkan Loading saat A dimulai, didapat: ${viewModel.uiState.value}",
            viewModel.uiState.value is SearchUiState.Loading,
        )

        // Query B diketik selagi A berjalan -> pencarian baru dimulai, Loading lagi.
        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(
            "diharapkan Loading saat B dimulai, didapat: ${viewModel.uiState.value}",
            viewModel.uiState.value is SearchUiState.Loading,
        )

        // B selesai -> Success (bukan Error akibat pembatalan A).
        advanceTimeBy(1_000)
        runCurrent()
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals(
            "Hasil untuk payung teduh",
            (state as SearchUiState.Success).results[0].title,
        )
    }

    @Test
    fun `hasil basi dari panggilan yang mengabaikan pembatalan tidak menimpa hasil baru`() = runTest {
        setMain(this)
        // A mengabaikan pembatalan (simulasi panggilan blocking): search A
        // tetap selesai meski sudah dibatalkan — guard ensureActive() di
        // ViewModel wajib membuang hasilnya.
        val fake = DelayedFakeRepository(
            delayMillis = 1_000,
            nonCancellableQueries = setOf("payung"),
        )
        val viewModel = SearchViewModel(fake, debounceMillis = 300)
        val seenStates = mutableListOf<SearchUiState>()
        val collectJob = launch { viewModel.uiState.collect { seenStates.add(it) } }
        runCurrent()

        viewModel.onQueryChange("payung")
        advanceTimeBy(300)
        runCurrent()

        viewModel.onQueryChange("payung teduh")
        advanceTimeBy(300)
        runCurrent()

        // Majukan sampai A (t=1300) dan B (t=1600) sama-sama selesai.
        advanceTimeBy(1_000)
        runCurrent()

        // A memang selesai di level repository, tapi hasilnya dibuang.
        assertTrue(fake.finishedQueries.contains("payung"))
        assertTrue(fake.finishedQueries.contains("payung teduh"))
        val state = viewModel.uiState.value
        assertTrue(state is SearchUiState.Success)
        assertEquals(
            "Hasil untuk payung teduh",
            (state as SearchUiState.Success).results[0].title,
        )
        assertTrue(
            "hasil basi A sempat tampil: $seenStates",
            seenStates.none {
                it is SearchUiState.Success &&
                    it.results.any { item -> item.title == staleTitle("payung") }
            },
        )
        collectJob.cancel()
    }
}
