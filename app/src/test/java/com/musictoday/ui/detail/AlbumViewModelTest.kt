package com.musictoday.ui.detail

import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.SectionUi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream
import uniffi.musictoday_core.Thumbnail

/**
 * Tes AlbumViewModel (Task 5B, TDD).
 * FakeMusicRepository didefinisikan di file ini saja (pribadi) — hanya
 * album() yang berperilaku, sisanya melempar karena ViewModel ini tidak
 * pernah memanggilnya.
 */
class AlbumViewModelTest {

    private class FakeMusicRepository(
        var albumDetail: AlbumDetail = sampleAlbum(),
        var albumError: Throwable? = null,
    ) : MusicRepository {
        val albumCalls = mutableListOf<String>()

        override suspend fun album(id: String): AlbumDetail {
            albumCalls.add(id)
            albumError?.let { throw it }
            return albumDetail
        }

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun audio(id: String): SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun artist(id: String): ArtistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun playlist(id: String): PlaylistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun moods(): List<MoodItem> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun mood(id: String): List<SectionUi> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    /** Fake yang menahan respons sampai [releaseAt] dipanggil — untuk menguji state Loading dan pembatalan load basi. */
    private class GatedFakeAlbumRepository : MusicRepository {
        val albumCalls = mutableListOf<String>()
        private val gates = mutableListOf<CompletableDeferred<AlbumDetail>>()

        override suspend fun album(id: String): AlbumDetail {
            albumCalls.add(id)
            val gate = CompletableDeferred<AlbumDetail>()
            gates.add(gate)
            return gate.await()
        }

        fun releaseAt(index: Int, detail: AlbumDetail) {
            gates[index].complete(detail)
        }

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun audio(id: String): SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun artist(id: String): ArtistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun playlist(id: String): PlaylistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun moods(): List<MoodItem> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun mood(id: String): List<SectionUi> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    companion object {
        fun trackItem(id: String, title: String, index: UInt? = null) = MusicItem(
            itemType = "song",
            id = id,
            title = title,
            subtitle = "Denny Caknan",
            artists = listOf(ArtistRef(name = "Denny Caknan", id = "UCrXRY_7SVVmc6TykwhRGUNQ")),
            album = null,
            duration = null,
            durationSeconds = 313uL,
            plays = "179M plays",
            year = null,
            index = index,
            thumbnails = listOf(
                Thumbnail(url = "https://example.com/w60", width = 60u, height = 60u),
            ),
            url = null,
            explicit = false,
        )

        fun sampleAlbum() = AlbumDetail(
            id = "MPREb_Td7gsVHlRUa",
            title = "Negoro Angin",
            artists = listOf("Denny Caknan"),
            year = 2026,
            trackCount = 1,
            duration = "5 minutes, 13 seconds",
            description = "",
            thumbnails = listOf(
                Thumbnail(url = "https://example.com/w120", width = 120u, height = 120u),
            ),
            tracks = listOf(trackItem("WZYUSaHlGlk", "Negoro Angin", 0u)),
        )
    }

    @Test
    fun load_awal_stateLoading() = runTest {
        val vm = AlbumViewModel(
            FakeMusicRepository(),
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )

        assertTrue(vm.uiState.value is AlbumUiState.Loading)
    }

    @Test
    fun load_sukses_mengeksposInfoAlbumDanDaftarTrack() = runTest {
        val vm = AlbumViewModel(
            FakeMusicRepository(),
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Success)
        val album = (state as AlbumUiState.Success).album
        assertEquals("Negoro Angin", album.title)
        assertEquals(listOf("Denny Caknan"), album.artists)
        assertEquals(2026, album.year)
        assertEquals(1, album.trackCount)
        assertEquals(1, album.tracks.size)
        assertEquals("Negoro Angin", album.tracks[0].title)
        assertEquals(0u, album.tracks[0].index)
    }

    @Test
    fun load_memanggilRepositoryDenganIdYangBenar() = runTest {
        val fake = FakeMusicRepository()
        val vm = AlbumViewModel(
            fake,
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        assertEquals(listOf("MPREb_Td7gsVHlRUa"), fake.albumCalls)
    }

    @Test
    fun load_gagal_mengeksposErrorBukanCrash() = runTest {
        val vm = AlbumViewModel(
            FakeMusicRepository(albumError = RuntimeException("album tidak ditemukan")),
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Error)
        assertTrue((state as AlbumUiState.Error).message.contains("album tidak ditemukan"))
    }

    @Test
    fun retry_memuatUlangSetelahGagal() = runTest {
        val fake = FakeMusicRepository(albumError = RuntimeException("jaringan gagal"))
        val vm = AlbumViewModel(fake, "MPREb_Td7gsVHlRUa", StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is AlbumUiState.Error)

        fake.albumError = null
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Success)
        assertEquals("Negoro Angin", (state as AlbumUiState.Success).album.title)
        assertEquals(2, fake.albumCalls.size)
    }

    @Test
    fun load_albumTanpaTrack_stateEmpty() = runTest {
        val kosong = sampleAlbum().copy(tracks = emptyList(), trackCount = 0)
        val vm = AlbumViewModel(
            FakeMusicRepository(albumDetail = kosong),
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        // Pola Home: konten kosong → state Empty (bukan Success kosong),
        // supaya layar menampilkan pesan, bukan "Daftar lagu" tanpa lagu.
        assertTrue(vm.uiState.value is AlbumUiState.Empty)
    }

    @Test
    fun retry_dariEmpty_memuatUlangSetelahAdaIsi() = runTest {
        val fake = FakeMusicRepository(
            albumDetail = sampleAlbum().copy(tracks = emptyList(), trackCount = 0),
        )
        val vm = AlbumViewModel(fake, "MPREb_Td7gsVHlRUa", StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is AlbumUiState.Empty)

        fake.albumDetail = sampleAlbum()
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Success)
        assertEquals(1, (state as AlbumUiState.Success).album.tracks.size)
        assertEquals(2, fake.albumCalls.size)
    }

    @Test
    fun load_gagal_pesanErrorBerisiDetailBukanKosong() = runTest {
        val vm = AlbumViewModel(
            FakeMusicRepository(albumError = RuntimeException("album tidak ditemukan")),
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Error)
        val message = (state as AlbumUiState.Error).message
        assertTrue(message.isNotBlank())
        assertTrue(message.contains("album tidak ditemukan"))
    }

    @Test
    fun load_menampilkanLoading_selamaRepositoryBelumMenjawab() = runTest {
        // Tes lama load_awal_stateLoading hanya memeriksa nilai awal
        // (belum dimajukan) — tes ini membuktikan Loading benar-benar
        // tampil selama pemuatan berlangsung.
        val fake = GatedFakeAlbumRepository()
        val vm = AlbumViewModel(
            fake,
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        runCurrent()

        assertTrue(vm.uiState.value is AlbumUiState.Loading)
        assertEquals(1, fake.albumCalls.size)

        fake.releaseAt(0, sampleAlbum())
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Success)
        assertEquals("Negoro Angin", (state as AlbumUiState.Success).album.title)
    }

    @Test
    fun load_keduaMembatalkanLoadPertama_hasilBasiTidakMenimpa() = runTest {
        // BUG (audit tes 2026-12-22): load() dulu meluncurkan coroutine
        // baru tanpa membatalkan pemuatan sebelumnya, jadi respons lama
        // yang selesai belakangan bisa menimpa hasil terbaru. Tes ini
        // gagal sebelum perbaikan single-flight di load().
        val fake = GatedFakeAlbumRepository()
        val vm = AlbumViewModel(
            fake,
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        runCurrent()
        assertTrue(vm.uiState.value is AlbumUiState.Loading)
        assertEquals(1, fake.albumCalls.size)

        vm.load()
        runCurrent()
        assertEquals(2, fake.albumCalls.size)
        assertTrue(vm.uiState.value is AlbumUiState.Loading)

        // Respons load pertama (basi) dilepas belakangan: tidak boleh menimpa.
        fake.releaseAt(0, sampleAlbum().copy(title = "Album Lama"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is AlbumUiState.Loading)

        fake.releaseAt(1, sampleAlbum())
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Success)
        assertEquals("Negoro Angin", (state as AlbumUiState.Success).album.title)
    }

    // ------------------------------------------------------------------
    // B6: kegagalan jembatan native (LinkageError) → Error, bukan crash.
    // repository.album() memanggil bridge UniFFI; bila .so/simbol
    // native atau kelas binding hilang, yang dilempar adalah Error
    // (UnsatisfiedLinkError / NoClassDefFoundError), bukan Exception —
    // catch (e: Exception) di load() tidak menangkapnya dan aplikasi
    // crash. Tes ini gagal sebelum perbaikan B6 (Error lolos dari
    // coroutine load dan runTest gagal).
    // ------------------------------------------------------------------

    @Test
    fun load_gagalUnsatisfiedLinkError_mengeksposErrorBukanCrash() = runTest {
        val vm = AlbumViewModel(
            FakeMusicRepository(
                albumError = UnsatisfiedLinkError(
                    "dlopen failed: library \"libmusictoday_core.so\" not found",
                ),
            ),
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Error)
        assertTrue((state as AlbumUiState.Error).message.contains("libmusictoday_core"))
    }

    @Test
    fun load_gagalNoClassDefFoundError_mengeksposErrorBukanCrash() = runTest {
        val vm = AlbumViewModel(
            FakeMusicRepository(
                albumError = NoClassDefFoundError("uniffi/musictoday_core/MusicToday"),
            ),
            "MPREb_Td7gsVHlRUa",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value is AlbumUiState.Error)
    }

    @Test
    fun retry_setelahLinkageError_memuatUlangSukses() = runTest {
        val fake = FakeMusicRepository(albumError = UnsatisfiedLinkError("native hilang"))
        val vm = AlbumViewModel(fake, "MPREb_Td7gsVHlRUa", StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is AlbumUiState.Error)

        fake.albumError = null
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is AlbumUiState.Success)
        assertEquals("Negoro Angin", (state as AlbumUiState.Success).album.title)
        assertEquals(2, fake.albumCalls.size)
    }
}
