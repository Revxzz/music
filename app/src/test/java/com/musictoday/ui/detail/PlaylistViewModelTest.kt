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
 * Tes PlaylistViewModel (Task 5B, TDD).
 * FakeMusicRepository didefinisikan di file ini saja (pribadi) — hanya
 * playlist() yang berperilaku, sisanya melempar karena ViewModel ini tidak
 * pernah memanggilnya.
 */
class PlaylistViewModelTest {

    private class FakeMusicRepository(
        var playlistDetail: PlaylistDetail = samplePlaylist(),
        var playlistError: Throwable? = null,
    ) : MusicRepository {
        val playlistCalls = mutableListOf<String>()

        override suspend fun playlist(id: String): PlaylistDetail {
            playlistCalls.add(id)
            playlistError?.let { throw it }
            return playlistDetail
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
        override suspend fun moods(): List<MoodItem> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun mood(id: String): List<SectionUi> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    /** Fake yang menahan respons sampai [releaseAt] dipanggil — untuk menguji state Loading dan pembatalan load basi. */
    private class GatedFakePlaylistRepository : MusicRepository {
        val playlistCalls = mutableListOf<String>()
        private val gates = mutableListOf<CompletableDeferred<PlaylistDetail>>()

        override suspend fun playlist(id: String): PlaylistDetail {
            playlistCalls.add(id)
            val gate = CompletableDeferred<PlaylistDetail>()
            gates.add(gate)
            return gate.await()
        }

        fun releaseAt(index: Int, detail: PlaylistDetail) {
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
        override suspend fun artist(id: String): ArtistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun moods(): List<MoodItem> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun mood(id: String): List<SectionUi> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    companion object {
        fun trackItem(id: String, title: String, artistName: String) = MusicItem(
            itemType = "song",
            id = id,
            title = title,
            subtitle = artistName,
            artists = listOf(ArtistRef(name = artistName, id = null)),
            album = null,
            duration = null,
            durationSeconds = 280uL,
            plays = null,
            year = null,
            index = null,
            thumbnails = listOf(
                Thumbnail(url = "https://example.com/w60", width = 60u, height = 60u),
            ),
            url = null,
            explicit = false,
        )

        fun samplePlaylist() = PlaylistDetail(
            id = "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            title = "Mellow Pop Classics",
            author = "YouTube Music",
            year = 2026,
            trackCount = 49,
            duration = "3 hours, 8 minutes",
            description = "Slow-burning, mellow pop hits from the '80s until today.",
            thumbnails = listOf(
                Thumbnail(url = "https://example.com/w120", width = 120u, height = 120u),
            ),
            tracks = listOf(
                trackItem("lp-EO5I60KA", "Thinking out Loud", "Ed Sheeran"),
                trackItem("zABLecsR5UE", "Someone You Loved", "Lewis Capaldi"),
            ),
        )
    }

    @Test
    fun load_awal_stateLoading() = runTest {
        val vm = PlaylistViewModel(
            FakeMusicRepository(),
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )

        assertTrue(vm.uiState.value is PlaylistUiState.Loading)
    }

    @Test
    fun load_sukses_mengeksposInfoPlaylistDanDaftarTrack() = runTest {
        val vm = PlaylistViewModel(
            FakeMusicRepository(),
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is PlaylistUiState.Success)
        val playlist = (state as PlaylistUiState.Success).playlist
        assertEquals("Mellow Pop Classics", playlist.title)
        assertEquals("YouTube Music", playlist.author)
        assertEquals(2026, playlist.year)
        assertEquals(49, playlist.trackCount)
        assertEquals(2, playlist.tracks.size)
        assertEquals("Thinking out Loud", playlist.tracks[0].title)
        assertEquals("Ed Sheeran", playlist.tracks[0].subtitle)
        assertEquals("Someone You Loved", playlist.tracks[1].title)
    }

    @Test
    fun load_memanggilRepositoryDenganIdYangBenar() = runTest {
        val fake = FakeMusicRepository()
        val vm = PlaylistViewModel(
            fake,
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        assertEquals(
            listOf("RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg"),
            fake.playlistCalls,
        )
    }

    @Test
    fun load_gagal_mengeksposErrorBukanCrash() = runTest {
        val vm = PlaylistViewModel(
            FakeMusicRepository(playlistError = RuntimeException("playlist tidak ditemukan")),
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is PlaylistUiState.Error)
        assertTrue((state as PlaylistUiState.Error).message.contains("playlist tidak ditemukan"))
    }

    @Test
    fun retry_memuatUlangSetelahGagal() = runTest {
        val fake = FakeMusicRepository(playlistError = RuntimeException("jaringan gagal"))
        val vm = PlaylistViewModel(
            fake,
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value is PlaylistUiState.Error)

        fake.playlistError = null
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is PlaylistUiState.Success)
        assertEquals("Mellow Pop Classics", (state as PlaylistUiState.Success).playlist.title)
        assertEquals(2, fake.playlistCalls.size)
    }

    @Test
    fun load_playlistTanpaTrack_stateEmpty() = runTest {
        val kosong = samplePlaylist().copy(tracks = emptyList(), trackCount = 0)
        val vm = PlaylistViewModel(
            FakeMusicRepository(playlistDetail = kosong),
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        // Pola Home: konten kosong → state Empty (bukan Success kosong),
        // supaya layar menampilkan pesan, bukan "Daftar lagu" tanpa lagu.
        assertTrue(vm.uiState.value is PlaylistUiState.Empty)
    }

    @Test
    fun retry_dariEmpty_memuatUlangSetelahAdaIsi() = runTest {
        val fake = FakeMusicRepository(
            playlistDetail = samplePlaylist().copy(tracks = emptyList(), trackCount = 0),
        )
        val vm = PlaylistViewModel(
            fake,
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value is PlaylistUiState.Empty)

        fake.playlistDetail = samplePlaylist()
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is PlaylistUiState.Success)
        assertEquals(2, (state as PlaylistUiState.Success).playlist.tracks.size)
        assertEquals(2, fake.playlistCalls.size)
    }

    @Test
    fun load_gagal_pesanErrorBerisiDetailBukanKosong() = runTest {
        val vm = PlaylistViewModel(
            FakeMusicRepository(playlistError = RuntimeException("playlist tidak ditemukan")),
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is PlaylistUiState.Error)
        val message = (state as PlaylistUiState.Error).message
        assertTrue(message.isNotBlank())
        assertTrue(message.contains("playlist tidak ditemukan"))
    }

    @Test
    fun load_menampilkanLoading_selamaRepositoryBelumMenjawab() = runTest {
        // Tes lama load_awal_stateLoading hanya memeriksa nilai awal
        // (belum dimajukan) — tes ini membuktikan Loading benar-benar
        // tampil selama pemuatan berlangsung.
        val fake = GatedFakePlaylistRepository()
        val vm = PlaylistViewModel(
            fake,
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        runCurrent()

        assertTrue(vm.uiState.value is PlaylistUiState.Loading)
        assertEquals(1, fake.playlistCalls.size)

        fake.releaseAt(0, samplePlaylist())
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is PlaylistUiState.Success)
        assertEquals("Mellow Pop Classics", (state as PlaylistUiState.Success).playlist.title)
    }

    @Test
    fun load_keduaMembatalkanLoadPertama_hasilBasiTidakMenimpa() = runTest {
        // BUG (audit tes 2026-12-22): load() dulu meluncurkan coroutine
        // baru tanpa membatalkan pemuatan sebelumnya, jadi respons lama
        // yang selesai belakangan bisa menimpa hasil terbaru. Tes ini
        // gagal sebelum perbaikan single-flight di load().
        val fake = GatedFakePlaylistRepository()
        val vm = PlaylistViewModel(
            fake,
            "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg",
            StandardTestDispatcher(testScheduler),
        )
        runCurrent()
        assertTrue(vm.uiState.value is PlaylistUiState.Loading)
        assertEquals(1, fake.playlistCalls.size)

        vm.load()
        runCurrent()
        assertEquals(2, fake.playlistCalls.size)
        assertTrue(vm.uiState.value is PlaylistUiState.Loading)

        // Respons load pertama (basi) dilepas belakangan: tidak boleh menimpa.
        fake.releaseAt(0, samplePlaylist().copy(title = "Playlist Lama"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is PlaylistUiState.Loading)

        fake.releaseAt(1, samplePlaylist())
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state is PlaylistUiState.Success)
        assertEquals("Mellow Pop Classics", (state as PlaylistUiState.Success).playlist.title)
    }
}
