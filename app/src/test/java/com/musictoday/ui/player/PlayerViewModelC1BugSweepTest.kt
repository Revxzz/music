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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream

/**
 * Tes regresi sapu bug C1 (gelombang 50 agent rebuild MusicToday) untuk
 * [PlayerViewModel] — ditulis RED-first: tiap tes GAGAL pada kode sebelum
 * perbaikan dan LULUS sesudahnya.
 *
 * - C1-B1: tap lagu lain saat lagu berjalan tidak memutar lagu baru —
 *   `PlayerRepository.setQueue` menimpa `currentSongId` sebelum
 *   pemeriksaan `playNowAsync`, sehingga tap lagu baru selalu early-return
 *   (UI menampilkan lagu baru, audio tetap lagu lama).
 * - C1-B2: `advance()` / `previous()` basi — prefetch menangguhkan
 *   coroutine 1–4 detik; lagu bisa berganti selama itu, dan advance basi
 *   tetap memutar lagu hasil peek lama + menimpa pilihan user.
 * - C1-B3: `playNow()` membaca `currentSongId` di dalam
 *   `withContext(dispatcher)` (thread IO) — stream prefetched lagu lama
 *   bisa dipasangkan ke id lagu baru.
 *
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak — temuan 2026-12-21). Satu-satunya
 * pembuktian adalah CI GitHub Actions; semua tes di file ini belum
 * terbukti lolos sampai CI hijau.
 *
 * Pola harness disalin dari PlayerViewModelTest (runVmTest + pembatalan
 * viewModelScope sebelum badan tes selesai, supaya pengamat posisi
 * while(true) tidak menggantung runTest).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelC1BugSweepTest {

    private var activeVm: PlayerViewModel? = null

    /** Fake MusicRepository; audio() untuk [gatedId] menangguhkan di [gate]. */
    private class GatedMusicRepository(
        private val audioById: Map<String, SongStream> = emptyMap(),
        private val gatedId: String? = null,
        private val gate: CompletableDeferred<SongStream>? = null,
    ) : MusicRepository {
        val audioCalls = mutableListOf<String>()

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun audio(id: String): SongStream {
            audioCalls.add(id)
            if (id == gatedId) return gate!!.await()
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

    private class FakePlayer : Player {
        val urls = mutableListOf<String>()
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        var positionMsValue: Long = 0L

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {
            playCalls++
        }

        override fun pause() {
            pauseCalls++
        }

        override fun stop() {
            stopCalls++
        }

        override fun positionMs(): Long = positionMsValue
    }

    private class FakeScheduler : SleepTimerScheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle =
            SleepTimerHandle {}
    }

    /** Fake AudioSource yang mengembalikan StreamInfo berdasarkan id. */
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

    /** Fake AudioSource yang melempar untuk id tertentu. */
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

    private fun axbStreams() = mapOf(
        "song-a" to songStream("song-a", "Lagu A", "Artis A"),
        "song-b" to songStream("song-b", "Lagu B", "Artis B"),
        "song-x" to songStream("song-x", "Lagu X", "Artis X"),
    )

    private fun axbRepo(
        gatedId: String? = null,
        gate: CompletableDeferred<SongStream>? = null,
    ) = GatedMusicRepository(axbStreams(), gatedId, gate)

    @After
    fun tearDown() {
        activeVm?.viewModelScope?.cancel()
        activeVm = null
        Dispatchers.resetMain()
    }

    private fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            activeVm?.viewModelScope?.cancel()
            activeVm = null
        }
    }

    private fun TestScope.newViewModel(
        repo: MusicRepository,
        playerRepo: PlayerRepository,
        songId: String = "song-a",
        autoplay: Boolean = false,
        initialQueue: List<QueueTrack> = emptyList(),
        initialQueueIndex: Int = 0,
        playbackEnded: Flow<String>? = null,
    ): PlayerViewModel {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val vm = PlayerViewModel(
            songId = songId,
            repository = repo,
            player = playerRepo,
            dispatcher = dispatcher,
            autoplay = autoplay,
            initialQueue = initialQueue,
            initialQueueIndex = initialQueueIndex,
            playbackEnded = playbackEnded,
        )
        activeVm = vm
        return vm
    }

    /**
     * Seperti [newViewModel], tapi dispatcher IO VM adalah
     * [StandardTestDispatcher] (bukan Unconfined): blok `withContext`
     * di dalam `playNow()` mengantre dan baru jalan saat tes memanggil
     * `runCurrent()` — dipakai tes C1-B3 untuk menyisipkan pergantian
     * lagu di antara penangkapan stream dan eksekusi blok IO.
     */
    private fun TestScope.newViewModelWithIoDispatcher(
        repo: MusicRepository,
        playerRepo: PlayerRepository,
        songId: String = "song-a",
    ): PlayerViewModel {
        val ioDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val vm = PlayerViewModel(
            songId = songId,
            repository = repo,
            player = playerRepo,
            dispatcher = ioDispatcher,
        )
        activeVm = vm
        return vm
    }

    // ---- C1-B1: tap lagu lain saat lagu berjalan ----

    @Test
    fun tapLaguLainSaatLaguBerjalan_memutarLaguBaru() = runVmTest {
        // Produksi: tap lagu di daftar saat lagu lain berjalan — NavGraph
        // membuat VM baru (autoplay + initialQueue) untuk lagu yang ditap.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        playerRepo.play("song-a") // lagu A sudah berjalan
        assertEquals(listOf("https://example.com/stream-song-a"), player.urls)

        val vm = newViewModel(
            axbRepo(),
            playerRepo,
            songId = "song-x",
            autoplay = true,
            initialQueue = listOf(
                QueueTrack("song-a", "Lagu A", "Artis A", durationSeconds = 2),
                QueueTrack("song-x", "Lagu X", "Artis X", durationSeconds = 2),
                QueueTrack("song-b", "Lagu B", "Artis B", durationSeconds = 2),
            ),
            initialQueueIndex = 1,
        )
        runCurrent()

        // Tanpa perbaikan, VM baru early-return di playNowAsync (setQueue
        // sudah menimpa currentSongId repo ke song-x) — X tidak pernah
        // diputar, UI menampilkan X sementara audio tetap A.
        assertEquals(
            listOf(
                "https://example.com/stream-song-a",
                "https://example.com/stream-song-x",
            ),
            player.urls,
        )
        assertEquals("song-x", vm.uiState.value.songId)
        assertEquals("song-x", playerRepo.currentSongId)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun playQueueLaguLainSaatLaguBerjalan_memutarLaguBaru() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(axbRepo(), playerRepo, songId = "song-a")

        vm.playQueue(
            listOf(
                QueueTrack("song-a", "Lagu A", "Artis A", durationSeconds = 2),
                QueueTrack("song-b", "Lagu B", "Artis B", durationSeconds = 2),
            ),
        )
        assertEquals(listOf("https://example.com/stream-song-a"), player.urls)

        vm.playQueue(listOf(QueueTrack("song-x", "Lagu X", "Artis X", durationSeconds = 2)))

        assertEquals(
            listOf(
                "https://example.com/stream-song-a",
                "https://example.com/stream-song-x",
            ),
            player.urls,
        )
        assertEquals("song-x", vm.uiState.value.songId)
        assertEquals("song-x", playerRepo.currentSongId)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun bukaLaguYangSudahBerjalan_tidakMemutarUlangDariAwal() = runVmTest {
        // Penjaga perilaku lama (MiniPlayer): buka layar player untuk
        // lagu yang SEDANG berjalan tidak boleh memutar ulang dari awal.
        // Perbaikan C1-B1 tidak boleh merusak ini — tangkapan
        // "sudah memutar lagu ini" harus tetap benar di jalur ini.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        playerRepo.play("song-x")
        assertEquals(1, player.playCalls)

        val vm = newViewModel(
            axbRepo(),
            playerRepo,
            songId = "song-x",
            autoplay = true,
            initialQueue = listOf(
                QueueTrack("song-x", "Lagu X", "Artis X", durationSeconds = 2),
                QueueTrack("song-b", "Lagu B", "Artis B", durationSeconds = 2),
            ),
            initialQueueIndex = 0,
        )
        runCurrent()

        assertEquals(1, player.playCalls) // tidak ada putar ulang
        assertEquals(listOf("https://example.com/stream-song-x"), player.urls)
        assertEquals("song-x", vm.uiState.value.songId)
        assertTrue(vm.uiState.value.isPlaying)
    }

    // ---- C1-B2: advance / previous basi sesudah prefetch ----

    @Test
    fun advanceBasi_setelahPrefetchTidakMemutarLaguLama() = runVmTest {
        val gate = CompletableDeferred<SongStream>()
        val repo = axbRepo(gatedId = "song-b", gate = gate)
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(
            repo,
            playerRepo,
            songId = "song-a",
            autoplay = true,
            initialQueue = listOf(
                QueueTrack("song-a", "Lagu A", "Artis A", durationSeconds = 2),
                QueueTrack("song-b"), // judul kosong: trackMeta miss -> prefetch memanggil audio()
                QueueTrack("song-c"),
            ),
            initialQueueIndex = 0,
        )
        runCurrent()
        assertEquals("song-a", vm.uiState.value.songId)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(listOf("https://example.com/stream-song-a"), player.urls)

        vm.next() // advance: peek song-b, prefetch menangguhkan di gate
        runCurrent()
        assertEquals(listOf("song-b"), repo.audioCalls)

        // Selama prefetch berjalan, user mengetuk lagu lain. Sengaja
        // lewat jalur repo + load langsung (bukan playQueue) supaya tes
        // ini tidak bergantung pada perbaikan C1-B1.
        playerRepo.play("song-x")
        vm.load("song-x")
        runCurrent()
        assertEquals("song-x", vm.uiState.value.songId)
        assertEquals(
            listOf(
                "https://example.com/stream-song-a",
                "https://example.com/stream-song-x",
            ),
            player.urls,
        )

        gate.complete(songStream("song-b", "Lagu B", "Artis B"))
        runCurrent()

        // Tanpa perbaikan, advance basi memutar song-b dan load(song-b)
        // menimpa pilihan user (songId jadi song-b, audio song-b).
        assertEquals(
            listOf(
                "https://example.com/stream-song-a",
                "https://example.com/stream-song-x",
            ),
            player.urls,
        )
        assertEquals("song-x", vm.uiState.value.songId)
        assertEquals("song-x", playerRepo.currentSongId)
    }

    @Test
    fun previousBasi_setelahPrefetchTidakMemutarLaguLama() = runVmTest {
        val gate = CompletableDeferred<SongStream>()
        val repo = axbRepo(gatedId = "song-a", gate = gate)
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(
            repo,
            playerRepo,
            songId = "song-b",
            autoplay = true,
            initialQueue = listOf(
                QueueTrack("song-a"), // judul kosong: trackMeta miss -> prefetch memanggil audio()
                QueueTrack("song-b", "Lagu B", "Artis B", durationSeconds = 2),
                QueueTrack("song-c"),
            ),
            initialQueueIndex = 1,
        )
        runCurrent()
        assertEquals("song-b", vm.uiState.value.songId)
        assertTrue(vm.uiState.value.isPlaying)

        vm.previous() // peek song-a, prefetch menangguhkan di gate
        runCurrent()
        assertEquals(listOf("song-a"), repo.audioCalls)

        playerRepo.play("song-x")
        vm.load("song-x")
        runCurrent()

        gate.complete(songStream("song-a", "Lagu A", "Artis A"))
        runCurrent()

        assertEquals(
            listOf(
                "https://example.com/stream-song-b",
                "https://example.com/stream-song-x",
            ),
            player.urls,
        )
        assertEquals("song-x", vm.uiState.value.songId)
        assertEquals("song-x", playerRepo.currentSongId)
    }

    // ---- C1-B3: playNow memakai id saat pemanggilan ----

    @Test
    fun playNow_memakaiIdSaatPemanggilanBukanIdSesudahGantiLagu() = runVmTest {
        // Blok IO playNow mengantre (StandardTestDispatcher): antara
        // penangkapan stream prefetched dan eksekusi blok, lagu diganti
        // ke song-x lewat playQueue. Blok pertama harus tetap memutar
        // song-a (id saat pemanggilan), bukan song-x.
        val player = FakePlayer()
        val audioSource = FailingAudioSource(
            streamById = mapOf(
                "song-a" to StreamInfo(
                    url = "https://example.com/stream-song-a",
                    expiresInSeconds = 3600,
                    itag = 251,
                ),
            ),
            // Putar song-x sengaja dibuat gagal jaringan supaya lagu
            // yang diputar blok pertama tetap jadi state akhir yang
            // bisa diassert (blok kedua tidak menyentuh player).
            errorById = mapOf("song-x" to IOException("jaringan mati")),
        )
        val playerRepo = PlayerRepository(
            audioSource,
            player,
            FakeScheduler(),
            retryDelayMillis = 0,
        )
        val vm = newViewModelWithIoDispatcher(axbRepo(), playerRepo, songId = "song-a")
        runCurrent() // init load("song-a") selesai: stream A ter-prefetch

        vm.togglePlayPause() // playNow: tangkap stream A, blok IO mengantre
        vm.playQueue(listOf(QueueTrack("song-x", "Lagu X", "Artis X", durationSeconds = 2)))
        runCurrent() // blok IO jalan berurutan: putar A, lalu putar X (gagal jaringan)

        // Tanpa perbaikan, blok IO pertama membaca currentSongId yang
        // sudah berubah ke song-x dan memasangkan stream A ke id song-x —
        // repository berakhir di song-x padahal yang diputar stream A.
        assertEquals(listOf("https://example.com/stream-song-a"), player.urls)
        assertEquals("song-a", playerRepo.currentSongId)
    }
}
