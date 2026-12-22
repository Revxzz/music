package com.musictoday.ui.detail

import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.ArtistSection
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
 * Tes ArtistViewModel (Task 5B, TDD).
 * FakeMusicRepository didefinisikan di file ini saja (pribadi, tidak dipakai
 * bersama) — hanya artist() yang berperilaku, sisanya melempar karena
 * ViewModel ini tidak pernah memanggilnya.
 */
class ArtistViewModelTest {

    private class FakeMusicRepository(
        var artistDetail: ArtistDetail = sampleArtist(),
        var artistError: Throwable? = null,
    ) : MusicRepository {
        val artistCalls = mutableListOf<String>()

        override suspend fun artist(id: String): ArtistDetail {
            artistCalls.add(id)
            artistError?.let { throw it }
            return artistDetail
        }

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun audio(id: String): SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun album(id: String): AlbumDetail =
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
    private class GatedFakeArtistRepository : MusicRepository {
        val artistCalls = mutableListOf<String>()
        private val gates = mutableListOf<CompletableDeferred<ArtistDetail>>()

        override suspend fun artist(id: String): ArtistDetail {
            artistCalls.add(id)
            val gate = CompletableDeferred<ArtistDetail>()
            gates.add(gate)
            return gate.await()
        }

        fun releaseAt(index: Int, detail: ArtistDetail) {
            gates[index].complete(detail)
        }

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun audio(id: String): SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun album(id: String): AlbumDetail =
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
        fun songItem(id: String, title: String, index: UInt? = null) = MusicItem(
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
                Thumbnail(url = "https://example.com/w120", width = 120u, height = 120u),
            ),
            url = null,
            explicit = false,
        )

        fun albumItem(id: String, title: String) = MusicItem(
            itemType = "album",
            id = id,
            title = title,
            subtitle = "2026",
            artists = emptyList(),
            album = null,
            duration = null,
            durationSeconds = null,
            plays = null,
            year = 2026u,
            index = null,
            thumbnails = listOf(
                Thumbnail(url = "https://example.com/w120", width = 120u, height = 120u),
            ),
            url = null,
            explicit = false,
        )

        fun sampleArtist() = ArtistDetail(
            id = "UCrXRY_7SVVmc6TykwhRGUNQ",
            name = "Denny Caknan",
            description = "Penyanyi pop Jawa.",
            subscribers = "7.16M",
            thumbnails = emptyList(),
            sections = listOf(
                ArtistSection("Lagu", listOf(songItem("BLQPNaBklGA", "Negoro Angin", 0u))),
                ArtistSection("Album", listOf(albumItem("MPREb_Td7gsVHlRUa", "Negoro Angin"))),
            ),
        )
    }

    @Test
    fun load_awal_stateLoading() = runTest {
        val vm = ArtistViewModel(
            FakeMusicRepository(),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )

        // Belum dimajukan: masih Loading.
        assertTrue(vm.uiState.value is ArtistUiState.Loading)
    }

    @Test
    fun load_sukses_mengeksposDetailArtis() = runTest {
        val vm = ArtistViewModel(
            FakeMusicRepository(),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Success)
        val artist = (state as ArtistUiState.Success).artist
        assertEquals("Denny Caknan", artist.name)
        assertEquals("7.16M", artist.subscribers)
        assertEquals(2, artist.sections.size)
        assertEquals("Lagu", artist.sections[0].title)
        assertEquals("Negoro Angin", artist.sections[0].items[0].title)
    }

    @Test
    fun load_memanggilRepositoryDenganIdYangBenar() = runTest {
        val fake = FakeMusicRepository()
        val vm = ArtistViewModel(
            fake,
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        assertEquals(listOf("UCrXRY_7SVVmc6TykwhRGUNQ"), fake.artistCalls)
    }

    @Test
    fun load_gagal_mengeksposErrorBukanCrash() = runTest {
        val vm = ArtistViewModel(
            FakeMusicRepository(artistError = RuntimeException("jaringan gagal")),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Error)
        assertTrue((state as ArtistUiState.Error).message.contains("jaringan gagal"))
    }

    @Test
    fun retry_memuatUlangSetelahGagal() = runTest {
        val fake = FakeMusicRepository(artistError = RuntimeException("jaringan gagal"))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val vm = ArtistViewModel(fake, "UCrXRY_7SVVmc6TykwhRGUNQ", dispatcher)
        advanceUntilIdle()
        assertTrue(vm.uiState.value is ArtistUiState.Error)

        fake.artistError = null
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Success)
        assertEquals("Denny Caknan", (state as ArtistUiState.Success).artist.name)
        assertEquals(2, fake.artistCalls.size)
    }

    @Test
    fun load_artisTanpaSection_stateEmpty() = runTest {
        val kosong = sampleArtist().copy(sections = emptyList(), description = null)
        val vm = ArtistViewModel(
            FakeMusicRepository(artistDetail = kosong),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        // Pola Home: konten kosong → state Empty (bukan Success kosong),
        // supaya layar menampilkan pesan, bukan header tanpa isi.
        assertTrue(vm.uiState.value is ArtistUiState.Empty)
    }

    @Test
    fun load_artisSectionSemuaKosong_stateEmpty() = runTest {
        val kosong = sampleArtist().copy(
            sections = listOf(
                ArtistSection("Lagu", emptyList()),
                ArtistSection("Album", emptyList()),
            ),
        )
        val vm = ArtistViewModel(
            FakeMusicRepository(artistDetail = kosong),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value is ArtistUiState.Empty)
    }

    @Test
    fun load_sectionKosongDifilter_sectionBerisiTetapSukses() = runTest {
        val campuran = sampleArtist().copy(
            sections = listOf(
                ArtistSection("Lagu", emptyList()),
                ArtistSection("Album", listOf(albumItem("MPREb_Td7gsVHlRUa", "Negoro Angin"))),
            ),
        )
        val vm = ArtistViewModel(
            FakeMusicRepository(artistDetail = campuran),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        // Seperti Home: section tanpa item tidak ditampilkan.
        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Success)
        val sections = (state as ArtistUiState.Success).artist.sections
        assertEquals(1, sections.size)
        assertEquals("Album", sections[0].title)
    }

    @Test
    fun retry_dariEmpty_memuatUlangSetelahAdaIsi() = runTest {
        val fake = FakeMusicRepository(
            artistDetail = sampleArtist().copy(sections = emptyList()),
        )
        val vm = ArtistViewModel(
            fake,
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value is ArtistUiState.Empty)

        fake.artistDetail = sampleArtist()
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Success)
        assertEquals(2, (state as ArtistUiState.Success).artist.sections.size)
        assertEquals(2, fake.artistCalls.size)
    }

    // ------------------------------------------------------------------
    // Fix Pass 3 (F3, sisa): artistSongQueue — antrean tap lagu artis.
    // BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini,
    // jadi tes di bawah belum pernah dieksekusi (lihat laporan Fix Pass 3).
    // ------------------------------------------------------------------

    @Test
    fun artistSongQueue_menggabungkanLaguSemuaSection_albumDisaring() {
        val artist = sampleArtist().copy(
            sections = listOf(
                ArtistSection("Lagu", listOf(songItem("s1", "Lagu Satu"), songItem("s2", "Lagu Dua"))),
                ArtistSection("Album", listOf(albumItem("a1", "Album Satu"))),
                ArtistSection("Single", listOf(songItem("s3", "Lagu Tiga"))),
            ),
        )

        val queue = artistSongQueue(artist)

        // Semua lagu dari semua section, urutan tampil; album tersaring.
        assertEquals(listOf("s1", "s2", "s3"), queue.map { it.id })
    }

    @Test
    fun artistSongQueue_posisiLaguYangDitapUntukAntrean() {
        val artist = sampleArtist().copy(
            sections = listOf(
                ArtistSection("Lagu", listOf(songItem("s1", "Lagu Satu"), songItem("s2", "Lagu Dua"))),
                ArtistSection("Single", listOf(songItem("s3", "Lagu Tiga"))),
            ),
        )

        val queue = artistSongQueue(artist)

        // Seperti onSongFromList di NavGraph: posisi lagu yang ditap
        // dicari di antrean — tap "Lagu Dua" harus mulai dari indeks 1.
        assertEquals(1, queue.indexOfFirst { it.id == "s2" })
        assertEquals("Lagu Dua", queue[1].title)
    }

    @Test
    fun artistSongQueue_tanpaLagu_kosong() {
        val artist = sampleArtist().copy(
            sections = listOf(
                ArtistSection("Album", listOf(albumItem("a1", "Album Satu"))),
            ),
        )

        assertTrue(artistSongQueue(artist).isEmpty())
    }

    @Test
    fun artistSongQueue_artisTanpaSection_kosong() {
        val artist = sampleArtist().copy(sections = emptyList())

        assertTrue(artistSongQueue(artist).isEmpty())
    }

    @Test
    fun artistSongQueue_tipeTidakDikenalMasukAntrean_playlistDanArtisTersaring() {
        val artist = sampleArtist().copy(
            sections = listOf(
                ArtistSection(
                    "Campuran",
                    listOf(
                        songItem("s1", "Lagu Satu"),
                        songItem("v1", "Video Satu").copy(itemType = "video"),
                        songItem("p1", "Playlist Satu").copy(itemType = "playlist"),
                        songItem("a1", "Artis Satu").copy(itemType = "artist"),
                        albumItem("al1", "Album Satu"),
                    ),
                ),
            ),
        )

        val queue = artistSongQueue(artist)

        // Sesuai isSongItem: lagu + tipe tak dikenal masuk antrean;
        // album/playlist/artis tidak.
        assertEquals(listOf("s1", "v1"), queue.map { it.id })
    }

    @Test
    fun load_gagal_pesanErrorBerisiDetailBukanKosong() = runTest {
        val vm = ArtistViewModel(
            FakeMusicRepository(artistError = RuntimeException("jaringan gagal")),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Error)
        val message = (state as ArtistUiState.Error).message
        assertTrue(message.isNotBlank())
        assertTrue(message.contains("jaringan gagal"))
    }

    @Test
    fun load_menampilkanLoading_selamaRepositoryBelumMenjawab() = runTest {
        // Tes lama load_awal_stateLoading hanya memeriksa nilai awal
        // (belum dimajukan) — tes ini membuktikan Loading benar-benar
        // tampil selama pemuatan berlangsung.
        val fake = GatedFakeArtistRepository()
        val vm = ArtistViewModel(
            fake,
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        runCurrent()

        assertTrue(vm.uiState.value is ArtistUiState.Loading)
        assertEquals(1, fake.artistCalls.size)

        fake.releaseAt(0, sampleArtist())
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Success)
        assertEquals("Denny Caknan", (state as ArtistUiState.Success).artist.name)
    }

    @Test
    fun load_keduaMembatalkanLoadPertama_hasilBasiTidakMenimpa() = runTest {
        // BUG (audit tes 2026-12-22): load() dulu meluncurkan coroutine
        // baru tanpa membatalkan pemuatan sebelumnya, jadi respons lama
        // yang selesai belakangan bisa menimpa hasil terbaru. Tes ini
        // gagal sebelum perbaikan single-flight di load().
        val fake = GatedFakeArtistRepository()
        val vm = ArtistViewModel(
            fake,
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        runCurrent()
        assertTrue(vm.uiState.value is ArtistUiState.Loading)
        assertEquals(1, fake.artistCalls.size)

        vm.load()
        runCurrent()
        assertEquals(2, fake.artistCalls.size)
        assertTrue(vm.uiState.value is ArtistUiState.Loading)

        // Respons load pertama (basi) dilepas belakangan: tidak boleh menimpa.
        fake.releaseAt(0, sampleArtist().copy(name = "Artis Lama"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is ArtistUiState.Loading)

        fake.releaseAt(1, sampleArtist())
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Success)
        assertEquals("Denny Caknan", (state as ArtistUiState.Success).artist.name)
    }

    // ------------------------------------------------------------------
    // B6: kegagalan jembatan native (LinkageError) → Error, bukan crash.
    // repository.artist() memanggil bridge UniFFI; bila .so/simbol
    // native atau kelas binding hilang, yang dilempar adalah Error
    // (UnsatisfiedLinkError / NoClassDefFoundError), bukan Exception —
    // catch (e: Exception) di load() tidak menangkapnya dan aplikasi
    // crash. Tes ini gagal sebelum perbaikan B6 (Error lolos dari
    // coroutine load dan runTest gagal).
    // ------------------------------------------------------------------

    @Test
    fun load_gagalUnsatisfiedLinkError_mengeksposErrorBukanCrash() = runTest {
        val vm = ArtistViewModel(
            FakeMusicRepository(
                artistError = UnsatisfiedLinkError(
                    "dlopen failed: library \"libmusictoday_core.so\" not found",
                ),
            ),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Error)
        assertTrue((state as ArtistUiState.Error).message.contains("libmusictoday_core"))
    }

    @Test
    fun load_gagalNoClassDefFoundError_mengeksposErrorBukanCrash() = runTest {
        val vm = ArtistViewModel(
            FakeMusicRepository(
                artistError = NoClassDefFoundError("uniffi/musictoday_core/MusicToday"),
            ),
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value is ArtistUiState.Error)
    }

    @Test
    fun retry_setelahLinkageError_memuatUlangSukses() = runTest {
        val fake = FakeMusicRepository(artistError = UnsatisfiedLinkError("native hilang"))
        val vm = ArtistViewModel(
            fake,
            "UCrXRY_7SVVmc6TykwhRGUNQ",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value is ArtistUiState.Error)

        fake.artistError = null
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is ArtistUiState.Success)
        assertEquals("Denny Caknan", (state as ArtistUiState.Success).artist.name)
        assertEquals(2, fake.artistCalls.size)
    }
}
