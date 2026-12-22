package com.musictoday.ui.player

import androidx.lifecycle.viewModelScope
import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.SectionUi
import com.musictoday.player.AudioSource
import com.musictoday.player.Player
import com.musictoday.player.PlayerRepository
import com.musictoday.player.SleepTimerHandle
import com.musictoday.player.SleepTimerScheduler
import com.musictoday.player.StreamInfo
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream

/**
 * Tes hardening PlayerViewModel (G5, 2026-12-22): perluasan coverage
 * modul Player untuk kasus yang BELUM tercakup di
 * [PlayerViewModelTest] / [PlayerViewModelC1BugSweepTest] — JANGAN edit
 * file tes yang sudah ada; file ini hanya menambah.
 *
 * Cakupan baru:
 * - next()/previous() tanpa argumen di UJUNG antrean untuk tiap mode
 *   repeat (awal + OFF/ALL/ONE, akhir + ONE — akhir + OFF/ALL sudah
 *   ada di PlayerViewModelTest).
 * - audio gagal di jalur berargumen: previous(id) melempar, dan
 *   next(id) yang putarannya sukses tapi metadata-nya gagal dimuat.
 * - error muat bukan crash, dan error TIDAK menelan konten lama
 *   (judul/artis lagu sebelumnya tetap tampil).
 * - togglePlayPause setelah muat awal gagal: tidak crash, putar tetap jalan.
 *
 * Semua tes memakai [runVmTest] (harness yang sudah diperbaiki
 * cd18f73/f031329/897ec6e/ea81abb — pembatalan viewModelScope di dalam
 * badan tes, sebelum cleanup runTest) dan fake lokal file ini saja,
 * mengikuti konvensi PlayerViewModelTest.
 *
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak; diagnosis 2026-12-21).
 * Satu-satunya pembuktian adalah CI GitHub Actions (L1 — tertulis).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelHardeningTest {

    private var activeVm: PlayerViewModel? = null

    /** Fake MusicRepository: audio() dari map id -> SongStream, atau throw. */
    private class FakeMusicRepository(
        private val audioById: Map<String, SongStream> = emptyMap(),
        private val audioError: Throwable? = null,
    ) : MusicRepository {
        val audioCalls = mutableListOf<String>()

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun audio(id: String): SongStream {
            audioCalls.add(id)
            audioError?.let { throw it }
            return audioById[id] ?: throw IllegalArgumentException("lagu tidak dikenal: $id")
        }

        override suspend fun album(id: String): AlbumDetail =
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

    private class FakeAudioSource(vararg infos: StreamInfo) : AudioSource {
        private val queue = ArrayDeque(infos.toList())
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return queue.removeFirst()
        }
    }

    /** Fake AudioSource yang melempar untuk id tertentu (simulasi getAudio gagal). */
    private class FailingAudioSource(
        private val streamById: Map<String, StreamInfo> = emptyMap(),
        private val errorById: Map<String, Throwable> = emptyMap(),
    ) : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            errorById[id]?.let { throw it }
            return streamById[id] ?: throw IllegalArgumentException("lagu tidak dikenal: $id")
        }
    }

    private class FakePlayer : Player {
        val urls = mutableListOf<String>()
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        var throwOnPlay: Throwable? = null

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {
            throwOnPlay?.let { throw it }
            playCalls++
        }

        override fun pause() {
            pauseCalls++
        }

        override fun stop() {
            stopCalls++
        }
    }

    private class FakeScheduler : SleepTimerScheduler {
        var scheduledDelayMillis: Long? = null

        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle {
            scheduledDelayMillis = delayMillis
            return SleepTimerHandle {}
        }
    }

    private fun songStream(id: String, title: String, author: String) = SongStream(
        id = id,
        title = title,
        author = author,
        duration = "5:13",
        durationSeconds = 313uL,
        expiresInSeconds = 21540uL,
        expiresAt = null,
        best = AudioFormat(
            itag = 251u,
            mimeType = "audio/webm; codecs=\"opus\"",
            url = "https://example.com/stream-$id",
            bitrate = 152514uL,
            quality = "tiny",
        ),
        fetchedAtUnix = 0uL,
    )

    /** Fake yang mengembalikan StreamInfo berdasarkan id (untuk tes antrean). */
    private class MapAudioSource : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return StreamInfo(
                url = "https://example.com/stream-$id",
                expiresInSeconds = 3600,
                itag = 251,
            )
        }
    }

    private fun streamInfo(id: String) =
        StreamInfo(url = "https://example.com/stream-$id", expiresInSeconds = 3600, itag = 251)

    @After
    fun tearDown() {
        activeVm?.viewModelScope?.cancel()
        activeVm = null
        Dispatchers.resetMain()
    }

    /**
     * Pengganti [runTest] untuk semua tes di file ini — salinan harness
     * PlayerViewModelTest (cd18f73): batalkan viewModelScope VM SEBELUM
     * badan tes selesai, supaya pengamat posisi (while(true) +
     * delay(500)) tidak menggantung cleanup runTest.
     */
    private fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            activeVm?.viewModelScope?.cancel()
            activeVm = null
        }
    }

    /** Buat ViewModel dengan Main + IO test dispatcher agar coroutine jalan sinkron. */
    private fun TestScope.newViewModel(
        repo: FakeMusicRepository,
        playerRepo: PlayerRepository,
        songId: String = "song-1",
        coverUrl: String? = null,
        autoplay: Boolean = false,
        initialQueue: List<QueueTrack> = emptyList(),
        initialQueueIndex: Int = 0,
    ): PlayerViewModel {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val vm = PlayerViewModel(
            songId = songId,
            repository = repo,
            player = playerRepo,
            coverUrl = coverUrl,
            dispatcher = dispatcher,
            autoplay = autoplay,
            initialQueue = initialQueue,
            initialQueueIndex = initialQueueIndex,
        )
        activeVm = vm
        return vm
    }

    private fun threeSongRepo(): FakeMusicRepository = FakeMusicRepository(
        audioById = mapOf(
            "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
            "song-2" to songStream("song-2", "Lagu Dua", "Artis B"),
            "song-3" to songStream("song-3", "Lagu Tiga", "Artis C"),
        ),
    )

    // ---- previous()/next() tanpa argumen di ujung antrean (matriks repeat) ----
    // Sudah ada di PlayerViewModelTest: next() di ujung + OFF (berhenti),
    // next() di ujung + ALL (kembali ke awal), previous() di tengah antrean,
    // next()/previous() antrean kosong. Yang ditambah di sini: previous()
    // di AWAL antrean (OFF/ALL/ONE) dan next() di ujung + ONE.

    @Test
    fun previousTanpaArgumenDiAwalAntreanRepeatOff_memutarUlangLaguYangSama() = runVmTest {
        // PlayerRepository.computeStepLocked: previous() di awal + OFF =
        // ulangi lagu saat ini dari awal (bukan berhenti, bukan no-op).
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"))
        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(1, player.playCalls)

        vm.previous()

        val state = vm.uiState.value
        assertEquals("Lagu Satu", state.title)
        assertEquals("Artis A", state.artist)
        assertTrue(state.isPlaying)
        assertNull(state.error)
        assertEquals(2, player.playCalls) // lagu diputar ulang dari awal
        assertEquals(1, player.stopCalls)
    }

    @Test
    fun previousTanpaArgumenDiAwalAntreanRepeatAll_kembaliKeLaguTerakhir() = runVmTest {
        // previous() di awal + ALL = bungkus ke lagu terakhir antrean.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"))
        vm.toggleRepeatMode() // OFF -> ALL
        vm.togglePlayPause()
        assertEquals("Lagu Satu", vm.uiState.value.title)

        vm.previous()

        val state = vm.uiState.value
        assertEquals("Lagu Tiga", state.title)
        assertEquals("Artis C", state.artist)
        assertTrue(state.isPlaying)
        assertNull(state.error)
        assertEquals(2, player.playCalls)
    }

    @Test
    fun previousTanpaArgumenDiAwalAntreanRepeatOne_memutarUlangLaguYangSama() = runVmTest {
        // previous() di awal + ONE = ulangi lagu saat ini (sama seperti OFF
        // di ujung awal — tapi lewat cabang repeat ONE, bukan cabang ujung).
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"))
        vm.toggleRepeatMode() // OFF -> ALL
        vm.toggleRepeatMode() // ALL -> ONE
        vm.togglePlayPause()

        vm.previous()

        val state = vm.uiState.value
        assertEquals("Lagu Satu", state.title)
        assertTrue(state.isPlaying)
        assertNull(state.error)
        assertEquals(2, player.playCalls)
        assertEquals(1, player.stopCalls)
    }

    @Test
    fun nextTanpaArgumenDiUjungAntreanRepeatOne_memutarUlangLaguYangSama() = runVmTest {
        // next() di ujung + ONE = ulangi lagu terakhir (bukan berhenti
        // seperti OFF, bukan bungkus ke awal seperti ALL).
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.setQueue(listOf("song-1", "song-2"))
        vm.toggleRepeatMode() // OFF -> ALL
        vm.toggleRepeatMode() // ALL -> ONE
        vm.togglePlayPause()
        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertEquals(2, player.playCalls)

        vm.next() // di ujung antrean, repeat ONE

        val state = vm.uiState.value
        assertEquals("Lagu Dua", state.title)
        assertTrue(state.isPlaying)
        assertNull(state.error)
        assertEquals(3, player.playCalls) // awal + maju + ulangi
        assertEquals(2, player.stopCalls)
    }

    // ---- audio gagal di jalur berargumen ----

    @Test
    fun previousDenganIdGagal_menampilkanErrorDanIsPlayingFalseBukanCrash() = runVmTest {
        // Pasangan nextGagal... di PlayerViewModelTest (yang hanya
        // menguji next(id)): previous(id) yang getAudio-nya melempar
        // IOException harus menampilkan error Indonesia, menghentikan
        // playback (audio sudah di-stop dulu), dan tidak crash.
        val repo = threeSongRepo()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(
            FailingAudioSource(
                streamById = mapOf("song-1" to streamInfo("song-1")),
                errorById = mapOf("song-0" to IOException("jaringan mati")),
            ),
            player,
            FakeScheduler(),
            retryDelayMillis = 0, // fetchAudio retry IOException tanpa sleep
        )
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        vm.previous("song-0")

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertFalse(state.isPlaying)
        assertEquals("Lagu Satu", state.title) // judul lama tidak tertimpa
        assertEquals(1, player.stopCalls) // stop dulu sebelum play gagal
    }

    @Test
    fun nextDenganIdMetadataGagal_audioTetapJalanJudulLamaTetapDanErrorTampil() = runVmTest {
        // next(id) dua tahap: player.next(id) SUKSES (audio jalan) tapi
        // load(id) GAGAL (repository.audio lagu berikut melempar) — error
        // muat harus tampil, TAPI isPlaying tetap true (audio tidak
        // dimatikan oleh kegagalan metadata) dan judul lama tetap tampil
        // (error tidak menelan konten yang sedang tampil).
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Lagu Satu", "Artis A")),
        )
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        vm.next("song-2") // audio() song-2 tidak ada -> load gagal

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertTrue(state.isPlaying) // audio lagu berikut tetap jalan
        assertEquals("Lagu Satu", state.title)
        assertEquals("Artis A", state.artist)
        assertEquals(2, player.playCalls) // putar awal + next("song-2")
        assertEquals(1, player.stopCalls) // stop dulu sebelum putar lagu berikut
    }

    // ---- error muat bukan crash + error tidak menelan konten ----

    @Test
    fun loadUlangGagal_errorTampilDanJudulLamaTetap() = runVmTest {
        // load() lagu yang metadata-nya gagal: error tampil, judul/artis
        // lagu sebelumnya tetap (catch load() hanya mengubah
        // isLoading + error, bukan mengosongkan state).
        val repo = threeSongRepo()
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertNull(vm.uiState.value.error)

        vm.load("song-tidak-ada") // audio() melempar IllegalArgumentException

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertEquals("Lagu Satu", state.title)
        assertEquals("Artis A", state.artist)
        assertFalse(state.isPlaying)
    }

    @Test
    fun togglePlayPauseSetelahMuatGagal_tidakCrashDanPutarTetapJalan() = runVmTest {
        // Muat awal gagal (API mati) lalu user menekan Putar: tidak
        // crash, pemutaran tetap jalan lewat AudioSource, dan error muat
        // lama dibersihkan oleh play yang sukses.
        val repo = FakeMusicRepository(audioError = RuntimeException("API mati"))
        val player = FakePlayer()
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        assertNotNull(vm.uiState.value.error) // muat awal memang gagal

        vm.togglePlayPause()

        val state = vm.uiState.value
        assertTrue(state.isPlaying)
        assertNull(state.error)
        assertEquals(1, player.playCalls)
    }
}
